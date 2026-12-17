package com.charles.livecaptionn

import com.charles.livecaptionn.overlay.OverlaySizeDp
import com.charles.livecaptionn.overlay.clampOverlayPositionPx
import com.charles.livecaptionn.overlay.isOverlayAtTail
import com.charles.livecaptionn.overlay.defaultOverlaySizeDp
import com.charles.livecaptionn.overlay.overlayTailScrollYPx
import com.charles.livecaptionn.overlay.resolveOverlaySizeDp
import com.charles.livecaptionn.overlay.shouldScrollOverlayToTail
import com.charles.livecaptionn.settings.CaptionSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 2026-12-17 UI sweep found the default 320x180dp overlay clipping its
 * own translation after four sentences. These tests pin the replacement:
 * a screen-relative default for anyone who never resized, and the user's
 * exact hand-dragged size for anyone who did.
 */
class OverlaySizingTest {

    // Pixel 8 Pro from the sweep: 1008x2244px at 2.625 density.
    private val phoneWidthDp = 384
    private val phoneHeightDp = 854

    @Test
    fun defaultSize_portraitPhone_fitsHeaderLiveSlotAndSeveralLines() {
        val size = defaultOverlaySizeDp(phoneWidthDp, phoneHeightDp)
        assertEquals(OverlaySizeDp(353, 342), size)

        // Rough budget at the default 20sp: padding 20 + header 32 +
        // two-line original slot ~50 leaves well over six 27dp lines of
        // committed translation. The old 180dp default left under one.
        val bodyDp = size.heightDp - 20 - 32 - 50
        assertTrue("body should hold 6+ lines, was ${bodyDp}dp", bodyDp >= 6 * 27)
    }

    @Test
    fun defaultSize_neverExceedsScreen() {
        val screens = listOf(
            240 to 320, 320 to 640, 384 to 854, 411 to 891,
            854 to 384, 800 to 1280, 1280 to 800, 1920 to 1200
        )
        for ((w, h) in screens) {
            val size = defaultOverlaySizeDp(w, h)
            assertTrue("$w x $h width ${size.widthDp}", size.widthDp <= w)
            assertTrue("$w x $h height ${size.heightDp}", size.heightDp <= h)
            assertTrue(size.widthDp >= CaptionSettings.MIN_OVERLAY_WIDTH_DP)
            assertTrue(size.heightDp >= CaptionSettings.MIN_OVERLAY_HEIGHT_DP)
        }
    }

    @Test
    fun defaultSize_landscapePhone_readableWithoutSwallowingVideo() {
        val size = defaultOverlaySizeDp(854, 384)
        assertEquals(560, size.widthDp) // capped, not 92% of a wide screen
        assertEquals(223, size.heightDp)
        assertTrue(size.heightDp < 384 * 2 / 3)
    }

    @Test
    fun defaultSize_tablet_isCapped() {
        assertEquals(OverlaySizeDp(560, 400), defaultOverlaySizeDp(1280, 1600))
    }

    @Test
    fun defaultSize_smallPhone_stillBeatsLegacyHeight() {
        val size = defaultOverlaySizeDp(320, 640)
        assertTrue(size.heightDp > CaptionSettings.LEGACY_DEFAULT_OVERLAY_HEIGHT_DP)
        assertTrue(size.widthDp <= 320)
    }

    @Test
    fun resolve_freshInstall_getsScreenRelativeDefault() {
        val defaults = CaptionSettings()
        val size = resolveOverlaySizeDp(
            phoneWidthDp, phoneHeightDp,
            defaults.overlayWidthDp, defaults.overlayHeightDp,
            sizeCustomized = defaults.overlaySizeCustomized
        )
        assertEquals(defaultOverlaySizeDp(phoneWidthDp, phoneHeightDp), size)
    }

    @Test
    fun resolve_legacyDefaultOnDisk_isUpgraded() {
        // The DataStore writes every field on every update, so existing
        // installs hold an explicit 320x180 even if the handle was never
        // touched. That must not pin them to the clipping size forever.
        val size = resolveOverlaySizeDp(phoneWidthDp, phoneHeightDp, 320, 180, sizeCustomized = false)
        assertEquals(OverlaySizeDp(353, 342), size)
    }

    @Test
    fun resolve_legacyHandDraggedSize_isRespected() {
        // Any non-default size from before the flag could only have come
        // from the resize handle.
        val size = resolveOverlaySizeDp(phoneWidthDp, phoneHeightDp, 360, 300, sizeCustomized = false)
        assertEquals(OverlaySizeDp(360, 300), size)
    }

    @Test
    fun resolve_customizedSize_winsEvenWhenSmall() {
        // Including a deliberate drag back to the old default: once the
        // flag is set, the screen-relative default never overrides it.
        assertEquals(
            OverlaySizeDp(320, 180),
            resolveOverlaySizeDp(phoneWidthDp, phoneHeightDp, 320, 180, sizeCustomized = true)
        )
        assertEquals(
            OverlaySizeDp(240, 140),
            resolveOverlaySizeDp(phoneWidthDp, phoneHeightDp, 240, 140, sizeCustomized = true)
        )
    }

