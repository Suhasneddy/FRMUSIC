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
 * spectrum just inside it. All values are fractions of the view radius.
 *
 * The upper half of the dial is one continuous, forgiving touch area split by an exclusive
 * nearest-arc boundary at [HIT_BOUNDARY_RADIUS_FRACTION]. A pointer-down below that radius owns
 * the colour arc; a pointer-down at or above it owns the volume arc. There is no dead strip
 * between the two visible tracks (real fingertips are much wider than the painted 10 dp gap).
 * Once ownership is assigned, radial wobble is ignored so the finger keeps that control until it
 * is released, enters the lower half, collapses into the centre or leaves the dial entirely.
 */
object DualArcGeometry {
    const val VOLUME_RADIUS_FRACTION = 0.878f
    const val COLOR_RADIUS_FRACTION = 0.650f

    /** Midpoint of the two centrelines: colour below, volume at or above, never both. */
    const val HIT_BOUNDARY_RADIUS_FRACTION = 0.764f
    /** Inner edge of the colour touch area. The centre readout itself is below the diameter. */
    const val COLOR_MIN_HIT_RADIUS_FRACTION = 0.50f
    /** Outer edge of the volume touch area, just inside the dial's circular boundary. */
    const val VOLUME_MAX_HIT_RADIUS_FRACTION = 0.995f

    /** Generous wobble allowance below the horizontal diameter while still excluding the readout. */
    const val UPPER_HALF_TOLERANCE_FRACTION = 0.06f

    /** Only used after ownership is claimed: reject a collapse into the centre or a lost pointer. */
    const val TRACK_MIN_RADIUS_FRACTION = 0.32f
    const val TRACK_MAX_RADIUS_FRACTION = 1.50f

    /**
     * Exclusive ownership classifier for a pointer-down. Returns `null` outside the usable upper
     * area (too close to the centre, outside the dial, or in the lower half).
     */
    fun targetFor(dx: Float, dy: Float, viewRadius: Float): DualArcTarget? {
        if (viewRadius <= 0f || !dx.isFinite() || !dy.isFinite()) return null
        return targetForRadius(
            radiusFraction = hypot(dx, dy) / viewRadius,
            dyFraction = dy / viewRadius
        )
    }

    /** Pure version used by tests and the classifier above. */
    fun targetForRadius(radiusFraction: Float, dyFraction: Float): DualArcTarget? {
        if (!radiusFraction.isFinite() || !dyFraction.isFinite()) return null
        if (dyFraction > UPPER_HALF_TOLERANCE_FRACTION) return null
        if (radiusFraction < COLOR_MIN_HIT_RADIUS_FRACTION) return null
        if (radiusFraction > VOLUME_MAX_HIT_RADIUS_FRACTION) return null
        return if (radiusFraction >= HIT_BOUNDARY_RADIUS_FRACTION) {
            DualArcTarget.VOLUME
        } else {
            DualArcTarget.COLOUR
        }
    }

    /**
     * Dual-panel volume configuration: the exact same relative angular mapping and persisted
     * sensitivity curves as the Now Playing overlay, but tuned for a real fingertip on a
     * dedicated dial. Radial deviation deliberately does not cancel ownership, and recognition
     * starts after a much smaller, still-deliberate arc than the in-player gesture.
     */
    fun volumeGestureConfig(): ArcVolumeGestureConfig = ArcVolumeGestureConfig(
        minStartRadiusFraction = HIT_BOUNDARY_RADIUS_FRACTION,
        maxStartRadiusFraction = VOLUME_MAX_HIT_RADIUS_FRACTION,
        radialToleranceFraction = 1.0f,
        minimumAngularTravelDegrees = 10f,
        directionConsistencyShare = 0.60f,
        minimumCurvatureDegrees = 6f,
        upperHalfToleranceFraction = UPPER_HALF_TOLERANCE_FRACTION,
        minArcRadiusFraction = TRACK_MIN_RADIUS_FRACTION,
        maxArcRadiusFraction = TRACK_MAX_RADIUS_FRACTION,
        maxAngularStepDegrees = 90f
    )
}

/** Which arc owns a pointer that went down in the shared upper touch area. */
enum class DualArcTarget { VOLUME, COLOUR }

data class ArcColorGestureConfig(
    /** Inner edge of the colour region; the classifier assigns everything below the boundary. */
    val minStartRadiusFraction: Float = DualArcGeometry.COLOR_MIN_HIT_RADIUS_FRACTION,
    /** Exclusive upper edge of the colour region: at the boundary the volume arc owns the touch. */
    val maxStartRadiusFraction: Float = DualArcGeometry.HIT_BOUNDARY_RADIUS_FRACTION,
    /** Loose tracking guards after ownership; radial wobble inside these bounds never cancels. */
    val minArcRadiusFraction: Float = DualArcGeometry.TRACK_MIN_RADIUS_FRACTION,
    val maxArcRadiusFraction: Float = DualArcGeometry.TRACK_MAX_RADIUS_FRACTION,
    /** Wobble allowance below the horizontal diameter before the gesture is restored. */
    val upperHalfToleranceFraction: Float = DualArcGeometry.UPPER_HALF_TOLERANCE_FRACTION,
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
 * makes a tap a complete selection, and every subsequent sample updates the hue with no touch
 * slop delay. The pointer keeps ownership through radial wobble, including drifting across the
 * old gap or over the volume track; this arc alone owns it until release. A second finger,
 * moving into the lower half/readout, collapsing into the centre, leaving the dial entirely or a
 * system cancellation restores the exact pre-gesture mode and hue.
 */
class ArcColorGestureRecognizer(
    private val config: ArcColorGestureConfig = ArcColorGestureConfig()
) {
    private var phase = ArcColorGesturePhase.IDLE
    private var centerX = 0f
    private var centerY = 0f
    private var viewRadius = 0f
    private var radiusAtDown = 0f
    private var snapshot = ArcColorGestureSnapshot()

    fun onDown(
        x: Float,
        y: Float,
        centerX: Float,
        centerY: Float,
        viewRadius: Float,
        pointerCount: Int = 1
    ): ArcColorGestureSnapshot {
        reset()
        this.centerX = centerX
        this.centerY = centerY
        this.viewRadius = viewRadius
        if (pointerCount != 1 || viewRadius <= 0f || !x.isFinite() || !y.isFinite()) {
            return cancelled()
        }

        val dx = x - centerX
        val dy = y - centerY
        val radius = hypot(dx, dy)
        val radiusFraction = radius / viewRadius
        if (dy > viewRadius * config.upperHalfToleranceFraction ||
            radiusFraction < config.minStartRadiusFraction ||
            radiusFraction >= config.maxStartRadiusFraction
        ) {
            return cancelled()
        }

        radiusAtDown = radius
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
            radiusFraction > config.maxArcRadiusFraction
        ) {
            return cancelled()
        }

        // Immediately follow every sample. There is intentionally no touch-slop gate: the
        // selection must feel live even for very small hue refinements.
        snapshot = positionSnapshot(dx, dy, deviation)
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
