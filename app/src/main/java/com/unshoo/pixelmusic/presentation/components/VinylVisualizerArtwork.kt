package com.unshoo.pixelmusic.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.size.Size as CoilSize
import com.unshoo.pixelmusic.data.model.Song
import com.unshoo.pixelmusic.data.preferences.AlbumArtQuality
import com.unshoo.pixelmusic.data.preferences.VisualizerSettings
import com.unshoo.pixelmusic.data.service.player.AudioSpectrumAnalyzer
import com.unshoo.pixelmusic.data.visualizer.ArtworkColors
import com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngine
import com.unshoo.pixelmusic.data.visualizer.VisualizerPalette
import com.unshoo.pixelmusic.data.visualizer.VisualizerProfile
import com.unshoo.pixelmusic.data.visualizer.VisualizerRay
import com.unshoo.pixelmusic.data.visualizer.VinylRotationState
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val TWO_PI = (2.0 * Math.PI).toFloat()
private const val DEG_TO_RAD = (Math.PI / 180.0).toFloat()

/**
 * Foreground Compose renderer for the Now Playing turntable.
 *
 * The sheet's full frame rate drives the draw phase directly: elapsed time, audio bands, rotation
 * and transition progress are read inside Canvas lambdas, so no per-frame state recomposes the
 * surrounding player screen. Only the album-label image rotates; the tonearm, rings and deck stay
 * fixed, mirroring the home-screen widget.
 */
@Composable
fun VinylVisualizerArtwork(
    song: Song,
    modifier: Modifier,
    settings: VisualizerSettings,
    rotationState: MutableState<VinylRotationState>,
    artworkColors: ArtworkColors,
    albumArtQuality: AlbumArtQuality,
    isPlaying: Boolean,
    expansionFractionProvider: () -> Float
) {
    val profile = remember(song.id, song.title, song.artist, song.album, song.genre) {
        MusicVisualizerEngine.createProfile(
            trackIdentifier = song.id,
            artist = song.artist,
            title = song.title,
            album = song.album,
            genre = song.genre
        )
    }
    val drawingProfile = remember { mutableStateOf(profile) }
    val transitionFromProfile = remember { mutableStateOf(profile) }
    val profileTransition = remember { Animatable(1f) }
    LaunchedEffect(profile) {
        if (profile == drawingProfile.value) return@LaunchedEffect
        transitionFromProfile.value = drawingProfile.value
        drawingProfile.value = profile
        profileTransition.snapTo(0f)
        profileTransition.animateTo(1f, animationSpec = tween(durationMillis = 1200))
    }

    val elapsedSeconds = remember { mutableFloatStateOf(0f) }
    val spectrumElapsedSeconds = remember { mutableFloatStateOf(0f) }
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
        (settings.artworkRotationEnabled || (settings.radialRaysEnabled && isPlaying))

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
            val rotationMoving = settings.artworkRotationEnabled &&
                (isPlaying || rotationState.value.angularVelocityDegreesPerSecond > 0.05f)
            val spectrumMoving = settings.radialRaysEnabled && isPlaying
            if (!rotationMoving && !spectrumMoving) break
            withFrameNanos { frameNanos ->
                val deltaSeconds = if (previousFrameNanos == 0L) {
                    0f
                } else {
                    ((frameNanos - previousFrameNanos) / 1_000_000_000f).coerceAtMost(0.1f)
                }
                previousFrameNanos = frameNanos
                elapsedSeconds.floatValue += deltaSeconds
                if (spectrumMoving) {
                    spectrumElapsedSeconds.floatValue += deltaSeconds
                }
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

    val artworkTargetSize = remember(albumArtQuality) {
        if (albumArtQuality.maxSize == 0) SafeOriginalAlbumArtSize
        else CoilSize(albumArtQuality.maxSize, albumArtQuality.maxSize)
    }
    val paletteSettings = visualizePaletteSettings(settings)
    val volumeArcPalette = remember(
        profile,
        artworkColors,
        settings.customization,
        settings.artworkColorsEnabled
    ) {
        MusicVisualizerEngine.paletteFromArtwork(
            profile = profile,
            artworkColors = artworkColors,
            customization = settings.customization,
            artworkInfluence = if (settings.artworkColorsEnabled) 1f else 0f
        )
    }

    BoxWithConstraints(modifier = modifier) {
        val side = minOf(maxWidth, maxHeight)
        Box(
            modifier = Modifier
                .size(side)
                .align(Alignment.Center)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = min(size.width, size.height) / 2f
                if (radius <= 0f) return@Canvas
                val progress = profileTransition.value.coerceIn(0f, 1f)
                val smoothProgress = progress * progress * (3f - 2f * progress)
                val colors = evolvingArtworkColors(
                    base = artworkColors,
                    elapsedSeconds = spectrumElapsedSeconds.floatValue,
                    settings = paletteSettings
                )
                val palette = drawPalette(
                    profile = drawingProfile.value,
                    previousProfile = transitionFromProfile.value,
                    transition = smoothProgress,
                    colors = colors,
                    settings = paletteSettings
                )
                val previousPalette = drawPalette(
                    profile = transitionFromProfile.value,
                    previousProfile = null,
                    transition = 1f,
                    colors = colors,
                    settings = paletteSettings
                )

                drawTurntableBackground(palette)
                drawTurntableGlass(palette)
                drawTurntableAura(palette)
                drawTurntableSpectrum(
                    profile = drawingProfile.value,
                    previousProfile = transitionFromProfile.value,
                    palette = palette,
                    previousPalette = previousPalette,
                    transition = smoothProgress,
                    elapsedSeconds = spectrumElapsedSeconds.floatValue,
                    settings = paletteSettings
                )
                drawTurntablePlatter(palette)
                drawTurntableVinyl(
                    palette = palette,
                    rotationDegrees = if (settings.artworkRotationEnabled) {
                        rotationState.value.angleDegrees
                    } else {
                        0f
                    }
                )
                drawTurntableOuterRing(palette)
            }

            Box(
                modifier = Modifier
                    .fillMaxSize(MusicVisualizerEngine.ART_RADIUS_FRACTION)
                    .align(Alignment.Center)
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
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape),
                    targetSize = artworkTargetSize
                )
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = min(size.width, size.height) / 2f
                if (radius <= 0f) return@Canvas
                val progress = profileTransition.value.coerceIn(0f, 1f)
                val smoothProgress = progress * progress * (3f - 2f * progress)
                val colors = evolvingArtworkColors(
                    base = artworkColors,
                    elapsedSeconds = spectrumElapsedSeconds.floatValue,
                    settings = paletteSettings
                )
                val palette = drawPalette(
                    profile = drawingProfile.value,
                    previousProfile = transitionFromProfile.value,
                    transition = smoothProgress,
                    colors = colors,
                    settings = paletteSettings
                )
                drawLabelCollar(palette)
                drawTurntableTonearm(palette)
                drawTurntableHardware(palette)
            }

            ArcVolumeGestureOverlay(
                modifier = Modifier.fillMaxSize(),
                palette = volumeArcPalette,
                enabled = isVisuallyExpanded
            )
        }
    }
}

