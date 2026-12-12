package com.umitm0d.tvizle

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * 31.1: "Yeni Özellikler" sayfasındaki ses ayarlarının ExoPlayer (yerel oynatıcı) karşılığı.
 * Web Audio yalnızca hls.js/MSE (blob:) yayınlarında çalışır; yerel oynatıcıda ses PCM olarak burada işlenir.
 *
 * Değerler sayfadan JS köprüsüyle (MainActivity → UmitVideo.fx*) yazılır, işlemci oynatma iş parçacığında okur.
 *   EQ (5 bant) → seviye ölçer → kanal seviyesi (trim) → kompresör (gece / normalize) → AutoGainProcessor
 */
object UmitAudioFx {
    const val BANDS = 5
    @JvmField val eq = FloatArray(BANDS)
    @Volatile @JvmField var ver = 0
    @Volatile @JvmField var trim = 1f
    @Volatile @JvmField var cTh = 0f        // dB
    @Volatile @JvmField var cKnee = 30f     // dB
    @Volatile @JvmField var cRatio = 1f
    @Volatile @JvmField var cAtt = 0.003f   // sn
    @Volatile @JvmField var cRel = 0.25f    // sn
    @Volatile @JvmField var cGain = 1f      // makeup (doğrusal)
    @Volatile private var levelDb = -120f
    @Volatile private var levelAt = 0L

    fun setEq(band: Int, db: Float) {
        if (band !in 0 until BANDS) return
        eq[band] = if (db.isFinite()) db.coerceIn(-12f, 12f) else 0f
        ver++
    }

    fun setTrim(g: Float) { trim = if (g.isFinite()) g.coerceIn(0.2f, 4f) else 1f }

    fun setComp(th: Float, knee: Float, ratio: Float, att: Float, rel: Float, gain: Float) {
        if (th.isFinite()) cTh = th.coerceIn(-100f, 0f)
        if (knee.isFinite()) cKnee = knee.coerceIn(0f, 40f)
        if (ratio.isFinite()) cRatio = ratio.coerceIn(1f, 20f)
        if (att.isFinite()) cAtt = att.coerceIn(0.0005f, 1f)
        if (rel.isFinite()) cRel = rel.coerceIn(0.01f, 2f)
        if (gain.isFinite()) cGain = gain.coerceIn(0.25f, 4f)
    }

    fun publishLevel(db: Float) {
        levelDb = db
        levelAt = android.os.SystemClock.elapsedRealtime()
    }

    /** Son ölçülen (EQ sonrası, trim öncesi) RMS seviyesi dBFS; ses akmıyorsa -120. */
    fun levelNow(): Float =
        if (android.os.SystemClock.elapsedRealtime() - levelAt > 1500L) -120f else levelDb
}

@UnstableApi
internal class UmitAudioFxProcessor : BaseAudioProcessor() {
    private val freq = floatArrayOf(100f, 350f, 1000f, 3500f, 10000f)
    private var rate = 48000f
    private var localVer = -1

    private val b0 = DoubleArray(5)
    private val b1 = DoubleArray(5)
    private val b2 = DoubleArray(5)
    private val a1 = DoubleArray(5)
    private val a2 = DoubleArray(5)
    private val active = BooleanArray(5)
    private var anyEq = false
    private val z1 = Array(5) { DoubleArray(MAX_CH) }
    private val z2 = Array(5) { DoubleArray(MAX_CH) }

    private var trimCur = 1f
    private var trimCoef = 0f

    private var msAcc = 0.0
    private var msN = 0

    private var envRel = 0f
    private var compEnv = 0f
    private var compRedDb = 0f
    private var compLin = 1f
    private var compTick = 0

    private fun computeCoefs() {
        localVer = UmitAudioFx.ver
        for (i in 0 until 5) {
            val g = UmitAudioFx.eq[i].toDouble()
            val f = freq[i].toDouble()
            if (abs(g) < 0.05 || f >= rate * 0.45) { active[i] = false; continue }
            active[i] = true
            val a = 10.0.pow(g / 40.0)
            val w0 = 2.0 * PI * f / rate
            val cw = cos(w0)
            val sw = sin(w0)
            val nb0: Double; val nb1: Double; val nb2: Double
            val na0: Double; val na1: Double; val na2: Double
            when (i) {
                0 -> { // lowshelf (S = 1)
                    val alpha = sw / 2.0 * sqrt(2.0)
                    val sq = 2.0 * sqrt(a) * alpha
                    nb0 = a * ((a + 1) - (a - 1) * cw + sq)
                    nb1 = 2 * a * ((a - 1) - (a + 1) * cw)
                    nb2 = a * ((a + 1) - (a - 1) * cw - sq)
                    na0 = (a + 1) + (a - 1) * cw + sq
                    na1 = -2 * ((a - 1) + (a + 1) * cw)
                    na2 = (a + 1) + (a - 1) * cw - sq
                }
                4 -> { // highshelf (S = 1)
                    val alpha = sw / 2.0 * sqrt(2.0)
                    val sq = 2.0 * sqrt(a) * alpha
                    nb0 = a * ((a + 1) + (a - 1) * cw + sq)
                    nb1 = -2 * a * ((a - 1) + (a + 1) * cw)
                    nb2 = a * ((a + 1) + (a - 1) * cw - sq)
                    na0 = (a + 1) - (a - 1) * cw + sq
                    na1 = 2 * ((a - 1) - (a + 1) * cw)
                    na2 = (a + 1) - (a - 1) * cw - sq
                }
                else -> { // peaking, Q = 1
                    val alpha = sw / 2.0
                    nb0 = 1 + alpha * a
                    nb1 = -2 * cw
                    nb2 = 1 - alpha * a
                    na0 = 1 + alpha / a
                    na1 = -2 * cw
                    na2 = 1 - alpha / a
                }
            }
            b0[i] = nb0 / na0; b1[i] = nb1 / na0; b2[i] = nb2 / na0
            a1[i] = na1 / na0; a2[i] = na2 / na0
        }
        anyEq = active.any { it }
    }

