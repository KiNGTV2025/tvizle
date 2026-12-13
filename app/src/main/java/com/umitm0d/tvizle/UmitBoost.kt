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
import kotlin.math.sqrt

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
 *
 * 35.5: [loudnessLift] (telefon/tablet) açıkken %100 üstünde sabit kazanca ek olarak ses yüksekliğine (RMS) bakan
 * otomatik kazanç devreye girer. Sabit +12 dB (%200) sessiz IPTV yayınlarında yetmiyordu; artık sessiz yayın
 * hedef seviyeye (%200'de ≈ -12 dBFS RMS) kadar, en fazla 10x ek kazançla yükseltilir. Zaten yüksek yayın ek kazanç almaz.
 */
@UnstableApi
internal class UmitBoostProcessor(private val loudnessLift: Boolean = false) : BaseAudioProcessor() {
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
    // 35.5: ses yüksekliği tabanlı ek kazanç (yalnızca loudnessLift açıkken ve %100 üstünde)
    private var meanSq = 0f
    private var lift = 1f
    private var rmsCoef = 0f
    private var liftUpCoef = 0f
    private var liftDownCoef = 0f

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
        meanSq = 0f; lift = 1f
        rmsCoef = 1f - exp(-1f / (rate * 0.250f))      // RMS ölçüm penceresi ~250 ms
        liftUpCoef = 1f - exp(-1f / (rate * 0.800f))   // ek kazanç yavaş yükselir (pompalama yok)
        liftDownCoef = 1f - exp(-1f / (rate * 0.003f)) // ... ve hızlı düşer (patlama yok)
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

            // 35.5: sessiz yayın için RMS tabanlı ek kazanç (%100'de lift = 1, örnekler değişmeden geçer)
            var wantedLift = 1f
            if (loudnessLift && target > 1f) {
                var sq = 0f
                for (c in 0 until channels) sq += frame[c] * frame[c]
                meanSq += (sq / channels - meanSq) * rmsCoef
                wantedLift = if (meanSq < FLOOR * FLOOR) lift   // sessizlik/gürültü tabanı: kazancı değiştirme
                else {
                    val frac = ((UmitBoost.percent - 100) / 100f).coerceIn(0f, 1f)
                    val targetRms = LIFT_RMS_MIN + (LIFT_RMS_MAX - LIFT_RMS_MIN) * frac
                    val maxLift = 1f + (MAX_LIFT - 1f) * frac
                    (targetRms / (sqrt(meanSq) * boost)).coerceIn(1f, maxLift)
                }
            }
            lift += (wantedLift - lift) * (if (wantedLift < lift) liftDownCoef else liftUpCoef)
            if (lift < 1.0005f && wantedLift <= 1f) lift = 1f

            val boosted = boost * lift
            val need = if (boosted > 1f && peak * boosted > CEILING) CEILING / (peak * boosted) else 1f
            if (need <= held) { held = need; hold = frames }
            else if (hold > 0) hold--
            else held = minOf(need, held + (1f - held) * releaseCoef)
            gain += (held - gain) * (if (held < gain) attackCoef else releaseCoef)
            if (gain > 0.9999f) gain = 1f
            val total = boosted * gain
            for (c in 0 until channels) {
                var y = delay[pos] * total
                delay[pos] = frame[c]
                pos = if (pos + 1 == delay.size) 0 else pos + 1
                if (boosted > 1f) y = y.coerceIn(-CEILING, CEILING)
                if (isFloat) out.putFloat(y)
                else out.putShort((y * 32768f).toInt().coerceIn(-32768, 32767).toShort())
            }
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    private companion object {
        const val CEILING = 0.98f
        const val FLOOR = 0.006f        // ≈ -44 dBFS: bunun altı sessizlik sayılır, gürültü yükseltilmez
        const val LIFT_RMS_MIN = 0.12f  // %100'e yakın: hafif hedef
        const val LIFT_RMS_MAX = 0.26f  // %200: ≈ -11.7 dBFS RMS hedef seviye
        const val MAX_LIFT = 10f        // %200'de ek kazanç üst sınırı
    }
}

/** Yükseltme açıkken AC3/DTS ham aktarımını (passthrough) reddeder; ses PCM'e çözülür ve yükseltilebilir. */
@UnstableApi
open class BoostAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private fun blocked(format: Format) = UmitBoost.percent > 100 && format.sampleMimeType != MimeTypes.AUDIO_RAW

    override fun supportsFormat(format: Format): Boolean = !blocked(format) && super.supportsFormat(format)

    override fun getFormatSupport(format: Format): Int =
        if (blocked(format)) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)
}
