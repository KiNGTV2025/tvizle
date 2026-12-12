package com.umitm0d.tvizle

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.google.android.apps.auto.sdk.CarActivity

/**
 * Android Auto (Projection) giriş ekranı.
 *
 * 27.5 — SİYAH EKRAN düzeltmesi:
 *  - Eskiden telefondaki CarMainActivity başlatılamazsa (arka plan engeli, R8 vb.) 20 sn sessizce beklenip araç
 *    ekranı SİYAH kalıyordu. Artık ekranda durum yazısı görünür; başlatma 6 sn'de bir yeniden denenir, 6 sn sonra
 *    telefona tam ekran niyetli bildirim gönderilir ve araç ekranına dokununca yeniden denenir. Bekleme sınırsızdır.
 *  - Etkinlik, uygulama bağlamıyla (applicationContext) başlatılır ve hatalar logcat "UmitCar" etiketine yazılır.
 *  - Arayüz (WebView/video kökü) hazır olunca CarMainActivity.attachToProjectionHost ile bu pencereye taşınır.
 */
class UmitProjectionActivity : CarActivity() {
    private lateinit var host: FrameLayout
    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var ticks = 0
    private var launches = 0
    @Volatile private var projectionDestroyed = false
    @Volatile private var attached = false

    private val attachRun = object : Runnable {
        override fun run() {
            if (projectionDestroyed || attached) return
            try {
                val main = CarMainActivity.current
                if (main != null && !main.isFinishing) {
                    if (main.attachToProjectionHost(host)) {
                        attached = true
                        Log.i(TAG, "Arayüz araç penceresine bağlandı (tik=$ticks)")
                        return
                    }
                    setStatus("ÜmitTV arayüzü hazırlanıyor…")
                } else {
                    if (ticks > 0 && ticks % 24 == 0) launchPhone()          // 6 sn'de bir yeniden dene
                    if (ticks == 24) {
                        showLaunchNotification()
                        setStatus("ÜmitTV telefonda açılamadı.\nTelefondaki ÜmitTV bildirimine dokunun\nya da telefonda ÜmitTV'yi bir kez açın.\n\n(Yeniden denemek için dokunun)")
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Projection bağlama hatası", t)
                setStatus("Hata: ${t.javaClass.simpleName}\n${t.message ?: ""}\n\n(Yeniden denemek için dokunun)")
            }
            ticks++
            handler.postDelayed(this, if (ticks < 240) 250L else 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Projection penceresi bazı araç ünitelerinde varsayılan olarak uygulama sütununa
        // yerleştiriliyor. Tam ekran isteğini pencere seviyesinde bildir; sadece WebView'i
        // büyütmek sağdaki sistem panelini kapatmaz.
        requestImmersiveCarWindow()
        setIgnoreConfigChanges(-1)
        runCatching { carUiController.statusBarController.hideAppHeader() }
        runCatching { carUiController.menuController.hideMenuButton() }

        host = FrameLayout(this)
        host.setBackgroundColor(Color.BLACK)
        host.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        status = TextView(this)
        status.setTextColor(Color.WHITE)
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        status.gravity = Gravity.CENTER
        status.text = "ÜmitTV başlatılıyor…"
        host.addView(status, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ))
        // Araç ekranına dokununca yeniden dene (siyah/boş kalırsa elle tetiklemek için)
        host.setOnClickListener {
            if (!attached) {
                ticks = 1
                launchPhone()
            }
        }
        setContentView(host)

        // Ana uygulama etkinliği WebView, JS köprüleri ve oynatıcı katmanlarını kurar.
        launchPhone()
        handler.postDelayed(attachRun, 250L)
    }

    private fun setStatus(msg: String) {
        if (attached || projectionDestroyed) return
        runCatching { status.text = msg }
    }

    private fun launchPhone() {
        launches++
        try {
            val app = applicationContext
            val i = Intent(app, CarMainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            app.startActivity(i)
            Log.i(TAG, "CarMainActivity telefon ekranında başlatıldı (deneme $launches); API=${Build.VERSION.SDK_INT}")
        } catch (t: Throwable) {
            Log.e(TAG, "CarMainActivity başlatılamadı (deneme $launches); API=${Build.VERSION.SDK_INT}", t)
            setStatus("ÜmitTV başlatılamadı: ${t.javaClass.simpleName}\n\n(Yeniden denemek için dokunun)")
        }
    }

    /** Arka plandan etkinlik başlatma engellenirse: telefonda dokununca CarMainActivity'yi açan tam ekran niyetli bildirim. */
    private fun showLaunchNotification() {
        runCatching {
            val app = applicationContext
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(NotificationChannel("umitcar", "Araç ekranı", NotificationManager.IMPORTANCE_HIGH))
            }
            val i = Intent(app, CarMainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
            val pi = PendingIntent.getActivity(app, 0, i, flags)
            @Suppress("DEPRECATION")
            val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(app, "umitcar") else Notification.Builder(app)
            b.setSmallIcon(R.drawable.car_attr)
                .setContentTitle("ÜmitTV")
                .setContentText("Araç ekranında açmak için dokunun")
                .setContentIntent(pi)
                .setFullScreenIntent(pi, true)
                .setAutoCancel(true)
            nm.notify(CarMirror.NOTIF_ID, b.build())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) requestImmersiveCarWindow()
    }

    @Suppress("DEPRECATION")
    private fun requestImmersiveCarWindow() {
        runCatching {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
            window.decorView.systemUiVisibility =
                android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }.onFailure { Log.w(TAG, "Tam ekran isteği uygulanamadı", it) }
    }

    override fun onDestroy() {
        projectionDestroyed = true
        handler.removeCallbacks(attachRun)
        runCatching { CarMainActivity.current?.detachProjectionHost() }
        super.onDestroy()
    }

    private companion object {
        const val TAG = "UmitCar"
    }
}
