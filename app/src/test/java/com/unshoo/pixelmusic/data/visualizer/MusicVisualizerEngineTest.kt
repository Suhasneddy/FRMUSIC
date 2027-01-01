package com.unshoo.pixelmusic.data.visualizer

import com.google.common.truth.Truth.assertThat
import com.unshoo.pixelmusic.data.model.VisualizerCustomization
import org.junit.Test

class MusicVisualizerEngineTest {

    @Test
    fun profileAndBars_areDeterministicForEachTrack() {
        val firstProfile = profile("track-1", genre = "Electronic")
        val sameTrackProfile = profile("track-1", genre = "Electronic")
        val otherTrackProfile = profile("track-2", genre = "Electronic")

        assertThat(firstProfile).isEqualTo(sameTrackProfile)
        assertThat(firstProfile).isNotEqualTo(otherTrackProfile)
        assertThat(firstProfile.songType).isEqualTo(VisualizerSongType.PULSE)

        val rays = rays(firstProfile, elapsedSeconds = 3.2f, audio = floatArrayOf(0.2f, 0.6f, 0.9f))
        assertThat(rays.map { it.angleRadians }.toSet()).hasSize(firstProfile.mainRayCount)
        assertThat(rays.map { it.lengthFraction }.toSet().size).isGreaterThan(8)
        assertThat(rays.all { it.energy in 0f..1f }).isTrue()
        assertThat(rays.all { it.startFraction.isFinite() && it.lengthFraction.isFinite() }).isTrue()
        assertThat(rays.all { it.tiltRadians == 0f }).isTrue()
        assertThat(rays.all { it.sparkLengthFraction == 0f }).isTrue()
        assertThat(firstProfile.mainRayCount).isIn(56..64)
        assertThat(rays.size).isIn(48..72)
    }

    @Test
    fun genreTagsSelectTheMatchingSongType() {
        val cases = listOf(
            "Electronic" to VisualizerSongType.PULSE,
            "Drum & Bass" to VisualizerSongType.PULSE,
            "Synthwave" to VisualizerSongType.PULSE,
            "Metal" to VisualizerSongType.STORM,
            "Punk Rock" to VisualizerSongType.STORM,
            "Indie" to VisualizerSongType.GROOVE,
            "Hip-Hop" to VisualizerSongType.BOUNCE,
            "Reggaeton" to VisualizerSongType.BOUNCE,
            "R&B" to VisualizerSongType.GROOVE,
            "Jazz" to VisualizerSongType.GROOVE,
            "Classical" to VisualizerSongType.CINEMATIC,
            "Ambient" to VisualizerSongType.SERENE,
            "Acoustic" to VisualizerSongType.SERENE,
            "Unknown Custom Tag" to VisualizerSongType.SIGNATURE
        )

        cases.forEach { (genre, expected) ->
            assertThat(MusicVisualizerEngine.classifySongType(genre)).isEqualTo(expected)
        }
    }

    @Test
    fun missingGenreCanFallBackToUnambiguousTitleOrAlbumCues() {
        assertThat(
            MusicVisualizerEngine.classifySongType(
                genre = null,
                title = "Midnight Lo-Fi Study Session"
            )
        ).isEqualTo(VisualizerSongType.SERENE)
        assertThat(
            MusicVisualizerEngine.classifySongType(
                genre = "",
                title = "Untitled",
                album = "Phonk Essentials"
            )
        ).isEqualTo(VisualizerSongType.BOUNCE)
        assertThat(
            MusicVisualizerEngine.classifySongType(
                genre = "   ",
                title = "Golden Brown",
                album = "La Folie"
            )
        ).isEqualTo(VisualizerSongType.SIGNATURE)
    }

    @Test
    fun everySongTypeHasADistinctChoreography() {
        val signatures = VisualizerSongType.entries.map { type ->
            val songProfile = profile("shared-track-id", genre = genreFor(type))
            val times = listOf(0.4f, 1.3f, 2.7f)
            type to times.map { time ->
                rays(songProfile, elapsedSeconds = time).map { ray ->
                    listOf(ray.angleRadians, ray.lengthFraction, ray.widthMultiplier)
                }
            }
        }

        assertThat(signatures.map { it.first }.toSet()).hasSize(VisualizerSongType.entries.size)
        assertThat(signatures.map { it.second }.toSet()).hasSize(VisualizerSongType.entries.size)
    }

