package com.unshoo.pixelmusic.ui.glancewidget

import androidx.glance.GlanceId
import com.unshoo.pixelmusic.data.model.PlayerInfo
import com.unshoo.pixelmusic.data.model.VisualizerCustomization
import com.unshoo.pixelmusic.data.model.WidgetVisualizerOptions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CircularWidgetVisualizerTest {

    @Test
    fun `title cleanup accepts source labels and bracketed metadata prefixes`() {
        assertEquals("Song title", cleanWidgetTitle("YouTube: Song title"))
        assertEquals("Song title", cleanWidgetTitle("[Official Audio] - Song title"))
        assertEquals("Song title", cleanWidgetTitle("(Official Music Video) Song title"))
        assertEquals("Song title", cleanWidgetTitle("Song title"))
        assertEquals("", cleanWidgetTitle(""))
    }

    @Test
    fun `title cleanup leaves long and unusual titles intact for the controlled ellipsis`() {
        val longTitle = "A Very Long Midnight Drive Song Title That Must Not Break Composition"
        assertEquals(longTitle, cleanWidgetTitle("  $longTitle  "))
        assertEquals("", cleanWidgetTitle("   "))
        assertEquals("Song", cleanWidgetTitle("YouTube:   Song"))
        assertEquals("Song (Live)", cleanWidgetTitle("[Official Music Video] Song (Live)"))
    }

    @Test
    fun `widget title fitting only adds an ellipsis when necessary`() {
        assertEquals("Midnight Drive", fitWidgetTitle("Midnight Drive", maxChars = 20))
        assertEquals("Midnight Drive", fitWidgetTitle("  Midnight Drive  ", maxChars = 14))
        assertEquals("Midnight Dr…", fitWidgetTitle("Midnight Drive", maxChars = 12))
        assertEquals("Midni…", fitWidgetTitle("Midnight Drive", maxChars = 6))
        assertEquals("", fitWidgetTitle("   ", maxChars = 12))
        assertEquals("A…", fitWidgetTitle("A much longer title", maxChars = 1))
    }

    @Test
    fun `title budget scales with available width and font size`() {
        assertTrue(maxTitleChars(140f, 10f) > maxTitleChars(100f, 10f))
        assertTrue(maxTitleChars(140f, 10f) > maxTitleChars(140f, 14f))
        assertEquals(12, maxTitleChars(0f, 10f, minimum = 12))
        assertEquals(12, maxTitleChars(100f, 0f, minimum = 12))
    }

    @Test
    fun `compact widget keeps all three controls even when song text is hidden`() {
        // The reported Motorola placement was roughly a 175 dp circle.
        assertTrue(widgetShowsThreeControls(circleSizeDp = 175f, hasTrack = true))
        assertTrue(widgetShowsThreeControls(circleSizeDp = 150f, hasTrack = true))
        assertFalse(widgetShowsThreeControls(circleSizeDp = 175f, hasTrack = false))
        assertFalse(widgetShowsThreeControls(circleSizeDp = 149f, hasTrack = true))

        assertFalse(widgetShowsSongText(circleSizeDp = 175f))
        assertTrue(widgetShowsSongText(circleSizeDp = 260f))
        assertFalse(widgetShowsSongText(circleSizeDp = 259f))
    }

    @Test
    fun `waveform is deterministic for track and changes when track changes`() {
        val firstTrack = (0 until 20).map {
            circularWidgetBarLength(profileSeed = 42, index = it, isPlaying = true, positionMs = 0L)
        }
        val sameTrack = (0 until 20).map {
            circularWidgetBarLength(profileSeed = 42, index = it, isPlaying = true, positionMs = 0L)
        }
        val nextTrack = (0 until 20).map {
            circularWidgetBarLength(profileSeed = 84, index = it, isPlaying = true, positionMs = 0L)
        }

        assertTrue(firstTrack == sameTrack)
        assertNotEquals(firstTrack, nextTrack)
    }

    @Test
    fun `paused waveform is subdued`() {
        val playing = circularWidgetBarLength(profileSeed = 42, index = 3, isPlaying = true, positionMs = 6_000L)
        val paused = circularWidgetBarLength(profileSeed = 42, index = 3, isPlaying = false, positionMs = 6_000L)

        assertTrue(paused < playing)
    }

    @Test
    fun `waveform is empty when there is no track`() {
        val barLength = circularWidgetBarLength(
            profileSeed = 42,
            index = 3,
            isPlaying = true,
            positionMs = 6_000L,
            hasTrack = false
        )

        assertTrue(barLength == 0f)
    }

    @Test
    fun `transient frame store keeps each widget's latest frame and clears cleanly`() {
        val firstWidget = object : GlanceId {}
        val secondWidget = object : GlanceId {}
        val firstFrame = PlayerInfo(
            songTitle = "First",
            spectrumElapsedMs = 100L,
            visualizerOptions = WidgetVisualizerOptions(
                customization = VisualizerCustomization(
                    preset = VisualizerCustomization.PRESET_GOLD
                )
            )
        )
        val secondFrame = PlayerInfo(songTitle = "Second", spectrumElapsedMs = 200L)
        CircularWidgetFrameStore.clear()

        CircularWidgetFrameStore.put(firstWidget, firstFrame)
        CircularWidgetFrameStore.put(secondWidget, secondFrame)

        assertEquals(firstFrame, CircularWidgetFrameStore.get(firstWidget))
        assertEquals(secondFrame, CircularWidgetFrameStore.get(secondWidget))
        assertTrue(CircularWidgetFrameStore.contains(firstWidget))

        CircularWidgetFrameStore.remove(firstWidget)
        assertFalse(CircularWidgetFrameStore.contains(firstWidget))
        assertNull(CircularWidgetFrameStore.get(firstWidget))
        assertEquals(secondFrame, CircularWidgetFrameStore.get(secondWidget))

        CircularWidgetFrameStore.clear()
        assertNull(CircularWidgetFrameStore.get(secondWidget))
    }
}
