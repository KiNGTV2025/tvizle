package com.umitm0d.tvizle

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.common.TrackSelectionParameters

   
                                                                                                           
                                                                                                   
   
   
                                                                         
                                                                                   
                                                          
   
object VideoFrameRateHint {
    fun apply(surface: android.view.Surface?, fps: Float, isLive: Boolean): Float {
        if (android.os.Build.VERSION.SDK_INT < 30 || isLive ||
            !fps.isFinite() || fps < 20f || fps > 60f) return 0f
        val s = surface ?: return 0f
        if (!s.isValid) return 0f
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                s.setFrameRate(
                    fps,
                    android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    android.view.Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS
                )
            } else {
                s.setFrameRate(fps, android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
            }
            fps
        } catch (_: Throwable) { 0f }
    }

    fun clear(surface: android.view.Surface?) {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        val s = surface ?: return
        if (!s.isValid) return
        try { s.setFrameRate(0f, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) }
        catch (_: Throwable) {}
    }
}

object DecoderTweaks {
                                                                                                                                   
    private fun knownBox(): Boolean {
        val id = (android.os.Build.MANUFACTURER + " " + android.os.Build.BRAND + " " + android.os.Build.MODEL + " " +
            android.os.Build.DEVICE + " " + android.os.Build.PRODUCT).lowercase()
        return Regex("hiremco|matrix|mxq|x96|h96|t95|tvbox|tv box|android box").containsMatchIn(id)
    }

    @Volatile private var tvCache: Boolean? = null
    fun isTv(ctx: Context): Boolean {
        tvCache?.let { return it }
        val r = computeTv(ctx)
        tvCache = r
        return r
    }

