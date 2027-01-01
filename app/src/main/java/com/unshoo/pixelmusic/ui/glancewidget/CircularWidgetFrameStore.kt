package com.unshoo.pixelmusic.ui.glancewidget

import androidx.glance.GlanceId
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import com.unshoo.pixelmusic.data.model.PlayerInfo
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory hand-off for 10 Hz circular-widget frames.
 *
 * Glance's persisted state is perfect for track, artwork and preference changes, but writing a
 * [PlayerInfo] containing artwork bytes to DataStore ten times a second is needlessly expensive.
 * While the playback-service animation loop is active it deposits each frame here and asks the
 * widget to recompose directly. The persisted state remains the durable cold-start fallback and
 * receives the final frame once motion settles.
 */
internal object CircularWidgetFrameStore {
    private val frames = ConcurrentHashMap<String, MutableState<PlayerInfo?>>()

    fun put(glanceId: GlanceId, playerInfo: PlayerInfo) {
        val state = frameState(glanceId)
        Snapshot.withMutableSnapshot {
            state.value = playerInfo
        }
    }

    fun get(glanceId: GlanceId): PlayerInfo? = frames[glanceId.toString()]?.value

    fun contains(glanceId: GlanceId): Boolean = frames[glanceId.toString()]?.value != null

    /**
     * Returns the observable slot for a widget. Reading [State.value] inside the Glance
     * composition makes frame writes invalidate that composition without touching DataStore.
     */
    fun frameState(glanceId: GlanceId): MutableState<PlayerInfo?> =
        frames.getOrPut(glanceId.toString()) { mutableStateOf(null) }

    fun remove(glanceId: GlanceId) {
        val state = frames.remove(glanceId.toString())
        if (state != null) {
            Snapshot.withMutableSnapshot {
                state.value = null
            }
        }
    }

    fun clear() {
        frames.values.forEach { state ->
            Snapshot.withMutableSnapshot {
                state.value = null
            }
        }
        frames.clear()
    }
}
