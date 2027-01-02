package com.unshoo.pixelmusic.data.model

import kotlin.math.abs
import kotlin.math.pow

/** Response feel for partial arcs. A full arc always applies the configured full-arc amount. */
enum class GestureVolumeSensitivity(
    val storageKey: String,
    val curveExponent: Float
) {
    LOW("low", 1.35f),
    MEDIUM("medium", 1.0f),
    HIGH("high", 0.72f);

    companion object {
        fun fromStorageKey(value: String?): GestureVolumeSensitivity =
            entries.firstOrNull { it.storageKey == value } ?: MEDIUM
    }
}

/**
 * Persisted preferences for the upper-arc volume gesture.
 *
 * The actual volume is not duplicated here: it is the existing system media-stream volume owned
 * by [com.unshoo.pixelmusic.data.service.MediaVolumeController] and shared with Equalizer.
 */
data class GestureVolumeSettings(
    val enabled: Boolean = true,
    val sensitivity: GestureVolumeSensitivity = GestureVolumeSensitivity.MEDIUM,
    val fullArcAdjustmentPercent: Int = DEFAULT_FULL_ARC_ADJUSTMENT_PERCENT,
    val hapticsEnabled: Boolean = true,
    val indicatorEnabled: Boolean = true
) {
    fun sanitized(): GestureVolumeSettings = copy(
        fullArcAdjustmentPercent = fullArcAdjustmentPercent
            .takeIf { it in FULL_ARC_OPTIONS }
            ?: DEFAULT_FULL_ARC_ADJUSTMENT_PERCENT
    )

    companion object {
        const val DEFAULT_FULL_ARC_ADJUSTMENT_PERCENT = 20
        val FULL_ARC_OPTIONS = listOf(10, 20, 30, 40, 50)
        const val FULL_ARC_DEGREES = 180f
    }
}

/**
 * Converts a signed arc displacement fraction (positive = left-to-right, negative = right-to-left)
 * into a player-volume delta in `0..1` units. The default sensitivity is linear:
 * 25% of arc = 5 percentage points when a full arc is configured to 20.
 */
fun arcVolumeDeltaFraction(
    signedGestureFraction: Float,
    settings: GestureVolumeSettings
): Float {
    if (!settings.enabled || !signedGestureFraction.isFinite()) return 0f
    val raw = signedGestureFraction.coerceIn(-1f, 1f)
    if (raw == 0f) return 0f
    val magnitude = abs(raw).pow(settings.sensitivity.curveExponent).coerceIn(0f, 1f)
    return magnitude * (settings.fullArcAdjustmentPercent.coerceIn(0, 100) / 100f) *
        if (raw < 0f) -1f else 1f
}

/**
 * Applies the arc delta to the volume captured when the gesture began. Always deriving from the
 * baseline prevents cumulative rounding drift and makes direction reversals work naturally.
 */
fun arcVolumeTargetFraction(
    baselineVolume: Float,
    signedGestureFraction: Float,
    settings: GestureVolumeSettings
): Float {
    val baseline = if (baselineVolume.isFinite()) baselineVolume.coerceIn(0f, 1f) else 0f
    if (!settings.enabled) return baseline
    return (baseline + arcVolumeDeltaFraction(signedGestureFraction, settings))
        .coerceIn(0f, 1f)
}
