package com.unshoo.pixelmusic.data.visualizer

import com.unshoo.pixelmusic.data.model.VisualizerCustomization
import com.unshoo.pixelmusic.data.model.wrapHueDegrees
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

/** The song "type" that selects the base spectrum choreography. */
enum class VisualizerSongType(val choreographyName: String) {
    SERENE("Slow tide"),
    PULSE("Electric pulse"),
    STORM("Storm surge"),
    BOUNCE("Low-end bounce"),
    GROOVE("Liquid groove"),
    CINEMATIC("Slow bloom"),
    SIGNATURE("Vinyl signature")
}

/**
 * A deterministic design for one track. The seed controls bar count, phase, palette fallback and
 * the small traits that make two tracks with the same genre feel like distinct records.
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
 * One radial bar. All radii are fractions of the visualizer half-size. The renderer adds the bar's
 * round caps and glow outside [startFraction] + [lengthFraction], then clips to its permitted
 * annulus, so the maximum centreline radius is deliberately below the visible outer ring.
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

/** Swatches extracted from album artwork. Null swatches let the deterministic fallback fill in. */
data class ArtworkColors(
    val primary: Int,
    val secondary: Int? = null,
    val accent: Int? = null,
    val background: Int? = null
)

/**
 * The complete colour language for the turntable. [primary] and [secondary] drive the spectrum
 * gradient, [highlight] catches the travelling energy peak, [ring] draws the illuminated rim,
 * [control] drives the main transport button and [text] is the cream information colour.
 */
data class VisualizerPalette(
    val primary: Int,
    val secondary: Int,
    val highlight: Int,
    val ring: Int,
    val control: Int,
    val background: Int,
    val backgroundDeep: Int,
    val text: Int,
    val ink: Int = text,
    val warmAngleDegrees: Float = -112f
) {
    // Semantic aliases kept for callers built against the previous palette model.
    val warm: Int get() = highlight
    val shell: Int get() = secondary
    val cool: Int get() = primary
    val accent: Int get() = highlight
    val discCenter: Int get() = background
    val discEdge: Int get() = backgroundDeep
}

data class VinylRotationState(
    val angleDegrees: Float,
    val angularVelocityDegreesPerSecond: Float
)

