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
    val secondaryRayCount: Int = 18,
    val accentRayOffset: Int = 0,
    val accentRayInterval: Int = 6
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
    val energy: Float,
    val strokeWidthMultiplier: Float = 1f
)

data class VisualizerPalette(
    val primary: Int,
    val secondary: Int,
    val highlight: Int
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
        return VisualizerProfile(
            seed = seed,
            amplitude = 0.72f + stableUnit(seed, 0, 1) * 0.5f,
            speedMultiplier = 0.78f + stableUnit(seed, 0, 2) * 0.48f,
            patternFamily = family,
            mainRayCount = 18 + stableUnit(seed, 0, 7).times(7).toInt(),
            secondaryRayCount = 0,
            accentRayInterval = 5 + stableUnit(seed, 0, 16).times(3).toInt(),
            accentRayOffset = stableUnit(seed, 0, 17)
                .times(5 + stableUnit(seed, 0, 16).times(3).toInt())
                .toInt()
        )
    }

    fun isAccentRay(profile: VisualizerProfile, index: Int): Boolean {
        val interval = profile.accentRayInterval.coerceAtLeast(1)
        return (Math.floorMod(index, profile.mainRayCount.coerceAtLeast(1)) +
            profile.accentRayOffset) % interval == 0
    }

    fun interpolateRay(from: VisualizerRay, to: VisualizerRay, progress: Float): VisualizerRay {
        val amount = progress.coerceIn(0f, 1f).toDouble()
        val fullTurn = 2.0 * PI
        val angleDelta = ((to.angleRadians - from.angleRadians + PI) % fullTurn + fullTurn) %
            fullTurn - PI
        return VisualizerRay(
            angleRadians = from.angleRadians + angleDelta * amount,
            extension = lerp(from.extension, to.extension, amount.toFloat()),
            curvature = lerp(from.curvature, to.curvature, amount.toFloat()),
            energy = lerp(from.energy, to.energy, amount.toFloat()),
            strokeWidthMultiplier = lerp(
                from.strokeWidthMultiplier,
                to.strokeWidthMultiplier,
                amount.toFloat()
            )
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
        val time = elapsedSeconds.coerceAtLeast(0f)
        val waveCount = if (stableUnit(profile.seed, 0, 14) > 0.5f) 2f else 1f
        val trackPhase = stableUnit(profile.seed, 0, 13) * TWO_PI
        val rayPhaseJitter = (stableUnit(profile.seed, normalizedIndex, 3) - 0.5f) * 0.2f
        val travelAngle = angle -
            time * (TWO_PI / 8f) * profile.speedMultiplier
        val primaryWave = sin(travelAngle * waveCount + trackPhase + rayPhaseJitter)
        val detailWave = sin(
            travelAngle * (waveCount * 1.7f) +
                trackPhase * 1.71f +
                rayPhaseJitter
        )
        val bandIndex = audioBands
            ?.takeIf { it.isNotEmpty() }
            ?.let { normalizedIndex * it.size / count }
        val audioBand = audioBands
            ?.getOrNull(bandIndex ?: -1)
            ?.takeIf(Float::isFinite)
            ?.coerceIn(0f, 1f)
        val band = audioBand ?: 0.32f
        val audioBandMotion = audioBand?.let {
            val bandWeight = when (bandIndex) {
                0 -> 1.35f
                1 -> 1f
                else -> 0.72f
            }
            kotlin.math.sqrt(it) * bandWeight
        } ?: 0f
        val motionScale = intensity.coerceIn(0f, 1f) *
            profile.amplitude *
            if (isPlaying) 1f else 0.12f
        val energy = (0.35f + band * 0.65f + kotlin.math.abs(primaryWave) * motionScale * 0.12f)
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
                primaryWave * 0.032f * motionScale +
                detailWave * 0.009f * motionScale +
                audioBandMotion * 0.026f * motionScale).coerceIn(0.025f, 0.14f),
            curvature = if (shouldCurve) (
                (primaryWave * 0.025f + detailWave * 0.012f) *
                    motionScale * curveDirection * familyScale * 0.42f
            ) else 0f,
            energy = energy,
            strokeWidthMultiplier = 0.78f +
                stableUnit(profile.seed, normalizedIndex, 15) * 0.54f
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

    fun palette(primaryColor: Int, seed: Int = 0): VisualizerPalette {
        val hsv = FloatArray(3)
        Color.colorToHSV(primaryColor, hsv)
        val secondaryHsv = hsv.copyOf().apply {
            this[0] = (this[0] + 42f) % 360f
            this[1] = (this[1] * 0.9f).coerceIn(0.35f, 1f)
            this[2] = (this[2] * 1.08f).coerceIn(0.45f, 1f)
        }
        return VisualizerPalette(
            primary = primaryColor,
            secondary = Color.HSVToColor(Color.alpha(primaryColor), secondaryHsv),
            highlight = when ((stableUnit(seed, 0, 18) * 4f).toInt()) {
                0 -> 0xFFFFD27D.toInt()
                1 -> 0xFFE9E2CF.toInt()
                2 -> 0xFF80D8BC.toInt()
                else -> 0xFFA8B99A.toInt()
            }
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
        return ((value ushr 8) and 0x00FFFFFF).toFloat() / 16_777_216f
    }

    private fun lerp(start: Float, end: Float, amount: Float): Float =
        start + (end - start) * amount
}
