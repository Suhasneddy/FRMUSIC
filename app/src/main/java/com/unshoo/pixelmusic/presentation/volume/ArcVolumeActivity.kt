package com.unshoo.pixelmusic.presentation.volume

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unshoo.pixelmusic.R
import com.unshoo.pixelmusic.data.model.GestureVolumeSettings
import com.unshoo.pixelmusic.data.service.MediaVolumeController
import com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngine
import com.unshoo.pixelmusic.data.visualizer.VisualizerPalette
import com.unshoo.pixelmusic.presentation.components.ArcVolumeGestureLayer
import com.unshoo.pixelmusic.presentation.components.rememberArcVolumeDependencies
import com.unshoo.pixelmusic.ui.theme.PixelPlayerTheme
import kotlinx.coroutines.delay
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
 * path. They do support a normal tap action, so the widget's upper ring opens this activity and
 * the exact same arc recognizer runs here. Both surfaces share the system media-stream volume and
 * the persisted [GestureVolumeSettings].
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
                val (controller, settings) = rememberArcVolumeDependencies()
                if (settings.enabled) {
                    ArcVolumeDialScreen(
                        controller = controller,
                        settings = settings,
                        palette = palette,
                        onDismiss = { finish() }
                    )
                } else {
                    LaunchedEffect(Unit) {
                        delay(80L)
                        finish()
                    }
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

@Composable
private fun ArcVolumeDialScreen(
    controller: MediaVolumeController,
    settings: GestureVolumeSettings,
    palette: VisualizerPalette,
    onDismiss: () -> Unit
) {
    val volume by controller.volume.collectAsStateWithLifecycle()
    var gestureActive by remember { mutableStateOf(false) }
    var completedGestures by remember { mutableIntStateOf(0) }
    val scrimInteraction = remember { MutableInteractionSource() }

    LaunchedEffect(gestureActive, completedGestures) {
        if (!gestureActive && completedGestures > 0) {
            delay(1_150L)
            onDismiss()
        }
    }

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
            val side = minOf(maxWidth * 0.92f, maxHeight * 0.70f, 430.dp)
            val dialInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(side)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = dialInteraction,
                        indication = null,
                        onClick = {}
                    )
                    .semantics {
                        contentDescription = "Volume dial. Slide along the upper arc to adjust volume."
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val radius = min(size.width, size.height) / 2f
                    if (radius <= 0f) return@Canvas
                    val centre = Offset(size.width / 2f, size.height / 2f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(
                                    MusicVisualizerEngine.blendArgb(
                                        palette.background,
                                        palette.primary,
                                        0.18f
                                    )
                                ),
                                Color(palette.background),
                                Color(palette.backgroundDeep)
                            ),
                            center = Offset(centre.x, centre.y - radius * 0.10f),
                            radius = radius * 0.97f
                        ),
                        radius = radius * 0.96f,
                        center = centre
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.16f),
                        radius = radius * 0.946f,
                        center = centre,
                        style = Stroke(width = radius * 0.0028f)
                    )
                    drawCircle(
                        color = Color(palette.ring).copy(alpha = 0.75f),
                        radius = radius * MusicVisualizerEngine.RING_RADIUS_FRACTION,
                        center = centre,
                        style = Stroke(
                            width = radius * MusicVisualizerEngine.RING_STROKE_FRACTION
                        )
                    )
                    drawCircle(
                        color = Color(palette.ring).copy(alpha = 0.10f),
                        radius = radius * MusicVisualizerEngine.RING_RADIUS_FRACTION,
                        center = centre,
                        style = Stroke(width = radius * 0.055f)
                    )
                    // Subtle inner groove keeps the dial visually connected to the vinyl player.
                    drawCircle(
                        color = Color(palette.primary).copy(alpha = 0.22f),
                        radius = radius * 0.62f,
                        center = centre,
                        style = Stroke(width = radius * 0.004f)
                    )
                }

                ArcVolumeGestureLayer(
                    palette = palette,
                    settings = settings,
                    volume = volume,
                    volumeProvider = { controller.volume.value },
                    onVolumeChange = { controller.setVolume(it) },
                    modifier = Modifier.fillMaxSize(),
                    enabled = settings.enabled,
                    alwaysShowIndicator = true,
                    indicatorOffsetFraction = -0.03f,
                    readoutCompact = false,
                    onGestureActiveChanged = { gestureActive = it },
                    onGestureCompleted = { completedGestures += 1 }
                )

                if (!settings.indicatorEnabled) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = null,
                            tint = Color(palette.highlight),
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = stringResource(R.string.arc_volume_static_label),
                            color = Color(palette.text),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.arc_volume_gesture_hint),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = side * 0.075f + 68.dp, start = 32.dp, end = 32.dp),
                    color = Color(palette.text).copy(alpha = 0.76f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = side * 0.075f),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DialStepButton(
                        icon = Icons.AutoMirrored.Rounded.VolumeDown,
                        contentDescription = stringResource(R.string.arc_volume_decrease),
                        palette = palette,
                        onClick = { controller.adjustBySteps(-1) }
                    )
                    DialStepButton(
                        icon = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = stringResource(R.string.arc_volume_increase),
                        palette = palette,
                        onClick = { controller.adjustBySteps(1) }
                    )
                }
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

@Composable
private fun DialStepButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    palette: VisualizerPalette,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        shape = CircleShape,
        color = Color(palette.backgroundDeep).copy(alpha = 0.82f),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color(palette.text),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}
