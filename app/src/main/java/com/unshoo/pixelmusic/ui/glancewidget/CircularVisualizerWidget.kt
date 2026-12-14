package com.unshoo.pixelmusic.ui.glancewidget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
        playerInfo.isPlaying,
        hasTrack,
        accentColor,
        playerInfo.albumArtUri
    ) {
        createCircularVisualizerBitmap(
            profile = MusicVisualizerEngine.createProfile(
                trackIdentifier = null,
                artist = playerInfo.artistName,
                title = playerInfo.songTitle,
                album = playerInfo.albumArtUri.orEmpty()
            ),
            isPlaying = playerInfo.isPlaying,
            hasTrack = hasTrack,
            accentColor = accentColor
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

            AlbumArtImage(
                modifier = GlanceModifier.size(artworkSize).clickable(tapAction),
                bitmapData = playerInfo.albumArtBitmapData,
                albumArtUri = playerInfo.albumArtUri,
                size = artworkSize,
                context = context,
                cornerRadius = artworkSize / 2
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
    accentColor: Int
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
        for (index in 0 until VISUALIZER_BAR_COUNT) {
            val ray = MusicVisualizerEngine.ray(
                profile = profile,
                index = index,
                count = VISUALIZER_BAR_COUNT,
                elapsedSeconds = 0f,
                intensity = 0.8f,
                isPlaying = true
            )
            barPaint.color = if (index % 4 < 2) palette.primary else palette.secondary
            val innerRadius = 108f
            val directionX = cos(ray.angleRadians).toFloat()
            val directionY = sin(ray.angleRadians).toFloat()
            val outerRadius = innerRadius + 18f + ray.extension * 250f
            val controlRadius = (innerRadius + outerRadius) / 2f
            val path = Path().apply {
                moveTo(center + directionX * innerRadius, center + directionY * innerRadius)
                quadTo(
                    center + directionX * controlRadius - directionY * ray.curvature * 160f,
                    center + directionY * controlRadius + directionX * ray.curvature * 160f,
                    center + directionX * outerRadius,
                    center + directionY * outerRadius
                )
            }
            canvas.drawPath(path, barPaint)
        }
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
