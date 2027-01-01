package com.charles.livecaptionn

import com.charles.livecaptionn.overlay.isOverlayWindowDenial
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [isOverlayWindowDenial], the predicate that decides
 * whether a failure during WindowManager.addView() is a recoverable
 * overlay denial (Crashlytics issue #293: "permission denied for
 * window type 2038") or a real bug that must be rethrown.
 *
 * The predicate takes two plain values: whether the caught throwable
 * was a BadTokenException, and the window type being attached. This
 * keeps the decision logic testable on the local JVM without Android
 * runtime classes.
 */
class OverlayAttachDenialTest {

    @Test
    fun `bad token on overlay window type is a denial`() {
        assertTrue(
            "BadTokenException on TYPE_APPLICATION_OVERLAY must be treated as a denial",
            isOverlayWindowDenial(isBadToken = true, windowType = 2038)
        )
    }

    @Test
    fun `bad token on phone window type is not a denial`() {
        assertFalse(
            "BadTokenException on a non-overlay window type must be rethrown",
            isOverlayWindowDenial(isBadToken = true, windowType = 2003) // TYPE_PHONE
        )
    }

    @Test
    fun `bad token with unknown window type is not a denial`() {
        assertFalse(
            "BadTokenException without a known window type must be rethrown",
            isOverlayWindowDenial(isBadToken = true, windowType = null)
        )
    }

    @Test
    fun `other exception on overlay window type is not a denial`() {
        assertFalse(
            "Non-BadTokenException must be rethrown even on overlay window type",
            isOverlayWindowDenial(isBadToken = false, windowType = 2038)
        )
    }

    @Test
    fun `overlay window type constant matches crash report`() {
        // Crashlytics issue #293 reports "permission denied for window
        // type 2038"; TYPE_APPLICATION_OVERLAY must equal 2038 so the
        // predicate matches the real crash.
        assertTrue(
            "TYPE_APPLICATION_OVERLAY must be 2038",
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY == 2038
        )
    }
}
