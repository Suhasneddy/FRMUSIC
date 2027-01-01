package com.unshoo.pixelmusic.ui.glancewidget

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.util.Log
import com.unshoo.pixelmusic.data.model.VisualizerCustomization
import com.unshoo.pixelmusic.data.model.WidgetVisualizerOptions
import com.unshoo.pixelmusic.data.visualizer.ArtworkColors
import com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngine
import com.unshoo.pixelmusic.data.visualizer.VisualizerPalette
import com.unshoo.pixelmusic.data.visualizer.VisualizerProfile
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Software renderer for the Signature Vinyl Turntable shown by the Glance home-screen widget.
 *
 * Every layer is laid out in a square bitmap using one radius, so the platter, spectrum, vinyl,
 * tonearm and rings can never stretch into an ellipse. The static background, platter and metal
 * hardware are separated from the rotating record and the spectrum so the visualizer can be
 * animated at the host's practical cadence without rotating or recasting the whole composition.
 */
object SignatureVinylRenderer {
    const val BITMAP_SIZE = 512
    const val DEFAULT_WIDGET_INTENSITY = 0.88f
    const val MIN_BITMAP_SIZE = 320
    const val MAX_BITMAP_SIZE = 576

    private const val WIDGET_ERROR_TAG = "FRMUSICWidgetError"
    private const val TWO_PI = (2.0 * Math.PI).toFloat()
    private const val DEG_TO_RAD = (Math.PI / 180.0).toFloat()

