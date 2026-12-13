package com.umitm0d.tvizle

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.tanh

/**
 * 30.2: Sessiz yayınları yükselten, çızırtısız "otomatik kazanç" işlemcisi.
 *
 * - Kazanç, anlık tepe seviyesine göre ayarlanır: sessiz yayın [maxGain]'e kadar yükselir,
 *   zaten yüksek yayın neredeyse hiç yükselmez (sert kırpılma/çızırtı oluşmaz).
 * - Kazanç değişimi yumuşaktır (hızlı düşüş, yavaş yükseliş) → "pompalama" ve tık sesi yok.
 * - Son aşamada yumuşak (tanh) sınırlayıcı: ani tepeler sert kesilmez.
 * - İşlem PCM'de ve oynatıcı sesinden ÖNCE yapılır; ExoPlayer.volume / kumanda ses +/- bu yüzden
 *   yükseltilmiş sesi de eskisi gibi kısıp açar.
 */
@UnstableApi
internal class AutoGainProcessor(
    private val maxGain: Float = 4f,
    /** 30.9.1: 0 = eski tepe tabanlı mod (TV/araç). >0 = ses yüksekliği (RMS) tabanlı mod: tablet/telefon hoparlörü için. */
    private val targetRms: Float = 0f,
    /** 33.5: RMS modunda kazancın tepeyi tavandan ne kadar aşabileceği (1.0 = aşmaz). >1: yumuşak sınırlayıcı kalan tepeleri
     *  yuvarlar; yüksek tepeli (konuşması kısık) yayınlar tablet hoparlöründe de yeterince yükselir. */
    private val peakOvershoot: Float = 1.0f
) : BaseAudioProcessor() {
    private var envelope = 0f
    private var gain = 1f
    private var envAttack = 0f
    private var envRelease = 0f
    private var gainDown = 0f
    private var gainUp = 0f
    private var rmsCoef = 0f
    private var meanSq = 0f
    private val rmsMode = targetRms > 0f

    private val target = 0.70f       // hedef tepe seviyesi (~ -3 dBFS)
    private val knee = 0.80f         // bu seviyeden sonra yumuşak sınırlama başlar
    private val ceiling = 0.98f      // mutlak tavan
    private val floor = 0.004f       // bunun altı sessizlik sayılır: gürültü yükseltilmez

    private fun softLimit(v: Float): Float {
        val m = abs(v)
        if (m <= knee) return v
        val range = ceiling - knee
        val s = knee + range * tanh(((m - knee) / range).toDouble()).toFloat()
        return if (v < 0f) -s else s
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) return AudioProcessor.AudioFormat.NOT_SET
        val rate = inputAudioFormat.sampleRate.coerceAtLeast(8000).toFloat()
        envAttack = exp(-1f / (rate * 0.002f))    // 2 ms
        envRelease = exp(-1f / (rate * 0.600f))   // 600 ms
        gainDown = exp(-1f / (rate * 0.003f))     // kazanç 3 ms'de aşağı
        gainUp = exp(-1f / (rate * 0.800f))       // kazanç 800 ms'de yukarı
        rmsCoef = exp(-1f / (rate * 0.250f))      // RMS ölçüm penceresi ~250 ms
        return inputAudioFormat
    }

    override fun onFlush() { envelope = 0f; gain = 1f; meanSq = 0f }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val frameBytes = bytesPerSample * channels
        val usable = inputBuffer.remaining() - (inputBuffer.remaining() % frameBytes)
        val out = replaceOutputBuffer(usable).order(inputBuffer.order())
        val frame = FloatArray(channels)

        while (inputBuffer.remaining() >= frameBytes) {
            var peak = 0f
            for (c in 0 until channels) {
                val s = (if (isFloat) inputBuffer.float else inputBuffer.short.toFloat() / 32768f)
                    .let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
                frame[c] = s
                peak = maxOf(peak, abs(s))
            }
            val ec = if (peak > envelope) envAttack else envRelease
            envelope += (peak - envelope) * (1f - ec)

            val wanted = if (!rmsMode) {
                if (envelope < floor) gain else (target / envelope).coerceIn(1f, maxGain)
            } else {
                // Ortalama (RMS) seviyeye göre kazanç: tepesi yüksek ama konuşması kısık yayınlar da yükselir.
                var sq = 0f
                for (c in 0 until channels) sq += frame[c] * frame[c]
                sq /= channels
                meanSq += (sq - meanSq) * (1f - rmsCoef)
                if (envelope < floor || meanSq < floor * floor) gain
                else {
                    val rms = kotlin.math.sqrt(meanSq)
                    val byLoudness = (targetRms / rms).coerceIn(1f, maxGain)
                    val byPeak = (peakOvershoot * ceiling / envelope).coerceAtLeast(1f)
                    minOf(byLoudness, byPeak)
                }
            }
            val gc = if (wanted < gain) gainDown else gainUp
            gain += (wanted - gain) * (1f - gc)

            for (c in 0 until channels) {
                val y = softLimit(frame[c] * gain)
                if (isFloat) out.putFloat(y)
                else out.putShort((y * 32767f).toInt().coerceIn(-32767, 32767).toShort())
            }
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }
}
