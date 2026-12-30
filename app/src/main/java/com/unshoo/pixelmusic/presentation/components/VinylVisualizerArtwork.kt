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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
import com.unshoo.pixelmusic.data.visualizer.VinylRotationState
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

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
    val profile = remember(song.id, song.title, song.artist, song.album) {
        MusicVisualizerEngine.createProfile(song.id, song.artist, song.title, song.album)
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

    val baseColor = animatedAccent
    val palette = remember(baseColor, drawingProfile.seed) {
        MusicVisualizerEngine.palette(baseColor.toArgb(), drawingProfile.seed)
    }
    val secondaryColor = if (settings.automaticColorChangesEnabled) {
        Color(MusicVisualizerEngine.evolveSecondaryColor(palette.secondary, elapsedSeconds))
    } else {
        Color(palette.secondary)
    }
    val highlightColor = Color(palette.highlight)
    val artworkTargetSize = remember(albumArtQuality) {
        if (albumArtQuality.maxSize == 0) SafeOriginalAlbumArtSize
        else Size(albumArtQuality.maxSize, albumArtQuality.maxSize)
    }
    Box(modifier = modifier, contentAlignment = androidx.compose.ui.Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = min(size.width, size.height) / 2f
            if (settings.radialRaysEnabled) {
                repeat(drawingProfile.mainRayCount) { index ->
                    val targetRay = MusicVisualizerEngine.ray(
                        profile = drawingProfile,
                        index = index,
                        count = drawingProfile.mainRayCount,
                        elapsedSeconds = elapsedSeconds,
                        intensity = settings.movementIntensity,
                        audioBands = audioBands,
                        isPlaying = isPlaying && !settings.batterySavingMode
                    )
                    val ray = if (
                        profileTransitionProgress < 1f &&
                        transitionFromProfile != drawingProfile
                    ) {
                        val oldIndex = (
                            index.toFloat() * transitionFromProfile.mainRayCount /
                                drawingProfile.mainRayCount
                            ).toInt().coerceIn(0, transitionFromProfile.mainRayCount - 1)
                        val oldRay = MusicVisualizerEngine.ray(
                            profile = transitionFromProfile,
                            index = oldIndex,
                            count = transitionFromProfile.mainRayCount,
                            elapsedSeconds = elapsedSeconds,
                            intensity = settings.movementIntensity,
                            audioBands = audioBands,
                            isPlaying = isPlaying && !settings.batterySavingMode
                        )
                        MusicVisualizerEngine.interpolateRay(
                            oldRay,
                            targetRay,
                            profileTransitionProgress
                        )
                    } else {
                        targetRay
                    }
                    val directionX = cos(ray.angleRadians).toFloat()
                    val directionY = sin(ray.angleRadians).toFloat()
                    val startRadius = radius * 0.405f
                    val endRadius = radius * (0.445f + ray.extension)
                    val start = androidx.compose.ui.geometry.Offset(
                        center.x + directionX * startRadius,
                        center.y + directionY * startRadius
                    )
                    val end = androidx.compose.ui.geometry.Offset(
                        center.x + directionX * endRadius,
                        center.y + directionY * endRadius
                    )
                    val controlRadius = (startRadius + endRadius) / 2f
                    val control = androidx.compose.ui.geometry.Offset(
                        center.x + directionX * controlRadius -
                            directionY * ray.curvature * radius,
                        center.y + directionY * controlRadius +
                            directionX * ray.curvature * radius
                    )
                    val path = Path().apply {
                        moveTo(start.x, start.y)
                        cubicTo(
                            start.x + directionX * (endRadius - startRadius) * 0.28f -
                                directionY * ray.curvature * radius * 0.35f,
                            start.y + directionY * (endRadius - startRadius) * 0.28f +
                                directionX * ray.curvature * radius * 0.35f,
                            control.x - directionY * ray.curvature * radius * 0.55f,
                            control.y + directionX * ray.curvature * radius * 0.55f,
                            end.x,
                            end.y
                        )
                    }
                    drawPath(
                        path = path,
                        color = (if (MusicVisualizerEngine.isAccentRay(drawingProfile, index)) {
                            highlightColor
                        } else if (index % 2 == 0) {
                            baseColor
                        } else {
                            secondaryColor
                        })
                            .copy(alpha = 0.6f + ray.energy * 0.4f),
                        style = Stroke(
                            width = (
                                radius * (0.004f + ray.energy * 0.005f) *
                                    ray.strokeWidthMultiplier
                                ).coerceAtLeast(1f),
                            cap = StrokeCap.Round
                        )
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize(0.78f)
                .graphicsLayer {
                    rotationZ = rotationState.value.angleDegrees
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

            Canvas(modifier = Modifier.fillMaxSize().clip(CircleShape)) {
                val centerRadius = min(size.width, size.height) / 2f
                val grooveColor = Color.White.copy(alpha = 0.075f)
                for (groove in 0 until 5) {
                    val grooveRadius = centerRadius * (0.48f + groove * 0.085f)
                    drawCircle(
                        color = grooveColor.copy(alpha = 0.045f + groove * 0.009f),
                        radius = grooveRadius,
                        center = center,
                        style = Stroke(width = 0.8f)
                    )
                }
            }
        }
    }
}
