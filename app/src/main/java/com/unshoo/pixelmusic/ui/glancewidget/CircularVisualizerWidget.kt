package com.unshoo.pixelmusic.ui.glancewidget

import android.content.Context
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.BitmapFactory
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
    val artworkSize = circleSize * MusicVisualizerEngine.ART_RADIUS_FRACTION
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
        playerInfo.visualizerSongGenre,
        playerInfo.visualizerTransitionFromTrackIdentity,
        playerInfo.visualizerTransitionFromGenre,
        playerInfo.visualizerTransitionProgress
    ) {
        CircularVisualizerDiagnostics.update(
            glanceId,
            "generating_neon_visualizer_bitmap",
            playerInfo
        )
        NeonRadialRenderer.render(
            profile = MusicVisualizerEngine.createProfile(
                trackIdentifier = playerInfo.trackIdentity,
                artist = playerInfo.artistName,
                title = playerInfo.songTitle,
                album = "",
                genre = playerInfo.visualizerSongGenre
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
                    title = "",
                    genre = playerInfo.visualizerTransitionFromGenre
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
