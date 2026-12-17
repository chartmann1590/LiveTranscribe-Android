package com.charles.livecaptionn.overlay

import com.charles.livecaptionn.settings.CaptionSettings
import kotlin.math.roundToInt

/**
 * Pure sizing / positioning / scroll decisions for the floating overlay,
 * kept out of [OverlayController] so they can be unit-tested without a
 * window manager.
 *
 * Why this exists: the old fixed 320x180dp default could not show its own
 * translation. The header, the fixed two-line original slot, and the
 * (then always-reserved) fixed two-line live slot ate almost the whole
 * height, so four committed sentences left only a sliver of the last line
 * under the divider — a first-time user got clipped captions until they
 * discovered the resize handle. The default now comes from the screen,
 * while any size the user actually dragged to is respected as-is.
 */
data class OverlaySizeDp(val widthDp: Int, val heightDp: Int)

/** Fraction of the screen width a fresh overlay takes on a phone. */
private const val DEFAULT_WIDTH_FRACTION = 0.92f

/** The overlay stops growing with the screen past this point (tablets). */
private const val MAX_DEFAULT_WIDTH_DP = 560
private const val MIN_DEFAULT_WIDTH_DP = 300

private const val MAX_DEFAULT_HEIGHT_DP = 400

/** Total breathing room kept between the overlay and the screen edges. */
private const val SCREEN_MARGIN_DP = 16

/**
 * Screen-relative default size for a user who has never resized the
 * overlay. A typical portrait phone (384x854dp) gets 353x342dp — enough
 * for the header, the two-line live/original slot, and roughly six lines
 * of committed translation at the default 20sp, so the four-sentence
 * case from the 2026-12-17 UI sweep fits without clipping even before
 * auto-scroll is considered.
 *
 * Short screens (a phone in landscape, where captions sit over video)
 * take a larger fraction of a much smaller height, so the overlay stays
 * readable without swallowing the picture.
 */
fun defaultOverlaySizeDp(screenWidthDp: Int, screenHeightDp: Int): OverlaySizeDp {
    val availableWidth = (screenWidthDp - SCREEN_MARGIN_DP)
        .coerceAtLeast(CaptionSettings.MIN_OVERLAY_WIDTH_DP)
    val availableHeight = (screenHeightDp - SCREEN_MARGIN_DP)
        .coerceAtLeast(CaptionSettings.MIN_OVERLAY_HEIGHT_DP)

    val width = (screenWidthDp * DEFAULT_WIDTH_FRACTION).roundToInt()
        .coerceAtLeast(MIN_DEFAULT_WIDTH_DP)
        .coerceAtMost(MAX_DEFAULT_WIDTH_DP)
        .coerceAtMost(availableWidth)

    val heightFraction = if (screenHeightDp >= 600) 0.40f else 0.58f
    val height = (screenHeightDp * heightFraction).roundToInt()
        .coerceAtMost(MAX_DEFAULT_HEIGHT_DP)
        .coerceAtLeast(CaptionSettings.MIN_OVERLAY_HEIGHT_DP)
        .coerceAtMost(availableHeight)

    return OverlaySizeDp(width, height)
}

/**
 * The size to actually show, given what settings remember.
 *
 * - A size the user dragged to ([sizeCustomized], set by the resize
 *   handle) always wins. It is only clamped to the current screen for
 *   display — e.g. a tall portrait size shown in landscape — and the
 *   stored value is not rewritten, so rotating back restores it.
 * - Settings written before the customized flag existed need care:
 *   [com.charles.livecaptionn.data.SettingsDataStore] writes every field
 *   on every update, so nearly every existing install has an explicit
 *   320x180dp on disk whether or not the user ever touched the handle.
 *   That exact legacy default is therefore treated as "never resized"
 *   and upgraded to the screen-relative default, while any other stored
 *   size could only have come from the handle and is respected. The one
 *   casualty is a user who deliberately dragged the overlay to exactly
 *   320x180dp before this flag existed; they get the new default once
 *   and can drag it back, after which the flag makes it stick.
 */
