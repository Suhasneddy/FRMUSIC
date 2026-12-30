package com.unshoo.pixelmusic.ui.glancewidget

import android.content.Context
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Intent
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
import android.util.Log
import android.widget.RemoteViews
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
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.sin

class CircularVisualizerWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PlayerInfoStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        CircularVisualizerDiagnostics.update(id, "awaiting_composition", null)
        provideContent {
            val playerInfo = currentState<PlayerInfo>()
            val size = LocalSize.current
            GlanceTheme {
                CircularVisualizerContent(playerInfo, size, context, id)
            }
        }
    }

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        CircularVisualizerDiagnostics.remove(glanceId)
        super.onDelete(context, glanceId)
    }

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable
    ) {
        val diagnostics = CircularVisualizerDiagnostics.describe(glanceId)
        Log.e(
            WIDGET_ERROR_TAG,
            "Composition failed: type=${throwable.javaClass.name}, " +
                "message=${throwable.message}, widgetId=$appWidgetId, glanceId=$glanceId, " +
                "diagnostics=${diagnostics ?: "unavailable"}",
            throwable
        )

        try {
            val fallback = RemoteViews(
                context.packageName,
                R.layout.widget_circular_visualizer_error
            )
            val openAppIntent = Intent(context, MainActivity::class.java)
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            fallback.setOnClickPendingIntent(
                R.id.widget_error_root,
                openAppPendingIntent
            )
            AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, fallback)
        } catch (fallbackException: Exception) {
            Log.e(
                WIDGET_ERROR_TAG,
                "Fallback rendering failed for widgetId=$appWidgetId, glanceId=$glanceId",
                fallbackException
            )
            super.onCompositionError(context, glanceId, appWidgetId, throwable)
        }
    }
}