    @Test
    fun sameTypeTracksShareCharacterButHaveDifferentArrangements() {
        val first = profile("edm-track-a", genre = "EDM")
        val second = profile("edm-track-b", genre = "EDM")

        assertThat(first.songType).isEqualTo(VisualizerSongType.PULSE)
        assertThat(second.songType).isEqualTo(VisualizerSongType.PULSE)
        assertThat(first).isNotEqualTo(second)

        fun arrangement(profile: VisualizerProfile) = rays(profile, elapsedSeconds = 1.8f)
            .map { listOf(it.angleRadians, it.lengthFraction, it.widthMultiplier) }

        assertThat(arrangement(first)).isNotEqualTo(arrangement(second))
    }

    @Test
    fun choreographyMovesOverTimeForEverySongType() {
        VisualizerSongType.entries.forEach { type ->
            val songProfile = profile("travelling-wave-${type.name}", genre = genreFor(type))
            val initial = rays(songProfile, elapsedSeconds = 0f).map { it.lengthFraction }
            val later = rays(songProfile, elapsedSeconds = 2.4f).map { it.lengthFraction }

            assertThat(later).isNotEqualTo(initial)
            assertThat(later.max() - later.min()).isGreaterThan(0.025f)
        }
    }

    @Test
    fun audioBandsBoostTheirAssignedBarsOnlyWhilePlaying() {
        val songProfile = profile("audio-band-track", genre = "Electronic")
        val count = songProfile.mainRayCount
        val silentBassRay = MusicVisualizerEngine.ray(
            profile = songProfile,
            index = 0,
            count = count,
            elapsedSeconds = 1f,
            intensity = 0.8f,
            audioBands = floatArrayOf(0f, 0f, 0f),
            isPlaying = true
        )
        val activeBassRay = MusicVisualizerEngine.ray(
            profile = songProfile,
            index = 0,
            count = count,
            elapsedSeconds = 1f,
            intensity = 0.8f,
            audioBands = floatArrayOf(1f, 0f, 0f),
            isPlaying = true
        )
        val pausedBassRay = MusicVisualizerEngine.ray(
            profile = songProfile,
            index = 0,
            count = count,
            elapsedSeconds = 1f,
            intensity = 0.8f,
            audioBands = floatArrayOf(1f, 0f, 0f),
            isPlaying = false
        )
        val pausedSilentBassRay = MusicVisualizerEngine.ray(
            profile = songProfile,
            index = 0,
            count = count,
            elapsedSeconds = 1f,
            intensity = 0.8f,
            audioBands = floatArrayOf(0f, 0f, 0f),
            isPlaying = false
        )
        val trebleIndex = count / 2
        val silentTreble = MusicVisualizerEngine.ray(
            profile = songProfile,
            index = trebleIndex,
            count = count,
            elapsedSeconds = 1f,
            intensity = 0.8f,
            audioBands = floatArrayOf(0f, 0f, 0f),
            isPlaying = true
        )
        val activeTreble = MusicVisualizerEngine.ray(
            profile = songProfile,
            index = trebleIndex,
            count = count,
            elapsedSeconds = 1f,
            intensity = 0.8f,
            audioBands = floatArrayOf(0f, 0f, 1f),
            isPlaying = true
        )

        assertThat(activeBassRay.lengthFraction).isGreaterThan(silentBassRay.lengthFraction)
        assertThat(activeBassRay.energy).isGreaterThan(silentBassRay.energy)
        assertThat(pausedBassRay.lengthFraction).isEqualTo(pausedSilentBassRay.lengthFraction)
        assertThat(pausedBassRay.lengthFraction).isLessThan(silentBassRay.lengthFraction)
        assertThat(activeTreble.lengthFraction).isGreaterThan(silentTreble.lengthFraction)
        assertThat(activeTreble.energy).isGreaterThan(silentTreble.energy)
    }

