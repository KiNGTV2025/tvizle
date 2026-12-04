package com.umitm0d.tvizle

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import java.io.File

/** Kumandanın mikrofon/asistan tuşunu sistem Asistan'ından ÖNCE yakalar. Başka hiçbir veri okunmaz.
 *
 *  v17.8 – "Erişilebilirlik açık ama yine Google Asistan açılıyor" için iki düzeltme:
 *   1) Eski kod son pencere olayının paketini (fgPkg) tutuyordu; Asistan bir kez açılınca fgPkg onda kalıyor,
 *      tuş sonsuza dek sisteme bırakılıyordu. Artık karar uygulamanın kendi durumundan veriliyor.
 *   2) Android, erişilebilirlik servisinin tuşa 500 ms içinde cevap vermesini bekler; yoksa tuşu sisteme
 *      (Asistan'a) verir. Servis uygulamanın ANA iş parçacığında koşuyordu; ağır WebView sayfası + ExoPlayer
 *      yüzünden zayıf kutularda ana iş parçacığı 500 ms'den uzun meşgul olunca tuş kaçıyordu. Servis artık
 *      ayrı süreçte (android:process=":mic") koşuyor: karar anında verilir, sesli komut ana sürece yayınla iletilir.
 *      Ana süreç ile servis arasındaki durum (ön plan / servis açık) filesDir içindeki küçük bayrak dosyalarıyla paylaşılır. */
class MicAccessibility : AccessibilityService() {
    companion object {
        const val ACTION_MIC_UP = "com.umitm0d.tvizle.MIC_KEY_UP"
        const val FG = "mic_fg"      // ana süreç yazar: "1" = ÜmitTV ön planda (TV, PiP değil)
        const val SVC = "mic_svc"    // servis yazar: "1" = servis bağlı

        fun isMic(e: KeyEvent): Boolean {
            val c = e.keyCode
            if (c != 0) return c == KeyEvent.KEYCODE_SEARCH || c == KeyEvent.KEYCODE_VOICE_ASSIST || c == KeyEvent.KEYCODE_ASSIST
            val sc = e.scanCode
            return sc == 217 || sc == 582 || sc == 583      // KEY_SEARCH, KEY_VOICECOMMAND, KEY_ASSISTANT
        }

        fun writeFlag(ctx: Context, name: String, on: Boolean) {
            runCatching { File(ctx.filesDir, name).writeText(if (on) "1" else "0") }
        }
        fun readFlag(ctx: Context, name: String): Boolean =
            runCatching { File(ctx.filesDir, name).readText().trim() == "1" }.getOrDefault(false)
    }

    override fun onServiceConnected() { super.onServiceConnected(); writeFlag(this, SVC, true) }
    override fun onUnbind(intent: Intent?): Boolean { writeFlag(this, SVC, false); return super.onUnbind(intent) }
    override fun onDestroy() { writeFlag(this, SVC, false); super.onDestroy() }
    override fun onInterrupt() {}
    override fun onAccessibilityEvent(ev: AccessibilityEvent?) {}

    /** ÜmitTV gerçekten ön planda mı? Bayrak (onResume/onPause) + ana süreç hâlâ canlı ve görünür mü
     *  (süreç çökerse bayrak "1" kalabilir; o zaman tuşu yutmayalım). */
    private fun appOwnsMic(): Boolean {
        if (!readFlag(this, FG)) return false
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return true
        val procs = runCatching { am.runningAppProcesses }.getOrNull() ?: return true
        val main = procs.firstOrNull { it.processName == packageName } ?: return false
        return main.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }

    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (!isMic(e)) return false
        if (!appOwnsMic()) return false                      // başka uygulama / Asistan / PiP: dokunma
        if (e.action == KeyEvent.ACTION_UP) {
            runCatching {
                sendBroadcast(Intent(ACTION_MIC_UP).setPackage(packageName)
                    .putExtra("kc", e.keyCode).putExtra("sc", e.scanCode))
            }
        }
        return true
    }
}
