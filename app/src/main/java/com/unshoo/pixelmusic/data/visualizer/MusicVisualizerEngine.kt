package com.unshoo.pixelmusic.data.visualizer

import com.unshoo.pixelmusic.data.playlist.nlp.GenreFamily
import com.unshoo.pixelmusic.data.playlist.nlp.GenreTaxonomy
import java.text.Normalizer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The song "type" that drives the neon radial choreography.
 *
 * Tags are mapped through [GenreTaxonomy], so genre spellings such as "Drum & Bass",
 * "Alt Rock" or "R&B" resolve consistently. [SIGNATURE] is used when a track has no usable
 * type information: it still receives a unique seeded arrangement and stays audio-reactive.
 */
enum class VisualizerSongType(val choreographyName: String) {
    SERENE("Slow tide"),
    PULSE("Electric pulse"),
    STORM("Storm surge"),
    BOUNCE("Low-end bounce"),
    GROOVE("Liquid groove"),
    CINEMATIC("Slow bloom"),
    SIGNATURE("Neon signature")
}

/**
 * A deterministic design for one track.
 *
 * [mainRayCount], [phaseOffsetRadians], [patternOffsetRadians], [accentRayOffset], amplitude
 * and speed are all seeded from the track identity. The [songType] controls the choreography
 * family and colour scheme, so songs of the same type share a character without ever having
 * identical bar layouts.
 */
data class VisualizerProfile(
    val seed: Int,
    val songType: VisualizerSongType,
    val amplitude: Float,
    val speedMultiplier: Float,
    val mainRayCount: Int,
    val phaseOffsetRadians: Float = 0f,
    val patternOffsetRadians: Float = 0f,
    val warmAngleDegrees: Float = -112f,
    val accentRayOffset: Int = 0,
    val accentRayInterval: Int = 5
)

/**
 * A single rounded capsule in the ring. All radii are expressed as fractions of the
 * visualizer's half-size (the distance from the centre to the outer glow edge), which lets
 * the same choreography drive the home-screen bitmap and the full-player Canvas.
 */
data class VisualizerRay(
    val angleRadians: Double,
    val startFraction: Float,
    val lengthFraction: Float,
    val energy: Float,
    val widthMultiplier: Float = 1f,
    val tiltRadians: Float = 0f,
    val sparkGapFraction: Float = 0f,
    val sparkLengthFraction: Float = 0f
)

data class VisualizerPalette(
    val warm: Int,
    val shell: Int,
    val cool: Int,
    val accent: Int,
    val discCenter: Int,
    val discEdge: Int,
    val warmAngleDegrees: Float = -112f
)

data class VinylRotationState(
    val angleDegrees: Float,
    val angularVelocityDegreesPerSecond: Float
)

private data class NeonColorScheme(
    val warm: Int,
    val shell: Int,
    val cool: Int,
    val accent: Int,
    val discCenter: Int,
    val discEdge: Int,
    val warmAngleDegrees: Float
)

private data class TypeMotion(
    val speed: Float,
    val amplitude: Float,
    val minLength: Float,
    val maxLength: Float,
    val audioWeight: Float,
    val reactiveGain: Float,
    val widthScale: Float,
    val tiltRadians: Float,
    val swayRate: Float,
    val rayCount: IntRange
)

private enum class TextCue(val type: VisualizerSongType, val phrases: List<String>) {
    CINEMATIC(
        VisualizerSongType.CINEMATIC,
        listOf(
            "orchestra", "orchestral", "symphony", "symphonic", "concerto", "sonatina",
            "sonata", "soundtrack", "film score", "classical", "opera", "ballet", "baroque"
        )
    ),
    PULSE(
        VisualizerSongType.PULSE,
        listOf(
            "techno", "trance", "house music", "edm", "dubstep", "drum and bass",
            "drum & bass", "dnb", "synthwave", "synth pop", "club mix", "extended mix",
            "hardstyle", "breakbeat", "electronica"
        )
    ),
    STORM(
        VisualizerSongType.STORM,
        listOf(
            "metal", "metalcore", "deathcore", "punk", "hardcore", "screamo", "thrash",
            "djent", "grunge", "heavy rock", "hard rock"
        )
    ),
    BOUNCE(
        VisualizerSongType.BOUNCE,
        listOf(
            "hip hop", "hip-hop", "trap remix", "phonk", "drill beat", "reggaeton",
            "dancehall", "afrobeat", "afrobeats", "amapiano", "reggae", "rap remix"
        )
    ),
    SERENE(
        VisualizerSongType.SERENE,
        listOf(
            "lo-fi", "lofi", "lo fi", "ambient", "sleep", "meditation", "acoustic",
            "unplugged", "white noise", "rain sounds", "nature sounds", "chill mix",
            "chillout"
        )
    ),
    GROOVE(
        VisualizerSongType.GROOVE,
        listOf(
            "jazz", "soul", "funk", "r&b", "rnb", "disco", "bossa nova", "bossa", "swing",
            "blues", "pop remix"
        )
    )
}

