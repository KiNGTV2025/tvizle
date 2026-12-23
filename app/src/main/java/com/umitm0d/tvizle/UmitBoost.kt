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
import kotlin.math.tanh

                                                                                   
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
internal class UmitBoostProcessor : BaseAudioProcessor() {
    private var boost = 1f
    private var coef = 0f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    override fun onFlush() {
        boost = UmitBoost.gain()
        coef = 1f - exp(-1f / (inputAudioFormat.sampleRate.coerceAtLeast(8000) * 0.030f))
    }

    // KNEE altinda duz kazanc, ustunde yumusak (tanh) egri: sert kirpma ve citirti olmaz.
    private fun shape(v: Float): Float {
        val m = abs(v)
        if (m <= KNEE) return v
        val y = KNEE + (CEILING - KNEE) * tanh((m - KNEE) / (CEILING - KNEE))
        return if (v < 0f) -y else y
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val frameBytes = (if (isFloat) 4 else 2) * channels
        val usable = inputBuffer.remaining() - inputBuffer.remaining() % frameBytes
        val out = replaceOutputBuffer(usable).order(inputBuffer.order())
        val target = UmitBoost.gain()
        repeat(usable / frameBytes) {
            boost += (target - boost) * coef
            if (abs(target - boost) < 0.001f) boost = target
            val on = boost > 1f
            for (c in 0 until channels) {
                if (isFloat) {
                    val s = inputBuffer.float
                    out.putFloat(if (on) shape(s * boost) else s)
                } else {
                    val s = inputBuffer.short
                    out.putShort(if (on) (shape(s / 32768f * boost) * 32767f).toInt().toShort() else s)
                }
            }
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    private companion object {
        const val KNEE = 0.6f
        const val CEILING = 0.98f
    }
}


@UnstableApi
open class BoostAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private fun blocked(format: Format) = UmitBoost.percent > 100 && format.sampleMimeType != MimeTypes.AUDIO_RAW

    override fun supportsFormat(format: Format): Boolean = !blocked(format) && super.supportsFormat(format)

    override fun getFormatSupport(format: Format): Int =
        if (blocked(format)) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)
}
