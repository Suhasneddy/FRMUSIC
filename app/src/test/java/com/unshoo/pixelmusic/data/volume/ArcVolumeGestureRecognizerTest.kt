package com.unshoo.pixelmusic.data.volume

import com.google.common.truth.Truth.assertThat
import com.unshoo.pixelmusic.data.model.GestureVolumeSensitivity
import com.unshoo.pixelmusic.data.model.GestureVolumeSettings
import com.unshoo.pixelmusic.data.model.arcVolumeDeltaFraction
import com.unshoo.pixelmusic.data.model.arcVolumeTargetFraction
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class ArcVolumeGestureRecognizerTest {
    private val cx = 500f
    private val cy = 500f
    private val viewRadius = 500f
    private val defaultSlop = 18f

    @Test
    fun `left to right upper arc is recognised with positive angular progress`() {
        val recognizer = ArcVolumeGestureRecognizer()
        down(recognizer, angleDegrees = -160f)
        var last = sampleDown(recognizer, -160f)
        assertThat(last.phase).isEqualTo(ArcVolumeGesturePhase.TRACKING)

        for (angle in -155..-20 step 5) {
            last = move(recognizer, angle.toFloat())
        }
        assertThat(last.phase).isEqualTo(ArcVolumeGesturePhase.RECOGNIZED)
        assertThat(last.signedAngleDegrees).isGreaterThan(45f)
        assertThat(last.signedFraction).isGreaterThan(0.6f)
        assertThat(last.curvatureDegrees).isGreaterThan(12f)

        val up = recognizer.onUp()
        assertThat(up.phase).isEqualTo(ArcVolumeGesturePhase.COMPLETED)
        assertThat(up.volumeGestureFraction).isGreaterThan(0f)
    }

    @Test
    fun `right to left upper arc is recognised with negative angular progress`() {
        val recognizer = ArcVolumeGestureRecognizer()
        sampleDown(recognizer, -20f)
        var last = sampleDown(recognizer, -20f)
        for (angle in -25 downTo -160 step 5) {
            last = move(recognizer, angle.toFloat())
        }
        assertThat(last.phase).isEqualTo(ArcVolumeGesturePhase.RECOGNIZED)
        assertThat(last.signedAngleDegrees).isLessThan(-100f)
        assertThat(last.signedFraction).isLessThan(-0.5f)
        assertThat(recognizer.onUp().phase).isEqualTo(ArcVolumeGesturePhase.COMPLETED)
    }

    @Test
    fun `short movement below threshold is rejected and exposes no volume fraction`() {
        val recognizer = ArcVolumeGestureRecognizer()
        sampleDown(recognizer, -100f)
        var last = sampleDown(recognizer, -100f)
        for (angle in -95 downTo -65 step 5) {
            last = move(recognizer, angle.toFloat())
        }
        assertThat(last.phase).isEqualTo(ArcVolumeGesturePhase.TRACKING)
        assertThat(last.volumeGestureFraction).isEqualTo(0f)
        assertThat(recognizer.onUp().phase).isEqualTo(ArcVolumeGesturePhase.CANCELLED)
    }

    @Test
    fun `touch outside the upper annulus never starts a gesture`() {
        val recognizer = ArcVolumeGestureRecognizer()
        fun downAt(angleDegrees: Float, radiusFraction: Float): ArcVolumeGesturePhase {
            val p = point(angleDegrees, radiusFraction)
            return recognizer.onDown(
                x = p.first,
                y = p.second,
                centerX = cx,
                centerY = cy,
                viewRadius = viewRadius,
                touchSlopPx = defaultSlop
            ).phase
        }

        // Lower half.
        assertThat(downAt(60f, 0.84f)).isEqualTo(ArcVolumeGesturePhase.CANCELLED)
        // Too close to the artwork/centre.
        assertThat(downAt(-100f, 0.35f)).isEqualTo(ArcVolumeGesturePhase.CANCELLED)
        // Too close to the widget corners.
        assertThat(downAt(-140f, 0.995f)).isEqualTo(ArcVolumeGesturePhase.CANCELLED)
        // Valid upper-left start, sanity check.
        assertThat(downAt(-140f, 0.84f)).isEqualTo(ArcVolumeGesturePhase.TRACKING)
    }

    @Test
    fun `straight horizontal chord across the top is not accepted as an arc`() {
        val recognizer = ArcVolumeGestureRecognizer()
        val y = cy - viewRadius * 0.75f
        val startX = cx - viewRadius * 0.4f
        val endX = cx + viewRadius * 0.4f
        val start = recognizer.onDown(
            x = startX,
            y = y,
            centerX = cx,
            centerY = cy,
            viewRadius = viewRadius,
            touchSlopPx = defaultSlop
        )
        assertThat(start.phase).isEqualTo(ArcVolumeGesturePhase.TRACKING)

        var sawRecognised = false
        for (step in 1..20) {
            val x = startX + (endX - startX) * step / 20f
            val snapshot = recognizer.onMove(x = x, y = y)
            if (snapshot.phase == ArcVolumeGesturePhase.RECOGNIZED) sawRecognised = true
            if (snapshot.phase == ArcVolumeGesturePhase.CANCELLED) break
        }
        // Even when the chord remains inside the radial band, its tangent does not turn like an
        // arc, so it must never become an active volume gesture.
        assertThat(sawRecognised).isFalse()
        assertThat(recognizer.onUp().phase).isNotEqualTo(ArcVolumeGesturePhase.COMPLETED)
    }

    @Test
    fun `straight horizontal swipe through the centre is rejected`() {
        val recognizer = ArcVolumeGestureRecognizer()
        val start = recognizer.onDown(
            x = cx - viewRadius * 0.7f,
            y = cy,
            centerX = cx,
            centerY = cy,
            viewRadius = viewRadius,
            touchSlopPx = defaultSlop
        )
        assertThat(start.phase).isEqualTo(ArcVolumeGesturePhase.TRACKING)
        var snapshot = start
        for (step in 1..20) {
            snapshot = recognizer.onMove(
                x = cx - viewRadius * 0.7f + viewRadius * 1.4f * step / 20f,
                y = cy
            )
        }
        assertThat(snapshot.phase).isNotEqualTo(ArcVolumeGesturePhase.RECOGNIZED)
        assertThat(recognizer.onUp().phase).isNotEqualTo(ArcVolumeGesturePhase.COMPLETED)
    }

    @Test
    fun `vertical swipe through the middle is rejected`() {
        val recognizer = ArcVolumeGestureRecognizer()
        // Start in the upper half at the centre line, then drag straight down through the centre.
        val start = recognizer.onDown(
            x = cx,
            y = cy - viewRadius * 0.84f,
            centerX = cx,
            centerY = cy,
            viewRadius = viewRadius,
            touchSlopPx = defaultSlop
        )
        assertThat(start.phase).isEqualTo(ArcVolumeGesturePhase.TRACKING)
        var snapshot = start
        for (step in 1..12) {
            snapshot = recognizer.onMove(
                x = cx,
                y = cy - viewRadius * 0.84f + viewRadius * 1.1f * step / 12f
            )
            if (snapshot.phase == ArcVolumeGesturePhase.CANCELLED) break
        }
        assertThat(snapshot.phase).isEqualTo(ArcVolumeGesturePhase.CANCELLED)
    }

    @Test
    fun `leaving the radial band cancels and a reversal after recognition changes sign`() {
        val recognizer = ArcVolumeGestureRecognizer()
        sampleDown(recognizer, -160f)
        var snapshot = sampleDown(recognizer, -160f)
        for (angle in -155..-110 step 5) {
            snapshot = move(recognizer, angle.toFloat())
        }
        assertThat(snapshot.phase).isEqualTo(ArcVolumeGesturePhase.RECOGNIZED)
        assertThat(snapshot.signedFraction).isGreaterThan(0f)

        // Reverse after recognition: the signed displacement must come back down and go negative.
        for (angle in -115 downTo -175 step 5) {
            snapshot = move(recognizer, angle.toFloat())
        }
        assertThat(snapshot.phase).isEqualTo(ArcVolumeGesturePhase.RECOGNIZED)
        assertThat(snapshot.signedAngleDegrees).isLessThan(0f)
        assertThat(snapshot.signedFraction).isLessThan(0f)

        // Moving farther from the latched radius is invalid and must cancel.
        val outsideBand = point(-80f, 0.60f)
        snapshot = recognizer.onMove(x = outsideBand.first, y = outsideBand.second)
        assertThat(snapshot.phase).isEqualTo(ArcVolumeGesturePhase.CANCELLED)
        assertThat(snapshot.volumeGestureFraction).isEqualTo(0f)
    }

    @Test
    fun `multi touch is rejected at down and during a recognised gesture`() {
        val recognizer = ArcVolumeGestureRecognizer()
        val p = point(-100f, 0.84f)
        val rejectedDown = recognizer.onDown(
            x = p.first,
            y = p.second,
            centerX = cx,
            centerY = cy,
            viewRadius = viewRadius,
            touchSlopPx = defaultSlop,
            pointerCount = 2
        )
        assertThat(rejectedDown.phase).isEqualTo(ArcVolumeGesturePhase.CANCELLED)

        sampleDown(recognizer, -160f)
        var snapshot = sampleDown(recognizer, -160f)
        for (angle in -155..-110 step 5) {
            snapshot = move(recognizer, angle.toFloat())
        }
        assertThat(snapshot.phase).isEqualTo(ArcVolumeGesturePhase.RECOGNIZED)
        snapshot = recognizer.onMove(point(-105f, 0.84f).first, point(-105f, 0.84f).second, pointerCount = 2)
        assertThat(snapshot.phase).isEqualTo(ArcVolumeGesturePhase.CANCELLED)
    }

    @Test
    fun `touch slop must be exceeded even if enough angle was travelled`() {
        val recognizer = ArcVolumeGestureRecognizer()
        sampleDown(recognizer, -160f, slop = 10_000f)
        var snapshot = sampleDown(recognizer, -160f, slop = 10_000f)
        for (angle in -155..-20 step 5) {
            snapshot = move(recognizer, angle.toFloat())
        }
        assertThat(snapshot.phase).isEqualTo(ArcVolumeGesturePhase.TRACKING)
        assertThat(recognizer.onUp().phase).isEqualTo(ArcVolumeGesturePhase.CANCELLED)
    }

    @Test
    fun `default mapping matches the documented full arc and quarter increments`() {
        val settings = GestureVolumeSettings()
        fun target(fraction: Float) =
            arcVolumeTargetFraction(0.5f, fraction, settings)

        assertThat(target(0.25f)).isWithin(0.0001f).of(0.55f)
        assertThat(target(0.50f)).isWithin(0.0001f).of(0.60f)
        assertThat(target(0.75f)).isWithin(0.0001f).of(0.65f)
        assertThat(target(1f)).isWithin(0.0001f).of(0.70f)
        assertThat(target(-0.5f)).isWithin(0.0001f).of(0.40f)
        assertThat(arcVolumeDeltaFraction(1f, settings)).isWithin(0.0001f).of(0.20f)
        assertThat(arcVolumeDeltaFraction(-1f, settings)).isWithin(0.0001f).of(-0.20f)
    }

    @Test
    fun `volume is baseline relative clamped and reversible without drift`() {
        val settings = GestureVolumeSettings(fullArcAdjustmentPercent = 20, enabled = true)
        // Start near maximum: an increasing arc clamps at 100%, then reversing releases smoothly
        // relative to the original baseline rather than a rounded intermediate value.
        assertThat(arcVolumeTargetFraction(0.90f, 1f, settings)).isEqualTo(1f)
        assertThat(arcVolumeTargetFraction(0.90f, 0.25f, settings))
            .isWithin(0.0001f).of(0.95f)
        assertThat(arcVolumeTargetFraction(0.90f, -0.25f, settings))
            .isWithin(0.0001f).of(0.85f)

        // Near zero with a decreasing arc clamps at zero.
        assertThat(arcVolumeTargetFraction(0.05f, -1f, settings)).isEqualTo(0f)
        assertThat(arcVolumeTargetFraction(0.05f, 0.25f, settings))
            .isWithin(0.0001f).of(0.10f)

        // Invalid input cannot crash or poison the player volume.
        assertThat(arcVolumeTargetFraction(Float.NaN, 0.5f, settings))
            .isWithin(0.0001f).of(0.10f)
        assertThat(arcVolumeTargetFraction(0.5f, Float.NaN, settings)).isWithin(0.0001f).of(0.5f)
        assertThat(arcVolumeTargetFraction(2f, 5f, settings)).isEqualTo(1f)
    }

    @Test
    fun `sensitivity changes partial response but preserves full arc endpoints`() {
        val low = GestureVolumeSettings(sensitivity = GestureVolumeSensitivity.LOW)
        val medium = GestureVolumeSettings(sensitivity = GestureVolumeSensitivity.MEDIUM)
        val high = GestureVolumeSettings(sensitivity = GestureVolumeSensitivity.HIGH)

        val lowMid = arcVolumeDeltaFraction(0.5f, low)
        val mediumMid = arcVolumeDeltaFraction(0.5f, medium)
        val highMid = arcVolumeDeltaFraction(0.5f, high)
        assertThat(lowMid).isLessThan(mediumMid)
        assertThat(mediumMid).isLessThan(highMid)
        assertThat(arcVolumeDeltaFraction(1f, low)).isWithin(0.0001f).of(0.20f)
        assertThat(arcVolumeDeltaFraction(1f, medium)).isWithin(0.0001f).of(0.20f)
        assertThat(arcVolumeDeltaFraction(1f, high)).isWithin(0.0001f).of(0.20f)
    }

    @Test
    fun `disabled gesture and invalid settings never change volume`() {
        val disabled = GestureVolumeSettings(enabled = false)
        assertThat(arcVolumeTargetFraction(0.42f, 1f, disabled)).isEqualTo(0.42f)
        assertThat(arcVolumeDeltaFraction(1f, disabled)).isEqualTo(0f)

        val sanitized = GestureVolumeSettings(fullArcAdjustmentPercent = 17).sanitized()
        assertThat(sanitized.fullArcAdjustmentPercent).isEqualTo(20)
        val sanitizedValid = GestureVolumeSettings(fullArcAdjustmentPercent = 40).sanitized()
        assertThat(sanitizedValid.fullArcAdjustmentPercent).isEqualTo(40)
        assertThat(GestureVolumeSettings.FULL_ARC_OPTIONS).contains(20)
    }

    private fun sampleDown(
        recognizer: ArcVolumeGestureRecognizer,
        angleDegrees: Float,
        radiusFraction: Float = 0.84f,
        slop: Float = defaultSlop
    ): ArcVolumeGestureSnapshot {
        val p = point(angleDegrees, radiusFraction)
        return recognizer.onDown(
            x = p.first,
            y = p.second,
            centerX = cx,
            centerY = cy,
            viewRadius = viewRadius,
            touchSlopPx = slop
        )
    }

    private fun down(
        recognizer: ArcVolumeGestureRecognizer,
        angleDegrees: Float
    ) {
        sampleDown(recognizer, angleDegrees)
    }

    private fun move(
        recognizer: ArcVolumeGestureRecognizer,
        angleDegrees: Float,
        radiusFraction: Float = 0.84f
    ): ArcVolumeGestureSnapshot {
        val p = point(angleDegrees, radiusFraction)
        return recognizer.onMove(x = p.first, y = p.second)
    }

    private fun point(angleDegrees: Float, radiusFraction: Float): Pair<Float, Float> {
        val radians = Math.toRadians(angleDegrees.toDouble())
        val r = viewRadius * radiusFraction
        return Pair(
            cx + cos(radians).toFloat() * r,
            cy + sin(radians).toFloat() * r
        )
    }
}