/**
 * Pure-Kotlin visualizer brain shared by the Glance home-screen widget and the Compose player.
 *
 * It deliberately has no Android graphics dependency, so the choreography and palette maths
 * can be unit-tested on the JVM.
 */
object MusicVisualizerEngine {
    const val DEFAULT_GOLD = 0xFFFFC45C.toInt()

    /** Artwork, ring and capsule geometry as fractions of the visualizer half-size. */
    const val ART_RADIUS_FRACTION = 0.565f
    const val RING_RADIUS_FRACTION = 0.660f
    const val BAR_START_FRACTION = 0.733f
    const val BAR_START_JITTER = 0.012f
    const val BAR_WIDTH_FRACTION = 0.0405f
    const val BAR_END_LIMIT_FRACTION = 0.910f
    const val SPARK_END_LIMIT_FRACTION = 0.920f
    const val BAR_MIN_LENGTH_FRACTION = 0.022f

    private const val TWO_PI = (2.0 * PI).toFloat()
    private const val DEGREES_TO_RADIANS = (PI / 180.0).toFloat()

    private val TYPE_MOTION = mapOf(
        VisualizerSongType.SERENE to TypeMotion(
            speed = 0.54f,
            amplitude = 0.80f,
            minLength = 0.024f,
            maxLength = 0.184f,
            audioWeight = 0.82f,
            reactiveGain = 0.82f,
            widthScale = 1.10f,
            tiltRadians = 0.066f,
            swayRate = 0.060f,
            rayCount = 26..30
        ),
        VisualizerSongType.PULSE to TypeMotion(
            speed = 1.24f,
            amplitude = 1.02f,
            minLength = 0.022f,
            maxLength = 0.202f,
            audioWeight = 1.04f,
            reactiveGain = 1.10f,
            widthScale = 0.96f,
            tiltRadians = 0.032f,
            swayRate = 0.20f,
            rayCount = 31..35
        ),
        VisualizerSongType.STORM to TypeMotion(
            speed = 1.16f,
            amplitude = 1.04f,
            minLength = 0.022f,
            maxLength = 0.202f,
            audioWeight = 1.00f,
            reactiveGain = 1.02f,
            widthScale = 0.97f,
            tiltRadians = 0.048f,
            swayRate = 0.14f,
            rayCount = 30..34
        ),
        VisualizerSongType.BOUNCE to TypeMotion(
            speed = 0.96f,
            amplitude = 0.99f,
            minLength = 0.025f,
            maxLength = 0.196f,
            audioWeight = 1.14f,
            reactiveGain = 1.12f,
            widthScale = 1.06f,
            tiltRadians = 0.052f,
            swayRate = 0.10f,
            rayCount = 28..32
        ),
        VisualizerSongType.GROOVE to TypeMotion(
            speed = 0.82f,
            amplitude = 0.93f,
            minLength = 0.026f,
            maxLength = 0.192f,
            audioWeight = 0.95f,
            reactiveGain = 0.96f,
            widthScale = 1.00f,
            tiltRadians = 0.094f,
            swayRate = 0.16f,
            rayCount = 27..31
        ),
        VisualizerSongType.CINEMATIC to TypeMotion(
            speed = 0.58f,
            amplitude = 0.91f,
            minLength = 0.027f,
            maxLength = 0.188f,
            audioWeight = 0.88f,
            reactiveGain = 0.90f,
            widthScale = 0.92f,
            tiltRadians = 0.060f,
            swayRate = 0.05f,
            rayCount = 30..34
        ),
        VisualizerSongType.SIGNATURE to TypeMotion(
            speed = 0.90f,
            amplitude = 0.96f,
            minLength = 0.024f,
            maxLength = 0.196f,
            audioWeight = 1.00f,
            reactiveGain = 1.00f,
            widthScale = 1.00f,
            tiltRadians = 0.060f,
            swayRate = 0.11f,
            rayCount = 29..33
        )
    )

