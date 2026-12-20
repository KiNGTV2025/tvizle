package com.umitm0d.tvizle

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.tanh

   
                                                                            
  
                                                                                           
                                                                                
                                                                                            
                                                                       
                                                                                                 
                                                 
   
@UnstableApi
internal class AutoGainProcessor(
    private val maxGain: Float = 4f,
                                                                                                                             
    private val targetRms: Float = 0f,
                                                                                                                             
                                                                                                        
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

    private val target = 0.70f                                         
    private val knee = 0.80f                                                       
    private val ceiling = 0.98f                     
    private val floor = 0.004f                                                            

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
        envAttack = exp(-1f / (rate * 0.002f))           
        envRelease = exp(-1f / (rate * 0.600f))            
        gainDown = exp(-1f / (rate * 0.003f))                            
        gainUp = exp(-1f / (rate * 0.800f))                                 
        rmsCoef = exp(-1f / (rate * 0.250f))                                    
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
