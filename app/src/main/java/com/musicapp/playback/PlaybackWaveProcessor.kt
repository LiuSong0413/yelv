package com.musicapp.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Reads the player's own PCM. This is not the microphone, so it does not need RECORD_AUDIO.
 */
class PlaybackWaveProcessor(
    private val onLevels: (FloatArray) -> Unit,
) : BaseAudioProcessor() {
    @Volatile var listening: Boolean = false

    private val window = FloatArray(FFT)
    private var filled = 0
    private var sampleRate = 44100
    private var channels = 2
    private var lastPublish = 0L
    private val smooth = FloatArray(WAVE_BARS)
    private val raw = FloatArray(WAVE_BARS)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        // The sink can hand this processor its own output buffer. Copy first so put() never
        // writes a buffer into itself.
        val bytes = ByteArray(size)
        inputBuffer.duplicate().get(bytes)
        if (listening && size >= channels * 2) {
            sample(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN))
        }
        val output = replaceOutputBuffer(size)
        val same = output === inputBuffer
        output.put(bytes)
        output.flip()
        if (!same) inputBuffer.position(inputBuffer.limit())
    }

    private fun sample(copy: ByteBuffer) {
        val frameBytes = channels * 2
        while (copy.remaining() >= frameBytes) {
            var sum = 0
            for (c in 0 until channels) sum += copy.short.toInt()
            window[filled] = sum.toFloat() / channels / 32768f
            filled++
            if (filled == FFT) {
                filled = 0
                publish()
            }
        }
    }

    private fun publish() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastPublish < 40) return
        lastPublish = now
        val rate = sampleRate.coerceAtLeast(8000)
        for (b in 0 until WAVE_BARS) {
            val t = (b + 0.5) / WAVE_BARS
            val freq = 55.0 * (14000.0 / 55.0).pow(t)
            val w = 2.0 * PI * freq / rate
            var re = 0.0
            var im = 0.0
            var i = 0
            while (i < FFT) {
                val s = window[i].toDouble()
                re += s * cos(w * i)
                im -= s * sin(w * i)
                i += 2
            }
            raw[b] = sqrt(hypot(re, im) / 12.0).coerceIn(0.0, 1.0).toFloat()
        }
        for (b in 0 until WAVE_BARS) {
            val left = if (b == 0) raw[b] else raw[b - 1]
            val right = if (b == WAVE_BARS - 1) raw[b] else raw[b + 1]
            val level = left * 0.2f + raw[b] * 0.6f + right * 0.2f
            val prev = smooth[b]
            val follow = if (level > prev) 0.65f else 0.22f
            smooth[b] = prev + (level - prev) * follow
        }
        onLevels(smooth.copyOf())
    }

    private companion object {
        const val FFT = 256
    }
}
