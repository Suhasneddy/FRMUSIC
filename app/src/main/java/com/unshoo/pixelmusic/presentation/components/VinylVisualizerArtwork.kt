package com.unshoo.pixelmusic.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.size.Size
import com.unshoo.pixelmusic.data.model.Song
import com.unshoo.pixelmusic.data.preferences.AlbumArtQuality
import com.unshoo.pixelmusic.data.preferences.VisualizerSettings
import com.unshoo.pixelmusic.data.service.player.AudioSpectrumAnalyzer
import com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngine
import com.unshoo.pixelmusic.data.visualizer.VisualizerPalette
import com.unshoo.pixelmusic.data.visualizer.VisualizerProfile
import com.unshoo.pixelmusic.data.visualizer.VinylRotationState
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private data class VisualizerCapsule(
    val start: Offset,
    val end: Offset,
    val sparkStart: Offset?,
    val sparkEnd: Offset?,
    val color: Color,
    val width: Float,
    val energy: Float
)

@Composable
fun VinylVisualizerArtwork(
    song: Song,
    modifier: Modifier,
    settings: VisualizerSettings,
    rotationState: MutableState<VinylRotationState>,
    accentColor: Int,
    albumArtQuality: AlbumArtQuality,
    isPlaying: Boolean,
    expansionFractionProvider: () -> Float
) {
    val audioSnapshot by AudioSpectrumAnalyzer.snapshot.collectAsStateWithLifecycle()
    val audioBands = audioSnapshot.levelsOrNull()
    val profile = remember(song.id, song.title, song.artist, song.album, song.genre) {
        MusicVisualizerEngine.createProfile(
            trackIdentifier = song.id,
            artist = song.artist,
            title = song.title,
            album = song.album,
            genre = song.genre
        )
    }
    var transitionFromProfile by remember { mutableStateOf(profile) }
    var drawingProfile by remember { mutableStateOf(profile) }
    var profileTransitionProgress by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(profile) {
        if (profile == drawingProfile) return@LaunchedEffect
        transitionFromProfile = drawingProfile
        drawingProfile = profile
        profileTransitionProgress = 0f
        var transitionStartNanos = 0L
        while (profileTransitionProgress < 1f) {
            withFrameNanos { frameNanos ->
                if (transitionStartNanos == 0L) transitionStartNanos = frameNanos
                profileTransitionProgress = (
                    (frameNanos - transitionStartNanos) / 1_200_000_000f
                    ).coerceIn(0f, 1f)
            }
        }
    }
    val animatedAccent by animateColorAsState(
        targetValue = Color(accentColor),
        animationSpec = tween(durationMillis = 700),
        label = "VisualizerArtworkColor"
    )
    var elapsedSeconds by remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var lifecycleVisible by remember {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            lifecycleVisible = when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> true
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> false
                else -> lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val isVisuallyExpanded = expansionFractionProvider() > 0.08f
    val canAnimate = lifecycleVisible &&
        isVisuallyExpanded &&
        !settings.batterySavingMode &&
        (
            (settings.artworkRotationEnabled && (isPlaying || rotationState.value.angularVelocityDegreesPerSecond > 0.05f)) ||
                (settings.radialRaysEnabled && isPlaying)
            )

    LaunchedEffect(
        canAnimate,
        isPlaying,
        settings.artworkRotationEnabled,
        settings.radialRaysEnabled,
        settings.rotationPeriodSeconds
    ) {
        if (!canAnimate) return@LaunchedEffect
        var previousFrameNanos = 0L
        while (true) {
            val rotationIsMoving = settings.artworkRotationEnabled &&
                (isPlaying || rotationState.value.angularVelocityDegreesPerSecond > 0.05f)
            val raysAreMoving = settings.radialRaysEnabled && isPlaying
            if (!rotationIsMoving && !raysAreMoving) break

            withFrameNanos { frameNanos ->
                val deltaSeconds = if (previousFrameNanos == 0L) {
                    0f
                } else {
                    ((frameNanos - previousFrameNanos) / 1_000_000_000f).coerceAtMost(0.1f)
                }
                previousFrameNanos = frameNanos
                elapsedSeconds += deltaSeconds
                if (settings.artworkRotationEnabled) {
                    rotationState.value = MusicVisualizerEngine.advanceRotation(
                        state = rotationState.value,
                        deltaSeconds = deltaSeconds,
                        rotationPeriodSeconds = settings.rotationPeriodSeconds,
                        isPlaying = isPlaying
                    )
                }
            }
        }
    }

    val accentArgb = animatedAccent.toArgb()
    val artworkTint = if (settings.automaticColorChangesEnabled) {
        MusicVisualizerEngine.evolveAccentColor(accentArgb, elapsedSeconds)
    } else {
        accentArgb
    }
    val targetPalette = remember(drawingProfile, artworkTint) {
        MusicVisualizerEngine.palette(drawingProfile, artworkTint)
    }
    val previousPalette = remember(transitionFromProfile, artworkTint) {
        MusicVisualizerEngine.palette(transitionFromProfile, artworkTint)
    }
    val palette = if (profileTransitionProgress < 1f) {
        MusicVisualizerEngine.interpolatePalette(
            previousPalette,
            targetPalette,
            profileTransitionProgress
        )
    } else {
        targetPalette
    }
    val artworkTargetSize = remember(albumArtQuality) {
        if (albumArtQuality.maxSize == 0) SafeOriginalAlbumArtSize
        else Size(albumArtQuality.maxSize, albumArtQuality.maxSize)
    }
    val artworkFraction = if (settings.radialRaysEnabled) {
        MusicVisualizerEngine.ART_RADIUS_FRACTION
    } else {
        0.78f
    }

    Box(modifier = modifier, contentAlignment = androidx.compose.ui.Alignment.Center) {
        if (settings.radialRaysEnabled) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = min(size.width, size.height) / 2f
                if (radius <= 0f) return@Canvas
                drawDisc(center, radius, palette)
                drawSweepRing(center, radius, palette)

                val raysPlay = isPlaying && !settings.batterySavingMode
                val morph = profileTransitionProgress.coerceIn(0f, 1f)
                val smoothMorph = morph * morph * (3f - 2f * morph)
                val capsules = ArrayList<VisualizerCapsule>(drawingProfile.mainRayCount)
                for (index in 0 until drawingProfile.mainRayCount) {
                    val targetRay = MusicVisualizerEngine.ray(
                        profile = drawingProfile,
                        index = index,
                        count = drawingProfile.mainRayCount,
                        elapsedSeconds = elapsedSeconds,
                        intensity = settings.movementIntensity,
                        audioBands = audioBands,
                        isPlaying = raysPlay
                    )
                    val oldIndex = (
                        index.toFloat() * transitionFromProfile.mainRayCount /
                            drawingProfile.mainRayCount
                        ).toInt().coerceIn(0, transitionFromProfile.mainRayCount - 1)
                    val oldRay = if (profileTransitionProgress < 1f) {
                        MusicVisualizerEngine.ray(
                            profile = transitionFromProfile,
                            index = oldIndex,
                            count = transitionFromProfile.mainRayCount,
                            elapsedSeconds = elapsedSeconds,
                            intensity = settings.movementIntensity,
                            audioBands = audioBands,
                            isPlaying = raysPlay
                        )
                    } else {
                        null
                    }
                    val ray = if (oldRay != null) {
                        MusicVisualizerEngine.interpolateRay(oldRay, targetRay, smoothMorph)
                    } else {
                        targetRay
                    }

                    val targetColor = barColor(drawingProfile, palette, index, targetRay)
                    val color = if (oldRay != null) {
                        val oldColor = barColor(transitionFromProfile, previousPalette, oldIndex, oldRay)
                        MusicVisualizerEngine.blendArgb(oldColor, targetColor, smoothMorph)
                    } else {
                        targetColor
                    }

                    val anchorAngle = ray.angleRadians.toFloat()
                    val anchorX = cos(anchorAngle)
                    val anchorY = sin(anchorAngle)
                    val startRadius = radius * ray.startFraction
                    val start = Offset(
                        center.x + startRadius * anchorX,
                        center.y + startRadius * anchorY
                    )
                    val directionAngle = anchorAngle + ray.tiltRadians
                    val dirX = cos(directionAngle)
                    val dirY = sin(directionAngle)
                    val end = Offset(
                        start.x + dirX * radius * ray.lengthFraction,
                        start.y + dirY * radius * ray.lengthFraction
                    )
                    val hasSpark = ray.sparkLengthFraction >= 0.0055f && ray.sparkGapFraction > 0f
                    val sparkStart = if (hasSpark) {
                        Offset(
                            end.x + dirX * radius * ray.sparkGapFraction,
                            end.y + dirY * radius * ray.sparkGapFraction
                        )
                    } else {
                        null
                    }
                    val sparkEnd = sparkStart?.let {
                        Offset(
                            it.x + dirX * radius * ray.sparkLengthFraction,
                            it.y + dirY * radius * ray.sparkLengthFraction
                        )
                    }
                    capsules += VisualizerCapsule(
                        start = start,
                        end = end,
                        sparkStart = sparkStart,
                        sparkEnd = sparkEnd,
                        color = Color(color),
                        width = radius * MusicVisualizerEngine.BAR_WIDTH_FRACTION * ray.widthMultiplier,
                        energy = ray.energy
                    )
                }

                val playScale = if (raysPlay) 1f else 0.76f
                drawCapsuleLayer(capsules, widthFactor = 2.65f, alphaScale = 0.050f, playScale)
                drawCapsuleLayer(capsules, widthFactor = 1.95f, alphaScale = 0.072f, playScale)
                drawCapsuleLayer(capsules, widthFactor = 1.40f, alphaScale = 0.12f, playScale)
                drawCapsuleLayer(
                    capsules,
                    widthFactor = 1f,
                    alphaScale = null,
                    playScale = if (raysPlay) 1f else 0.88f
                )
                drawCapsuleLayer(
                    capsules,
                    widthFactor = 0.26f,
                    alphaScale = null,
                    playScale = playScale,
                    whiten = 0.40f
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize(artworkFraction)
                .graphicsLayer {
                    rotationZ = if (settings.artworkRotationEnabled) {
                        rotationState.value.angleDegrees
                    } else {
                        0f
                    }
                    clip = true
                    shape = CircleShape
                }
        ) {
            OptimizedAlbumArt(
                uri = song.albumArtUriString,
                title = song.title,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
                targetSize = artworkTargetSize
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDisc(
    center: Offset,
    radius: Float,
    palette: VisualizerPalette
) {
    val mid = MusicVisualizerEngine.blendArgb(palette.discCenter, palette.discEdge, 0.48f)
    val fade = 0
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to Color(palette.discCenter),
                0.56f to Color(mid),
                0.962f to Color(palette.discEdge),
                1f to Color(fade)
            ),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSweepRing(
    center: Offset,
    radius: Float,
    palette: VisualizerPalette
) {
    val colors = sweepColors(palette, 28).map { color ->
        Color(
            MusicVisualizerEngine.blendArgb(
                color.toArgb(),
                palette.shell,
                0.42f
            )
        )
    }
    val ringRadius = radius * MusicVisualizerEngine.RING_RADIUS_FRACTION
    val ringBrush = Brush.sweepGradient(colors = colors.map { it.copy(alpha = 0.62f) })
    // Layered translucent strokes stand in for a blur filter and stay GPU-friendly on API 30.
    drawCircle(
        brush = ringBrush,
        radius = ringRadius,
        center = center,
        alpha = 0.07f,
        style = Stroke(width = radius * 0.060f)
    )
    drawCircle(
        brush = ringBrush,
        radius = ringRadius,
        center = center,
        alpha = 0.14f,
        style = Stroke(width = radius * 0.028f)
    )
    drawCircle(
        brush = ringBrush,
        radius = ringRadius,
        center = center,
        alpha = 0.80f,
        style = Stroke(width = radius * 0.0085f)
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCapsuleLayer(
    capsules: List<VisualizerCapsule>,
    widthFactor: Float,
    alphaScale: Float?,
    playScale: Float,
    whiten: Float = 0f
) {
    capsules.forEach { capsule ->
        val color = if (whiten > 0f) {
            val base = capsule.color.toArgb()
            val light = MusicVisualizerEngine.blendArgb(base, 0xFFFFFFFF.toInt(), whiten)
            Color(light)
        } else {
            capsule.color
        }
        val alpha = when (alphaScale) {
            null -> if (whiten > 0f) {
                (0.025f + capsule.energy * 0.085f) * playScale
            } else {
                playScale
            }
            else -> (alphaScale + capsule.energy * alphaScale * 0.85f) * playScale
        }
        val strokeWidth = capsule.width * widthFactor
        val lineColor = color.copy(alpha = alpha.coerceIn(0f, 1f))
        drawLine(
            color = lineColor,
            start = capsule.start,
            end = capsule.end,
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        val sparkStart = capsule.sparkStart
        val sparkEnd = capsule.sparkEnd
        if (sparkStart != null && sparkEnd != null) {
            drawLine(
                color = lineColor,
                start = sparkStart,
                end = sparkEnd,
                strokeWidth = strokeWidth * 0.86f,
                cap = StrokeCap.Round
            )
        }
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
    return MusicVisualizerEngine.blendArgb(base, palette.accent, 0.26f + ray.energy * 0.24f)
}

private fun sweepColors(palette: VisualizerPalette, steps: Int): List<Color> =
    List(steps + 1) { index ->
        Color(
            MusicVisualizerEngine.colorForAngle(
                palette,
                Math.toRadians(index.toDouble() * 360.0 / steps)
            )
        )
    }
