package com.charles.livecaptionn

import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.charles.livecaptionn.overlay.OverlayController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * When the phone refuses the caption window, the app must be told so instead of
 * crashing with a BadTokenException (Crashlytics, 1.0.20261130.1314).
 */
@RunWith(AndroidJUnit4::class)
class OverlayRefusedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as LiveCaptionApp

    private fun overlayPermission(mode: String) {
        val out = instrumentation.uiAutomation
            .executeShellCommand("appops set ${app.packageName} SYSTEM_ALERT_WINDOW $mode")
        ParcelFileDescriptor.AutoCloseInputStream(out).use { it.readBytes() }
    }

    private fun showOnMainThread(): Boolean {
        var shown = false
        instrumentation.runOnMainSync {
            val controller = OverlayController(
                context = app,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
                settingsRepository = app.container.settingsRepository,
                onPauseResume = {},
                onClose = {},
                onToggleMinimize = {}
            )
            shown = controller.show(60, 220, 320, 180)
            controller.hide()
        }
        return shown
    }

    @After
    fun restorePermission() = overlayPermission("default")

    @Test
    fun refusedWindow_isReportedNotThrown() {
        overlayPermission("deny")
        assertFalse(showOnMainThread())
    }

    @Test
    fun allowedWindow_isShown() {
        overlayPermission("allow")
        assertTrue(showOnMainThread())
    }
}
