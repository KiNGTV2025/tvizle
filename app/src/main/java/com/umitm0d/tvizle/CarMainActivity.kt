package com.umitm0d.tvizle

import android.os.Bundle

/**
 * Android Auto'da araç ekranındaki sanal ekranda (VirtualDisplay) çalışan ÜmitTV arayüzü.
 * Telefondaki MainActivity ile aynı arayüzdür; yalnızca ayrı bir görev olarak sanal ekranda açılır.
 */
class CarMainActivity : MainActivity() {
    companion object {
        @Volatile
        var current: CarMainActivity? = null
    }

    override fun onCreate(b: Bundle?) {
        // Ana Activity'nin WebView/oynatıcı başlatma kodu çalışırken de araç etkinliği
        // bulunabilir olsun; CarMirror dokunma ve yaşam döngüsü kontrolleri bunu kullanır.
        current = this
        try {
            super.onCreate(b)
        } catch (t: Throwable) {
            if (current === this) current = null
            android.util.Log.e("UmitCar", "CarMainActivity onCreate başarısız", t)
            finish()
            throw t
        }
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }
}