    private fun reductionDb(levelDb: Float, th: Float, knee: Float, ratio: Float): Float {
        if (ratio <= 1.001f) return 0f
        val k = if (knee < 0.01f) 0.01f else knee
        val over = levelDb - th
        return when {
            2f * over < -k -> 0f
            2f * abs(over) <= k -> (1f / ratio - 1f) * (over + k / 2f) * (over + k / 2f) / (2f * k)
            else -> over * (1f / ratio - 1f)
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) return AudioProcessor.AudioFormat.NOT_SET
        if (inputAudioFormat.channelCount > MAX_CH) return AudioProcessor.AudioFormat.NOT_SET
        rate = inputAudioFormat.sampleRate.coerceAtLeast(8000).toFloat()
        trimCoef = exp(-1f / (rate * 0.300f))
        envRel = exp(-1f / (rate * 0.050f))
        computeCoefs()
        return inputAudioFormat
    }

    override fun onFlush() {
        for (b in 0 until 5) { java.util.Arrays.fill(z1[b], 0.0); java.util.Arrays.fill(z2[b], 0.0) }
        trimCur = UmitAudioFx.trim
        msAcc = 0.0; msN = 0
        compEnv = 0f; compRedDb = 0f; compLin = 1f; compTick = 0
    }

    private fun softClip(v: Float): Float {
        val m = abs(v)
        if (m <= 0.95f) return v
        val s = 0.95f + 0.05f * tanh(((m - 0.95f) / 0.05f).toDouble()).toFloat()
        return if (v < 0f) -s else s
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (UmitAudioFx.ver != localVer) computeCoefs()
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val channels = inputAudioFormat.channelCount.coerceIn(1, MAX_CH)
        val frameBytes = bytesPerSample * channels
        val usable = inputBuffer.remaining() - (inputBuffer.remaining() % frameBytes)
        val out = replaceOutputBuffer(usable).order(inputBuffer.order())
        val frame = FloatArray(channels)

        val trimT = UmitAudioFx.trim
        val th = UmitAudioFx.cTh
        val knee = UmitAudioFx.cKnee
        val ratio = UmitAudioFx.cRatio
        val makeup = UmitAudioFx.cGain
        val compOn = ratio > 1.001f || abs(makeup - 1f) > 0.001f
        val attCoef = exp(-16f / (rate * UmitAudioFx.cAtt))
        val relCoef = exp(-16f / (rate * UmitAudioFx.cRel))

        while (inputBuffer.remaining() >= frameBytes) {
            var sq = 0f
            for (c in 0 until channels) {
                val s = (if (isFloat) inputBuffer.float else inputBuffer.short.toFloat() / 32768f)
                    .let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
                var v = s.toDouble()
                if (anyEq) {
                    for (b in 0 until 5) {
                        if (!active[b]) continue
                        val y = b0[b] * v + z1[b][c]
                        z1[b][c] = b1[b] * v - a1[b] * y + z2[b][c]
                        z2[b][c] = b2[b] * v - a2[b] * y
                        v = y
                    }
                }
                val f = v.toFloat()
                frame[c] = f
                sq += f * f
            }

            // Seviye ölçer: EQ sonrası, trim öncesi (Web Audio AnalyserNode ile aynı konum), ~2048 örnek pencere
            msAcc += (sq / channels).toDouble()
            if (++msN >= 2048) {
                UmitAudioFx.publishLevel((10.0 * log10(msAcc / msN + 1e-12)).toFloat())
                msAcc = 0.0; msN = 0
            }

            if (trimCur != trimT) {
                trimCur += (trimT - trimCur) * (1f - trimCoef)
                if (abs(trimT - trimCur) < 0.0005f) trimCur = trimT
            }

            var gain = trimCur
            if (compOn) {
                var pk = 0f
                for (c in 0 until channels) pk = maxOf(pk, abs(frame[c] * trimCur))
                compEnv = if (pk > compEnv) pk else compEnv * envRel
                if (++compTick >= 16) {
                    compTick = 0
                    val lvl = 20f * log10(maxOf(compEnv, 1e-6f))
                    val target = reductionDb(lvl, th, knee, ratio)
                    val coef = if (target < compRedDb) attCoef else relCoef
                    compRedDb = target + (compRedDb - target) * coef
                    compLin = 10f.pow(compRedDb / 20f) * makeup
                }
                gain *= compLin
            }

            for (c in 0 until channels) {
                val y = softClip(frame[c] * gain).coerceIn(-1f, 1f)
                if (isFloat) out.putFloat(y)
                else out.putShort((y * 32767f).toInt().coerceIn(-32767, 32767).toShort())
            }
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    private companion object { const val MAX_CH = 8 }
}