private data class ComposeVisualizerSettings(
    val customization: com.unshoo.pixelmusic.data.model.VisualizerCustomization,
    val radialRaysEnabled: Boolean,
    val movementIntensity: Float,
    val artworkColorsEnabled: Boolean,
    val automaticColorChangesEnabled: Boolean,
    val batterySavingMode: Boolean
)

private fun visualizePaletteSettings(settings: VisualizerSettings) = ComposeVisualizerSettings(
    customization = settings.customization,
    radialRaysEnabled = settings.radialRaysEnabled,
    movementIntensity = settings.movementIntensity,
    artworkColorsEnabled = settings.artworkColorsEnabled,
    automaticColorChangesEnabled = settings.automaticColorChangesEnabled,
    batterySavingMode = settings.batterySavingMode
)

private fun evolvingArtworkColors(
    base: ArtworkColors,
    elapsedSeconds: Float,
    settings: ComposeVisualizerSettings
): ArtworkColors {
    if (!settings.automaticColorChangesEnabled ||
        !settings.artworkColorsEnabled ||
        settings.customization.preset != com.unshoo.pixelmusic.data.model.VisualizerCustomization.PRESET_AUTO
    ) {
        return base
    }
    return base.copy(
        primary = MusicVisualizerEngine.evolveAccentColor(base.primary, elapsedSeconds * 0.35f)
    )
}

private fun drawPalette(
    profile: VisualizerProfile,
    previousProfile: VisualizerProfile?,
    transition: Float,
    colors: ArtworkColors,
    settings: ComposeVisualizerSettings
): VisualizerPalette {
    val influence = if (settings.artworkColorsEnabled) 1f else 0f
    val target = MusicVisualizerEngine.paletteFromArtwork(
        profile = profile,
        artworkColors = colors,
        customization = settings.customization,
        artworkInfluence = influence
    )
    if (previousProfile == null || previousProfile == profile || transition >= 1f) return target
    val from = MusicVisualizerEngine.paletteFromArtwork(
        profile = previousProfile,
        artworkColors = colors,
        customization = settings.customization,
        artworkInfluence = influence
    )
    return MusicVisualizerEngine.interpolatePalette(from, target, transition)
}

