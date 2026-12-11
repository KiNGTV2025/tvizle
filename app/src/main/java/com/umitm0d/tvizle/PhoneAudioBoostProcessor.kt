package com.umitm0d.tvizle

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/**
 * Telefon hoparlöründe sessiz IPTV yayınlarını yükseltmek için PCM dinamik ses işlemcisi.
 * Kanalları birlikte izleyen kompresör + makeup gain + güvenli tepe sınırlaması uygular.
 * TV/Box cihazlarında DecoderTweaks bu işlemciyi kullanmaz.
 */
@UnstableApi
internal class PhoneAudioBoostProcessor : BaseAudioProcessor() {
    private var envelope = 0f
    private var attackCoefficient = 0f
    private var releaseCoefficient = 0f

    // -18 dBFS civarı eşik, 4:1 kompresyon ve +12 dB makeup gain.
    // Sessiz içerik belirgin yükselir; yüksek tepeler sınırlanarak dijital clipping önlenir.
    private val threshold = 0.126f
    private val ratio = 4f
    private val makeupGain = 3.98f
    private val outputCeiling = 0.985f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        val rate = inputAudioFormat.sampleRate.coerceAtLeast(8000).toFloat()
        attackCoefficient = exp(-1f / (rate * 0.010f)) // 10 ms attack
        releaseCoefficient = exp(-1f / (rate * 0.220f)) // 220 ms release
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
                val amplified = (frame[channel] * targetGain).coerceIn(-outputCeiling, outputCeiling)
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
