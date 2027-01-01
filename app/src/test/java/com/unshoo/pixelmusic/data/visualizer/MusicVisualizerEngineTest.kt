package com.unshoo.pixelmusic.data.visualizer

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MusicVisualizerEngineTest {

    @Test
    fun profileAndCapsuleShape_areDeterministicForEachTrack() {
        val firstProfile = MusicVisualizerEngine.createProfile(
            trackIdentifier = "track-1",
            artist = "Artist",
            title = "Song",
            album = "Album",
            genre = "Electronic"
        )
        val sameTrackProfile = MusicVisualizerEngine.createProfile(
            trackIdentifier = "track-1",
            artist = "Artist",
            title = "Song",
            album = "Album",
            genre = "Electronic"
        )
        val otherTrackProfile = MusicVisualizerEngine.createProfile(
            trackIdentifier = "track-2",
            artist = "Artist",
            title = "Song",
            album = "Album",
            genre = "Electronic"
        )

        assertThat(firstProfile).isEqualTo(sameTrackProfile)
        assertThat(firstProfile).isNotEqualTo(otherTrackProfile)
        assertThat(firstProfile.songType).isEqualTo(VisualizerSongType.PULSE)
        val rays = (0 until firstProfile.mainRayCount).map { index ->
            MusicVisualizerEngine.ray(
                profile = firstProfile,
                index = index,
                count = firstProfile.mainRayCount,
                elapsedSeconds = 3.2f,
                intensity = 0.8f,
                audioBands = floatArrayOf(0.2f, 0.6f, 0.9f)
            )
        }
        assertThat(rays.map { it.angleRadians }.toSet()).hasSize(firstProfile.mainRayCount)
        assertThat(rays.map { it.lengthFraction }.toSet().size).isGreaterThan(1)
        assertThat(rays.all { it.energy in 0f..1f }).isTrue()
        assertThat(rays.all { it.startFraction.isFinite() && it.lengthFraction.isFinite() }).isTrue()
        assertThat(firstProfile.mainRayCount).isIn(26..38)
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
            assertThat(MusicVisualizerEngine.classifySongType(genre))
                .isEqualTo(expected)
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
            val profile = MusicVisualizerEngine.createProfile(
                trackIdentifier = "shared-track-id",
                artist = "Artist",
                title = "Song",
                genre = genreFor(type)
            )
            val times = listOf(0.4f, 1.3f, 2.7f)
            type to times.map { time ->
                (0 until 24).map { index ->
                    val ray = MusicVisualizerEngine.ray(
                        profile = profile,
                        index = index,
                        count = 24,
                        elapsedSeconds = time,
                        intensity = 0.85f
                    )
                    listOf(ray.angleRadians, ray.lengthFraction, ray.tiltRadians)
                }
            }
        }

        assertThat(signatures.map { it.first }.toSet()).hasSize(VisualizerSongType.entries.size)
        assertThat(signatures.map { it.second }.toSet()).hasSize(VisualizerSongType.entries.size)
    }

    @Test
    fun sameTypeTracksShareCharacterButHaveDifferentArrangements() {
        val first = MusicVisualizerEngine.createProfile("edm-track-a", "Artist", "First", genre = "EDM")
        val second = MusicVisualizerEngine.createProfile("edm-track-b", "Artist", "Second", genre = "EDM")

        assertThat(first.songType).isEqualTo(VisualizerSongType.PULSE)
        assertThat(second.songType).isEqualTo(VisualizerSongType.PULSE)
        assertThat(first).isNotEqualTo(second)

        fun arrangement(profile: VisualizerProfile) = (0 until 24).map { index ->
            MusicVisualizerEngine.ray(
                profile = profile,
                index = index,
                count = 24,
                elapsedSeconds = 1.8f,
                intensity = 0.8f
            ).let { listOf(it.angleRadians, it.lengthFraction, it.tiltRadians, it.widthMultiplier) }
        }

        assertThat(arrangement(first)).isNotEqualTo(arrangement(second))
    }

    @Test
    fun choreographyMovesOverTimeForEverySongType() {
        VisualizerSongType.entries.forEach { type ->
            val profile = MusicVisualizerEngine.createProfile(
                trackIdentifier = "travelling-wave-${type.name}",
                artist = "Artist",
                title = "Song",
                genre = genreFor(type)
            )
            val initial = (0 until 28).map { index ->
                MusicVisualizerEngine.ray(
                    profile = profile,
                    index = index,
                    count = 28,
                    elapsedSeconds = 0f,
                    intensity = 0.8f
                ).lengthFraction
            }
            val later = (0 until 28).map { index ->
                MusicVisualizerEngine.ray(
                    profile = profile,
                    index = index,
                    count = 28,
                    elapsedSeconds = 2.4f,
                    intensity = 0.8f
                ).lengthFraction
            }

            assertThat(later).isNotEqualTo(initial)
            assertThat(later.max() - later.min()).isGreaterThan(0.015f)
        }
    }

    @Test
    fun audioBandsBoostTheirAssignedBarsOnlyWhilePlaying() {
        val profile = MusicVisualizerEngine.createProfile(
            trackIdentifier = "audio-band-track",
            artist = "Artist",
            title = "Song",
            genre = "Electronic"
        )
        val silentBassRay = MusicVisualizerEngine.ray(
            profile = profile,
            index = 0,
            count = profile.mainRayCount,
            elapsedSeconds = 1f,
            intensity = 0.8f,
            audioBands = floatArrayOf(0f, 0f, 0f),
            isPlaying = true
        )
        val activeBassRay = MusicVisualizerEngine.ray(
            profile = profile,
            index = 0,
            count = profile.mainRayCount,
            elapsedSeconds = 1f,
            intensity = 0.8f,
            audioBands = floatArrayOf(1f, 0f, 0f),
            isPlaying = true
        )
        val pausedBassRay = MusicVisualizerEngine.ray(
            profile = profile,
            index = 0,
            count = profile.mainRayCount,
            elapsedSeconds = 1f,
            intensity = 0.8f,
            audioBands = floatArrayOf(1f, 0f, 0f),
            isPlaying = false
        )

        assertThat(activeBassRay.lengthFraction).isGreaterThan(silentBassRay.lengthFraction)
        assertThat(activeBassRay.energy).isGreaterThan(silentBassRay.energy)
        assertThat(pausedBassRay.lengthFraction).isEqualTo(silentBassRay.lengthFraction)
    }

    @Test
    fun capsulesAlwaysStayInsideTheRingEnvelope() {
        VisualizerSongType.entries.forEach { type ->
            val profile = MusicVisualizerEngine.createProfile(
                trackIdentifier = "envelope-${type.name}",
                artist = "Artist",
                title = "Song",
                genre = genreFor(type)
            )
            listOf(0f, 0.7f, 1.9f, 5.3f).forEach { time ->
                (0 until profile.mainRayCount).forEach { index ->
                    val ray = MusicVisualizerEngine.ray(
                        profile = profile,
                        index = index,
                        count = profile.mainRayCount,
                        elapsedSeconds = time,
                        intensity = 1f,
                        audioBands = floatArrayOf(1f, 1f, 1f),
                        isPlaying = true
                    )
                    val mainEnd = ray.startFraction + ray.lengthFraction
                    val sparkEnd = mainEnd + ray.sparkGapFraction + ray.sparkLengthFraction
                    assertThat(ray.startFraction).isAtLeast(0.716f)
                    assertThat(ray.lengthFraction).isAtLeast(MusicVisualizerEngine.BAR_MIN_LENGTH_FRACTION)
                    assertThat(mainEnd).isAtMost(MusicVisualizerEngine.BAR_END_LIMIT_FRACTION + 0.0001f)
                    assertThat(sparkEnd).isAtMost(MusicVisualizerEngine.SPARK_END_LIMIT_FRACTION + 0.0001f)
                    assertThat(ray.widthMultiplier).isGreaterThan(0.5f)
                }
            }
        }
    }

    @Test
    fun accentPlacementAndPaletteAreStableForEachProfile() {
        val profile = MusicVisualizerEngine.createProfile("accent-track", "Artist", "Song", genre = "Ambient")
        val accentIndices = (0 until profile.mainRayCount).filter {
            MusicVisualizerEngine.isAccentRay(profile, it)
        }
        val palette = MusicVisualizerEngine.palette(profile, artworkColor = null)

        assertThat(accentIndices).isNotEmpty()
        assertThat(accentIndices.size).isLessThan(profile.mainRayCount)
        assertThat(palette.warmAlpha()).isEqualTo(255)
        assertThat(palette.coolAlpha()).isEqualTo(255)
        assertThat(palette.warm).isNotEqualTo(palette.cool)
        val warmAtAxis = MusicVisualizerEngine.colorForAngle(
            palette,
            Math.toRadians(palette.warmAngleDegrees.toDouble())
        )
        val coolOpposite = MusicVisualizerEngine.colorForAngle(
            palette,
            Math.toRadians(palette.warmAngleDegrees.toDouble() + 180.0)
        )
        assertThat(warmAtAxis).isEqualTo(palette.warm)
        assertThat(coolOpposite).isEqualTo(palette.cool)
    }

    @Test
    fun artworkAccentTintsTheSongPaletteWithoutChangingItsIdentity() {
        val profile = MusicVisualizerEngine.createProfile("tint-track", "Artist", "Song", genre = "EDM")
        val base = MusicVisualizerEngine.palette(profile, artworkColor = null)
        val tinted = MusicVisualizerEngine.palette(profile, artworkColor = 0xFFFF5A5A.toInt())

        assertThat(tinted.accent).isNotEqualTo(base.accent)
        assertThat(tinted.discCenter).isNotEqualTo(base.discCenter)
        assertThat(tinted.warm).isNotEqualTo(base.warm)
        assertThat(tinted.warmAngleDegrees).isEqualTo(base.warmAngleDegrees)
        listOf(tinted.warm, tinted.shell, tinted.cool, tinted.accent, tinted.discCenter)
            .forEach { color -> assertThat((color ushr 24) and 0xFF).isEqualTo(255) }
    }

    @Test
    fun rotationAcceleratesOnPlaybackAndEasesToRestWhenPaused() {
        var state = VinylRotationState(angleDegrees = 0f, angularVelocityDegreesPerSecond = 0f)
        repeat(40) {
            state = MusicVisualizerEngine.advanceRotation(
                state = state,
                deltaSeconds = 0.05f,
                rotationPeriodSeconds = 20,
                isPlaying = true
            )
        }
        val playingState = state
        repeat(100) {
            state = MusicVisualizerEngine.advanceRotation(
                state = state,
                deltaSeconds = 0.05f,
                rotationPeriodSeconds = 20,
                isPlaying = false
            )
        }

        assertThat(playingState.angleDegrees).isGreaterThan(0f)
        assertThat(playingState.angularVelocityDegreesPerSecond).isGreaterThan(15f)
        assertThat(state.angleDegrees).isGreaterThan(playingState.angleDegrees)
        assertThat(state.angularVelocityDegreesPerSecond).isLessThan(0.1f)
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

    private fun VisualizerPalette.warmAlpha(): Int = (warm ushr 24) and 0xFF
    private fun VisualizerPalette.coolAlpha(): Int = (cool ushr 24) and 0xFF
}
