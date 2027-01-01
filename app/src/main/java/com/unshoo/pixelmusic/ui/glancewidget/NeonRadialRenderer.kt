package com.unshoo.pixelmusic.ui.glancewidget

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.util.Log
import com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngine
import com.unshoo.pixelmusic.data.visualizer.VisualizerPalette
import com.unshoo.pixelmusic.data.visualizer.VisualizerProfile
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Software renderer for the circular visualizer image shown by the Glance widget.
 *
 * The image is deliberately independent of Glance so it can also be exercised by an
 * instrumented preview test. Everything outside the disc is transparent.
 */
object NeonRadialRenderer {
    const val BITMAP_SIZE = 512
    const val DEFAULT_WIDGET_INTENSITY = 0.88f

    private const val WIDGET_ERROR_TAG = "FRMUSICWidgetError"

    fun render(
        profile: VisualizerProfile,
        isPlaying: Boolean,
        hasTrack: Boolean,
        accentColor: Int,
        elapsedSeconds: Float,
        artworkBytes: ByteArray? = null,
        artworkRotationDegrees: Float = 0f,
        audioBands: FloatArray? = null,
        previousProfile: VisualizerProfile? = null,
        transitionProgress: Float = 1f,
        intensity: Float = DEFAULT_WIDGET_INTENSITY,
        bitmapSize: Int = BITMAP_SIZE,
        artworkOverride: Bitmap? = null
    ): Bitmap {
        val size = bitmapSize.coerceAtLeast(128)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val centre = size / 2f
        val radius = centre

        val morph = previousProfile
            ?.takeIf { it != profile && transitionProgress < 1f }
            ?.let { transitionProgress.coerceIn(0f, 1f) }
        val smoothMorph = morph?.let { it * it * (3f - 2f * it) } ?: 0f
        val targetPalette = MusicVisualizerEngine.palette(profile, accentColor)
        val previousPalette = previousProfile
            ?.takeIf { morph != null }
            ?.let { MusicVisualizerEngine.palette(it, accentColor) }
        val palette = if (previousPalette != null) {
            MusicVisualizerEngine.interpolatePalette(previousPalette, targetPalette, smoothMorph)
        } else {
            targetPalette
        }

        drawDisc(canvas, centre, radius, palette)
        drawAmbientWash(canvas, centre, radius, palette)
        drawRing(canvas, centre, radius, palette)

        if (hasTrack) {
            drawCapsules(
                canvas = canvas,
                centre = centre,
                radius = radius,
                profile = profile,
                previousProfile = previousProfile?.takeIf { morph != null },
                previousPalette = previousPalette,
                palette = palette,
                morph = smoothMorph,
                elapsedSeconds = elapsedSeconds,
                intensity = intensity,
                audioBands = audioBands,
                isPlaying = isPlaying
            )
        }

        val artwork = if (hasTrack) {
            artworkOverride ?: decodeArtwork(artworkBytes)
        } else {
            null
        }
        if (artwork != null) {
            drawArtwork(
                canvas = canvas,
                centre = centre,
                radius = radius,
                artwork = artwork,
                rotationDegrees = artworkRotationDegrees,
                palette = palette
            )
        } else {
            drawPlaceholderArtwork(canvas, centre, radius, palette)
        }
        return bitmap
    }

