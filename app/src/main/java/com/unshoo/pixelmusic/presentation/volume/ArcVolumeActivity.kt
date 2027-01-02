package com.unshoo.pixelmusic.presentation.volume

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unshoo.pixelmusic.R
import com.unshoo.pixelmusic.data.model.GestureVolumeSettings
import com.unshoo.pixelmusic.data.model.VisualizerCustomization
import com.unshoo.pixelmusic.data.preferences.UserPreferencesRepository
import com.unshoo.pixelmusic.data.preferences.VisualizerSettings
import com.unshoo.pixelmusic.data.service.MediaVolumeController
import com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngine
import com.unshoo.pixelmusic.data.visualizer.VisualizerPalette
import com.unshoo.pixelmusic.presentation.components.ArcVolumeEntryPoint
import com.unshoo.pixelmusic.presentation.components.rememberArcVolumeDependencies
import com.unshoo.pixelmusic.ui.glancewidget.WidgetUpdateReceiver
import com.unshoo.pixelmusic.ui.theme.PixelPlayerTheme
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min

private object ArcVolumeExtras {
    const val BACKGROUND = "arc_volume.background"
    const val BACKGROUND_DEEP = "arc_volume.background_deep"
    const val PRIMARY = "arc_volume.primary"
    const val SECONDARY = "arc_volume.secondary"
    const val HIGHLIGHT = "arc_volume.highlight"
    const val RING = "arc_volume.ring"
    const val CONTROL = "arc_volume.control"
    const val TEXT = "arc_volume.text"
}

/**
 * Lightweight translucent surface opened by tapping the upper ring of the Glance widget.
 *
 * Android home-screen widgets (RemoteViews/Glance) cannot receive a continuous semicircular drag
 * path. They do support a normal tap action, so the widget's upper ring opens this activity. The
 * activity hosts one independent two-arc control surface: the outer upper arc drives the system
 * media stream through [MediaVolumeController] and the inner lower arc selects the visualizer
 * hue, persisted through [UserPreferencesRepository]. The same volume recognizer is embedded in
 * Now Playing; the manual hue is applied by the shared palette engine to both the widget and the
 * in-app visualizer.
 */
class ArcVolumeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        val palette = ArcVolumePalette.fromIntent(intent)
        setContent {
            PixelPlayerTheme(darkTheme = true) {
                val context = LocalContext.current
                val (controller, gestureSettings) = rememberArcVolumeDependencies()
                val entryPoint = remember(context) {
                    EntryPointAccessors.fromApplication(
                        context.applicationContext,
                        ArcVolumeEntryPoint::class.java
                    )
                }
                val repository = remember(entryPoint) { entryPoint.userPreferencesRepository() }
                // Keep the panel closed until the persisted visualizer state has been read, so a
                // baseline captured for gesture cancellation is never the in-memory default.
                val visualizerSettings: VisualizerSettings? by repository.visualizerSettingsFlow
                    .collectAsStateWithLifecycle(initialValue = null)
                val loaded = visualizerSettings
                if (loaded == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.58f))
                    )
                } else {
                    ArcDualControlScreen(
                        controller = controller,
                        gestureSettings = gestureSettings,
                        visualizerSettings = loaded,
                        palette = palette,
                        repository = repository,
                        onDismiss = { finish() }
                    )
                }
            }
        }
    }

    companion object {
        /** Builds the explicit widget tap intent, carrying the current widget palette across. */
        fun createIntent(context: Context, palette: VisualizerPalette): Intent =
            Intent(context, ArcVolumeActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
                putExtra(ArcVolumeExtras.BACKGROUND, palette.background)
                putExtra(ArcVolumeExtras.BACKGROUND_DEEP, palette.backgroundDeep)
                putExtra(ArcVolumeExtras.PRIMARY, palette.primary)
                putExtra(ArcVolumeExtras.SECONDARY, palette.secondary)
                putExtra(ArcVolumeExtras.HIGHLIGHT, palette.highlight)
                putExtra(ArcVolumeExtras.RING, palette.ring)
                putExtra(ArcVolumeExtras.CONTROL, palette.control)
                putExtra(ArcVolumeExtras.TEXT, palette.text)
            }
    }
}

