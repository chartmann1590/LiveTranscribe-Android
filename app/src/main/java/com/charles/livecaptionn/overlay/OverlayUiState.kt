package com.charles.livecaptionn.overlay

import com.charles.livecaptionn.speech.RecognitionStatus

data class OverlayUiState(
    val originalText: String = "",
    /** Stable prefix of the in-progress partial (original language), rendered solid. */
    val liveStableText: String = "",
    /** Still-changing tail of the in-progress partial, rendered dimmed in a
     * fixed-height slot so it never reflows the committed caption body. */
    val liveUnstableText: String = "",
    val translatedText: String = "",
    val transcriptText: String = "",
    val status: RecognitionStatus = RecognitionStatus.IDLE,
    /** Shown under status when STT/network fails (system-audio path). */
    val statusDetail: String? = null,
    val textSizeSp: Float = 20f,
    val opacity: Float = 0.65f,
    val showOriginal: Boolean = true,
    val minimized: Boolean = false,
    /** Callers are responsible for falling back to the default theme/font when
     * the current entitlement doesn't include Pro (see [OverlayThemeCatalog.FREE_THEME_ID]). */
    val themeId: String = OverlayThemeCatalog.FREE_THEME_ID,
    val fontId: String = OverlayFontCatalog.FREE_FONT_ID
)
