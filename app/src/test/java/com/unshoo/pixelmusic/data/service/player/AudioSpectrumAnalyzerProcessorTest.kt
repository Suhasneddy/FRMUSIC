package com.unshoo.pixelmusic.data.service.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class AudioSpectrumAnalyzerProcessorTest {

    @After
    fun resetAnalyzer() {
        AudioSpectrumAnalyzer.clear()
    }

    @Test
    fun queueInput_preservesPcm16AudioAndPublishesFrequencyBands() {
        val processor = AudioSpectrumAnalyzerProcessor()
        processor.configure(AudioFormat(SAMPLE_RATE, CHANNEL_COUNT, C.ENCODING_PCM_16BIT))
        val input = sineWaveBuffer(
            frequencyHz = 937.5,
            frames = FRAME_COUNT,
            bytesPerSample = Short.SIZE_BYTES
        )
        val expectedBytes = input.duplicate().apply { position(0) }.let { source ->
            ByteArray(source.remaining()).also(source::get)
        }

        processor.queueInput(input)
        val output = processor.getOutput()
        val actualBytes = ByteArray(output.remaining()).also(output::get)
        val snapshot = AudioSpectrumAnalyzer.snapshot.value

        assertThat(input.position()).isEqualTo(input.limit())
        assertThat(actualBytes).isEqualTo(expectedBytes)
        assertThat(snapshot.isAvailable).isTrue()
        assertThat(snapshot.midrange).isGreaterThan(snapshot.bass)
        assertThat(snapshot.midrange).isGreaterThan(snapshot.treble)
    }

    @Test
    fun queueInput_preservesFloatPcm() {
        val processor = AudioSpectrumAnalyzerProcessor()
        processor.configure(AudioFormat(SAMPLE_RATE, CHANNEL_COUNT, C.ENCODING_PCM_FLOAT))
        val input = sineWaveBuffer(
            frequencyHz = 937.5,
            frames = FRAME_COUNT,
            bytesPerSample = Float.SIZE_BYTES,
            floatingPoint = true
        )
        val expectedBytes = input.duplicate().apply { position(0) }.let { source ->
            ByteArray(source.remaining()).also(source::get)
        }

        processor.queueInput(input)
        val output = processor.getOutput()
        val actualBytes = ByteArray(output.remaining()).also(output::get)

        assertThat(actualBytes).isEqualTo(expectedBytes)
        assertThat(AudioSpectrumAnalyzer.snapshot.value.isAvailable).isTrue()
    }

    private fun sineWaveBuffer(
        frequencyHz: Double,
        frames: Int,
        bytesPerSample: Int,
        floatingPoint: Boolean = false
    ): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(frames * CHANNEL_COUNT * bytesPerSample)
            .order(ByteOrder.nativeOrder())
        repeat(frames) { frame ->
            val value = sin(2.0 * PI * frequencyHz * frame / SAMPLE_RATE).toFloat() * 0.5f
            repeat(CHANNEL_COUNT) {
                if (floatingPoint) {
                    buffer.putFloat(value)
                } else {
                    buffer.putShort((value * Short.MAX_VALUE).toInt().toShort())
                }
            }
        }
        buffer.flip()
        return buffer
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
        const val CHANNEL_COUNT = 2
        const val FRAME_COUNT = 2048
    }
}