private object ArcVolumePalette {
    fun fromIntent(intent: Intent?): VisualizerPalette {
        val fallback = MusicVisualizerEngine.defaultPalette()
        fun color(name: String, fallbackColor: Int): Int =
            intent?.getIntExtra(name, fallbackColor)?.takeIf { it != 0 } ?: fallbackColor

        return VisualizerPalette(
            primary = color(ArcVolumeExtras.PRIMARY, fallback.primary),
            secondary = color(ArcVolumeExtras.SECONDARY, fallback.secondary),
            highlight = color(ArcVolumeExtras.HIGHLIGHT, fallback.highlight),
            ring = color(ArcVolumeExtras.RING, fallback.ring),
            control = color(ArcVolumeExtras.CONTROL, fallback.control),
            background = color(ArcVolumeExtras.BACKGROUND, fallback.background),
            backgroundDeep = color(ArcVolumeExtras.BACKGROUND_DEEP, fallback.backgroundDeep),
            text = color(ArcVolumeExtras.TEXT, fallback.text),
            ink = fallback.ink,
            warmAngleDegrees = fallback.warmAngleDegrees
        )
    }
}

/** The persisted visual state captured when a colour drag begins, for exact cancellation. */
private data class ColorBaseline(
    val customization: VisualizerCustomization,
    val artworkColorsEnabled: Boolean
)

/** A coalesced write to the shared visualizer preferences. */
private sealed interface DualPaletteTarget {
    fun applyTo(settings: VisualizerSettings): VisualizerSettings

    data class ManualHue(val hueDegrees: Float) : DualPaletteTarget {
        override fun applyTo(settings: VisualizerSettings): VisualizerSettings =
            settings.copy(
                customization = settings.customization.copy(
                    preset = VisualizerCustomization.PRESET_MANUAL_HUE,
                    manualHueDegrees = hueDegrees
                )
            )
    }

    data class Restore(
        val customization: VisualizerCustomization,
        val artworkColorsEnabled: Boolean
    ) : DualPaletteTarget {
        override fun applyTo(settings: VisualizerSettings): VisualizerSettings =
            settings.copy(
                customization = customization,
                artworkColorsEnabled = artworkColorsEnabled
            )
    }

    /**
     * Automatic means the artwork-derived palette is actually active, so the reset also restores
     * the artwork-colour influence even if it had been switched off in the visualizer studio.
     */
    data object Automatic : DualPaletteTarget {
        override fun applyTo(settings: VisualizerSettings): VisualizerSettings =
            settings.copy(
                artworkColorsEnabled = true,
                customization = settings.customization.copy(
                    preset = VisualizerCustomization.PRESET_AUTO
                )
            )
    }
}

/**
 * Serialises colour writes without blocking pointer input and without a DataStore write per
 * touch sample.
 *
 * Every request updates the single latest target and wakes a conflated channel. The writer loop
 * applies the latest target (at most one write per [WRITE_INTERVAL_MS]) and a request flagged
 * `flushNow` commits immediately from the gesture-end callback. Because a write always reads the
 * latest target under the mutex, an older preview can never overwrite a newer committed hue or
 * an Automatic reset. Identical consecutive targets are skipped.
 */
private class DualArcPalettePersister(
    private val repository: UserPreferencesRepository,
    private val onPersisted: () -> Unit
) {
    private val latestTarget = AtomicReference<DualPaletteTarget?>(null)
    private val lastWritten = AtomicReference<DualPaletteTarget?>(null)
    private val mutex = Mutex()
    private val requests = Channel<Unit>(Channel.CONFLATED)

    fun request(target: DualPaletteTarget, flushNow: Boolean, scope: kotlinx.coroutines.CoroutineScope) {
        latestTarget.set(target)
        requests.trySend(Unit)
        if (flushNow) {
            scope.launch { commitLatest() }
        }
    }

    suspend fun run() {
        for (ignored in requests) {
            commitLatest()
            // Coalesce the touch samples that arrive during this pause into the next write.
            delay(WRITE_INTERVAL_MS)
        }
    }

    private suspend fun commitLatest() {
        mutex.withLock {
            val target = latestTarget.get() ?: return
            if (target == lastWritten.get()) return
            repository.updateVisualizerSettings { settings -> target.applyTo(settings) }
            lastWritten.set(target)
            onPersisted()
        }
    }

    private companion object {
        const val WRITE_INTERVAL_MS = 110L
    }
}

