package com.umitm0d.tvizle

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import java.io.File

/** Kumandanın mikrofon/asistan tuşunu sistem Asistan'ından ÖNCE yakalar. Başka hiçbir veri okunmaz.
 *
 *  v18.2 – Asistan tuşu ve 179 medya tuşu ÜmitTV öndeyken burada yutulur; sesli komut ana sürece iletilir.
 *  Ön plan bayrağı senkron yazılır; üreticiye özgü process-importance ölçümü tuşu Asistan'a kaçırmaz.
 *  v17.8 – önceki sürümdeki iki düzeltme:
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
            // Bazı Android TV kumandaları aynı mikrofon tuşunu KEYCODE_ASSIST,
            // bazıları VOICE_ASSIST/SEARCH, bazıları da üreticiye göre MEDIA_PLAY_PAUSE
            // (179) olarak yollar. ScanCode kontrolünü keyCode dolu olsa da yap.
            if (c == KeyEvent.KEYCODE_SEARCH || c == KeyEvent.KEYCODE_VOICE_ASSIST ||
                c == KeyEvent.KEYCODE_ASSIST || c == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return true
            val sc = e.scanCode
            return sc == 217 || sc == 582 || sc == 583
        }

        fun writeFlag(ctx: Context, name: String, on: Boolean) {
            runCatching { File(ctx.filesDir, name).writeText(if (on) "1" else "0") }
        }
        fun readFlag(ctx: Context, name: String): Boolean =
            runCatching { File(ctx.filesDir, name).readText().trim() == "1" }.getOrDefault(false)

        // Ön plan bayrağı ayrı süreçteki AccessibilityService tarafından okunur.
        // Zaman damgası, ana süreç çökerse servisin tuşları süresiz yutmasını engeller.
        fun writeForegroundFlag(ctx: Context, on: Boolean) {
            runCatching { File(ctx.filesDir, FG).writeText(if (on) SystemClock.elapsedRealtime().toString() else "0") }
        }
        fun readForegroundFlag(ctx: Context): Boolean = runCatching {
            val stamp = File(ctx.filesDir, FG).readText().trim().toLongOrNull() ?: return@runCatching false
            stamp > 0L && SystemClock.elapsedRealtime() - stamp in 0L..12_000L
        }.getOrDefault(false)
    }

    override fun onServiceConnected() { super.onServiceConnected(); writeFlag(this, SVC, true) }
    override fun onUnbind(intent: Intent?): Boolean { writeFlag(this, SVC, false); return super.onUnbind(intent) }
    override fun onDestroy() { writeFlag(this, SVC, false); super.onDestroy() }
    override fun onInterrupt() {}
    override fun onAccessibilityEvent(ev: AccessibilityEvent?) {}

    /** ÜmitTV ön planda mı? Ana Activity onResume/onPause'da aynı dosyaya senkron yazar.
     * Bazı Android TV ROM'ları ayrı erişilebilirlik sürecine runningAppProcesses listesini
     * eksik döndürüyor; eski ek kontrol tuşu Google Asistan'a kaçırıyordu. Ön plan bayrağı tek kaynak. */
    private fun appOwnsMic(): Boolean = readForegroundFlag(this)

    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (!isMic(e)) return false
        if (!appOwnsMic()) return false                      // başka uygulama / Asistan / PiP: dokunma
        if ((e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) || e.action == KeyEvent.ACTION_UP) {
            runCatching {
                sendBroadcast(Intent(ACTION_MIC_UP).setPackage(packageName)
                    .putExtra("kc", e.keyCode).putExtra("sc", e.scanCode)
                    .putExtra("action", e.action))
            }
        }
        return true
    }
}
