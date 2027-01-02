package com.unshoo.pixelmusic.data.volume

import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Geometry shared by the dedicated dual-arc control surface.
 *
 * Both arcs are upper semicircles around the same centre: volume on the outside and the colour
 * spectrum just inside it. All values are fractions of the view radius. The start and tracking
 * bands leave a clear radial gap so a finger that lands on one arc can never drive the other.
 */
object DualArcGeometry {
    const val VOLUME_RADIUS_FRACTION = 0.878f
    const val COLOR_RADIUS_FRACTION = 0.650f

    const val VOLUME_MIN_START_FRACTION = 0.795f
    const val VOLUME_MAX_START_FRACTION = 0.985f
    const val VOLUME_MIN_TRACK_FRACTION = 0.780f
    const val VOLUME_MAX_TRACK_FRACTION = 0.992f
    const val VOLUME_RADIAL_TOLERANCE_FRACTION = 0.05f

    const val COLOR_MIN_START_FRACTION = 0.535f
    const val COLOR_MAX_START_FRACTION = 0.725f
    const val COLOR_MIN_TRACK_FRACTION = 0.490f
    const val COLOR_MAX_TRACK_FRACTION = 0.745f
    const val COLOR_RADIAL_TOLERANCE_FRACTION = 0.14f
}

data class ArcColorGestureConfig(
    val minStartRadiusFraction: Float = DualArcGeometry.COLOR_MIN_START_FRACTION,
    val maxStartRadiusFraction: Float = DualArcGeometry.COLOR_MAX_START_FRACTION,
    val minArcRadiusFraction: Float = DualArcGeometry.COLOR_MIN_TRACK_FRACTION,
    val maxArcRadiusFraction: Float = DualArcGeometry.COLOR_MAX_TRACK_FRACTION,
    /** Maximum radial drift from the radius latched at pointer-down, relative to that radius. */
    val radialToleranceFraction: Float = DualArcGeometry.COLOR_RADIAL_TOLERANCE_FRACTION,
    /** Small tolerance below the horizontal diameter for real-finger wobble. */
    val upperHalfToleranceFraction: Float = 0.02f,
    /** Hue travelled from the left endpoint (0°) to the right endpoint. */
    val hueSpanDegrees: Float = ArcColorSpectrum.HUE_SPAN_DEGREES
)

enum class ArcColorGesturePhase {
    IDLE,

    /** A valid finger owns the colour arc; the value may be previewed. */
    ACTIVE,
    CANCELLED,
    COMPLETED
}

data class ArcColorGestureSnapshot(
    val phase: ArcColorGesturePhase = ArcColorGesturePhase.IDLE,
    /** Normalised angular position, 0 at the left endpoint and 1 at the right endpoint. */
    val progress: Float = 0f,
    val hueDegrees: Float = 0f,
    val radialDeviationFraction: Float = 0f
) {
    /** Only an active/completed gesture may change the persisted colour. */
    val committedHueOrNull: Float?
        get() = if (phase == ArcColorGesturePhase.ACTIVE ||
            phase == ArcColorGesturePhase.COMPLETED
        ) {
            hueDegrees
        } else {
            null
        }
}

/**
 * Pure absolute-position recogniser for the lower rainbow arc.
 *
 * Unlike the volume dial this gesture is not relative: the finger's current angular position
 * selects the hue directly. A valid pointer-down therefore previews the hue immediately, which
 * also makes a tap a complete selection. The pointer keeps ownership until release; multi-touch,
 * leaving the annulus, crossing into the volume band or moving into the lower half cancels the
 * gesture so the caller can restore the exact pre-gesture mode and hue.
 */
