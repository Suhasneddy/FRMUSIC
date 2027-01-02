package com.unshoo.pixelmusic.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.unshoo.pixelmusic.R
import com.unshoo.pixelmusic.data.model.VisualizerColorChannel
import com.unshoo.pixelmusic.data.model.VisualizerCustomization
import com.unshoo.pixelmusic.data.preferences.VisualizerSettings
import com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngine
import com.unshoo.pixelmusic.data.visualizer.VisualizerPalette
import com.unshoo.pixelmusic.data.visualizer.VisualizerProfile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun VisualizerColorStudioDialog(
    settings: VisualizerSettings,
    onDismiss: () -> Unit,
    onSelectPreset: (String) -> Unit,
    onCustomColor: (VisualizerColorChannel, Int) -> Unit,
    onReset: () -> Unit
) {
    val customization = settings.customization.sanitized()
    val palette = remember(customization) {
        MusicVisualizerEngine.previewPalette(customization)
    }
    var editingChannel by remember { mutableStateOf<VisualizerColorChannel?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 24.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.vinyl_studio_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.vinyl_studio_entry_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.vinyl_studio_done),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VisualizerPalettePreview(
                        palette = palette,
                        modifier = Modifier.size(116.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.vinyl_studio_presets),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(presetLabelRes(customization.preset)),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                palette.primary, palette.secondary, palette.highlight,
                                palette.ring, palette.control
                            ).forEach { color ->
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(Color(color))
                                )
                            }
                        }
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(VisualizerCustomization.STUDIO_PRESETS, key = { it }) { preset ->
                        val selected = customization.preset == preset
                        val chipPalette = remember(preset) {
                            MusicVisualizerEngine.previewPalette(
                                VisualizerCustomization(preset = preset)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectPreset(preset) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                if (preset != VisualizerCustomization.PRESET_AUTO) {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(Color(chipPalette.primary))
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(Color(chipPalette.control))
                                    )
                                }
                                Text(
                                    text = stringResource(presetLabelRes(preset)),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.vinyl_studio_custom_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.vinyl_studio_custom_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                VisualizerColorChannel.entries.forEach { channel ->
                    val channelColor = palette.colorFor(channel)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { editingChannel = channel }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(Color(channelColor))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(channelLabelRes(channel)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "#%06X".format(channelColor and 0xFFFFFF),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = stringResource(R.string.vinyl_studio_custom),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onReset) {
                        Text(stringResource(R.string.vinyl_studio_reset))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.vinyl_studio_done))
                    }
                }
            }
        }
    }

    editingChannel?.let { channel ->
        VisualizerColorPickerDialog(
            channel = channel,
            initialColor = palette.colorFor(channel),
            onDismiss = { editingChannel = null },
            onConfirm = { color ->
                onCustomColor(channel, color)
                editingChannel = null
            }
        )
    }
}

@Composable
private fun VisualizerPalettePreview(
    palette: VisualizerPalette,
    modifier: Modifier = Modifier
) {
    val profile = remember {
        MusicVisualizerEngine.createProfile(
            trackIdentifier = "vinyl-color-studio-preview",
            artist = "FRMUSIC",
            title = "Midnight Drive",
            genre = "EDM"
        )
    }
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(Color(palette.background))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = minOf(size.width, size.height) / 2f
            val drawCenter = center
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(palette.background), Color(palette.backgroundDeep)),
                    center = drawCenter,
                    radius = radius
                ),
                radius = radius * 0.96f,
                center = drawCenter
            )
            drawCircle(
                color = Color(palette.ring),
                radius = radius * MusicVisualizerEngine.RING_RADIUS_FRACTION,
                center = drawCenter,
                alpha = 0.85f,
                style = Stroke(width = radius * 0.035f)
            )
            val barCount = 40
            for (index in 0 until barCount) {
                val theta = index.toFloat() / barCount
                val angle = theta * (2f * PI.toFloat())
                val wave = 0.45f + 0.35f * sin(theta * 10f + index * 0.31f) +
                    0.20f * cos(theta * 4f - 0.8f)
                val start = radius * MusicVisualizerEngine.SPECTRUM_START_FRACTION
                val end = min(
                    radius * MusicVisualizerEngine.BAR_END_LIMIT_FRACTION,
                    start + radius * (0.035f + 0.17f * wave.coerceIn(0f, 1f))
                )
                drawLine(
                    color = Color(MusicVisualizerEngine.colorForAngle(palette, angle.toDouble())),
                    start = drawCenter + androidx.compose.ui.geometry.Offset(
                        cos(angle) * start, sin(angle) * start
                    ),
                    end = drawCenter + androidx.compose.ui.geometry.Offset(
                        cos(angle) * end, sin(angle) * end
                    ),
                    strokeWidth = radius * 0.030f,
                    cap = StrokeCap.Round
                )
            }
            drawCircle(
                color = Color(palette.backgroundDeep),
                radius = radius * MusicVisualizerEngine.PLATTER_RADIUS_FRACTION,
                center = drawCenter
            )
            drawCircle(
                color = Color(palette.ring),
                radius = radius * MusicVisualizerEngine.PLATTER_RADIUS_FRACTION,
                center = drawCenter,
                alpha = 0.50f,
                style = Stroke(width = radius * 0.035f)
            )
            drawCircle(
                color = Color(0xFF08080B.toInt()),
                radius = radius * MusicVisualizerEngine.VINYL_RADIUS_FRACTION,
                center = drawCenter
            )
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color(palette.control),
                        Color(palette.highlight),
                        Color(palette.primary)
                    ),
                    center = drawCenter
                ),
                radius = radius * MusicVisualizerEngine.ART_RADIUS_FRACTION,
                center = drawCenter
            )
            drawCircle(
                color = Color(palette.control),
                radius = radius * 0.085f,
                center = drawCenter + androidx.compose.ui.geometry.Offset(0f, radius * 0.24f)
            )
            drawCircle(
                color = Color(palette.backgroundDeep),
                radius = radius * 0.030f,
                center = drawCenter + androidx.compose.ui.geometry.Offset(0f, radius * 0.24f)
            )
        }
    }
}

