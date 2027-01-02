package com.unshoo.pixelmusic.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unshoo.pixelmusic.R
import com.unshoo.pixelmusic.data.model.GestureVolumeSettings
import com.unshoo.pixelmusic.data.model.arcVolumeTargetFraction
import com.unshoo.pixelmusic.data.preferences.UserPreferencesRepository
import com.unshoo.pixelmusic.data.service.MediaVolumeController
import com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngine
import com.unshoo.pixelmusic.data.visualizer.VisualizerPalette
import com.unshoo.pixelmusic.data.volume.ArcVolumeGesturePhase
import com.unshoo.pixelmusic.data.volume.ArcVolumeGestureRecognizer
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Upper arc position of the permanent outer ring. The volume highlight rides over this ring. */
private const val ARC_VOLUME_RADIUS_FRACTION = MusicVisualizerEngine.RING_RADIUS_FRACTION

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ArcVolumeEntryPoint {
    fun mediaVolumeController(): MediaVolumeController
    fun userPreferencesRepository(): UserPreferencesRepository
}

@Composable
internal fun rememberArcVolumeDependencies(): Pair<MediaVolumeController, GestureVolumeSettings> {
    val context = LocalContext.current.applicationContext
    val entryPoint = remember(context) {
        EntryPointAccessors.fromApplication(context, ArcVolumeEntryPoint::class.java)
    }
    val controller = remember(entryPoint) { entryPoint.mediaVolumeController() }
    val settings: GestureVolumeSettings by entryPoint.userPreferencesRepository()
        .gestureVolumeSettingsFlow
        .collectAsStateWithLifecycle(initialValue = GestureVolumeSettings())
    return controller to settings
}

/**
 * Transparent upper-arc gesture surface for Now Playing.
 *
 * Only a touch that starts in the upper annulus is claimed; its down event is consumed immediately
 * so the album carousel / sheet drag does not steal the dedicated dial. All other touches pass
 * through untouched. Feedback is drawn independently over the stationary outer ring and never
 * changes the vinyl, tonearm or radial spectrum geometry.
 */
@Composable
fun ArcVolumeGestureOverlay(
    modifier: Modifier = Modifier,
    palette: VisualizerPalette,
    enabled: Boolean = true,
    alwaysShowIndicator: Boolean = false,
    indicatorOffsetFraction: Float = -0.36f,
    readoutCompact: Boolean = true,
    onGestureActiveChanged: (Boolean) -> Unit = {},
    onGestureCompleted: () -> Unit = {}
) {
    val (controller, settings) = rememberArcVolumeDependencies()
    val volume by controller.volume.collectAsStateWithLifecycle()
    LaunchedEffect(controller) {
        controller.refresh()
    }
    ArcVolumeGestureLayer(
        modifier = modifier,
        palette = palette,
        settings = settings,
        volume = volume,
        volumeProvider = { controller.volume.value },
        onVolumeChange = { controller.setVolume(it) },
        enabled = enabled,
        alwaysShowIndicator = alwaysShowIndicator,
        indicatorOffsetFraction = indicatorOffsetFraction,
        readoutCompact = readoutCompact,
        onGestureActiveChanged = onGestureActiveChanged,
        onGestureCompleted = onGestureCompleted
    )
}

/**
 * Shared gesture + feedback layer. [AlwaysShowIndicator] is used by the dedicated widget volume
 * surface; Now Playing fades it in on pointer-down and fades it out shortly after release.
 */