    private val COLOR_SCHEMES = mapOf(
        VisualizerSongType.SERENE to NeonColorScheme(
            warm = 0xFFFFE6AC.toInt(),
            shell = 0xFFE6E9BD.toInt(),
            cool = 0xFF64E5C4.toInt(),
            accent = 0xFFC5EFA8.toInt(),
            discCenter = 0xFF0C2331.toInt(),
            discEdge = 0xFF041018.toInt(),
            warmAngleDegrees = -118f
        ),
        VisualizerSongType.PULSE to NeonColorScheme(
            warm = 0xFFFFE08E.toInt(),
            shell = 0xFFC9F0B0.toInt(),
            cool = 0xFF24E8D6.toInt(),
            accent = 0xFF8CF5FF.toInt(),
            discCenter = 0xFF071C2C.toInt(),
            discEdge = 0xFF020912.toInt(),
            warmAngleDegrees = -108f
        ),
        VisualizerSongType.STORM to NeonColorScheme(
            warm = 0xFFFFD58A.toInt(),
            shell = 0xFFEDE8B1.toInt(),
            cool = 0xFF5BF0B0.toInt(),
            accent = 0xFFFFAE85.toInt(),
            discCenter = 0xFF0B1D29.toInt(),
            discEdge = 0xFF030B10.toInt(),
            warmAngleDegrees = -105f
        ),
        VisualizerSongType.BOUNCE to NeonColorScheme(
            warm = 0xFFFFDB86.toInt(),
            shell = 0xFFDFE8A1.toInt(),
            cool = 0xFF3FE5B9.toInt(),
            accent = 0xFFC0F58A.toInt(),
            discCenter = 0xFF0A1F29.toInt(),
            discEdge = 0xFF030B10.toInt(),
            warmAngleDegrees = -112f
        ),
        VisualizerSongType.GROOVE to NeonColorScheme(
            warm = 0xFFFFD39F.toInt(),
            shell = 0xFFF3E3BC.toInt(),
            cool = 0xFF58E9CD.toInt(),
            accent = 0xFFFFB4AE.toInt(),
            discCenter = 0xFF0A1C2B.toInt(),
            discEdge = 0xFF030B11.toInt(),
            warmAngleDegrees = -116f
        ),
        VisualizerSongType.CINEMATIC to NeonColorScheme(
            warm = 0xFFFFF0BF.toInt(),
            shell = 0xFFE3E9D7.toInt(),
            cool = 0xFF7BE8D7.toInt(),
            accent = 0xFFBDD6FF.toInt(),
            discCenter = 0xFF0A1B2C.toInt(),
            discEdge = 0xFF020A12.toInt(),
            warmAngleDegrees = -120f
        ),
        VisualizerSongType.SIGNATURE to NeonColorScheme(
            warm = 0xFFFFE4A1.toInt(),
            shell = 0xFFE4E7B5.toInt(),
            cool = 0xFF45E6C2.toInt(),
            accent = 0xFFE6F0A8.toInt(),
            discCenter = 0xFF071826.toInt(),
            discEdge = 0xFF020A11.toInt(),
            warmAngleDegrees = -112f
        )
    )

    /**
     * Classifies a track from its genre tag, falling back to unambiguous title/album cues.
     * Unrecognised or absent metadata produces [VisualizerSongType.SIGNATURE].
     */
    fun classifySongType(
        genre: String?,
        title: String = "",
        album: String = ""
    ): VisualizerSongType {
        val normalizedGenre = normalizeText(genre.orEmpty())
        if (normalizedGenre.isNotBlank()) {
            GenreTaxonomy.resolve(normalizedGenre)?.let { entry ->
                return songTypeForFamily(entry.family, entry.energy)
            }
        }

        val text = normalizeText(listOf(title, album).filter(String::isNotBlank).joinToString(" "))
        if (text.isNotBlank()) {
            TextCue.entries.forEach { cue ->
                if (cue.phrases.any { phrase -> containsPhrase(text, phrase) }) {
                    return cue.type
                }
            }
        }
        return VisualizerSongType.SIGNATURE
    }

