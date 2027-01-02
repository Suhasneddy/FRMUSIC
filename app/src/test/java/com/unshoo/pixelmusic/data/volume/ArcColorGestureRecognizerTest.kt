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
    private val touchSlop = 18f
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
            touchSlopPx = touchSlop,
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
    fun `touch slop keeps the tapped hue until the finger really moves`() {
        val recognizer = ArcColorGestureRecognizer()
        val first = down(recognizer, -90f)
        val startHue = first.hueDegrees
        val (x0, y0) = point(-90f, trackRadius)
        // Several tiny samples whose total path stays below the 18 px touch slop.
        var x = x0
        var y = y0
        repeat(4) {
            x += 3f
            y -= 0.4f
            val tiny = recognizer.onMove(x, y)
            assertThat(tiny.phase).isEqualTo(ArcColorGesturePhase.ACTIVE)
            assertThat(tiny.hueDegrees).isWithin(0.0001f).of(startHue)
        }
        // A deliberate arc movement past slop now updates the hue immediately.
        val moved = move(recognizer, -40f)
        assertThat(moved.hueDegrees).isGreaterThan(startHue + 60f)
    }

    @Test
    fun `touches outside the colour annulus or upper half are never claimed`() {
        val recognizer = ArcColorGestureRecognizer()
        // Lower half.
        assertThat(down(recognizer, 90f).phase).isEqualTo(ArcColorGesturePhase.CANCELLED)
        // Inside the centre readout area.
        assertThat(down(recognizer, -90f, radiusFraction = 0.35f).phase)
            .isEqualTo(ArcColorGesturePhase.CANCELLED)
        // On the outer volume band.
        assertThat(down(recognizer, -90f, radiusFraction = 0.88f).phase)
            .isEqualTo(ArcColorGesturePhase.CANCELLED)
        // Multi-touch down.
        assertThat(down(recognizer, -90f, pointerCount = 2).phase)
            .isEqualTo(ArcColorGesturePhase.CANCELLED)
        // Exact centre.
        assertThat(
            recognizer.onDown(cx, cy, cx, cy, viewRadius, touchSlop).phase
        ).isEqualTo(ArcColorGesturePhase.CANCELLED)
    }

    @Test
    fun `leaving the annulus into the volume band cancels the colour gesture`() {
        val recognizer = ArcColorGestureRecognizer()
        assertThat(down(recognizer, -120f).phase).isEqualTo(ArcColorGesturePhase.ACTIVE)
        assertThat(move(recognizer, -110f).phase).isEqualTo(ArcColorGesturePhase.ACTIVE)
        val outward = move(recognizer, -100f, radiusFraction = 0.80f)
        assertThat(outward.phase).isEqualTo(ArcColorGesturePhase.CANCELLED)
        assertThat(outward.committedHueOrNull).isNull()
        assertThat(recognizer.onUp().phase).isEqualTo(ArcColorGesturePhase.CANCELLED)
    }

    @Test
    fun `radial drift inside the band and collapsing toward the centre cancel`() {
        val recognizer = ArcColorGestureRecognizer()
        // Started near the outer edge, then collapsed inward beyond the latched tolerance.
        down(recognizer, -120f, radiusFraction = 0.72f)
        assertThat(move(recognizer, -115f, radiusFraction = 0.50f).phase)
            .isEqualTo(ArcColorGesturePhase.CANCELLED)

        // Started near the inner edge, then drifted outward while still inside the band.
        down(recognizer, -120f, radiusFraction = 0.62f)
        assertThat(move(recognizer, -115f, radiusFraction = 0.745f).phase)
            .isEqualTo(ArcColorGesturePhase.CANCELLED)
    }

    @Test
    fun `passing below the horizontal diameter cancels`() {
        val recognizer = ArcColorGestureRecognizer()
        down(recognizer, -120f)
        // Just below the centre line, beyond the small wobble tolerance (0.02R = 10 px).
        val angle = Math.toRadians(5.0)
        val x = cx + cos(angle).toFloat() * viewRadius * trackRadius
        val y = cy + sin(angle).toFloat() * viewRadius * trackRadius
        val snapshot = recognizer.onMove(x, y)
        assertThat(snapshot.phase).isEqualTo(ArcColorGesturePhase.CANCELLED)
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
    fun `progress wraps correctly at the two endpoints and tolerates a tiny below-axis wobble`() {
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
    fun `the two control bands never overlap`() {
        assertThat(DualArcGeometry.COLOR_MAX_TRACK_FRACTION)
            .isLessThan(DualArcGeometry.VOLUME_MIN_TRACK_FRACTION)
        assertThat(DualArcGeometry.VOLUME_MIN_TRACK_FRACTION - DualArcGeometry.COLOR_MAX_TRACK_FRACTION)
            .isAtLeast(0.02f)
        assertThat(DualArcGeometry.COLOR_MIN_START_FRACTION)
            .isAtLeast(DualArcGeometry.COLOR_MIN_TRACK_FRACTION)
        assertThat(DualArcGeometry.COLOR_MAX_START_FRACTION)
            .isLessThan(DualArcGeometry.COLOR_MAX_TRACK_FRACTION)
        assertThat(DualArcGeometry.VOLUME_MIN_START_FRACTION)
            .isGreaterThan(DualArcGeometry.VOLUME_MIN_TRACK_FRACTION)
        assertThat(DualArcGeometry.VOLUME_MAX_START_FRACTION)
            .isLessThan(DualArcGeometry.VOLUME_MAX_TRACK_FRACTION)
        // The centreline sits inside each band, and the rendered arcs are concentric.
        assertThat(
            DualArcGeometry.COLOR_RADIUS_FRACTION >= DualArcGeometry.COLOR_MIN_START_FRACTION &&
                DualArcGeometry.COLOR_RADIUS_FRACTION <= DualArcGeometry.COLOR_MAX_START_FRACTION
        ).isTrue()
        assertThat(DualArcGeometry.VOLUME_RADIUS_FRACTION)
            .isGreaterThan(DualArcGeometry.COLOR_MAX_START_FRACTION)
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
        // Non-finite input degrades safely to the first name.
        assertThat(ArcColorSpectrum.hueName(Float.NaN)).isEqualTo("Red")
    }

    @Test
    fun `hue to hex and argb stay in sync and round trip`() {
        val cyan = ArcColorSpectrum.argbForHue(180f)
        assertThat(ArcColorSpectrum.hexForHue(180f))
            .isEqualTo(String.format("#%06X", cyan and 0xFFFFFF))
        assertThat(ArcColorSpectrum.hexForHue(180f)).startsWith("#")
        assertThat(ArcColorSpectrum.hexForHue(180f)).hasLength(7)
        // Cyan is mostly green + blue, with little red.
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
