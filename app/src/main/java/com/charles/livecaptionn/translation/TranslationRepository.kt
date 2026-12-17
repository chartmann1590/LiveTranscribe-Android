package com.charles.livecaptionn.translation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class TranslationStatus(
    val downloading: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
    /** A note that should take itself away — "Spanish translation model
     *  ready." is worth seeing, but not worth keeping on the card (and in
     *  the overlay's status line) for the rest of the session. */
    val transient: Boolean = false
)

/** How long a transient status stays up. */
internal const val TRANSIENT_STATUS_MS = 4_000L

/**
 * Clear [flow] after [TRANSIENT_STATUS_MS], but only if it's still showing
 * the same transient note. A download or an error that arrives in the
 * meantime replaces the value, and the compare-and-set leaves it alone.
 */
internal fun expireTransientStatus(
    scope: CoroutineScope,
    flow: MutableStateFlow<TranslationStatus>,
    afterMs: Long = TRANSIENT_STATUS_MS
) {
    val current = flow.value
    if (!current.transient) return
    scope.launch {
        delay(afterMs)
        flow.compareAndSet(current, TranslationStatus())
    }
}

/** "Downloading Spanish translation model…" / "… Spanish & English … models…" */
internal fun translationModelDownloadingMessage(labels: List<String>): String =
    if (labels.size == 1) "Downloading ${labels[0]} translation model…"
    else "Downloading ${labels.joinToString(" & ")} translation models…"

/**
 * What the card says when a download finishes. It used to say nothing at
 * all — the line simply vanished, which reads the same whether the model
 * arrived or the attempt was abandoned.
 */
internal fun translationModelReadyMessage(labels: List<String>): String =
    if (labels.size == 1) "${labels[0]} translation model ready."
    else "${labels.joinToString(" & ")} translation models ready."

private val IDLE_TRANSLATION_STATUS_FLOW: StateFlow<TranslationStatus> =
    MutableStateFlow(TranslationStatus()).asStateFlow()

interface TranslationRepository {
    val statusFlow: StateFlow<TranslationStatus>
        get() = IDLE_TRANSLATION_STATUS_FLOW

    suspend fun translate(
        text: String,
        sourceCode: String,
        targetCode: String,
        autoDetect: Boolean
    ): String

    /**
     * Eagerly download / warm up any offline assets required to translate
     * from [sourceCode] to [targetCode]. Safe to call repeatedly. Default
     * implementation is a no-op for backends that have nothing to prefetch.
     */
    suspend fun prewarm(sourceCode: String, targetCode: String) {}

    /**
     * Release any held resources (cached translators, HTTP clients, etc.).
     * Called when the repository is no longer needed.
     */
    fun close() {}
}
