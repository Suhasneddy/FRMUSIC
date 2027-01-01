package com.unshoo.pixelmusic.ui.glancewidget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import com.unshoo.pixelmusic.data.preferences.UserPreferencesRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber

class WidgetUpdateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != ACTION_WIDGET_UPDATE_PLAYBACK_STATE &&
            action != ACTION_VISUALIZER_SETTINGS_CHANGED
        ) {
            return
        }

        val pendingResult = goAsync()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        scope.launch {
            try {
                val glanceAppWidgetManager = GlanceAppWidgetManager(context)

                if (action == ACTION_VISUALIZER_SETTINGS_CHANGED) {
                    val repository = EntryPointAccessors.fromApplication(
                        context.applicationContext,
                        WidgetSettingsEntryPoint::class.java
                    ).userPreferencesRepository()
                    val options = repository.visualizerSettingsFlow.first().toWidgetOptions()
                    val circularIds = glanceAppWidgetManager.getGlanceIds(
                        CircularVisualizerWidget::class.java
                    )
                    circularIds.forEach { glanceId ->
                        val liveFrame = CircularWidgetFrameStore.get(glanceId)
                        if (liveFrame != null) {
                            // A running playback loop owns the durable state. Refreshing the
                            // in-memory frame gives immediate feedback without another disk write.
                            CircularWidgetFrameStore.put(
                                glanceId,
                                liveFrame.copy(visualizerOptions = options)
                            )
                        } else {
                            updateAppWidgetState(
                                context,
                                PlayerInfoStateDefinition,
                                glanceId
                            ) { playerInfo ->
                                playerInfo.copy(visualizerOptions = options)
                            }
                        }
                        CircularVisualizerWidget().update(context, glanceId)
                    }
                    return@launch
                }

                val glanceIds = glanceAppWidgetManager.getGlanceIds(PixelPlayerGlanceWidget::class.java)
                glanceIds.forEach { glanceId ->
                    PixelPlayerGlanceWidget().update(context, glanceId)
                }

                val barGlanceIds = glanceAppWidgetManager.getGlanceIds(BarWidget4x1::class.java)
                barGlanceIds.forEach { glanceId ->
                    BarWidget4x1().update(context, glanceId)
                }

                val controlGlanceIds = glanceAppWidgetManager.getGlanceIds(ControlWidget4x2::class.java)
                controlGlanceIds.forEach { glanceId ->
                    ControlWidget4x2().update(context, glanceId)
                }

                val gridGlanceIds = glanceAppWidgetManager.getGlanceIds(GridWidget2x2::class.java)
                gridGlanceIds.forEach { glanceId ->
                    GridWidget2x2().update(context, glanceId)
                }

                val circularGlanceIds =
                    glanceAppWidgetManager.getGlanceIds(CircularVisualizerWidget::class.java)
                circularGlanceIds.forEach { glanceId ->
                    CircularVisualizerWidget().update(context, glanceId)
                }
            } catch (e: Exception) {
                Timber.tag("WidgetUpdateReceiver").e(e, "Error updating widgets")
            } finally {
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    companion object {
        const val ACTION_WIDGET_UPDATE_PLAYBACK_STATE =
            "com.unshoo.pixelmusic.ACTION_WIDGET_UPDATE_PLAYBACK_STATE"
        const val ACTION_VISUALIZER_SETTINGS_CHANGED =
            "com.unshoo.pixelmusic.ACTION_VISUALIZER_SETTINGS_CHANGED"
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetSettingsEntryPoint {
    fun userPreferencesRepository(): UserPreferencesRepository
}