@Composable
private fun VisualizerColorPickerDialog(
    channel: VisualizerColorChannel,
    initialColor: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var red by remember(initialColor) { mutableIntStateOf((initialColor ushr 16) and 0xFF) }
    var green by remember(initialColor) { mutableIntStateOf((initialColor ushr 8) and 0xFF) }
    var blue by remember(initialColor) { mutableIntStateOf(initialColor and 0xFF) }
    val pickedColor = Color(red = red, green = green, blue = blue).toArgb()
    val quickColors = remember {
        val base = MusicVisualizerEngine.defaultPalette()
        listOf(
            base.background, base.backgroundDeep, base.primary, base.secondary,
            base.highlight, base.ring, base.control, base.text
        ).distinct()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(
                    R.string.vinyl_studio_color_title,
                    stringResource(channelLabelRes(channel))
                ),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(pickedColor))
                    )
                    Column {
                        Text(
                            text = "#%06X".format(pickedColor and 0xFFFFFF),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.vinyl_studio_custom_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    quickColors.forEach { color ->
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(color))
                                .clickable {
                                    red = (color ushr 16) and 0xFF
                                    green = (color ushr 8) and 0xFF
                                    blue = color and 0xFF
                                }
                        )
                    }
                }
                ColorChannelSlider(
                    label = stringResource(R.string.vinyl_studio_red),
                    value = red,
                    tint = Color(0xFFE75C68),
                    onValueChange = { red = it }
                )
                ColorChannelSlider(
                    label = stringResource(R.string.vinyl_studio_green),
                    value = green,
                    tint = Color(0xFF6FD58A),
                    onValueChange = { green = it }
                )
                ColorChannelSlider(
                    label = stringResource(R.string.vinyl_studio_blue),
                    value = blue,
                    tint = Color(0xFF6E9BFF),
                    onValueChange = { blue = it }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(pickedColor and 0xFFFFFF) }) {
                Text(stringResource(R.string.vinyl_studio_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.vinyl_studio_cancel))
            }
        }
    )
}

@Composable
private fun ColorChannelSlider(
    label: String,
    value: Int,
    tint: Color,
    onValueChange: (Int) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = tint
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.roundToInt().coerceIn(0, 255)) },
            valueRange = 0f..255f,
            modifier = Modifier.fillMaxWidth().height(32.dp)
        )
    }
}

private fun VisualizerPalette.colorFor(channel: VisualizerColorChannel): Int = when (channel) {
    VisualizerColorChannel.Background -> background
    VisualizerColorChannel.Primary -> primary
    VisualizerColorChannel.Secondary -> secondary
    VisualizerColorChannel.Highlight -> highlight
    VisualizerColorChannel.Ring -> ring
    VisualizerColorChannel.Control -> control
    VisualizerColorChannel.Text -> text
}

private fun presetLabelRes(preset: String): Int = when (preset) {
    VisualizerCustomization.PRESET_AUTO -> R.string.vinyl_studio_auto
    VisualizerCustomization.PRESET_CUSTOM -> R.string.vinyl_studio_custom
    VisualizerCustomization.PRESET_MANUAL_HUE -> R.string.vinyl_studio_preset_manual_hue
    VisualizerCustomization.PRESET_VIOLET -> R.string.vinyl_studio_preset_violet
    VisualizerCustomization.PRESET_MAGENTA -> R.string.vinyl_studio_preset_magenta
    VisualizerCustomization.PRESET_GOLD -> R.string.vinyl_studio_preset_gold
    VisualizerCustomization.PRESET_TEAL -> R.string.vinyl_studio_preset_teal
    VisualizerCustomization.PRESET_AMBER -> R.string.vinyl_studio_preset_amber
    VisualizerCustomization.PRESET_ROSE -> R.string.vinyl_studio_preset_rose
    VisualizerCustomization.PRESET_EMERALD -> R.string.vinyl_studio_preset_emerald
    VisualizerCustomization.PRESET_ICE -> R.string.vinyl_studio_preset_ice
    else -> R.string.vinyl_studio_auto
}

private fun channelLabelRes(channel: VisualizerColorChannel): Int = when (channel) {
    VisualizerColorChannel.Background -> R.string.vinyl_studio_channel_background
    VisualizerColorChannel.Primary -> R.string.vinyl_studio_channel_primary
    VisualizerColorChannel.Secondary -> R.string.vinyl_studio_channel_secondary
    VisualizerColorChannel.Highlight -> R.string.vinyl_studio_channel_highlight
    VisualizerColorChannel.Ring -> R.string.vinyl_studio_channel_ring
    VisualizerColorChannel.Control -> R.string.vinyl_studio_channel_control
    VisualizerColorChannel.Text -> R.string.vinyl_studio_channel_text
}