private fun DrawScope.drawTurntableBackground(palette: VisualizerPalette) {
    val radius = min(size.width, size.height) / 2f
    val boundary = radius * MusicVisualizerEngine.OUTER_BOUNDARY_RADIUS_FRACTION
    val centreGlow = MusicVisualizerEngine.blendArgb(palette.background, palette.primary, 0.16f)
    val inner = MusicVisualizerEngine.blendArgb(palette.background, palette.primary, 0.09f)
    val edge = MusicVisualizerEngine.blendArgb(palette.backgroundDeep, palette.background, 0.34f)
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to Color(centreGlow),
                0.25f to Color(inner),
                0.66f to Color(palette.background),
                1f to Color(edge)
            ),
            center = Offset(center.x, center.y - radius * 0.12f),
            radius = boundary
        ),
        radius = boundary,
        center = center
    )
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to Color(palette.primary).copy(alpha = 0.18f),
                0.48f to Color(palette.secondary).copy(alpha = 0.07f),
                1f to Color(palette.background).copy(alpha = 0f)
            ),
            center = Offset(center.x - radius * 0.18f, center.y - radius * 0.24f),
            radius = radius * 0.78f
        ),
        radius = boundary,
        center = center
    )
}

private fun DrawScope.drawTurntableGlass(palette: VisualizerPalette) {
    val radius = min(size.width, size.height) / 2f
    val boundary = radius * MusicVisualizerEngine.OUTER_BOUNDARY_RADIUS_FRACTION
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to Color.Transparent,
                0.78f to Color(palette.background).copy(alpha = 0f),
                0.895f to Color.White.copy(alpha = 0.05f),
                0.975f to Color.White.copy(alpha = 0.11f),
                1f to Color.White.copy(alpha = 0.02f)
            ),
            center = center,
            radius = boundary
        ),
        radius = boundary,
        center = center
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.18f),
        radius = boundary * 0.998f,
        center = center,
        style = Stroke(width = radius * 0.0018f)
    )
}

private fun DrawScope.drawTurntableAura(palette: VisualizerPalette) {
    val radius = min(size.width, size.height) / 2f
    val colors = sweepColors(palette, 36) { color ->
        Color(MusicVisualizerEngine.blendArgb(color, palette.ring, 0.28f))
    }
    for ((widthFraction, alpha) in listOf(0.26f to 0.03f, 0.18f to 0.06f, 0.10f to 0.08f)) {
        drawCircle(
            brush = Brush.sweepGradient(colors = colors, center = center),
            radius = radius * 0.725f,
            center = center,
            alpha = alpha,
            style = Stroke(width = radius * widthFraction)
        )
    }
}

private data class ComposeBar(
    val start: Offset,
    val end: Offset,
    val width: Float,
    val energy: Float,
    val color: Int
)