@Composable
private fun ArcDualControlScreen(
    controller: MediaVolumeController,
    gestureSettings: GestureVolumeSettings,
    visualizerSettings: VisualizerSettings,
    palette: VisualizerPalette,
    repository: UserPreferencesRepository,
    onDismiss: () -> Unit
) {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val liveHue = remember { mutableStateOf<Float?>(null) }
    val baseline = remember { AtomicReference<ColorBaseline?>(null) }
    val latestSettings = rememberUpdatedState(visualizerSettings)
    val persister = remember(repository) {
        DualArcPalettePersister(repository) {
            // The widget may outlive this activity and the playback service. Ask it to refresh
            // through the existing settings broadcast so the real widget picks up the colour.
            appContext.sendBroadcast(
                Intent(appContext, WidgetUpdateReceiver::class.java).apply {
                    action = WidgetUpdateReceiver.ACTION_VISUALIZER_SETTINGS_CHANGED
                }
            )
        }
    }
    LaunchedEffect(persister) {
        persister.run()
    }

    val scrimInteraction = remember { MutableInteractionSource() }
    val dialInteraction = remember { MutableInteractionSource() }
    val dialDescription = stringResource(R.string.arc_dual_dial_description)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.58f))
            .clickable(
                interactionSource = scrimInteraction,
                indication = null,
                onClick = onDismiss
            )
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            // Slightly larger than v4.6's volume-only dial: both arcs and their readouts need
            // comfortable breathing room on a phone held in one hand.
            val side = minOf(maxWidth * 0.94f, maxHeight * 0.74f, 440.dp)
            Box(
                modifier = Modifier
                    .size(side)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = dialInteraction,
                        indication = null,
                        onClick = {}
                    )
                    .testTag(DUAL_ARC_DIAL_TEST_TAG)
                    .semantics { contentDescription = dialDescription }
            ) {
                DualArcControlLayer(
                    modifier = Modifier.fillMaxSize(),
                    controller = controller,
                    gestureSettings = gestureSettings,
                    customization = visualizerSettings.customization,
                    palette = palette,
                    liveHue = liveHue,
                    onColorGestureStart = {
                        val current = latestSettings.value
                        baseline.set(
                            ColorBaseline(
                                customization = current.customization,
                                artworkColorsEnabled = current.artworkColorsEnabled
                            )
                        )
                    },
                    onColorPreview = { hue ->
                        liveHue.value = hue
                        persister.request(
                            target = DualPaletteTarget.ManualHue(hue),
                            flushNow = false,
                            scope = scope
                        )
                    },
                    onColorCommit = { hue ->
                        liveHue.value = hue
                        persister.request(
                            target = DualPaletteTarget.ManualHue(hue),
                            flushNow = true,
                            scope = scope
                        )
                    },
                    onColorCancel = {
                        // Revert both the local preview and anything the coalescing writer may
                        // already have persisted during this gesture.
                        liveHue.value = null
                        baseline.getAndSet(null)?.let { captured ->
                            persister.request(
                                target = DualPaletteTarget.Restore(
                                    customization = captured.customization,
                                    artworkColorsEnabled = captured.artworkColorsEnabled
                                ),
                                flushNow = true,
                                scope = scope
                            )
                        }
                    },
                    onAutomatic = {
                        liveHue.value = null
                        baseline.set(null)
                        persister.request(
                            target = DualPaletteTarget.Automatic,
                            flushNow = true,
                            scope = scope
                        )
                    }
                )
            }
        }

        Text(
            text = stringResource(R.string.arc_volume_dismiss_hint),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 26.dp),
            color = Color.White.copy(alpha = 0.64f),
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
    }
}

/** Stable handle for the on-device Compose tests of the dual-arc surface. */
const val DUAL_ARC_DIAL_TEST_TAG = "dual_arc_dial"
