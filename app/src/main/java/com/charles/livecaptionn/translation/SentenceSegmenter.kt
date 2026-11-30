package com.charles.livecaptionn.translation

/**
 * Sentence segmentation for translation.
 *
 * Translating mid-sentence fragments produces poor output (Play review,
 * Nov 30 2026: "translation is very poor, i.e. Spanish to English") — ML Kit
 * has no surrounding context to resolve pronouns, verb forms, or word order.
 * This buffer accumulates *finalized* recognizer text and only releases
 * complete, punctuated sentences for translation.
 *
 * Recognizer reality: Whisper and Android's recognizer emit punctuation, so
 * sentences complete via `.`/`!`/`?`/`…`. Vosk emits no punctuation at all,
 * so two safety valves keep text flowing without ever returning to
 * fragment-sized pieces:
 *  - when the buffer grows past [MAX_UNPUNCTUATED_WORDS] words with no
 *    sentence boundary, the oldest words are released as one long chunk
 *    (far more context than a fragment), and
 *  - [flush] releases whatever remains — the service calls it after a
 *    speech pause and at session end, so nothing is ever lost.
 */
class SentenceBuffer(
    private val maxUnpunctuatedWords: Int = MAX_UNPUNCTUATED_WORDS
) {
    private var buffer: String = ""

    /**
     * Append finalized recognizer text. Returns the complete sentences that
     * are now ready to translate (possibly empty, possibly several).
     */
    @Synchronized
    fun addFinalized(text: String): List<String> {
        val clean = text.trim()
        if (clean.isNotEmpty()) {
            buffer = if (buffer.isEmpty()) clean else "$buffer $clean"
        }
        return extract()
    }

    /** Release everything still buffered (pause / session end). */
    @Synchronized
    fun flush(): String? {
        val remaining = buffer.trim()
        buffer = ""
        return remaining.ifEmpty { null }
    }

    /** The fragment currently being held back, or "" if none. */
    @Synchronized
    fun pendingText(): String = buffer

    @Synchronized
    fun reset() {
        buffer = ""
    }

    private fun extract(): List<String> {
        val out = mutableListOf<String>()
        while (true) {
            val end = firstSentenceEnd(buffer)
            if (end < 0) break
            val sentence = buffer.substring(0, end).trim()
            if (sentence.isNotEmpty()) out += sentence
            buffer = buffer.substring(end).trim()
            if (buffer.isEmpty()) break
        }
        // Unpunctuated recognizers (Vosk): never let the buffer grow without
        // bound — release the oldest words as one long, context-rich chunk.
        var words = wordsOf(buffer)
        while (words.size > maxUnpunctuatedWords) {
            out += words.take(maxUnpunctuatedWords).joinToString(" ")
            words = words.drop(maxUnpunctuatedWords)
            buffer = words.joinToString(" ")
        }
        return out
    }

    companion object {
        const val MAX_UNPUNCTUATED_WORDS = 40
    }
}

private fun wordsOf(text: String): List<String> =
    text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

/** Lowercased tokens (letters only) that end with '.' without ending a sentence. */
private val ABBREVIATIONS = setOf(
    "mr", "mrs", "ms", "dr", "st", "sr", "sra", "srta", "etc", "vs", "approx",
    "e.g", "i.e", "u.s", "u.k", "a.m", "p.m", "no", "fig", "gen", "sen", "rep", "gov"
)

private val TERMINATORS = setOf('.', '!', '?', '…')
private val CLOSERS = setOf('"', '”', '’', '\'', ')', ']', '»')

/**
 * Index just past the end of the first complete sentence in [text] (including
 * its terminator and any closing quotes/brackets), or -1 if the text does not
 * yet contain a complete sentence.
 *
 * A terminator only counts when followed by whitespace or end-of-text, so
 * decimals ("3.5") and ellipses-in-word don't split. Runs of terminators
 * ("?!", "...") count as one sentence end.
 */
fun firstSentenceEnd(text: String): Int {
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c !in TERMINATORS) {
            i++
            continue
        }
        // Decimal point inside a number is not a sentence end.
        if (c == '.' && i > 0 && i + 1 < text.length &&
            text[i - 1].isDigit() && text[i + 1].isDigit()
        ) {
            i++
            continue
        }
        // Abbreviation check: the token immediately before this '.'.
        if (c == '.') {
            val tokenStart = text.lastIndexOf(' ', i - 1) + 1
            val token = text.substring(tokenStart, i).lowercase()
            if (token in ABBREVIATIONS) {
                i++
                continue
            }
        }
        // Consume the full terminator run plus any closing quotes/brackets.
        var j = i + 1
        while (j < text.length && (text[j] in TERMINATORS || text[j] in CLOSERS)) j++
        // Must be followed by whitespace or be the end of the text.
        if (j >= text.length || text[j].isWhitespace()) return j
        i = j
    }
    return -1
}

/**
 * Split [text] into complete sentences plus the trailing incomplete fragment.
 * Pure helper backing [SentenceBuffer]; exposed for direct unit testing.
 */
fun extractCompleteSentences(text: String): Pair<List<String>, String> {
    val sentences = mutableListOf<String>()
    var rest = text.trim()
    while (true) {
        val end = firstSentenceEnd(rest)
        if (end < 0) break
        val sentence = rest.substring(0, end).trim()
        if (sentence.isNotEmpty()) sentences += sentence
        rest = rest.substring(end).trim()
        if (rest.isEmpty()) break
    }
    return sentences to rest
}
