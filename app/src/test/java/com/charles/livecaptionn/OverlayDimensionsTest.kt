package com.charles.livecaptionn

import com.charles.livecaptionn.settings.CaptionSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayDimensionsTest {

    // 320x180 is no longer the displayed default — it clipped its own
    // translation in the 2026-12-17 UI sweep. It survives only as the
    // "never resized" sentinel that OverlaySizing replaces with a
    // screen-relative size (see OverlaySizingTest), so these values must
    // not drift or existing installs stop being recognized.
    @Test
    fun storedDefaultWidth_isLegacySentinel320dp() {
        assertEquals(320, CaptionSettings().overlayWidthDp)
        assertEquals(320, CaptionSettings.LEGACY_DEFAULT_OVERLAY_WIDTH_DP)
    }

    @Test
    fun storedDefaultHeight_isLegacySentinel180dp() {
        assertEquals(180, CaptionSettings().overlayHeightDp)
        assertEquals(180, CaptionSettings.LEGACY_DEFAULT_OVERLAY_HEIGHT_DP)
    }

    @Test
    fun freshSettings_sizeIsNotCustomized() {
        assertEquals(false, CaptionSettings().overlaySizeCustomized)
    }

    @Test
    fun minOverlayWidth_isLessThanDefault() {
        assertTrue(CaptionSettings.MIN_OVERLAY_WIDTH_DP < CaptionSettings.DEFAULT_OVERLAY_WIDTH_DP)
    }

    @Test
    fun minOverlayHeight_isLessThanDefault() {
        assertTrue(CaptionSettings.MIN_OVERLAY_HEIGHT_DP < CaptionSettings.DEFAULT_OVERLAY_HEIGHT_DP)
    }

    @Test
    fun copy_overlayDimensions_areIndependent() {
        val original = CaptionSettings()
        val modified = original.copy(overlayWidthDp = 500, overlayHeightDp = 300)
        assertEquals(500, modified.overlayWidthDp)
        assertEquals(300, modified.overlayHeightDp)
        assertEquals(320, original.overlayWidthDp)
        assertEquals(180, original.overlayHeightDp)
    }
}
