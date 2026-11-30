package com.umitm0d.tvizle

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/** Kumandanın mikrofon/asistan tuşunu sistem Asistan'ından ÖNCE yakalar (çalışan v22 APK'daki yöntem).
 *  Tuş sisteme hiç ulaşmadığı için Google Asistan/Katniss kumanda mikrofonunu kapıp bizi sessiz bırakamaz.
 *  Tuş BIRAKILINCA sesli komut açılır. Başka hiçbir veri okunmaz. */
class MicAccessibility : AccessibilityService() {
    companion object {
        @Volatile var fgPkg: String? = null
        fun isMic(e: KeyEvent): Boolean {
            val c = e.keyCode
            if (c != 0) return c == KeyEvent.KEYCODE_SEARCH || c == KeyEvent.KEYCODE_VOICE_ASSIST || c == KeyEvent.KEYCODE_ASSIST
            val sc = e.scanCode
            return sc == 217 || sc == 583
        }
    }

    override fun onServiceConnected() { super.onServiceConnected(); MainActivity.micServiceOn = true }
    override fun onUnbind(intent: android.content.Intent?): Boolean { MainActivity.micServiceOn = false; return super.onUnbind(intent) }
    override fun onInterrupt() {}

    override fun onAccessibilityEvent(ev: AccessibilityEvent?) {
        if (ev == null || ev.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = ev.packageName?.toString() ?: return
        if (p == "com.android.systemui") return
        fgPkg = p
    }

    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (!isMic(e)) return false
        val act = MainActivity.current?.get() ?: return false
        if (act.isFinishing) return false
        val fg = fgPkg
        if (fg != null && fg != packageName) return false      // başka uygulama öndeyse dokunma
        if (e.action == KeyEvent.ACTION_UP) act.onMicKeyFromService()
        return true
    }
}
