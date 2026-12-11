package com.umitm0d.tvizle

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cronet.CronetDataSource
import androidx.media3.datasource.cronet.CronetUtil
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import android.content.Context
import org.chromium.net.CronetEngine
import java.util.concurrent.Executors

/**
 * Harici (PlayerActivity) ve ana (NativeVideo) oynatıcının ORTAK ExoPlayer ayarları.
 * Tek yerden yönetilir; iki oynatıcı da aynı bağlantı süresi, tampon ve TS çözme ayarını kullanır.
 */
object ExoConfig {
    /** Ana ve harici oynatıcılar için ortak HTTP, tampon ve canlı yayın hata toleransı ayarları. */

    const val DEFAULT_UA = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

    // Fermata'daki gibi önce Cronet/QUIC tabanlı HTTP taşımasını dene; desteklenmeyen
    // cihazlarda veya Cronet başlatılamadığında otomatik olarak Android HttpURLConnection
    // tabanlı varsayılan taşımasına dön. Motor tüm oynatıcılar arasında paylaşılır.
    @Volatile private var cronetEngine: CronetEngine? = null
    private val cronetExecutor by lazy {
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "UmitTV-Cronet").apply { isDaemon = true }
        }
    }

    private fun cronet(context: Context): CronetEngine? {
        cronetEngine?.let { return it }
        return synchronized(this) {
            cronetEngine?.let { return@synchronized it }
            runCatching {
                CronetUtil.buildCronetEngine(context.applicationContext, "UmitTV", true)
            }.getOrNull()?.also { cronetEngine = it }
        }
    }

    @OptIn(UnstableApi::class)
    fun http(context: Context, ua: String, referer: String): DataSource.Factory {
        val userAgent = if (ua.isNotBlank()) ua else DEFAULT_UA
        val headers = buildMap {
            put("User-Agent", userAgent)
            if (referer.isNotBlank()) put("Referer", referer)
            put("Accept", "*/*")
        }
        val engine = cronet(context)
        if (engine != null) {
            runCatching {
                return CronetDataSource.Factory(engine, cronetExecutor)
                    .setDefaultRequestProperties(headers)
            }
        }
        val f = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12000)   // kısa ağ dalgalanmalarında bağlantıyı erken kesme
            .setReadTimeoutMs(20000)      // canlı HLS segmentlerinin geç gelmesine tolerans
            .setUserAgent(userAgent)
        if (referer.isNotBlank()) f.setDefaultRequestProperties(mapOf("Referer" to referer))
        return f
    }

    /**
     * Canlı yayında geçici parça/liste hatası (zaman aşımı, 404/410 gecikmesi, CDN dalgalanması) oynatıcıyı
     * düşürmesin: varsayılan 3 deneme yerine 6 deneme, bekleme en fazla 2 sn.
     * Ayrıştırma (ParserException) gibi kalıcı hatalar için taban sınıfın kararı korunur (sonsuz döngü yok).
     */
    fun loadErrorPolicy(): LoadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy(6) {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val ex = info.exception
            if (ex is HttpDataSource.InvalidResponseCodeException) {
                when (ex.responseCode) {
                    // parça henüz yayınlanmamış / CDN düğümü gecikmiş olabilir: biraz sabret
                    404, 410 -> return if (info.errorCount <= 8) 1500L else C.TIME_UNSET
                    // token bitti: kısa dene, sonra vazgeç (üst katman adresi yeniden çözer)
                    401, 403 -> return if (info.errorCount <= 2) 1000L else C.TIME_UNSET
                }
            }
            val d = super.getRetryDelayMsFor(info)
            return if (d == C.TIME_UNSET) d else d.coerceAtMost(2000L)
        }
    }

    /** IPTV için: bozuk/kesik TS akışlarını toleranslı çöz, hızlı kanal açılışı. */
    fun extractors(): DefaultExtractorsFactory = DefaultExtractorsFactory()
        .setTsExtractorFlags(
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS)
        .setConstantBitrateSeekingEnabled(true)

    fun loadControl(context: Context? = null): DefaultLoadControl {
        val low = context?.let { DevicePerformance.isLowEnd(it) } == true
        return DefaultLoadControl.Builder()
            // Livastream 1.0.48 (jadx'ten okundu): min 15 sn / max 50 sn, başlangıç 0,7 sn, kopma sonrası devam 3 sn,
            // prioritizeTimeOverSizeThresholds = TRUE. Eskiden "low" profilde devam eşiği 2 sn ve boyut öncelikli
            // (16 MB tavan) idi: 1080p/4K canlı akışta tampon birkaç saniyede doluyor, her ufak ağ dalgalanmasında
            // yayın duruyor ve 2 sn'lik tamponla hemen tekrar duruyordu (kasma/donma).
            .setBufferDurationsMs(
                if (low) 20000 else 20000,   // zayıf kutuda yeterli tampon; güçlü telefonda daha uzun ağ dalgalanması toleransı
                if (low) 50000 else 70000,
                if (low) 1000 else 1200,     // kanal geçişini gereksiz bekletmeden başlat
                4000                         // kısa kopmalarda tekrar tekrar durmayı azalt
            )
            .setTargetBufferBytes(if (low) 32 * 1024 * 1024 else 96 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(if (low) 5000 else 15000, true)   // geri sarma: izlenen son saniyeler yeniden indirilmez
            .build()
    }
}
