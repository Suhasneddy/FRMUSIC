package com.unshoo.pixelmusic.ui.glancewidget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.graphics.RectF
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.palette.graphics.Palette
import com.unshoo.pixelmusic.MainActivity
import com.unshoo.pixelmusic.R
import com.unshoo.pixelmusic.data.model.PlayerInfo
import com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngine
import com.unshoo.pixelmusic.data.visualizer.VisualizerProfile
import kotlin.math.cos
import kotlin.math.sin

class CircularVisualizerWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PlayerInfoStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val playerInfo = currentState<PlayerInfo>()
            val size = LocalSize.current
            GlanceTheme {
                CircularVisualizerContent(playerInfo, size, context)
            }
        }
    }
}

@Composable
private fun CircularVisualizerContent(
    playerInfo: PlayerInfo,
    size: androidx.compose.ui.unit.DpSize,
    context: Context
) {
    val hasTrack = playerInfo.songTitle.isNotBlank()
    val circleSize = minOf(size.width.value, size.height.value).dp
    val artworkSize = circleSize * 0.53f
    val accentColor = remember(
        playerInfo.albumArtUri,
        playerInfo.albumArtBitmapData?.size,
        playerInfo.themeColors?.darkPlayPauseBackground
    ) {
        resolveVisualizerAccentColor(
            bitmapData = playerInfo.albumArtBitmapData,
            artUri = playerInfo.albumArtUri,
            fallbackColor = playerInfo.themeColors?.darkPlayPauseBackground
                ?.takeIf { it != 0 }
                ?: DEFAULT_ACCENT_COLOR
        )
    }
    val colors = playerInfo.getWidgetColors()
    val visualizerBitmap = remember(
        playerInfo.songTitle,
        playerInfo.artistName,
        playerInfo.trackIdentity,
        playerInfo.isPlaying,
        hasTrack,
        accentColor,
        playerInfo.albumArtUri,
        playerInfo.albumArtBitmapData?.contentHashCode(),
        playerInfo.animationElapsedMs,
        playerInfo.artworkRotationDegrees
    ) {
        createCircularVisualizerBitmap(
            profile = MusicVisualizerEngine.createProfile(
                trackIdentifier = playerInfo.trackIdentity,
                artist = playerInfo.artistName,
                title = playerInfo.songTitle,
                album = playerInfo.albumArtUri.orEmpty()
            ),
            isPlaying = playerInfo.isPlaying,
            hasTrack = hasTrack,
            accentColor = accentColor,
            elapsedSeconds = playerInfo.animationElapsedMs / 1000f,
            artworkBytes = playerInfo.albumArtBitmapData,
            artworkRotationDegrees = playerInfo.artworkRotationDegrees
        )
    }
    val tapAction = if (hasTrack) {
        actionRunCallback<PlayerControlActionCallback>(
            actionParametersOf(PlayerActions.key to PlayerActions.EXPAND_TOGGLE)
        )
    } else {
        actionStartActivity<MainActivity>()
    }

    Box(
        modifier = GlanceModifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = GlanceModifier.size(circleSize),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(visualizerBitmap),
                contentDescription = context.getString(R.string.circular_visualizer_widget_desc),
                modifier = GlanceModifier.fillMaxSize().clickable(tapAction),
                contentScale = ContentScale.Fit
            )

            if (hasTrack && playerInfo.isExpanded) {
                Box(
                    modifier = GlanceModifier
                        .size(artworkSize)
                        .background(ColorProvider(Color(0xB8000000)))
                        .cornerRadius(artworkSize / 2)
                        .clickable(tapAction),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = GlanceModifier
                            .fillMaxSize()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = playerInfo.songTitle,
                            maxLines = 1,
                            style = TextStyle(
                                color = ColorProvider(Color.White),
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        )
                        if (playerInfo.artistName.isNotBlank()) {
                            Text(
                                text = playerInfo.artistName,
                                maxLines = 1,
                                style = TextStyle(
                                    color = ColorProvider(Color(0xFFE0E0E0)),
                                    fontSize = 6.sp,
                                    textAlign = TextAlign.Center
                                )
                            )
                        }
                    }
                }
            }

            if (hasTrack && playerInfo.isExpanded) {
                val controlSize = if (circleSize >= 160.dp) 36.dp else 30.dp
                val iconSize = if (circleSize >= 160.dp) 19.dp else 16.dp
                Box(
                    modifier = GlanceModifier.fillMaxSize(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Row(
                        modifier = GlanceModifier.padding(bottom = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        PreviousButton(
                            modifier = GlanceModifier.size(controlSize),
                            backgroundColor = colors.prevNextBackground,
                            iconColor = colors.prevNextIcon,
                            cornerRadius = controlSize / 2,
                            iconSize = iconSize
                        )
                        Spacer(modifier = GlanceModifier.width(5.dp))
                        PlayPauseButton(
                            modifier = GlanceModifier.size(controlSize),
                            isPlaying = playerInfo.isPlaying,
                            backgroundColor = colors.playPauseBackground,
                            iconColor = colors.playPauseIcon,
                            cornerRadius = controlSize / 2,
                            iconSize = iconSize
                        )
                        Spacer(modifier = GlanceModifier.width(5.dp))
                        NextButton(
                            modifier = GlanceModifier.size(controlSize),
                            backgroundColor = colors.prevNextBackground,
                            iconColor = colors.prevNextIcon,
                            cornerRadius = controlSize / 2,
                            iconSize = iconSize
                        )
                    }
                }
            }
        }
    }
}

