package com.unshoo.pixelmusic.data.visualizer

import android.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

data class VisualizerProfile(
    val seed: Int,
    val amplitude: Float,
    val speedMultiplier: Float,
    val patternFamily: VisualizerPatternFamily = VisualizerPatternFamily.ORGANIC_FLOW,
    val mainRayCount: Int = 32,
    val secondaryRayCount: Int = 18
)

enum class VisualizerPatternFamily {
    CLASSIC_VINYL,
    ORGANIC_FLOW,
    RHYTHM_PULSE,
    ECLIPSE,
    MINIMAL_AMBIENT
}

data class VisualizerRay(
    val angleRadians: Double,
    val extension: Float,
    val curvature: Float,
    val energy: Float
)

data class VisualizerPalette(
    val primary: Int,
    val secondary: Int
)

data class VinylRotationState(
    val angleDegrees: Float,
    val angularVelocityDegreesPerSecond: Float
)

object MusicVisualizerEngine {
    const val DEFAULT_GOLD = 0xFFFFC45C.toInt()
    private const val TWO_PI = (2.0 * PI).toFloat()

    fun createProfile(
        trackIdentifier: String?,
        artist: String,
        title: String,
        album: String = ""
    ): VisualizerProfile {
        val stableIdentifier = trackIdentifier
            ?.takeIf { it.isNotBlank() && it != "-1" }
            ?: listOf(artist.trim(), title.trim(), album.trim()).joinToString("|")
        var seed = 0x811C9DC5.toInt()
        stableIdentifier.forEach { character ->
            seed = (seed xor character.code) * 0x01000193
        }
        val family = VisualizerPatternFamily.entries[
            stableUnit(seed, 0, 6).times(VisualizerPatternFamily.entries.size).toInt()
                .coerceIn(0, VisualizerPatternFamily.entries.size - 1)
        ]
        val baseCount = when (family) {
            VisualizerPatternFamily.MINIMAL_AMBIENT -> 16
            VisualizerPatternFamily.RHYTHM_PULSE -> 22
            VisualizerPatternFamily.ECLIPSE -> 20
            else -> 20
        }
        return VisualizerProfile(
            seed = seed,
            amplitude = 0.72f + stableUnit(seed, 0, 1) * 0.5f,
            speedMultiplier = 0.78f + stableUnit(seed, 0, 2) * 0.48f,
            patternFamily = family,
            mainRayCount = (baseCount + stableUnit(seed, 0, 7).times(5).toInt()).coerceIn(16, 24),
            secondaryRayCount = 0
        )
    }

