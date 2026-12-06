package com.umitm0d.tvizle

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.common.TrackSelectionParameters

/**
 * TV kutularında 4K (2160p) akışta donanım dekoder bozuk/renkli görüntü üretebiliyor (telefonda sorunsuz).
 * TV/kutu cihazlarında varsayılan olarak 1080p ile sınırla ve asenkron MediaCodec kuyruğunu kapat.
 */
object DecoderTweaks {
    @Volatile private var tvCache: Boolean? = null

    /** TV/kutu mu? Karar cihaz için sabittir; ilk çağrıda hesaplanır, sonra önbellekten döner (anında TV modu).
     *  Elle zorlama: prefs "umittv" → "tvmode" = "on" (hep TV) / "off" (hiç TV). */
    fun isTv(ctx: Context): Boolean {
        tvCache?.let { return it }
        val r = runCatching { compute(ctx.applicationContext ?: ctx) }.getOrDefault(false)
        tvCache = r
        return r
    }

    private fun compute(ctx: Context): Boolean {
        runCatching {
            val m = ctx.getSharedPreferences("umittv", Context.MODE_PRIVATE).getString("tvmode", "") ?: ""
            if (m.equals("on", true)) return true
            if (m.equals("off", true)) return false
        }
        val ui = ctx.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) return true
        val pm = ctx.packageManager
        if (pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) return true
        // Bilinen kutu markaları (Hiremco Matrix Pro vb.): TV modu/leanback bildirmez, dokunmatik bildirebilir.
        val id = listOf(Build.MANUFACTURER, Build.BRAND, Build.MODEL, Build.DEVICE, Build.PRODUCT)
            .joinToString(" ").lowercase(java.util.Locale.ROOT)
        if (id.contains("hiremco") || id.contains("matrix pro") || id.contains("matrixpro") ||
            id.contains("onvo") || id.contains("tvbox") || id.contains("tv box")) return true
        // Telefon özelliği (SIM/telefon) yok: kutu ya da WiFi tablet. Ekran genişliği (yoğunluğa bağlı, 1080p kutuda <600dp
        // çıkabiliyor) yerine PİL var mı bakılır: kutuda pil yoktur → TV.
        val noPhone = !pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        if (!noPhone) return false
        val wide = ctx.resources.configuration.smallestScreenWidthDp >= 600
        if (wide) return true
        return !hasBattery(ctx)
    }

    private fun hasBattery(ctx: Context): Boolean = try {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        i != null && i.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false)
    } catch (_: Throwable) { true }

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

    fun renderers(ctx: Context): DefaultRenderersFactory =
        DefaultRenderersFactory(ctx).forceDisableMediaCodecAsynchronousQueueing()

    fun cap(ctx: Context, b: TrackSelectionParameters.Builder): TrackSelectionParameters.Builder =
        if (isTv(ctx)) b.setMaxVideoSize(Int.MAX_VALUE, 1088) else b
}
