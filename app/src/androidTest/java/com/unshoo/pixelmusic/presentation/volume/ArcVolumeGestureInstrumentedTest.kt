package com.unshoo.pixelmusic.presentation.volume

import android.media.AudioManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.unshoo.pixelmusic.data.service.MediaVolumeController
import com.unshoo.pixelmusic.presentation.components.ArcVolumeEntryPoint
import dagger.hilt.android.EntryPointAccessors
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.cos
import kotlin.math.sin

/**
 * Drives the real Compose pointer path on the dedicated arc dial, which is the interactive
 * surface opened by the widget's upper-ring tap. The same recognizer is embedded in Now Playing.
 */
@RunWith(AndroidJUnit4::class)
class ArcVolumeGestureInstrumentedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ArcVolumeActivity>()

    private val targetContext = InstrumentationRegistry.getInstrumentation().targetContext

    private val controller: MediaVolumeController
        get() = EntryPointAccessors.fromApplication(
            targetContext.applicationContext,
            ArcVolumeEntryPoint::class.java
        ).mediaVolumeController()

    @Test
    fun leftToRightUpperArcIncreasesRealMediaVolume() {
        val mediaVolume = controller
        val baseline = mediaVolume.setVolume(0.40f)
        composeRule.waitForIdle()
        val before = mediaVolume.volume.value

        arcSwipe(startAngleDegrees = -170f, endAngleDegrees = -10f)
        composeRule.waitForIdle()

        assertThat(mediaVolume.volume.value).isGreaterThan(before + 0.08f)
        assertThat(baseline).isWithin(0.001f).of(0.40f)
    }

    @Test
    fun rightToLeftUpperArcDecreasesRealMediaVolume() {
        val mediaVolume = controller
        mediaVolume.setVolume(0.65f)
        composeRule.waitForIdle()
        val before = mediaVolume.volume.value

        arcSwipe(startAngleDegrees = -10f, endAngleDegrees = -170f)
        composeRule.waitForIdle()

        assertThat(mediaVolume.volume.value).isLessThan(before - 0.08f)
    }

    @Test
    fun straightHorizontalSwipeAcrossTopDoesNotChangeVolume() {
        val mediaVolume = controller
        mediaVolume.setVolume(0.50f)
        composeRule.waitForIdle()
        val before = mediaVolume.volume.value

        composeRule.onNodeWithContentDescription(DIAL_DESCRIPTION).performTouchInput {
            val half = visibleSize.width / 2f
            val gestureRadius = half * 0.84f
            val y = center.y - half * 0.72f
            val startX = center.x - half * 0.4f
            val endX = center.x + half * 0.4f
            down(Offset(startX, y))
            for (step in 1..18) {
                moveTo(
                    Offset(startX + (endX - startX) * step / 18f, y),
                    delayMillis = 18L
                )
            }
            up()
        }
        composeRule.waitForIdle()

        assertThat(mediaVolume.volume.value).isWithin(0.0001f).of(before)
    }

    private fun arcSwipe(startAngleDegrees: Float, endAngleDegrees: Float) {
        composeRule.onNodeWithContentDescription(DIAL_DESCRIPTION).performTouchInput {
            val half = visibleSize.width / 2f
            val gestureRadius = half * 0.84f
            fun pointAt(angleDegrees: Float): Offset {
                val radians = Math.toRadians(angleDegrees.toDouble())
                return Offset(
                    x = center.x + cos(radians).toFloat() * gestureRadius,
                    y = center.y + sin(radians).toFloat() * gestureRadius
                )
            }
            val direction = if (endAngleDegrees >= startAngleDegrees) 1f else -1f
            down(pointAt(startAngleDegrees))
            var angle = startAngleDegrees
            while ((endAngleDegrees - angle) * direction > 0.1f) {
                angle = (angle + direction * 5f).let {
                    if ((endAngleDegrees - it) * direction < 0f) endAngleDegrees else it
                }
                moveTo(pointAt(angle), delayMillis = 16L)
            }
            up()
        }
    }

    private companion object {
        const val DIAL_DESCRIPTION =
            "Volume dial. Slide along the upper arc to adjust volume."
    }
}
