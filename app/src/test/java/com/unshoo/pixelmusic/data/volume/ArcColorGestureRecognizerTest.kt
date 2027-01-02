package com.unshoo.pixelmusic.data.volume

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class ArcColorGestureRecognizerTest {
    private val cx = 500f
    private val cy = 500f
    private val viewRadius = 500f
    private val trackRadius = 0.65f
    private val colorDownRadius = trackRadius

    private fun point(angleDegrees: Float, radiusFraction: Float): Pair<Float, Float> {
        val radians = Math.toRadians(angleDegrees.toDouble())
        return (cx + cos(radians).toFloat() * viewRadius * radiusFraction) to
            (cy + sin(radians).toFloat() * viewRadius * radiusFraction)
    }

    private fun down(
        recognizer: ArcColorGestureRecognizer,
        angleDegrees: Float,
        radiusFraction: Float = colorDownRadius,
        pointerCount: Int = 1
    ): ArcColorGestureSnapshot {
        val (x, y) = point(angleDegrees, radiusFraction)
        return recognizer.onDown(
            x = x,
            y = y,
            centerX = cx,
            centerY = cy,
            viewRadius = viewRadius,
            pointerCount = pointerCount
        )
    }

    private fun move(
        recognizer: ArcColorGestureRecognizer,
        angleDegrees: Float,
        radiusFraction: Float = trackRadius,
        pointerCount: Int = 1
    ): ArcColorGestureSnapshot {
        val (x, y) = point(angleDegrees, radiusFraction)
        return recognizer.onMove(x = x, y = y, pointerCount = pointerCount)
    }

    @Test
    fun `endpoints and top map to the expected hues`() {
        val recognizer = ArcColorGestureRecognizer()
        val left = down(recognizer, -180f)
        assertThat(left.phase).isEqualTo(ArcColorGesturePhase.ACTIVE)
        assertThat(left.progress).isWithin(0.0001f).of(0f)
        assertThat(left.hueDegrees).isWithin(0.001f).of(0f)

        val top = down(recognizer, -90f)
        assertThat(top.progress).isWithin(0.0001f).of(0.5f)
        assertThat(top.hueDegrees).isWithin(0.001f).of(150f)

        val right = down(recognizer, 0f)
        assertThat(right.progress).isWithin(0.0001f).of(1f)
        assertThat(right.hueDegrees).isWithin(0.001f).of(300f)
    }

    @Test
    fun `left to right drag increases the selected hue continuously`() {
        val recognizer = ArcColorGestureRecognizer()
        val first = down(recognizer, -170f)
        var last = first
        var previousHue = first.hueDegrees
        for (angle in listOf(-150f, -130f, -110f, -90f, -70f, -50f, -30f, -10f)) {
            last = move(recognizer, angle)
            assertThat(last.phase).isEqualTo(ArcColorGesturePhase.ACTIVE)
            assertThat(last.hueDegrees).isGreaterThan(previousHue)
            assertThat(last.progress).isWithin(0.0001f).of((angle + 180f) / 180f)
            previousHue = last.hueDegrees
        }
        val up = recognizer.onUp()
        assertThat(up.phase).isEqualTo(ArcColorGesturePhase.COMPLETED)
        assertThat(up.hueDegrees).isWithin(0.001f).of(last.hueDegrees)
    }

    @Test
    fun `right to left drag walks the spectrum backwards`() {
        val recognizer = ArcColorGestureRecognizer()
        val first = down(recognizer, -10f)
        var last = first
        var previousHue = first.hueDegrees
        for (angle in listOf(-30f, -60f, -90f, -120f, -150f, -170f)) {
            last = move(recognizer, angle)
            assertThat(last.phase).isEqualTo(ArcColorGesturePhase.ACTIVE)
            assertThat(last.hueDegrees).isLessThan(previousHue)
            previousHue = last.hueDegrees
        }
        assertThat(recognizer.onUp().phase).isEqualTo(ArcColorGesturePhase.COMPLETED)
    }

    @Test
    fun `a tap on a valid position selects that hue without moving`() {
        val recognizer = ArcColorGestureRecognizer()
        val downAtCyan = down(recognizer, -72f)
        assertThat(downAtCyan.phase).isEqualTo(ArcColorGesturePhase.ACTIVE)
        assertThat(downAtCyan.progress).isWithin(0.0001f).of(0.6f)
        assertThat(downAtCyan.hueDegrees).isWithin(0.001f).of(180f)
        assertThat(ArcColorSpectrum.hueName(downAtCyan.hueDegrees)).isEqualTo("Cyan")

        val up = recognizer.onUp()
        assertThat(up.phase).isEqualTo(ArcColorGesturePhase.COMPLETED)
        assertThat(up.hueDegrees).isWithin(0.001f).of(180f)
        assertThat(up.committedHueOrNull).isNotNull()
    }

    @Test
    fun `even a tiny movement updates the hue immediately without a touch-slop delay`() {
        val recognizer = ArcColorGestureRecognizer()
        val first = down(recognizer, -90f)
        val startHue = first.hueDegrees
        val (startX, startY) = point(-90f, trackRadius)

        // Approximately 15 px sideways at the top of the arc: far below Android's usual
        // 20-40 px touch slop, yet this must not wait. The sample is still above the diameter.
        val moved = recognizer.onMove(x = startX + 15f, y = startY)
        assertThat(moved.phase).isEqualTo(ArcColorGesturePhase.ACTIVE)
        assertThat(moved.hueDegrees).isGreaterThan(startHue + 2f)
        assertThat(moved.hueDegrees).isLessThan(startHue + 8f)

        // A deliberate arc movement follows every remaining sample.
        val more = move(recognizer, -40f)
        assertThat(more.hueDegrees).isGreaterThan(startHue + 60f)
    }

    @Test
    fun `touches outside the colour region or upper half are never claimed`() {
        val recognizer = ArcColorGestureRecognizer()
        // Lower half.
        assertThat(down(recognizer, 90f).phase).isEqualTo(ArcColorGesturePhase.CANCELLED)
        // Inside the centre readout area.
        assertThat(down(recognizer, -90f, radiusFraction = 0.35f).phase)
            .isEqualTo(ArcColorGesturePhase.CANCELLED)
        // On the outer volume side, including exactly at the shared ownership boundary.
        assertThat(down(recognizer, -90f, radiusFraction = 0.88f).phase)
            .isEqualTo(ArcColorGesturePhase.CANCELLED)
        assertThat(down(recognizer, -90f, radiusFraction = 0.764f).phase)
            .isEqualTo(ArcColorGesturePhase.CANCELLED)
        // Multi-touch down.
        assertThat(down(recognizer, -90f, pointerCount = 2).phase)
            .isEqualTo(ArcColorGesturePhase.CANCELLED)
        // Exact centre.
        assertThat(
            recognizer.onDown(cx, cy, cx, cy, viewRadius).phase
        ).isEqualTo(ArcColorGesturePhase.CANCELLED)
    }

    @Test
    fun `colour region reaches inward to the generous inner edge`() {
        val recognizer = ArcColorGestureRecognizer()
        assertThat(down(recognizer, -90f, radiusFraction = 0.50f).phase)
            .isEqualTo(ArcColorGesturePhase.ACTIVE)
        assertThat(down(recognizer, -90f, radiusFraction = 0.499f).phase)
            .isEqualTo(ArcColorGesturePhase.CANCELLED)
        assertThat(down(recognizer, -90f, radiusFraction = 0.763f).phase)
            .isEqualTo(ArcColorGesturePhase.ACTIVE)
    }

    @Test
    fun `wobbling radially across the old gap keeps colour ownership`() {
        val recognizer = ArcColorGestureRecognizer()
        assertThat(down(recognizer, -130f, radiusFraction = 0.62f).phase)
            .isEqualTo(ArcColorGesturePhase.ACTIVE)

        // Start near the inner side, drift outward into the old dead gap, then over the volume
        // track while continuing the same angular drag. This is the kind of sloppy path a finger
        // makes; it must keep changing hue and never switch to volume.
        val positions = listOf(
            -120f to 0.70f,
            -110f to 0.76f,
            -100f to 0.82f,
            -90f to 0.94f,
            -80f to 0.80f,
            -70f to 0.66f,
            -60f to 0.72f
        )
        var last = ArcColorGestureSnapshot()
        positions.forEach { (angle, radius) ->
            last = move(recognizer, angle, radiusFraction = radius)
            assertThat(last.phase).isEqualTo(ArcColorGesturePhase.ACTIVE)
        }
        assertThat(last.progress).isWithin(0.0001f).of(120f / 180f)
        assertThat(last.hueDegrees).isWithin(0.01f).of(200f)
        assertThat(recognizer.onUp().phase).isEqualTo(ArcColorGesturePhase.COMPLETED)
    }

    @Test
    fun `collapsing into the centre or leaving the dial cancels`() {
        val recognizer = ArcColorGestureRecognizer()
        down(recognizer, -120f)
        assertThat(move(recognizer, -115f, radiusFraction = 0.30f).phase)
            .isEqualTo(ArcColorGesturePhase.CANCELLED)

        down(recognizer, -120f)
        assertThat(move(recognizer, -115f, radiusFraction = 1.55f).phase)
            .isEqualTo(ArcColorGesturePhase.CANCELLED)
    }

    @Test
    fun `passing properly below the horizontal diameter cancels`() {
        val recognizer = ArcColorGestureRecognizer()
        down(recognizer, -120f)
        // 10° below the diameter at 0.65R is 56 px down, beyond the 6% R (30 px) wobble allowance.
        val angle = Math.toRadians(10.0)
        val x = cx + cos(angle).toFloat() * viewRadius * trackRadius
        val y = cy + sin(angle).toFloat() * viewRadius * trackRadius
        val snapshot = recognizer.onMove(x, y)
        assertThat(snapshot.phase).isEqualTo(ArcColorGesturePhase.CANCELLED)
    }

    @Test
    fun `a small wobble just below the diameter is tolerated at the endpoints`() {
        val recognizer = ArcColorGestureRecognizer()
        // 4% R below the diameter: within the generous 6% allowance for fingertip wobble.
        val below = 0.04f * viewRadius
        val right = recognizer.onDown(
            x = cx + 0.65f * viewRadius,
            y = cy + below,
            centerX = cx,
            centerY = cy,
            viewRadius = viewRadius
        )
        assertThat(right.phase).isEqualTo(ArcColorGesturePhase.ACTIVE)
        assertThat(right.hueDegrees).isWithin(0.01f).of(ArcColorSpectrum.HUE_SPAN_DEGREES)

        val left = recognizer.onDown(
            x = cx - 0.65f * viewRadius,
            y = cy + below,
            centerX = cx,
            centerY = cy,
            viewRadius = viewRadius
        )
        assertThat(left.phase).isEqualTo(ArcColorGesturePhase.ACTIVE)
        assertThat(left.hueDegrees).isWithin(0.01f).of(0f)
    }

    @Test
    fun `a second finger cancels instead of switching arcs`() {
        val recognizer = ArcColorGestureRecognizer()
        down(recognizer, -150f)
        assertThat(move(recognizer, -140f).phase).isEqualTo(ArcColorGesturePhase.ACTIVE)
        val multi = move(recognizer, -130f, pointerCount = 2)
        assertThat(multi.phase).isEqualTo(ArcColorGesturePhase.CANCELLED)
        assertThat(multi.committedHueOrNull).isNull()
    }

    @Test
    fun `progress wraps correctly at the two endpoints`() {
        val leftBelow = ArcColorGestureRecognizer.upperSemicircleProgress(-300f, 4f)
        val rightBelow = ArcColorGestureRecognizer.upperSemicircleProgress(300f, 4f)
        assertThat(leftBelow).isWithin(0.0001f).of(0f)
        assertThat(rightBelow).isWithin(0.0001f).of(1f)
        val left = ArcColorGestureRecognizer.upperSemicircleProgress(-300f, 0f)
        val right = ArcColorGestureRecognizer.upperSemicircleProgress(300f, 0f)
        assertThat(left).isWithin(0.0001f).of(0f)
        assertThat(right).isWithin(0.0001f).of(1f)
    }

    @Test
    fun `hue names cover the full requested spectrum`() {
        assertThat(ArcColorSpectrum.hueName(0f)).isEqualTo("Red")
        assertThat(ArcColorSpectrum.hueName(30f)).isEqualTo("Orange")
        assertThat(ArcColorSpectrum.hueName(60f)).isEqualTo("Yellow")
        assertThat(ArcColorSpectrum.hueName(120f)).isEqualTo("Green")
        assertThat(ArcColorSpectrum.hueName(180f)).isEqualTo("Cyan")
        assertThat(ArcColorSpectrum.hueName(240f)).isEqualTo("Blue")
        assertThat(ArcColorSpectrum.hueName(270f)).isEqualTo("Indigo")
        assertThat(ArcColorSpectrum.hueName(285f)).isEqualTo("Violet")
        assertThat(ArcColorSpectrum.hueName(305f)).isEqualTo("Magenta")
        assertThat(ArcColorSpectrum.hueName(300f)).isEqualTo("Magenta")
        assertThat(ArcColorSpectrum.hueName(Float.NaN)).isEqualTo("Red")
    }

    @Test
    fun `hue to hex and argb stay in sync and round trip`() {
        val cyan = ArcColorSpectrum.argbForHue(180f)
        assertThat(ArcColorSpectrum.hexForHue(180f))
            .isEqualTo(String.format("#%06X", cyan and 0xFFFFFF))
        assertThat(ArcColorSpectrum.hexForHue(180f)).startsWith("#")
        assertThat(ArcColorSpectrum.hexForHue(180f)).hasLength(7)
        assertThat((cyan ushr 16) and 0xFF).isLessThan(80)
        assertThat((cyan ushr 8) and 0xFF).isGreaterThan(200)
        assertThat(cyan and 0xFF).isGreaterThan(200)
        listOf(0f, 45f, 90f, 135f, 180f, 225f, 270f, 300f).forEach { hue ->
            val roundTrip = ArcColorSpectrum.hueOfArgb(ArcColorSpectrum.argbForHue(hue))
            val distance = abs(roundTrip - hue).let { minOf(it, 360f - it) }
            assertThat(distance).isAtMost(1.5f)
        }
    }

    @Test
    fun `progress and hue map both ways within the selected span`() {
        listOf(0f, 0.1f, 0.25f, 0.5f, 0.75f, 1f).forEach { progress ->
            val hue = ArcColorSpectrum.hueDegreesForProgress(progress)
            assertThat(ArcColorSpectrum.progressForHue(hue)).isWithin(0.0001f).of(progress)
            assertThat(hue >= 0f && hue <= ArcColorSpectrum.HUE_SPAN_DEGREES).isTrue()
        }
        assertThat(ArcColorSpectrum.hueDegreesForProgress(1f)).isEqualTo(ArcColorSpectrum.HUE_SPAN_DEGREES)
        assertThat(ArcColorSpectrum.hueDegreesForProgress(-2f)).isEqualTo(0f)
        assertThat(ArcColorSpectrum.hueDegreesForProgress(4f))
            .isEqualTo(ArcColorSpectrum.HUE_SPAN_DEGREES)
    }
}
