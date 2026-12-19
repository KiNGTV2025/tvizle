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

/**
 * TV kutularında 4K (2160p) akışta donanım dekoder bozuk/renkli görüntü üretebiliyor (telefonda sorunsuz).
 * TV/kutu cihazlarında varsayılan olarak 1080p ile sınırla ve asenkron MediaCodec kuyruğunu kapat.
 */
/**
 * VOD kare zamanlaması: 24/25/30 FPS içerikleri ekran yüzeyine bildirir.
 * Yalnızca Android'in kesintisiz geçiş yapabildiği yenileme modlarını tercih eder;
 * canlı yayın, ses saati ve ExoPlayer tamponuna dokunmaz.
 */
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
    /** Hiremco Matrix Pro 4K gibi genel TV kutuları: model/marka adından kesin TV say (UI modu ve leanback bildirmeyebilirler). */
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
        // Markasız/genel TV kutuları (örn. Hiremco Matrix Pro) çoğu zaman TV modu ve leanback bildirmez:
        // telefon özelliği (SIM/telefon) yok + geniş ekran ise kutu say.
        val noPhone = !pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        val wide = ctx.resources.configuration.smallestScreenWidthDp >= 520
        // 33.7: Wi-Fi'lı tabletler de "telefonsuz + geniş ekran" olduğu için TV sayılıp TV düzenine (tv-device) düşüyordu →
        // dikeyde arayüz bozuluyordu. Tabletlerde ivmeölçer var, TV kutularında yok; ivmeölçer varsa TV sayma.
        val hasAccel = pm.hasSystemFeature(PackageManager.FEATURE_SENSOR_ACCELEROMETER)
        return noPhone && wide && !hasAccel
    }

    /** 30.9.1: Gerçek dokunmatik el cihazı (tablet/telefon). Wi-Fi'lı tabletler isTv() tarafından "geniş ekran + telefonsuz = kutu"
     *  sayılabildiği için ses kazancı için ayrı ve daha sıkı bir ölçüt kullanılır. */
    fun isHandheld(ctx: Context): Boolean {
        if (knownBox()) return false
        val ui = ctx.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) return false
        val pm = ctx.packageManager
        return pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) && !pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    /** 33.5: Tablet (en kısa kenar >= 600dp, dokunmatik el cihazı). Tablet hoparlörü telefondan belirgin kısık kaldığı için
     *  yalnızca tabletlerde daha güçlü kazanç + 5.1→stereo indirgeme kullanılır; telefon davranışı değişmez. */
    fun isTablet(ctx: Context): Boolean =
        isHandheld(ctx) && ctx.resources.configuration.smallestScreenWidthDp >= 600

    /** Allwinner OMX H.264/HEVC dekoderi bazı kutularda yeşil/mor (kroma hatalı) görüntü üretiyor; en sona itilir. */
    fun isBrokenHw(name: String): Boolean = name.startsWith("OMX.allwinner", ignoreCase = true)

    /** Allwinner OMX'i en sona itmek ARTIK varsayılan değil (yazılım dekodere düşüp kasıyordu).
     *  Yeşil/mor görüntü olan cihazda sayfadan "sw" seçilir ya da prefs "dec"="demoteAw" yazılır. */
    @Volatile var demoteAllwinner: Boolean = false

    private fun isSw(i: MediaCodecInfo): Boolean =
        i.softwareOnly || i.name.startsWith("c2.android.") || i.name.startsWith("OMX.google.")

    /** Donanım ilk tercih; ilk kare alınamazsa rebuildSoftware() yazılım dekoderini gerçekten öne alır.
     *  Önceki hwOnly=true ayarı, yazılım kurtarma çağrısını da donanım listesine kilitliyordu. */
    @Volatile var hwOnly: Boolean = false

    /** Önce sağlam donanım, sonra yazılım; kurtarma modunda yazılım önce denenir. */
    fun sortDecoders(list: List<MediaCodecInfo>, mime: String, preferSw: Boolean): List<MediaCodecInfo> {
        if (!mime.startsWith("video/")) return list
        return if (preferSw) list.sortedBy { i: MediaCodecInfo -> if (isSw(i)) 0 else if (demoteAllwinner && isBrokenHw(i.name)) 2 else 1 }
        else list.sortedBy { i: MediaCodecInfo -> if (demoteAllwinner && isBrokenHw(i.name)) 2 else if (isSw(i)) 1 else 0 }
    }

    fun selector(preferSw: () -> Boolean): MediaCodecSelector = MediaCodecSelector { mime, secure, tunneling ->
        sortDecoders(MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling), mime, preferSw())
    }

    fun isSwName(name: String): Boolean = name.startsWith("c2.android.") || name.startsWith("OMX.google.")

    /** 31.1: Sayfadaki ses ayarları (ekolayzer, seviye, gece/normalize) → önce UmitAudioFxProcessor, sonra otomatik kazanç. */
    @OptIn(UnstableApi::class)
    private fun fxChain(gain: AutoGainProcessor): Array<androidx.media3.common.audio.AudioProcessor> =
        arrayOf(UmitAudioFxProcessor(), gain)

    /** 39.5: "Ses tamponu yetişemedi: 500ms / besleme gecikmesi 552ms" düzeltmesi.
     *  Varsayılan AudioTrack tamponu ~500 ms; zayıf TV kutusunda oynatma iş parçacığı (ses işlemcileri + dekoder + GC)
     *  500 ms'den uzun beslenemeyince ses boşalıp kesiliyordu. Tampon 1–2 sn'ye çıkarıldı: kısa takılmalar duyulmadan emilir.
     *  Bellek maliyeti ihmal edilebilir (stereo 16 bit ≈ 190 KB/sn). Kanal değişiminde flush anlıktır, gecikme eklemez. */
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
                // 34.1: Sade ses yolu (Vavoo_Stream gibi): telefon/tablet/TV'de ek işlemci, hız parametresi ve
                // ses saati kaydırması yok; ExoPlayer'ın kendi senkronu kullanılır. Araç yolu aşağıda aynen kalır.
                // 39.1: TV kutusu bu sade yoldan ÇIKARILDI. Sade yolda hiç kazanç yoktu: kısık seviyeli IPTV yayınları kumandada en
                // yüksek seste bile kısık kalıyordu. TV kutusu aşağıda RMS tabanlı otomatik kazançla (konuşması kısık yayını da yükseltir) çalışır.
                // 42.5: Sade yol telefon/tablette 5.1 (AC3/E-AC3) filmleri çok kısık bırakıyordu (merkez kanal karıştırıcıda
                // düşüyor, kazanç yok; ses %100'de bile kısık). Sade yapı (ses saati kaydırması yok) korunur, yalnızca
                // PCM çıkışı + stereoya indirgeme + RMS otomatik kazanç eklenir. Stereo yayında indirgeme devre dışıdır.
                if (ctx !is CarMainActivity && !isTv(context))
                    return DefaultAudioSink.Builder(context)
                        .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParameters)
                        .setAudioTrackBufferSizeProvider(bigAudioBuffer())
                        .setAudioProcessors(
                            if (isTablet(context)) arrayOf(StereoDownmixProcessor(), UmitAudioFxProcessor(), AutoGainProcessor(14f, 0.30f, 1.6f))
                            else arrayOf(StereoDownmixProcessor(), UmitAudioFxProcessor(), AutoGainProcessor(10f, 0.26f)))
                        .build()
                // 30.2: Tüm cihazlarda çızırtısız otomatik kazanç (AutoGainProcessor). Kazanç PCM'de, oynatıcı
                // sesinden ÖNCE uygulanır; kumanda/uygulama ses +/- yine sesi kısıp açar.
                // AC3/DTS HDMI passthrough'da işlemci devre dışı kalır (ses AVR/TV'ye ham gider).
                // 30.9.1: Tablet/telefon hoparlörü kısık kalıyordu (Wi-Fi'lı tablet TV sayılıp 4x'te kalıyordu, tepe tabanlı mod da
                // konuşması kısık yayını az yükseltiyordu). El cihazlarında RMS tabanlı, 10x'e kadar kazanç kullanılır.
                // 33.2: Bazı tabletler (Dolby/HDMI-USB-C bildirenler) AC3/E-AC3 "passthrough" destekliyor görünüp hoparlöre ham veri
                // gönderiyor → ses hiç gelmiyor. El cihazında yalnızca PCM çıkışı kullanılır; AC3/E-AC3 yazılımla/donanımla çözülür.
                // 33.5: Tablet (POCO Pad vb.): 5.1/7.1 → stereo (merkez/konuşma korunur) + daha yüksek RMS hedefi, 14x'e kadar kazanç
                // ve tepe aşımına izin veren yumuşak sınırlama. Telefon ve TV kutusu yolları aşağıda aynen kalır.
                if (ctx !is CarMainActivity && isTablet(context)) return AvSyncAudioSink(ctx, DefaultAudioSink.Builder(context)
                    .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParameters)
                    .setAudioTrackBufferSizeProvider(bigAudioBuffer())
                    .setAudioProcessors(arrayOf(StereoDownmixProcessor(), UmitAudioFxProcessor(), AutoGainProcessor(14f, 0.30f, 1.6f)))
                    .build())
                if (ctx !is CarMainActivity && isHandheld(context)) {
                    // 44.0 Xiaomi/Android 17 ses uyumluluğu:
                    // El cihazlarında AvSyncAudioSink + özel PCM DSP zinciri bazı üretici
                    // AudioTrack yollarında ses çıkışını sessiz bırakabiliyor. Ana akışın
                    // zamanlamasını değiştirmeden standart Media3 AudioSink kullan.
                    // Kod çözücü ve yayın bağlantısı aynı kalır; yalnızca özel ses işleme
                    // katmanı kaldırılır. Ses seviyesi Android STREAM_MUSIC üzerinden kalır.
                    return DefaultAudioSink.Builder(context)
                        .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                        .setEnableFloatOutput(false)
                        .setEnableAudioOutputPlaybackParameters(false)
                        .setAudioTrackBufferSizeProvider(bigAudioBuffer())
                        .build()
                }
                if (isTv(context)) {
                    // 39.6 TV Box audio-underrun fix:
                    // The previous TV path ran UmitAudioFxProcessor + RMS AutoGainProcessor
                    // on every PCM sample on ExoPlayer's audio feeding thread. On low-power
                    // boxes this could starve AudioTrack (e.g. 500 ms buffer / 552 ms feed gap).
                    // Keep native PCM output and the user's A/V offset, but remove per-sample DSP
                    // from the real-time feed path. Player volume and Android output controls remain.
                    val tvSink = DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(false)
                        .setEnableAudioOutputPlaybackParameters(false)
                        .setAudioTrackBufferSizeProvider(bigAudioBuffer())
                        .build()
                    return AvSyncAudioSink(ctx, tvSink)
                }
                // 28.1: Araçta sade yol: float çıkış ve AudioTrack hız parametreleri kapalı.
                if (ctx is CarMainActivity) return AvSyncAudioSink(ctx, DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(false)
                    .setEnableAudioOutputPlaybackParameters(false)
                    .setAudioTrackBufferSizeProvider(bigAudioBuffer())
                    .setAudioProcessors(fxChain(AutoGainProcessor(5f)))
                    .build())
                return AvSyncAudioSink(ctx, DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParameters)
                    .setAudioTrackBufferSizeProvider(bigAudioBuffer())
                    .setAudioProcessors(fxChain(AutoGainProcessor(6f)))
                    .build())
            }
        }
        // 39.6: Android 10+ TV kutularında senkron MediaCodec kuyruğu görüntü karelerini
        // ExoPlayer iş parçacığına seri biçimde bağlayıp dekoderi geride bırakabiliyor.
        // Bu cihazlarda Media3'ün asenkron codec kuyruğunu açık bırak; eski Android ve
        // telefonlarda önceki uyumluluk davranışını koru.
        return if (isTv(ctx) && android.os.Build.VERSION.SDK_INT >= 29) factory
        else factory.forceDisableMediaCodecAsynchronousQueueing()
    }

    /** Kaynak çözünürlüğünü cihaz profiline göre sınırlama; codec ve donanım desteği belirleyicidir. */
    fun cap(ctx: Context, b: TrackSelectionParameters.Builder): TrackSelectionParameters.Builder = b

}


