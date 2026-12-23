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

                                                                                   
object UmitBoost {
    @Volatile @JvmField var percent = 100
    private const val MAX_DB = 12f                        

    fun set(p: Int) { percent = p.coerceIn(100, 200) }

    fun load(c: android.content.Context) { set(prefs(c).getInt("boost", 100)) }

    fun save(c: android.content.Context, p: Int) {
        set(p)
        prefs(c).edit().putInt("boost", percent).apply()
    }

    private fun prefs(c: android.content.Context) =
        c.applicationContext.getSharedPreferences("umittv", android.content.Context.MODE_PRIVATE)

    fun gain(): Float = 10f.pow((percent - 100) / 100f * MAX_DB / 20f)
}

   
                                                                                     
                                                              
  
                                                                                                                   
                                                                                                        
                                                             
                                                                                                
                                                                                       
                                                                                                             
                                                                                                                        
                                                                                                          
  
                                                                                                                     
                                                                                                                      
                                                                                  
   
@UnstableApi
internal class UmitBoostProcessor(
    private val loudnessLift: Boolean = false,
    private val liftCap: Float = 6f
) : BaseAudioProcessor() {
    private var channels = 2
    private var look = 384                                                           
    private var boost = 1f
    private var boostCoef = 0f
    private var relCoef = 0f
                                                                                      
    private var delay = FloatArray(0)
    private var totRing = FloatArray(0)
    private var dLen = 0                                 
    private var pos = 0
                                                         
    private var dqIdx = LongArray(0)
    private var dqVal = FloatArray(0)
    private var dqHead = 0
    private var dqTail = 0
    private var dqCap = 0
    private var dqCount = 0
    private var n = 0L
    private var maRing = FloatArray(0)
    private var maPos = 0
    private var maSum = 0.0
    private var rel = 1f                                                               
                                             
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
        look = (rate * 8 / 1000).coerceAtLeast(16)
        dLen = look - 1
        delay = FloatArray(dLen * channels)
        totRing = FloatArray(dLen) { 1f }
        pos = 0
        dqCap = look + 1
        dqIdx = LongArray(dqCap); dqVal = FloatArray(dqCap)
        dqHead = 0; dqTail = 0; dqCount = 0; n = 0L
        maRing = FloatArray(look) { 1f }; maPos = 0; maSum = look.toDouble()
        rel = 1f
        boost = UmitBoost.gain()
        boostCoef = 1f - exp(-1f / (rate * 0.030f))
        relCoef = 1f - exp(-1f / (rate * 0.180f))
        meanSq = 0f; lift = 1f
        rmsCoef = 1f - exp(-1f / (rate * 0.250f))                                    
        liftUpCoef = 1f - exp(-1f / (rate * 0.800f))                                              
        liftDownCoef = 1f - exp(-1f / (rate * 0.003f))                                    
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

                                                                                                    
            var wantedLift = 1f
            if (loudnessLift && target > 1f) {
                var sq = 0f
                for (c in 0 until channels) sq += frame[c] * frame[c]
                meanSq += (sq / channels - meanSq) * rmsCoef
                wantedLift = if (meanSq < FLOOR * FLOOR) lift                                                  
                else {
                    val frac = ((UmitBoost.percent - 100) / 100f).coerceIn(0f, 1f)
                    val targetRms = LIFT_RMS_MIN + (LIFT_RMS_MAX - LIFT_RMS_MIN) * frac
                    val maxLift = 1f + (liftCap - 1f) * frac
                    (targetRms / (sqrt(meanSq) * boost)).coerceIn(1f, maxLift)
                }
            }
            lift += (wantedLift - lift) * (if (wantedLift < lift) liftDownCoef else liftUpCoef)
            if (lift < 1.0005f && wantedLift <= 1f) lift = 1f
            val total = boost * lift

                                                                      
            val need = if (total * peak > CEILING) CEILING / (total * peak) else 1f
                                                                    
            while (dqCount > 0 && dqVal[(dqTail - 1 + dqCap) % dqCap] >= need) {
                dqTail = (dqTail - 1 + dqCap) % dqCap; dqCount--
            }
            dqIdx[dqTail] = n; dqVal[dqTail] = need
            dqTail = (dqTail + 1) % dqCap; dqCount++
            while (dqIdx[dqHead] <= n - look) { dqHead = (dqHead + 1) % dqCap; dqCount-- }
            val m = dqVal[dqHead]
                                                                                                 
            maSum += m - maRing[maPos]
            maRing[maPos] = m
            maPos = if (maPos + 1 == look) 0 else maPos + 1
            val g = (maSum / look).toFloat().coerceIn(0f, 1f)
                                                         
            rel = if (g < rel) g else rel + (g - rel) * relCoef
            n++

                                                                                     
            val tOld = totRing[pos]
            val k = tOld * rel
            for (c in 0 until channels) {
                val i = pos * channels + c
                var y = delay[i] * k
                delay[i] = frame[c]
                if (total > 1f || tOld > 1f) y = y.coerceIn(-CEILING, CEILING)                                             
                if (isFloat) out.putFloat(y)
                else out.putShort(Math.round(y * 32768f).coerceIn(-32768, 32767).toShort())
            }
            totRing[pos] = total
            pos = if (pos + 1 == dLen) 0 else pos + 1
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    private companion object {
        const val CEILING = 0.98f
        const val FLOOR = 0.010f                                                                         
        const val LIFT_RMS_MIN = 0.10f                                               
        const val LIFT_RMS_MAX = 0.20f                                                                                          
    }
}

                                                                                                             
@UnstableApi
open class BoostAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private fun blocked(format: Format) = UmitBoost.percent > 100 && format.sampleMimeType != MimeTypes.AUDIO_RAW

    override fun supportsFormat(format: Format): Boolean = !blocked(format) && super.supportsFormat(format)

    override fun getFormatSupport(format: Format): Int =
        if (blocked(format)) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)
}