    @Test
    fun barsCapsAndGlowAlwaysFitInsideTheSpectrumClipAndOuterRing() {
        VisualizerSongType.entries.forEach { type ->
            val songProfile = profile("envelope-${type.name}", genre = genreFor(type))
            assertEnvelope(songProfile, 0f, audio = floatArrayOf(1f, 1f, 1f))
            assertEnvelope(songProfile, 0.7f, audio = floatArrayOf(1f, 1f, 1f))
            assertEnvelope(songProfile, 5.3f, audio = floatArrayOf(1f, 1f, 1f))
            assertEnvelope(songProfile, 31.7f, audio = null)
        }

        val engine = MusicVisualizerEngine
        assertThat(engine.SPECTRUM_START_FRACTION).isGreaterThan(engine.PLATTER_RADIUS_FRACTION)
        assertThat(engine.VINYL_RADIUS_FRACTION).isLessThan(engine.PLATTER_RADIUS_FRACTION)
        assertThat(engine.SPECTRUM_START_FRACTION)
            .isGreaterThan(engine.PLATTER_RADIUS_FRACTION)
        assertThat(engine.BAR_END_LIMIT_FRACTION + engine.BAR_WIDTH_FRACTION +
            engine.BAR_GLOW_RADIUS_FRACTION).isLessThan(engine.SPECTRUM_CLIP_RADIUS_FRACTION)
        assertThat(engine.SPECTRUM_CLIP_RADIUS_FRACTION)
            .isLessThan(engine.RING_RADIUS_FRACTION - engine.RING_STROKE_FRACTION / 2f)
        assertThat(engine.RING_RADIUS_FRACTION).isLessThan(engine.OUTER_BOUNDARY_RADIUS_FRACTION)
        assertThat(engine.OUTER_BOUNDARY_RADIUS_FRACTION).isLessThan(engine.SAFE_RADIUS_FRACTION)
        assertThat(engine.SAFE_RADIUS_FRACTION).isLessThan(1f)
        assertThat(engine.createProfile("n", "a", "t").mainRayCount in 48..72).isTrue()
    }

    @Test
    fun accentPlacementAndPaletteAreStableForEachProfile() {
        val songProfile = profile("accent-track", genre = "Ambient")
        val accentIndices = (0 until songProfile.mainRayCount).filter {
            MusicVisualizerEngine.isAccentRay(songProfile, it)
        }
        val palette = MusicVisualizerEngine.palette(songProfile, artworkColor = null)

        assertThat(accentIndices).isNotEmpty()
        assertThat(accentIndices.size).isLessThan(songProfile.mainRayCount)
        assertThat(palette.primaryAlpha()).isEqualTo(255)
        assertThat(palette.secondaryAlpha()).isEqualTo(255)
        assertThat(palette.primary).isNotEqualTo(palette.secondary)
        assertThat(palette.control).isNotEqualTo(palette.primary)
        assertThat(palette.background).isNotEqualTo(palette.text)
        val focus = MusicVisualizerEngine.colorForAngle(
            palette,
            Math.toRadians(palette.warmAngleDegrees.toDouble())
        )
        val opposite = MusicVisualizerEngine.colorForAngle(
            palette,
            Math.toRadians(palette.warmAngleDegrees.toDouble() + 180.0)
        )
        assertThat(focus).isNotEqualTo(opposite)
        assertThat(focus).isNotEqualTo(palette.primary)
        assertThat(MusicVisualizerEngine.palette(songProfile, null)).isEqualTo(palette)
    }

    @Test
    fun artworkSwatchesDriveACoordinatedPaletteWithoutBreakingContrast() {
        val songProfile = profile("tint-track", genre = "EDM")
        val base = MusicVisualizerEngine.palette(songProfile, artworkColor = null)
        val artwork = ArtworkColors(
            primary = 0xFFE5524A.toInt(),
            secondary = 0xFF3C7BFF.toInt(),
            accent = 0xFFFFB34D.toInt(),
            background = 0xFF2A1717.toInt()
        )
        val tinted = MusicVisualizerEngine.paletteFromArtwork(songProfile, artwork)

        assertThat(tinted.primary).isNotEqualTo(base.primary)
        assertThat(tinted.secondary).isNotEqualTo(base.secondary)
        assertThat(tinted.highlight).isNotEqualTo(base.highlight)
        assertThat(tinted.background).isNotEqualTo(base.background)
        assertThat(tinted.warmAngleDegrees).isEqualTo(base.warmAngleDegrees)
        listOf(
            tinted.primary, tinted.secondary, tinted.highlight, tinted.ring,
            tinted.control, tinted.background, tinted.backgroundDeep, tinted.text
        ).forEach { color ->
            assertThat((color ushr 24) and 0xFF).isEqualTo(255)
        }
        assertThat(luminance(tinted.text)).isGreaterThan(luminance(tinted.background) + 0.55f)
        assertThat(luminance(tinted.background)).isLessThan(0.18f)
    }

    @Test
    fun greyOrInvalidArtworkSafelyFallsBackToTheSongPalette() {
        val songProfile = profile("grey-art", genre = "Ambient")
        val base = MusicVisualizerEngine.paletteFromArtwork(songProfile, artworkColors = null)
        val grey = MusicVisualizerEngine.paletteFromArtwork(
            songProfile,
            ArtworkColors(primary = 0xFF777777.toInt(), accent = 0xFF8A8A8A.toInt()),
            artworkInfluence = 0f
        )
        val transparent = MusicVisualizerEngine.paletteFromArtwork(
            songProfile,
            ArtworkColors(primary = 0x00000000, accent = 0x00000000)
        )

        assertThat(grey).isEqualTo(base)
        assertThat(transparent).isEqualTo(base)
    }

