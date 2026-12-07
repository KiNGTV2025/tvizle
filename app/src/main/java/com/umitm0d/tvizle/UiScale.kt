package com.umitm0d.tvizle

import android.content.Context
import android.content.res.Configuration

/**
 * TV kutularında arayüz (WebView sayfası) çok büyük görünüyordu: kutu 1080p/4K çıkış verip yüksek yoğunluk
 * (dpi) bildirdiği için sayfa ~960-1200 CSS px genişliğe sığıyordu. Livastream gibi geniş/sıkı görünüm için
 * TV'de yoğunluk, ekran en az HEDEF_DP CSS px genişliğinde olacak şekilde düşürülür (yalnızca KÜÇÜLTÜR, büyütmez).
 * Telefon etkilenmez.
 *
 * Araç (car=true): arayüz telefon ekranında oluşturulup araç ekranındaki Presentation'a taşındığı için, yoğunluk
 * araç ekranının bildirdiği dpi'a (CarMirror.dpi) ayarlanır; aksi halde sayfa telefonun yoğunluğuyla aşırı büyük çıkar.
 *
 * Ayar (SharedPreferences "umittv", anahtar "uiw"): hedef genişlik (960..2560); 0 = kapalı (VARSAYILAN; arayüz ölçeği artık sayfa CSS'inde).
 * Yazı hâlâ büyükse "uiw" değerini artır (örn. 1920), küçükse azalt (örn. 1280).
 */
object UiScale {
    const val HEDEF_DP = 1600

    fun wrap(base: Context, car: Boolean): Context {
        if (car) {
            val dpi = CarMirror.dpi
            if (dpi <= 0) return base
            return try {
                val cfg = Configuration(base.resources.configuration)
                cfg.densityDpi = dpi
                base.createConfigurationContext(cfg)
            } catch (_: Throwable) { base }
        }
        return try {
            if (!DecoderTweaks.isTv(base)) return base
            val sp = base.getSharedPreferences("umittv", Context.MODE_PRIVATE)
            val raw = sp.getInt("uiw", 0)
            if (raw == 0) return base
            val target = raw.coerceIn(960, 2560)
            val dm = base.resources.displayMetrics
            val longPx = maxOf(dm.widthPixels, dm.heightPixels)
            val cur = base.resources.configuration.densityDpi
            val want = (longPx * 160f / target).toInt().coerceAtLeast(120)
            if (want >= cur) return base
            val cfg = Configuration(base.resources.configuration)
            cfg.densityDpi = want
            base.createConfigurationContext(cfg)
        } catch (_: Throwable) { base }
    }
}
