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
        // Cihaza göre otomatik yoğunluk/boyut ayarı kaldırıldı: arayüz ölçeği yalnızca sayfadaki A−/A+ ile elle ayarlanır.
        return base
    }
}
