package com.umitm0d.tvizle

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import android.content.Context

   
                                                                                     
                                                                                                   
   
object ExoConfig {
                                                                                                    

    const val DEFAULT_UA = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

                                                                           
                                                                              
                                                                        
    @OptIn(UnstableApi::class)
    fun http(
        context: Context,
        ua: String,
        referer: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): DataSource.Factory {
        val headers = linkedMapOf<String, String>()
        headers["User-Agent"] = if (ua.isNotBlank()) ua else DEFAULT_UA
        if (referer.isNotBlank()) headers["Referer"] = referer
        headers["Accept"] = "*/*"
        headers["Connection"] = "keep-alive"
                                                                                    
                                                                   
        extraHeaders.forEach { (name, value) ->
            if (name.isNotBlank() && value.isNotBlank()) {
                headers.keys.filter { it.equals(name, ignoreCase = true) }.toList().forEach(headers::remove)
                headers[name] = value
            }
        }
        val userAgent = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: DEFAULT_UA
        return DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10000)
            .setReadTimeoutMs(15000)
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(headers)
    }

       
                                                                                                            
                                                                              
                                                                                                             
       
    fun loadErrorPolicy(): LoadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy(5) {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val ex = info.exception
            if (ex is HttpDataSource.InvalidResponseCodeException) {
                when (ex.responseCode) {
                                                                                     
                    404 -> return if (info.errorCount <= 3) 750L else C.TIME_UNSET
                                                                                  
                    410 -> return C.TIME_UNSET
                    401, 403 -> return if (info.errorCount <= 2) 500L else C.TIME_UNSET
                    429 -> return if (info.errorCount <= 3) 2000L else C.TIME_UNSET
                }
            }
            val d = super.getRetryDelayMsFor(info)
            return if (d == C.TIME_UNSET) d else d.coerceAtMost(2500L)
        }
    }

                                                                                    
    fun extractors(): DefaultExtractorsFactory = DefaultExtractorsFactory()
        .setConstantBitrateSeekingEnabled(true)

    fun loadControl(context: Context? = null): DefaultLoadControl {
        val low = context?.let { DevicePerformance.isLowEnd(it) } == true
        // 1 GB cihazlar: daha küçük tampon, geri tampon yok
        val mi = android.app.ActivityManager.MemoryInfo()
        (context?.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.getMemoryInfo(mi)
        if (mi.totalMem in 1L until 1_600L * 1024L * 1024L) {
            return DefaultLoadControl.Builder()
                .setBufferDurationsMs(15000, 30000, 1000, 2500)
                .setTargetBufferBytes(32 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(false)
                .setBackBuffer(0, false)
                .build()
        }
        return DefaultLoadControl.Builder()
                                                                                                 
                                                                                             
            .setBufferDurationsMs(
                if (low) 18000 else 24000,
                if (low) 60000 else 80000,
                1000,
                2500
            )
            .setTargetBufferBytes(if (low) 48 * 1024 * 1024 else 96 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(!low)
            .setBackBuffer(if (low) 2000 else 30000, true)
            .build()
    }

       
                                                                                                                     
                                                                                                    
                                                                                                      
                                                                                                         
       
    @OptIn(UnstableApi::class)
    fun bandwidthMeter(context: Context): androidx.media3.exoplayer.upstream.DefaultBandwidthMeter {
        val low = DevicePerformance.isLowEnd(context)
        return androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(context)
            // Start conservatively until the first real bandwidth samples arrive.
            .setInitialBitrateEstimate(if (low) 2_000_000L else 4_000_000L)
            .build()
    }

    @OptIn(UnstableApi::class)
    fun trackSelector(context: Context): androidx.media3.exoplayer.trackselection.DefaultTrackSelector =
        androidx.media3.exoplayer.trackselection.DefaultTrackSelector(
            context,
            androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection.Factory(
                // Avoid aggressive up-switches; react faster when bandwidth falls.
                8_000,
                8_000,
                15_000,
                0.78f                                      
            )
        )
}
