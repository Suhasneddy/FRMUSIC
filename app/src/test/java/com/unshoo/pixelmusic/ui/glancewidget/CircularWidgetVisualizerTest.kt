package com.unshoo.pixelmusic.ui.glancewidget

import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CircularWidgetVisualizerTest {

    @Test
    fun `waveform changes with playback progress`() {
        val initial = (0 until 20).map {
            circularWidgetBarLength(profileSeed = 42, index = it, isPlaying = true, positionMs = 0L)
        }
        val advanced = (0 until 20).map {
            circularWidgetBarLength(profileSeed = 42, index = it, isPlaying = true, positionMs = 3_000L)
        }

        assertNotEquals(initial, advanced)
    }

    @Test
    fun `paused waveform is subdued`() {
        val playing = circularWidgetBarLength(profileSeed = 42, index = 3, isPlaying = true, positionMs = 6_000L)
        val paused = circularWidgetBarLength(profileSeed = 42, index = 3, isPlaying = false, positionMs = 6_000L)

        assertTrue(paused < playing)
    }
}