    private fun drawDisc(
        canvas: Canvas,
        centre: Float,
        radius: Float,
        palette: VisualizerPalette
    ) {
        val mid = MusicVisualizerEngine.blendArgb(palette.discCenter, palette.discEdge, 0.48f)
        val fade = 0x00000000
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                centre,
                centre,
                radius,
                intArrayOf(palette.discCenter, mid, palette.discEdge, fade),
                floatArrayOf(0f, 0.56f, 0.962f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(centre, centre, radius, paint)
    }

    /** Soft coloured aura behind the capsules, like the ambient spill in the reference. */
    private fun drawAmbientWash(
        canvas: Canvas,
        centre: Float,
        radius: Float,
        palette: VisualizerPalette
    ) {
        val shader = SweepGradient(
            centre,
            centre,
            sweepColors(palette, 28, 255),
            sweepPositions(28)
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.33f
            this.shader = shader
            alpha = 36
            maskFilter = BlurMaskFilter(radius * 0.070f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawCircle(centre, centre, radius * 0.765f, paint)
    }

    private fun drawRing(
        canvas: Canvas,
        centre: Float,
        radius: Float,
        palette: VisualizerPalette
    ) {
        val ringRadius = radius * MusicVisualizerEngine.RING_RADIUS_FRACTION
        val colors = sweepColors(palette, 28, 255).map { color ->
            MusicVisualizerEngine.blendArgb(color, palette.shell, 0.42f)
        }.toIntArray()
        val positions = sweepPositions(28)
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.026f
            shader = SweepGradient(centre, centre, colors, positions)
            alpha = 38
            maskFilter = BlurMaskFilter(radius * 0.013f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawCircle(centre, centre, ringRadius, glowPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.0085f
            shader = SweepGradient(centre, centre, colors, positions)
            alpha = 138
        }
        canvas.drawCircle(centre, centre, ringRadius, ringPaint)

        val innerShadow = MusicVisualizerEngine.blendArgb(
            palette.discEdge,
            palette.cool,
            0.10f
        ).withAlpha(90)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.014f
            color = innerShadow
        }
        canvas.drawCircle(
            centre,
            centre,
            radius * (MusicVisualizerEngine.ART_RADIUS_FRACTION + 0.018f),
            shadowPaint
        )
    }

    private fun drawCapsules(
        canvas: Canvas,
        centre: Float,
        radius: Float,
        profile: VisualizerProfile,
        previousProfile: VisualizerProfile?,
        previousPalette: VisualizerPalette?,
        palette: VisualizerPalette,
        morph: Float,
        elapsedSeconds: Float,
        intensity: Float,
        audioBands: FloatArray?,
        isPlaying: Boolean
    ) {
        val capsules = ArrayList<Capsule>(profile.mainRayCount)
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
                val oldIndex = (index.toFloat() * old.mainRayCount / profile.mainRayCount)
                    .toInt()
                    .coerceIn(0, old.mainRayCount - 1)
                MusicVisualizerEngine.ray(
                    profile = old,
                    index = oldIndex,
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

            val targetColor = barColor(profile, palette, index, targetRay)
            val color = if (previousProfile != null && previousPalette != null && oldRay != null) {
                val oldIndex = (index.toFloat() * previousProfile.mainRayCount / profile.mainRayCount)
                    .toInt()
                    .coerceIn(0, previousProfile.mainRayCount - 1)
                MusicVisualizerEngine.blendArgb(
                    barColor(previousProfile, previousPalette, oldIndex, oldRay),
                    targetColor,
                    morph
                )
            } else {
                targetColor
            }

            val anchorAngle = ray.angleRadians.toFloat()
            val anchorCos = cos(anchorAngle)
            val anchorSin = sin(anchorAngle)
            val startX = centre + radius * ray.startFraction * anchorCos
            val startY = centre + radius * ray.startFraction * anchorSin
            val directionAngle = anchorAngle + ray.tiltRadians
            val dirX = cos(directionAngle)
            val dirY = sin(directionAngle)
            val mainLength = radius * ray.lengthFraction
            val endX = startX + dirX * mainLength
            val endY = startY + dirY * mainLength
            val hasSpark = ray.sparkLengthFraction >= 0.0055f && ray.sparkGapFraction > 0f
            val sparkStartX = endX + dirX * radius * ray.sparkGapFraction
            val sparkStartY = endY + dirY * radius * ray.sparkGapFraction
            val sparkEndX = sparkStartX + dirX * radius * ray.sparkLengthFraction
            val sparkEndY = sparkStartY + dirY * radius * ray.sparkLengthFraction
            capsules += Capsule(
                startX = startX,
                startY = startY,
                endX = endX,
                endY = endY,
                sparkStartX = sparkStartX,
                sparkStartY = sparkStartY,
                sparkEndX = sparkEndX,
                sparkEndY = sparkEndY,
                hasSpark = hasSpark,
                width = radius * MusicVisualizerEngine.BAR_WIDTH_FRACTION * ray.widthMultiplier,
                energy = ray.energy,
                color = color
            )
        }

        val playScale = if (isPlaying) 1f else 0.72f
        val coreAlpha = if (isPlaying) 255 else 222

        // First pass: bloom for every capsule, so neighbouring cores stay crisp on top.
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            maskFilter = BlurMaskFilter(radius * 0.031f, BlurMaskFilter.Blur.NORMAL)
        }
        capsules.forEach { capsule ->
            val alpha = ((0.24f + capsule.energy * 0.23f) * 255f * playScale)
                .toInt()
                .coerceIn(0, 255)
            drawCapsule(canvas, capsule, glowPaint, capsule.width * 2.45f, capsule.color.withAlpha(alpha))
        }

        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        // Tight halo gives each core the saturated edge seen in the reference glow.
        capsules.forEach { capsule ->
            val alpha = ((0.10f + capsule.energy * 0.14f) * 255f * playScale)
                .toInt()
                .coerceIn(0, 255)
            drawCapsule(canvas, capsule, bodyPaint, capsule.width * 1.45f, capsule.color.withAlpha(alpha))
        }
        // Main luminous capsules.
        capsules.forEach { capsule ->
            drawCapsule(
                canvas,
                capsule,
                bodyPaint,
                capsule.width,
                capsule.color.withAlpha(coreAlpha)
            )
        }
        // Thin hot filament, kept subtle so the capsules still read as flat neon.
        val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        capsules.forEach { capsule ->
            val alpha = ((0.025f + capsule.energy * 0.085f) * 255f * playScale)
                .toInt()
                .coerceIn(0, 255)
            val highlight = MusicVisualizerEngine.blendArgb(capsule.color, Color.WHITE, 0.40f)
            drawCapsule(
                canvas,
                capsule,
                highlightPaint,
                capsule.width * 0.26f,
                highlight.withAlpha(alpha)
            )
        }
    }

    private fun drawCapsule(
        canvas: Canvas,
        capsule: Capsule,
        paint: Paint,
        strokeWidth: Float,
        color: Int
    ) {
        paint.strokeWidth = strokeWidth
        paint.color = color
        canvas.drawLine(capsule.startX, capsule.startY, capsule.endX, capsule.endY, paint)
        if (capsule.hasSpark) {
            canvas.drawLine(
                capsule.sparkStartX,
                capsule.sparkStartY,
                capsule.sparkEndX,
                capsule.sparkEndY,
                paint
            )
        }
    }

    private fun barColor(
        profile: VisualizerProfile,
        palette: VisualizerPalette,
        index: Int,
        ray: com.unshoo.pixelmusic.data.visualizer.VisualizerRay
    ): Int {
        val base = MusicVisualizerEngine.colorForAngle(palette, ray.angleRadians)
        if (!MusicVisualizerEngine.isAccentRay(profile, index)) return base
        val accentAmount = 0.26f + ray.energy * 0.24f
        return MusicVisualizerEngine.blendArgb(base, palette.accent, accentAmount)
    }

    private fun drawArtwork(
        canvas: Canvas,
        centre: Float,
        radius: Float,
        artwork: Bitmap,
        rotationDegrees: Float,
        palette: VisualizerPalette
    ) {
        val artRadius = radius * MusicVisualizerEngine.ART_RADIUS_FRACTION
        val artDiameter = artRadius * 2f
        val clip = Path().apply {
            addCircle(centre, centre, artRadius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clip)
        val rotation = rotationDegrees.takeIf(Float::isFinite) ?: 0f
        canvas.rotate(rotation, centre, centre)

        val shader = BitmapShader(artwork, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = max(artDiameter / artwork.width, artDiameter / artwork.height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(
                centre - artwork.width * scale / 2f,
                centre - artwork.height * scale / 2f
            )
        }
        shader.setLocalMatrix(matrix)
        val artPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
        canvas.drawCircle(centre, centre, artRadius, artPaint)
        canvas.restore()

        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.007f
            color = MusicVisualizerEngine.blendArgb(palette.shell, palette.cool, 0.35f)
                .withAlpha(36)
        }
        canvas.drawCircle(centre, centre, artRadius + radius * 0.003f, rimPaint)
    }

    private fun drawPlaceholderArtwork(
        canvas: Canvas,
        centre: Float,
        radius: Float,
        palette: VisualizerPalette
    ) {
        val artRadius = radius * MusicVisualizerEngine.ART_RADIUS_FRACTION
        val start = MusicVisualizerEngine.blendArgb(palette.discCenter, palette.cool, 0.20f)
        val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                centre - artRadius * 0.20f,
                centre - artRadius * 0.24f,
                artRadius * 1.25f,
                intArrayOf(
                    MusicVisualizerEngine.blendArgb(start, palette.warm, 0.08f),
                    start,
                    palette.discEdge
                ),
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(centre, centre, artRadius, background)

        val noteColor = MusicVisualizerEngine.blendArgb(palette.warm, palette.cool, 0.42f)
        val unit = artRadius / 100f
        canvas.save()
        canvas.rotate(-8f, centre, centre)

        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = noteColor.withAlpha(178)
        }
        drawNoteHead(canvas, centre - 27f * unit, centre + 31f * unit, 17f * unit, 11f * unit, -20f, headPaint)
        drawNoteHead(canvas, centre + 19f * unit, centre + 21f * unit, 17f * unit, 11f * unit, -20f, headPaint)

        val stemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 7.2f * unit
            strokeCap = Paint.Cap.ROUND
            color = noteColor.withAlpha(178)
        }
        canvas.drawLine(centre - 11f * unit, centre + 27f * unit, centre - 11f * unit, centre - 37f * unit, stemPaint)
        canvas.drawLine(centre + 35f * unit, centre + 17f * unit, centre + 35f * unit, centre - 45f * unit, stemPaint)

        val beamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = noteColor.withAlpha(178)
        }
        val beam = Path().apply {
            moveTo(centre - 11f * unit, centre - 37f * unit)
            lineTo(centre + 35f * unit, centre - 45f * unit)
            lineTo(centre + 35f * unit, centre - 33f * unit)
            lineTo(centre - 11f * unit, centre - 25f * unit)
            close()
        }
        canvas.drawPath(beam, beamPaint)
        canvas.restore()
    }

