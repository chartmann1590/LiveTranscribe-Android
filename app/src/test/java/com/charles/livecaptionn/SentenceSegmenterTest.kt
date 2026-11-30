package com.charles.livecaptionn

import com.charles.livecaptionn.service.SentenceTranslationPipeline
import com.charles.livecaptionn.translation.SentenceBuffer
import com.charles.livecaptionn.translation.extractCompleteSentences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceSegmenterTest {

    // ── SentenceBuffer: completion & holding ──

    @Test
    fun completeSentence_isReleasedImmediately() {
        val b = SentenceBuffer()
        assertEquals(listOf("Hola, ¿cómo estás?"), b.addFinalized("Hola, ¿cómo estás?"))
        assertEquals("", b.pendingText())
    }

    @Test
    fun fragment_isHeldUntilSentenceCompletes() {
        val b = SentenceBuffer()
        assertEquals(emptyList<String>(), b.addFinalized("El zorro marrón"))
        assertEquals("El zorro marrón", b.pendingText())
        val out = b.addFinalized("salta sobre el perro.")
        assertEquals(listOf("El zorro marrón salta sobre el perro."), out)
        assertEquals("", b.pendingText())
    }

    @Test
    fun multipleSentences_inOneFinal_areAllReleasedInOrder() {
        val b = SentenceBuffer()
        val out = b.addFinalized("Primera frase. ¡Segunda frase! ¿Tercera frase?")
        assertEquals(
            listOf("Primera frase.", "¡Segunda frase!", "¿Tercera frase?"),
            out
        )
    }

    @Test
    fun trailingFragment_afterCompleteSentence_isHeld() {
        val b = SentenceBuffer()
        val out = b.addFinalized("Frase completa. Y ahora un frag")
        assertEquals(listOf("Frase completa."), out)
        assertEquals("Y ahora un frag", b.pendingText())
    }

    // ── Punctuation handling ──

    @Test
    fun decimalsAndAbbreviations_doNotSplit() {
        val b = SentenceBuffer()
        val out = b.addFinalized("El Dr. Pérez mide 1.75 metros. Viene mañana.")
        assertEquals(
            listOf("El Dr. Pérez mide 1.75 metros.", "Viene mañana."),
            out
        )
    }

    @Test
    fun ellipsisAndTerminatorRuns_countAsOneEnd() {
        val (sentences, rest) = extractCompleteSentences("Espera... ¿qué?! Ya está.")
        assertEquals(listOf("Espera...", "¿qué?!", "Ya está."), sentences)
        assertEquals("", rest)
    }

    @Test
    fun closingQuote_afterTerminator_staysWithSentence() {
        val (sentences, rest) = extractCompleteSentences("Dijo \"ven aquí.\" Luego se fue.")
        assertEquals(listOf("Dijo \"ven aquí.\"", "Luego se fue."), sentences)
        assertEquals("", rest)
    }

    // ── Flush: nothing is lost ──

    @Test
    fun flush_releasesHeldFragment_andThenReturnsNull() {
        val b = SentenceBuffer()
        b.addFinalized("un fragmento sin terminar")
        assertEquals("un fragmento sin terminar", b.flush())
        assertNull(b.flush())
        assertEquals("", b.pendingText())
    }

    @Test
    fun reset_discardsBuffer() {
        val b = SentenceBuffer()
        b.addFinalized("fragmento")
        b.reset()
        assertEquals("", b.pendingText())
        assertNull(b.flush())
    }

    // ── Unpunctuated (Vosk) safety valve ──

    @Test
    fun overlongUnpunctuatedBuffer_releasesLongChunkAndKeepsRemainder() {
        val b = SentenceBuffer(maxUnpunctuatedWords = 5)
        val out = b.addFinalized("uno dos tres cuatro cinco seis siete")
        assertEquals(listOf("uno dos tres cuatro cinco"), out)
        assertEquals("seis siete", b.pendingText())
    }

    @Test
    fun unpunctuatedBelowLimit_isHeldForFlush() {
        val b = SentenceBuffer(maxUnpunctuatedWords = 40)
        assertTrue(b.addFinalized("esto es una frase sin puntuacion de vosk").isEmpty())
        assertEquals("esto es una frase sin puntuacion de vosk", b.flush())
    }

    // ── Pipeline: partials are NEVER translated ──

    @Test
    fun pipeline_partialsProduceNoTranslationRequests() {
        val p = SentenceTranslationPipeline()
        assertTrue(p.onSpeechResult("hola", isFinal = false, lineId = 1L).isEmpty())
        assertTrue(p.onSpeechResult("hola como", isFinal = false, lineId = 1L).isEmpty())
        assertTrue(p.onSpeechResult("hola como estas", isFinal = false, lineId = 1L).isEmpty())
        // Even a partial that *looks* like a complete sentence is not sent.
        assertTrue(p.onSpeechResult("Hola, ¿cómo estás?", isFinal = false, lineId = 1L).isEmpty())
        assertEquals("", p.pendingFragment())
    }

    @Test
    fun pipeline_finalizedSentencesBecomeRequestsForCompletingLine() {
        val p = SentenceTranslationPipeline()
        val r1 = p.onSpeechResult("El zorro marrón", isFinal = true, lineId = 7L)
        assertTrue(r1.isEmpty())
        val r2 = p.onSpeechResult("salta sobre el perro.", isFinal = true, lineId = 8L)
        assertEquals(1, r2.size)
        assertEquals("El zorro marrón salta sobre el perro.", r2.single().sentence)
        assertEquals(8L, r2.single().lineId)
    }

    @Test
    fun pipeline_flushReleasesFragmentSoNothingIsLost() {
        val p = SentenceTranslationPipeline()
        p.onSpeechResult("fragmento final", isFinal = true, lineId = 3L)
        val flushed = p.onFlush(lineId = 3L)
        assertEquals(1, flushed.size)
        assertEquals("fragmento final", flushed.single().sentence)
        assertTrue(p.onFlush(lineId = 3L).isEmpty())
    }
}
