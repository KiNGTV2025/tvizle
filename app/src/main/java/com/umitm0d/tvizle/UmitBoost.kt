package com.umitm0d.tvizle

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/** Ses panelinin %100 üstü değeri (100..200). Tüm oynatıcılar aynı değeri okur. */
object UmitBoost {
    @Volatile @JvmField var percent = 100
    private const val MAX_DB = 12f   // %200 = +12 dB (4x)

    fun set(p: Int) { percent = p.coerceIn(100, 200) }
    fun gain(): Float = 10f.pow((percent - 100) / 100f * MAX_DB / 20f)
}

/**
 * ExoPlayer PCM verisini doğrudan yükseltir; cihazın ses efektlerine bağlı değildir.
 * 5 ms ileri bakışlı sınırlayıcı tepeleri kırpmadan kısar. %100'de örnekler değişmeden geçer.
 */
@UnstableApi
internal class UmitBoostProcessor : BaseAudioProcessor() {
    private var channels = 2
    private var frames = 240
    private var delay = FloatArray(0)
    private var pos = 0
    private var boost = 1f
    private var held = 1f
    private var hold = 0
    private var gain = 1f
    private var boostCoef = 0f
    private var attackCoef = 0f
    private var releaseCoef = 0f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    override fun onFlush() {
        val rate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        frames = rate / 200                       // 5 ms
        delay = FloatArray(frames * channels)
        pos = 0
        boost = UmitBoost.gain(); held = 1f; hold = 0; gain = 1f
        boostCoef = 1f - exp(-1f / (rate * 0.030f))
        attackCoef = 1f - exp(-1f / (frames / 5f))
        releaseCoef = 1f - exp(-1f / (rate * 0.150f))
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val frameBytes = (if (isFloat) 4 else 2) * channels
        val usable = inputBuffer.remaining() - inputBuffer.remaining() % frameBytes
        val out = replaceOutputBuffer(usable).order(inputBuffer.order())
        val target = UmitBoost.gain()
        val frame = FloatArray(channels)
        repeat(usable / frameBytes) {
            var peak = 0f
            for (c in 0 until channels) {
                val s = if (isFloat) inputBuffer.float else inputBuffer.short / 32768f
                frame[c] = if (s.isFinite()) s else 0f
                peak = maxOf(peak, abs(frame[c]))
            }
            boost += (target - boost) * boostCoef
            if (abs(target - boost) < 0.001f) boost = target
            val need = if (boost > 1f && peak * boost > CEILING) CEILING / (peak * boost) else 1f
            if (need <= held) { held = need; hold = frames }
            else if (hold > 0) hold--
            else held = minOf(need, held + (1f - held) * releaseCoef)
            gain += (held - gain) * (if (held < gain) attackCoef else releaseCoef)
            if (gain > 0.9999f) gain = 1f
            val total = boost * gain
            for (c in 0 until channels) {
                var y = delay[pos] * total
                delay[pos] = frame[c]
                pos = if (pos + 1 == delay.size) 0 else pos + 1
                if (boost > 1f) y = y.coerceIn(-CEILING, CEILING)
                if (isFloat) out.putFloat(y)
                else out.putShort((y * 32768f).toInt().coerceIn(-32768, 32767).toShort())
            }
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    private companion object { const val CEILING = 0.98f }
}

/** Yükseltme açıkken AC3/DTS ham aktarımını (passthrough) reddeder; ses PCM'e çözülür ve yükseltilebilir. */
@UnstableApi
open class BoostAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private fun blocked(format: Format) = UmitBoost.percent > 100 && format.sampleMimeType != MimeTypes.AUDIO_RAW

    override fun supportsFormat(format: Format): Boolean = !blocked(format) && super.supportsFormat(format)

    override fun getFormatSupport(format: Format): Int =
        if (blocked(format)) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)
}