    @Test
    fun namedPresetPinsThePaletteAndCustomChannelsLayerOverSongColors() {
        val songProfile = profile("preset-track", genre = "Electronic")
        val gold = MusicVisualizerEngine.paletteFromArtwork(
            songProfile,
            ArtworkColors(primary = 0xFFEE4455.toInt()),
            VisualizerCustomization(preset = VisualizerCustomization.PRESET_GOLD)
        )
        assertThat(gold).isEqualTo(
            MusicVisualizerEngine.presetPalette(VisualizerCustomization.PRESET_GOLD, songProfile)
        )

        val custom = MusicVisualizerEngine.paletteFromArtwork(
            songProfile,
            artworkColors = null,
            customization = VisualizerCustomization(
                preset = VisualizerCustomization.PRESET_CUSTOM,
                background = 0xFF102030.toInt(),
                primary = 0xFF11AA99.toInt(),
                ring = 0xFFFFCC88.toInt(),
                text = 0xFFFAFAF2.toInt()
            )
        )
        val base = MusicVisualizerEngine.paletteFromArtwork(songProfile, artworkColors = null)
        assertThat(custom.background).isEqualTo(0xFF102030.toInt())
        assertThat(custom.backgroundDeep).isNotEqualTo(0xFF102030.toInt())
        assertThat(custom.primary).isEqualTo(0xFF11AA99.toInt())
        assertThat(custom.secondary).isEqualTo(base.secondary)
        assertThat(custom.ring).isEqualTo(0xFFFFCC88.toInt())
        assertThat(custom.text).isEqualTo(0xFFFAFAF2.toInt())
    }

    @Test
    fun lightCustomBackgroundAutomaticallyKeepsReadableText() {
        val songProfile = profile("light-custom", genre = "Jazz")
        val custom = MusicVisualizerEngine.paletteFromArtwork(
            songProfile,
            customization = VisualizerCustomization(
                preset = VisualizerCustomization.PRESET_CUSTOM,
                background = 0xFFF5EFE6.toInt()
            )
        )

        assertThat(luminance(custom.text)).isLessThan(0.2f)
        assertThat(luminance(custom.background)).isGreaterThan(0.8f)
    }

    @Test
    fun travellingWaveMovesClockwiseWithoutResetting() {
        val songProfile = profile("wave-track", genre = "EDM")
        val start = MusicVisualizerEngine.travelAngleRadians(songProfile, 0f)
        val early = MusicVisualizerEngine.travelAngleRadians(songProfile, 0.4f)
        val later = MusicVisualizerEngine.travelAngleRadians(songProfile, 0.8f)
        val wrapped = MusicVisualizerEngine.travelAngleRadians(songProfile, 20f)

        fun forwardDelta(from: Float, to: Float) = ((to - from) % (2f * Math.PI.toFloat()) +
            2f * Math.PI.toFloat()) % (2f * Math.PI.toFloat())

        assertThat(forwardDelta(start, early)).isGreaterThan(0f)
        assertThat(forwardDelta(early, later)).isGreaterThan(0f)
        assertThat(forwardDelta(early, later)).isLessThan(Math.PI.toFloat())
        assertThat(forwardDelta(later, wrapped)).isGreaterThan(0f)
        assertThat(wrapped).isAtLeast(0f)
        assertThat(wrapped).isLessThan(2f * Math.PI.toFloat())
    }

    @Test
    fun rotationRunsClockwiseAtTwentySecondsAndEasesToRestWhilePreservingAngle() {
        var state = VinylRotationState(angleDegrees = 0f, angularVelocityDegreesPerSecond = 0f)
        repeat(60) {
            state = MusicVisualizerEngine.advanceRotation(
                state = state,
                deltaSeconds = 0.05f,
                rotationPeriodSeconds = 20,
                isPlaying = true
            )
        }
        val steadyState = state
        assertThat(steadyState.angularVelocityDegreesPerSecond).isWithin(0.1f).of(18f)
        assertThat(steadyState.angleDegrees).isGreaterThan(0f)

        val beforePause = steadyState.angleDegrees
        state = MusicVisualizerEngine.advanceRotation(state, 0.05f, 20, isPlaying = false)
        val justPaused = state
        assertThat(justPaused.angleDegrees).isGreaterThan(beforePause)
        repeat(120) {
            state = MusicVisualizerEngine.advanceRotation(state, 0.05f, 20, isPlaying = false)
        }
        assertThat(state.angularVelocityDegreesPerSecond).isLessThan(0.1f)
        assertThat(state.angleDegrees).isAtLeast(justPaused.angleDegrees)
        assertThat(state.angleDegrees).isLessThan(justPaused.angleDegrees + 20f)
    }