    fun createProfile(
        trackIdentifier: String?,
        artist: String,
        title: String,
        album: String = "",
        genre: String? = null
    ): VisualizerProfile {
        val stableIdentifier = trackIdentifier
            ?.takeIf { it.isNotBlank() && it != "-1" }
            ?: listOf(artist.trim(), title.trim(), album.trim()).joinToString("|")
        var seed = 0x811C9DC5.toInt()
        stableIdentifier.forEach { character ->
            seed = (seed xor character.code) * 0x01000193
        }

        val type = classifySongType(genre, title, album)
        val motion = motionFor(type)
        val rayCountRange = motion.rayCount
        val rayCount = (
            rayCountRange.first +
                stableUnit(seed, 0, 20) * (rayCountRange.last - rayCountRange.first + 1)
            ).toInt().coerceIn(rayCountRange.first, rayCountRange.last)
        val crestInterval = 4 + (stableUnit(seed, 0, 16) * 3f).toInt().coerceIn(0, 2)
        val crestOffset = (stableUnit(seed, 0, 17) * crestInterval).toInt()
            .coerceIn(0, crestInterval - 1)
        val scheme = COLOR_SCHEMES.getValue(type)

        return VisualizerProfile(
            seed = seed,
            songType = type,
            amplitude = (motion.amplitude * (0.90f + stableUnit(seed, 0, 1) * 0.20f))
                .coerceIn(0.65f, 1.15f),
            speedMultiplier = (motion.speed * (0.86f + stableUnit(seed, 0, 2) * 0.28f))
                .coerceIn(0.40f, 1.60f),
            mainRayCount = rayCount,
            phaseOffsetRadians = stableUnit(seed, 0, 3) * TWO_PI,
            patternOffsetRadians = stableUnit(seed, 0, 4) * TWO_PI,
            warmAngleDegrees = scheme.warmAngleDegrees +
                (stableUnit(seed, 0, 5) - 0.5f) * 18f,
            accentRayOffset = crestOffset,
            accentRayInterval = crestInterval
        )
    }

    fun isAccentRay(profile: VisualizerProfile, index: Int): Boolean {
        val interval = profile.accentRayInterval.coerceAtLeast(1)
        return (Math.floorMod(index, profile.mainRayCount.coerceAtLeast(1)) +
            profile.accentRayOffset) % interval == 0
    }

    fun interpolateRay(from: VisualizerRay, to: VisualizerRay, progress: Float): VisualizerRay {
        val amount = progress.coerceIn(0f, 1f)
        return VisualizerRay(
            angleRadians = from.angleRadians + shortestAngle(to.angleRadians, from.angleRadians) * amount,
            startFraction = lerp(from.startFraction, to.startFraction, amount),
            lengthFraction = lerp(from.lengthFraction, to.lengthFraction, amount),
            energy = lerp(from.energy, to.energy, amount),
            widthMultiplier = lerp(from.widthMultiplier, to.widthMultiplier, amount),
            tiltRadians = lerpAngle(from.tiltRadians, to.tiltRadians, amount),
            sparkGapFraction = lerp(from.sparkGapFraction, to.sparkGapFraction, amount),
            sparkLengthFraction = lerp(from.sparkLengthFraction, to.sparkLengthFraction, amount)
        )
    }

    /**
     * Computes one capsule for the current moment. [audioBands] holds bass, midrange and treble
     * levels in `0..1`; when [isPlaying] is false the live-audio boost is silenced but the
     * choreography pose is preserved so pausing never makes the ring collapse.
     */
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
        val motion = motionFor(profile.songType)
        val normalizedIndex = Math.floorMod(index, count)
        val spacing = TWO_PI / count
        val spacingJitter = (
            stableUnit(profile.seed, normalizedIndex, 9) - 0.5f
            ) * spacing * 0.40f
        val angle = profile.patternOffsetRadians + spacing * normalizedIndex + spacingJitter
        val theta = normalizedIndex.toFloat() / count
        val time = elapsedSeconds.coerceAtLeast(0f) * profile.speedMultiplier
        val movement = intensity.coerceIn(0f, 1f) * profile.amplitude
        val crest = isAccentRay(profile, normalizedIndex)