private fun DrawScope.drawTurntableSpectrum(
    profile: VisualizerProfile,
    previousProfile: VisualizerProfile,
    palette: VisualizerPalette,
    previousPalette: VisualizerPalette,
    transition: Float,
    elapsedSeconds: Float,
    settings: ComposeVisualizerSettings
) {
    if (!settings.radialRaysEnabled) return
    val radius = min(size.width, size.height) / 2f
    val clip = Path().apply {
        addOval(
            Rect(
                center.x - radius * MusicVisualizerEngine.SPECTRUM_CLIP_RADIUS_FRACTION,
                center.y - radius * MusicVisualizerEngine.SPECTRUM_CLIP_RADIUS_FRACTION,
                center.x + radius * MusicVisualizerEngine.SPECTRUM_CLIP_RADIUS_FRACTION,
                center.y + radius * MusicVisualizerEngine.SPECTRUM_CLIP_RADIUS_FRACTION
            )
        )
    }
    val liveAudio = if (settings.batterySavingMode) {
        null
    } else {
        AudioSpectrumAnalyzer.snapshot.value.levelsOrNull()
    }
    val intensity = settings.movementIntensity.coerceIn(0.15f, 1f)
    val bars = ArrayList<ComposeBar>(profile.mainRayCount)
    val morphing = previousProfile != profile && transition < 1f

    clipPath(clip) {
        for (index in 0 until profile.mainRayCount) {
            val target = MusicVisualizerEngine.ray(
                profile = profile,
                index = index,
                count = profile.mainRayCount,
                elapsedSeconds = elapsedSeconds,
                intensity = intensity,
                audioBands = liveAudio,
                isPlaying = !settings.batterySavingMode
            )
            val ray: VisualizerRay = if (morphing) {
                val oldIndex = (index.toFloat() * previousProfile.mainRayCount /
                    profile.mainRayCount).toInt().coerceIn(0, previousProfile.mainRayCount - 1)
                val old = MusicVisualizerEngine.ray(
                    profile = previousProfile,
                    index = oldIndex,
                    count = previousProfile.mainRayCount,
                    elapsedSeconds = elapsedSeconds,
                    intensity = intensity,
                    audioBands = liveAudio,
                    isPlaying = !settings.batterySavingMode
                )
                MusicVisualizerEngine.interpolateRay(old, target, transition)
            } else {
                target
            }
            val baseColor = MusicVisualizerEngine.colorForAngle(palette, ray.angleRadians)
            val bright = MusicVisualizerEngine.blendArgb(
                baseColor,
                palette.highlight,
                (0.10f + 0.28f * ray.energy).coerceAtMost(0.36f)
            )
            val color = if (morphing) {
                val oldIndex = (index.toFloat() * previousProfile.mainRayCount /
                    profile.mainRayCount).toInt().coerceIn(0, previousProfile.mainRayCount - 1)
                val old = MusicVisualizerEngine.ray(
                    profile = previousProfile,
                    index = oldIndex,
                    count = previousProfile.mainRayCount,
                    elapsedSeconds = elapsedSeconds,
                    intensity = intensity,
                    audioBands = liveAudio,
                    isPlaying = !settings.batterySavingMode
                )
                MusicVisualizerEngine.blendArgb(
                    MusicVisualizerEngine.colorForAngle(previousPalette, old.angleRadians),
                    bright,
                    transition
                )
            } else {
                bright
            }
            val angle = ray.angleRadians.toFloat()
            val dirX = cos(angle)
            val dirY = sin(angle)
            val startRadius = radius * ray.startFraction
            val endRadius = min(
                radius * (ray.startFraction + ray.lengthFraction),
                radius * MusicVisualizerEngine.BAR_END_LIMIT_FRACTION
            )
            bars += ComposeBar(
                start = Offset(center.x + startRadius * dirX, center.y + startRadius * dirY),
                end = Offset(center.x + endRadius * dirX, center.y + endRadius * dirY),
                width = radius * MusicVisualizerEngine.BAR_WIDTH_FRACTION * ray.widthMultiplier,
                energy = ray.energy,
                color = color
            )
        }
        val glowLayers = listOf(2.35f to 0.07f, 1.72f to 0.12f, 1.28f to 0.19f)
        glowLayers.forEach { (widthFactor, alphaScale) ->
            bars.forEach { bar ->
                drawLine(
                    color = Color(bar.color).copy(alpha = (alphaScale + bar.energy * alphaScale).coerceIn(0f, 1f)),
                    start = bar.start,
                    end = bar.end,
                    strokeWidth = bar.width * widthFactor,
                    cap = StrokeCap.Round
                )
            }
        }
        bars.forEach { bar ->
            drawLine(
                color = Color(
                    MusicVisualizerEngine.blendArgb(bar.color, 0xFFFFFFFF.toInt(), 0.07f)
                ),
                start = bar.start,
                end = bar.end,
                strokeWidth = bar.width,
                cap = StrokeCap.Round
            )
        }
        bars.forEach { bar ->
            if (bar.energy > 0.58f) {
                drawLine(
                    color = Color(
                        MusicVisualizerEngine.blendArgb(bar.color, 0xFFFFFFFF.toInt(), 0.34f)
                    ).copy(alpha = 0.18f + bar.energy * 0.24f),
                    start = bar.start,
                    end = bar.end,
                    strokeWidth = bar.width * 0.24f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

private fun DrawScope.drawTurntableOuterRing(palette: VisualizerPalette) {
    val radius = min(size.width, size.height) / 2f
    val colors = sweepColors(palette, 48) { color ->
        Color(MusicVisualizerEngine.blendArgb(color, palette.ring, 0.56f))
    }
    val ringRadius = radius * MusicVisualizerEngine.RING_RADIUS_FRACTION
    val brush = Brush.sweepGradient(colors = colors, center = center)
    drawCircle(
        brush = brush,
        radius = ringRadius,
        center = center,
        alpha = 0.08f,
        style = Stroke(width = radius * 0.060f)
    )
    drawCircle(
        brush = brush,
        radius = ringRadius,
        center = center,
        alpha = 0.18f,
        style = Stroke(width = radius * 0.028f)
    )
    drawCircle(
        brush = brush,
        radius = ringRadius,
        center = center,
        alpha = 0.90f,
        style = Stroke(width = radius * MusicVisualizerEngine.RING_STROKE_FRACTION)
    )
    drawCircle(
        brush = brush,
        radius = ringRadius,
        center = center,
        alpha = 0.34f,
        style = Stroke(width = radius * 0.0018f)
    )
}

private fun DrawScope.drawTurntablePlatter(palette: VisualizerPalette) {
    val radius = min(size.width, size.height) / 2f
    val platterRadius = radius * MusicVisualizerEngine.PLATTER_RADIUS_FRACTION
    drawCircle(
        color = Color.Black.copy(alpha = 0.55f),
        radius = platterRadius * 1.02f,
        center = Offset(center.x, center.y + radius * 0.010f)
    )
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to Color(MusicVisualizerEngine.blendArgb(palette.backgroundDeep, palette.primary, 0.24f)),
                0.66f to Color(MusicVisualizerEngine.blendArgb(palette.background, palette.primary, 0.34f)),
                0.90f to Color(MusicVisualizerEngine.blendArgb(palette.backgroundDeep, palette.primary, 0.22f)),
                1f to Color(palette.backgroundDeep)
            ),
            center = center,
            radius = platterRadius
        ),
        radius = platterRadius,
        center = center
    )
    val metal = Brush.sweepGradient(
        colors = metalComposeColors(palette.primary, 32),
        center = center
    )
    drawCircle(
        brush = metal,
        radius = platterRadius * 0.996f,
        center = center,
        style = Stroke(width = radius * 0.010f)
    )
    drawCircle(
        color = Color(palette.highlight).copy(alpha = 0.29f),
        radius = platterRadius * 0.943f,
        center = center,
        style = Stroke(width = radius * 0.003f)
    )
    val innerColors = sweepColors(palette, 36) { color ->
        Color(MusicVisualizerEngine.blendArgb(color, palette.ring, 0.32f))
    }
    for ((widthFraction, alpha) in listOf(0.055f to 0.06f, 0.030f to 0.11f, 0.014f to 0.16f)) {
        drawCircle(
            brush = Brush.sweepGradient(colors = innerColors, center = center),
            radius = platterRadius * 0.975f,
            center = center,
            alpha = alpha,
            style = Stroke(width = radius * widthFraction)
        )
    }
}

private fun DrawScope.drawTurntableVinyl(
    palette: VisualizerPalette,
    rotationDegrees: Float
) {
    val radius = min(size.width, size.height) / 2f
    val vinylRadius = radius * MusicVisualizerEngine.VINYL_RADIUS_FRACTION
    val labelRadius = radius * MusicVisualizerEngine.LABEL_RING_RADIUS_FRACTION
    val vinylClip = Path().apply {
        addOval(
            Rect(
                center.x - vinylRadius, center.y - vinylRadius,
                center.x + vinylRadius, center.y + vinylRadius
            )
        )
    }
    clipPath(vinylClip) {
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0f to Color(MusicVisualizerEngine.blendArgb(0xFF202027.toInt(), palette.primary, 0.05f)),
                    0.38f to Color(0xFF111116.toInt()),
                    0.72f to Color(0xFF09090C.toInt()),
                    0.94f to Color(0xFF030305.toInt()),
                    1f to Color(0xFF111119.toInt())
                ),
                center = Offset(center.x - vinylRadius * 0.18f, center.y - vinylRadius * 0.24f),
                radius = vinylRadius * 1.45f
            ),
            radius = vinylRadius,
            center = center
        )
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = 0.07f),
                    Color.Black.copy(alpha = 0.03f),
                    Color.White.copy(alpha = 0.05f),
                    Color.Transparent
                ),
                start = Offset(center.x - vinylRadius, center.y - vinylRadius),
                end = Offset(center.x + vinylRadius, center.y + vinylRadius)
            ),
            radius = vinylRadius,
            center = center
        )
        rotate(degrees = rotationDegrees, pivot = center) {
            drawComposeGrooves(palette, radius, vinylRadius, labelRadius)
            val glintColor = Color(
                MusicVisualizerEngine.blendArgb(palette.highlight, 0xFFFFFFFF.toInt(), 0.38f)
            )
            drawArc(
                color = glintColor.copy(alpha = 0.10f),
                startAngle = -172f,
                sweepAngle = 38f,
                useCenter = false,
                topLeft = Offset(center.x - radius * 0.355f, center.y - radius * 0.355f),
                size = Size(radius * 0.71f, radius * 0.71f),
                style = Stroke(width = radius * 0.024f, cap = StrokeCap.Round)
            )
            drawArc(
                color = glintColor.copy(alpha = 0.08f),
                startAngle = 24f,
                sweepAngle = 28f,
                useCenter = false,
                topLeft = Offset(center.x - radius * 0.412f, center.y - radius * 0.412f),
                size = Size(radius * 0.824f, radius * 0.824f),
                style = Stroke(width = radius * 0.018f, cap = StrokeCap.Round)
            )
        }
        drawArc(
            color = Color.White.copy(alpha = 0.08f),
            startAngle = -164f,
            sweepAngle = 48f,
            useCenter = false,
            topLeft = Offset(center.x - vinylRadius * 0.76f, center.y - vinylRadius * 0.76f),
            size = Size(vinylRadius * 1.52f, vinylRadius * 1.52f),
            style = Stroke(width = radius * 0.058f, cap = StrokeCap.Round)
        )
        drawArc(
            color = Color.White.copy(alpha = 0.06f),
            startAngle = 18f,
            sweepAngle = 32f,
            useCenter = false,
            topLeft = Offset(center.x - vinylRadius * 0.82f, center.y - vinylRadius * 0.82f),
            size = Size(vinylRadius * 1.64f, vinylRadius * 1.64f),
            style = Stroke(width = radius * 0.034f, cap = StrokeCap.Round)
        )
        val rim = Brush.sweepGradient(colors = metalComposeColors(palette.primary, 32), center = center)
        drawCircle(
            brush = rim,
            radius = vinylRadius - radius * 0.0025f,
            center = center,
            style = Stroke(width = radius * 0.0075f)
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.58f),
            radius = labelRadius + radius * 0.010f,
            center = center,
            style = Stroke(width = radius * 0.020f)
        )
    }
}