class ArcColorGestureRecognizer(
    private val config: ArcColorGestureConfig = ArcColorGestureConfig()
) {
    private var phase = ArcColorGesturePhase.IDLE
    private var centerX = 0f
    private var centerY = 0f
    private var viewRadius = 0f
    private var radiusAtDown = 0f
    private var touchSlopPx = 0f
    private var pathLengthPx = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var snapshot = ArcColorGestureSnapshot()

    fun onDown(
        x: Float,
        y: Float,
        centerX: Float,
        centerY: Float,
        viewRadius: Float,
        touchSlopPx: Float,
        pointerCount: Int = 1
    ): ArcColorGestureSnapshot {
        reset()
        this.centerX = centerX
        this.centerY = centerY
        this.viewRadius = viewRadius
        this.touchSlopPx = touchSlopPx.coerceAtLeast(0f)
        if (pointerCount != 1 || viewRadius <= 0f || !x.isFinite() || !y.isFinite()) {
            return cancelled()
        }

        val dx = x - centerX
        val dy = y - centerY
        val radius = hypot(dx, dy)
        val radiusFraction = radius / viewRadius
        if (dy > viewRadius * config.upperHalfToleranceFraction ||
            radiusFraction < config.minStartRadiusFraction ||
            radiusFraction > config.maxStartRadiusFraction
        ) {
            return cancelled()
        }

        radiusAtDown = radius
        lastX = x
        lastY = y
        pathLengthPx = 0f
        snapshot = positionSnapshot(dx, dy, radialDeviation = 0f)
        phase = ArcColorGesturePhase.ACTIVE
        return snapshot
    }

    fun onMove(
        x: Float,
        y: Float,
        pointerCount: Int = 1
    ): ArcColorGestureSnapshot {
        if (phase != ArcColorGesturePhase.ACTIVE) return snapshot
        if (pointerCount != 1 || viewRadius <= 0f || !x.isFinite() || !y.isFinite()) {
            return cancelled()
        }

        val dx = x - centerX
        val dy = y - centerY
        val radius = hypot(dx, dy)
        val radiusFraction = radius / viewRadius
        val deviation = abs(radius - radiusAtDown) / radiusAtDown
        if (dy > viewRadius * config.upperHalfToleranceFraction ||
            radiusFraction < config.minArcRadiusFraction ||
            radiusFraction > config.maxArcRadiusFraction ||
            deviation > config.radialToleranceFraction
        ) {
            return cancelled()
        }

        pathLengthPx += hypot(x - lastX, y - lastY)
        lastX = x
        lastY = y
        // A tap is selected on pointer-down. Tiny wobble below touch slop keeps that exact
        // selection instead of letting finger jitter drag the hue around.
        if (pathLengthPx > touchSlopPx) {
            snapshot = positionSnapshot(dx, dy, deviation)
        }
        return snapshot
    }

    fun onUp(): ArcColorGestureSnapshot {
        if (phase == ArcColorGesturePhase.ACTIVE) {
            phase = ArcColorGesturePhase.COMPLETED
        }
        return snapshot.copy(phase = phase)
    }

    fun onCancel(): ArcColorGestureSnapshot = cancelled()

    private fun reset() {
        phase = ArcColorGesturePhase.IDLE
        centerX = 0f
        centerY = 0f
        viewRadius = 0f
        radiusAtDown = 0f
        touchSlopPx = 0f
        pathLengthPx = 0f
        lastX = 0f
        lastY = 0f
        snapshot = ArcColorGestureSnapshot()
    }

    private fun cancelled(): ArcColorGestureSnapshot {
        phase = ArcColorGesturePhase.CANCELLED
        snapshot = snapshot.copy(phase = ArcColorGesturePhase.CANCELLED)
        return snapshot
    }

    private fun positionSnapshot(
        dx: Float,
        dy: Float,
        radialDeviation: Float
    ): ArcColorGestureSnapshot {
        val progress = upperSemicircleProgress(dx, dy)
        return ArcColorGestureSnapshot(
            phase = ArcColorGesturePhase.ACTIVE,
            progress = progress,
            hueDegrees = progress * config.hueSpanDegrees,
            radialDeviationFraction = radialDeviation
        )
    }

    companion object {
        /**
         * Maps an upper-semicircle offset to 0..1. Screen angles run -180° (left) to 0° (right);
         * a point in the small below-diameter tolerance snaps to the endpoint on its own side.
         */
        fun upperSemicircleProgress(dx: Float, dy: Float): Float {
            if (dx == 0f && dy == 0f) return 0f
            val raw = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
            val angle = if (raw > 0f) {
                if (dx >= 0f) 0f else -180f
            } else {
                raw.coerceIn(-180f, 0f)
            }
            return ((angle + 180f) / 180f).coerceIn(0f, 1f)
        }
    }
}