    fun render(
        profile: VisualizerProfile,
        isPlaying: Boolean,
        hasTrack: Boolean,
        elapsedSeconds: Float,
        spectrumElapsedSeconds: Float = elapsedSeconds,
        artworkBytes: ByteArray? = null,
        previousArtworkBytes: ByteArray? = null,
        artworkRotationDegrees: Float = 0f,
        audioBands: FloatArray? = null,
        previousProfile: VisualizerProfile? = null,
        transitionProgress: Float = 1f,
        artworkColors: ArtworkColors? = null,
        previousArtworkColors: ArtworkColors? = null,
        customization: VisualizerCustomization = VisualizerCustomization(),
        options: WidgetVisualizerOptions = WidgetVisualizerOptions(),
        artworkOverride: Bitmap? = null,
        bitmapSize: Int = BITMAP_SIZE,
        intensity: Float = DEFAULT_WIDGET_INTENSITY
    ): Bitmap {
        val size = bitmapSize.coerceIn(MIN_BITMAP_SIZE, MAX_BITMAP_SIZE)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val centre = size / 2f
        val radius = centre

        val rawMorph = previousProfile
            ?.takeIf { it != profile && transitionProgress < 1f }
            ?.let { transitionProgress.coerceIn(0f, 1f) }
        val morph = rawMorph?.let { it * it * (3f - 2f * it) } ?: 0f
        val targetPalette = MusicVisualizerEngine.paletteFromArtwork(
            profile = profile,
            artworkColors = artworkColors,
            customization = customization,
            artworkInfluence = if (options.artworkColorsEnabled) 1f else 0f
        )
        val previousPalette = previousProfile
            ?.takeIf { rawMorph != null }
            ?.let { previous ->
                MusicVisualizerEngine.paletteFromArtwork(
                    profile = previous,
                    artworkColors = previousArtworkColors,
                    customization = customization,
                    artworkInfluence = if (options.artworkColorsEnabled) 1f else 0f
                )
            }
        val palette = if (previousPalette != null) {
            MusicVisualizerEngine.interpolatePalette(previousPalette, targetPalette, morph)
        } else {
            targetPalette
        }
        val safeAngle = if (artworkRotationDegrees.isFinite()) artworkRotationDegrees else 0f
        val rotation = if (options.artworkRotationEnabled) safeAngle else 0f
        val spectrumTime = spectrumElapsedSeconds.coerceAtLeast(0f).takeIf { it.isFinite() } ?: 0f
        val audioActive = hasTrack && isPlaying && options.radialRaysEnabled &&
            !options.batterySavingMode
        val transportTime = elapsedSeconds.coerceAtLeast(0f).takeIf { it.isFinite() } ?: 0f

        val safeClip = Path().apply {
            addCircle(centre, centre, radius * MusicVisualizerEngine.SAFE_RADIUS_FRACTION, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(safeClip)

        drawBackground(canvas, centre, centre, radius, palette)
        drawGlassBoundary(canvas, centre, centre, radius, palette)
        drawAmbientAura(canvas, centre, centre, radius, palette)

        drawSpectrum(
            canvas = canvas,
            centre = centre,
            radius = radius,
            profile = profile,
            previousProfile = previousProfile?.takeIf { rawMorph != null },
            palette = palette,
            previousPalette = previousPalette,
            morph = morph,
            elapsedSeconds = spectrumTime,
            intensity = if (hasTrack) {
                options.movementIntensity.coerceIn(0.15f, 1f).let { it * intensity }
            } else {
                0.34f
            },
            audioBands = audioBands,
            isPlaying = audioActive,
            hasTrack = hasTrack
        )

        drawPlatter(canvas, centre, centre, radius, palette)
        val artwork = if (hasTrack) {
            artworkOverride ?: decodeArtwork(artworkBytes)
        } else {
            null
        }
        val previousArtwork = decodeArtwork(previousArtworkBytes)
        drawVinyl(
            canvas = canvas,
            cx = centre,
            cy = centre,
            radius = radius,
            palette = palette,
            artwork = artwork,
            previousArtwork = previousArtwork,
            rotationDegrees = rotation,
            transitionProgress = rawMorph ?: 1f
        )
        drawTonearm(canvas, centre, centre, radius, palette)
        drawDeckHardware(canvas, centre, centre, radius, palette)
        if (hasTrack) {
            drawInformationScrim(canvas, centre, centre, radius, palette)
        }
        drawOuterRing(canvas, centre, centre, radius, palette)

        canvas.restore()
        return bitmap
    }

    private fun drawBackground(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        palette: VisualizerPalette
    ) {
        val boundary = radius * MusicVisualizerEngine.OUTER_BOUNDARY_RADIUS_FRACTION
        val centreGlow = MusicVisualizerEngine.blendArgb(palette.background, palette.primary, 0.16f)
        val inner = MusicVisualizerEngine.blendArgb(palette.background, palette.primary, 0.09f)
        val edge = MusicVisualizerEngine.blendArgb(palette.backgroundDeep, palette.background, 0.34f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx,
                cy - radius * 0.12f,
                boundary,
                intArrayOf(centreGlow, inner, palette.background, edge),
                floatArrayOf(0f, 0.25f, 0.66f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, boundary, paint)

        // A soft, off-centre spill makes the navy disc feel lit rather than flat.
        val spill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx - radius * 0.18f,
                cy - radius * 0.24f,
                radius * 0.78f,
                intArrayOf(
                    palette.primary.withAlpha(46),
                    palette.secondary.withAlpha(18),
                    palette.background.withAlpha(0)
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, boundary, spill)
    }

    private fun drawGlassBoundary(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        palette: VisualizerPalette
    ) {
        val boundary = radius * MusicVisualizerEngine.OUTER_BOUNDARY_RADIUS_FRACTION
        val glass = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx,
                cy,
                boundary,
                intArrayOf(
                    0x00000000,
                    palette.background.withAlpha(0),
                    0xD9FFFFFF.toInt().withAlpha(12),
                    0xFFFFFFFF.toInt().withAlpha(29),
                    0xFFFFFFFF.toInt().withAlpha(5)
                ),
                floatArrayOf(0f, 0.78f, 0.895f, 0.975f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, boundary, glass)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.0018f
            color = 0xFFFFFFFF.toInt().withAlpha(46)
        }
        canvas.drawCircle(cx, cy, boundary * 0.998f, edge)
    }

    private fun drawAmbientAura(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        palette: VisualizerPalette
    ) {
        val colors = sweepColors(palette, 36) { color ->
            MusicVisualizerEngine.blendArgb(color, palette.ring, 0.28f)
        }
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.26f
            shader = SweepGradient(cx, cy, colors, sweepPositions(36))
            alpha = 32
            maskFilter = BlurMaskFilter(radius * 0.060f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawCircle(cx, cy, radius * 0.725f, glow)
    }

    private fun drawOuterRing(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        palette: VisualizerPalette
    ) {
        val steps = 48
        val colors = sweepColors(palette, steps) { color ->
            MusicVisualizerEngine.blendArgb(color, palette.ring, 0.56f).withAlpha(255)
        }
        val positions = sweepPositions(steps)
        val ringRadius = radius * MusicVisualizerEngine.RING_RADIUS_FRACTION
        val shader = SweepGradient(cx, cy, colors, positions)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.026f
            this.shader = shader
            alpha = 62
            maskFilter = BlurMaskFilter(radius * 0.014f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawCircle(cx, cy, ringRadius, glow)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * MusicVisualizerEngine.RING_STROKE_FRACTION
            this.shader = shader
            alpha = 232
        }
        canvas.drawCircle(cx, cy, ringRadius, ring)
        val filament = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.0018f
            this.shader = shader
            alpha = 92
        }
        canvas.drawCircle(cx, cy, ringRadius, filament)
    }

    private fun drawSpectrum(
        canvas: Canvas,
        centre: Float,
        radius: Float,
        profile: VisualizerProfile,
        previousProfile: VisualizerProfile?,
        palette: VisualizerPalette,
        previousPalette: VisualizerPalette?,
        morph: Float,
        elapsedSeconds: Float,
        intensity: Float,
        audioBands: FloatArray?,
        isPlaying: Boolean,
        hasTrack: Boolean
    ) {
        val spectrumClip = Path().apply {
            addCircle(
                centre,
                centre,
                radius * MusicVisualizerEngine.SPECTRUM_CLIP_RADIUS_FRACTION,
                Path.Direction.CW
            )
        }
        canvas.save()
        canvas.clipPath(spectrumClip)

        data class Bar(
            val startX: Float,
            val startY: Float,
            val endX: Float,
            val endY: Float,
            val width: Float,
            val energy: Float,
            val color: Int
        )

        val bars = ArrayList<Bar>(profile.mainRayCount)
        val profileCount = previousProfile?.mainRayCount ?: profile.mainRayCount
        for (index in 0 until profile.mainRayCount) {
            val targetRay = MusicVisualizerEngine.ray(
                profile = profile,
                index = index,
                count = profile.mainRayCount,
                elapsedSeconds = elapsedSeconds,
                intensity = intensity,
                audioBands = audioBands,
                isPlaying = isPlaying
            )
            val oldRay = previousProfile?.let { old ->
                val oldIndex = if (morph == 0f) {
                    index
                } else {
                    (index.toFloat() * old.mainRayCount / profile.mainRayCount)
                        .toInt()
                        .coerceIn(0, old.mainRayCount - 1)
                }
                MusicVisualizerEngine.ray(
                    profile = old,
                    index = oldIndex.coerceAtMost(profileCount - 1),
                    count = old.mainRayCount,
                    elapsedSeconds = elapsedSeconds,
                    intensity = intensity,
                    audioBands = audioBands,
                    isPlaying = isPlaying
                )
            }
            val ray = if (oldRay != null) {
                MusicVisualizerEngine.interpolateRay(oldRay, targetRay, morph)
            } else {
                targetRay
            }
            val baseColor = MusicVisualizerEngine.colorForAngle(palette, ray.angleRadians)
            val targetColor = MusicVisualizerEngine.blendArgb(
                baseColor,
                palette.highlight,
                (0.10f + 0.28f * ray.energy).coerceAtMost(0.36f)
            )
            val color = if (oldRay != null && previousPalette != null) {
                val oldIndex = (index.toFloat() * (previousProfile?.mainRayCount ?: 1) /
                    profile.mainRayCount).toInt().coerceIn(0, (previousProfile?.mainRayCount ?: 1) - 1)
                MusicVisualizerEngine.blendArgb(
                    MusicVisualizerEngine.colorForAngle(previousPalette, oldRay.angleRadians),
                    targetColor,
                    morph
                )
            } else {
                targetColor
            }
            val angle = ray.angleRadians.toFloat()
            val cosAngle = cos(angle)
            val sinAngle = sin(angle)
            val startRadius = radius * ray.startFraction
            val endRadius = min(
                radius * (ray.startFraction + ray.lengthFraction),
                radius * MusicVisualizerEngine.BAR_END_LIMIT_FRACTION
            )
            val width = radius * MusicVisualizerEngine.BAR_WIDTH_FRACTION * ray.widthMultiplier
            bars += Bar(
                startX = centre + startRadius * cosAngle,
                startY = centre + startRadius * sinAngle,
                endX = centre + endRadius * cosAngle,
                endY = centre + endRadius * sinAngle,
                width = width,
                energy = ray.energy,
                color = color
            )
        }

        val alphaScale = if (hasTrack) 1f else 0.62f
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            maskFilter = BlurMaskFilter(
                radius * MusicVisualizerEngine.BAR_GLOW_RADIUS_FRACTION,
                BlurMaskFilter.Blur.NORMAL
            )
        }
        bars.forEach { bar ->
            glowPaint.strokeWidth = bar.width * 1.75f
            glowPaint.color = bar.color.withAlpha(
                ((44 + 72 * bar.energy) * alphaScale).toInt().coerceIn(0, 255)
            )
            canvas.drawLine(bar.startX, bar.startY, bar.endX, bar.endY, glowPaint)
        }

        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        bars.forEach { bar ->
            bodyPaint.strokeWidth = bar.width
            bodyPaint.color = MusicVisualizerEngine.blendArgb(bar.color, 0xFFFFFFFF.toInt(), 0.07f)
                .withAlpha((232 * alphaScale).toInt().coerceIn(0, 255))
            canvas.drawLine(bar.startX, bar.startY, bar.endX, bar.endY, bodyPaint)
        }

        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        bars.forEach { bar ->
            if (bar.energy > 0.58f) {
                corePaint.strokeWidth = bar.width * 0.24f
                corePaint.color = MusicVisualizerEngine.blendArgb(
                    bar.color,
                    0xFFFFFFFF.toInt(),
                    0.34f
                ).withAlpha(((56 + 72 * bar.energy) * alphaScale).toInt().coerceIn(0, 255))
                canvas.drawLine(bar.startX, bar.startY, bar.endX, bar.endY, corePaint)
            }
        }
        canvas.restore()
    }

    private fun drawPlatter(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        palette: VisualizerPalette
    ) {
        val platterRadius = radius * MusicVisualizerEngine.PLATTER_RADIUS_FRACTION
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCC000000.toInt()
            maskFilter = BlurMaskFilter(radius * 0.022f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawCircle(cx, cy + radius * 0.010f, platterRadius * 1.02f, shadow)

        val base = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx,
                cy,
                platterRadius,
                intArrayOf(
                    MusicVisualizerEngine.blendArgb(palette.backgroundDeep, palette.primary, 0.24f),
                    MusicVisualizerEngine.blendArgb(palette.background, palette.primary, 0.34f),
                    MusicVisualizerEngine.blendArgb(palette.backgroundDeep, palette.primary, 0.22f),
                    palette.backgroundDeep
                ),
                floatArrayOf(0f, 0.66f, 0.90f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, platterRadius, base)

        val metalShader = SweepGradient(cx, cy, metalColors(palette.primary, 32), sweepPositions(32))
        val metallicEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.010f
            shader = metalShader
        }
        canvas.drawCircle(cx, cy, platterRadius * 0.996f, metallicEdge)

        val bevel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.003f
            color = palette.highlight.withAlpha(74)
        }
        canvas.drawCircle(cx, cy, platterRadius * 0.943f, bevel)

        val innerGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.022f
            shader = SweepGradient(
                cx,
                cy,
                sweepColors(palette, 36) { color ->
                    MusicVisualizerEngine.blendArgb(color, palette.ring, 0.32f)
                },
                sweepPositions(36)
            )
            alpha = 54
            maskFilter = BlurMaskFilter(radius * 0.012f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawCircle(cx, cy, platterRadius * 0.975f, innerGlow)
    }

    private fun drawVinyl(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        palette: VisualizerPalette,
        artwork: Bitmap?,
        previousArtwork: Bitmap?,
        rotationDegrees: Float,
        transitionProgress: Float
    ) {
        val vinylRadius = radius * MusicVisualizerEngine.VINYL_RADIUS_FRACTION
        val labelRingRadius = radius * MusicVisualizerEngine.LABEL_RING_RADIUS_FRACTION
        val artRadius = radius * MusicVisualizerEngine.ART_RADIUS_FRACTION
        val vinylClip = Path().apply {
            addCircle(cx, cy, vinylRadius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(vinylClip)

        val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx - vinylRadius * 0.18f,
                cy - vinylRadius * 0.24f,
                vinylRadius * 1.45f,
                intArrayOf(
                    MusicVisualizerEngine.blendArgb(0xFF202027.toInt(), palette.primary, 0.05f),
                    0xFF111116.toInt(),
                    0xFF09090C.toInt(),
                    0xFF030305.toInt(),
                    0xFF111119.toInt()
                ),
                floatArrayOf(0f, 0.38f, 0.72f, 0.94f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, vinylRadius, disc)

        // Fine vinyl sheen is directionally lit while the groove highlights rotate with the disc.
        val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cx - vinylRadius,
                cy - vinylRadius,
                cx + vinylRadius,
                cy + vinylRadius,
                intArrayOf(
                    0x00000000,
                    0x15FFFFFF,
                    0x03000000,
                    0x0EFFFFFF,
                    0x00000000
                ),
                floatArrayOf(0f, 0.28f, 0.54f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, vinylRadius, sheen)

        canvas.save()
        canvas.rotate(rotationDegrees, cx, cy)
        drawGrooves(canvas, cx, cy, radius, vinylRadius, labelRingRadius, palette)
        drawRotatingGrooveGlints(canvas, cx, cy, radius, palette)
        canvas.restore()

        drawStaticVinylGlints(canvas, cx, cy, radius, vinylRadius)

        val rimShader = SweepGradient(cx, cy, metalColors(palette.primary, 32), sweepPositions(32))
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.0075f
            shader = rimShader
        }
        canvas.drawCircle(cx, cy, vinylRadius - radius * 0.0025f, rim)
        val rimShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.020f
            color = 0xAA000000.toInt()
            maskFilter = BlurMaskFilter(radius * 0.010f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawCircle(cx, cy, labelRingRadius + radius * 0.010f, rimShadow)
        canvas.restore()

        // Label collar and clipping are deliberately separate from the record body.
        val collar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = SweepGradient(cx, cy, metalColors(palette.highlight, 24), sweepPositions(24))
        }
        canvas.drawCircle(cx, cy, labelRingRadius, collar)
        val collarEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.0026f
            color = palette.highlight.withAlpha(120)
        }
        canvas.drawCircle(cx, cy, labelRingRadius * 0.997f, collarEdge)

        val labelClip = Path().apply {
            addCircle(cx, cy, artRadius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(labelClip)
        val labelBase = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx,
                cy,
                artRadius,
                intArrayOf(
                    MusicVisualizerEngine.blendArgb(palette.primary, palette.background, 0.45f),
                    palette.background,
                    palette.backgroundDeep
                ),
                floatArrayOf(0f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, artRadius, labelBase)

        canvas.rotate(rotationDegrees, cx, cy)
        if (previousArtwork != null && transitionProgress < 1f) {
            drawCircularArtwork(
                canvas, cx, cy, artRadius, previousArtwork,
                alpha = ((1f - transitionProgress) * 255f).toInt().coerceIn(0, 255)
            )
        }
        if (artwork != null) {
            drawCircularArtwork(
                canvas,
                cx,
                cy,
                artRadius,
                artwork,
                alpha = if (previousArtwork != null && transitionProgress < 1f) {
                    (transitionProgress * 255f).toInt().coerceIn(0, 255)
                } else {
                    255
                }
            )
        } else if (previousArtwork == null || transitionProgress >= 1f) {
            drawPlaceholderLabel(canvas, cx, cy, artRadius, palette)
        }
        canvas.restore()

        val labelGloss = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cx - artRadius,
                cy - artRadius,
                cx + artRadius,
                cy + artRadius,
                intArrayOf(0x24FFFFFF, 0x00FFFFFF, 0x0DFFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.32f, 0.56f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, artRadius, labelGloss)
        val innerCollar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.0032f
            color = palette.backgroundDeep.withAlpha(210)
        }
        canvas.drawCircle(cx, cy, artRadius, innerCollar)

        val spindle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF07070B.toInt()
        }
        canvas.drawCircle(cx, cy, radius * 0.0105f, spindle)
        val spindleReflection = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xAAFFFFFF.toInt()
        }
        canvas.drawCircle(cx - radius * 0.0025f, cy - radius * 0.0030f, radius * 0.0028f, spindleReflection)
    }