    @Test
    fun resolve_customizedSizeBelowReadableFloor_isRaisedToFloor() {
        // The fixed chrome (padding + header + two-line original slot)
        // takes about 109dp at the default text size, so a stored 100dp
        // height has no caption body at all. Respecting a hand-dragged
        // size stops where the overlay stops being an overlay.
        assertEquals(
            OverlaySizeDp(200, CaptionSettings.MIN_OVERLAY_HEIGHT_DP),
            resolveOverlaySizeDp(phoneWidthDp, phoneHeightDp, 200, 100, sizeCustomized = true)
        )
    }

    @Test
    fun resolve_customizedSize_clampedToCurrentScreenForDisplay() {
        // A tall portrait size shown in landscape: display clamps, the
        // stored value is untouched so rotating back restores it.
        val size = resolveOverlaySizeDp(854, 384, 360, 700, sizeCustomized = true)
        assertEquals(360, size.widthDp)
        assertEquals(368, size.heightDp)
    }

    @Test
    fun resolve_corruptTinySize_flooredAtMinimum() {
        val size = resolveOverlaySizeDp(phoneWidthDp, phoneHeightDp, 10, 5, sizeCustomized = true)
        assertEquals(CaptionSettings.MIN_OVERLAY_WIDTH_DP, size.widthDp)
        assertEquals(CaptionSettings.MIN_OVERLAY_HEIGHT_DP, size.heightDp)
    }

    @Test
    fun clampPosition_defaultPositionCannotPushWideOverlayOffScreen() {
        // Stored default (60,220)px with a 353dp overlay on a 1008px screen.
        val (x, y) = clampOverlayPositionPx(60, 220, 927, 898, 1008, 2244)
        assertEquals(60, x) // 60 + 927 = 987, still inside
        assertEquals(220, y)

        val (x2, _) = clampOverlayPositionPx(400, 220, 927, 898, 1008, 2244)
        assertEquals(81, x2)
    }

    @Test
    fun clampPosition_offScreenAfterRotation_comesBack() {
        val (x, y) = clampOverlayPositionPx(900, 2000, 800, 500, 1008, 2244)
        assertEquals(208, x)
        assertEquals(1744, y)
        assertEquals(0 to 0, clampOverlayPositionPx(-50, -80, 800, 500, 1008, 2244))
    }

    @Test
    fun clampPosition_overlayBiggerThanScreen_pinsToOrigin() {
        assertEquals(0 to 0, clampOverlayPositionPx(100, 100, 2000, 3000, 1008, 2244))
    }

    @Test
    fun shouldScroll_onlyWhenCommittedTextChanges() {
        assertTrue(shouldScrollOverlayToTail(null, "…"))
        assertTrue(shouldScrollOverlayToTail("Hello.", "Hello.\nGood morning."))
        // Live partials don't change the committed body, so they must never
        // yank it away from history the user scrolled up to read.
        assertFalse(shouldScrollOverlayToTail("Hello.", "Hello."))
    }

    @Test
    fun tailScrollY_putsLastLineAtViewportBottom() {
        assertEquals(600, overlayTailScrollYPx(contentHeightPx = 1000, viewportHeightPx = 400))
        assertEquals(0, overlayTailScrollYPx(contentHeightPx = 300, viewportHeightPx = 400))
        assertEquals(0, overlayTailScrollYPx(contentHeightPx = 400, viewportHeightPx = 400))
    }

    @Test
    fun tailScrollY_smallViewport_neverScrollsPastLastLineTop() {
        // The device case from 2026-12-17: a 240x140dp hand-dragged
        // overlay leaves a ~31dp (70px) body. The last line is ~27dp
        // (61px) and carries an 18dp (41px) bottom inset, so scrolling
        // to the padded content bottom sliced the top off the newest
        // translation. The tail stops at the line's own top instead.
        val content = 1000
        val lastLineTop = content - 41 - 61
        assertEquals(lastLineTop, overlayTailScrollYPx(content, 70, lastLineTop))
        // A roomy viewport keeps the full bottom clearance.
        assertEquals(600, overlayTailScrollYPx(content, 400, lastLineTop))
        // Everything fits: nothing to scroll either way.
        assertEquals(0, overlayTailScrollYPx(300, 400, 200))
    }

    @Test
    fun atTail_smallViewport_lastLineTopCountsAsTail() {
        // The reader parked on the newest line of a small overlay sits
        // above the padded content bottom. A header that grows must
        // still recognize them as being at the tail.
        val lastLineTop = 898
        assertTrue(isOverlayAtTail(lastLineTop, 1000, 70, tolerancePx = 27, lastLineTopPx = lastLineTop))
        assertFalse(isOverlayAtTail(200, 1000, 70, tolerancePx = 27, lastLineTopPx = lastLineTop))
    }

    @Test
    fun atTail_trueAtBottomAndWithinSlack_falseInHistory() {
        // 1000px of captions in a 400px viewport: the tail sits at 600.
        assertTrue(isOverlayAtTail(600, 1000, 400, tolerancePx = 30))
        assertTrue(isOverlayAtTail(575, 1000, 400, tolerancePx = 30))
        assertFalse(isOverlayAtTail(200, 1000, 400, tolerancePx = 30))
        // Everything fits, so the reader is trivially on the newest line.
        assertTrue(isOverlayAtTail(0, 300, 400, tolerancePx = 30))
    }
}
