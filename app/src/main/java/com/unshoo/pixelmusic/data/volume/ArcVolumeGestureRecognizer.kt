package com.unshoo.pixelmusic.data.volume

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

/**
 * Tunable geometry and recognition thresholds for the upper-arc volume gesture.
 *
 * Angles are in Android screen coordinates: the centre is (Cx, Cy), the upper semicircle spans
 * screen angles -180° (left) → -90° (top) → 0° (right), and clockwise travel increases volume.
 */
data class ArcVolumeGestureConfig(
    /** The finger must begin in this annulus around the circular player centre. */
    val minStartRadiusFraction: Float = 0.64f,
    val maxStartRadiusFraction: Float = 0.99f,
    /** Maximum radial drift from the radius selected at pointer-down, relative to that radius. */
    val radialToleranceFraction: Float = 0.17f,
    /** Deliberate movement needed before a gesture is accepted. */
    val minimumAngularTravelDegrees: Float = 45f,
    /** Angular span that represents the configured full-arc volume adjustment. */
    val fullArcDegrees: Float = 180f,
    /** Share of pre-recognition travel that must agree with the net direction. */
    val directionConsistencyShare: Float = 0.70f,
    /**
     * Minimum net turning of the finger path tangent before acceptance. A straight horizontal
     * chord has almost no turning even when it crosses the upper half, whereas a real arc turns
     * its tangent by the same amount as its angular travel.
     */
    val minimumCurvatureDegrees: Float = 12f,
    /** Small tolerance below the horizontal diameter for real-finger wobble. */
    val upperHalfToleranceFraction: Float = 0.02f,
    /** Never allow a tracking gesture to collapse through the artwork/centre. */
    val minArcRadiusFraction: Float = 0.50f,
    /** Upper limit of the tracking band; the dual surface keeps this below the outer edge. */
    val maxArcRadiusFraction: Float = 1.20f,
    /** Reject implausible single-event angle jumps (e.g. a synthetic teleport across the dial). */
    val maxAngularStepDegrees: Float = 65f
)

enum class ArcVolumeGesturePhase {
    IDLE,
    TRACKING,
    RECOGNIZED,
    CANCELLED,
    COMPLETED
}

data class ArcVolumeGestureSnapshot(
    val phase: ArcVolumeGesturePhase = ArcVolumeGesturePhase.IDLE,
    /** Signed unwrapped angular movement from pointer-down; positive is left→right. */
    val signedAngleDegrees: Float = 0f,
    /** Signed angular movement divided by the full-arc span, clamped to -1..1. */
    val signedFraction: Float = 0f,
    val radialDeviationFraction: Float = 0f,
    val curvatureDegrees: Float = 0f
) {
    val volumeGestureFraction: Float
        get() = if (phase == ArcVolumeGesturePhase.RECOGNIZED ||
            phase == ArcVolumeGesturePhase.COMPLETED
        ) {
            signedFraction
        } else {
            0f
        }
}

/**
 * Pure, event-driven recognizer for the upper semicircular volume dial.
 *
 * It never looks at horizontal distance to decide direction: direction and progress are derived
 * from the shortest signed angular increment around the player centre. The initial arc radius is
 * latched at pointer-down and every later sample must stay within the configured radial band, in
 * the upper half, and away from the centre. Recognition requires enough angular travel, consistent
 * direction, and more actual path length than the platform touch slop.
 *
 * After recognition, reversals immediately reduce or invert the signed value, which lets the
 * caller update volume progressively and symmetrically in either direction.
 */