fun resolveOverlaySizeDp(
    screenWidthDp: Int,
    screenHeightDp: Int,
    savedWidthDp: Int,
    savedHeightDp: Int,
    sizeCustomized: Boolean
): OverlaySizeDp {
    val isLegacyDefault = savedWidthDp == CaptionSettings.LEGACY_DEFAULT_OVERLAY_WIDTH_DP &&
        savedHeightDp == CaptionSettings.LEGACY_DEFAULT_OVERLAY_HEIGHT_DP
    if (!sizeCustomized && isLegacyDefault) {
        return defaultOverlaySizeDp(screenWidthDp, screenHeightDp)
    }
    val availableWidth = (screenWidthDp - SCREEN_MARGIN_DP)
        .coerceAtLeast(CaptionSettings.MIN_OVERLAY_WIDTH_DP)
    val availableHeight = (screenHeightDp - SCREEN_MARGIN_DP)
        .coerceAtLeast(CaptionSettings.MIN_OVERLAY_HEIGHT_DP)
    return OverlaySizeDp(
        widthDp = savedWidthDp
            .coerceAtLeast(CaptionSettings.MIN_OVERLAY_WIDTH_DP)
            .coerceAtMost(availableWidth),
        heightDp = savedHeightDp
            .coerceAtLeast(CaptionSettings.MIN_OVERLAY_HEIGHT_DP)
            .coerceAtMost(availableHeight)
    )
}

/**
 * Keep the whole overlay on screen. The stored default position (60,220
 * px) would push a 92%-of-screen overlay off the right edge, and a
 * hand-dragged position can be off-screen after a rotation, so the shown
 * position is always clamped into the display. Like the size clamp this
 * is display-only: nothing is persisted until the user drags again.
 */
fun clampOverlayPositionPx(
    xPx: Int,
    yPx: Int,
    overlayWidthPx: Int,
    overlayHeightPx: Int,
    screenWidthPx: Int,
    screenHeightPx: Int
): Pair<Int, Int> {
    val maxX = (screenWidthPx - overlayWidthPx).coerceAtLeast(0)
    val maxY = (screenHeightPx - overlayHeightPx).coerceAtLeast(0)
    return xPx.coerceIn(0, maxX) to yPx.coerceIn(0, maxY)
}

/**
 * Whether a new committed-caption body should pull the scroll view to
 * its tail. Only committed text counts: live partials change several
 * times a second in their fixed slot and must never yank the body away
 * from history the user scrolled up to read, but the moment a sentence
 * commits, the newest translation has to be visible.
 */
fun shouldScrollOverlayToTail(previousCommittedText: String?, newCommittedText: String): Boolean =
    previousCommittedText != newCommittedText

/**
 * Whether the reader is sitting at the tail, within a finger's worth of
 * slack. This is what decides if a shrinking viewport may move the scroll
 * position: someone at the newest caption should stay on it when a status
 * line grows the header, and someone reading history shouldn't be moved
 * at all.
 */
fun isOverlayAtTail(
    scrollYPx: Int,
    contentHeightPx: Int,
    viewportHeightPx: Int,
    tolerancePx: Int,
    lastLineTopPx: Int? = null
): Boolean = scrollYPx >=
    overlayTailScrollYPx(contentHeightPx, viewportHeightPx, lastLineTopPx) - tolerancePx

/**
 * Scroll offset that puts the last line of content at the viewport bottom.
 *
 * [lastLineTopPx] matters when the user has dragged the overlay small.
 * The caption view carries a generous bottom inset (it keeps the last
 * line clear of the resize handle), and scrolling to the padded content
 * bottom spends that inset out of the viewport first. Device
 * verification on 2026-12-17 caught the result at 240x140dp: the header
 * and the original slot left a roughly 31dp body, so a 27dp line plus
 * its 18dp inset didn't fit and the newest translation arrived with its
 * top sliced off. The tail therefore never scrolls past the last line's
 * own top — a roomy overlay still gets its clearance, and a small one
 * gives the clearance up before it gives up glyphs.
 */
fun overlayTailScrollYPx(
    contentHeightPx: Int,
    viewportHeightPx: Int,
    lastLineTopPx: Int? = null
): Int {
    val tail = (contentHeightPx - viewportHeightPx).coerceAtLeast(0)
    if (lastLineTopPx == null) return tail
    return tail.coerceAtMost(lastLineTopPx.coerceAtLeast(0))
}