        val pattern = waveform(profile, normalizedIndex, count, theta, time)
        val dna = stableUnit(profile.seed, normalizedIndex, 5)
        val audioShaped = normalizedAudio(audioBands, normalizedIndex, count)
            ?.let { sqrt(it) } ?: 0f
        val audioFactor = if (isPlaying) audioShaped * movement * motion.reactiveGain else 0f

        val startJitter = (
            stableUnit(profile.seed, normalizedIndex, 21) - 0.5f
            ) * 2f * BAR_START_JITTER
        var start = BAR_START_FRACTION +
            startJitter +
            (pattern - 0.5f) * 0.008f * movement +
            audioFactor * 0.008f
        start = start.coerceIn(
            BAR_START_FRACTION - BAR_START_JITTER - 0.003f,
            BAR_START_FRACTION + BAR_START_JITTER + 0.006f
        )

        val shape = (0.42f * dna + 0.58f * pattern * intensity.coerceIn(0f, 1f))
            .coerceIn(0f, 1f)
        val sculpted = (0.16f + 0.84f * shape.pow(0.90f)) * profile.amplitude
        val audioBoost = audioFactor * motion.audioWeight * 0.060f
        var length = motion.minLength +
            (motion.maxLength - motion.minLength) * sculpted +
            audioBoost
        if (crest) length += (motion.maxLength - motion.minLength) * 0.05f
        length = length.coerceAtLeast(BAR_MIN_LENGTH_FRACTION)
        length = length.coerceAtMost((BAR_END_LIMIT_FRACTION - start).coerceAtLeast(BAR_MIN_LENGTH_FRACTION))

        val energy = (
            0.24f +
                0.50f * pattern * intensity.coerceIn(0f, 1f) +
                0.20f * dna +
                0.18f * audioShaped * movement
            ).coerceIn(0f, 1f)
        val widthMultiplier = (
            0.83f + 0.25f * energy + if (crest) 0.07f else 0f
            ) * motion.widthScale

        val tiltSway = sin(
            TWO_PI * (theta + time * motion.swayRate) + profile.phaseOffsetRadians * 0.67f
        )
        val tiltRadians = tiltSway * motion.tiltRadians * (0.35f + 0.65f * intensity.coerceIn(0f, 1f)) *
            profile.amplitude

        var sparkGap = 0f
        var sparkLength = 0f
        val wantsSpark = crest &&
            intensity > 0.2f &&
            pattern > 0.56f &&
            stableUnit(profile.seed, normalizedIndex, 23) > 0.34f
        if (wantsSpark) {
            val gap = 0.011f + 0.006f * stableUnit(profile.seed, normalizedIndex, 24)
            val candidate = (0.007f + 0.014f * pattern) * profile.amplitude
            val room = SPARK_END_LIMIT_FRACTION - start - length - gap
            val fitted = minOf(candidate, room)
            if (fitted >= 0.007f) {
                sparkGap = gap
                sparkLength = fitted
            }
        }