    @Test
    fun rotationPeriodControlsAreClampedToASafeRange() {
        var quick = VinylRotationState(0f, 0f)
        var slow = VinylRotationState(0f, 0f)
        repeat(80) {
            quick = MusicVisualizerEngine.advanceRotation(quick, 0.05f, 1, true)
            slow = MusicVisualizerEngine.advanceRotation(slow, 0.05f, 120, true)
        }
        assertThat(quick.angularVelocityDegreesPerSecond).isWithin(0.2f).of(30f)
        assertThat(slow.angularVelocityDegreesPerSecond).isWithin(0.2f).of(12f)
    }

    private fun assertEnvelope(
        profile: VisualizerProfile,
        time: Float,
        audio: FloatArray?
    ) {
        (0 until profile.mainRayCount).forEach { index ->
            val ray = MusicVisualizerEngine.ray(
                profile = profile,
                index = index,
                count = profile.mainRayCount,
                elapsedSeconds = time,
                intensity = 1f,
                audioBands = audio,
                isPlaying = true
            )
            val width = MusicVisualizerEngine.BAR_WIDTH_FRACTION * ray.widthMultiplier
            val centreEnd = ray.startFraction + ray.lengthFraction
            val glowEnvelope = centreEnd + width / 2f + MusicVisualizerEngine.BAR_GLOW_RADIUS_FRACTION
            assertThat(ray.startFraction)
                .isAtLeast(MusicVisualizerEngine.SPECTRUM_START_FRACTION - MusicVisualizerEngine.BAR_START_JITTER)
            assertThat(ray.startFraction).isGreaterThan(MusicVisualizerEngine.PLATTER_RADIUS_FRACTION)
            assertThat(ray.lengthFraction)
                .isAtLeast(MusicVisualizerEngine.BAR_MIN_LENGTH_FRACTION)
            assertThat(ray.lengthFraction)
                .isAtMost(MusicVisualizerEngine.BAR_MAX_LENGTH_FRACTION)
            assertThat(centreEnd)
                .isAtMost(MusicVisualizerEngine.BAR_END_LIMIT_FRACTION + 0.0001f)
            assertThat(glowEnvelope)
                .isLessThan(MusicVisualizerEngine.SPECTRUM_CLIP_RADIUS_FRACTION + 0.0001f)
            assertThat(ray.widthMultiplier).isAtLeast(0.7f)
            assertThat(ray.widthMultiplier).isAtMost(1.3f)
            assertThat(ray.energy).isAtLeast(0f)
            assertThat(ray.energy).isAtMost(1f)
        }
    }

    private fun profile(identifier: String, genre: String?): VisualizerProfile =
        MusicVisualizerEngine.createProfile(
            trackIdentifier = identifier,
            artist = "Artist",
            title = "Song",
            album = "Album",
            genre = genre
        )

    private fun rays(
        profile: VisualizerProfile,
        elapsedSeconds: Float,
        audio: FloatArray? = null
    ): List<VisualizerRay> = (0 until profile.mainRayCount).map { index ->
        MusicVisualizerEngine.ray(
            profile = profile,
            index = index,
            count = profile.mainRayCount,
            elapsedSeconds = elapsedSeconds,
            intensity = 0.8f,
            audioBands = audio
        )
    }

    private fun genreFor(type: VisualizerSongType): String = when (type) {
        VisualizerSongType.SERENE -> "Ambient"
        VisualizerSongType.PULSE -> "EDM"
        VisualizerSongType.STORM -> "Metal"
        VisualizerSongType.BOUNCE -> "Hip-Hop"
        VisualizerSongType.GROOVE -> "Jazz"
        VisualizerSongType.CINEMATIC -> "Classical"
        VisualizerSongType.SIGNATURE -> "Unclassified"
    }

    private fun VisualizerPalette.primaryAlpha(): Int = (primary ushr 24) and 0xFF
    private fun VisualizerPalette.secondaryAlpha(): Int = (secondary ushr 24) and 0xFF

    private fun luminance(color: Int): Float {
        val r = ((color ushr 16) and 0xFF) / 255f
        val g = ((color ushr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }
}
