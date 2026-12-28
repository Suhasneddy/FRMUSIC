package com.unshoo.pixelmusic.ui.glancewidget

import org.junit.jupiter.api.Assertions.assertEquals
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
}
