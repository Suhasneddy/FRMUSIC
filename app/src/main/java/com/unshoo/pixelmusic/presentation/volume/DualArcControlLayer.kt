package com.unshoo.pixelmusic.presentation.volume

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unshoo.pixelmusic.R
import com.unshoo.pixelmusic.data.model.GestureVolumeSettings
import com.unshoo.pixelmusic.data.model.VisualizerCustomization
import com.unshoo.pixelmusic.data.model.arcVolumeTargetFraction
import com.unshoo.pixelmusic.data.service.MediaVolumeController
import com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngine
import com.unshoo.pixelmusic.data.visualizer.VisualizerPalette
import com.unshoo.pixelmusic.data.volume.ArcColorGesturePhase
import com.unshoo.pixelmusic.data.volume.ArcColorGestureRecognizer
import com.unshoo.pixelmusic.data.volume.ArcColorSpectrum
import com.unshoo.pixelmusic.data.volume.ArcVolumeGestureConfig
import com.unshoo.pixelmusic.data.volume.ArcVolumeGesturePhase
import com.unshoo.pixelmusic.data.volume.ArcVolumeGestureRecognizer
import com.unshoo.pixelmusic.data.volume.DualArcGeometry
import com.unshoo.pixelmusic.data.volume.DualArcTarget
import timber.log.Timber
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Volume recogniser restricted to the outer band of the dual dial. The radial limits keep a
 * tracking finger out of the colour band directly below it, while every sensitivity setting
 * (full-arc percentage, LOW/MEDIUM/HIGH curve, haptics) is still resolved by the shared model.
 */
private val DUAL_VOLUME_CONFIG = DualArcGeometry.volumeGestureConfig()

private val CHAMPAGNE_BRIGHT = Color(0xFFFFE9C4)
private val CHAMPAGNE_MID = Color(0xFFE2BD87)
private val CHAMPAGNE_DEEP = Color(0xFFC49358)
private val KNOB_CORE = Color(0xFF6B4A22)
private val WARM_CREAM = Color(0xFFFFFBF2)
private const val TRACK_WIDTH_FRACTION = 0.075f
private const val INPUT_LOG_TAG = "DualArcInput"

/**
 * The dedicated two-arc control surface.
 *
 * One pointer handler owns the whole dial. On pointer-down the shared upper touch area is split
 * at the midpoint between the two tracks: inside that boundary the touch is an absolute colour
 * selection, outside it a relative volume gesture. The regions are exclusive and contiguous —
 * there is no dead strip for a real fingertip to hit. Taps outside the upper area fall through
 * untouched. Once an arc claims the finger, every later event is consumed and delivered only to
 * that recogniser until release or cancellation, even if the finger wobbles radially onto the
 * other track.
 *
 * Performance: this composable never reads the volume or live-hue state at its own scope. The
 * Canvas and the compact readouts subscribe separately, so a pointer event only invalidates the
 * drawing layer and (for hue) the small readout, never the pointer handler or the full panel.
 */