private fun DrawScope.drawComposeGrooves(
    palette: VisualizerPalette,
    radius: Float,
    vinylRadius: Float,
    labelRadius: Float
) {
    val count = 42
    val startRadius = labelRadius + radius * 0.018f
    val endRadius = vinylRadius - radius * 0.013f
    val grooveBase = MusicVisualizerEngine.blendArgb(0xFFD8D8E2.toInt(), palette.primary, 0.12f)
    for (index in 0 until count) {
        val t = index.toFloat() / (count - 1).coerceAtLeast(1)
        val grooveRadius = startRadius + (endRadius - startRadius) * sqrt(t)
        val variation = 0.5f + 0.5f * sin(index * 1.73f + 0.4f)
        val width = radius * (0.0010f + 0.0007f * variation)
        drawCircle(
            color = Color(grooveBase).copy(alpha = ((20 + 30 * variation) / 255f).coerceIn(0f, 1f)),
            radius = grooveRadius,
            center = center,
            style = Stroke(width = width)
        )
        if (index % 7 == 0) {
            drawCircle(
                color = Color.Black.copy(alpha = 0.33f),
                radius = grooveRadius + width * 1.4f,
                center = center,
                style = Stroke(width = width * 1.2f)
            )
        }
    }
    drawCircle(
        color = Color.White.copy(alpha = 0.40f),
        radius = labelRadius + radius * 0.009f,
        center = center,
        style = Stroke(width = radius * 0.0022f)
    )
}