private fun createCircularVisualizerBitmap(
    profile: VisualizerProfile,
    isPlaying: Boolean,
    hasTrack: Boolean,
    accentColor: Int,
    elapsedSeconds: Float,
    artworkBytes: ByteArray?,
    artworkRotationDegrees: Float
): Bitmap {
    val bitmap = Bitmap.createBitmap(
        VISUALIZER_BITMAP_SIZE,
        VISUALIZER_BITMAP_SIZE,
        Bitmap.Config.ARGB_8888
    )
    val canvas = Canvas(bitmap)
    val center = VISUALIZER_BITMAP_SIZE / 2f

    val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF171923.toInt()
    }
    canvas.drawCircle(center, center, 158f, backgroundPaint)

    if (hasTrack) {
        val palette = MusicVisualizerEngine.palette(accentColor)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
            alpha = if (isPlaying) 255 else 150
        }
        canvas.drawCircle(center, center, 153f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = palette.secondary
            alpha = if (hasTrack) 90 else 35
        })

        for (index in 0 until profile.mainRayCount) {
            val ray = MusicVisualizerEngine.ray(
                profile = profile,
                index = index,
                count = profile.mainRayCount,
                elapsedSeconds = elapsedSeconds,
                intensity = 0.8f,
                isPlaying = isPlaying
            )
            barPaint.color = if (index % 4 < 2) palette.primary else palette.secondary
            barPaint.strokeWidth = 3.2f + ray.energy * 4.2f
            val innerRadius = 108f
            val directionX = cos(ray.angleRadians).toFloat()
            val directionY = sin(ray.angleRadians).toFloat()
            val outerRadius = innerRadius + 18f + ray.extension * 250f
            val controlRadius = (innerRadius + outerRadius) / 2f
            val normalX = -directionY
            val normalY = directionX
            val controlOffset = ray.curvature * 380f
            val path = Path().apply {
                moveTo(center + directionX * innerRadius, center + directionY * innerRadius)
                cubicTo(
                    center + directionX * (innerRadius + (outerRadius - innerRadius) * 0.28f) +
                        normalX * controlOffset * 0.35f,
                    center + directionY * (innerRadius + (outerRadius - innerRadius) * 0.28f) +
                        normalY * controlOffset * 0.35f,
                    center + directionX * (innerRadius + (outerRadius - innerRadius) * 0.72f) +
                        normalX * controlOffset,
                    center + directionY * (innerRadius + (outerRadius - innerRadius) * 0.72f) +
                        normalY * controlOffset,
                    center + directionX * outerRadius,
                    center + directionY * outerRadius
                )
            }
            canvas.drawPath(path, barPaint)
        }

        val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
            strokeCap = Paint.Cap.ROUND
        }
        for (index in 0 until profile.secondaryRayCount) {
            val ray = MusicVisualizerEngine.ray(
                profile = profile,
                index = index,
                count = profile.secondaryRayCount,
                elapsedSeconds = elapsedSeconds,
                intensity = 0.55f,
                isPlaying = isPlaying
            )
            val dx = cos(ray.angleRadians).toFloat()
            val dy = sin(ray.angleRadians).toFloat()
            val nx = -dy
            val ny = dx
            val startRadius = 98f
            val endRadius = 104f + ray.extension * 180f
            val bend = ray.curvature * 520f
            detailPaint.color = if (index % 3 == 0) palette.secondary else palette.primary
            detailPaint.alpha = if (isPlaying) 150 else 78
            val path = Path().apply {
                moveTo(center + dx * startRadius, center + dy * startRadius)
                cubicTo(
                    center + dx * (startRadius + (endRadius - startRadius) * 0.34f) + nx * bend,
                    center + dy * (startRadius + (endRadius - startRadius) * 0.34f) + ny * bend,
                    center + dx * (startRadius + (endRadius - startRadius) * 0.66f) - nx * bend * 0.55f,
                    center + dy * (startRadius + (endRadius - startRadius) * 0.66f) - ny * bend * 0.55f,
                    center + dx * endRadius,
                    center + dy * endRadius
                )
            }
            canvas.drawPath(path, detailPaint)
        }
    }

    val artwork = artworkBytes?.let { bytes ->
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }
    val artRadius = 85f
    if (artwork != null) {
        val artSize = artRadius * 2f
        canvas.save()
        canvas.rotate(artworkRotationDegrees, center, center)
        val shader = BitmapShader(artwork, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = maxOf(artSize / artwork.width, artSize / artwork.height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(
                center - artwork.width * scale / 2f,
                center - artwork.height * scale / 2f
            )
        }
        shader.setLocalMatrix(matrix)
        val artworkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
        val artBounds = RectF(center - artRadius, center - artRadius, center + artRadius, center + artRadius)
        canvas.drawOval(artBounds, artworkPaint)
        canvas.restore()
        artwork.recycle()
    } else {
        val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF18181F.toInt()
        }
        canvas.drawCircle(center, center, artRadius, fallbackPaint)
    }

    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.STROKE
        strokeWidth = 4f
        alpha = if (hasTrack) 220 else 90
    }
    canvas.drawCircle(center, center, 153f, ringPaint)
    return bitmap
}