@Composable
internal fun ArcVolumeGestureLayer(
    palette: VisualizerPalette,
    settings: GestureVolumeSettings,
    volume: Float,
    volumeProvider: () -> Float,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    alwaysShowIndicator: Boolean = false,
    indicatorOffsetFraction: Float = -0.36f,
    readoutCompact: Boolean = true,
    onGestureActiveChanged: (Boolean) -> Unit = {},
    onGestureCompleted: () -> Unit = {}
) {
    var gestureActive by remember { mutableStateOf(false) }
    val feedbackAlpha = remember(alwaysShowIndicator) {
        Animatable(if (alwaysShowIndicator && settings.indicatorEnabled) 1f else 0f)
    }
    LaunchedEffect(gestureActive, alwaysShowIndicator, settings.indicatorEnabled) {
        val target = when {
            !settings.indicatorEnabled -> 0f
            alwaysShowIndicator -> 1f
            gestureActive -> 1f
            else -> 0f
        }
        if (target == 1f) {
            feedbackAlpha.animateTo(1f, tween(durationMillis = 150))
        } else {
            feedbackAlpha.animateTo(0f, tween(durationMillis = 520))
        }
    }

    val haptic = LocalHapticFeedback.current
    val currentSettings = rememberUpdatedState(settings)
    val currentVolumeProvider = rememberUpdatedState(volumeProvider)
    val currentOnVolumeChange = rememberUpdatedState(onVolumeChange)
    val currentOnActive = rememberUpdatedState(onGestureActiveChanged)
    val currentOnCompleted = rememberUpdatedState(onGestureCompleted)
    val currentHaptic = rememberUpdatedState(haptic)
    val currentEnabled = enabled && settings.enabled

    BoxWithConstraints(modifier = modifier) {
        val side = minOf(maxWidth, maxHeight)
        Box(
            modifier = Modifier
                .size(side)
                .align(Alignment.Center)
                .pointerInput(currentEnabled) {
                    if (!currentEnabled) return@pointerInput
                    awaitEachGesture {
                        val recognizer = ArcVolumeGestureRecognizer()
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val width = size.width.toFloat()
                        val height = size.height.toFloat()
                        val viewRadius = min(width, height) / 2f
                        val start = recognizer.onDown(
                            x = down.position.x,
                            y = down.position.y,
                            centerX = width / 2f,
                            centerY = height / 2f,
                            viewRadius = viewRadius,
                            touchSlopPx = viewConfiguration.touchSlop,
                            pointerCount = 1
                        )
                        if (start.phase != ArcVolumeGesturePhase.TRACKING) {
                            return@awaitEachGesture
                        }
                        down.consume()

                        val baselineVolume = currentVolumeProvider.value().coerceIn(0f, 1f)
                        var recognised = false
                        var lastHapticBucket = Int.MIN_VALUE
                        var lastHapticAtLimit = false
                        gestureActive = true
                        currentOnActive.value(true)
                        try {
                            var finished = false
                            while (!finished) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val pressed = event.changes.filter { it.pressed }
                                // Once the upper arc has claimed a finger, keep the rest of that
                                // gesture away from the carousel and sheet handle.
                                event.changes.forEach { it.consume() }
                                if (pressed.isEmpty()) {
                                    val up = recognizer.onUp()
                                    if (up.phase == ArcVolumeGesturePhase.COMPLETED) {
                                        currentOnCompleted.value()
                                    }
                                    finished = true
                                    break
                                }
                                if (pressed.size > 1) {
                                    recognizer.onCancel()
                                    if (recognised) {
                                        currentOnVolumeChange.value(baselineVolume)
                                    }
                                    recognised = false
                                    finished = true
                                    break
                                }

                                val snapshot = recognizer.onMove(
                                    x = pressed.first().position.x,
                                    y = pressed.first().position.y,
                                    pointerCount = pressed.size
                                )
                                when (snapshot.phase) {
                                    ArcVolumeGesturePhase.CANCELLED -> {
                                        if (recognised) {
                                            currentOnVolumeChange.value(baselineVolume)
                                        }
                                        recognised = false
                                        finished = true
                                    }
                                    ArcVolumeGesturePhase.RECOGNIZED,
                                    ArcVolumeGesturePhase.COMPLETED -> {
                                        val liveSettings = currentSettings.value
                                        val target = arcVolumeTargetFraction(
                                            baselineVolume = baselineVolume,
                                            signedGestureFraction = snapshot.signedFraction,
                                            settings = liveSettings
                                        )
                                        if (liveSettings.enabled &&
                                            (target != currentVolumeProvider.value() || !recognised)
                                        ) {
                                            currentOnVolumeChange.value(target)
                                        }
                                        if (liveSettings.hapticsEnabled) {
                                            val bucket = (target * 20f).roundToInt().coerceIn(0, 20)
                                            val atLimit = target <= 0f || target >= 1f
                                            if (!recognised ||
                                                bucket != lastHapticBucket ||
                                                (atLimit && !lastHapticAtLimit)
                                            ) {
                                                currentHaptic.value.performHapticFeedback(
                                                    HapticFeedbackType.TextHandleMove
                                                )
                                            }
                                            lastHapticBucket = bucket
                                            lastHapticAtLimit = atLimit
                                        }
                                        recognised = true
                                    }
                                    else -> Unit
                                }
                            }
                        } finally {
                            gestureActive = false
                            currentOnActive.value(false)
                        }
                    }
                }
        ) {
            if (settings.indicatorEnabled) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val radius = min(size.width, size.height) / 2f
                    if (radius <= 0f) return@Canvas
                    val alpha = feedbackAlpha.value.coerceIn(0f, 1f)
                    if (alpha <= 0.001f) return@Canvas
                    val volumeFraction = volume.coerceIn(0f, 1f)
                    drawArcVolumeFeedback(
                        palette = palette,
                        radius = radius,
                        volumeFraction = volumeFraction,
                        alpha = alpha,
                        showKnob = gestureActive
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    VolumeReadout(
                        palette = palette,
                        volumeFraction = volume,
                        modifier = Modifier
                            .offset(y = (side / 2f) * indicatorOffsetFraction)
                            .graphicsLayer {
                                alpha = feedbackAlpha.value.coerceIn(0f, 1f)
                                val indicatorAlpha = feedbackAlpha.value.coerceIn(0f, 1f)
                                scaleX = 0.965f + 0.035f * indicatorAlpha
                                scaleY = 0.965f + 0.035f * indicatorAlpha
                            },
                        compact = readoutCompact
                    )
                }
            }
        }
    }
}

