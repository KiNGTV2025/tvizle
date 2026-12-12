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
        return noPhone && wide
    }

    /** Allwinner OMX H.264/HEVC dekoderi bazı kutularda yeşil/mor (kroma hatalı) görüntü üretiyor; en sona itilir. */
    fun isBrokenHw(name: String): Boolean = name.startsWith("OMX.allwinner", ignoreCase = true)

    /** Allwinner OMX'i en sona itmek ARTIK varsayılan değil (yazılım dekodere düşüp kasıyordu).
     *  Yeşil/mor görüntü olan cihazda sayfadan "sw" seçilir ya da prefs "dec"="demoteAw" yazılır. */
    @Volatile var demoteAllwinner: Boolean = false

    private fun isSw(i: MediaCodecInfo): Boolean =
        i.softwareOnly || i.name.startsWith("c2.android.") || i.name.startsWith("OMX.google.")

    /** HER ZAMAN DONANIM: true iken video için yazılım dekoderler (c2.android.*, OMX.google.*, softwareOnly) listeden çıkarılır.
     *  Yazılım yalnızca o codec için cihazda HİÇ donanım dekoder yoksa son çare olarak kalır (yoksa görüntü hiç açılmaz). */
    @Volatile var hwOnly: Boolean = true

    /** Dekoder sırası: hwOnly ise yalnızca donanım; preferSw ise yazılım önce; değilse sağlam donanım → yazılım → bozuk donanım (Allwinner). */
    fun sortDecoders(list: List<MediaCodecInfo>, mime: String, preferSw: Boolean): List<MediaCodecInfo> {
        if (!mime.startsWith("video/")) return list
        if (hwOnly) {
            val hw = list.filter { i: MediaCodecInfo -> !isSw(i) }
            if (hw.isNotEmpty()) return hw.sortedBy { i: MediaCodecInfo -> if (demoteAllwinner && isBrokenHw(i.name)) 1 else 0 }
            return list
        }
        return if (preferSw) list.sortedBy { i: MediaCodecInfo -> if (isSw(i)) 0 else 1 }
        else list.sortedBy { i: MediaCodecInfo -> if (demoteAllwinner && isBrokenHw(i.name)) 2 else if (isSw(i)) 1 else 0 }
    }

    fun selector(preferSw: () -> Boolean): MediaCodecSelector = MediaCodecSelector { mime, secure, tunneling ->
        sortDecoders(MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling), mime, preferSw())
    }

    fun isSwName(name: String): Boolean = name.startsWith("c2.android.") || name.startsWith("OMX.google.")

    @OptIn(UnstableApi::class)
    fun renderers(ctx: Context): DefaultRenderersFactory =
        object : DefaultRenderersFactory(ctx) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParameters: Boolean
            ): AudioSink? {
                // 30.2: Tüm cihazlarda çızırtısız otomatik kazanç (AutoGainProcessor). Kazanç PCM'de, oynatıcı
                // sesinden ÖNCE uygulanır; kumanda/uygulama ses +/- yine sesi kısıp açar.
                // AC3/DTS HDMI passthrough'da işlemci devre dışı kalır (ses AVR/TV'ye ham gider).
                if (isTv(context)) return AvSyncAudioSink(ctx, DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParameters)
                    .setAudioProcessors(arrayOf(AutoGainProcessor(4f)))
                    .build())
                // 28.1: Araçta sade yol: float çıkış ve AudioTrack hız parametreleri kapalı.
                if (ctx is CarMainActivity) return AvSyncAudioSink(ctx, DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(false)
                    .setEnableAudioOutputPlaybackParameters(false)
                    .setAudioProcessors(arrayOf(AutoGainProcessor(5f)))
                    .build())
                return AvSyncAudioSink(ctx, DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParameters)
                    .setAudioProcessors(arrayOf(AutoGainProcessor(6f)))
                    .build())
            }
        }.forceDisableMediaCodecAsynchronousQueueing()

    /**
     * TV cihazlarında 1080p'ye izin ver. Donma azaltma; donanım dekoderi, tampon ve ağ
     * ayarlarıyla yapılır. Codec/cihazın desteklemediği format zorlanmaz.
     */
    fun cap(ctx: Context, b: TrackSelectionParameters.Builder): TrackSelectionParameters.Builder =
        if (isTv(ctx)) b.setMaxVideoSize(Int.MAX_VALUE, 1088) else b
}


/**
 * 29.5: Ses/görüntü (dudak) senkron ayarı, işaretli ms. Pozitif = ses geride (görüntü geciktirilir), negatif = ses önde.
 * Araç ses rotası gecikmesini bildirmediği için araçta varsayılan +250 ms; diğer cihazlarda 0.
 * Depo: araç → "umit_car"/"avdelay"; diğer → "umittv"/"avdelay". Çalışırken değişirse anında uygulanır.
 */
object AvSync {
    fun prefs(c: Context) = c.applicationContext.getSharedPreferences(if (c is CarMainActivity) "umit_car" else "umittv", Context.MODE_PRIVATE)
    fun get(c: Context): Int = prefs(c).getInt("avdelay", if (c is CarMainActivity) 250 else 0).coerceIn(-1500, 1500)
    fun set(c: Context, ms: Int) { prefs(c).edit().putInt("avdelay", ms.coerceIn(-1500, 1500)).apply() }
}

@androidx.annotation.OptIn(UnstableApi::class)
class AvSyncAudioSink(private val ctx: Context, sink: AudioSink) : ForwardingAudioSink(sink) {
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val p = super.getCurrentPositionUs(sourceEnded)
        if (p == AudioSink.CURRENT_POSITION_NOT_SET) return p
        return (p - AvSync.get(ctx) * 1000L).coerceAtLeast(0L)
    }
}