private fun DrawScope.drawLabelCollar(palette: VisualizerPalette) {
    val radius = min(size.width, size.height) / 2f
    val collarOuter = radius * MusicVisualizerEngine.LABEL_RING_RADIUS_FRACTION
    val artRadius = radius * MusicVisualizerEngine.ART_RADIUS_FRACTION
    val ringRadius = (collarOuter + artRadius) * 0.5f
    val ringWidth = (collarOuter - artRadius).coerceAtLeast(radius * 0.004f)
    drawCircle(
        brush = Brush.sweepGradient(
            colors = metalComposeColors(palette.highlight, 24),
            center = center
        ),
        radius = ringRadius,
        center = center,
        style = Stroke(width = ringWidth)
    )
    drawCircle(
        color = Color(palette.highlight).copy(alpha = 0.47f),
        radius = collarOuter * 0.997f,
        center = center,
        style = Stroke(width = radius * 0.0026f)
    )
    drawCircle(
        color = Color(palette.backgroundDeep).copy(alpha = 0.82f),
        radius = artRadius,
        center = center,
        style = Stroke(width = radius * 0.0032f)
    )
    drawCircle(
        color = Color(0xFF07070B.toInt()),
        radius = radius * 0.0105f,
        center = center
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.64f),
        radius = radius * 0.0028f,
        center = Offset(center.x - radius * 0.0025f, center.y - radius * 0.0030f)
    )
}

