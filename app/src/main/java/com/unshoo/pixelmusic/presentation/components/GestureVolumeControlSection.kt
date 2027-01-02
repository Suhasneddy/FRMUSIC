package com.unshoo.pixelmusic.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.unshoo.pixelmusic.R
import com.unshoo.pixelmusic.data.model.GestureVolumeSensitivity
import com.unshoo.pixelmusic.data.model.GestureVolumeSettings
import com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngine
import com.unshoo.pixelmusic.presentation.volume.ArcVolumeActivity
import com.unshoo.pixelmusic.presentation.screens.SettingsSection
import com.unshoo.pixelmusic.presentation.screens.SwitchSettingItem

/**
 * Small, self-contained settings block for the upper-arc volume gesture.
 * The same media-stream volume used by Equalizer is controlled by this feature.
 */
@Composable
fun GestureVolumeControlSection(
    settings: GestureVolumeSettings,
    onEnabledChange: (Boolean) -> Unit,
    onSensitivityChange: (GestureVolumeSensitivity) -> Unit,
    onFullArcAdjustmentChange: (Int) -> Unit,
    onHapticsChange: (Boolean) -> Unit,
    onIndicatorChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxWidth()) {
        SwitchSettingItem(
            title = stringResource(R.string.gesture_volume_enable_title),
            subtitle = stringResource(R.string.gesture_volume_enable_subtitle),
            checked = settings.enabled,
            onCheckedChange = onEnabledChange,
            leadingIcon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
            }
        )
        AnimatedVisibility(
            visible = settings.enabled,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ChoiceRow(
                    title = stringResource(R.string.gesture_volume_sensitivity_title),
                    subtitle = stringResource(R.string.gesture_volume_sensitivity_subtitle),
                    options = GestureVolumeSensitivity.entries.map { sensitivity ->
                        ChoiceOption(
                            label = stringResource(sensitivityLabelRes(sensitivity)),
                            selected = settings.sensitivity == sensitivity,
                            onClick = { onSensitivityChange(sensitivity) }
                        )
                    }
                )
                ChoiceRow(
                    title = stringResource(R.string.gesture_volume_full_arc_title),
                    subtitle = stringResource(R.string.gesture_volume_full_arc_subtitle),
                    options = GestureVolumeSettings.FULL_ARC_OPTIONS.map { percent ->
                        ChoiceOption(
                            label = stringResource(
                                R.string.gesture_volume_full_arc_value,
                                percent
                            ),
                            selected = settings.fullArcAdjustmentPercent == percent,
                            onClick = { onFullArcAdjustmentChange(percent) }
                        )
                    }
                )
                SwitchSettingItem(
                    title = stringResource(R.string.gesture_volume_haptics_title),
                    subtitle = stringResource(R.string.gesture_volume_haptics_subtitle),
                    checked = settings.hapticsEnabled,
                    onCheckedChange = onHapticsChange,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Vibration,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                )
                SwitchSettingItem(
                    title = stringResource(R.string.gesture_volume_indicator_title),
                    subtitle = stringResource(R.string.gesture_volume_indicator_subtitle),
                    checked = settings.indicatorEnabled,
                    onCheckedChange = onIndicatorChange,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                )
                Text(
                    text = stringResource(R.string.gesture_volume_widget_note),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        // Always available: the lower colour arc must remain reachable even when the volume
        // gesture is switched off. The widget's upper-ring tap opens the same activity.
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable {
                    context.startActivity(
                        ArcVolumeActivity.createIntent(
                            context,
                            MusicVisualizerEngine.defaultPalette()
                        )
                    )
                }
        ) {
            Text(
                text = stringResource(R.string.gesture_volume_open_panel),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                textAlign = TextAlign.Center
            )
        }
    }
}

private data class ChoiceOption(
    val label: String,
    val selected: Boolean,
    val onClick: () -> Unit
)

@Composable
private fun ChoiceRow(
    title: String,
    subtitle: String,
    options: List<ChoiceOption>
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                options.forEach { option ->
                    Surface(
                        color = if (option.selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = option.onClick)
                    ) {
                        Text(
                            text = option.label,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 11.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (option.selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            textAlign = TextAlign.Center,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

private fun sensitivityLabelRes(sensitivity: GestureVolumeSensitivity): Int = when (sensitivity) {
    GestureVolumeSensitivity.LOW -> R.string.gesture_volume_low
    GestureVolumeSensitivity.MEDIUM -> R.string.gesture_volume_medium
    GestureVolumeSensitivity.HIGH -> R.string.gesture_volume_high
}
