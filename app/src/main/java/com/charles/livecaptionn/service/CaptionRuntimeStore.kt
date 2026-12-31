package com.charles.livecaptionn.service

import com.charles.livecaptionn.speech.RecognitionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class CaptionRuntimeLine(
    val id: Long,
    val originalText: String,
    val translatedText: String = "",
    val isFinal: Boolean = false
)

data class CaptionRuntimeState(
    val originalText: String = "",
    val translatedText: String = "",
    /** Stable prefix of the in-progress partial (original language): words
     * confirmed unchanged across consecutive partials. Rendered solid. */
    val liveStableText: String = "",
    /** Still-changing tail of the in-progress partial. Rendered dimmed in a
     * fixed-height slot so it never reflows the committed caption body. */
    val liveUnstableText: String = "",
    val transcriptLines: List<CaptionRuntimeLine> = emptyList(),
    val status: RecognitionStatus = RecognitionStatus.IDLE,
    val running: Boolean = false,
    val paused: Boolean = false,
    val lastError: String? = null,
    val translationStatus: String? = null,
    val translationIsError: Boolean = false
)

/**
 * Errors the UI has to recognize again later, rather than string-matching
 * a literal that three files each spelled out for themselves.
 */
object CaptionErrors {
    const val OVERLAY_PERMISSION_REQUIRED =
        "Overlay permission is required. Enable it in system settings and try again."

    /**
     * The permission reads as granted but the phone still refused the caption
     * window. Kept apart from [OVERLAY_PERMISSION_REQUIRED], which is cleared as
     * soon as the permission looks granted and would vanish before it was read.
     */
    const val OVERLAY_BLOCKED =
        "Your phone blocked the caption window. In system settings, turn \"Display over other apps\" off and on again for LiveCaptionN, then try again."

    /**
     * Drop the overlay-permission error once the permission is actually
     * granted. The sweep found the control card still showing it after the
     * user granted access in system settings and came back — both
     * permission rows were checked and Start worked, but the red message
     * stayed until a session ran. Permission state was already re-read on
     * every resume; the runtime error just never got the memo.
     *
     * Only this exact error clears, and only a stopped session returns to
     * IDLE: a running session's status belongs to the service.
     */
    fun clearOverlayPermissionError(
        state: CaptionRuntimeState,
        overlayPermissionGranted: Boolean
    ): CaptionRuntimeState {
        if (!overlayPermissionGranted) return state
        if (state.lastError != OVERLAY_PERMISSION_REQUIRED) return state
        return state.copy(
            lastError = null,
            status = if (state.status == RecognitionStatus.ERROR && !state.running) {
                RecognitionStatus.IDLE
            } else {
                state.status
            }
        )
    }
}

class CaptionRuntimeStore {
    private val mutable = MutableStateFlow(CaptionRuntimeState())
    val state: StateFlow<CaptionRuntimeState> = mutable.asStateFlow()

    fun update(transform: (CaptionRuntimeState) -> CaptionRuntimeState) {
        mutable.update(transform)
    }
}