private fun DrawScope.drawTurntableTonearm(palette: VisualizerPalette) {
    val radius = min(size.width, size.height) / 2f
    val pivot = Offset(center.x + radius * 0.315f, center.y - radius * 0.255f)
    val elbowB = Offset(center.x + radius * 0.255f, center.y + radius * 0.070f)
    val head = Offset(center.x + radius * 0.108f, center.y + radius * 0.262f)
    val end = Offset(center.x + radius * 0.088f, center.y + radius * 0.300f)
    val arm = Path().apply {
        moveTo(pivot.x, pivot.y)
        cubicTo(
            center.x + radius * 0.283f, center.y - radius * 0.125f,
            elbowB.x + radius * 0.035f, elbowB.y,
            elbowB.x, elbowB.y
        )
        cubicTo(
            elbowB.x - radius * 0.035f, elbowB.y + radius * 0.072f,
            head.x - radius * 0.015f, head.y - radius * 0.028f,
            end.x, end.y
        )
    }
    drawPath(
        path = arm,
        color = Color.Black.copy(alpha = 0.36f),
        style = Stroke(
            width = radius * 0.026f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )
    drawPath(
        path = arm,
        color = Color(0xFF11121A.toInt()),
        style = Stroke(
            width = radius * 0.026f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )
    drawPath(
        path = arm,
        brush = Brush.linearGradient(
            colors = listOf(
                Color(0xFF343544.toInt()),
                Color(0xFFD4D3DC.toInt()),
                Color(0xFF7E7D8C.toInt()),
                Color(0xFFE5E1D8.toInt()),
                Color(0xFF5D5A65.toInt())
            ),
            start = Offset(pivot.x - radius * 0.03f, pivot.y - radius * 0.02f),
            end = end
        ),
        style = Stroke(
            width = radius * 0.018f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )
    drawPath(
        path = arm,
        color = Color.White.copy(alpha = 0.38f),
        style = Stroke(
            width = radius * 0.0045f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )

    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFCAC8D3.toInt()), Color(0xFF626172.toInt()), Color(0xFF191923.toInt())),
            center = Offset(pivot.x - radius * 0.015f, pivot.y - radius * 0.016f),
            radius = radius * 0.058f
        ),
        radius = radius * 0.052f,
        center = pivot
    )
    drawCircle(
        color = Color(0xFF0C0C12.toInt()),
        radius = radius * 0.052f,
        center = pivot,
        style = Stroke(width = radius * 0.006f)
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFEDE8DD.toInt()), Color(0xFF9F9CAA.toInt()), Color(0xFF34333F.toInt())),
            center = Offset(pivot.x - radius * 0.008f, pivot.y - radius * 0.010f),
            radius = radius * 0.031f
        ),
        radius = radius * 0.030f,
        center = pivot
    )
    drawCircle(color = Color(0xFF111118.toInt()), radius = radius * 0.011f, center = pivot)
    drawCircle(
        color = Color.White.copy(alpha = 0.64f),
        radius = radius * 0.0038f,
        center = Offset(pivot.x - radius * 0.004f, pivot.y - radius * 0.004f)
    )
    val weight = Offset(pivot.x + radius * 0.035f, pivot.y - radius * 0.028f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFD2D0D9.toInt()), Color(0xFF797888.toInt()), Color(0xFF20202A.toInt())),
            center = Offset(weight.x - radius * 0.010f, weight.y - radius * 0.012f),
            radius = radius * 0.040f
        ),
        radius = radius * 0.038f,
        center = weight
    )
    drawCircle(
        color = Color(0xFF161620.toInt()),
        radius = radius * 0.031f,
        center = weight,
        style = Stroke(width = radius * 0.004f)
    )

    val directionX = end.x - head.x
    val directionY = end.y - head.y
    val angle = Math.toDegrees(kotlin.math.atan2(directionY.toDouble(), directionX.toDouble())).toFloat()
    rotate(angle, pivot = end) {
        val topLeft = Offset(end.x - radius * 0.070f, end.y - radius * 0.019f)
        val headSize = Size(radius * 0.098f, radius * 0.038f)
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFF4C4A57.toInt()),
                    Color(0xFFD8D1C5.toInt()),
                    Color(0xFF8B8791.toInt()),
                    Color(0xFF393640.toInt())
                ),
                start = Offset(topLeft.x, topLeft.y),
                end = Offset(topLeft.x + headSize.width, topLeft.y + headSize.height)
            ),
            topLeft = topLeft,
            size = headSize,
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius * 0.016f)
        )
        drawRoundRect(
            color = Color(palette.backgroundDeep).copy(alpha = 0.72f),
            topLeft = topLeft,
            size = headSize,
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius * 0.016f),
            style = Stroke(width = radius * 0.0035f)
        )
        drawCircle(color = Color(0xFF1B1A22.toInt()), radius = radius * 0.0055f, center = Offset(end.x - radius * 0.050f, end.y))
        drawCircle(color = Color(0xFF1B1A22.toInt()), radius = radius * 0.0045f, center = Offset(end.x - radius * 0.006f, end.y))
        drawLine(
            color = Color(0xFFEAE6DF.toInt()),
            start = Offset(end.x + radius * 0.024f, end.y + radius * 0.004f),
            end = Offset(end.x + radius * 0.034f, end.y + radius * 0.017f),
            strokeWidth = radius * 0.004f,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = Color(0xFFB5B3C4.toInt()),
            radius = radius * 0.0045f,
            center = Offset(end.x + radius * 0.035f, end.y + radius * 0.019f)
        )
    }
}

