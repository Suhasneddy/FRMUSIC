package com.unshoo.pixelmusic.presentation.volume

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.unshoo.pixelmusic.data.model.VisualizerCustomization
import com.unshoo.pixelmusic.data.preferences.UserPreferencesRepository
import com.unshoo.pixelmusic.data.preferences.VisualizerSettings
import com.unshoo.pixelmusic.data.service.MediaVolumeController
import com.unshoo.pixelmusic.data.volume.ArcColorSpectrum
import com.unshoo.pixelmusic.data.volume.DualArcGeometry
import com.unshoo.pixelmusic.presentation.components.ArcVolumeEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Drives the real Compose pointer path on the dual-arc control dialog opened by the widget's
 * upper-ring tap. Both arcs share one pointer classifier; these tests prove the radial bands are
 * independent and that hue changes never touch the real media stream.
 */
@RunWith(AndroidJUnit4::class)
class ArcVolumeGestureInstrumentedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ArcVolumeActivity>()

    private val targetContext = InstrumentationRegistry.getInstrumentation().targetContext

    private val entryPoint: ArcVolumeEntryPoint
        get() = EntryPointAccessors.fromApplication(
            targetContext.applicationContext,
            ArcVolumeEntryPoint::class.java
        )

    private val controller: MediaVolumeController
        get() = entryPoint.mediaVolumeController()

    private val repository: UserPreferencesRepository
        get() = entryPoint.userPreferencesRepository()

    @Before
    fun resetState() {
        runBlocking {
            repository.updateGestureVolumeSettings { it.copy(enabled = true) }
            repository.updateVisualizerSettings { settings ->
                settings.copy(
                    artworkColorsEnabled = true,
                    customization = settings.customization.copy(
                        preset = VisualizerCustomization.PRESET_AUTO,
                        manualHueDegrees = 0f
                    )
                )
            }
        }
        awaitSettings { it.customization.preset == VisualizerCustomization.PRESET_AUTO }
        composeRule.waitForIdle()
        controller.setVolume(0.5f)
        composeRule.waitForIdle()
    }

    @Test
    fun leftToRightUpperArcIncreasesRealMediaVolumeOnly() {
        controller.setVolume(0.40f)
        composeRule.waitForIdle()
        val before = controller.volume.value

        swipeAlongArc(
            radiusFraction = DualArcGeometry.VOLUME_RADIUS_FRACTION,
            startAngle = -170f,
            endAngle = -10f
        )
        composeRule.waitForIdle()

        assertThat(controller.volume.value).isGreaterThan(before + 0.08f)
        // The lower colour mode must be untouched by the upper arc.
        assertThat(settings().customization.preset)
            .isEqualTo(VisualizerCustomization.PRESET_AUTO)
    }

    @Test
    fun rightToLeftUpperArcDecreasesRealMediaVolume() {
        controller.setVolume(0.65f)
        composeRule.waitForIdle()
        val before = controller.volume.value

        swipeAlongArc(
            radiusFraction = DualArcGeometry.VOLUME_RADIUS_FRACTION,
            startAngle = -10f,
            endAngle = -170f
        )
        composeRule.waitForIdle()

        assertThat(controller.volume.value).isLessThan(before - 0.08f)
    }

    @Test
    fun straightHorizontalChordDoesNotChangeVolumeOrColour() {
        controller.setVolume(0.50f)
        composeRule.waitForIdle()
        val before = controller.volume.value

        composeRule.onNodeWithTag(DUAL_ARC_DIAL_TEST_TAG).performTouchInput {
            val half = visibleSize.width / 2f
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

        assertThat(controller.volume.value).isWithin(0.0001f).of(before)
        assertThat(settings().customization.preset)
            .isEqualTo(VisualizerCustomization.PRESET_AUTO)
    }

    @Test
    fun lowerArcLeftToRightSelectsHueWithoutChangingVolume() {
        controller.setVolume(0.50f)
        composeRule.waitForIdle()
        val before = controller.volume.value

        swipeAlongArc(
            radiusFraction = DualArcGeometry.COLOR_RADIUS_FRACTION,
            startAngle = -150f,
            endAngle = -72f
        )
        val persisted = awaitSettings {
            // Live preview writes can make Manual mode visible before the finger lifts. The
            // assertion is about the final committed selection, so wait for the final hue too.
            it.customization.preset == VisualizerCustomization.PRESET_MANUAL_HUE &&
                abs(it.customization.manualHueDegrees - 180f) < 1.5f
        }
        composeRule.waitForIdle()

        // -72° is progress 0.6 → hue 180° on the 0..300° spectrum.
        assertThat(persisted.customization.manualHueDegrees).isWithin(1.5f).of(180f)
        assertThat(persisted.customization.isManualHue).isTrue()
        assertThat(ArcColorSpectrum.hueName(persisted.customization.manualHueDegrees))
            .isEqualTo("Cyan")
        assertThat(controller.volume.value).isWithin(0.0001f).of(before)
    }

    @Test
    fun lowerArcRightToLeftWalksTheHueBackwards() {
        setManualHue(240f)
        controller.setVolume(0.50f)
        composeRule.waitForIdle()
        val before = controller.volume.value

        swipeAlongArc(
            radiusFraction = DualArcGeometry.COLOR_RADIUS_FRACTION,
            startAngle = -40f,
            endAngle = -120f
        )
        val persisted = awaitSettings {
            it.customization.preset == VisualizerCustomization.PRESET_MANUAL_HUE &&
                abs(it.customization.manualHueDegrees - 100f) < 2f
        }
        composeRule.waitForIdle()

        // -120° is progress 1/3 → hue 100°, a backwards step from the initial 240°.
        assertThat(persisted.customization.manualHueDegrees).isLessThan(240f)
        assertThat(persisted.customization.manualHueDegrees).isWithin(1.5f).of(100f)
        assertThat(controller.volume.value).isWithin(0.0001f).of(before)
    }

    @Test
    fun tapOnTheLowerArcSelectsThatHue() {
        controller.setVolume(0.50f)
        composeRule.waitForIdle()
        val before = controller.volume.value

        composeRule.onNodeWithTag(DUAL_ARC_DIAL_TEST_TAG).performTouchInput {
            val point = pointOnArc(-72f, DualArcGeometry.COLOR_RADIUS_FRACTION)
            down(point)
            advanceEventTime(48L)
            up()
        }
        val persisted = awaitSettings {
            // Live preview writes can make Manual mode visible before the finger lifts. The
            // assertion is about the final committed selection, so wait for the final hue too.
            it.customization.preset == VisualizerCustomization.PRESET_MANUAL_HUE &&
                abs(it.customization.manualHueDegrees - 180f) < 1.5f
        }
        composeRule.waitForIdle()

        assertThat(persisted.customization.manualHueDegrees).isWithin(1.5f).of(180f)
        assertThat(controller.volume.value).isWithin(0.0001f).of(before)
    }

    @Test
    fun wobblyUpperArcDragCrossingTheOldGapStillChangesVolume() {
        controller.setVolume(0.40f)
        composeRule.waitForIdle()
        val before = controller.volume.value

        // A fingertip is much wider than the painted gap. Start on the outer arc, then let the
        // contact path wobble 0.70–0.94R (including into the colour half) while the angle
        // progresses. This is the kind of sloppy input the v4.7 5% radial limit cancelled.
        composeRule.onNodeWithTag(DUAL_ARC_DIAL_TEST_TAG).performTouchInput {
            down(pointOnArc(-170f, 0.878f))
            advanceEventTime(16L)
            val radii = floatArrayOf(0.78f, 0.94f, 0.70f, 0.86f)
            var angle = -170f
            var step = 0
            while (angle < -10f - 0.01f) {
                angle = minOf(-10f, angle + 5f)
                moveTo(
                    pointOnArc(angle, radii[step % radii.size]),
                    delayMillis = 18L
                )
                step++
            }
            up()
        }
        composeRule.waitForIdle()

        assertThat(controller.volume.value).isGreaterThan(before + 0.08f)
        // No colour change came from the volume arc, even while the finger crossed its region.
        assertThat(settings().customization.preset)
            .isEqualTo(VisualizerCustomization.PRESET_AUTO)
    }

    @Test
    fun wobblyLowerArcDragOverTheVolumeTrackStillSelectsColourOnly() {
        controller.setVolume(0.50f)
        composeRule.waitForIdle()
        val before = controller.volume.value

        // Start on the rainbow arc, then let the finger wobble from .60R to .94R (above the
        // .764R ownership boundary at times) while completing a 90° hue drag from -150° to -60°.
        composeRule.onNodeWithTag(DUAL_ARC_DIAL_TEST_TAG).performTouchInput {
            down(pointOnArc(-150f, 0.65f))
            advanceEventTime(16L)
            val radii = floatArrayOf(0.60f, 0.82f, 0.74f, 0.94f, 0.70f, 0.86f, 0.62f, 0.90f)
            var angle = -150f
            var step = 0
            while (angle < -60f - 0.01f) {
                angle = minOf(-60f, angle + 5f)
                moveTo(
                    pointOnArc(angle, radii[step % radii.size]),
                    delayMillis = 18L
                )
                step++
            }
            up()
        }
        val persisted = awaitSettings {
            it.customization.preset == VisualizerCustomization.PRESET_MANUAL_HUE &&
                abs(it.customization.manualHueDegrees - 200f) < 1.5f
        }
        composeRule.waitForIdle()

        // -60° is progress 2/3 → hue 200°. The hue committed and volume never moved.
        assertThat(persisted.customization.manualHueDegrees).isWithin(1.5f).of(200f)
        assertThat(controller.volume.value).isWithin(0.0001f).of(before)
    }

    @Test
    fun touchesInTheFormerGapNowFollowTheNearestArc() {
        controller.setVolume(0.50f)
        composeRule.waitForIdle()
        val before = controller.volume.value

        // 0.760R sits in the old dead gap but below the new .764R ownership boundary, so a tap
        // there belongs to the colour arc and selects cyan at -72°.
        composeRule.onNodeWithTag(DUAL_ARC_DIAL_TEST_TAG).performTouchInput {
            down(pointOnArc(-72f, 0.760f))
            advanceEventTime(48L)
            up()
        }
        awaitSettings {
            it.customization.preset == VisualizerCustomization.PRESET_MANUAL_HUE &&
                abs(it.customization.manualHueDegrees - 180f) < 1.5f
        }
        composeRule.waitForIdle()
        assertThat(controller.volume.value).isWithin(0.0001f).of(before)

        // Return to Automatic through the accessible pill, then use 0.770R just above the
        // boundary: it now belongs to the volume arc and an arc drag changes volume only.
        composeRule.onNodeWithContentDescription(AUTO_RESET_DESCRIPTION).performClick()
        awaitSettings { it.customization.preset == VisualizerCustomization.PRESET_AUTO }
        composeRule.waitForIdle()
        controller.setVolume(0.40f)
        composeRule.waitForIdle()
        val volumeBefore = controller.volume.value

        composeRule.onNodeWithTag(DUAL_ARC_DIAL_TEST_TAG).performTouchInput {
            down(pointOnArc(-160f, 0.770f))
            advanceEventTime(16L)
            var angle = -160f
            while (angle < -20f - 0.01f) {
                angle = minOf(-20f, angle + 5f)
                moveTo(pointOnArc(angle, 0.770f), delayMillis = 18L)
            }
            up()
        }
        composeRule.waitForIdle()

        assertThat(controller.volume.value).isGreaterThan(volumeBefore + 0.08f)
        assertThat(settings().customization.preset)
            .isEqualTo(VisualizerCustomization.PRESET_AUTO)
    }

    @Test
    fun automaticResetIsAccessibleAndRestoresArtworkMode() {
        runBlocking {
            repository.updateVisualizerSettings { settings ->
                settings.copy(
                    artworkColorsEnabled = false,
                    customization = settings.customization.copy(
                        preset = VisualizerCustomization.PRESET_MANUAL_HUE,
                        manualHueDegrees = 180f
                    )
                )
            }
        }
        awaitSettings { it.customization.preset == VisualizerCustomization.PRESET_MANUAL_HUE }
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("CYAN").fetchSemanticsNodes().isNotEmpty()
        }
        controller.setVolume(0.50f)
        composeRule.waitForIdle()
        val before = controller.volume.value

        composeRule.onNodeWithContentDescription(AUTO_RESET_DESCRIPTION).performClick()
        val persisted = awaitSettings {
            it.customization.preset == VisualizerCustomization.PRESET_AUTO
        }
        composeRule.waitForIdle()

        // Automatic means artwork-derived colours are truly active again, even if the artwork
        // influence had been switched off in the visualizer studio.
        assertThat(persisted.artworkColorsEnabled).isTrue()
        assertThat(persisted.customization.preset)
            .isEqualTo(VisualizerCustomization.PRESET_AUTO)
        assertThat(controller.volume.value).isWithin(0.0001f).of(before)
        composeRule.onNodeWithContentDescription(AUTO_RESET_DESCRIPTION).assertIsSelected()
    }

    @Test
    fun reopeningThePanelRestoresThePersistedManualColour() {
        setManualHue(210f)
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("AZURE").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("AZURE").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("AZURE").assertExists()

        val persisted = settings()
        assertThat(persisted.customization.preset)
            .isEqualTo(VisualizerCustomization.PRESET_MANUAL_HUE)
        assertThat(persisted.customization.manualHueDegrees).isWithin(0.5f).of(210f)
    }

    @Test
    fun disabledVolumeGestureLeavesTheColourArcUsable() {
        runBlocking {
            repository.updateGestureVolumeSettings { it.copy(enabled = false) }
        }
        composeRule.waitUntil(5_000L) {
            runBlocking { repository.gestureVolumeSettingsFlow.first().enabled.not() }
        }
        composeRule.waitForIdle()
        controller.setVolume(0.50f)
        composeRule.waitForIdle()
        val before = controller.volume.value

        // The upper band is inert while disabled.
        swipeAlongArc(
            radiusFraction = DualArcGeometry.VOLUME_RADIUS_FRACTION,
            startAngle = -170f,
            endAngle = -10f
        )
        composeRule.waitForIdle()
        assertThat(controller.volume.value).isWithin(0.0001f).of(before)

        // The lower colour arc still selects and persists a hue.
        swipeAlongArc(
            radiusFraction = DualArcGeometry.COLOR_RADIUS_FRACTION,
            startAngle = -150f,
            endAngle = -72f
        )
        val persisted = awaitSettings {
            // Live preview writes can make Manual mode visible before the finger lifts. The
            // assertion is about the final committed selection, so wait for the final hue too.
            it.customization.preset == VisualizerCustomization.PRESET_MANUAL_HUE &&
                abs(it.customization.manualHueDegrees - 180f) < 1.5f
        }
        composeRule.waitForIdle()

        assertThat(persisted.customization.manualHueDegrees).isWithin(1.5f).of(180f)
        assertThat(controller.volume.value).isWithin(0.0001f).of(before)
    }

    private fun settings(): VisualizerSettings =
        runBlocking { repository.visualizerSettingsFlow.first() }

    private fun awaitSettings(
        timeoutMillis: Long = 5_000L,
        predicate: (VisualizerSettings) -> Boolean
    ): VisualizerSettings {
        var observed: VisualizerSettings? = null
        composeRule.waitUntil(timeoutMillis) {
            val current = settings()
            observed = current
            predicate(current)
        }
        return observed ?: settings()
    }

    private fun setManualHue(hueDegrees: Float) {
        runBlocking {
            repository.updateVisualizerSettings { settings ->
                settings.copy(
                    customization = settings.customization.copy(
                        preset = VisualizerCustomization.PRESET_MANUAL_HUE,
                        manualHueDegrees = hueDegrees
                    )
                )
            }
        }
        awaitSettings {
            it.customization.preset == VisualizerCustomization.PRESET_MANUAL_HUE &&
                abs(it.customization.manualHueDegrees - hueDegrees) < 0.01f
        }
        composeRule.waitForIdle()
    }

    private fun swipeAlongArc(
        radiusFraction: Float,
        startAngle: Float,
        endAngle: Float,
        stepDegrees: Float = 5f
    ) {
        composeRule.onNodeWithTag(DUAL_ARC_DIAL_TEST_TAG).performTouchInput {
            down(pointOnArc(startAngle, radiusFraction))
            val direction = if (endAngle >= startAngle) 1f else -1f
            var angle = startAngle
            advanceEventTime(16L)
            while ((endAngle - angle) * direction > 0.01f) {
                angle = (angle + direction * stepDegrees).let { next ->
                    if ((endAngle - next) * direction < 0f) endAngle else next
                }
                moveTo(pointOnArc(angle, radiusFraction), delayMillis = 16L)
            }
            up()
        }
    }

    private fun TouchInjectionScope.pointOnArc(angleDegrees: Float, radiusFraction: Float): Offset {
        val radius = visibleSize.width / 2f * radiusFraction
        val radians = Math.toRadians(angleDegrees.toDouble())
        return Offset(
            x = center.x + cos(radians).toFloat() * radius,
            y = center.y + sin(radians).toFloat() * radius
        )
    }

    private companion object {
        /** The exact accessibility description of the Auto reset control in the strings file. */
        const val AUTO_RESET_DESCRIPTION = "Automatic — use album artwork colours"
    }
}
