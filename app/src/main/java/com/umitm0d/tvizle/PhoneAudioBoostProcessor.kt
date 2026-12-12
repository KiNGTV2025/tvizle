package com.umitm0d.tvizle

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.tanh

/**
 * Telefon hoparlöründe sessiz IPTV yayınlarını yükseltmek için PCM dinamik ses işlemcisi.
 * Kanalları birlikte izleyen kompresör + makeup gain + güvenli tepe sınırlaması uygular.
 * TV/Box cihazlarında DecoderTweaks bu işlemciyi kullanmaz.
 */
@UnstableApi
internal class PhoneAudioBoostProcessor(private val makeupGain: Float = 7.94f) : BaseAudioProcessor() {
    private var envelope = 0f
    private var attackCoefficient = 0f
    private var releaseCoefficient = 0f

    // Telefon hoparlörü için daha güçlü ama kontrollü seviye:
    // yaklaşık -22 dBFS eşik, 5:1 kompresyon ve +18 dB makeup gain.
    // Son aşamadaki yumuşak limiter ani tepelerde sert dijital kırpılmayı azaltır.
    private val threshold = 0.08f
    private val ratio = 5f
    private val outputCeiling = 0.92f
    private val limiterKnee = 0.78f

    private fun limitSample(value: Float): Float {
        val magnitude = abs(value)
        if (magnitude <= limiterKnee) return value
        val range = outputCeiling - limiterKnee
        val shaped = limiterKnee + range *
            (tanh(((magnitude - limiterKnee) / range).toDouble()) / tanh(1.0)).toFloat()
        return (if (value < 0f) -shaped else shaped).coerceIn(-outputCeiling, outputCeiling)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        val rate = inputAudioFormat.sampleRate.coerceAtLeast(8000).toFloat()
        attackCoefficient = exp(-1f / (rate * 0.005f)) // 5 ms attack
        releaseCoefficient = exp(-1f / (rate * 0.300f)) // 300 ms release
        return inputAudioFormat
    }

    override fun onFlush() {
        envelope = 0f
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val encoding = inputAudioFormat.encoding
        val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val frameBytes = bytesPerSample * channels
        val usableBytes = inputBuffer.remaining() - (inputBuffer.remaining() % frameBytes)
        val output = replaceOutputBuffer(usableBytes).order(inputBuffer.order())
        val frame = FloatArray(channels)

        while (inputBuffer.remaining() >= frameBytes) {
            var peak = 0f
            for (channel in 0 until channels) {
                val sample = if (encoding == C.ENCODING_PCM_FLOAT) {
                    inputBuffer.float
                } else {
                    inputBuffer.short.toFloat() / 32768f
                }.let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
                frame[channel] = sample
                peak = maxOf(peak, abs(sample))
            }

            val coefficient = if (peak > envelope) attackCoefficient else releaseCoefficient
            envelope += (peak - envelope) * (1f - coefficient)
            val targetGain = if (envelope <= threshold) {
                makeupGain
            } else {
                val compressedLevel = threshold * (envelope / threshold).pow(1f / ratio)
                (compressedLevel / envelope) * makeupGain
            }

            for (channel in 0 until channels) {
                val amplified = limitSample(frame[channel] * targetGain)
                if (encoding == C.ENCODING_PCM_FLOAT) {
                    output.putFloat(amplified)
                } else {
                    output.putShort((amplified * 32767f).toInt().coerceIn(-32767, 32767).toShort())
                }
            }
        }

        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }
}