class ArcVolumeGestureRecognizer(
    private val config: ArcVolumeGestureConfig = ArcVolumeGestureConfig()
) {
    private var phase = ArcVolumeGesturePhase.IDLE
    private var centerX = 0f
    private var centerY = 0f
    private var viewRadius = 0f
    private var radiusAtDown = 0f
    private var lastAngleDegrees = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var touchSlopPx = 0f
    private var pathLengthPx = 0f
    private var cumulativeAngleDegrees = 0f
    private var positiveTravelDegrees = 0f
    private var negativeTravelDegrees = 0f
    private var radialDeviationFraction = 0f
    private var anchorX = 0f
    private var anchorY = 0f
    private var previousDirectionDegrees: Float? = null
    private var cumulativeTangentTurnDegrees = 0f

    fun onDown(
        x: Float,
        y: Float,
        centerX: Float,
        centerY: Float,
        viewRadius: Float,
        touchSlopPx: Float,
        pointerCount: Int = 1
    ): ArcVolumeGestureSnapshot {
        reset()
        this.centerX = centerX
        this.centerY = centerY
        this.viewRadius = viewRadius
        this.touchSlopPx = touchSlopPx.coerceAtLeast(0f)
        if (pointerCount != 1 || viewRadius <= 0f || !x.isFinite() || !y.isFinite()) {
            return failedSnapshot()
        }

        val dx = x - centerX
        val dy = y - centerY
        val radius = hypot(dx, dy)
        val radiusFraction = radius / viewRadius
        val inUpperHalf = dy <= viewRadius * config.upperHalfToleranceFraction
        if (!inUpperHalf ||
            radiusFraction < config.minStartRadiusFraction ||
            radiusFraction > config.maxStartRadiusFraction
        ) {
            return failedSnapshot()
        }

        radiusAtDown = radius
        lastAngleDegrees = upperArcAngleDegrees(dx, dy)
        lastX = x
        lastY = y
        anchorX = x
        anchorY = y
        radialDeviationFraction = 0f
        phase = ArcVolumeGesturePhase.TRACKING
        return snapshot()
    }

    fun onMove(
        x: Float,
        y: Float,
        pointerCount: Int = 1
    ): ArcVolumeGestureSnapshot {
        if (phase != ArcVolumeGesturePhase.TRACKING &&
            phase != ArcVolumeGesturePhase.RECOGNIZED
        ) {
            return snapshot()
        }
        if (pointerCount != 1 || viewRadius <= 0f || !x.isFinite() || !y.isFinite()) {
            return failedSnapshot()
        }

        val dx = x - centerX
        val dy = y - centerY
        val radius = hypot(dx, dy)
        val radiusFraction = radius / viewRadius
        if (dy > viewRadius * config.upperHalfToleranceFraction ||
            radiusFraction < config.minArcRadiusFraction ||
            radiusFraction > config.maxArcRadiusFraction
        ) {
            return failedSnapshot()
        }

        val deviation = abs(radius - radiusAtDown) / radiusAtDown
        if (deviation > config.radialToleranceFraction) {
            return failedSnapshot()
        }
        radialDeviationFraction = deviation

        val angleDegrees = upperArcAngleDegrees(dx, dy)
        val deltaDegrees = shortestDeltaDegrees(from = lastAngleDegrees, to = angleDegrees)
        if (abs(deltaDegrees) > config.maxAngularStepDegrees) {
            return failedSnapshot()
        }

        pathLengthPx += hypot(x - lastX, y - lastY)
        if (deltaDegrees > 0f) {
            positiveTravelDegrees += deltaDegrees
        } else {
            negativeTravelDegrees += -deltaDegrees
        }
        cumulativeAngleDegrees += deltaDegrees
        lastAngleDegrees = angleDegrees

        // Measure actual curvature from the path tangent, not just the chord's endpoints.
        val curvatureStepPx = max(3f, touchSlopPx * 0.35f)
        if (hypot(x - anchorX, y - anchorY) >= curvatureStepPx) {
            val direction = Math.toDegrees(
                atan2((y - anchorY).toDouble(), (x - anchorX).toDouble())
            ).toFloat()
            previousDirectionDegrees?.let { previous ->
                cumulativeTangentTurnDegrees += shortestDeltaDegrees(previous, direction)
            }
            previousDirectionDegrees = direction
            anchorX = x
            anchorY = y
        }
        lastX = x
        lastY = y

        if (phase == ArcVolumeGesturePhase.TRACKING) {
            val totalTravel = positiveTravelDegrees + negativeTravelDegrees
            val consistency = if (totalTravel > 0f) {
                max(positiveTravelDegrees, negativeTravelDegrees) / totalTravel
            } else {
                0f
            }
            if (abs(cumulativeAngleDegrees) >= config.minimumAngularTravelDegrees &&
                consistency >= config.directionConsistencyShare &&
                pathLengthPx >= touchSlopPx &&
                abs(cumulativeTangentTurnDegrees) >= config.minimumCurvatureDegrees &&
                cumulativeTangentTurnDegrees * cumulativeAngleDegrees > 0f
            ) {
                phase = ArcVolumeGesturePhase.RECOGNIZED
            }
        }
        return snapshot()
    }

    fun onUp(): ArcVolumeGestureSnapshot {
        if (phase == ArcVolumeGesturePhase.RECOGNIZED) {
            phase = ArcVolumeGesturePhase.COMPLETED
        } else if (phase == ArcVolumeGesturePhase.TRACKING) {
            phase = ArcVolumeGesturePhase.CANCELLED
        }
        return snapshot()
    }

    fun onCancel(): ArcVolumeGestureSnapshot = failedSnapshot()

    private fun failedSnapshot(): ArcVolumeGestureSnapshot {
        phase = ArcVolumeGesturePhase.CANCELLED
        return snapshot()
    }

    private fun snapshot(): ArcVolumeGestureSnapshot {
        val fullArc = config.fullArcDegrees.takeIf { it > 0f } ?: 180f
        return ArcVolumeGestureSnapshot(
            phase = phase,
            signedAngleDegrees = cumulativeAngleDegrees,
            signedFraction = (cumulativeAngleDegrees / fullArc).coerceIn(-1f, 1f),
            radialDeviationFraction = radialDeviationFraction,
            curvatureDegrees = cumulativeTangentTurnDegrees
        )
    }

    private fun reset() {
        phase = ArcVolumeGesturePhase.IDLE
        centerX = 0f
        centerY = 0f
        viewRadius = 0f
        radiusAtDown = 0f
        lastAngleDegrees = 0f
        lastX = 0f
        lastY = 0f
        touchSlopPx = 0f
        pathLengthPx = 0f
        cumulativeAngleDegrees = 0f
        positiveTravelDegrees = 0f
        negativeTravelDegrees = 0f
        radialDeviationFraction = 0f
        anchorX = 0f
        anchorY = 0f
        previousDirectionDegrees = null
        cumulativeTangentTurnDegrees = 0f
    }

    private companion object {
        /**
         * Maps the upper half of the Android screen circle to -180..0 degrees.
         * `atan2(dy, dx)` returns +180 at the exact left seam; the upper arc uses -180 there.
         */
        fun upperArcAngleDegrees(dx: Float, dy: Float): Float {
            val raw = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
            return if (raw > 0f) raw - 360f else raw
        }

        fun shortestDeltaDegrees(from: Float, to: Float): Float {
            var delta = (to - from + 180f) % 360f
            if (delta < 0f) delta += 360f
            return delta - 180f
        }
    }
}