/** Continuous hue mapping, names and preview formatting for the lower rainbow arc. */
object ArcColorSpectrum {
    /**
     * Hue 0 (red) at the left endpoint through magenta (300°) at the right endpoint. Stopping at
     * magenta covers every requested hue in order and avoids repeating red where the endpoints
     * would meet on a full 360° wheel.
     */
    const val HUE_SPAN_DEGREES = 300f

    private val NAMED_HUES = listOf(
        0f to "Red",
        30f to "Orange",
        60f to "Yellow",
        90f to "Lime",
        120f to "Green",
        150f to "Teal",
        180f to "Cyan",
        210f to "Azure",
        240f to "Blue",
        265f to "Indigo",
        290f to "Violet",
        305f to "Magenta",
        325f to "Rose"
    )

    /** Normalised gesture progress → unwrapped hue in 0..[hueSpanDegrees]. */
    fun hueDegreesForProgress(
        progress: Float,
        hueSpanDegrees: Float = HUE_SPAN_DEGREES
    ): Float = progress.coerceIn(0f, 1f) * hueSpanDegrees

    /** Hue → the indicator's position along the gradient arc (0..1). */
    fun progressForHue(hueDegrees: Float, hueSpanDegrees: Float = HUE_SPAN_DEGREES): Float {
        if (!hueDegrees.isFinite() || hueSpanDegrees <= 0f) return 0f
        val wrapped = ((hueDegrees % 360f) + 360f) % 360f
        return (wrapped / hueSpanDegrees).coerceIn(0f, 1f)
    }

    /** Stable human-readable hue name used in the live readout. */
    fun hueName(hueDegrees: Float): String {
        if (!hueDegrees.isFinite()) return NAMED_HUES.first().second
        val wrapped = ((hueDegrees % 360f) + 360f) % 360f
        var best = NAMED_HUES.first()
        var bestDistance = Float.MAX_VALUE
        NAMED_HUES.forEach { candidate ->
            val raw = abs(candidate.first - wrapped)
            val distance = minOf(raw, 360f - raw)
            if (distance < bestDistance) {
                bestDistance = distance
                best = candidate
            }
        }
        return best.second
    }

    /** Opaque ARGB preview colour for a hue: the same mapping used by the visualizer bars. */
    fun argbForHue(
        hueDegrees: Float,
        saturation: Float = 0.82f,
        value: Float = 0.95f
    ): Int {
        val hue = if (hueDegrees.isFinite()) ((hueDegrees % 360f) + 360f) % 360f else 0f
        val s = saturation.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val chroma = v * s
        val x = chroma * (1f - abs((hue / 60f) % 2f - 1f))
        val m = v - chroma
        val (r1, g1, b1) = when {
            hue < 60f -> Triple(chroma, x, 0f)
            hue < 120f -> Triple(x, chroma, 0f)
            hue < 180f -> Triple(0f, chroma, x)
            hue < 240f -> Triple(0f, x, chroma)
            hue < 300f -> Triple(x, 0f, chroma)
            else -> Triple(chroma, 0f, x)
        }
        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Upper-case #RRGGBB string shown under the hue name. */
    fun hexForHue(hueDegrees: Float): String =
        String.format(Locale.US, "#%06X", argbForHue(hueDegrees) and 0xFFFFFF)

    /** Extracts the HSV hue (0..360 unless achromatic) of an ARGB colour. */
    fun hueOfArgb(argb: Int): Float {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val maximum = maxOf(r, g, b)
        val minimum = minOf(r, g, b)
        val delta = maximum - minimum
        if (delta <= 0.0001f) return 0f
        val raw = when (maximum) {
            r -> 60f * (((g - b) / delta) % 6f)
            g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        return ((raw % 360f) + 360f) % 360f
    }
}
