package com.unshoo.pixelmusic.data.service

import android.content.Context
import android.media.AudioManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Single app-wide controller for the user-facing media volume.
 *
 * FRMUSIC already exposes the system music-stream volume in Equalizer. The upper-arc gesture and
 * the home-screen widget's volume dial reuse that same [AudioManager.STREAM_MUSIC] mechanism
 * instead of introducing a second player-volume level that would fight ReplayGain or drift from
 * the hardware volume keys. One shared flow keeps Equalizer and every gesture surface in sync.
 *
 * This intentionally changes only the media stream; it does not touch the app's own ExoPlayer
 * `volume` property, which is owned by ReplayGain/transition ramps.
 */
@Singleton
class MediaVolumeController @Inject constructor(
    @ApplicationContext context: Context
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _volume = MutableStateFlow(readVolume())
    val volume: StateFlow<Float> = _volume.asStateFlow()

    /** Reads the hardware/system state again, e.g. when a foreground surface reopens. */
    fun refresh(): Float {
        val current = readVolume()
        _volume.value = current
        return current
    }

    /**
     * Sets media volume from a normalized 0..1 value. The system quantizes to its own stream
     * steps, so this returns the actual fraction after the change. Repeated identical targets do
     * not call [AudioManager.setStreamVolume] again.
     */
    fun setVolume(fraction: Float): Float {
        val requested = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else _volume.value
        val bounds = streamBounds()
        val span = bounds.second - bounds.first
        val targetStep = if (span <= 0) bounds.first else {
            bounds.first + (requested * span).roundToInt()
        }.coerceIn(bounds.first, bounds.second)
        val currentStep = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            .coerceIn(bounds.first, bounds.second)
        if (targetStep != currentStep) {
            runCatching {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
            }.onFailure { error ->
                Timber.tag(TAG).w(error, "Unable to set media stream volume to %d", targetStep)
            }
        }
        return refresh()
    }

    /** Accessible one-step adjustment used by the volume dial's speaker buttons. */
    fun adjustBySteps(deltaSteps: Int): Float {
        val bounds = streamBounds()
        val currentStep = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val targetStep = (currentStep + deltaSteps).coerceIn(bounds.first, bounds.second)
        if (targetStep != currentStep) {
            runCatching {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
            }.onFailure { error ->
                Timber.tag(TAG).w(error, "Unable to step media stream volume to %d", targetStep)
            }
        }
        return refresh()
    }

    private fun readVolume(): Float = runCatching {
        val bounds = streamBounds()
        val span = bounds.second - bounds.first
        if (span <= 0) {
            0f
        } else {
            val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                .coerceIn(bounds.first, bounds.second)
            (current - bounds.first).toFloat() / span.toFloat()
        }
    }.getOrElse { error ->
        Timber.tag(TAG).w(error, "Unable to read media stream volume")
        0f
    }.coerceIn(0f, 1f)

    private fun streamBounds(): Pair<Int, Int> {
        val maximum = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val minimum = audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC)
            .coerceIn(0, maximum)
        return minimum to maximum
    }

    private companion object {
        const val TAG = "MediaVolumeController"
    }
}