        return VisualizerRay(
            angleRadians = angle.toDouble(),
            startFraction = start,
            lengthFraction = length,
            energy = energy,
            widthMultiplier = widthMultiplier,
            tiltRadians = tiltRadians,
            sparkGapFraction = sparkGap,
            sparkLengthFraction = sparkLength
        )
    }

    fun palette(
        profile: VisualizerProfile,
        artworkColor: Int? = null,
        artworkInfluence: Float = 1f
    ): VisualizerPalette {
        val scheme = COLOR_SCHEMES.getValue(profile.songType)
        val tint = artworkColor
            ?.takeIf { (it ushr 24) != 0 }
            ?.let(::readableTint)
        val strength = artworkInfluence.coerceIn(0f, 1f)
        if (tint == null || strength <= 0f) {
            return VisualizerPalette(
                warm = scheme.warm,
                shell = scheme.shell,
                cool = scheme.cool,
                accent = scheme.accent,
                discCenter = scheme.discCenter,
                discEdge = scheme.discEdge,
                warmAngleDegrees = profile.warmAngleDegrees
            )
        }
        return VisualizerPalette(
            warm = blendArgb(scheme.warm, tint, 0.04f * strength),
            shell = blendArgb(scheme.shell, tint, 0.09f * strength),
            cool = blendArgb(scheme.cool, tint, 0.06f * strength),
            accent = blendArgb(scheme.accent, tint, 0.38f * strength),
            discCenter = blendArgb(scheme.discCenter, tint, 0.06f * strength),
            discEdge = scheme.discEdge,
            warmAngleDegrees = profile.warmAngleDegrees
        )
    }

    fun interpolatePalette(
        from: VisualizerPalette,
        to: VisualizerPalette,
        progress: Float
    ): VisualizerPalette {
        val amount = progress.coerceIn(0f, 1f)
        return VisualizerPalette(
            warm = blendArgb(from.warm, to.warm, amount),
            shell = blendArgb(from.shell, to.shell, amount),
            cool = blendArgb(from.cool, to.cool, amount),
            accent = blendArgb(from.accent, to.accent, amount),
            discCenter = blendArgb(from.discCenter, to.discCenter, amount),
            discEdge = blendArgb(from.discEdge, to.discEdge, amount),
            warmAngleDegrees = from.warmAngleDegrees +
                shortestDegrees(to.warmAngleDegrees, from.warmAngleDegrees) * amount
        )
    }

    /**
     * Samples the false-colour ring. The warm axis is the cream/gold focal point; the opposite
     * side is mint/teal and the shoulder between them passes through a pale shell tone.
     */
    fun colorForAngle(palette: VisualizerPalette, angleRadians: Double): Int {
        val angleDegrees = Math.toDegrees(angleRadians).toFloat()
        val delta = shortestDegrees(angleDegrees, palette.warmAngleDegrees)
        val warmWeight = (0.5 + 0.5 * cos(delta * DEGREES_TO_RADIANS)).toFloat()
            .coerceIn(0f, 1f)
        return if (warmWeight >= 0.55f) {
            blendArgb(palette.shell, palette.warm, smoothStep((warmWeight - 0.55f) / 0.45f))
        } else {
            blendArgb(palette.cool, palette.shell, smoothStep(warmWeight / 0.55f))
        }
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

    /** Slowly drifts the artwork-derived accent hue so automatic colour changes stay subtle. */
    fun evolveAccentColor(baseColor: Int, elapsedSeconds: Float): Int {
        val hsv = rgbToHsv(baseColor)
        val hueDrift = sin(elapsedSeconds.coerceAtLeast(0f) * TWO_PI / 48f) * 10f
        hsv[0] = (hsv[0] + hueDrift + 360f) % 360f
        return hsvToArgb(hsv[0], hsv[1], hsv[2], (baseColor ushr 24) and 0xFF)
    }

    fun blendArgb(from: Int, to: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        val inv = 1f - t
        val a = (((from ushr 24) and 0xFF) * inv + ((to ushr 24) and 0xFF) * t).roundToInt()
        val r = (((from ushr 16) and 0xFF) * inv + ((to ushr 16) and 0xFF) * t).roundToInt()
        val g = (((from ushr 8) and 0xFF) * inv + ((to ushr 8) and 0xFF) * t).roundToInt()
        val b = ((from and 0xFF) * inv + (to and 0xFF) * t).roundToInt()
        return (a.coerceIn(0, 255) shl 24) or
            (r.coerceIn(0, 255) shl 16) or
            (g.coerceIn(0, 255) shl 8) or
            b.coerceIn(0, 255)
    }

    private fun songTypeForFamily(family: GenreFamily, energy: Double): VisualizerSongType =
        when (family) {
            GenreFamily.GUITAR -> if (energy >= 0.72) VisualizerSongType.STORM else VisualizerSongType.GROOVE
            GenreFamily.URBAN -> VisualizerSongType.BOUNCE
            GenreFamily.RNB_SOUL -> VisualizerSongType.GROOVE
            GenreFamily.ELECTRONIC -> if (energy <= 0.45) VisualizerSongType.SERENE else VisualizerSongType.PULSE
            GenreFamily.POP -> VisualizerSongType.GROOVE
            GenreFamily.LATIN -> VisualizerSongType.BOUNCE
            GenreFamily.JAZZ -> if (energy <= 0.36) VisualizerSongType.SERENE else VisualizerSongType.GROOVE
            GenreFamily.FOLK_COUNTRY -> if (energy <= 0.40) VisualizerSongType.SERENE else VisualizerSongType.GROOVE
            GenreFamily.CLASSICAL -> VisualizerSongType.CINEMATIC
            GenreFamily.CHILL_AMBIENT -> VisualizerSongType.SERENE
            GenreFamily.REGGAE -> VisualizerSongType.BOUNCE
            GenreFamily.WORLD -> VisualizerSongType.BOUNCE
        }

    private fun motionFor(type: VisualizerSongType): TypeMotion =
        TYPE_MOTION.getValue(type)

    private fun waveform(
        profile: VisualizerProfile,
        index: Int,
        count: Int,
        theta: Float,
        time: Float
    ): Float {
        val phase = profile.phaseOffsetRadians
        return when (profile.songType) {
            VisualizerSongType.SERENE -> {
                val tide = sine01(theta - time * 0.11f + phase)
                val ripple = sine01(theta * 2f + time * 0.055f + phase * 1.9f)
                val focus = 0.5f + 0.5f * cos(TWO_PI * (theta - phase / TWO_PI - time * 0.035f))
                (tide * 0.50f + ripple * 0.25f + focus * 0.25f).coerceIn(0f, 1f)
            }
            VisualizerSongType.PULSE -> {
                val beat = sine01(theta * 2f - time * 0.92f + phase).pow(0.80f)
                val counter = sine01(theta * 3f + time * 0.43f + phase * 1.4f)
                val stagger = if ((index + profile.accentRayOffset) % 2 == 0) 1f else 0.84f
                ((beat * 0.74f + counter * 0.26f) * stagger).coerceIn(0f, 1f)
            }
            VisualizerSongType.STORM -> {
                val drive = sine01(theta * 3f - time * 0.96f + phase).pow(0.75f)
                val jag = abs(sin(PI * (theta * 7f + time * 0.60f) + phase)).toFloat()
                val stagger = if ((index + profile.accentRayOffset) % 2 == 0) 1f else 0.76f
                ((drive * 0.68f + jag * 0.32f) * stagger).coerceIn(0f, 1f)
            }
            VisualizerSongType.BOUNCE -> {
                val lowWave = sine01(theta - time * 0.22f + phase)
                val syncopation = abs(sin(PI * (theta * 4f + time * 0.42f) + phase * 0.8f)).toFloat().pow(0.85f)
                val kick = (0.5f + 0.5f * cos(TWO_PI * time * 0.62f + phase)).pow(1.6f)
                val emphasis = when ((index + profile.accentRayOffset) % 4) {
                    0 -> 1.12f
                    2 -> 1.05f
                    else -> 1f
                }
                ((lowWave * 0.42f + syncopation * 0.33f + kick * 0.25f) * emphasis)
                    .coerceIn(0f, 1f)
            }
            VisualizerSongType.GROOVE -> {
                val sway = sine01(theta * 2f - time * 0.24f + phase)
                val echo = sine01(theta + time * 0.17f + phase * 1.4f)
                val lift = if ((index + profile.accentRayOffset) % 2 == 0) 1.07f else 0.92f
                ((sway * 0.72f + echo * 0.28f) * lift).coerceIn(0f, 1f)
            }
            VisualizerSongType.CINEMATIC -> {
                val focusAngle = phase + TWO_PI * time * 0.035f
                val angle = TWO_PI * theta
                val delta = wrapRadians(angle - focusAngle)
                val bloom = exp(-((delta / 0.42f) * (delta / 0.42f)))
                val secondDelta = wrapRadians(delta - TWO_PI * 0.41f)
                val secondBloom = exp(-((secondDelta / 0.34f) * (secondDelta / 0.34f)))
                val roll = sine01(theta * 2f + time * 0.10f + phase * 0.6f)
                (0.24f + bloom * 0.50f + secondBloom * 0.22f + roll * 0.16f).coerceIn(0f, 1f)
            }
            VisualizerSongType.SIGNATURE -> {
                val broad = sine01(theta - time * 0.24f + phase)
                val shimmer = sine01(theta * 3f - time * 0.36f + phase * 1.7f)
                val swell = sine01(theta * 2f + time * 0.14f + phase * 0.4f)
                (broad * 0.52f + shimmer * 0.26f + swell * 0.22f).coerceIn(0f, 1f)
            }
        }
    }

    private fun normalizedAudio(audioBands: FloatArray?, index: Int, count: Int): Float? {
        val bands = audioBands?.takeIf { it.isNotEmpty() } ?: return null
        val bandIndex = (index.toLong() * bands.size / count).toInt().coerceIn(0, bands.size - 1)
        return bands[bandIndex].takeIf(Float::isFinite)?.coerceIn(0f, 1f)
    }

    private fun normalizeText(value: String): String {
        val stripped = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(DIACRITIC_MARGINS, "")
        return stripped.replace('_', ' ').replace(Regex("\\s+"), " ").trim()
    }

    private val DIACRITIC_MARGINS = Regex("\\p{M}+")

    private fun containsPhrase(haystack: String, phrase: String): Boolean {
        val pattern = "(?<![a-z0-9])" +
            phrase.split(' ').joinToString("\\s+") { Regex.escape(it) } +
            "(?![a-z0-9])"
        return Regex(pattern).containsMatchIn(haystack)
    }

    /** Lifts a dark artwork swatch into a readable neon tint without touching its hue. */
    private fun readableTint(color: Int): Int {
        val opaque = (color and 0x00FFFFFF) or 0xFF000000.toInt()
        val hsv = rgbToHsv(opaque)
        if (hsv[2] < 0.74f) {
            hsv[2] = 0.74f + (hsv[2] / 0.74f).coerceIn(0f, 1f) * 0.24f
        }
        if (hsv[1] > 0.72f) hsv[1] = 0.72f + (hsv[1] - 0.72f) * 0.25f
        return hsvToArgb(hsv[0], hsv[1], hsv[2], 255)
    }

    private fun rgbToHsv(color: Int): FloatArray {
        val r = ((color ushr 16) and 0xFF) / 255f
        val g = ((color ushr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val maximum = maxOf(r, g, b)
        val minimum = minOf(r, g, b)
        val delta = maximum - minimum
        val saturation = if (maximum == 0f) 0f else delta / maximum
        val hue = when {
            delta == 0f -> 0f
            maximum == r -> 60f * (((g - b) / delta) % 6f)
            maximum == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        return floatArrayOf(hue, saturation, maximum)
    }

    private fun hsvToArgb(hue: Float, saturation: Float, value: Float, alpha: Int): Int {
        val h = ((hue % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val chroma = v * s
        val x = chroma * (1f - abs((h / 60f) % 2f - 1f))
        val m = v - chroma
        val (r1, g1, b1) = when {
            h < 60f -> Triple(chroma, x, 0f)
            h < 120f -> Triple(x, chroma, 0f)
            h < 180f -> Triple(0f, chroma, x)
            h < 240f -> Triple(0f, x, chroma)
            h < 300f -> Triple(x, 0f, chroma)
            else -> Triple(chroma, 0f, x)
        }
        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        return (alpha.coerceIn(0, 255) shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun sine01(cycles: Float): Float =
        (0.5f + 0.5f * sin(TWO_PI * cycles)).coerceIn(0f, 1f)

    private fun wrapRadians(value: Float): Float {
        var wrapped = value % TWO_PI
        if (wrapped > PI.toFloat()) wrapped -= TWO_PI
        if (wrapped < -PI.toFloat()) wrapped += TWO_PI
        return wrapped
    }

    private fun shortestAngle(to: Double, from: Double): Double {
        val fullTurn = 2.0 * PI
        return ((to - from + PI) % fullTurn + fullTurn) % fullTurn - PI
    }

    private fun shortestDegrees(to: Float, from: Float): Float {
        val raw = (to - from) % 360f
        return ((raw + 540f) % 360f) - 180f
    }

    private fun smoothStep(value: Float): Float {
        val x = value.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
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

    private fun lerpAngle(start: Float, end: Float, amount: Float): Float =
        start + shortestDegrees(end, start) * DEGREES_TO_RADIANS * amount
}