/**
 * 29.5: Ses/görüntü (dudak) senkron ayarı, işaretli ms. Pozitif = ses geride (görüntü geciktirilir), negatif = ses önde.
 * Araç ses rotası gecikmesini bildirmediği için araçta varsayılan +250 ms; diğer cihazlarda 0.
 * Depo: araç → "umit_car"/"avdelay"; diğer → "umittv"/"avdelay". Çalışırken değişirse anında uygulanır.
 */
object AvSync {
    private const val UNINITIALIZED = Int.MIN_VALUE
    @Volatile private var mainDelayMs = UNINITIALIZED
    @Volatile private var carDelayMs = UNINITIALIZED

    private fun isCar(c: Context) = c is CarMainActivity
    fun prefs(c: Context) = c.applicationContext.getSharedPreferences(if (isCar(c)) "umit_car" else "umittv", Context.MODE_PRIVATE)

    /** Audio clock sorgularında SharedPreferences okumamak için gecikmeyi bellekte tut. */
    fun get(c: Context): Int {
        val car = isCar(c)
        val cached = if (car) carDelayMs else mainDelayMs
        if (cached != UNINITIALIZED) return cached
        // Bilinmeyen HDMI/Bluetooth/araç gecikmesine sabit 250 ms varsaymak dudak senkronunu bozabilir.
        // Yeni kurulumda nötr başla; gerçek çıkış gecikmesi kalibrasyonla belirlenir.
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

        // Pozitif değer: ses geride → medya saati geriye alınır ve video kareleri bekletilir.
        // Ses örneklerinin zaman damgaları değiştirilmez.
        val correctionUs = AvSync.get(ctx).toLong() * 1_000L
        return (audioPositionUs - correctionUs).coerceAtLeast(0L)
    }
}
