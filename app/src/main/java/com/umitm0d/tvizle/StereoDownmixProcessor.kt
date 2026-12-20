package com.umitm0d.tvizle

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

   
                                                                                                
  
                                                                                                                 
                                                                                                            
                                                                                                               
                                                                                                           
  
                                                                                                          
                                                                                        
   
@UnstableApi
internal class StereoDownmixProcessor : BaseAudioProcessor() {
    private var channels = 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) return AudioProcessor.AudioFormat.NOT_SET
        val ch = inputAudioFormat.channelCount
        if (ch != 3 && ch != 6 && ch != 8) return AudioProcessor.AudioFormat.NOT_SET
        channels = ch
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, inputAudioFormat.encoding)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val inFrameBytes = bytesPerSample * channels
        val frames = inputBuffer.remaining() / inFrameBytes
        val out = replaceOutputBuffer(frames * 2 * bytesPerSample).order(inputBuffer.order())
        val s = FloatArray(8)

        while (inputBuffer.remaining() >= inFrameBytes) {
            for (c in 0 until channels) {
                s[c] = (if (isFloat) inputBuffer.float else inputBuffer.short.toFloat() / 32768f)
                    .let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
            }
            val fl = s[0]; val fr = s[1]
            val fc = if (channels >= 3) s[2] else 0f
            val bl = if (channels >= 6) s[4] else 0f
            val br = if (channels >= 6) s[5] else 0f
            val sl = if (channels >= 8) s[6] else 0f
            val sr = if (channels >= 8) s[7] else 0f
                                                                                       
            val l = (fl + CENTER * fc + BACK * bl + SIDE * sl) * SCALE
            val r = (fr + CENTER * fc + BACK * br + SIDE * sr) * SCALE
            val yl = l.coerceIn(-1f, 1f)
            val yr = r.coerceIn(-1f, 1f)
            if (isFloat) { out.putFloat(yl); out.putFloat(yr) }
            else {
                out.putShort((yl * 32767f).toInt().coerceIn(-32767, 32767).toShort())
                out.putShort((yr * 32767f).toInt().coerceIn(-32767, 32767).toShort())
            }
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    private companion object {
        const val CENTER = 0.95f                                         
        const val BACK = 0.45f
        const val SIDE = 0.45f
        const val SCALE = 0.55f                                                                                        
    }
}
