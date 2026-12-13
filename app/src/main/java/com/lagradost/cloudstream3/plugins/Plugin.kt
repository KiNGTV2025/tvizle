package com.lagradost.cloudstream3.plugins

import android.content.Context
import android.content.res.Resources

/**
 * Cloudstream eklentilerinin (.cs3) türediği Android Plugin sınıfı.
 * Orijinali Cloudstream "app" modülünde olduğu için ÜmitTV'ye aynı paket/isimle eklendi;
 * .cs3 içindeki sınıflar bu isimle arar (paket adı DEĞİŞTİRİLMEMELİ).
 * VideoClickAction (harici oynatıcı eylemleri) ÜmitTV'de yok, bu yüzden çıkarıldı.
 */
abstract class Plugin : BasePlugin() {
    @Throws(Throwable::class)
    open fun load(context: Context) {
        load()
    }

    /** Gradle'da requiresResources=true ise eklentinin kaynakları buraya konur. */
    var resources: Resources? = null

    /** Eklenti ayar düğmesi (ÜmitTV'de gösterilmez). */
    var openSettings: ((context: Context) -> Unit)? = null
}
