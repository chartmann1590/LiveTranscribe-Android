package com.charles.livecaptionn

import com.charles.livecaptionn.service.LiveLineStabilizer
import com.charles.livecaptionn.service.commonPrefixWordCount
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptionStabilizerTest {

    @Test
    fun commonPrefix_countsAgreeingLeadingWords() {
        assertEquals(2, commonPrefixWordCount("the cat sat", "the cat ran"))
        assertEquals(0, commonPrefixWordCount("the cat", "a cat"))
        assertEquals(3, commonPrefixWordCount("the cat sat", "the cat sat"))
        assertEquals(2, commonPrefixWordCount("the cat", "the cat sat on"))
    }

    @Test
    fun firstPartial_nothingIsStableYet() {
        val s = LiveLineStabilizer()
        val r = s.onPartial(1L, "hola como")
        assertEquals("", r.stable)
        assertEquals("hola como", r.unstable)
    }

    @Test
    fun consecutivePartials_stablePrefixGrowsAndNeverIncludesChangedWords() {
        val s = LiveLineStabilizer()
        s.onPartial(1L, "hola")
        var r = s.onPartial(1L, "hola como")
        assertEquals("hola", r.stable)
        assertEquals("como", r.unstable)

        r = s.onPartial(1L, "hola como estas")
        assertEquals("hola como", r.stable)
        assertEquals("estas", r.unstable)

        r = s.onPartial(1L, "hola como estas hoy")
        assertEquals("hola como estas", r.stable)
        assertEquals("hoy", r.unstable)
    }

    @Test
    fun recognizerRevision_stableFallsBackToAgreedPrefix() {
        val s = LiveLineStabilizer()
        s.onPartial(1L, "the cat")
        s.onPartial(1L, "the cat sat")
        // Recognizer revises "cat" -> "cats": stable must drop the changed word.
        val r = s.onPartial(1L, "the cats sat")
        assertEquals("the", r.stable)
        assertEquals("cats sat", r.unstable)
    }

    @Test
    fun identicalRepeatedPartial_eventuallyFullyStable() {
        val s = LiveLineStabilizer()
        s.onPartial(1L, "hola como estas")
        val r = s.onPartial(1L, "hola como estas")
        assertEquals("hola como estas", r.stable)
        assertEquals("", r.unstable)
    }

    @Test
    fun newLine_resetsStability() {
        val s = LiveLineStabilizer()
        s.onPartial(1L, "primera linea")
        s.onPartial(1L, "primera linea completa")
        val r = s.onPartial(2L, "segunda linea")
        assertEquals("", r.stable)
        assertEquals("segunda linea", r.unstable)
    }

    @Test
    fun onFinal_wholeTextStableAndNextLineStartsFresh() {
        val s = LiveLineStabilizer()
        s.onPartial(1L, "hola como")
        val fin = s.onFinal(1L, "hola como estas")
        assertEquals("hola como estas", fin.stable)
        assertEquals("", fin.unstable)
        val next = s.onPartial(2L, "otra cosa")
        assertEquals("", next.stable)
        assertEquals("otra cosa", next.unstable)
    }
}