@Composable
private fun VolumeReadout(
    palette: VisualizerPalette,
    volumeFraction: Float,
    modifier: Modifier = Modifier,
    compact: Boolean
) {
    val percent = (volumeFraction.coerceIn(0f, 1f) * 100f).roundToInt()
    val horizontalPadding = if (compact) 11.dp else 16.dp
    val verticalPadding = if (compact) 6.dp else 10.dp
    val iconSize = if (compact) 17.dp else 24.dp
    val iconGap = if (compact) 6.dp else 8.dp
    val font: TextUnit = if (compact) 12.sp else 18.sp
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = Color(palette.backgroundDeep).copy(alpha = 0.88f),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = horizontalPadding,
                vertical = verticalPadding
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = null,
                tint = Color(palette.highlight),
                modifier = Modifier.size(iconSize)
            )
            Spacer(modifier = Modifier.width(iconGap))
            Text(
                text = stringResource(R.string.arc_volume_percent, percent),
                color = Color(palette.text),
                fontSize = font,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

/**
 * Draws a dedicated progress layer directly over the stationary upper ring. It is intentionally
 * separate from the radial spectrum and never changes bar positions.
 */
internal fun DrawScope.drawArcVolumeFeedback(
    palette: VisualizerPalette,
    radius: Float,
    volumeFraction: Float,
    alpha: Float,
    showKnob: Boolean
) {
    val centre = Offset(size.width / 2f, size.height / 2f)
    val arcRadius = radius * ARC_VOLUME_RADIUS_FRACTION
    if (arcRadius <= 0f) return
    val topLeft = Offset(centre.x - arcRadius, centre.y - arcRadius)
    val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
    val clampedAlpha = alpha.coerceIn(0f, 1f)
    val trackWidth = (radius * 0.018f).coerceAtLeast(1.5f)
    val fillWidth = (radius * 0.031f).coerceAtLeast(2.5f)

    // Subtle full-arc track so the available dial is legible while adjusting.
    drawArc(
        color = Color(palette.ring).copy(alpha = 0.26f * clampedAlpha),
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = Stroke(width = trackWidth, cap = StrokeCap.Round)
    )

    val fraction = volumeFraction.coerceIn(0f, 1f)
    val sweep = 180f * fraction
    val fillColor = Color(
        MusicVisualizerEngine.blendArgb(palette.highlight, palette.ring, 0.28f)
    )
    if (sweep > 0.4f) {
        drawArc(
            brush = Brush.sweepGradient(
                colors = listOf(
                    fillColor.copy(alpha = 0f),
                    fillColor.copy(alpha = 0.24f * clampedAlpha),
                    fillColor.copy(alpha = 0.24f * clampedAlpha)
                ),
                center = centre
            ),
            startAngle = 180f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = fillWidth * 1.9f, cap = StrokeCap.Round)
        )
        drawArc(
            color = fillColor.copy(alpha = 0.98f * clampedAlpha),
            startAngle = 180f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = fillWidth, cap = StrokeCap.Round)
        )
        drawArc(
            color = Color.White.copy(alpha = 0.24f * clampedAlpha),
            startAngle = 180f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(centre.x - arcRadius, centre.y - arcRadius),
            size = arcSize,
            style = Stroke(width = fillWidth * 0.24f, cap = StrokeCap.Round)
        )
    }

    if (showKnob) {
        val angleRadians = Math.toRadians((180.0 + sweep).toDouble())
        val knob = Offset(
            x = centre.x + cos(angleRadians).toFloat() * arcRadius,
            y = centre.y + sin(angleRadians).toFloat() * arcRadius
        )
        drawCircle(
            color = fillColor.copy(alpha = 0.24f * clampedAlpha),
            radius = radius * 0.050f,
            center = knob
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.96f * clampedAlpha),
            radius = radius * 0.020f,
            center = knob
        )
        drawCircle(
            color = fillColor.copy(alpha = 0.9f * clampedAlpha),
            radius = radius * 0.012f,
            center = knob
        )
    }
}