    private fun drawNoteHead(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        rotationDegrees: Float,
        paint: Paint
    ) {
        canvas.save()
        canvas.rotate(rotationDegrees, cx, cy)
        canvas.drawOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), paint)
        canvas.restore()
    }

    private fun decodeArtwork(artworkBytes: ByteArray?): Bitmap? {
        artworkBytes ?: return null
        if (artworkBytes.isEmpty()) return null
        val cacheKey = AlbumArtBitmapCache.getKey(artworkBytes)
        AlbumArtBitmapCache.getBitmap(cacheKey)?.let { return it }
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(artworkBytes, 0, artworkBytes.size, bounds)
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > 512 || bounds.outHeight / sampleSize > 512) {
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
            Log.w(WIDGET_ERROR_TAG, "Album artwork decode failed; drawing placeholder artwork", exception)
            null
        }
    }

    private fun sweepColors(palette: VisualizerPalette, steps: Int, alpha: Int): IntArray =
        IntArray(steps + 1) { index ->
            val angleRadians = Math.toRadians(index.toDouble() * 360.0 / steps)
            MusicVisualizerEngine.colorForAngle(palette, angleRadians).withAlpha(alpha)
        }

    private fun sweepPositions(steps: Int): FloatArray =
        FloatArray(steps + 1) { index -> index.toFloat() / steps }

    private fun Int.withAlpha(alpha: Int): Int =
        (this and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private data class Capsule(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val sparkStartX: Float,
        val sparkStartY: Float,
        val sparkEndX: Float,
        val sparkEndY: Float,
        val hasSpark: Boolean,
        val width: Float,
        val energy: Float,
        val color: Int
    )
}