@Composable
internal fun DualArcControlLayer(
    controller: MediaVolumeController,
    gestureSettings: GestureVolumeSettings,
    customization: VisualizerCustomization,
    palette: VisualizerPalette,
    liveHue: State<Float?>,
    onColorGestureStart: () -> Unit,
    onColorPreview: (Float) -> Unit,
    onColorCommit: (Float) -> Unit,
    onColorCancel: () -> Unit,
    onAutomatic: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val currentGestureSettings = rememberUpdatedState(gestureSettings)
    val currentCustomization = rememberUpdatedState(customization)
    val currentPalette = rememberUpdatedState(palette)
    val currentHaptic = rememberUpdatedState(haptic)
    val currentOnColorStart = rememberUpdatedState(onColorGestureStart)
    val currentOnColorPreview = rememberUpdatedState(onColorPreview)
    val currentOnColorCommit = rememberUpdatedState(onColorCommit)
    val currentOnColorCancel = rememberUpdatedState(onColorCancel)

    // Collecting a flow here only updates the returned State; this scope does not read its value,
    // so the layer itself is not recomposed when the system volume step changes.
    val volumeState = controller.volume.collectAsStateWithLifecycle()
    val rainbowBrushCache = remember { RainbowBrushCache() }

    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        Box(
            modifier = Modifier
                .size(side)
                .pointerInput(controller) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val width = size.width.toFloat()
                        val height = size.height.toFloat()
                        val viewRadius = min(width, height) / 2f
                        if (viewRadius <= 0f) return@awaitEachGesture
                        val centerX = width / 2f
                        val centerY = height / 2f
                        val touchSlop = viewConfiguration.touchSlop
                        val downDx = down.position.x - centerX
                        val downDy = down.position.y - centerY
                        val downRadiusFraction = hypot(downDx, downDy) / viewRadius
                        val target = DualArcGeometry.targetFor(downDx, downDy, viewRadius)
                        if (target == null) {
                            Timber.tag(INPUT_LOG_TAG).d(
                                "down r=%.3f dy=%.3f -> outside usable upper area",
                                downRadiusFraction,
                                downDy / viewRadius
                            )
                            return@awaitEachGesture
                        }
                        val settingsAtDown = currentGestureSettings.value

                        if (target == DualArcTarget.VOLUME) {
                            if (!settingsAtDown.enabled) {
                                // Only the volume interaction is disabled; colour remains usable.
                                Timber.tag(INPUT_LOG_TAG).d(
                                    "down r=%.3f -> volume region but gesture is disabled",
                                    downRadiusFraction
                                )
                                return@awaitEachGesture
                            }
                            val volumeRecognizer = ArcVolumeGestureRecognizer(DUAL_VOLUME_CONFIG)
                            val volumeDown = volumeRecognizer.onDown(
                                x = down.position.x,
                                y = down.position.y,
                                centerX = centerX,
                                centerY = centerY,
                                viewRadius = viewRadius,
                                touchSlopPx = touchSlop,
                                pointerCount = 1
                            )
                            if (volumeDown.phase != ArcVolumeGesturePhase.TRACKING) {
                                Timber.tag(INPUT_LOG_TAG).d(
                                    "down r=%.3f -> volume recognizer declined",
                                    downRadiusFraction
                                )
                                return@awaitEachGesture
                            }
                            down.consume()
                            Timber.tag(INPUT_LOG_TAG).d(
                                "volume claimed r=%.3f",
                                downRadiusFraction
                            )
                            val baselineVolume = controller.volume.value.coerceIn(0f, 1f)
                            var recognised = false
                            var lastHapticBucket = Int.MIN_VALUE
                            var lastHapticAtLimit = false
                            var finished = false
                            while (!finished) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val pressed = event.changes.filter { it.pressed }
                                    // The upper arc has claimed the pointer: keep the carousel,
                                    // sheet handle and scrim away from the rest of this gesture.
                                    event.changes.forEach { it.consume() }
                                if (pressed.isEmpty()) {
                                    val up = volumeRecognizer.onUp()
                                    Timber.tag(INPUT_LOG_TAG).d(
                                        "volume up phase=%s recognised=%s volume=%.3f",
                                        up.phase.name,
                                        recognised,
                                        controller.volume.value
                                    )
                                    finished = true
                                    break
                                }
                                if (pressed.size > 1) {
                                    volumeRecognizer.onCancel()
                                    if (recognised) controller.setVolume(baselineVolume)
                                    Timber.tag(INPUT_LOG_TAG).d("volume cancelled by multi-touch")
                                    finished = true
                                    break
                                }

                                val snapshot = volumeRecognizer.onMove(
                                    x = pressed.first().position.x,
                                    y = pressed.first().position.y,
                                    pointerCount = pressed.size
                                )
                                when (snapshot.phase) {
                                    ArcVolumeGesturePhase.CANCELLED -> {
                                        if (recognised) controller.setVolume(baselineVolume)
                                        Timber.tag(INPUT_LOG_TAG).d(
                                            "volume cancelled angle=%.1f",
                                            snapshot.signedAngleDegrees
                                        )
                                        finished = true
                                    }
                                    ArcVolumeGesturePhase.RECOGNIZED,
                                    ArcVolumeGesturePhase.COMPLETED -> {
                                        val liveSettings = currentGestureSettings.value
                                        val target = arcVolumeTargetFraction(
                                            baselineVolume = baselineVolume,
                                            signedGestureFraction = snapshot.signedFraction,
                                            settings = liveSettings
                                        )
                                        if (!recognised) {
                                            Timber.tag(INPUT_LOG_TAG).d(
                                                "volume recognised angle=%.1f target=%.3f",
                                                snapshot.signedAngleDegrees,
                                                target
                                            )
                                        }
                                        if (liveSettings.enabled &&
                                            (target != controller.volume.value || !recognised)
                                        ) {
                                            // Baseline-relative target; setVolume dedupes
                                            // identical system steps, so no extra binder calls
                                            // and no cumulative rounding drift on reversal.
                                            controller.setVolume(target)
                                        }
                                        if (liveSettings.hapticsEnabled) {
                                            val bucket = (target * 20f)
                                                .roundToInt()
                                                .coerceIn(0, 20)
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
                            return@awaitEachGesture
                        }

                        // Everything inside the boundary owns the colour arc. This is an
                        // absolute position selector, so the pointer-down previews the hue at
                        // once (making a tap a complete selection) and every sample follows.
                        val colorRecognizer = ArcColorGestureRecognizer()
                        val colorDown = colorRecognizer.onDown(
                            x = down.position.x,
                            y = down.position.y,
                            centerX = centerX,
                            centerY = centerY,
                            viewRadius = viewRadius,
                            pointerCount = 1
                        )
                        if (colorDown.phase != ArcColorGesturePhase.ACTIVE) {
                            Timber.tag(INPUT_LOG_TAG).d(
                                "down r=%.3f -> colour recognizer declined",
                                downRadiusFraction
                            )
                            return@awaitEachGesture
                        }
                        down.consume()
                        Timber.tag(INPUT_LOG_TAG).d(
                            "colour claimed r=%.3f hue=%.1f",
                            downRadiusFraction,
                            colorDown.hueDegrees
                        )
                        currentOnColorStart.value()
                        currentOnColorPreview.value(colorDown.hueDegrees)
                        var completed = false
                        var cancelled = false
                        try {
                            var finished = false
                            while (!finished) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val pressed = event.changes.filter { it.pressed }
                                // The colour arc owns the pointer until release/cancellation.
                                event.changes.forEach { it.consume() }
                                if (pressed.isEmpty()) {
                                    val up = colorRecognizer.onUp()
                                    if (up.phase == ArcColorGesturePhase.COMPLETED) {
                                        Timber.tag(INPUT_LOG_TAG).d(
                                            "colour committed hue=%.1f",
                                            up.hueDegrees
                                        )
                                        currentOnColorCommit.value(up.hueDegrees)
                                        completed = true
                                    } else {
                                        Timber.tag(INPUT_LOG_TAG).d("colour ended cancelled")
                                        currentOnColorCancel.value()
                                        cancelled = true
                                    }
                                    finished = true
                                    break
                                }
                                if (pressed.size > 1) {
                                    colorRecognizer.onCancel()
                                    Timber.tag(INPUT_LOG_TAG).d("colour cancelled by multi-touch")
                                    currentOnColorCancel.value()
                                    cancelled = true
                                    finished = true
                                    break
                                }
                                val snapshot = colorRecognizer.onMove(
                                    x = pressed.first().position.x,
                                    y = pressed.first().position.y,
                                    pointerCount = pressed.size
                                )
                                when (snapshot.phase) {
                                    ArcColorGesturePhase.ACTIVE ->
                                        currentOnColorPreview.value(snapshot.hueDegrees)
                                    ArcColorGesturePhase.CANCELLED -> {
                                        Timber.tag(INPUT_LOG_TAG).d(
                                            "colour cancelled progress=%.3f deviation=%.3f",
                                            snapshot.progress,
                                            snapshot.radialDeviationFraction
                                        )
                                        currentOnColorCancel.value()
                                        cancelled = true
                                        finished = true
                                    }
                                    else -> Unit
                                }
                            }
                        } finally {
                            // A coroutine-level cancellation (e.g. the panel is destroyed while a
                            // finger is still down) restores the exact pre-gesture colour as well.
                            if (!completed && !cancelled) currentOnColorCancel.value()
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawDualArcPanel(
                    palette = currentPalette.value,
                    customization = currentCustomization.value,
                    volumeFraction = volumeState.value.coerceIn(0f, 1f),
                    liveHue = liveHue.value,
                    volumeEnabled = currentGestureSettings.value.enabled,
                    brushCache = rainbowBrushCache
                )
            }
            DualArcReadouts(
                side = side,
                controller = controller,
                liveHue = liveHue,
                customization = customization,
                palette = palette,
                volumeEnabled = gestureSettings.enabled,
                onAutomatic = onAutomatic
            )
        }
    }
}

/** A tiny allocation-free (after the first call) cache for the rainbow sweep shader. */
private class RainbowBrushCache {
    private var centerX = Float.NaN
    private var centerY = Float.NaN
    private var alpha = Float.NaN
    private var cached: Brush? = null

    fun brush(center: Offset, alpha: Float): Brush {
        cached?.let { existing ->
            if (centerX == center.x && centerY == center.y && this.alpha == alpha) return existing
        }
        // 73 stops, 5° apart. 180°..360° is the visible spectrum red → magenta. The
        // (never visible) lower half carries magenta → red so both rounded end caps, which
        // extend a few degrees past 180°/360°, keep the correct endpoint colour.
        val colors = List(73) { index ->
            val angle = index * 5f
            val hue = when {
                angle < 5f -> ArcColorSpectrum.HUE_SPAN_DEGREES
                angle < 175f -> ArcColorSpectrum.HUE_SPAN_DEGREES *
                    (1f - (angle - 5f) / 170f)
                angle <= 180f -> 0f
                else -> (angle - 180f) / 180f * ArcColorSpectrum.HUE_SPAN_DEGREES
            }
            Color(ArcColorSpectrum.argbForHue(hue, saturation = 0.88f, value = 0.97f))
                .copy(alpha = alpha)
        }
        val created = Brush.sweepGradient(colors = colors, center = center)
        cached = created
        centerX = center.x
        centerY = center.y
        this.alpha = alpha
        return created
    }
}

private fun DrawScope.drawDualArcPanel(
    palette: VisualizerPalette,
    customization: VisualizerCustomization,
    volumeFraction: Float,
    liveHue: Float?,
    volumeEnabled: Boolean,
    brushCache: RainbowBrushCache
) {
    val radius = min(size.width, size.height) / 2f
    if (radius <= 0f) return
    val centre = Offset(size.width / 2f, size.height / 2f)

    // Same dark, softly lit stage as the rest of FRMUSIC. Album artwork, vinyl and hardware are
    // not part of this panel; only the animated accent colours are supplied by the palette.
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(MusicVisualizerEngine.blendArgb(palette.background, palette.primary, 0.17f)),
                Color(palette.background),
                Color(palette.backgroundDeep)
            ),
            center = Offset(centre.x, centre.y - radius * 0.10f),
            radius = radius * 0.97f
        ),
        radius = radius * 0.955f,
        center = centre
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.13f),
        radius = radius * 0.946f,
        center = centre,
        style = Stroke(width = radius * 0.0028f)
    )
    // Subtle lower-half groove ties the control back to the circular vinyl geometry.
    drawCircle(
        color = Color(palette.primary).copy(alpha = 0.20f),
        radius = radius * 0.455f,
        center = centre,
        style = Stroke(width = radius * 0.0035f)
    )

    val trackWidth = radius * TRACK_WIDTH_FRACTION
    val autoActive = customization.preset == VisualizerCustomization.PRESET_AUTO && liveHue == null
    val hue: Float? = liveHue ?: when (customization.preset) {
        VisualizerCustomization.PRESET_AUTO -> null
        VisualizerCustomization.PRESET_MANUAL_HUE -> customization.manualHueDegrees
        else -> ArcColorSpectrum.hueOfArgb(palette.primary)
    }

    // ---- Upper (outer) arc: champagne volume ----
    val volumeRadius = radius * DualArcGeometry.VOLUME_RADIUS_FRACTION
    val volumeTopLeft = Offset(centre.x - volumeRadius, centre.y - volumeRadius)
    val volumeSize = Size(volumeRadius * 2f, volumeRadius * 2f)
    drawArc(
        color = CHAMPAGNE_MID.copy(alpha = 0.15f),
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = volumeTopLeft,
        size = volumeSize,
        style = Stroke(width = trackWidth, cap = StrokeCap.Round)
    )
    val volumeAlpha = if (volumeEnabled) 1f else 0.38f
    if (volumeFraction > 0.001f) {
        drawArc(
            brush = Brush.horizontalGradient(
                colors = listOf(CHAMPAGNE_DEEP, CHAMPAGNE_BRIGHT, CHAMPAGNE_MID),
                startX = centre.x - volumeRadius,
                endX = centre.x + volumeRadius
            ),
            startAngle = 180f,
            sweepAngle = 180f * volumeFraction,
            useCenter = false,
            topLeft = volumeTopLeft,
            size = volumeSize,
            style = Stroke(width = trackWidth, cap = StrokeCap.Round),
            alpha = volumeAlpha
        )
    }
    val volumeAngle = Math.toRadians((180f + 180f * volumeFraction).toDouble())
    val volumeKnob = Offset(
        x = centre.x + cos(volumeAngle).toFloat() * volumeRadius,
        y = centre.y + sin(volumeAngle).toFloat() * volumeRadius
    )
    drawCircle(
        color = CHAMPAGNE_BRIGHT.copy(alpha = if (volumeEnabled) 0.28f else 0.08f),
        radius = trackWidth * 1.22f,
        center = volumeKnob
    )
    drawCircle(
        color = if (volumeEnabled) CHAMPAGNE_BRIGHT else CHAMPAGNE_MID.copy(alpha = 0.45f),
        radius = radius * 0.052f,
        center = volumeKnob
    )
    drawCircle(
        color = KNOB_CORE.copy(alpha = if (volumeEnabled) 0.9f else 0.4f),
        radius = radius * 0.018f,
        center = volumeKnob
    )

    // ---- Lower (inner) arc: continuous rainbow spectrum ----
    val colorRadius = radius * DualArcGeometry.COLOR_RADIUS_FRACTION
    val colorTopLeft = Offset(centre.x - colorRadius, centre.y - colorRadius)
    val colorSize = Size(colorRadius * 2f, colorRadius * 2f)
    val rainbow = brushCache.brush(centre, alpha = if (autoActive) 0.78f else 1f)
    drawArc(
        brush = rainbow,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = colorTopLeft,
        size = colorSize,
        style = Stroke(width = trackWidth * 2.1f, cap = StrokeCap.Round),
        alpha = if (autoActive) 0.07f else 0.14f
    )
    drawArc(
        brush = rainbow,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = colorTopLeft,
        size = colorSize,
        style = Stroke(width = trackWidth, cap = StrokeCap.Round)
    )
    if (hue != null) {
        val progress = ArcColorSpectrum.progressForHue(hue)
        val colorAngle = Math.toRadians((180f + 180f * progress).toDouble())
        val colorKnob = Offset(
            x = centre.x + cos(colorAngle).toFloat() * colorRadius,
            y = centre.y + sin(colorAngle).toFloat() * colorRadius
        )
        val hueColor = Color(ArcColorSpectrum.argbForHue(hue))
        drawCircle(
            color = hueColor.copy(alpha = 0.34f),
            radius = trackWidth * 1.28f,
            center = colorKnob
        )
        drawCircle(
            color = WARM_CREAM,
            radius = radius * 0.064f,
            center = colorKnob
        )
        drawCircle(
            color = hueColor,
            radius = radius * 0.049f,
            center = colorKnob
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.55f),
            radius = radius * 0.010f,
            center = Offset(colorKnob.x - radius * 0.016f, colorKnob.y - radius * 0.018f)
        )
    }
}