    private fun computeTv(ctx: Context): Boolean {
        if (knownBox()) return true
        val ui = ctx.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) return true
        val pm = ctx.packageManager
        if (pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) return true
                                                                                                         
                                                                         
        val noPhone = !pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        val wide = ctx.resources.configuration.smallestScreenWidthDp >= 520
                                                                                                                            
                                                                                                               
        val hasAccel = pm.hasSystemFeature(PackageManager.FEATURE_SENSOR_ACCELEROMETER)
        return noPhone && wide && !hasAccel
    }

                                                                                                                                    
                                                                                      
    fun isHandheld(ctx: Context): Boolean {
        if (knownBox()) return false
        val ui = ctx.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) return false
        val pm = ctx.packageManager
        return pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) && !pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

                                                                                                                            
                                                                                                                
    fun isTablet(ctx: Context): Boolean =
        isHandheld(ctx) && ctx.resources.configuration.smallestScreenWidthDp >= 600

                                                                                                                      
    fun isBrokenHw(name: String): Boolean = name.startsWith("OMX.allwinner", ignoreCase = true)

                                                                                                
                                                                                                     
    @Volatile var demoteAllwinner: Boolean = false

    private fun isSw(i: MediaCodecInfo): Boolean =
        i.softwareOnly || i.name.startsWith("c2.android.") || i.name.startsWith("OMX.google.")

                                                                                                        
                                                                                                  
    @Volatile var hwOnly: Boolean = false

                                                                                     
    fun sortDecoders(list: List<MediaCodecInfo>, mime: String, preferSw: Boolean): List<MediaCodecInfo> {
        if (!mime.startsWith("video/")) return list
        return if (preferSw) list.sortedBy { i: MediaCodecInfo -> if (isSw(i)) 0 else if (demoteAllwinner && isBrokenHw(i.name)) 2 else 1 }
        else list.sortedBy { i: MediaCodecInfo -> if (demoteAllwinner && isBrokenHw(i.name)) 2 else if (isSw(i)) 1 else 0 }
    }

    fun selector(preferSw: () -> Boolean): MediaCodecSelector = MediaCodecSelector { mime, secure, tunneling ->
        sortDecoders(MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling), mime, preferSw())
    }

    fun isSwName(name: String): Boolean = name.startsWith("c2.android.") || name.startsWith("OMX.google.")

                                                                                                                               
    @OptIn(UnstableApi::class)
    private fun fxChain(gain: AutoGainProcessor): Array<androidx.media3.common.audio.AudioProcessor> =
        arrayOf(UmitAudioFxProcessor(), gain, UmitBoostProcessor())

                                                                                   
                                                                                                                       
                                                                                                                              
                                                                                                                           
    @OptIn(UnstableApi::class)
    private fun bigAudioBuffer() = androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider.Builder()
        .setMinPcmBufferDurationUs(4_000_000)
        .setMaxPcmBufferDurationUs(6_000_000)
        .setPcmBufferMultiplicationFactor(6)
        .build()

    @OptIn(UnstableApi::class)
    fun renderers(ctx: Context): DefaultRenderersFactory {
        val factory = object : DefaultRenderersFactory(ctx) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParameters: Boolean
            ): AudioSink? {
                                                                                                               
                                                                                                                   
                                                                                                                                    
                                                                                                                                                    
                                                                                                                             
                                                                                                                       
                                                                                                                         
                if (ctx !is CarMainActivity && !isTv(context))
                    return BoostAudioSink(DefaultAudioSink.Builder(context)
                        .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParameters)
                        .setAudioTrackBufferSizeProvider(bigAudioBuffer())
                        .setAudioProcessors(
                            if (isTablet(context)) arrayOf(StereoDownmixProcessor(), UmitAudioFxProcessor(), AutoGainProcessor(14f, 0.20f, 1.2f), UmitBoostProcessor())
                            else arrayOf(StereoDownmixProcessor(), UmitAudioFxProcessor(), AutoGainProcessor(10f, 0.18f), UmitBoostProcessor()))
                        .build())
                                                                                                               
                                                                                          
                                                                                                  
                                                                                                                                    
                                                                                                                        
                                                                                                                                     
                                                                                                                                     
                                                                                                                                      
                                                                                                                  
                if (ctx !is CarMainActivity && isTablet(context)) return AvSyncAudioSink(ctx, BoostAudioSink(DefaultAudioSink.Builder(context)
                    .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParameters)
                    .setAudioTrackBufferSizeProvider(bigAudioBuffer())
                    .setAudioProcessors(arrayOf(StereoDownmixProcessor(), UmitAudioFxProcessor(), AutoGainProcessor(14f, 0.20f, 1.2f), UmitBoostProcessor()))
                    .build()))
                if (ctx !is CarMainActivity && isHandheld(context)) {
                                                             
                                                                                          
                                                                                          
                                                                                    
                                                                                          
                                                                                             
                    return BoostAudioSink(DefaultAudioSink.Builder(context)
                        .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                        .setEnableFloatOutput(false)
                        .setEnableAudioOutputPlaybackParameters(false)
                        .setAudioTrackBufferSizeProvider(bigAudioBuffer())
                        .setAudioProcessors(arrayOf(UmitBoostProcessor()))
                        .build())
                }
                if (isTv(context)) {
                                                      
                                                                                            
                                                                                            
                                                                                                 
                                                                                                  
                                                                                                      
                    val tvSink = BoostAudioSink(DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(false)
                        .setEnableAudioOutputPlaybackParameters(false)
                        .setAudioTrackBufferSizeProvider(bigAudioBuffer())
                        .setAudioProcessors(arrayOf(UmitBoostProcessor()))
                        .build())
                    return AvSyncAudioSink(ctx, tvSink)
                }
                                                                                             
                if (ctx is CarMainActivity) return AvSyncAudioSink(ctx, BoostAudioSink(DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(false)
                    .setEnableAudioOutputPlaybackParameters(false)
                    .setAudioTrackBufferSizeProvider(bigAudioBuffer())
                    .setAudioProcessors(fxChain(AutoGainProcessor(5f)))
                    .build()))
                return AvSyncAudioSink(ctx, BoostAudioSink(DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParameters)
                    .setAudioTrackBufferSizeProvider(bigAudioBuffer())
                    .setAudioProcessors(fxChain(AutoGainProcessor(6f)))
                    .build()))
            }
        }
                                                                                         
                                                                                        
                                                                                       
                                                          
        return if (isTv(ctx) && android.os.Build.VERSION.SDK_INT >= 29) factory
        else factory.forceDisableMediaCodecAsynchronousQueueing()
    }

                                                                                                        
    fun cap(ctx: Context, b: TrackSelectionParameters.Builder): TrackSelectionParameters.Builder = b

}


   
                                                                                                                         
                                                                                               
                                                                                                        
   
object AvSync {
    private const val UNINITIALIZED = Int.MIN_VALUE
    @Volatile private var mainDelayMs = UNINITIALIZED
    @Volatile private var carDelayMs = UNINITIALIZED

    private fun isCar(c: Context) = c is CarMainActivity
    fun prefs(c: Context) = c.applicationContext.getSharedPreferences(if (isCar(c)) "umit_car" else "umittv", Context.MODE_PRIVATE)

                                                                                           
    fun get(c: Context): Int {
        val car = isCar(c)
        val cached = if (car) carDelayMs else mainDelayMs
        if (cached != UNINITIALIZED) return cached
                                                                                                        
                                                                                      
        val value = prefs(c).getInt("avdelay", 0).coerceIn(-1500, 1500)
        if (car) carDelayMs = value else mainDelayMs = value
        return value
    }

    fun set(c: Context, ms: Int) {
        val value = ms.coerceIn(-1500, 1500)
        if (isCar(c)) carDelayMs = value else mainDelayMs = value
        prefs(c).edit().putInt("avdelay", value).apply()
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
class AvSyncAudioSink(private val ctx: Context, sink: AudioSink) : ForwardingAudioSink(sink) {
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val audioPositionUs = super.getCurrentPositionUs(sourceEnded)
        if (audioPositionUs == AudioSink.CURRENT_POSITION_NOT_SET) return audioPositionUs

                                                                                              
                                                          
        val correctionUs = AvSync.get(ctx).toLong() * 1_000L
        return (audioPositionUs - correctionUs).coerceAtLeast(0L)
    }
}
