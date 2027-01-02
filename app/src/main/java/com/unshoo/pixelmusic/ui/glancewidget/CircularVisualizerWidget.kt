package com.unshoo.pixelmusic.ui.glancewidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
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
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.unshoo.pixelmusic.MainActivity
import com.unshoo.pixelmusic.R
import com.unshoo.pixelmusic.data.model.PlayerInfo
import com.unshoo.pixelmusic.data.model.VisualizerCustomization
import com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngine
import com.unshoo.pixelmusic.data.visualizer.VisualizerPalette
import com.unshoo.pixelmusic.data.visualizer.VisualizerProfile
import com.unshoo.pixelmusic.presentation.volume.ArcVolumeActivity
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Home-screen Glance widget rendered as a square, circular vinyl turntable.
 *
 * Android's AppWidget host cannot guarantee 60 FPS custom drawing, so the existing playback
 * service supplies frames at 10 Hz while music is playing. Only the bitmap's animated layers are
 * redrawn; text and controls are native Glance elements layered over the record and remain upright.
 */
class CircularVisualizerWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PlayerInfoStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        CircularVisualizerDiagnostics.update(id, "awaiting_composition", null)
        provideContent {
            val persisted = currentState<PlayerInfo>()
            val liveFrame = CircularWidgetFrameStore.frameState(id).value
            val playerInfo = liveFrame ?: persisted
            val size = LocalSize.current
            GlanceTheme {
                CircularVisualizerContent(playerInfo, size, context, id)
            }
        }
    }

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        CircularWidgetFrameStore.remove(glanceId)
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
    val hasTrack = playerInfo.songTitle.isNotBlank() ||
        playerInfo.artistName.isNotBlank() ||
        !playerInfo.albumArtUri.isNullOrBlank() ||
        playerInfo.albumArtBitmapData != null
    val circleSize = minOf(size.width.value, size.height.value).coerceAtLeast(96f).dp
    val options = playerInfo.visualizerOptions
    val customization = options.customization

    CircularVisualizerDiagnostics.update(glanceId, "resolving_artwork_palette", playerInfo)
    val artworkColors = remember(playerInfo.albumArtBitmapData, playerInfo.albumArtUri) {
        resolveWidgetArtworkColors(playerInfo.albumArtBitmapData)
    }
    val previousArtworkColors = remember(playerInfo.visualizerTransitionFromArtworkData) {
        resolveWidgetArtworkColors(playerInfo.visualizerTransitionFromArtworkData)
    }

    val profile = remember(
        playerInfo.trackIdentity,
        playerInfo.songTitle,
        playerInfo.artistName,
        playerInfo.albumName,
        playerInfo.visualizerSongGenre
    ) {
        MusicVisualizerEngine.createProfile(
            trackIdentifier = playerInfo.trackIdentity,
            artist = playerInfo.artistName,
            title = playerInfo.songTitle,
            album = playerInfo.albumName,
            genre = playerInfo.visualizerSongGenre
        )
    }
    val previousProfile = remember(
        playerInfo.visualizerTransitionFromTrackIdentity,
        playerInfo.visualizerTransitionFromGenre
    ) {
        playerInfo.visualizerTransitionFromTrackIdentity?.let { identity ->
            MusicVisualizerEngine.createProfile(
                trackIdentifier = identity,
                artist = "",
                title = "",
                genre = playerInfo.visualizerTransitionFromGenre
            )
        }
    }

    val density = context.resources.displayMetrics.density
    val bitmapSize = (circleSize.value * density).roundToInt()
        .coerceIn(SignatureVinylRenderer.MIN_BITMAP_SIZE, SignatureVinylRenderer.MAX_BITMAP_SIZE)

    val currentPalette = MusicVisualizerEngine.paletteFromArtwork(
        profile = profile,
        artworkColors = artworkColors,
        customization = customization,
        artworkInfluence = if (options.artworkColorsEnabled) 1f else 0f
    )
    val uiPalette = previousProfile
        ?.takeIf { playerInfo.visualizerTransitionProgress < 1f }
        ?.let { oldProfile ->
            val oldPalette = MusicVisualizerEngine.paletteFromArtwork(
                profile = oldProfile,
                artworkColors = previousArtworkColors,
                customization = customization,
                artworkInfluence = if (options.artworkColorsEnabled) 1f else 0f
            )
            val raw = playerInfo.visualizerTransitionProgress.coerceIn(0f, 1f)
            MusicVisualizerEngine.interpolatePalette(
                oldPalette,
                currentPalette,
                raw * raw * (3f - 2f * raw)
            )
        }
        ?: currentPalette

    CircularVisualizerDiagnostics.update(glanceId, "generating_signature_vinyl_bitmap", playerInfo)
    val visualizerBitmap = remember(
        profile,
        previousProfile,
        playerInfo.songTitle,
        playerInfo.artistName,
        playerInfo.isPlaying,
        hasTrack,
        options,
        playerInfo.albumArtBitmapData,
        playerInfo.visualizerTransitionFromArtworkData,
        playerInfo.animationElapsedMs,
        playerInfo.spectrumElapsedMs,
        playerInfo.artworkRotationDegrees,
        playerInfo.visualizerAudioBands,
        playerInfo.visualizerTransitionProgress,
        artworkColors,
        previousArtworkColors,
        bitmapSize
    ) {
        SignatureVinylRenderer.render(
            profile = profile,
            isPlaying = playerInfo.isPlaying,
            hasTrack = hasTrack,
            elapsedSeconds = playerInfo.animationElapsedMs / 1000f,
            spectrumElapsedSeconds = playerInfo.spectrumElapsedMs / 1000f,
            artworkBytes = playerInfo.albumArtBitmapData,
            previousArtworkBytes = playerInfo.visualizerTransitionFromArtworkData,
            artworkRotationDegrees = playerInfo.artworkRotationDegrees,
            audioBands = playerInfo.visualizerAudioBands?.toFloatArray(),
            previousProfile = previousProfile,
            transitionProgress = playerInfo.visualizerTransitionProgress,
            artworkColors = artworkColors,
            previousArtworkColors = previousArtworkColors,
            customization = customization,
            options = options,
            bitmapSize = bitmapSize
        )
    }

    val openAppAction = actionStartActivity<MainActivity>()
    val tapAction = openAppAction
    val expandedLayout = widgetShowsSongText(circleSize.value)
    val showThreeControls = widgetShowsThreeControls(circleSize.value, hasTrack)
    val volumeAction = remember(uiPalette) {
        androidx.glance.appwidget.action.actionStartActivity(
            ArcVolumeActivity.createIntent(context, uiPalette)
        )
    }
    val titleSp = (circleSize.value * 0.030f).coerceIn(8f, 14f).sp
    val artistSp = (circleSize.value * 0.019f).coerceIn(6f, 9.5f).sp
    val titleTextColor = Color(uiPalette.text)
    val artistTextColor = Color(
        MusicVisualizerEngine.blendArgb(uiPalette.text, uiPalette.background, 0.28f)
    )
    val titleWidth = circleSize * 0.66f
    val fontScale = context.resources.configuration.fontScale.coerceIn(0.8f, 1.4f)
    val title = fitWidgetTitle(
        cleanWidgetTitle(playerInfo.songTitle),
        maxChars = maxTitleChars(titleWidth.value, titleSp.value * fontScale, minimum = 12)
    )
    val artist = fitWidgetTitle(
        playerInfo.artistName.trim(),
        maxChars = maxTitleChars(titleWidth.value, artistSp.value * fontScale, minimum = 14)
    )

    CircularVisualizerDiagnostics.update(glanceId, "building_signature_vinyl_layout", playerInfo)

    Box(
        modifier = GlanceModifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = GlanceModifier.size(circleSize),
            contentAlignment = Alignment.TopCenter
        ) {
            Image(
                provider = ImageProvider(visualizerBitmap),
                contentDescription = context.getString(R.string.circular_visualizer_widget_desc),
                modifier = GlanceModifier
                    .fillMaxSize()
                    .clickable(tapAction),
                contentScale = ContentScale.Fit
            )

            // Glance/RemoteViews cannot receive a continuous upper-arc drag. Tapping the top of
            // the vinyl ring therefore opens a lightweight in-app arc dial for the same gesture.
            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .padding(top = circleSize * 0.035f),
                contentAlignment = Alignment.TopCenter
            ) {
                Image(
                    provider = ImageProvider(R.drawable.widget_volume_touch_target),
                    contentDescription = context.getString(R.string.arc_volume_widget_entry_desc),
                    modifier = GlanceModifier
                        .width(circleSize * 0.62f)
                        .height(circleSize * 0.26f)
                        .clickable(volumeAction),
                    contentScale = ContentScale.Fit
                )
            }

            if (expandedLayout && hasTrack && title.isNotBlank()) {
                Column(
                    modifier = GlanceModifier
                        .width(titleWidth)
                        .padding(top = circleSize * 0.594f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = title,
                        maxLines = 1,
                        style = TextStyle(
                            color = ColorProvider(titleTextColor),
                            fontSize = titleSp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    )
                    if (artist.isNotBlank()) {
                        Text(
                            text = artist,
                            maxLines = 1,
                            style = TextStyle(
                                color = ColorProvider(artistTextColor),
                                fontSize = artistSp,
                                textAlign = TextAlign.Center
                            )
                        )
                    }
                }
            }

            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .padding(
                        top = circleSize * when {
                            expandedLayout -> 0.666f
                            showThreeControls -> 0.602f
                            else -> 0.660f
                        }
                    ),
                contentAlignment = Alignment.TopCenter
            ) {
                if (showThreeControls) {
                    val touchSize = circleSize * if (expandedLayout) 0.120f else 0.155f
                    val visualSize = touchSize * if (expandedLayout) 0.84f else 0.74f
                    val iconSize = visualSize * if (expandedLayout) 0.50f else 0.52f
                    val gap = circleSize * 0.005f
                    val playColor = Color(uiPalette.control)
                    val playIcon = Color(uiPalette.backgroundDeep)
                    val skipBackground = Color(
                        MusicVisualizerEngine.blendArgb(
                            uiPalette.backgroundDeep,
                            uiPalette.background,
                            0.40f
                        )
                    )
                    val skipOutline = Color(
                        MusicVisualizerEngine.blendArgb(
                            uiPalette.background,
                            uiPalette.highlight,
                            0.34f
                        )
                    )
                    val skipIcon = Color(uiPalette.text)

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        TurntableIconControl(
                            action = actionRunCallback<PlayerControlActionCallback>(
                                actionParametersOf(PlayerActions.key to PlayerActions.PREVIOUS)
                            ),
                            touchSize = touchSize,
                            visualSize = visualSize,
                            iconSize = iconSize,
                            iconProvider = ImageProvider(R.drawable.rounded_skip_previous_filled_24),
                            backgroundColor = ColorProvider(skipBackground),
                            outlineColor = ColorProvider(skipOutline),
                            iconColor = ColorProvider(skipIcon),
                            contentDescription = context.getString(R.string.previous_track)
                        )
                        Spacer(modifier = GlanceModifier.width(gap))
                        TurntableIconControl(
                            action = actionRunCallback<PlayerControlActionCallback>(
                                actionParametersOf(PlayerActions.key to PlayerActions.PLAY_PAUSE)
                            ),
                            touchSize = touchSize,
                            visualSize = visualSize,
                            iconSize = iconSize,
                            iconProvider = ImageProvider(
                                if (playerInfo.isPlaying) {
                                    R.drawable.rounded_pause_filled_24
                                } else {
                                    R.drawable.rounded_play_arrow_filled_24
                                }
                            ),
                            backgroundColor = ColorProvider(playColor),
                            outlineColor = ColorProvider(
                                Color(MusicVisualizerEngine.blendArgb(uiPalette.control, Color.White.toArgb(), 0.35f))
                            ),
                            iconColor = ColorProvider(playIcon),
                            contentDescription = context.getString(
                                if (playerInfo.isPlaying) R.string.cd_pause else R.string.cd_play
                            )
                        )
                        Spacer(modifier = GlanceModifier.width(gap))
                        TurntableIconControl(
                            action = actionRunCallback<PlayerControlActionCallback>(
                                actionParametersOf(PlayerActions.key to PlayerActions.NEXT)
                            ),
                            touchSize = touchSize,
                            visualSize = visualSize,
                            iconSize = iconSize,
                            iconProvider = ImageProvider(R.drawable.rounded_skip_next_filled_24),
                            backgroundColor = ColorProvider(skipBackground),
                            outlineColor = ColorProvider(skipOutline),
                            iconColor = ColorProvider(skipIcon),
                            contentDescription = context.getString(R.string.next_track)
                        )
                    }
                } else {
                    val touchSize = circleSize * 0.150f
                    val visualSize = touchSize * 0.80f
                    val iconSize = visualSize * 0.46f
                    TurntableIconControl(
                        action = if (hasTrack) {
                            actionRunCallback<PlayerControlActionCallback>(
                                actionParametersOf(PlayerActions.key to PlayerActions.PLAY_PAUSE)
                            )
                        } else {
                            actionStartActivity<MainActivity>()
                        },
                        touchSize = touchSize,
                        visualSize = visualSize,
                        iconSize = iconSize,
                        iconProvider = ImageProvider(
                            if (hasTrack && playerInfo.isPlaying) {
                                R.drawable.rounded_pause_filled_24
                            } else {
                                R.drawable.rounded_play_arrow_filled_24
                            }
                        ),
                        backgroundColor = ColorProvider(Color(uiPalette.control)),
                        outlineColor = ColorProvider(
                            Color(MusicVisualizerEngine.blendArgb(uiPalette.control, Color.White.toArgb(), 0.35f))
                        ),
                        iconColor = ColorProvider(Color(uiPalette.backgroundDeep)),
                        contentDescription = context.getString(
                            if (hasTrack && playerInfo.isPlaying) R.string.cd_pause else R.string.cd_play
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun TurntableIconControl(
    action: Action,
    touchSize: Dp,
    visualSize: Dp,
    iconSize: Dp,
    iconProvider: ImageProvider,
    backgroundColor: ColorProvider,
    outlineColor: ColorProvider?,
    iconColor: ColorProvider,
    contentDescription: String
) {
    Box(
        modifier = GlanceModifier
            .size(touchSize)
            .clickable(action),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = GlanceModifier
                .size(visualSize)
                .background(outlineColor ?: backgroundColor)
                .cornerRadius(visualSize / 2),
            contentAlignment = Alignment.Center
        ) {
            val inset = if (outlineColor != null) 1.5.dp else 0.dp
            val innerSize = (visualSize - inset * 2).coerceAtLeast(18.dp)
            Box(
                modifier = GlanceModifier
                    .size(innerSize)
                    .background(backgroundColor)
                    .cornerRadius(innerSize / 2),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    provider = iconProvider,
                    contentDescription = contentDescription,
                    modifier = GlanceModifier.size(iconSize),
                    colorFilter = ColorFilter.tint(iconColor)
                )
            }
        }
    }
}

internal const val WIDGET_ERROR_TAG = "FRMUSICWidgetError"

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
                "hasTitle=${it.songTitle.isNotBlank()}, artworkBytes=${it.albumArtBitmapData?.size ?: 0}, " +
                "hasArtworkUri=${!it.albumArtUri.isNullOrBlank()}, " +
                "palettePreset=${it.visualizerOptions.customization.preset}"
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

/**
 * Preserved from the original widget after the cleanWidgetTitle() composition failure.
 * Missing or blank titles safely fall back to an empty string.
 */
internal fun cleanWidgetTitle(title: String): String {
    var cleaned = title.trim()
    WIDGET_TITLE_PREFIXES.forEach { cleaned = cleaned.replace(it, "") }
    return cleaned.trim().ifBlank { title.trim() }
}

/** Controlled ellipsis for the Glance Text element, which has no overflow property. */
internal fun fitWidgetTitle(title: String, maxChars: Int): String {
    val clean = title.trim()
    if (clean.isEmpty()) return ""
    val safeMax = maxChars.coerceAtLeast(2)
    if (clean.length <= safeMax) return clean
    return clean.take(safeMax - 1).trimEnd() + "…"
}

internal fun maxTitleChars(widthDp: Float, fontSp: Float, minimum: Int = 10): Int {
    if (widthDp <= 0f || fontSp <= 0f) return minimum
    return (widthDp / (fontSp * 0.56f)).toInt().coerceAtLeast(minimum)
}

/** Previous/Next are always present once the widget has enough room, even in compact mode. */
internal fun widgetShowsThreeControls(circleSizeDp: Float, hasTrack: Boolean): Boolean =
    hasTrack && circleSizeDp >= 150f

/** Song text only appears when the expanded composition has vertical room for it. */
internal fun widgetShowsSongText(circleSizeDp: Float): Boolean = circleSizeDp >= 260f
