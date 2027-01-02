package com.unshoo.pixelmusic.data.model

import kotlinx.serialization.Serializable

/**
 * User-facing colour overrides for the circular vinyl visualizer.
 *
 * A preset is applied without any custom swatches. [PRESET_AUTO] follows the current track's
 * artwork and deterministic palette; [PRESET_CUSTOM] layers the nullable colour channels over
 * that same song-aware palette so a partial override still has a coherent fallback.
 * [PRESET_MANUAL_HUE] derives the whole animated palette from [manualHueDegrees] and ignores
 * artwork swatches, so the chosen colour survives every track change.
 */
@Serializable
data class VisualizerCustomization(
    val preset: String = PRESET_AUTO,
    val background: Int? = null,
    val primary: Int? = null,
    val secondary: Int? = null,
    val highlight: Int? = null,
    val ring: Int? = null,
    val control: Int? = null,
    val text: Int? = null,
    /** Selected position in the hue spectrum when [preset] is [PRESET_MANUAL_HUE]. */
    val manualHueDegrees: Float = 0f
) {
    fun sanitized(): VisualizerCustomization {
        val safePreset = preset.takeIf { it in ALL_PRESETS } ?: PRESET_AUTO
        return copy(
            preset = safePreset,
            background = background.opaqueOrNull(),
            primary = primary.opaqueOrNull(),
            secondary = secondary.opaqueOrNull(),
            highlight = highlight.opaqueOrNull(),
            ring = ring.opaqueOrNull(),
            control = control.opaqueOrNull(),
            text = text.opaqueOrNull(),
            manualHueDegrees = wrapHueDegrees(manualHueDegrees)
        )
    }

    /** True when the lower colour arc should reflect and edit the manual hue. */
    val isManualHue: Boolean get() = preset == PRESET_MANUAL_HUE

    fun colorFor(channel: VisualizerColorChannel): Int? = when (channel) {
        VisualizerColorChannel.Background -> background
        VisualizerColorChannel.Primary -> primary
        VisualizerColorChannel.Secondary -> secondary
        VisualizerColorChannel.Highlight -> highlight
        VisualizerColorChannel.Ring -> ring
        VisualizerColorChannel.Control -> control
        VisualizerColorChannel.Text -> text
    }

    fun withColor(channel: VisualizerColorChannel, color: Int?): VisualizerCustomization {
        val opaque = color.opaqueOrNull()
        return when (channel) {
            VisualizerColorChannel.Background -> copy(background = opaque)
            VisualizerColorChannel.Primary -> copy(primary = opaque)
            VisualizerColorChannel.Secondary -> copy(secondary = opaque)
            VisualizerColorChannel.Highlight -> copy(highlight = opaque)
            VisualizerColorChannel.Ring -> copy(ring = opaque)
            VisualizerColorChannel.Control -> copy(control = opaque)
            VisualizerColorChannel.Text -> copy(text = opaque)
        }
    }

    companion object {
        const val PRESET_AUTO = "auto"
        const val PRESET_CUSTOM = "custom"
        const val PRESET_MANUAL_HUE = "manual_hue"
        const val PRESET_VIOLET = "violet"
        const val PRESET_MAGENTA = "magenta"
        const val PRESET_GOLD = "gold"
        const val PRESET_TEAL = "teal"
        const val PRESET_AMBER = "amber"
        const val PRESET_ROSE = "rose"
        const val PRESET_EMERALD = "emerald"
        const val PRESET_ICE = "ice"

        val NAMED_PRESETS = listOf(
            PRESET_VIOLET,
            PRESET_MAGENTA,
            PRESET_GOLD,
            PRESET_TEAL,
            PRESET_AMBER,
            PRESET_ROSE,
            PRESET_EMERALD,
            PRESET_ICE
        )
        /** Presets offered as chips in the Vinyl colour studio (manual hue is set by the lower arc). */
        val STUDIO_PRESETS = listOf(PRESET_AUTO, PRESET_CUSTOM) + NAMED_PRESETS
        /** Every persisted preset id, including the dual-arc manual hue mode. */
        val ALL_PRESETS = STUDIO_PRESETS + PRESET_MANUAL_HUE
    }
}

/** Wraps any hue into 0..360 and maps non-finite values to red. */
internal fun wrapHueDegrees(hueDegrees: Float): Float {
    if (!hueDegrees.isFinite()) return 0f
    return ((hueDegrees % 360f) + 360f) % 360f
}

/** The independently editable colour channels shown in the visualizer studio. */
enum class VisualizerColorChannel {
    Background,
    Primary,
    Secondary,
    Highlight,
    Ring,
    Control,
    Text
}

/**
 * Serializable, transport-safe snapshot of the visualizer preferences needed by the home-screen
 * widget. Keeping this on [PlayerInfo] means Glance compositions never need to read DataStore.
 */
@Serializable
data class WidgetVisualizerOptions(
    val artworkRotationEnabled: Boolean = true,
    val rotationPeriodSeconds: Int = 20,
    val radialRaysEnabled: Boolean = true,
    val movementIntensity: Float = 0.7f,
    val automaticColorChangesEnabled: Boolean = true,
    val artworkColorsEnabled: Boolean = true,
    val batterySavingMode: Boolean = false,
    val customization: VisualizerCustomization = VisualizerCustomization()
)

private fun Int?.opaqueOrNull(): Int? {
    val value = this ?: return null
    if (value == 0) return null
    return value or 0xFF000000.toInt()
}