    fun ray(
        profile: VisualizerProfile,
        index: Int,
        count: Int,
        elapsedSeconds: Float,
        intensity: Float,
        audioBands: FloatArray? = null,
        isPlaying: Boolean = true
    ): VisualizerRay {
        require(count > 0) { "Ray count must be positive." }
        val normalizedIndex = Math.floorMod(index, count)
        val equalAngle = TWO_PI * normalizedIndex / count
        val spacingJitter = (
            stableUnit(profile.seed, normalizedIndex, 9) - 0.5f
        ) * (TWO_PI / count) * 0.72f
        val angle = equalAngle + spacingJitter
        val phase = stableUnit(profile.seed, normalizedIndex, 3) * TWO_PI
        val frequency = (0.18f + stableUnit(profile.seed, normalizedIndex, 4) * 0.42f) *
            profile.speedMultiplier
        val time = elapsedSeconds.coerceAtLeast(0f)
        val primaryWave = sin(time * frequency * TWO_PI + phase)
        val detailWave = sin(time * (frequency * 1.63f + 0.07f) * TWO_PI + phase * 1.71f)
        val band = audioBands
            ?.takeIf { it.isNotEmpty() }
            ?.get(normalizedIndex % audioBands.size)
            ?.coerceIn(0f, 1f)
            ?: 0.32f
        val motionScale = intensity.coerceIn(0f, 1f) *
            profile.amplitude *
            if (isPlaying) 1f else 0.12f
        val energy = (0.45f + band * 0.55f + primaryWave * motionScale * 0.12f)
            .coerceIn(0.2f, 1f)
        val familyScale = when (profile.patternFamily) {
            VisualizerPatternFamily.CLASSIC_VINYL -> 0.88f
            VisualizerPatternFamily.MINIMAL_AMBIENT -> 0.72f
            VisualizerPatternFamily.RHYTHM_PULSE -> 1.18f
            VisualizerPatternFamily.ECLIPSE -> 0.82f
            VisualizerPatternFamily.ORGANIC_FLOW -> 1f
        }
        val lengthVariation = (
            stableUnit(profile.seed, normalizedIndex, 5) +
                stableUnit(profile.seed, normalizedIndex, 10) * 0.55f
        ).coerceIn(0f, 1f)
        val curveDirection = if (
            stableUnit(profile.seed, normalizedIndex, 11) > 0.5f
        ) 1f else -1f
        val rhythmicAccent = when (normalizedIndex % 6) {
            0 -> 0.018f
            3 -> 0.011f
            1, 5 -> -0.004f
            else -> 0f
        }.let { accent ->
            if (profile.patternFamily == VisualizerPatternFamily.RHYTHM_PULSE) accent * 1.25f
            else accent * 0.72f
        }
        val curvatureChance = stableUnit(profile.seed, normalizedIndex, 12)
        val shouldCurve = profile.patternFamily == VisualizerPatternFamily.ORGANIC_FLOW ||
            profile.patternFamily == VisualizerPatternFamily.CLASSIC_VINYL && curvatureChance > 0.68f ||
            curvatureChance > 0.78f

        return VisualizerRay(
            angleRadians = angle.toDouble(),
            extension = (0.045f +
                lengthVariation * 0.055f * familyScale +
                rhythmicAccent +
                primaryWave * 0.018f * motionScale * (0.55f + band) +
                detailWave * 0.008f * motionScale).coerceAtLeast(0.035f),
            curvature = if (shouldCurve) (
                (primaryWave * 0.025f + detailWave * 0.012f) *
                    motionScale * curveDirection * familyScale * 0.42f
            ) else 0f,
            energy = energy
        )
    }

    fun advanceRotation(
        state: VinylRotationState,
        deltaSeconds: Float,
        rotationPeriodSeconds: Int,
        isPlaying: Boolean
    ): VinylRotationState {
        val delta = deltaSeconds.coerceIn(0f, 0.1f)
        val targetVelocity = if (isPlaying) {
            360f / rotationPeriodSeconds.coerceIn(12, 30)
        } else {
            0f
        }
        val responseSeconds = if (isPlaying) 0.45f else 0.65f
        val response = 1f - exp(-delta / responseSeconds)
        val nextVelocity = state.angularVelocityDegreesPerSecond +
            (targetVelocity - state.angularVelocityDegreesPerSecond) * response
        val nextAngle = (state.angleDegrees +
            (state.angularVelocityDegreesPerSecond + nextVelocity) * 0.5f * delta)
            .mod(360f)
        return VinylRotationState(
            angleDegrees = nextAngle,
            angularVelocityDegreesPerSecond = nextVelocity
        )
    }

    fun palette(primaryColor: Int): VisualizerPalette {
        val hsv = FloatArray(3)
        Color.colorToHSV(primaryColor, hsv)
        val secondaryHsv = hsv.copyOf().apply {
            this[0] = (this[0] + 42f) % 360f
            this[1] = (this[1] * 0.9f).coerceIn(0.35f, 1f)
            this[2] = (this[2] * 1.08f).coerceIn(0.45f, 1f)
        }
        return VisualizerPalette(
            primary = primaryColor,
            secondary = Color.HSVToColor(Color.alpha(primaryColor), secondaryHsv)
        )
    }

    fun evolveSecondaryColor(baseColor: Int, elapsedSeconds: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(baseColor, hsv)
        val hueDrift = sin(elapsedSeconds.coerceAtLeast(0f) * TWO_PI / 48f) * 10f
        hsv[0] = (hsv[0] + hueDrift + 360f) % 360f
        return Color.HSVToColor(Color.alpha(baseColor), hsv)
    }

    private fun stableUnit(seed: Int, index: Int, salt: Int): Float {
        var value = seed xor (index + 1) * 0x9E3779B9.toInt() xor (salt + 1) * 0x85EBCA6B.toInt()
        value = (value xor (value ushr 16)) * 0x7FEB352D
        value = (value xor (value ushr 15)) * 0x846CA68B.toInt()
        value = value xor (value ushr 16)
        return (value ushr 1).toFloat() / Int.MAX_VALUE.toFloat()
    }
}
