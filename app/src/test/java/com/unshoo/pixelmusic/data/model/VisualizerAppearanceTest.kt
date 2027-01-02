package com.unshoo.pixelmusic.data.model

import com.google.common.truth.Truth.assertThat
import com.unshoo.pixelmusic.data.preferences.VisualizerSettings
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test

class VisualizerAppearanceTest {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    @Test
    fun `customization sanitizes unknown presets, alpha, and empty colors`() {
        val raw = VisualizerCustomization(
            preset = "not-a-preset",
            background = 0x00112233,
            primary = 0x80AABBCC.toInt(),
            secondary = 0,
            highlight = -1,
            ring = null,
            control = 0x00000000,
            text = 0x010203
        )

        val safe = raw.sanitized()

        assertThat(safe.preset).isEqualTo(VisualizerCustomization.PRESET_AUTO)
        assertThat(safe.background).isEqualTo(0xFF112233.toInt())
        assertThat(safe.primary).isEqualTo(0xFFAABBCC.toInt())
        assertThat(safe.secondary).isNull()
        assertThat(safe.highlight).isEqualTo(0xFFFFFFFF.toInt())
        assertThat(safe.control).isNull()
        assertThat(safe.text).isEqualTo(0xFF010203.toInt())
    }

    @Test
    fun `color channels round trip through customization`() {
        var customization = VisualizerCustomization()
        VisualizerColorChannel.entries.forEachIndexed { index, channel ->
            customization = customization.withColor(channel, 0xFF102030.toInt() + index)
        }
        VisualizerColorChannel.entries.forEachIndexed { index, channel ->
            assertThat(customization.colorFor(channel))
                .isEqualTo(0xFF102030.toInt() + index)
        }
        assertThat(customization.withColor(VisualizerColorChannel.Ring, 0).ring).isNull()
    }

    @Test
    fun `old persisted player json loads with safe widget defaults`() {
        val legacyJson = """
            {
              "songTitle": "",
              "artistName": "",
              "trackIdentity": null,
              "isPlaying": false
            }
        """.trimIndent()

        val info = json.decodeFromString<PlayerInfo>(legacyJson)

        assertThat(info.songTitle).isEmpty()
        assertThat(info.artistName).isEmpty()
        assertThat(info.albumName).isEmpty()
        assertThat(info.albumArtBitmapData).isNull()
        assertThat(info.spectrumElapsedMs).isEqualTo(0L)
        assertThat(info.visualizerTransitionFromArtworkData).isNull()
        assertThat(info.visualizerOptions).isEqualTo(WidgetVisualizerOptions())
        assertThat(info.visualizerOptions.customization).isEqualTo(VisualizerCustomization())
    }

    @Test
    fun `widget options and custom colors survive serialization`() {
        val info = PlayerInfo(
            songTitle = "Midnight Drive",
            artistName = "FRMUSIC",
            trackIdentity = "track-42",
            isPlaying = true,
            albumArtUri = "content://artwork/42",
            spectrumElapsedMs = 1_234L,
            artworkRotationDegrees = 123.5f,
            visualizerOptions = WidgetVisualizerOptions(
                rotationPeriodSeconds = 30,
                movementIntensity = 1f,
                batterySavingMode = true,
                customization = VisualizerCustomization(
                    preset = VisualizerCustomization.PRESET_CUSTOM,
                    background = 0xFF0C1020.toInt(),
                    primary = 0xFF33AAFF.toInt(),
                    secondary = 0xFFFF44CC.toInt(),
                    highlight = 0xFFFFD1F0.toInt(),
                    ring = 0xFF66E6FF.toInt(),
                    control = 0xFFFFC46B.toInt(),
                    text = 0xFFFFF4E2.toInt()
                )
            )
        )

        val encoded = json.encodeToString(info)
        val decoded = json.decodeFromString<PlayerInfo>(encoded)

        assertThat(decoded).isEqualTo(info)
        assertThat(decoded.visualizerOptions.customization.primary)
            .isEqualTo(0xFF33AAFF.toInt())
    }

    @Test
    fun `visualizer settings project into sanitized widget options`() {
        val settings = VisualizerSettings(
            artworkRotationEnabled = false,
            rotationPeriodSeconds = 999,
            radialRaysEnabled = false,
            movementIntensity = 4f,
            automaticColorChangesEnabled = false,
            artworkColorsEnabled = false,
            batterySavingMode = true,
            customization = VisualizerCustomization(
                preset = VisualizerCustomization.PRESET_AMBER,
                primary = 0x00000000,
                ring = 0xFF112233.toInt()
            )
        ).sanitized()

        val options = settings.toWidgetOptions()

        assertThat(options.artworkRotationEnabled).isFalse()
        assertThat(options.rotationPeriodSeconds).isEqualTo(20)
        assertThat(options.radialRaysEnabled).isFalse()
        assertThat(options.movementIntensity).isEqualTo(1f)
        assertThat(options.automaticColorChangesEnabled).isFalse()
        assertThat(options.artworkColorsEnabled).isFalse()
        assertThat(options.batterySavingMode).isTrue()
        assertThat(options.customization.preset)
            .isEqualTo(VisualizerCustomization.PRESET_AMBER)
        assertThat(options.customization.primary).isNull()
        assertThat(options.customization.ring).isEqualTo(0xFF112233.toInt())
    }

