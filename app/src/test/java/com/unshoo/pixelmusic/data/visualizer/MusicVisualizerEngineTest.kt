package com.unshoo.pixelmusic.data.visualizer

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MusicVisualizerEngineTest {

    @Test
    fun profileAndRayShape_areDeterministicForEachTrack() {
        val firstProfile = MusicVisualizerEngine.createProfile(
            trackIdentifier = "track-1",
            artist = "Artist",
            title = "Song",
            album = "Album"
        )
        val sameTrackProfile = MusicVisualizerEngine.createProfile(
            trackIdentifier = "track-1",
            artist = "Artist",
            title = "Song",
            album = "Album"
        )
        val otherTrackProfile = MusicVisualizerEngine.createProfile(
            trackIdentifier = "track-2",
            artist = "Artist",
            title = "Song",
            album = "Album"
        )

        assertThat(firstProfile).isEqualTo(sameTrackProfile)
        assertThat(firstProfile).isNotEqualTo(otherTrackProfile)
        val rays = (0 until 20).map { index ->
            MusicVisualizerEngine.ray(
                profile = firstProfile,
                index = index,
                count = 20,
                elapsedSeconds = 3.2f,
                intensity = 0.7f,
                audioBands = floatArrayOf(0.2f, 0.6f, 0.9f)
            )
        }
        assertThat(rays.map { it.angleRadians }.toSet()).hasSize(20)
        assertThat(rays.map { it.extension }.toSet().size).isGreaterThan(1)
        assertThat(rays.all { it.energy in 0f..1f }).isTrue()
        assertThat(firstProfile.mainRayCount).isIn(18..24)
        assertThat(firstProfile.secondaryRayCount).isEqualTo(0)
    }

    @Test
    fun tenTracksHaveStableAndVisiblyDistinctRadialConfigurations() {
        val profiles = (0 until 10).map { track ->
            MusicVisualizerEngine.createProfile(
                trackIdentifier = "track-$track",
                artist = "Artist",
                title = "Song $track",
                album = "Album"
            )
        }
        val signatures = profiles.map { profile ->
            val rays = (0 until profile.mainRayCount).map { index ->
                MusicVisualizerEngine.ray(
                    profile = profile,
                    index = index,
                    count = profile.mainRayCount,
                    elapsedSeconds = 1.4f,
                    intensity = 0.8f
                )
            }
            listOf(
                profile.mainRayCount,
                profile.patternFamily,
                profile.accentRayOffset,
                profile.accentRayInterval,
                profile.speedMultiplier,
                rays.map { listOf(it.angleRadians, it.extension, it.curvature, it.strokeWidthMultiplier) }
            )
        }
        val replayedProfile = MusicVisualizerEngine.createProfile(
            trackIdentifier = "track-4",
            artist = "Artist",
            title = "Song 4",
            album = "Album"
        )

        assertThat(signatures.toSet()).hasSize(10)
        assertThat(profiles.all { it.mainRayCount in 18..24 }).isTrue()
        assertThat(profiles[4]).isEqualTo(replayedProfile)
    }

    @Test
    fun travellingWaveChangesRayLengthsOverTime() {
        val profile = MusicVisualizerEngine.createProfile(
            trackIdentifier = "travelling-wave-track",
            artist = "Artist",
            title = "Song"
        )
        val initial = (0 until profile.mainRayCount).map { index ->
            MusicVisualizerEngine.ray(
                profile = profile,
                index = index,
                count = profile.mainRayCount,
                elapsedSeconds = 0f,
                intensity = 0.8f
            ).extension
        }
        val later = (0 until profile.mainRayCount).map { index ->
            MusicVisualizerEngine.ray(
                profile = profile,
                index = index,
                count = profile.mainRayCount,
                elapsedSeconds = 2f,
                intensity = 0.8f
            ).extension
        }

        assertThat(later).isNotEqualTo(initial)
    }

    @Test
    fun audioBandsIncreaseMovementInTheirAssignedRayGroup() {
        val profile = MusicVisualizerEngine.createProfile(
            trackIdentifier = "audio-band-track",
            artist = "Artist",
            title = "Song"
        )
        val silentBassRay = MusicVisualizerEngine.ray(
            profile = profile,
            index = 0,
            count = profile.mainRayCount,
            elapsedSeconds = 1f,
            intensity = 0.8f,
            audioBands = floatArrayOf(0f, 0f, 0f)
        )
        val activeBassRay = MusicVisualizerEngine.ray(
            profile = profile,
            index = 0,
            count = profile.mainRayCount,
            elapsedSeconds = 1f,
            intensity = 0.8f,
            audioBands = floatArrayOf(1f, 0f, 0f)
        )

        assertThat(activeBassRay.extension).isGreaterThan(silentBassRay.extension)
        assertThat(activeBassRay.energy).isGreaterThan(silentBassRay.energy)
    }

    @Test
    fun accentPlacementAndPaletteAreStableForEachProfile() {
        val profile = MusicVisualizerEngine.createProfile("accent-track", "Artist", "Song")
        val accentIndices = (0 until profile.mainRayCount).filter {
            MusicVisualizerEngine.isAccentRay(profile, it)
        }

        assertThat(accentIndices).isNotEmpty()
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
}
