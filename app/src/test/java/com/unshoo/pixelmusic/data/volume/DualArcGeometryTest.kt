package com.unshoo.pixelmusic.data.volume

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class DualArcGeometryTest {
    private val cx = 500f
    private val cy = 500f
    private val viewRadius = 500f
    private val touchSlop = 18f

    private fun point(angleDegrees: Float, radiusFraction: Float): Pair<Float, Float> {
        val radians = Math.toRadians(angleDegrees.toDouble())
        return (cx + cos(radians).toFloat() * viewRadius * radiusFraction) to
            (cy + sin(radians).toFloat() * viewRadius * radiusFraction)
    }

    @Test
    fun `ownership is contiguous and split exactly between the arc centrelines`() {
        val midpoint = (DualArcGeometry.VOLUME_RADIUS_FRACTION +
            DualArcGeometry.COLOR_RADIUS_FRACTION) / 2f
        assertThat(DualArcGeometry.HIT_BOUNDARY_RADIUS_FRACTION)
            .isWithin(0.0001f).of(midpoint)

        // Every radius from the inner touch edge to the outer edge belongs to exactly one arc:
        // there is no dead strip like the v4.7 gap between the two painted bands.
        val steps = 200
        val min = DualArcGeometry.COLOR_MIN_HIT_RADIUS_FRACTION
        val max = DualArcGeometry.VOLUME_MAX_HIT_RADIUS_FRACTION
        for (index in 0..steps) {
            val radius = min + (max - min) * index / steps
            val target = DualArcGeometry.targetForRadius(radius, -0.50f)
            if (radius < DualArcGeometry.HIT_BOUNDARY_RADIUS_FRACTION) {
                assertThat(target).isEqualTo(DualArcTarget.COLOUR)
            } else {
                assertThat(target).isEqualTo(DualArcTarget.VOLUME)
            }
        }

        // The exact midpoint belongs to the volume arc (half-open partition).
        assertThat(DualArcGeometry.targetForRadius(0.764f, -0.50f))
            .isEqualTo(DualArcTarget.VOLUME)
        assertThat(DualArcGeometry.targetForRadius(0.7639f, -0.50f))
            .isEqualTo(DualArcTarget.COLOUR)
        // The old dead gap radii now map deterministically to the nearest arc.
        assertThat(DualArcGeometry.targetForRadius(0.744f, -0.50f))
            .isEqualTo(DualArcTarget.COLOUR)
        assertThat(DualArcGeometry.targetForRadius(0.760f, -0.50f))
            .isEqualTo(DualArcTarget.COLOUR)
        assertThat(DualArcGeometry.targetForRadius(0.770f, -0.50f))
            .isEqualTo(DualArcTarget.VOLUME)
        assertThat(DualArcGeometry.targetForRadius(0.790f, -0.50f))
            .isEqualTo(DualArcTarget.VOLUME)
    }

    @Test
    fun `ownership rejects the centre readout, outside the dial and the lower half`() {
        assertThat(DualArcGeometry.targetForRadius(0.499f, -0.50f)).isNull()
        assertThat(DualArcGeometry.targetForRadius(0.996f, -0.50f)).isNull()
        assertThat(DualArcGeometry.targetForRadius(0.650f, 0.061f)).isNull()
        assertThat(DualArcGeometry.targetForRadius(0.878f, 0.061f)).isNull()
        assertThat(DualArcGeometry.targetForRadius(0.650f, 0.060f)).isEqualTo(DualArcTarget.COLOUR)
        assertThat(DualArcGeometry.targetForRadius(0.878f, 0.060f)).isEqualTo(DualArcTarget.VOLUME)
        assertThat(DualArcGeometry.targetForRadius(Float.NaN, -0.5f)).isNull()
        assertThat(DualArcGeometry.targetForRadius(0.65f, Float.NaN)).isNull()
        assertThat(DualArcGeometry.targetFor(0f, 0f, 0f)).isNull()
        assertThat(DualArcGeometry.targetFor(0f, 0f, viewRadius)).isNull()

        // The painted centrelines are inside their own regions and concentric.
        assertThat(DualArcGeometry.targetForRadius(DualArcGeometry.COLOR_RADIUS_FRACTION, -0.9f))
            .isEqualTo(DualArcTarget.COLOUR)
        assertThat(DualArcGeometry.targetForRadius(DualArcGeometry.VOLUME_RADIUS_FRACTION, -0.9f))
            .isEqualTo(DualArcTarget.VOLUME)
        assertThat(DualArcGeometry.COLOR_RADIUS_FRACTION)
            .isLessThan(DualArcGeometry.HIT_BOUNDARY_RADIUS_FRACTION)
        assertThat(DualArcGeometry.VOLUME_RADIUS_FRACTION)
            .isGreaterThan(DualArcGeometry.HIT_BOUNDARY_RADIUS_FRACTION)
    }

    @Test
    fun `volume on the dual panel recognises a short sloppy arc that crosses the old gap`() {
        val recognizer = ArcVolumeGestureRecognizer(DualArcGeometry.volumeGestureConfig())
        val (downX, downY) = point(-120f, 0.878f)
        val down = recognizer.onDown(
            x = downX,
            y = downY,
            centerX = cx,
            centerY = cy,
            viewRadius = viewRadius,
            touchSlopPx = touchSlop,
            pointerCount = 1
        )
        assertThat(down.phase).isEqualTo(ArcVolumeGesturePhase.TRACKING)

        // 35° of travel with a deliberately wobbly finger: the first step alone drifts 6.6%
        // radially (the v4.7 limit was 5%), and the middle samples cross below the old boundary
        // into the colour region. Ownership must stay with the volume gesture.
        val path = listOf(
            -115f to 0.82f,
            -110f to 0.72f,
            -105f to 0.94f,
            -100f to 0.70f,
            -95f to 0.88f,
            -90f to 0.76f,
            -85f to 0.84f
        )
        var last = down
        var maxDeviation = 0f
        path.forEach { (angle, radius) ->
            val (x, y) = point(angle, radius)
            last = recognizer.onMove(x = x, y = y, pointerCount = 1)
            assertThat(last.phase).isNotEqualTo(ArcVolumeGesturePhase.CANCELLED)
            maxDeviation = maxOf(maxDeviation, last.radialDeviationFraction)
        }

        assertThat(maxDeviation).isGreaterThan(0.20f)
        assertThat(last.phase).isEqualTo(ArcVolumeGesturePhase.RECOGNIZED)
        assertThat(last.signedAngleDegrees).isWithin(0.5f).of(35f)
        assertThat(last.signedFraction).isWithin(0.01f).of(35f / 180f)
        assertThat(last.volumeGestureFraction).isGreaterThan(0.18f)
        assertThat(recognizer.onUp().phase).isEqualTo(ArcVolumeGesturePhase.COMPLETED)
    }

    @Test
    fun `volume recognition begins after a much shorter arc than the old 45 degree threshold`() {
        val recognizer = ArcVolumeGestureRecognizer(DualArcGeometry.volumeGestureConfig())
        // A 25° arc: the v4.7 recognizer could never accept this, independent of sensitivity.
        val (startX, startY) = point(-110f, 0.878f)
        recognizer.onDown(startX, startY, cx, cy, viewRadius, touchSlop)
        var last = ArcVolumeGestureSnapshot()
        for (angle in listOf(-105f, -100f, -95f, -90f, -85f)) {
            val (x, y) = point(angle, 0.878f)
            last = recognizer.onMove(x, y)
        }
        assertThat(last.phase).isEqualTo(ArcVolumeGesturePhase.RECOGNIZED)
        assertThat(last.signedAngleDegrees).isWithin(0.5f).of(25f)
        assertThat(last.signedFraction).isWithin(0.01f).of(25f / 180f)
    }

    @Test
    fun `dual panel volume still rejects a straight horizontal chord`() {
        val recognizer = ArcVolumeGestureRecognizer(DualArcGeometry.volumeGestureConfig())
        val startX = cx - 200f
        val endX = cx + 200f
        val y = cy - 360f
        // Start radius 412 px = 0.824R → fully inside the new volume region.
        assertThat(DualArcGeometry.targetFor(startX - cx, y - cy, viewRadius))
            .isEqualTo(DualArcTarget.VOLUME)
        val down = recognizer.onDown(startX, y, cx, cy, viewRadius, touchSlop)
        assertThat(down.phase).isEqualTo(ArcVolumeGesturePhase.TRACKING)

        var last = down
        for (step in 1..20) {
            last = recognizer.onMove(
                x = startX + (endX - startX) * step / 20f,
                y = y
            )
            // No amount of radial freedom may turn a straight chord into an arc.
            assertThat(last.phase).isNotEqualTo(ArcVolumeGesturePhase.RECOGNIZED)
        }
        assertThat(last.phase).isEqualTo(ArcVolumeGesturePhase.TRACKING)
        assertThat(last.volumeGestureFraction).isEqualTo(0f)
        assertThat(recognizer.onUp().phase).isEqualTo(ArcVolumeGesturePhase.CANCELLED)
    }

    @Test
    fun `dual panel volume rejects starts outside its exclusive half of the touch area`() {
        val recognizer = ArcVolumeGestureRecognizer(DualArcGeometry.volumeGestureConfig())
        // Centre-line boundary and some way inside the colour region.
        listOf(0.70f, 0.763f).forEach { radius ->
            val (x, y) = point(-90f, radius)
            val snapshot = recognizer.onDown(x, y, cx, cy, viewRadius, touchSlop)
            assertThat(snapshot.phase).isEqualTo(ArcVolumeGesturePhase.CANCELLED)
        }
        // Just outside the dial edge and in the lower half.
        val (outerX, outerY) = point(-90f, 0.996f)
        assertThat(
            recognizer.onDown(outerX, outerY, cx, cy, viewRadius, touchSlop).phase
        ).isEqualTo(ArcVolumeGesturePhase.CANCELLED)
        val (lowX, lowY) = point(90f, 0.878f)
        assertThat(
            recognizer.onDown(lowX, lowY, cx, cy, viewRadius, touchSlop).phase
        ).isEqualTo(ArcVolumeGesturePhase.CANCELLED)
        // The boundary itself belongs to volume, and .995R is still inside.
        val (boundaryX, boundaryY) = point(-90f, 0.764f)
        assertThat(
            recognizer.onDown(boundaryX, boundaryY, cx, cy, viewRadius, touchSlop).phase
        ).isEqualTo(ArcVolumeGesturePhase.TRACKING)
        val (maxX, maxY) = point(-90f, 0.995f)
        assertThat(
            recognizer.onDown(maxX, maxY, cx, cy, viewRadius, touchSlop).phase
        ).isEqualTo(ArcVolumeGesturePhase.TRACKING)
    }
}
