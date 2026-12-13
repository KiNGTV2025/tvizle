package com.lagradost.cloudstream3

import android.app.Activity
import android.widget.Toast
import java.lang.ref.WeakReference

/**
 * Cloudstream "app" modülündeki CommonActivity'nin ÜmitTV karşılığı. Bazı .cs3 eklentileri
 * (ör. UmitTvAddDialog) pencere açmak için bunu arar; yoksa NoClassDefFoundError ile uygulama çöker.
 * Paket ve isim DEĞİŞTİRİLMEMELİ.
 */
object CommonActivity {
    private var ref: WeakReference<Activity>? = null

    var activity: Activity?
        get() = ref?.get()
        set(value) { ref = value?.let { WeakReference(it) } }

    fun showToast(message: String?, duration: Int? = null) = showToast(activity, message, duration)

    fun showToast(act: Activity?, message: String?, duration: Int? = null) {
        if (act == null || message == null) return
        act.runOnUiThread { Toast.makeText(act, message, duration ?: Toast.LENGTH_SHORT).show() }
    }
}