@Composable
private fun DualArcReadouts(
    side: Dp,
    controller: MediaVolumeController,
    liveHue: State<Float?>,
    customization: VisualizerCustomization,
    palette: VisualizerPalette,
    volumeEnabled: Boolean,
    onAutomatic: () -> Unit
) {
    // Only this compact readout recomposes on a volume-step or hue change.
    val volume by controller.volume.collectAsStateWithLifecycle()
    val live = liveHue.value
    val autoActive = live == null && customization.preset == VisualizerCustomization.PRESET_AUTO
    val hue: Float? = live ?: when (customization.preset) {
        VisualizerCustomization.PRESET_AUTO -> null
        VisualizerCustomization.PRESET_MANUAL_HUE -> customization.manualHueDegrees
        else -> ArcColorSpectrum.hueOfArgb(palette.primary)
    }
    val cream = Color(palette.text)

    Column(
        modifier = Modifier
            .fillMaxSize()
            // The lower half of the dial is widest just below its horizontal diameter. Keeping
            // the compact readout there means its row never reaches the narrowing circle edge.
            .padding(top = side * 0.5f + 5.dp),
        verticalArrangement = Arrangement.Top,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // ---- Volume readout with accessible step buttons ----
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            DialStepButton(
                icon = Icons.AutoMirrored.Rounded.VolumeDown,
                contentDescription = stringResource(R.string.arc_volume_decrease),
                palette = palette,
                enabled = volumeEnabled,
                onClick = { controller.adjustBySteps(-1) }
            )
            Column(
                modifier = Modifier
                    .widthIn(min = 104.dp)
                    .padding(horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.arc_dual_volume_label),
                    color = cream.copy(alpha = 0.58f),
                    fontSize = 9.sp,
                    letterSpacing = 1.8.sp,
                    fontWeight = FontWeight.Medium
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        tint = CHAMPAGNE_BRIGHT.copy(alpha = if (volumeEnabled) 1f else 0.4f),
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = stringResource(
                            R.string.arc_dual_volume_percent,
                            (volume.coerceIn(0f, 1f) * 100f).roundToInt()
                        ),
                        color = CHAMPAGNE_BRIGHT.copy(alpha = if (volumeEnabled) 1f else 0.45f),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
            DialStepButton(
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = stringResource(R.string.arc_volume_increase),
                palette = palette,
                enabled = volumeEnabled,
                onClick = { controller.adjustBySteps(1) }
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        // ---- Colour readout: label, hue name (or Automatic status) and accessible Auto reset ----
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (autoActive) {
                Surface(
                    shape = CircleShape,
                    color = CHAMPAGNE_MID.copy(alpha = 0.18f),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp
                ) {
                    Box(
                        modifier = Modifier.size(30.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = CHAMPAGNE_BRIGHT,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            } else {
                val swatch = Color(ArcColorSpectrum.argbForHue(hue ?: 0f))
                // Purely decorative: the adjacent hue name and HEX carry the meaning.
                Canvas(modifier = Modifier.size(30.dp)) {
                    drawCircle(color = WARM_CREAM.copy(alpha = 0.95f))
                    drawCircle(color = swatch, radius = size.minDimension * 0.39f)
                }
            }
            Spacer(modifier = Modifier.width(9.dp))
            Column(horizontalAlignment = Alignment.Start) {
                Text(
                    text = stringResource(R.string.arc_dual_colour_label),
                    color = cream.copy(alpha = 0.55f),
                    fontSize = 8.sp,
                    lineHeight = 10.sp,
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                if (autoActive) {
                    Text(
                        text = stringResource(R.string.arc_dual_automatic_title),
                        color = cream,
                        fontSize = 18.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = stringResource(R.string.arc_dual_automatic_subtitle),
                        color = cream.copy(alpha = 0.64f),
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        maxLines = 1
                    )
                } else {
                    val selectedHue = hue ?: 0f
                    Text(
                        text = ArcColorSpectrum.hueName(selectedHue).uppercase(Locale.US),
                        color = cream,
                        fontSize = 20.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = ArcColorSpectrum.hexForHue(selectedHue),
                        color = cream.copy(alpha = 0.64f),
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        letterSpacing = 0.6.sp,
                        maxLines = 1
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            AutomaticResetPill(
                selected = autoActive,
                palette = palette,
                onAutomatic = onAutomatic
            )
        }
    }
}

@Composable
private fun AutomaticResetPill(
    selected: Boolean,
    palette: VisualizerPalette,
    onAutomatic: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val description = stringResource(R.string.arc_dual_auto_reset_description)
    Surface(
        modifier = Modifier
            .height(48.dp)
            .widthIn(min = 58.dp)
            .clip(RoundedCornerShape(50))
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.RadioButton,
                onClick = onAutomatic
            )
            .semantics { contentDescription = description },
        shape = RoundedCornerShape(50),
        color = if (selected) CHAMPAGNE_BRIGHT else Color(palette.backgroundDeep).copy(alpha = 0.80f),
        border = if (selected) null else BorderStroke(1.dp, Color(palette.text).copy(alpha = 0.22f)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.arc_dual_auto_button),
                color = if (selected) KNOB_CORE else Color(palette.text).copy(alpha = 0.82f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DialStepButton(
    icon: ImageVector,
    contentDescription: String,
    palette: VisualizerPalette,
    enabled: Boolean,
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
                enabled = enabled,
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
                tint = Color(palette.text).copy(alpha = if (enabled) 1f else 0.32f),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}
