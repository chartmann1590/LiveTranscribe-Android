package com.charles.livecaptionn

import com.charles.livecaptionn.service.CaptionErrors
import com.charles.livecaptionn.service.CaptionRuntimeState
import com.charles.livecaptionn.service.CaptionRuntimeStore
import com.charles.livecaptionn.speech.RecognitionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionRuntimeStoreTest {

    @Test
    fun initialState_isDefault() {
        val store = CaptionRuntimeStore()
        val state = store.state.value
        assertEquals("", state.originalText)
        assertEquals("", state.translatedText)
        assertEquals(emptyList<Any>(), state.transcriptLines)
        assertEquals(RecognitionStatus.IDLE, state.status)
        assertFalse(state.running)
        assertFalse(state.paused)
        assertNull(state.lastError)
    }

    @Test
    fun update_changesState() {
        val store = CaptionRuntimeStore()
        store.update { it.copy(running = true, status = RecognitionStatus.LISTENING) }
        assertTrue(store.state.value.running)
        assertEquals(RecognitionStatus.LISTENING, store.state.value.status)
    }

    @Test
    fun update_preservesOtherFields() {
        val store = CaptionRuntimeStore()
        store.update { it.copy(originalText = "hello") }
        store.update { it.copy(translatedText = "xin chao") }
        assertEquals("hello", store.state.value.originalText)
        assertEquals("xin chao", store.state.value.translatedText)
    }

    @Test
    fun update_toDefault_resetsState() {
        val store = CaptionRuntimeStore()
        store.update { it.copy(running = true, originalText = "test") }
        store.update { CaptionRuntimeState() }
        assertFalse(store.state.value.running)
        assertEquals("", store.state.value.originalText)
    }

    // The 2026-12-17 sweep: after granting overlay access in system
    // settings and returning, the control card still showed the permission
    // error even though both rows were checked and Start worked.
    @Test
    fun clearOverlayPermissionError_grantedOnReturn_clearsErrorAndStatus() {
        val failed = CaptionRuntimeState(
            status = RecognitionStatus.ERROR,
            running = false,
            lastError = CaptionErrors.OVERLAY_PERMISSION_REQUIRED
        )
        val cleared = CaptionErrors.clearOverlayPermissionError(failed, overlayPermissionGranted = true)
        assertNull(cleared.lastError)
        assertEquals(RecognitionStatus.IDLE, cleared.status)
    }

    @Test
    fun clearOverlayPermissionError_stillNotGranted_keepsError() {
        val failed = CaptionRuntimeState(
            status = RecognitionStatus.ERROR,
            lastError = CaptionErrors.OVERLAY_PERMISSION_REQUIRED
        )
        assertEquals(failed, CaptionErrors.clearOverlayPermissionError(failed, false))
    }

    @Test
    fun clearOverlayPermissionError_otherError_isLeftAlone() {
        val failed = CaptionRuntimeState(
            status = RecognitionStatus.ERROR,
            lastError = "System-audio capture permission was not granted."
        )
        assertEquals(failed, CaptionErrors.clearOverlayPermissionError(failed, true))
    }

    @Test
    fun clearOverlayPermissionError_runningSession_keepsServiceStatus() {
        val running = CaptionRuntimeState(
            status = RecognitionStatus.ERROR,
            running = true,
            originalText = "hello",
            lastError = CaptionErrors.OVERLAY_PERMISSION_REQUIRED
        )
        val cleared = CaptionErrors.clearOverlayPermissionError(running, true)
        assertNull(cleared.lastError)
        assertEquals(RecognitionStatus.ERROR, cleared.status)
        assertEquals("hello", cleared.originalText)
    }
}
