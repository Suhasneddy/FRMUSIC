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
        assertThat(firstProfile.mainRayCount).isIn(16..24)
        assertThat(firstProfile.secondaryRayCount).isEqualTo(0)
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
