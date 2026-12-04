package com.umitm0d.tvizle

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/** Kumandanın mikrofon/asistan tuşunu sistem Asistan'ından ÖNCE yakalar (çalışan v22 APK'daki yöntem).
 *  Tuş sisteme hiç ulaşmadığı için Google Asistan/Katniss kumanda mikrofonunu kapıp bizi sessiz bırakamaz.
 *  Tuş BIRAKILINCA sesli komut açılır. Başka hiçbir veri okunmaz.
 *
 *  v17.8: "Erişilebilirlik açık ama yine Google Asistan açılıyor" hatası düzeltildi. Eski kod, son pencere
 *  olayının paketini (fgPkg) tutuyordu; Asistan (katniss/GSA) bir kez açılınca fgPkg onda kalıyor, Asistan
 *  kapanınca uygulamamız yeni olay üretmediği için tuş sonsuza dek sisteme bırakılıyordu. Artık "ön plan"
 *  kararını bayat paket adından değil, uygulamanın kendi yaşam döngüsünden (MainActivity.current:
 *  onResume'da set, onPause'da null) veriyoruz. */
class MicAccessibility : AccessibilityService() {
    companion object {
        fun isMic(e: KeyEvent): Boolean {
            val c = e.keyCode
            if (c != 0) return c == KeyEvent.KEYCODE_SEARCH || c == KeyEvent.KEYCODE_VOICE_ASSIST || c == KeyEvent.KEYCODE_ASSIST
            val sc = e.scanCode
            return sc == 217 || sc == 582 || sc == 583      // KEY_SEARCH, KEY_VOICECOMMAND, KEY_ASSISTANT
        }
    }

    override fun onServiceConnected() { super.onServiceConnected(); MainActivity.micServiceOn = true }
    override fun onUnbind(intent: android.content.Intent?): Boolean { MainActivity.micServiceOn = false; return super.onUnbind(intent) }
    override fun onInterrupt() {}

    override fun onAccessibilityEvent(ev: AccessibilityEvent?) {}   // v17.8: paket takibi kaldırıldı (bayat fgPkg hatasına yol açıyordu)

    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (!isMic(e)) return false
        // Ön plandaki uygulama biziz mi? MainActivity.current yalnızca onResume ile onPause arasında dolu;
        // başka uygulama/Asistan ekrana gelince onPause → null olur, dönünce onResume ile yeniden dolar.
        val act = MainActivity.current?.get() ?: return false
        if (act.isFinishing || act.isDestroyed) return false
        if (!act.ownsMicKey()) return false                  // TV değil / PiP: tuşu sisteme bırak
        if (e.action == KeyEvent.ACTION_UP) act.onMicKeyFromService()
        return true
    }
}