private fun DrawScope.drawTurntableHardware(palette: VisualizerPalette) {
    val radius = min(size.width, size.height) / 2f
    val screwAngles = floatArrayOf(-128f, 162f, 47f)
    screwAngles.forEachIndexed { index, angleDegrees ->
        val angle = angleDegrees * DEG_TO_RAD
        val r = radius * if (index == 0) 0.500f else 0.505f
        val x = center.x + r * cos(angle)
        val y = center.y + r * sin(angle)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFE3E0DA.toInt()), Color(0xFF888593.toInt()), Color(0xFF24232D.toInt())),
                center = Offset(x - radius * 0.005f, y - radius * 0.005f),
                radius = radius * 0.017f
            ),
            radius = radius * 0.0145f,
            center = Offset(x, y)
        )
        drawCircle(
            color = Color(0xFF111119.toInt()),
            radius = radius * 0.0145f,
            center = Offset(x, y),
            style = Stroke(width = radius * 0.0022f)
        )
        val slotAngle = angle + 0.65f
        drawLine(
            color = Color(0xFF262630.toInt()),
            start = Offset(x - cos(slotAngle) * radius * 0.006f, y - sin(slotAngle) * radius * 0.006f),
            end = Offset(x + cos(slotAngle) * radius * 0.006f, y + sin(slotAngle) * radius * 0.006f),
            strokeWidth = radius * 0.0025f,
            cap = StrokeCap.Round
        )
    }
    for (index in 0 until 4) {
        val angle = (54f + index * 6f) * DEG_TO_RAD
        val r0 = radius * 0.462f
        val r1 = radius * (if (index % 2 == 0) 0.486f else 0.478f)
        drawLine(
            color = Color(palette.highlight).copy(alpha = 0.31f),
            start = Offset(center.x + r0 * cos(angle), center.y + r0 * sin(angle)),
            end = Offset(center.x + r1 * cos(angle), center.y + r1 * sin(angle)),
            strokeWidth = radius * 0.0035f,
            cap = StrokeCap.Round
        )
    }
}

private fun sweepColors(palette: VisualizerPalette, steps: Int, transform: (Int) -> Color): List<Color> =
    List(steps + 1) { index ->
        val angle = index.toFloat() / steps * TWO_PI
        transform(MusicVisualizerEngine.colorForAngle(palette, angle.toDouble()))
    }

private fun metalComposeColors(tint: Int, steps: Int): List<Color> {
    val dark = 0xFF12141D.toInt()
    val mid = MusicVisualizerEngine.blendArgb(0xFF67697B.toInt(), tint, 0.16f)
    val light = MusicVisualizerEngine.blendArgb(0xFFDDD9D2.toInt(), tint, 0.12f)
    return List(steps + 1) { index ->
        val angle = index.toFloat() / steps * TWO_PI
        val t = (0.5f + 0.5f * cos(angle - 0.72f)).coerceIn(0f, 1f)
        Color(
            if (t < 0.5f) {
                MusicVisualizerEngine.blendArgb(dark, mid, t * 2f)
            } else {
                MusicVisualizerEngine.blendArgb(mid, light, (t - 0.5f) * 2f)
            }
        )
    }
}
