package com.charles.livecaptionn

import com.charles.livecaptionn.overlay.OverlayUiState
import com.charles.livecaptionn.overlay.computeOverlayTextDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayTextDisplayTest {

    @Test
    fun computeOverlayTextDisplay_transcribingAndTranslating_showsBothDistinctly() {
        val ui = OverlayUiState(
            originalText = "Good morning everyone",
            transcriptText = "Chào buổi sáng mọi người",
            showOriginal = true,
            textSizeSp = 20f
        )
        val display = computeOverlayTextDisplay(ui)

        assertTrue(display.showOriginal)
        assertEquals("Good morning everyone", display.originalText)
        assertEquals("Chào buổi sáng mọi người", display.translatedText)
        assertEquals(20f, display.translatedTextSizeSp, 0.01f)
        assertEquals(16.4f, display.originalTextSizeSp, 0.01f)
    }

    @Test
    fun computeOverlayTextDisplay_showOriginalDisabled_hidesOriginal() {
        val ui = OverlayUiState(
            originalText = "Good morning",
            transcriptText = "Chào buổi sáng",
            showOriginal = false
        )
        val display = computeOverlayTextDisplay(ui)

        assertFalse(display.showOriginal)
        assertEquals("Chào buổi sáng", display.translatedText)
    }

    @Test
    fun computeOverlayTextDisplay_blankOriginal_hidesOriginal() {
        val ui = OverlayUiState(
            originalText = "",
            transcriptText = "Chào buổi sáng",
            showOriginal = true
        )
        val display = computeOverlayTextDisplay(ui)

        assertFalse(display.showOriginal)
    }

    @Test
    fun computeOverlayTextDisplay_pendingTranslation_showsEllipsisForTranslated() {
        val ui = OverlayUiState(
            originalText = "Listening to audio...",
            transcriptText = "",
            showOriginal = true
        )
        val display = computeOverlayTextDisplay(ui)

        assertTrue(display.showOriginal)
        assertEquals("Listening to audio...", display.originalText)
        assertEquals("…", display.translatedText)
    }

    @Test
    fun computeOverlayTextDisplay_identicalText_avoidsDuplication() {
        val ui = OverlayUiState(
            originalText = "Hello world",
            transcriptText = "Hello world",
            showOriginal = true
        )
        val display = computeOverlayTextDisplay(ui)

        assertFalse("Identical text should not be duplicated on the overlay", display.showOriginal)
        assertEquals("Hello world", display.translatedText)
    }

    @Test
    fun computeOverlayTextDisplay_identicalTextCaseInsensitive_avoidsDuplication() {
        val ui = OverlayUiState(
            originalText = "Hello World  ",
            transcriptText = "hello world",
            showOriginal = true
        )
        val display = computeOverlayTextDisplay(ui)

        assertFalse(display.showOriginal)
    }

    @Test
    fun computeOverlayTextDisplay_liveSplit_appliesToOriginalLine() {
        val ui = OverlayUiState(
            originalText = "hola como estas hoy",
            liveStableText = "hola como",
            liveUnstableText = "estas hoy",
            transcriptText = "Hello.",
            showOriginal = true
        )
        val display = computeOverlayTextDisplay(ui)

        assertTrue(display.showOriginal)
        assertEquals("hola como", display.originalStableText)
        assertEquals("estas hoy", display.originalUnstableText)
        // Original section doubles as the live line — no separate live slot.
        assertFalse(display.showLiveLine)
    }

    @Test
    fun computeOverlayTextDisplay_liveSlotUsed_whenOriginalHidden() {
        val ui = OverlayUiState(
            originalText = "hola como estas hoy",
            liveStableText = "hola como",
            liveUnstableText = "estas hoy",
            transcriptText = "Hello.",
            showOriginal = false
        )
        val display = computeOverlayTextDisplay(ui)

        assertFalse(display.showOriginal)
        assertTrue(display.showLiveLine)
        assertEquals("hola como", display.liveStableText)
        assertEquals("estas hoy", display.liveUnstableText)
    }

    @Test
    fun computeOverlayTextDisplay_staleLiveSplit_rendersOriginalSolid() {
        // Live split no longer matches the original (line finalized): the
        // whole original is stable, nothing is dimmed.
        val ui = OverlayUiState(
            originalText = "hola como estas",
            liveStableText = "hola",
            liveUnstableText = "como",
            transcriptText = "Hello, how are you",
            showOriginal = true
        )
        val display = computeOverlayTextDisplay(ui)

        assertEquals("hola como estas", display.originalStableText)
        assertEquals("", display.originalUnstableText)
    }

    @Test
    fun computeOverlayTextDisplay_textSizeScaling_clampsProperly() {
        // High text size clamped at 22sp
        val largeUi = OverlayUiState(textSizeSp = 36f)
        assertEquals(22f, computeOverlayTextDisplay(largeUi).originalTextSizeSp, 0.01f)

        // Low text size floored at 12sp
        val smallUi = OverlayUiState(textSizeSp = 10f)
        assertEquals(12f, computeOverlayTextDisplay(smallUi).originalTextSizeSp, 0.01f)
    }
}