@Composable
private fun CircularVisualizerContent(
    playerInfo: PlayerInfo,
    size: androidx.compose.ui.unit.DpSize,
    context: Context,
    glanceId: GlanceId
) {
    val hasTrack = playerInfo.songTitle.isNotBlank()
    val circleSize = minOf(size.width.value, size.height.value).dp
    val artworkSize = circleSize * 0.53f
    CircularVisualizerDiagnostics.update(glanceId, "extracting_artwork_palette", playerInfo)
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
        playerInfo.artworkRotationDegrees,
        playerInfo.visualizerAudioBands,
        playerInfo.visualizerTransitionFromTrackIdentity,
        playerInfo.visualizerTransitionProgress
    ) {
        CircularVisualizerDiagnostics.update(
            glanceId,
            "generating_radial_and_artwork_bitmap",
            playerInfo
        )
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
            artworkRotationDegrees = playerInfo.artworkRotationDegrees,
            audioBands = playerInfo.visualizerAudioBands?.toFloatArray(),
            previousProfile = playerInfo.visualizerTransitionFromTrackIdentity?.let {
                MusicVisualizerEngine.createProfile(
                    trackIdentifier = it,
                    artist = "",
                    title = ""
                )
            },
            transitionProgress = playerInfo.visualizerTransitionProgress
        )
    }
    CircularVisualizerDiagnostics.update(glanceId, "building_glance_layout", playerInfo)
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

            if (hasTrack && playerInfo.isExpanded && circleSize >= 160.dp) {
                Box(
                    modifier = GlanceModifier
                        .size(artworkSize)
                        .background(ColorProvider(Color(0x78000000)))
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
                            text = cleanWidgetTitle(playerInfo.songTitle),
                            maxLines = 1,
                            style = TextStyle(
                                color = ColorProvider(Color.White),
                            fontSize = if (playerInfo.songTitle.length > 32) 7.sp else 9.sp,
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
                                    fontSize = 7.sp,
                                    textAlign = TextAlign.Center
                                )
                            )
                        }
                    }
                }
            }

            if (hasTrack && circleSize >= 160.dp) {
                val controlSize = 48.dp
                val iconSize = 24.dp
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
            } else if (hasTrack) {
                Box(
                    modifier = GlanceModifier.fillMaxSize(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    PlayPauseButton(
                        modifier = GlanceModifier.padding(bottom = 5.dp).size(48.dp),
                        isPlaying = playerInfo.isPlaying,
                        backgroundColor = colors.playPauseBackground,
                        iconColor = colors.playPauseIcon,
                        cornerRadius = 24.dp,
                        iconSize = 24.dp
                    )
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
    artworkRotationDegrees: Float,
    audioBands: FloatArray?,
    previousProfile: VisualizerProfile?,
    transitionProgress: Float
): Bitmap {
    val bitmap = Bitmap.createBitmap(
        VISUALIZER_BITMAP_SIZE,
        VISUALIZER_BITMAP_SIZE,
        Bitmap.Config.ARGB_8888
    )
    val canvas = Canvas(bitmap)
    val center = VISUALIZER_BITMAP_SIZE / 2f

    val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF111A27.toInt()
    }
    canvas.drawCircle(center, center, 158f, backgroundPaint)

    if (hasTrack) {
        val palette = MusicVisualizerEngine.palette(accentColor, profile.seed)
        val secondaryAccent = MusicVisualizerEngine.evolveSecondaryColor(
            palette.secondary,
            elapsedSeconds
        )
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
            alpha = if (isPlaying) 255 else 150
        }
        val path = Path()
        canvas.drawCircle(center, center, 153f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = palette.secondary
            alpha = if (hasTrack) 90 else 35
        })

        val morphProgress = if (previousProfile == null) 1f else transitionProgress.coerceIn(0f, 1f)
        for (index in 0 until profile.mainRayCount) {
            val targetRay = MusicVisualizerEngine.ray(
                profile = profile,
                index = index,
                count = profile.mainRayCount,
                elapsedSeconds = elapsedSeconds,
                intensity = 0.8f,
                audioBands = audioBands,
                isPlaying = isPlaying
            )
            val ray = previousProfile?.let { oldProfile ->
                val oldIndex = (
                    index.toFloat() * oldProfile.mainRayCount / profile.mainRayCount
                    ).toInt().coerceIn(0, oldProfile.mainRayCount - 1)
                val oldRay = MusicVisualizerEngine.ray(
                    profile = oldProfile,
                    index = oldIndex,
                    count = oldProfile.mainRayCount,
                    elapsedSeconds = elapsedSeconds,
                    intensity = 0.8f,
                    audioBands = audioBands,
                    isPlaying = isPlaying
                )
                MusicVisualizerEngine.interpolateRay(oldRay, targetRay, morphProgress)
            } ?: targetRay
            barPaint.color = when {
                MusicVisualizerEngine.isAccentRay(profile, index) -> palette.highlight
                index % 2 == 0 -> palette.primary
                else -> secondaryAccent
            }
            barPaint.alpha = if (isPlaying) 255 else 150
            barPaint.strokeWidth = (2.2f + ray.energy * 2.6f) * ray.strokeWidthMultiplier
            val innerRadius = 108f
            val directionX = cos(ray.angleRadians).toFloat()
            val directionY = sin(ray.angleRadians).toFloat()
            val outerRadius = innerRadius + 18f + ray.extension * 250f
            val normalX = -directionY
            val normalY = directionX
            val controlOffset = ray.curvature * 380f
            path.reset()
            path.moveTo(center + directionX * innerRadius, center + directionY * innerRadius)
            path.cubicTo(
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
            canvas.drawPath(path, barPaint)
        }
    }

    val artwork = artworkBytes?.let { bytes ->
        val cacheKey = AlbumArtBitmapCache.getKey(bytes)
        AlbumArtBitmapCache.getBitmap(cacheKey) ?: try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > 512 || bounds.outHeight / sampleSize > 512) {
                sampleSize *= 2
            }
            val decoded = BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sampleSize }
            )
            decoded?.let { AlbumArtBitmapCache.putBitmap(cacheKey, it) }
            decoded
        } catch (exception: Exception) {
            Log.w(WIDGET_ERROR_TAG, "Album artwork decode failed; drawing placeholder artwork", exception)
            null
        }
    }
    val artRadius = 85f
    if (artwork != null) {
        val artSize = artRadius * 2f
        canvas.save()
        val rotation = artworkRotationDegrees.takeIf(Float::isFinite) ?: 0f
        canvas.rotate(rotation, center, center)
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
private val DEFAULT_ACCENT_COLOR = 0xFF8AB4F8.toInt()
internal const val WIDGET_ERROR_TAG = "FRMUSICWidgetError"

private val visualizerAccentCache = object : LruCache<String, Int>(128) {}

private data class CircularWidgetDiagnosticsSnapshot(
    val stage: String,
    val state: String
)

private object CircularVisualizerDiagnostics {
    private val snapshots = ConcurrentHashMap<String, CircularWidgetDiagnosticsSnapshot>()

    fun update(glanceId: GlanceId, stage: String, playerInfo: PlayerInfo?) {
        val state = playerInfo?.let {
            "hasTrack=${it.songTitle.isNotBlank()}, titleLength=${it.songTitle.length}, " +
                "hasArtist=${it.artistName.isNotBlank()}, isPlaying=${it.isPlaying}, " +
                "isExpanded=${it.isExpanded}, artworkBytes=${it.albumArtBitmapData?.size ?: 0}, " +
                "hasArtworkUri=${!it.albumArtUri.isNullOrBlank()}"
        } ?: "not_loaded"
        snapshots[glanceId.toString()] = CircularWidgetDiagnosticsSnapshot(stage, state)
    }

    fun describe(glanceId: GlanceId): String? =
        snapshots[glanceId.toString()]?.let { "stage=${it.stage}, state=${it.state}" }

    fun remove(glanceId: GlanceId) {
        snapshots.remove(glanceId.toString())
    }
}

private val WIDGET_TITLE_PREFIXES = listOf(
    Regex("""(?i)^\s*(?:youtube|ytmusic|downloaded from|download from)\s*[:-]\s*"""),
    Regex("""(?i)^\s*(?:\[|\()?(?:official (?:music )?video|official audio|lyrics|hd)(?:\]|\))?[\s:-]*""")
)

internal fun cleanWidgetTitle(title: String): String {
    var cleaned = title.trim()
    WIDGET_TITLE_PREFIXES.forEach { cleaned = cleaned.replace(it, "") }
    return cleaned.trim().ifBlank { title.trim() }
}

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

    val extractedColor = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bitmapData, 0, bitmapData.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            fallbackColor
        } else {
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > 64 || bounds.outHeight / sampleSize > 64) {
                sampleSize *= 2
            }
            val bitmap = BitmapFactory.decodeByteArray(
                bitmapData,
                0,
                bitmapData.size,
                BitmapFactory.Options().apply { inSampleSize = sampleSize }
            )
            if (bitmap == null) {
                fallbackColor
            } else {
                try {
                    Palette.from(bitmap)
                        .maximumColorCount(8)
                        .generate()
                        .dominantSwatch
                        ?.rgb
                        ?: fallbackColor
                } finally {
                    bitmap.recycle()
                }
            }
        }
    } catch (exception: Exception) {
        Log.w(WIDGET_ERROR_TAG, "Artwork palette extraction failed; using fallback color", exception)
        fallbackColor
    }
    visualizerAccentCache.put(cacheKey, extractedColor)
    return extractedColor
}
