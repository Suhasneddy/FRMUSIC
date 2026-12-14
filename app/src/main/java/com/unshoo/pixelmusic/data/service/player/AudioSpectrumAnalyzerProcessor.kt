package com.unshoo.pixelmusic.data.service.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sqrt

data class AudioSpectrumSnapshot(
    val bass: Float = 0f,
    val midrange: Float = 0f,
    val treble: Float = 0f,
    val sampledAtNanos: Long = 0L
) {
    val isAvailable: Boolean get() = sampledAtNanos > 0L

    fun levelsOrNull(nowNanos: Long = System.nanoTime()): FloatArray? {
        return if (isAvailable && nowNanos - sampledAtNanos in 0..MAX_SAMPLE_AGE_NANOS) {
            floatArrayOf(bass, midrange, treble)
        } else {
            null
        }
    }

    private companion object {
        const val MAX_SAMPLE_AGE_NANOS = 750_000_000L
    }
}

object AudioSpectrumAnalyzer {
    private val _snapshot = MutableStateFlow(AudioSpectrumSnapshot())
    val snapshot: StateFlow<AudioSpectrumSnapshot> = _snapshot.asStateFlow()

    internal fun publish(bass: Float, midrange: Float, treble: Float) {
        _snapshot.value = AudioSpectrumSnapshot(
            bass = bass.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f,
            midrange = midrange.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f,
            treble = treble.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f,
            sampledAtNanos = System.nanoTime()
        )
    }

    internal fun clear() {
        _snapshot.value = AudioSpectrumSnapshot()
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
class AudioSpectrumAnalyzerProcessor : AudioProcessor {
    private var inputFormat = AudioFormat.NOT_SET
    private var outputFormat = AudioFormat.NOT_SET
    private var outputBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var inputEnded = false
    private var windowSize = 0
    private var frameCount = 0
    private var channelCount = 0
    private var coefficients = DoubleArray(BAND_COUNT)
    private val firstStates = DoubleArray(BAND_COUNT)
    private val secondStates = DoubleArray(BAND_COUNT)
    private var smoothedLevels = FloatArray(BAND_COUNT)

    override fun configure(inputAudioFormat: AudioFormat): AudioFormat {
        if (
            inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            inputFormat = AudioFormat.NOT_SET
            outputFormat = AudioFormat.NOT_SET
            return inputAudioFormat
        }
        if (inputAudioFormat.sampleRate <= 0 || inputAudioFormat.channelCount <= 0) {
            inputFormat = AudioFormat.NOT_SET
            outputFormat = AudioFormat.NOT_SET
            return inputAudioFormat
        }

        inputFormat = inputAudioFormat
        outputFormat = inputAudioFormat
        channelCount = inputAudioFormat.channelCount
        windowSize = nextPowerOfTwo((inputAudioFormat.sampleRate / TARGET_UPDATES_PER_SECOND).coerceAtLeast(1))
        val bandBins = intArrayOf(4, 40, 256)
        coefficients = DoubleArray(BAND_COUNT) { band ->
            val frequency = inputAudioFormat.sampleRate.toDouble() * bandBins[band] / windowSize
            2.0 * cos(2.0 * PI * frequency / inputAudioFormat.sampleRate)
        }
        resetWindow()
        return inputAudioFormat
    }

    override fun isActive(): Boolean = outputFormat != AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!isActive()) return

        val passThroughBuffer = inputBuffer.slice()
        val samples = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
        val bytesPerSample = if (inputFormat.encoding == C.ENCODING_PCM_FLOAT) {
            Float.SIZE_BYTES
        } else {
            Short.SIZE_BYTES
        }
        val bytesPerFrame = bytesPerSample * channelCount
        val frameLimit = samples.position() + samples.remaining() -
            samples.remaining() % bytesPerFrame
        samples.limit(frameLimit)

        while (samples.remaining() >= bytesPerFrame) {
            var monoSample = 0f
            repeat(channelCount) {
                monoSample += if (inputFormat.encoding == C.ENCODING_PCM_FLOAT) {
                    samples.float.takeIf(Float::isFinite)?.coerceIn(-1f, 1f) ?: 0f
                } else {
                    (samples.short.toFloat() / Short.MAX_VALUE).coerceIn(-1f, 1f)
                }
            }
            analyzeSample(monoSample / channelCount)
        }

        inputBuffer.position(inputBuffer.limit())
        outputBuffer = passThroughBuffer
    }

    private fun analyzeSample(sample: Float) {
        for (band in 0 until BAND_COUNT) {
            val next = sample + coefficients[band] * firstStates[band] - secondStates[band]
            secondStates[band] = firstStates[band]
            firstStates[band] = next
        }

        frameCount++
        if (frameCount < windowSize) return

        for (band in 0 until BAND_COUNT) {
            val power = max(
                0.0,
                firstStates[band] * firstStates[band] +
                    secondStates[band] * secondStates[band] -
                    coefficients[band] * firstStates[band] * secondStates[band]
            )
            val amplitude = (2.0 * sqrt(power) / windowSize).toFloat().coerceIn(0f, 1f)
            val smoothing = if (amplitude > smoothedLevels[band]) 0.68f else 0.28f
            smoothedLevels[band] += (amplitude - smoothedLevels[band]) * smoothing
        }
        AudioSpectrumAnalyzer.publish(
            bass = smoothedLevels[0],
            midrange = smoothedLevels[1],
            treble = smoothedLevels[2]
        )
        resetWindow()
    }

    private fun resetWindow() {
        frameCount = 0
        firstStates.fill(0.0)
        secondStates.fill(0.0)
    }

    private fun nextPowerOfTwo(value: Int): Int {
        var result = 1
        while (result < value) result *= 2
        return result
    }

    override fun getOutput(): ByteBuffer {
        val pendingOutput = outputBuffer
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        return pendingOutput
    }

    override fun isEnded(): Boolean =
        inputEnded && outputBuffer === AudioProcessor.EMPTY_BUFFER

    override fun queueEndOfStream() {
        inputEnded = true
    }

    @Deprecated("Media3 AudioProcessor now prefers flush(StreamMetadata); kept for interface compatibility")
    override fun flush() {
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
        smoothedLevels.fill(0f)
        resetWindow()
    }

    override fun reset() {
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
        inputFormat = AudioFormat.NOT_SET
        outputFormat = AudioFormat.NOT_SET
        channelCount = 0
        windowSize = 0
        coefficients = DoubleArray(BAND_COUNT)
        smoothedLevels = FloatArray(BAND_COUNT)
        resetWindow()
    }

    private companion object {
        const val BAND_COUNT = 3
        const val TARGET_UPDATES_PER_SECOND = 24
    }
}