private const val VISUALIZER_BITMAP_SIZE = 320
private const val VISUALIZER_BAR_COUNT = 20
private val DEFAULT_ACCENT_COLOR = 0xFF8AB4F8.toInt()

private val visualizerAccentCache = object : LruCache<String, Int>(128) {}

private fun resolveVisualizerAccentColor(
    bitmapData: ByteArray?,
    artUri: String?,
    fallbackColor: Int
): Int {
    val cacheKey = artUri
        ?.takeIf(String::isNotBlank)
        ?.let { "$it:${bitmapData?.size ?: 0}" }
        ?: bitmapData?.let { "inline:${it.contentHashCode()}" }
        ?: return fallbackColor
    visualizerAccentCache.get(cacheKey)?.let { return it }
    if (bitmapData == null) return fallbackColor

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bitmapData, 0, bitmapData.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return fallbackColor

    var sampleSize = 1
    while (bounds.outWidth / sampleSize > 64 || bounds.outHeight / sampleSize > 64) {
        sampleSize *= 2
    }
    val bitmap = BitmapFactory.decodeByteArray(
        bitmapData,
        0,
        bitmapData.size,
        BitmapFactory.Options().apply { inSampleSize = sampleSize }
    ) ?: return fallbackColor
    val extractedColor = try {
        Palette.from(bitmap)
            .maximumColorCount(8)
            .generate()
            .dominantSwatch
            ?.rgb
            ?: fallbackColor
    } finally {
        bitmap.recycle()
    }
    visualizerAccentCache.put(cacheKey, extractedColor)
    return extractedColor
}