    private fun drawGrooves(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        vinylRadius: Float,
        labelRadius: Float,
        palette: VisualizerPalette
    ) {
        val count = 42
        val startRadius = labelRadius + radius * 0.018f
        val endRadius = vinylRadius - radius * 0.013f
        val grooveBase = MusicVisualizerEngine.blendArgb(0xFFD8D8E2.toInt(), palette.primary, 0.12f)
        val groove = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        val grooveShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0x55000000
        }
        for (index in 0 until count) {
            val t = index.toFloat() / (count - 1).coerceAtLeast(1)
            val r = startRadius + (endRadius - startRadius) * sqrt(t)
            val variation = 0.5f + 0.5f * sin(index * 1.73f + 0.4f)
            val width = radius * (0.0010f + 0.0007f * variation)
            val alpha = (20 + 30 * variation).toInt()
            groove.strokeWidth = width
            groove.color = grooveBase.withAlpha(alpha)
            canvas.drawCircle(cx, cy, r, groove)
            if (index % 7 == 0) {
                grooveShadow.strokeWidth = width * 1.2f
                canvas.drawCircle(cx, cy, r + width * 1.4f, grooveShadow)
            }
        }
        val runout = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.0022f
            color = 0x66FFFFFF
        }
        canvas.drawCircle(cx, cy, labelRadius + radius * 0.009f, runout)
    }

    private fun drawRotatingGrooveGlints(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        palette: VisualizerPalette
    ) {
        val glintColor = MusicVisualizerEngine.blendArgb(
            palette.highlight,
            0xFFFFFFFF.toInt(),
            0.38f
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = glintColor.withAlpha(30)
        }
        paint.strokeWidth = radius * 0.024f
        drawArc(canvas, cx, cy, radius * 0.355f, -172f, 38f, paint)
        paint.strokeWidth = radius * 0.018f
        paint.color = glintColor.withAlpha(22)
        drawArc(canvas, cx, cy, radius * 0.412f, 24f, 28f, paint)
    }

    private fun drawStaticVinylGlints(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        vinylRadius: Float
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = 0x14FFFFFF
        }
        paint.strokeWidth = radius * 0.058f
        drawArc(canvas, cx, cy, vinylRadius * 0.76f, -164f, 48f, paint)
        paint.strokeWidth = radius * 0.034f
        paint.color = 0x10FFFFFF
        drawArc(canvas, cx, cy, vinylRadius * 0.82f, 18f, 32f, paint)
    }

    private fun drawArc(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        arcRadius: Float,
        startAngle: Float,
        sweepAngle: Float,
        paint: Paint
    ) {
        val rect = RectF(cx - arcRadius, cy - arcRadius, cx + arcRadius, cy + arcRadius)
        canvas.drawArc(rect, startAngle, sweepAngle, false, paint)
    }

    private fun drawCircularArtwork(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        artRadius: Float,
        artwork: Bitmap,
        alpha: Int
    ) {
        if (alpha <= 0 || artwork.width <= 0 || artwork.height <= 0) return
        val shader = BitmapShader(artwork, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = max(artRadius * 2f / artwork.width, artRadius * 2f / artwork.height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(
                cx - artwork.width * scale / 2f,
                cy - artwork.height * scale / 2f
            )
        }
        shader.setLocalMatrix(matrix)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = shader
            this.alpha = alpha.coerceIn(0, 255)
        }
        canvas.drawCircle(cx, cy, artRadius, paint)
    }

    private fun drawPlaceholderLabel(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        artRadius: Float,
        palette: VisualizerPalette
    ) {
        val noteColor = MusicVisualizerEngine.blendArgb(palette.text, palette.highlight, 0.38f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = noteColor.withAlpha(226)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textSize = artRadius * 0.62f
        }
        val metrics = paint.fontMetrics
        val baseline = cy - (metrics.ascent + metrics.descent) * 0.5f
        canvas.drawText("FM", cx, baseline, paint)

        val underline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = artRadius * 0.035f
            color = palette.highlight.withAlpha(150)
        }
        canvas.drawLine(
            cx - artRadius * 0.30f,
            cy + artRadius * 0.35f,
            cx + artRadius * 0.30f,
            cy + artRadius * 0.35f,
            underline
        )
        val innerRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = artRadius * 0.022f
            color = palette.ring.withAlpha(88)
        }
        canvas.drawCircle(cx, cy, artRadius * 0.78f, innerRing)
    }

    private fun drawTonearm(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        palette: VisualizerPalette
    ) {
        val pivot = Pt(cx + radius * 0.315f, cy - radius * 0.255f)
        val elbowA = Pt(cx + radius * 0.283f, cy - radius * 0.125f)
        val elbowB = Pt(cx + radius * 0.255f, cy + radius * 0.070f)
        val head = Pt(cx + radius * 0.108f, cy + radius * 0.262f)
        val end = Pt(cx + radius * 0.088f, cy + radius * 0.300f)
        val arm = Path().apply {
            moveTo(pivot.x, pivot.y)
            cubicTo(
                elbowA.x, elbowA.y,
                elbowB.x + radius * 0.035f, elbowB.y,
                elbowB.x, elbowB.y
            )
            cubicTo(
                elbowB.x - radius * 0.035f, elbowB.y + radius * 0.072f,
                head.x - radius * 0.015f, head.y - radius * 0.028f,
                end.x, end.y
            )
        }

        // Soft shadow under the hardware, restricted to the deck.
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = radius * 0.023f
            color = 0x99000000.toInt()
            maskFilter = BlurMaskFilter(radius * 0.010f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.save()
        canvas.translate(radius * 0.005f, radius * 0.007f)
        canvas.drawPath(arm, shadow)
        canvas.restore()

        val darkTube = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = radius * 0.026f
            color = 0xFF11121A.toInt()
        }
        canvas.drawPath(arm, darkTube)

        val metalTube = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = radius * 0.018f
            shader = LinearGradient(
                pivot.x - radius * 0.03f,
                pivot.y - radius * 0.02f,
                end.x,
                end.y,
                intArrayOf(
                    0xFF343544.toInt(),
                    0xFFD4D3DC.toInt(),
                    0xFF7E7D8C.toInt(),
                    0xFFE5E1D8.toInt(),
                    0xFF5D5A65.toInt()
                ),
                floatArrayOf(0f, 0.28f, 0.55f, 0.80f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(arm, metalTube)

        val highlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = radius * 0.0045f
            color = 0xCCFFFFFF.toInt()
        }
        canvas.save()
        canvas.translate(-radius * 0.003f, -radius * 0.004f)
        canvas.drawPath(arm, highlight)
        canvas.restore()

        // Pivot mounting well and bearing.
        val mount = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                pivot.x - radius * 0.015f,
                pivot.y - radius * 0.016f,
                radius * 0.058f,
                intArrayOf(0xFFCAC8D3.toInt(), 0xFF626172.toInt(), 0xFF191923.toInt()),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(pivot.x, pivot.y, radius * 0.052f, mount)
        val mountRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.006f
            color = 0xFF0C0C12.toInt()
        }
        canvas.drawCircle(pivot.x, pivot.y, radius * 0.052f, mountRing)
        val bearing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                pivot.x - radius * 0.008f,
                pivot.y - radius * 0.010f,
                radius * 0.031f,
                intArrayOf(0xFFEDE8DD.toInt(), 0xFF9F9CAA.toInt(), 0xFF34333F.toInt()),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(pivot.x, pivot.y, radius * 0.030f, bearing)
        val pivotPin = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF111118.toInt()
        }
        canvas.drawCircle(pivot.x, pivot.y, radius * 0.011f, pivotPin)
        val pinHighlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xBBFFFFFF.toInt()
        }
        canvas.drawCircle(
            pivot.x - radius * 0.004f,
            pivot.y - radius * 0.004f,
            radius * 0.0038f,
            pinHighlight
        )

        // Counterweight sits behind the pivot, toward the outside of the deck.
        val weight = Pt(pivot.x + radius * 0.035f, pivot.y - radius * 0.028f)
        val weightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                weight.x - radius * 0.010f,
                weight.y - radius * 0.012f,
                radius * 0.040f,
                intArrayOf(0xFFD2D0D9.toInt(), 0xFF797888.toInt(), 0xFF20202A.toInt()),
                floatArrayOf(0f, 0.54f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(weight.x, weight.y, radius * 0.038f, weightPaint)
        val weightRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.004f
            color = 0xFF161620.toInt()
        }
        canvas.drawCircle(weight.x, weight.y, radius * 0.031f, weightRing)

        // Headshell and stylus. It ends outside the label so album artwork is never covered.
        val directionX = end.x - head.x
        val directionY = end.y - head.y
        val directionLength = sqrt(directionX * directionX + directionY * directionY)
            .coerceAtLeast(0.0001f)
        val angleDegrees = Math.toDegrees(
            kotlin.math.atan2(directionY.toDouble(), directionX.toDouble())
        ).toFloat()

        canvas.save()
        canvas.rotate(angleDegrees, end.x, end.y)
        val headshell = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                end.x - radius * 0.065f,
                end.y - radius * 0.020f,
                end.x + radius * 0.025f,
                end.y + radius * 0.020f,
                intArrayOf(
                    0xFF4C4A57.toInt(),
                    0xFFD8D1C5.toInt(),
                    0xFF8B8791.toInt(),
                    0xFF393640.toInt()
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        val headRect = RectF(
            end.x - radius * 0.070f,
            end.y - radius * 0.019f,
            end.x + radius * 0.028f,
            end.y + radius * 0.019f
        )
        canvas.drawRoundRect(headRect, radius * 0.016f, radius * 0.016f, headshell)
        val headEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.0035f
            color = palette.backgroundDeep.withAlpha(190)
        }
        canvas.drawRoundRect(headRect, radius * 0.016f, radius * 0.016f, headEdge)
        val screw = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1B1A22.toInt()
        }
        canvas.drawCircle(end.x - radius * 0.050f, end.y, radius * 0.0055f, screw)
        canvas.drawCircle(end.x - radius * 0.006f, end.y, radius * 0.0045f, screw)
        val stylus = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = radius * 0.004f
            color = 0xFFEAE6DF.toInt()
        }
        canvas.drawLine(
            end.x + radius * 0.024f,
            end.y + radius * 0.004f,
            end.x + radius * 0.034f,
            end.y + radius * 0.017f,
            stylus
        )
        val needle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFB5B3C4.toInt()
        }
        canvas.drawCircle(
            end.x + radius * 0.035f,
            end.y + radius * 0.019f,
            radius * 0.0045f,
            needle
        )
        canvas.restore()
    }

    private fun drawDeckHardware(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        palette: VisualizerPalette
    ) {
        val screwAngles = floatArrayOf(-128f, 162f, 47f)
        screwAngles.forEachIndexed { index, angleDegrees ->
            val angle = angleDegrees * DEG_TO_RAD
            val r = radius * if (index == 0) 0.500f else 0.505f
            val x = cx + r * cos(angle)
            val y = cy + r * sin(angle)
            val screwPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    x - radius * 0.005f,
                    y - radius * 0.005f,
                    radius * 0.017f,
                    intArrayOf(0xFFE3E0DA.toInt(), 0xFF888593.toInt(), 0xFF24232D.toInt()),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(x, y, radius * 0.0145f, screwPaint)
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = radius * 0.0022f
                color = 0xFF111119.toInt()
            }
            canvas.drawCircle(x, y, radius * 0.0145f, ringPaint)
            val slot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = radius * 0.0025f
                strokeCap = Paint.Cap.ROUND
                color = 0xFF262630.toInt()
            }
            val slotAngle = angle + 0.65f
            canvas.drawLine(
                x - cos(slotAngle) * radius * 0.006f,
                y - sin(slotAngle) * radius * 0.006f,
                x + cos(slotAngle) * radius * 0.006f,
                y + sin(slotAngle) * radius * 0.006f,
                slot
            )
        }
        val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = radius * 0.0035f
            color = palette.highlight.withAlpha(80)
        }
        for (index in 0 until 4) {
            val angle = (54f + index * 6f) * DEG_TO_RAD
            val r0 = radius * 0.462f
            val r1 = radius * (if (index % 2 == 0) 0.486f else 0.478f)
            canvas.drawLine(
                cx + r0 * cos(angle), cy + r0 * sin(angle),
                cx + r1 * cos(angle), cy + r1 * sin(angle),
                tick
            )
        }
    }

    private fun drawInformationScrim(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        palette: VisualizerPalette
    ) {
        val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx,
                cy + radius * 0.22f,
                radius * 0.255f,
                intArrayOf(
                    palette.backgroundDeep.withAlpha(158),
                    palette.backgroundDeep.withAlpha(112),
                    palette.backgroundDeep.withAlpha(0)
                ),
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        val vinylClip = Path().apply {
            addCircle(cx, cy, radius * MusicVisualizerEngine.VINYL_RADIUS_FRACTION, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(vinylClip)
        canvas.drawCircle(cx, cy + radius * 0.22f, radius * 0.255f, scrim)
        canvas.restore()
    }

    private fun sweepColors(
        palette: VisualizerPalette,
        steps: Int,
        transform: (Int) -> Int
    ): IntArray = IntArray(steps + 1) { index ->
        val angle = index.toFloat() / steps * TWO_PI
        transform(MusicVisualizerEngine.colorForAngle(palette, angle.toDouble()))
    }

    private fun sweepPositions(steps: Int): FloatArray =
        FloatArray(steps + 1) { index -> index.toFloat() / steps }

    private fun metalColors(tint: Int, steps: Int): IntArray {
        val dark = 0xFF12141D.toInt()
        val mid = MusicVisualizerEngine.blendArgb(0xFF67697B.toInt(), tint, 0.16f)
        val light = MusicVisualizerEngine.blendArgb(0xFFDDD9D2.toInt(), tint, 0.12f)
        return IntArray(steps + 1) { index ->
            val angle = index.toFloat() / steps * TWO_PI
            val t = (0.5f + 0.5f * cos(angle - 0.72f)).coerceIn(0f, 1f)
            if (t < 0.5f) {
                MusicVisualizerEngine.blendArgb(dark, mid, t * 2f)
            } else {
                MusicVisualizerEngine.blendArgb(mid, light, (t - 0.5f) * 2f)
            }
        }
    }

    private fun decodeArtwork(artworkBytes: ByteArray?): Bitmap? {
        artworkBytes ?: return null
        if (artworkBytes.isEmpty()) return null
        val cacheKey = AlbumArtBitmapCache.getKey(artworkBytes)
        AlbumArtBitmapCache.getBitmap(cacheKey)?.let { return it }
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(artworkBytes, 0, artworkBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > 384 || bounds.outHeight / sampleSize > 384) {
                sampleSize *= 2
            }
            val decoded = BitmapFactory.decodeByteArray(
                artworkBytes,
                0,
                artworkBytes.size,
                BitmapFactory.Options().apply { inSampleSize = sampleSize }
            )
            decoded?.let { AlbumArtBitmapCache.putBitmap(cacheKey, it) }
            decoded
        } catch (exception: Exception) {
            Log.w(WIDGET_ERROR_TAG, "Album artwork decode failed; drawing placeholder label", exception)
            null
        }
    }

    private fun Int.withAlpha(alpha: Int): Int =
        (this and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private data class Pt(val x: Float, val y: Float)
}