private data class PaletteScheme(
    val primary: Int,
    val secondary: Int,
    val highlight: Int,
    val ring: Int,
    val control: Int,
    val background: Int,
    val backgroundDeep: Int,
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
    val travelSpeed: Float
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
 * Pure-Kotlin visualizer brain shared by the Glance home-screen widget and Now Playing.
 *
 * Geometry, timing and colour are deterministic from the track identity. Audio bands only add
 * bounded boosts while playing; the choreography remains readable when analysis is unavailable.
 */
object MusicVisualizerEngine {
    const val DEFAULT_GOLD = 0xFFFFC57A.toInt()

    // ---- Circular geometry, all expressed as fractions of the visualizer half-size. ----
    /** Hard transparent safety margin: every drawn pixel stays inside this radius. */
    const val SAFE_RADIUS_FRACTION = 0.955f
    /** Thin glass boundary of the circular widget. */
    const val OUTER_BOUNDARY_RADIUS_FRACTION = 0.946f
    /** Illuminated, stationary outer ring. */
    const val RING_RADIUS_FRACTION = 0.878f
    const val RING_STROKE_FRACTION = 0.006f
    /** The spectrum receives its own clip radius before the ring so glow can never touch it. */
    const val SPECTRUM_CLIP_RADIUS_FRACTION = 0.862f
    /** Outer edge of the turntable platter. */
    const val PLATTER_RADIUS_FRACTION = 0.535f
    /** Physical record radius. */
    const val VINYL_RADIUS_FRACTION = 0.455f
    /** Central album-label artwork radius (diameter is the same number as a fraction of D). */
    const val ART_RADIUS_FRACTION = 0.185f
    const val LABEL_RING_RADIUS_FRACTION = 0.203f

    /** Centreline start/end of the radial spectrum. Caps and blur are added inside the clip. */
    const val SPECTRUM_START_FRACTION = 0.610f
    const val BAR_START_FRACTION = SPECTRUM_START_FRACTION
    const val BAR_START_JITTER = 0.0025f
    const val BAR_END_LIMIT_FRACTION = 0.824f
    const val SPECTRUM_END_LIMIT_FRACTION = BAR_END_LIMIT_FRACTION
    const val SPARK_END_LIMIT_FRACTION = BAR_END_LIMIT_FRACTION
    const val BAR_WIDTH_FRACTION = 0.0145f
    const val BAR_GLOW_RADIUS_FRACTION = 0.0075f
    const val BAR_MIN_LENGTH_FRACTION = 0.014f
    const val BAR_MAX_LENGTH_FRACTION = 0.226f

    private const val TWO_PI = (2.0 * PI).toFloat()
    private const val DEGREES_TO_RADIANS = (PI / 180.0).toFloat()
    private const val MIN_BAR_COUNT = 56
    private const val MAX_BAR_COUNT = 64

    private val TYPE_MOTION = mapOf(
        VisualizerSongType.SERENE to TypeMotion(
            speed = 0.48f, amplitude = 0.82f, minLength = 0.012f, maxLength = 0.158f,
            audioWeight = 0.75f, reactiveGain = 0.82f, widthScale = 1.06f, travelSpeed = 0.034f
        ),
        VisualizerSongType.PULSE to TypeMotion(
            speed = 1.12f, amplitude = 1.00f, minLength = 0.020f, maxLength = 0.224f,
            audioWeight = 0.96f, reactiveGain = 1.10f, widthScale = 0.97f, travelSpeed = 0.068f
        ),
        VisualizerSongType.STORM to TypeMotion(
            speed = 1.04f, amplitude = 0.98f, minLength = 0.018f, maxLength = 0.220f,
            audioWeight = 0.94f, reactiveGain = 1.03f, widthScale = 0.98f, travelSpeed = 0.074f
        ),
        VisualizerSongType.BOUNCE to TypeMotion(
            speed = 0.92f, amplitude = 0.96f, minLength = 0.022f, maxLength = 0.210f,
            audioWeight = 1.10f, reactiveGain = 1.12f, widthScale = 1.04f, travelSpeed = 0.052f
        ),
        VisualizerSongType.GROOVE to TypeMotion(
            speed = 0.78f, amplitude = 0.91f, minLength = 0.018f, maxLength = 0.194f,
            audioWeight = 0.90f, reactiveGain = 0.96f, widthScale = 1.00f, travelSpeed = 0.046f
        ),
        VisualizerSongType.CINEMATIC to TypeMotion(
            speed = 0.54f, amplitude = 0.90f, minLength = 0.016f, maxLength = 0.198f,
            audioWeight = 0.84f, reactiveGain = 0.90f, widthScale = 0.94f, travelSpeed = 0.030f
        ),
        VisualizerSongType.SIGNATURE to TypeMotion(
            speed = 0.88f, amplitude = 0.95f, minLength = 0.018f, maxLength = 0.214f,
            audioWeight = 0.95f, reactiveGain = 1.00f, widthScale = 1.00f, travelSpeed = 0.056f
        )
    )

    private val SCHEMES = mapOf(
        VisualizerCustomization.PRESET_VIOLET to PaletteScheme(
            primary = 0xFF5546F2.toInt(), secondary = 0xFFF04FE0.toInt(),
            highlight = 0xFFFF8AE6.toInt(), ring = 0xFF48D7FF.toInt(),
            control = 0xFFFFC57A.toInt(), background = 0xFF080B22.toInt(),
            backgroundDeep = 0xFF03040D.toInt(), warmAngleDegrees = -118f
        ),
        VisualizerCustomization.PRESET_MAGENTA to PaletteScheme(
            primary = 0xFF2E7BFF.toInt(), secondary = 0xFFFF3FA4.toInt(),
            highlight = 0xFFFF7CC8.toInt(), ring = 0xFF53C8FF.toInt(),
            control = 0xFFFF8BB8.toInt(), background = 0xFF090B24.toInt(),
            backgroundDeep = 0xFF03040E.toInt(), warmAngleDegrees = -104f
        ),
        VisualizerCustomization.PRESET_GOLD to PaletteScheme(
            primary = 0xFFB8894D.toInt(), secondary = 0xFFFFD28B.toInt(),
            highlight = 0xFFFFE4A8.toInt(), ring = 0xFFF7D79E.toInt(),
            control = 0xFFF4C77E.toInt(), background = 0xFF0B0D1C.toInt(),
            backgroundDeep = 0xFF04050B.toInt(), warmAngleDegrees = -126f
        ),
        VisualizerCustomization.PRESET_TEAL to PaletteScheme(
            primary = 0xFF1DA9A0.toInt(), secondary = 0xFF70EBD1.toInt(),
            highlight = 0xFF9CFFE8.toInt(), ring = 0xFF5BE6E0.toInt(),
            control = 0xFF79F0DA.toInt(), background = 0xFF06141C.toInt(),
            backgroundDeep = 0xFF02080D.toInt(), warmAngleDegrees = -111f
        ),
        VisualizerCustomization.PRESET_AMBER to PaletteScheme(
            primary = 0xFFD45A28.toInt(), secondary = 0xFFFFA24F.toInt(),
            highlight = 0xFFFFCC85.toInt(), ring = 0xFFFFB565.toInt(),
            control = 0xFFFFC46B.toInt(), background = 0xFF160B0C.toInt(),
            backgroundDeep = 0xFF080304.toInt(), warmAngleDegrees = -129f
        ),
        VisualizerCustomization.PRESET_ROSE to PaletteScheme(
            primary = 0xFF9D53EB.toInt(), secondary = 0xFFFF6FAE.toInt(),
            highlight = 0xFFFF9AD8.toInt(), ring = 0xFFE789FF.toInt(),
            control = 0xFFFF8BB8.toInt(), background = 0xFF110A22.toInt(),
            backgroundDeep = 0xFF06030E.toInt(), warmAngleDegrees = -114f
        ),
        VisualizerCustomization.PRESET_EMERALD to PaletteScheme(
            primary = 0xFF149E77.toInt(), secondary = 0xFF67E0A0.toInt(),
            highlight = 0xFFA9FFD3.toInt(), ring = 0xFF7BF4C0.toInt(),
            control = 0xFF8AF0B8.toInt(), background = 0xFF061512.toInt(),
            backgroundDeep = 0xFF020806.toInt(), warmAngleDegrees = -108f
        ),
        VisualizerCustomization.PRESET_ICE to PaletteScheme(
            primary = 0xFF2D8FFF.toInt(), secondary = 0xFF5FE4FF.toInt(),
            highlight = 0xFFC9F5FF.toInt(), ring = 0xFF79DBFF.toInt(),
            control = 0xFFA0E8FF.toInt(), background = 0xFF071226.toInt(),
            backgroundDeep = 0xFF030710.toInt(), warmAngleDegrees = -99f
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
        val rayCount = (MIN_BAR_COUNT + stableUnit(seed, 0, 20) * (MAX_BAR_COUNT - MIN_BAR_COUNT + 1))
            .toInt()
            .coerceIn(MIN_BAR_COUNT, MAX_BAR_COUNT)
        val crestInterval = 4 + (stableUnit(seed, 0, 16) * 3f).toInt().coerceIn(0, 2)
        val crestOffset = (stableUnit(seed, 0, 17) * crestInterval).toInt()
            .coerceIn(0, crestInterval - 1)
        val scheme = SCHEMES.getValue(fallbackPreset(type, seed))

        return VisualizerProfile(
            seed = seed,
            songType = type,
            amplitude = (motion.amplitude * (0.92f + stableUnit(seed, 0, 1) * 0.16f))
                .coerceIn(0.70f, 1.12f),
            speedMultiplier = (motion.speed * (0.88f + stableUnit(seed, 0, 2) * 0.24f))
                .coerceIn(0.44f, 1.60f),
            mainRayCount = rayCount,
            phaseOffsetRadians = stableUnit(seed, 0, 3) * TWO_PI,
            patternOffsetRadians = stableUnit(seed, 0, 4) * TWO_PI,
            warmAngleDegrees = scheme.warmAngleDegrees +
                (stableUnit(seed, 0, 5) - 0.5f) * 20f,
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

    /** The clockwise angular position of the primary travelling energy lobe, in radians. */
    fun travelAngleRadians(profile: VisualizerProfile, elapsedSeconds: Float): Float {
        val motion = motionFor(profile.songType)
        val time = elapsedSeconds.coerceAtLeast(0f) * profile.speedMultiplier
        return (profile.patternOffsetRadians * 0.37f + TWO_PI * time * motion.travelSpeed)
            .mod(TWO_PI)
    }

    /**
     * Computes one radial bar for the current frame. Spectrum time is supplied separately from
     * vinyl rotation by the caller, so pausing freezes the bars while the platter can ease down.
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
        val theta = normalizedIndex.toFloat() / count
        val angle = profile.patternOffsetRadians + spacing * normalizedIndex
        val time = elapsedSeconds.coerceAtLeast(0f) * profile.speedMultiplier
        val movement = intensity.coerceIn(0f, 1f) * profile.amplitude
        val pattern = waveform(profile, theta, time)
        val coherence = (
            0.50f +
                0.29f * sin(theta * TWO_PI * 3f + profile.phaseOffsetRadians) +
                0.19f * sin(theta * TWO_PI * 7f + profile.seed * 0.017f)
            ).coerceIn(0f, 1f)
        val dna = stableUnit(profile.seed, normalizedIndex, 5)
        val shape = (0.50f * pattern + 0.31f * coherence + 0.19f * dna).coerceIn(0f, 1f)
        val sculpted = (0.08f + 0.92f * shape).pow(1.50f).coerceIn(0f, 1f)

        val audio = frequencyAudio(audioBands, theta)
            ?.let { sqrt(it) }
            ?: 0f
        val audioBoost = if (isPlaying) audio * movement * motion.reactiveGain else 0f
        val beam = travellingBeam(profile, time, theta) *
            (0.65f + 0.35f * intensity.coerceIn(0f, 1f))
        val playingScale = if (isPlaying) 1f else 0.78f

        val startJitter = (stableUnit(profile.seed, normalizedIndex, 21) - 0.5f) *
            2f * BAR_START_JITTER
        val start = (SPECTRUM_START_FRACTION + startJitter)
            .coerceIn(SPECTRUM_START_FRACTION - BAR_START_JITTER, SPECTRUM_START_FRACTION + BAR_START_JITTER)
        val available = (BAR_END_LIMIT_FRACTION - start).coerceAtLeast(BAR_MIN_LENGTH_FRACTION)

        val span = motion.maxLength - motion.minLength
        var length = motion.minLength +
            span * sculpted * profile.amplitude +
            span * audioBoost * motion.audioWeight * 0.72f +
            span * beam * profile.amplitude * 0.20f
        if (isAccentRay(profile, normalizedIndex)) {
            length += span * 0.035f
        }
        length = (length * playingScale)
            .coerceIn(BAR_MIN_LENGTH_FRACTION, minOf(BAR_MAX_LENGTH_FRACTION, available))

        val energy = (
            0.20f +
                0.42f * sculpted +
                0.26f * beam +
                0.32f * audioBoost
            ).coerceIn(0f, 1f)
        val widthMultiplier = (
            0.82f +
                0.22f * energy +
                if (isAccentRay(profile, normalizedIndex)) 0.035f else 0f
            ) * motion.widthScale

        return VisualizerRay(
            angleRadians = angle.toDouble(),
            startFraction = start,
            lengthFraction = length,
            energy = energy,
            widthMultiplier = widthMultiplier,
            tiltRadians = 0f,
            sparkGapFraction = 0f,
            sparkLengthFraction = 0f
        )
    }

    /** Default palette (no artwork). Kept as the convenient API used by older callers. */
    fun palette(
        profile: VisualizerProfile,
        artworkColor: Int? = null,
        artworkInfluence: Float = 1f
    ): VisualizerPalette = paletteFromArtwork(
        profile = profile,
        artworkColors = artworkColor
            ?.takeIf { (it ushr 24) != 0 }
            ?.let { ArtworkColors(primary = it) },
        customization = VisualizerCustomization(),
        artworkInfluence = artworkInfluence
    )

    /**
     * Resolves the final palette from the song profile, extracted artwork swatches and user
     * overrides. [PRESET_AUTO] keeps the per-song artwork identity; named presets intentionally
     * pin the palette; [PRESET_CUSTOM] layers the chosen channels over the song-aware result.
     */
    fun paletteFromArtwork(
        profile: VisualizerProfile,
        artworkColors: ArtworkColors? = null,
        customization: VisualizerCustomization = VisualizerCustomization(),
        artworkInfluence: Float = 1f
    ): VisualizerPalette {
        val safeCustomization = customization.sanitized()
        val auto = autoPalette(profile, artworkColors, artworkInfluence)
        return when (safeCustomization.preset) {
            VisualizerCustomization.PRESET_AUTO -> auto
            VisualizerCustomization.PRESET_CUSTOM -> applyCustomization(auto, safeCustomization)
            VisualizerCustomization.PRESET_MANUAL_HUE ->
                manualHuePalette(safeCustomization.manualHueDegrees)
            else -> presetPalette(safeCustomization.preset, profile) ?: auto
        }
    }

    /** A named palette, independent of artwork. Returns null for auto/custom/unknown ids. */
    fun presetPalette(
        presetId: String,
        profile: VisualizerProfile? = null
    ): VisualizerPalette? {
        val scheme = SCHEMES[presetId] ?: return null
        return schemeToPalette(
            scheme = scheme,
            warmAngleDegrees = profile?.warmAngleDegrees ?: scheme.warmAngleDegrees
        )
    }

    /** The base palette the custom editor starts from when a channel has not been overridden. */
    fun defaultPalette(): VisualizerPalette = schemeToPalette(
        SCHEMES.getValue(VisualizerCustomization.PRESET_VIOLET),
        SCHEMES.getValue(VisualizerCustomization.PRESET_VIOLET).warmAngleDegrees
    )

    /**
     * The visualizer colour system derived from one user-selected hue. Only the animated
     * elements change: the background treatment, cream text, vinyl, artwork and hardware keep
     * their existing values. The result is independent of track artwork and of the song profile,
     * so a manual colour never changes when the next song starts.
     */
    fun manualHuePalette(hueDegrees: Float): VisualizerPalette {
        val base = defaultPalette()
        val hue = wrapHueDegrees(hueDegrees)
        return base.copy(
            primary = hsvToArgb(hue, 0.82f, 0.95f, 255),
            secondary = hsvToArgb(hue + 34f, 0.78f, 0.90f, 255),
            highlight = hsvToArgb(hue - 18f, 0.40f, 0.99f, 255),
            ring = hsvToArgb(hue + 12f, 0.58f, 0.92f, 255),
            control = hsvToArgb(hue, 0.68f, 0.98f, 255)
        )
    }

    /** Opaque ARGB for a point on the selectable hue spectrum. */
    fun manualHueColor(
        hueDegrees: Float,
        saturation: Float = 0.82f,
        value: Float = 0.95f
    ): Int = hsvToArgb(wrapHueDegrees(hueDegrees), saturation, value, 255)

    /**
     * Palette used by the settings studio for swatches and custom-channel defaults. For AUTO the
     * actual widget still follows the current song; this preview simply uses the violet baseline.
     */
    fun previewPalette(customization: VisualizerCustomization): VisualizerPalette {
        val safe = customization.sanitized()
        return when (safe.preset) {
            VisualizerCustomization.PRESET_AUTO -> defaultPalette()
            VisualizerCustomization.PRESET_CUSTOM -> applyCustomization(defaultPalette(), safe)
            VisualizerCustomization.PRESET_MANUAL_HUE ->
                manualHuePalette(safe.manualHueDegrees)
            else -> presetPalette(safe.preset) ?: defaultPalette()
        }
    }

    fun interpolatePalette(
        from: VisualizerPalette,
        to: VisualizerPalette,
        progress: Float
    ): VisualizerPalette {
        val amount = progress.coerceIn(0f, 1f)
        return VisualizerPalette(
            primary = blendArgb(from.primary, to.primary, amount),
            secondary = blendArgb(from.secondary, to.secondary, amount),
            highlight = blendArgb(from.highlight, to.highlight, amount),
            ring = blendArgb(from.ring, to.ring, amount),
            control = blendArgb(from.control, to.control, amount),
            background = blendArgb(from.background, to.background, amount),
            backgroundDeep = blendArgb(from.backgroundDeep, to.backgroundDeep, amount),
            text = blendArgb(from.text, to.text, amount),
            ink = blendArgb(from.ink, to.ink, amount),
            warmAngleDegrees = from.warmAngleDegrees +
                shortestDegrees(to.warmAngleDegrees, from.warmAngleDegrees) * amount
        )
    }

    /** Samples the spectrum gradient. The highlight sits at the focus angle; primary opposite. */
    fun colorForAngle(palette: VisualizerPalette, angleRadians: Double): Int {
        val angleDegrees = Math.toDegrees(angleRadians).toFloat()
        val delta = shortestDegrees(angleDegrees, palette.warmAngleDegrees)
        val focusWeight = (0.5f + 0.5f * cos(delta * DEGREES_TO_RADIANS)).coerceIn(0f, 1f)
        return if (focusWeight >= 0.5f) {
            blendArgb(palette.secondary, palette.highlight, smoothStep((focusWeight - 0.5f) * 2f))
        } else {
            blendArgb(palette.primary, palette.secondary, smoothStep(focusWeight * 2f))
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
        val hueDrift = sin(elapsedSeconds.coerceAtLeast(0f) * TWO_PI / 48f) * 8f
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

    private fun autoPalette(
        profile: VisualizerProfile,
        artworkColors: ArtworkColors?,
        artworkInfluence: Float
    ): VisualizerPalette {
        val base = schemeToPalette(
            SCHEMES.getValue(fallbackPreset(profile.songType, profile.seed)),
            profile.warmAngleDegrees
        )
        val strength = artworkInfluence.coerceIn(0f, 1f)
        if (artworkColors == null || strength <= 0f) return base

        val primaryTone = artworkTone(artworkColors.primary, 0.56f, 0.86f)
        if (primaryTone == null) return base
        val secondaryTone = artworkColors.secondary
            ?.let { artworkTone(it, 0.54f, 0.84f) }
            ?: rotateTone(primaryTone, 36f, 0.62f, 0.83f)
        val highlightTone = artworkColors.accent
            ?.let { artworkTone(it, 0.38f, 0.92f) }
            ?: rotateTone(primaryTone, 158f, 0.42f, 0.95f)
        val artworkBackground = artworkColors.background
            ?.let { artworkBackgroundTone(it) }

        val primary = blendArgb(base.primary, primaryTone, 0.78f * strength)
        val secondary = blendArgb(base.secondary, secondaryTone, 0.72f * strength)
        val highlight = blendArgb(base.highlight, highlightTone, 0.62f * strength)
        val ring = blendArgb(
            base.ring,
            rotateTone(primaryTone, 168f, 0.55f, 0.92f),
            0.55f * strength
        )
        val control = blendArgb(
            base.control,
            blendArgb(secondaryTone, highlightTone, 0.36f),
            0.55f * strength
        )
        val background = blendArgb(
            base.background,
            artworkBackground ?: backgroundTone(primaryTone, deep = false),
            0.65f * strength
        )
        val backgroundDeep = blendArgb(
            base.backgroundDeep,
            artworkBackground?.let { darkenTone(it, 0.62f) }
                ?: backgroundTone(primaryTone, deep = true),
            0.65f * strength
        )
        return VisualizerPalette(
            primary = primary,
            secondary = secondary,
            highlight = highlight,
            ring = ring,
            control = control,
            background = background,
            backgroundDeep = backgroundDeep,
            text = base.text,
            ink = base.ink,
            warmAngleDegrees = base.warmAngleDegrees
        )
    }

    private fun applyCustomization(
        base: VisualizerPalette,
        customization: VisualizerCustomization
    ): VisualizerPalette {
        val background = customization.background ?: base.background
        val backgroundDeep = customization.background?.let { darkenTone(it, 0.62f) }
            ?: base.backgroundDeep
        val text = customization.text ?: run {
            if (luminance(background) > 0.55f) 0xFF171421.toInt() else base.text
        }
        return VisualizerPalette(
            primary = customization.primary ?: base.primary,
            secondary = customization.secondary ?: base.secondary,
            highlight = customization.highlight ?: base.highlight,
            ring = customization.ring ?: base.ring,
            control = customization.control ?: base.control,
            background = background,
            backgroundDeep = backgroundDeep,
            text = text,
            ink = text,
            warmAngleDegrees = base.warmAngleDegrees
        )
    }

    private fun schemeToPalette(scheme: PaletteScheme, warmAngleDegrees: Float): VisualizerPalette =
        VisualizerPalette(
            primary = scheme.primary,
            secondary = scheme.secondary,
            highlight = scheme.highlight,
            ring = scheme.ring,
            control = scheme.control,
            background = scheme.background,
            backgroundDeep = scheme.backgroundDeep,
            text = CREAM_TEXT,
            ink = CREAM_TEXT,
            warmAngleDegrees = warmAngleDegrees
        )

    private fun fallbackPreset(type: VisualizerSongType, seed: Int): String {
        val options = when (type) {
            VisualizerSongType.SERENE -> listOf(
                VisualizerCustomization.PRESET_TEAL,
                VisualizerCustomization.PRESET_EMERALD
            )
            VisualizerSongType.PULSE -> listOf(
                VisualizerCustomization.PRESET_VIOLET,
                VisualizerCustomization.PRESET_MAGENTA,
                VisualizerCustomization.PRESET_ICE
            )
            VisualizerSongType.STORM -> listOf(
                VisualizerCustomization.PRESET_AMBER,
                VisualizerCustomization.PRESET_ROSE
            )
            VisualizerSongType.BOUNCE -> listOf(
                VisualizerCustomization.PRESET_MAGENTA,
                VisualizerCustomization.PRESET_AMBER
            )
            VisualizerSongType.GROOVE -> listOf(
                VisualizerCustomization.PRESET_ROSE,
                VisualizerCustomization.PRESET_GOLD
            )
            VisualizerSongType.CINEMATIC -> listOf(
                VisualizerCustomization.PRESET_GOLD,
                VisualizerCustomization.PRESET_ICE
            )
            VisualizerSongType.SIGNATURE -> SCHEMES.keys.toList()
        }
        return options[(stableUnit(seed, 0, 71) * options.size).toInt().coerceIn(0, options.size - 1)]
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

    private fun motionFor(type: VisualizerSongType): TypeMotion = TYPE_MOTION.getValue(type)

    private fun waveform(profile: VisualizerProfile, theta: Float, time: Float): Float {
        val phase = profile.phaseOffsetRadians
        return when (profile.songType) {
            VisualizerSongType.SERENE -> {
                val tide = sine01(theta - time * 0.050f + phase)
                val ripple = sine01(theta * 2f + time * 0.038f + phase * 1.9f)
                val focus = 0.5f + 0.5f * cos(TWO_PI * (theta - phase / TWO_PI - time * 0.018f))
                (tide * 0.48f + ripple * 0.28f + focus * 0.24f).coerceIn(0f, 1f)
            }
            VisualizerSongType.PULSE -> {
                val pulse = sine01(theta * 2f - time * 0.135f + phase).pow(0.85f)
                val counter = sine01(theta * 3f + time * 0.072f + phase * 1.4f)
                (pulse * 0.68f + counter * 0.32f).coerceIn(0f, 1f)
            }
            VisualizerSongType.STORM -> {
                val drive = sine01(theta * 3f - time * 0.160f + phase).pow(0.78f)
                val jag = abs(sin(PI.toFloat() * (theta * 7f + time * 0.10f) + phase))
                (drive * 0.66f + jag * 0.34f).coerceIn(0f, 1f)
            }
            VisualizerSongType.BOUNCE -> {
                val wave = sine01(theta - time * 0.090f + phase)
                val syncopation = abs(sin(PI.toFloat() * (theta * 4f + time * 0.12f) + phase * 0.8f)).pow(0.9f)
                val kick = (0.5f + 0.5f * cos(TWO_PI * time * 0.28f + phase)).pow(1.7f)
                (wave * 0.40f + syncopation * 0.34f + kick * 0.26f).coerceIn(0f, 1f)
            }
            VisualizerSongType.GROOVE -> {
                val sway = sine01(theta * 2f - time * 0.105f + phase)
                val echo = sine01(theta + time * 0.076f + phase * 1.4f)
                (sway * 0.70f + echo * 0.30f).coerceIn(0f, 1f)
            }
            VisualizerSongType.CINEMATIC -> {
                val focusAngle = phase + TWO_PI * time * 0.025f
                val angle = TWO_PI * theta
                val delta = wrapRadians(angle - focusAngle)
                val bloom = exp(-((delta / 0.42f) * (delta / 0.42f))).toFloat()
                val secondDelta = wrapRadians(delta - TWO_PI * 0.41f)
                val secondBloom = exp(-((secondDelta / 0.34f) * (secondDelta / 0.34f))).toFloat()
                val roll = sine01(theta * 2f + time * 0.055f + phase * 0.6f)
                (0.20f + bloom * 0.50f + secondBloom * 0.22f + roll * 0.18f).coerceIn(0f, 1f)
            }
            VisualizerSongType.SIGNATURE -> {
                val broad = sine01(theta - time * 0.115f + phase)
                val shimmer = sine01(theta * 3f - time * 0.165f + phase * 1.7f)
                val swell = sine01(theta * 2f + time * 0.072f + phase * 0.4f)
                (broad * 0.50f + shimmer * 0.28f + swell * 0.22f).coerceIn(0f, 1f)
            }
        }
    }

    private fun travellingBeam(profile: VisualizerProfile, time: Float, theta: Float): Float {
        val motion = motionFor(profile.songType)
        val travelAngle = profile.patternOffsetRadians * 0.37f + TWO_PI * time * motion.travelSpeed
        val angle = theta * TWO_PI
        val delta = wrapRadians(angle - travelAngle)
        val main = exp(-((delta / 0.34f) * (delta / 0.34f))).toFloat()
        val secondDelta = wrapRadians(delta - 2.55f)
        val secondary = exp(-((secondDelta / 0.20f) * (secondDelta / 0.20f))).toFloat() * 0.24f
        return (main + secondary).coerceIn(0f, 1f)
    }

    /** Symmetric low→high frequency mapping: bass at the right seam, treble at the left. */
    private fun frequencyAudio(audioBands: FloatArray?, theta: Float): Float? {
        val bands = audioBands?.takeIf { it.isNotEmpty() } ?: return null
        val frequencyPosition = 0.5f - 0.5f * cos(theta * TWO_PI)
        val bandIndex = (frequencyPosition * bands.size).toInt().coerceIn(0, bands.size - 1)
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

    /** Lifts a usable artwork swatch into a luminous but not washed-out accent. */
    private fun artworkTone(
        color: Int,
        minimumSaturation: Float,
        maximumSaturation: Float
    ): Int? {
        if ((color ushr 24) == 0) return null
        val hsv = rgbToHsv(color)
        if (hsv[1] < 0.10f || hsv[2] < 0.07f) return null
        val saturation = hsv[1].coerceIn(minimumSaturation, maximumSaturation)
        val value = hsv[2].coerceIn(0.72f, 0.96f)
        return hsvToArgb(hsv[0], saturation, value, 255)
    }

    private fun artworkBackgroundTone(color: Int): Int? {
        if ((color ushr 24) == 0) return null
        val hsv = rgbToHsv(color)
        if (hsv[1] < 0.06f || hsv[2] < 0.03f) return null
        return hsvToArgb(
            hue = hsv[0],
            saturation = hsv[1].coerceIn(0.24f, 0.56f),
            value = hsv[2].coerceIn(0.055f, 0.13f),
            alpha = 255
        )
    }

    private fun rotateTone(
        color: Int,
        degrees: Float,
        saturation: Float,
        value: Float
    ): Int {
        val hsv = rgbToHsv(color)
        return hsvToArgb(hsv[0] + degrees, saturation, value, 255)
    }

    private fun backgroundTone(color: Int, deep: Boolean): Int {
        val hsv = rgbToHsv(color)
        return if (deep) {
            hsvToArgb(hsv[0], 0.48f, 0.045f, 255)
        } else {
            hsvToArgb(hsv[0], 0.42f, 0.085f, 255)
        }
    }

    private fun darkenTone(color: Int, factor: Float): Int {
        val hsv = rgbToHsv(color)
        return hsvToArgb(hsv[0], hsv[1].coerceAtLeast(0.20f), hsv[2] * factor, 255)
    }

    private fun luminance(color: Int): Float {
        val r = ((color ushr 16) and 0xFF) / 255f
        val g = ((color ushr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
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

    private const val CREAM_TEXT = 0xFFF7EFE3.toInt()
}
