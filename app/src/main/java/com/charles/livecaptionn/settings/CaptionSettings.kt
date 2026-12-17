package com.charles.livecaptionn.settings

import com.charles.livecaptionn.BuildConfig

data class CaptionSettings(
    val sourceLanguageCode: String = "en",
    val targetLanguageCode: String = "vi",
    val autoDetectSource: Boolean = false,
    val textSizeSp: Float = 20f,
    val overlayOpacity: Float = 0.65f,
    val showOriginal: Boolean = true,
    val serverBaseUrl: String = DEFAULT_BASE_URL,
    val overlayX: Int = 60,
    val overlayY: Int = 220,
    val overlayMinimized: Boolean = false,
    val audioSource: AudioSource = AudioSource.MIC,
    val sttBackend: SttBackend = SttBackend.LOCAL_VOSK,
    val translationBackend: TranslationBackend = TranslationBackend.ML_KIT,
    val sttBaseUrl: String = DEFAULT_STT_URL,
    val overlayWidthDp: Int = DEFAULT_OVERLAY_WIDTH_DP,
    val overlayHeightDp: Int = DEFAULT_OVERLAY_HEIGHT_DP,
    /** True once the user has dragged the resize handle. Until then the
     *  overlay uses a screen-relative default (see OverlaySizing) and the
     *  width/height above are just the legacy sentinel, not a real choice. */
    val overlaySizeCustomized: Boolean = false,
    /** Pro perk. Defaults render identically to the app's original look. */
    val overlayThemeId: String = "default",
    val overlayFontId: String = "default",
    /** Interface (UI) language, defaulting to English until the user opts in
     *  to an on-device ML Kit translation. Not the caption source language. */
    val uiLanguageCode: String = "en",
    /** True once the first-launch onboarding has been completed. */
    val onboardingComplete: Boolean = false,
    /** Whether completed captions should be persisted to local history. */
    val saveHistory: Boolean = true,
    /** Whether the user acknowledged/dismissed the borderline hardware warning. */
    val borderlineWarningDismissed: Boolean = false,
    /** Optional simulated compatibility tier for manual testing (e.g. PASSED, BORDERLINE, UNSUPPORTED). */
    val simulatedCompatibilityTier: String? = null
) {
    companion object {
        val DEFAULT_BASE_URL: String = BuildConfig.DEFAULT_TRANSLATE_URL
        val DEFAULT_STT_URL: String = BuildConfig.DEFAULT_STT_URL
        /**
         * The old fixed default, kept only as a sentinel: installs from
         * before the customized flag have exactly this on disk whether or
         * not the user ever resized, because the DataStore writes every
         * field on every update. Nothing should display this size for an
         * uncustomized overlay anymore — OverlaySizing replaces it with a
         * screen-relative default.
         */
        const val LEGACY_DEFAULT_OVERLAY_WIDTH_DP = 320
        const val LEGACY_DEFAULT_OVERLAY_HEIGHT_DP = 180
        const val DEFAULT_OVERLAY_WIDTH_DP = LEGACY_DEFAULT_OVERLAY_WIDTH_DP
        const val DEFAULT_OVERLAY_HEIGHT_DP = LEGACY_DEFAULT_OVERLAY_HEIGHT_DP
        const val MIN_OVERLAY_WIDTH_DP = 180

        /**
         * The smallest overlay that can still show a caption. At the
         * default text size the fixed chrome alone — padding, header,
         * and the two-line original slot — takes about 109dp, so the old
         * 80dp floor let the handle (or an old stored size) produce an
         * overlay with no caption body at all. 140dp keeps roughly one
         * full line under the divider; the tail scroll gives up its
         * bottom clearance before it clips that line.
         */
        const val MIN_OVERLAY_HEIGHT_DP = 140
    }
}
