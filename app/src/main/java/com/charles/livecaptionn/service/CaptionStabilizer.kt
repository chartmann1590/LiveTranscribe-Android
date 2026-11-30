package com.charles.livecaptionn.service

/**
 * Stabilization for the live (in-progress) caption line.
 *
 * Streaming recognizers constantly revise the tail of the current partial —
 * words appear, change, and disappear — which made the rendered caption text
 * jump around so much that users could not focus on reading it (Play review,
 * Nov 30 2026). The fix is to split every partial into:
 *
 *  - a **stable prefix**: the leading words that are identical to the previous
 *    partial for the same line. These are rendered solid; in normal flow this
 *    prefix only ever grows.
 *  - an **unstable tail**: everything after the stable prefix. Rendered dimmed
 *    so the eye rests on the stable part while the recognizer settles.
 *
 * The stable prefix can only shrink when the recognizer actually revises a
 * word inside the previously stable zone (or shortens the text) — in that
 * case the prefix falls back to the longest word-prefix the two consecutive
 * partials still agree on, which is the honest "unchanged" region.
 */

/** A partial split into its stable prefix and its still-changing tail. */
data class StabilizedText(
    val stable: String,
    val unstable: String
) {
    val fullText: String
        get() = listOf(stable, unstable).filter { it.isNotEmpty() }.joinToString(" ")

    val isEmpty: Boolean get() = stable.isEmpty() && unstable.isEmpty()
}

private fun wordsOf(text: String): List<String> =
    text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

/** Number of leading words [previous] and [current] agree on, word for word. */
fun commonPrefixWordCount(previous: String, current: String): Int {
    val a = wordsOf(previous)
    val b = wordsOf(current)
    var i = 0
    while (i < a.size && i < b.size && a[i] == b[i]) i++
    return i
}

/**
 * Stateful stabilizer for one live line at a time. Feed it partials in order
 * with a key that stays constant across all partials of one utterance (the
 * service's utterance counter — transcript line ids change per partial and
 * cannot be used); it resets automatically when the key changes. Thread-safe;
 * all state transitions are synchronized.
 */
class LiveLineStabilizer {
    private var lineId: Long = Long.MIN_VALUE
    private var previousText: String = ""

    @Synchronized
    fun onPartial(lineId: Long, text: String): StabilizedText {
        val clean = text.trim()
        if (lineId != this.lineId) {
            this.lineId = lineId
            previousText = ""
        }
        if (clean.isEmpty()) {
            previousText = ""
            return StabilizedText("", "")
        }
        val words = wordsOf(clean)
        val stableCount = if (previousText.isEmpty()) {
            // First sighting of this line: nothing has been confirmed by a
            // second, agreeing partial yet, so nothing renders as stable.
            0
        } else {
            commonPrefixWordCount(previousText, clean)
        }
        previousText = clean
        return StabilizedText(
            stable = words.take(stableCount).joinToString(" "),
            unstable = words.drop(stableCount).joinToString(" ")
        )
    }

    /** A finalized line is fully stable; the next line starts from scratch. */
    @Synchronized
    fun onFinal(lineId: Long, text: String): StabilizedText {
        val clean = text.trim()
        this.lineId = Long.MIN_VALUE
        previousText = ""
        return StabilizedText(stable = clean, unstable = "")
    }

    @Synchronized
    fun reset() {
        lineId = Long.MIN_VALUE
        previousText = ""
    }
}
