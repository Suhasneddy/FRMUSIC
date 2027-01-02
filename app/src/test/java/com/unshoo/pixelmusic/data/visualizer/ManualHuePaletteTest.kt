package com.unshoo.pixelmusic.data.visualizer

import com.google.common.truth.Truth.assertThat
import com.unshoo.pixelmusic.data.model.VisualizerCustomization
import com.unshoo.pixelmusic.data.volume.ArcColorSpectrum
import org.junit.Test

class ManualHuePaletteTest {
    private val manualCyan = VisualizerCustomization(
        preset = VisualizerCustomization.PRESET_MANUAL_HUE,
        manualHueDegrees = 180f
    )

    @Test
    fun `manual hue ignores artwork and track for widget and in-app palettes`() {
        val first = profile("first-track", "Electronic")
        val second = profile("second-track", "Classical")
        val redArtwork = ArtworkColors(
            primary = 0xFFFF3344.toInt(),
            secondary = 0xFF884422.toInt(),
            accent = 0xFFFFCCAA.toInt(),
            background = 0xFF331111.toInt()
        )
        val blueArtwork = ArtworkColors(
            primary = 0xFF2255FF.toInt(),
            secondary = 0xFF11AA88.toInt(),
            accent = 0xFF99CCFF.toInt(),
            background = 0xFF112244.toInt()
        )

        val fromFirstSong = MusicVisualizerEngine.paletteFromArtwork(
            profile = first,
            artworkColors = redArtwork,
            customization = manualCyan,
            artworkInfluence = 1f
        )
        val fromSecondSong = MusicVisualizerEngine.paletteFromArtwork(
            profile = second,
            artworkColors = blueArtwork,
            customization = manualCyan,
            artworkInfluence = 1f
        )
        val noArtwork = MusicVisualizerEngine.paletteFromArtwork(
            profile = second,
            artworkColors = null,
            customization = manualCyan,
            artworkInfluence = 0f
        )

        assertThat(fromFirstSong).isEqualTo(fromSecondSong)
        assertThat(fromFirstSong).isEqualTo(noArtwork)
        assertThat(fromFirstSong).isEqualTo(MusicVisualizerEngine.manualHuePalette(180f))
        assertThat(MusicVisualizerEngine.previewPalette(manualCyan)).isEqualTo(fromFirstSong)
    }

    @Test
    fun `automatic mode is unchanged and still follows artwork`() {
        val song = profile("auto-track", "Jazz")
        val redArtwork = ArtworkColors(
            primary = 0xFFFF3344.toInt(),
            secondary = 0xFF884422.toInt(),
            accent = 0xFFFFCCAA.toInt()
        )
        val blueArtwork = ArtworkColors(
            primary = 0xFF2255FF.toInt(),
            secondary = 0xFF11AA88.toInt(),
            accent = 0xFF99CCFF.toInt()
        )
        val autoRed = MusicVisualizerEngine.paletteFromArtwork(
            song, redArtwork, VisualizerCustomization()
        )
        val autoBlue = MusicVisualizerEngine.paletteFromArtwork(
            song, blueArtwork, VisualizerCustomization()
        )
        val autoWithStoredHue = MusicVisualizerEngine.paletteFromArtwork(
            song,
            redArtwork,
            VisualizerCustomization(
                preset = VisualizerCustomization.PRESET_AUTO,
                manualHueDegrees = 180f
            )
        )
        val manual = MusicVisualizerEngine.manualHuePalette(180f)

        assertThat(autoRed).isNotEqualTo(autoBlue)
        assertThat(autoRed).isNotEqualTo(manual)
        // A hue left over from manual mode never leaks into Automatic.
        assertThat(autoWithStoredHue).isEqualTo(autoRed)
    }

    @Test
    fun `selected cyan produces the harmonious four-accent family`() {
        val palette = MusicVisualizerEngine.manualHuePalette(180f)
        val primaryHue = ArcColorSpectrum.hueOfArgb(palette.primary)
        val secondaryHue = ArcColorSpectrum.hueOfArgb(palette.secondary)
        val highlightHue = ArcColorSpectrum.hueOfArgb(palette.highlight)
        val ringHue = ArcColorSpectrum.hueOfArgb(palette.ring)
        val controlHue = ArcColorSpectrum.hueOfArgb(palette.control)

        assertThat(primaryHue).isWithin(1.5f).of(180f)
        // Primary cyan, a cooler blue secondary, a softer aqua highlight and a cyan ring/glow.
        assertThat(secondaryHue).isWithin(2f).of(214f)
        assertThat(highlightHue).isWithin(2f).of(162f)
        assertThat(ringHue).isWithin(2f).of(192f)
        assertThat(controlHue).isWithin(1.5f).of(180f)
        assertThat(palette.primary).isNotEqualTo(palette.secondary)
        assertThat(palette.highlight).isNotEqualTo(palette.primary)
        // Highlight is softer (less saturated) and brighter than the primary bars.
        val highlightHsv = hsv(palette.highlight)
        val primaryHsv = hsv(palette.primary)
        assertThat(highlightHsv[1]).isLessThan(primaryHsv[1])
        assertThat(highlightHsv[2]).isAtLeast(primaryHsv[2])
        listOf(
            palette.primary, palette.secondary, palette.highlight,
            palette.ring, palette.control, palette.background
        ).forEach { color ->
            assertThat((color ushr 24) and 0xFF).isEqualTo(255)
        }
    }

    @Test
    fun `manual palette keeps background and text treatment and wraps hues deterministically`() {
        val base = MusicVisualizerEngine.defaultPalette()
        val at180 = MusicVisualizerEngine.manualHuePalette(180f)

        // Only the animated colour system changes. Background treatment and typography stay.
        assertThat(at180.background).isEqualTo(base.background)
        assertThat(at180.backgroundDeep).isEqualTo(base.backgroundDeep)
        assertThat(at180.text).isEqualTo(base.text)
        assertThat(at180.ink).isEqualTo(base.ink)
        assertThat(at180.warmAngleDegrees).isEqualTo(base.warmAngleDegrees)

        assertThat(MusicVisualizerEngine.manualHuePalette(180f))
            .isEqualTo(MusicVisualizerEngine.manualHuePalette(180f))
        assertThat(MusicVisualizerEngine.manualHuePalette(540f)).isEqualTo(at180)
        assertThat(MusicVisualizerEngine.manualHuePalette(-180f)).isEqualTo(at180)
        assertThat(MusicVisualizerEngine.manualHuePalette(Float.NaN))
            .isEqualTo(MusicVisualizerEngine.manualHuePalette(0f))
        assertThat(MusicVisualizerEngine.manualHueColor(180f))
            .isEqualTo(MusicVisualizerEngine.manualHuePalette(180f).primary)
    }

    private fun profile(identifier: String, genre: String): VisualizerProfile =
        MusicVisualizerEngine.createProfile(
            trackIdentifier = identifier,
            artist = "Artist",
            title = "Song",
            album = "Album",
            genre = genre
        )

    private fun hsv(color: Int): FloatArray {
        val r = ((color ushr 16) and 0xFF) / 255f
        val g = ((color ushr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        return floatArrayOf(0f, if (max == 0f) 0f else (max - min) / max, max)
    }
}
