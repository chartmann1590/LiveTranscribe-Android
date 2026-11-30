package com.charles.livecaptionn.service

import com.charles.livecaptionn.translation.SentenceBuffer

/** One complete sentence ready to be translated and committed to [lineId]. */
data class SentenceRequest(
    val sentence: String,
    val lineId: Long
)

/**
 * Decides what gets translated, and when.
 *
 * Rules (the fix for the Nov 30 2026 review — poor fragment translations and
 * jitter from retranslating every partial):
 *  - **Partials are never translated.** They only drive the stabilized live
 *    line display. [onSpeechResult] with `isFinal = false` always returns no
 *    requests.
 *  - **Finalized text is segmented into complete sentences** by
 *    [SentenceBuffer]; each completed sentence becomes one [SentenceRequest],
 *    attached to the line that completed it, in order.
 *  - A held fragment is released by [onFlush] (speech pause / session end)
 *    so nothing is ever lost.
 */
class SentenceTranslationPipeline(
    private val buffer: SentenceBuffer = SentenceBuffer()
) {
    @Synchronized
    fun onSpeechResult(text: String, isFinal: Boolean, lineId: Long): List<SentenceRequest> {
        if (!isFinal) return emptyList()
        return buffer.addFinalized(text).map { SentenceRequest(it, lineId) }
    }

    /** Release any held fragment as a final request for [lineId]. */
    @Synchronized
    fun onFlush(lineId: Long): List<SentenceRequest> =
        buffer.flush()?.let { listOf(SentenceRequest(it, lineId)) } ?: emptyList()

    @Synchronized
    fun pendingFragment(): String = buffer.pendingText()

    @Synchronized
    fun reset() = buffer.reset()
}
