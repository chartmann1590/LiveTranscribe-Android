package com.charles.livecaptionn

import com.charles.livecaptionn.translation.TRANSIENT_STATUS_MS
import com.charles.livecaptionn.translation.TranslationStatus
import com.charles.livecaptionn.translation.expireTransientStatus
import com.charles.livecaptionn.translation.translationModelDownloadingMessage
import com.charles.livecaptionn.translation.translationModelReadyMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The sweep noted the control card showing "Downloading <language>
 * translation model…" and then simply clearing it, so a finished download
 * looked exactly like an abandoned one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TranslationModelReadyTest {

    @Test
    fun readyMessage_namesWhatDownloaded() {
        assertEquals(
            "Spanish translation model ready.",
            translationModelReadyMessage(listOf("Spanish"))
        )
        assertEquals(
            "Spanish & English translation models ready.",
            translationModelReadyMessage(listOf("Spanish", "English"))
        )
        // The downloading wording the sweep saw is unchanged.
        assertEquals(
            "Downloading Spanish translation model…",
            translationModelDownloadingMessage(listOf("Spanish"))
        )
        assertEquals(
            "Downloading Spanish & English translation models…",
            translationModelDownloadingMessage(listOf("Spanish", "English"))
        )
    }

    @Test
    fun readyNote_takesItselfAway() = runTest {
        val flow = MutableStateFlow(
            TranslationStatus(message = "Thai translation model ready.", transient = true)
        )
        expireTransientStatus(this, flow)

        advanceTimeBy(TRANSIENT_STATUS_MS - 1)
        runCurrent()
        assertEquals("Thai translation model ready.", flow.value.message)

        advanceTimeBy(1)
        runCurrent()
        assertNull(flow.value.message)
        assertEquals(TranslationStatus(), flow.value)
    }

    @Test
    fun readyNote_doesNotClearAnErrorThatReplacedIt() = runTest {
        val flow = MutableStateFlow(
            TranslationStatus(message = "Thai translation model ready.", transient = true)
        )
        expireTransientStatus(this, flow)
        val error = TranslationStatus(message = "Translation timed out.", isError = true)
        flow.value = error

        advanceTimeBy(TRANSIENT_STATUS_MS + 1_000)
        runCurrent()
        assertEquals(error, flow.value)
    }

    @Test
    fun nonTransientStatus_isNeverExpired() = runTest {
        val downloading = TranslationStatus(
            downloading = true,
            message = "Downloading Thai translation model…"
        )
        val flow = MutableStateFlow(downloading)
        expireTransientStatus(this, flow)

        advanceTimeBy(TRANSIENT_STATUS_MS * 3)
        runCurrent()
        assertEquals(downloading, flow.value)
    }
}
