package com.charles.livecaptionn.overlay

/**
 * Resolved visual display properties for the overlay text views.
 *
 * Ensures original speech and translated captions are distinct, cleanly
 * formatted, and do not overlap.
 */
data class OverlayTextDisplay(
    val showOriginal: Boolean,
    val originalText: String,
    val originalTextSizeSp: Float,
    /** Stable prefix of the original (live) line — rendered solid. */
    val originalStableText: String,
    /** Unstable tail of the original (live) line — rendered dimmed. */
    val originalUnstableText: String,
    val translatedText: String,
    val translatedTextSizeSp: Float,
    /** Stabilized in-progress line shown in the fixed-height live slot when
     * the original section is hidden: stable prefix solid, tail dimmed. */
    val liveStableText: String,
    val liveUnstableText: String,
    val showLiveLine: Boolean
)

/**
 * Determines text visibility, contents, and proportional scaling for the overlay.
 */
fun computeOverlayTextDisplay(ui: OverlayUiState): OverlayTextDisplay {
    val isIdentical = ui.originalText.isNotBlank() &&
        ui.originalText.trim().equals(ui.transcriptText.trim(), ignoreCase = true)
    val showOriginal = ui.showOriginal && ui.originalText.isNotBlank() && !isIdentical
    val scaledOriginalSize = (ui.textSizeSp * 0.82f).coerceIn(12f, 22f)
    val displayTranslated = ui.transcriptText.ifBlank { "…" }

    // The live split only applies while it still describes the current
    // original line; once the line finalizes (or the split is stale) the
    // whole original renders solid.
    val liveFull = listOf(ui.liveStableText, ui.liveUnstableText)
        .filter { it.isNotEmpty() }.joinToString(" ")
    val liveMatchesOriginal = liveFull.isNotEmpty() &&
        liveFull.trim().equals(ui.originalText.trim(), ignoreCase = true)
    val originalStable = if (liveMatchesOriginal) ui.liveStableText else ui.originalText
    val originalUnstable = if (liveMatchesOriginal) ui.liveUnstableText else ""

    // When the original section is shown it doubles as the live line; when it
    // is hidden, the fixed-height live slot takes over so the user still gets
    // steady, stabilized feedback that speech is being captured.
    val showLiveLine = !showOriginal && liveFull.isNotEmpty()

    return OverlayTextDisplay(
        showOriginal = showOriginal,
        originalText = ui.originalText,
        originalTextSizeSp = scaledOriginalSize,
        originalStableText = originalStable,
        originalUnstableText = originalUnstable,
        translatedText = displayTranslated,
        translatedTextSizeSp = ui.textSizeSp,
        liveStableText = if (showLiveLine) ui.liveStableText else "",
        liveUnstableText = if (showLiveLine) ui.liveUnstableText else "",
        showLiveLine = showLiveLine
    )
}