    @Test
    fun `player info equality includes visualizer timing and options`() {
        val base = PlayerInfo(songTitle = "Song", spectrumElapsedMs = 10L)
        val differentTime = base.copy(spectrumElapsedMs = 20L)
        val differentOptions = base.copy(
            visualizerOptions = WidgetVisualizerOptions(
                customization = VisualizerCustomization(
                    preset = VisualizerCustomization.PRESET_GOLD
                )
            )
        )

        assertThat(base).isNotEqualTo(differentTime)
        assertThat(base).isNotEqualTo(differentOptions)
        assertThat(base.copy()).isEqualTo(base)
    }

    @Test
    fun `manual hue is an accepted preset with a sanitized wrapped hue`() {
        val negative = VisualizerCustomization(
            preset = VisualizerCustomization.PRESET_MANUAL_HUE,
            manualHueDegrees = -30f
        ).sanitized()
        assertThat(negative.preset).isEqualTo(VisualizerCustomization.PRESET_MANUAL_HUE)
        assertThat(negative.isManualHue).isTrue()
        assertThat(negative.manualHueDegrees).isEqualTo(330f)

        assertThat(VisualizerCustomization(manualHueDegrees = 370f).sanitized().manualHueDegrees)
            .isEqualTo(10f)
        assertThat(VisualizerCustomization(manualHueDegrees = 720f).sanitized().manualHueDegrees)
            .isEqualTo(0f)
        assertThat(VisualizerCustomization(manualHueDegrees = Float.NaN).sanitized().manualHueDegrees)
            .isEqualTo(0f)
        assertThat(
            VisualizerCustomization(manualHueDegrees = Float.POSITIVE_INFINITY)
                .sanitized().manualHueDegrees
        ).isEqualTo(0f)
    }

    @Test
    fun `manual hue stays out of the studio preset row but survives every other mode`() {
        assertThat(VisualizerCustomization.STUDIO_PRESETS)
            .doesNotContain(VisualizerCustomization.PRESET_MANUAL_HUE)
        assertThat(VisualizerCustomization.STUDIO_PRESETS)
            .contains(VisualizerCustomization.PRESET_AUTO)
        assertThat(VisualizerCustomization.STUDIO_PRESETS.size)
            .isEqualTo(VisualizerCustomization.NAMED_PRESETS.size + 2)
        assertThat(VisualizerCustomization.ALL_PRESETS)
            .contains(VisualizerCustomization.PRESET_MANUAL_HUE)
        // Selecting Auto/Custom/named presets does not discard the stored manual hue.
        val stored = VisualizerCustomization(
            preset = VisualizerCustomization.PRESET_AUTO,
            manualHueDegrees = 216.5f
        ).sanitized()
        assertThat(stored.manualHueDegrees).isEqualTo(216.5f)
        assertThat(stored.isManualHue).isFalse()
    }

    @Test
    fun `manual hue and mode survive widget serialization and legacy json keeps defaults`() {
        val info = PlayerInfo(
            songTitle = "Cyan Skies",
            artistName = "FRMUSIC",
            trackIdentity = "cyan-track",
            visualizerOptions = WidgetVisualizerOptions(
                artworkColorsEnabled = false,
                customization = VisualizerCustomization(
                    preset = VisualizerCustomization.PRESET_MANUAL_HUE,
                    manualHueDegrees = 187.5f
                )
            )
        )

        val decoded = json.decodeFromString<PlayerInfo>(json.encodeToString(info))

        assertThat(decoded).isEqualTo(info)
        assertThat(decoded.visualizerOptions.customization.preset)
            .isEqualTo(VisualizerCustomization.PRESET_MANUAL_HUE)
        assertThat(decoded.visualizerOptions.customization.manualHueDegrees).isEqualTo(187.5f)

        val legacyCustomization = json.decodeFromString<VisualizerCustomization>(
            """{"preset":"ice","primary":-16744448}"""
        )
        assertThat(legacyCustomization.preset).isEqualTo(VisualizerCustomization.PRESET_ICE)
        assertThat(legacyCustomization.manualHueDegrees).isEqualTo(0f)
        assertThat(legacyCustomization.sanitized()).isEqualTo(legacyCustomization)

        val oldOptions = json.decodeFromString<WidgetVisualizerOptions>(
            """{"artworkRotationEnabled":false,"movementIntensity":0.5}"""
        )
        assertThat(oldOptions.customization).isEqualTo(VisualizerCustomization())
        assertThat(oldOptions.customization.preset).isEqualTo(VisualizerCustomization.PRESET_AUTO)
    }
}
