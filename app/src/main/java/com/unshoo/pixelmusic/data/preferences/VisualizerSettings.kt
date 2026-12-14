package com.unshoo.pixelmusic.data.preferences

data class VisualizerSettings(
    val artworkRotationEnabled: Boolean = true,
    val rotationPeriodSeconds: Int = 20,
    val radialRaysEnabled: Boolean = true,
    val movementIntensity: Float = 0.7f,
    val automaticColorChangesEnabled: Boolean = true,
    val artworkColorsEnabled: Boolean = true,
    val batterySavingMode: Boolean = false
) {
    fun sanitized(): VisualizerSettings = copy(
        rotationPeriodSeconds = rotationPeriodSeconds.takeIf { it in ROTATION_PERIOD_OPTIONS }
            ?: DEFAULT_ROTATION_PERIOD_SECONDS,
        movementIntensity = movementIntensity.coerceIn(0f, 1f)
    )

    companion object {
        const val DEFAULT_ROTATION_PERIOD_SECONDS = 20
        val ROTATION_PERIOD_OPTIONS = setOf(12, 20, 30)
    }
}
