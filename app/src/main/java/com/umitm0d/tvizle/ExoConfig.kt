package com.umitm0d.tvizle

import androidx.media3.common.C
import androidx.media3.common.MediaItem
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

/**
 * Harici (PlayerActivity) ve ana (NativeVideo) oynatıcının ORTAK ExoPlayer ayarları.
 * Tek yerden yönetilir; iki oynatıcı da aynı bağlantı süresi, tampon ve TS çözme ayarını kullanır.
 */
object ExoConfig {
    /** Ana ve harici oynatıcılar için ortak HTTP, tampon ve canlı yayın hata toleransı ayarları. */

    const val DEFAULT_UA = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

    // Canlı IPTV için kararlılık öncelikli HTTP taşıması. Her cihazda aynı
    // DefaultHttpDataSource kullanılır; Cronet sağlayıcısı/QUIC farklılıkları
    // nedeniyle segment isteklerinin cihazdan cihaza değişmesi önlenir.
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
        // CS3 bağlantılarında Cookie, Origin, Authorization vb. başlıklar manifest,
        // anahtar ve segment isteklerinin tamamına uygulanmalıdır.
        extraHeaders.forEach { (name, value) ->
            if (name.isNotBlank() && value.isNotBlank()) {
                headers.keys.filter { it.equals(name, ignoreCase = true) }.toList().forEach(headers::remove)
                headers[name] = value
            }
        }
        val userAgent = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: DEFAULT_UA
        return DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            // Takılan (cevap vermeyen) bağlantı 15 sn beklemesin: canlı yayında tamponu boşaltıp donmaya yol açıyordu.
            // 6 sn bağlanma / 10 sn okuma: kopuk bağlantı hızla bırakılıp yeniden denenir (yeniden deneme ilkesi aşağıda).
            .setConnectTimeoutMs(6000)
            .setReadTimeoutMs(10000)
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(headers)
    }

    /**
     * Canlı yayında geçici parça/liste hatası (zaman aşımı, 404/410 gecikmesi, CDN dalgalanması) oynatıcıyı
     * düşürmesin: varsayılan 3 deneme yerine 9 deneme (ilk yeniden deneme anında), bekleme en fazla 2 sn.
     * Ayrıştırma (ParserException) gibi kalıcı hatalar için taban sınıfın kararı korunur (sonsuz döngü yok).
     */
    fun loadErrorPolicy(): LoadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy(8) {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val ex = info.exception
            if (ex is HttpDataSource.InvalidResponseCodeException) {
                when (ex.responseCode) {
                    // CDN'e henüz düşmemiş HLS segmenti için kısa ve sınırlı tekrar.
                    404 -> return if (info.errorCount <= 5) 600L else C.TIME_UNSET
                    // 410 genellikle eskimiş segment/adres; aynı URL'yi bekletme.
                    410 -> return C.TIME_UNSET
                    401, 403 -> return if (info.errorCount <= 2) 500L else C.TIME_UNSET
                    429 -> return if (info.errorCount <= 3) 2000L else C.TIME_UNSET
                }
            }
            val d = super.getRetryDelayMsFor(info)
            return if (d == C.TIME_UNSET) d else d.coerceAtMost(2000L)
        }
    }

    /** IPTV için: bozuk/kesik TS akışlarını toleranslı çöz, hızlı kanal açılışı. */
    fun extractors(): DefaultExtractorsFactory = DefaultExtractorsFactory()
        .setConstantBitrateSeekingEnabled(true)

    fun loadControl(context: Context? = null): DefaultLoadControl {
        val low = context?.let { DevicePerformance.isLowEnd(it) } == true
        return DefaultLoadControl.Builder()
            // Yayın 1-2 saniye oynayıp durmasın: başlangıçta daha fazla veri biriktir,
            // oynarken 8 saniyeye kadar kısa ağ dalgalanmalarını tamponla.
            .setBufferDurationsMs(
                if (low) 25000 else 25000,
                if (low) 70000 else 90000,
                2500,
                8000
            )
            .setTargetBufferBytes(if (low) 64 * 1024 * 1024 else 128 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            // Geri sarma anlık olsun: oynatılan kısım bir süre bellekte kalır (0 iken her geri sarma yeniden indiriyordu).
            // Anahtar kareden tutulur; üst sınır yine targetBufferBytes.
            .setBackBuffer(if (low) 20000 else 60000, true)
            .build()
    }

    /** Canlı yayında oynatma konumunun canlı uçtan geride tutulacağı hedef süre (tampon payı). */
    const val LIVE_TARGET_OFFSET_MS = 24_000L
    const val LIVE_MIN_OFFSET_MS = 16_000L
    const val LIVE_MAX_OFFSET_MS = 60_000L

    /**
     * Ortak canlı yayın ayarı (NativeVideo + PlayerActivity). Eskiden hedef 12 sn'ydi: 6-10 sn'lik segmentlerde bu yalnızca
     * 1-2 segmentlik güvenlik payı demekti, tek bir yavaş/zaman aşımına uğrayan segment tamponu boşaltıp yayını donduruyordu.
     * Hedef ~24 sn (≈3-4 segment) olunca ağ dalgalanması / yeniden deneme / proxy gecikmesi görünmeden emilir.
     * Hız aralığı çağıran tarafça verilir (NativeVideo: 1.0-1.0 sabit).
     */
    fun liveConfiguration(minSpeed: Float = 1.0f, maxSpeed: Float = 1.0f): MediaItem.LiveConfiguration =
        MediaItem.LiveConfiguration.Builder()
            .setTargetOffsetMs(LIVE_TARGET_OFFSET_MS)
            .setMinOffsetMs(LIVE_MIN_OFFSET_MS)
            .setMaxOffsetMs(LIVE_MAX_OFFSET_MS)
            .setMinPlaybackSpeed(minSpeed)
            .setMaxPlaybackSpeed(maxSpeed)
            .build()

    /**
     * 30.2: Görüntü kalitesi. Varsayılan ExoPlayer ABR'si canlı yayında düşük kaliteyle başlayıp yüksek kaliteye geç
     * ve temkinli çıkıyordu (bant genişliğinin %70'i, 10 sn tampon şartı, düşük başlangıç tahmini).
     * Burada: yüksek başlangıç tahmini, bant genişliğinin %85'i, yüksek kaliteye 2 sn tamponla geçiş.
     * Aşağı geçiş (ağ kötüleşince) korunur; büyük tampon (25 sn+) takılmayı zaten önler.
     */
    @OptIn(UnstableApi::class)
    fun bandwidthMeter(context: Context): androidx.media3.exoplayer.upstream.DefaultBandwidthMeter {
        val low = DevicePerformance.isLowEnd(context)
        return androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(context)
            // Başlangıç tahmini temkinli: ilk segmentte gerçek hızı aşan kaliteyle başlayıp takılmasın.
            .setInitialBitrateEstimate(if (low) 4_000_000L else 8_000_000L)
            .build()
    }

    @OptIn(UnstableApi::class)
    fun trackSelector(context: Context): androidx.media3.exoplayer.trackselection.DefaultTrackSelector =
        androidx.media3.exoplayer.trackselection.DefaultTrackSelector(
            context,
            androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection.Factory(
                // Yüksek kaliteye geçiş için en az 8 sn tampon şart (eskiden 2 sn): tampon boşken yukarı geçip
                // bant genişliğini aşan segment indirmek canlı yayındaki ara sıra takılmaların ana nedeniydi.
                8_000,    // minDurationForQualityIncreaseMs
                20_000,   // maxDurationForQualityDecreaseMs: tampon sağlıklıyken (>=20 sn) gereksiz düşüş yapma
                25_000,   // minDurationToRetainAfterDiscardMs
                0.75f     // bandwidthFraction: bant genişliğinin %75'i (eskiden 0.85) → dalgalanmaya pay
            )
        )
}
