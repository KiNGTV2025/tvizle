package com.umitm0d.tvizle

import android.os.Bundle
import android.util.Log

/**
 * Android Auto'da araç ekranındaki sanal ekranda (VirtualDisplay) çalışan ÜmitTV arayüzü.
 * Telefondaki MainActivity ile aynı arayüzdür; yalnızca ayrı bir görev olarak sanal ekranda açılır.
 */
class CarMainActivity : MainActivity() {
    companion object {
        @Volatile
        var current: CarMainActivity? = null

        /** Etkinlik kapandığında (kullanıcı çıkışı, çökme vb.) CarMirror'a haber verir; araç ekranında durum yazısı gösterilir. */
        @Volatile
        var onGone: (() -> Unit)? = null
    }

    /** Etkinliğin gerçekten çizildiği ekranın kimliği (Activity.getDisplay API 30; minSdk 23 için eski yol). */
    @Suppress("DEPRECATION")
    fun displayIdSafe(): Int = try { windowManager.defaultDisplay.displayId } catch (_: Throwable) { -1 }

    override fun onCreate(b: Bundle?) {
        // Ana Activity'nin WebView/oynatıcı başlatma kodu çalışırken de araç etkinliği
        // bulunabilir olsun; CarMirror dokunma ve yaşam döngüsü kontrolleri bunu kullanır.
        current = this
        Log.i("UmitCar", "CarMainActivity onCreate; display=${displayIdSafe()}")
        try {
            super.onCreate(b)
        } catch (t: Throwable) {
            if (current === this) current = null
            Log.e("UmitCar", "CarMainActivity onCreate başarısız", t)
            finish()
            throw t
        }
    }

    override fun onResume() {
        super.onResume()
        Log.i("UmitCar", "CarMainActivity onResume; display=${displayIdSafe()}")
    }

    override fun onDestroy() {
        Log.i("UmitCar", "CarMainActivity onDestroy; finishing=$isFinishing")
        if (current === this) current = null
        try {
            super.onDestroy()
        } finally {
            runCatching { onGone?.invoke() }
        }
    }
}
