package com.umitm0d.tvizle

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Build
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer

/**
 * Araç ekranının yüzeyine (Surface) bağlı bir VirtualDisplay oluşturur, ÜmitTV'nin CarMainActivity'sini
 * o sanal ekranda açar ve araç ekranındaki dokunuşları (tık / kaydırma) o etkinliğe aktarır.
 */
class CarMirror(private val ctx: CarContext, private val onStatus: (String?) -> Unit = {}) : SurfaceCallback {
    private val h = Handler(Looper.getMainLooper())
    private var vd: VirtualDisplay? = null
    private var w = 0
    private var hgt = 0
    private var cx = 0f
    private var cy = 0f
    private var dragging = false
    private var downTime = 0L
    private val upRun = Runnable { endDrag() }
    private var launchAttempts = 0
    private var launchPending = false
    private var released = false

    private fun setStatus(msg: String?) {
        if (released) return
        try { onStatus(msg) } catch (_: Throwable) {}
    }

    /** Etkinlik gerçekten sanal ekranda mı? (Başlatma isteği hata vermeden sessizce reddedilmiş olabilir.) */
    private fun launchedOk(display: android.view.Display): Boolean {
        val a = CarMainActivity.current ?: return false
        return !a.isFinishing && !a.isDestroyed && a.displayIdSafe() == display.displayId
    }

    private val launchRun = object : Runnable {
        override fun run() {
            launchPending = false
            if (released) return
            val display = vd?.display
            if (display == null || !display.isValid) {
                retryLaunch("sanal ekran henüz hazır değil")
                return
            }
            val cur = CarMainActivity.current
            if (cur != null && !cur.isFinishing && !cur.isDestroyed) {
                if (cur.displayIdSafe() == display.displayId) {
                    setStatus(null)
                    return                       // zaten doğru ekranda çalışıyor
                }
                // Eski oturumdan / yanlış ekranda kalmış etkinlik → kapat, yenisini sanal ekranda aç
                Log.w("UmitCar", "CarMainActivity yanlış ekranda (${cur.displayIdSafe()} != ${display.displayId}); yeniden başlatılıyor")
                try { cur.finish() } catch (_: Throwable) {}
            }
            try {
                val i = Intent(ctx, CarMainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                val opts = android.app.ActivityOptions.makeBasic()
                // setLaunchDisplayId Android 8.0 (API 26) ile geldi. Daha eski sürümlerde
                // metodu çağırma; uygulama normal ekran başlatma yoluna düşsün.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    opts.setLaunchDisplayId(display.displayId)
                    try {
                        // Önce uygulama bağlamıyla (CarContext'in sarmaladığı ana ekran bağlamı yerine)
                        ctx.applicationContext.startActivity(i, opts.toBundle())
                    } catch (se: SecurityException) {
                        Log.w("UmitCar", "applicationContext reddedildi: ${se.message}; CarContext ile deneniyor")
                        ctx.startActivity(i, opts.toBundle())
                    }
                } else {
                    ctx.startActivity(i)
                }
                Log.i("UmitCar", "CarMainActivity başlatma isteği gönderildi; API=${Build.VERSION.SDK_INT}, display=${display.displayId}")
                // startActivity hata atmasa bile sistem isteği sessizce reddedebilir → gerçekten açıldı mı kontrol et.
                h.removeCallbacks(verifyRun)
                h.postDelayed(verifyRun, 2000L)
            } catch (t: Throwable) {
                Log.e("UmitCar", "CarMainActivity başlatılamadı; API=${Build.VERSION.SDK_INT}", t)
                retryLaunch(t.javaClass.simpleName + ": " + (t.message ?: "başlatma hatası"))
            }
        }
    }

    private val verifyRun = Runnable {
        if (released) return@Runnable
        val display = vd?.display
        if (display != null && display.isValid && launchedOk(display)) {
            launchAttempts = 0
            setStatus(null)
            Log.i("UmitCar", "CarMainActivity sanal ekranda çalışıyor; display=${display.displayId}")
        } else {
            val cur = CarMainActivity.current
            retryLaunch("etkinlik sanal ekranda görünmedi (display=${display?.displayId}, etkinlik=${if (cur == null) "yok" else "var/ekran=" + cur.displayIdSafe()})")
        }
    }

    private fun retryLaunch(reason: String) {
        if (released || launchPending) return
        if (launchAttempts >= 8) {
            Log.e("UmitCar", "CarMainActivity başlatılamadı, vazgeçildi: $reason")
            setStatus("Araç ekranında açılamadı: $reason")
            return
        }
        launchAttempts++
        launchPending = true
        Log.w("UmitCar", "CarMainActivity başlatma denemesi $launchAttempts/8: $reason")
        if (launchAttempts >= 3) setStatus("Açılıyor… (deneme $launchAttempts/8) $reason")
        h.postDelayed(launchRun, 700L)
    }

    override fun onSurfaceAvailable(c: SurfaceContainer) {
        val surface = c.surface ?: return
        w = c.width; hgt = c.height
        cx = w / 2f; cy = hgt / 2f
        try {
            val cur = vd
            if (cur == null) {
                val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
                val base = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
                // Özel (private) sanal ekranda etkinlik başlatma bazı sürümlerde SecurityException veriyor;
                // önce PUBLIC dene, sistem reddederse eski özel yola dön.
                vd = try {
                    dm.createVirtualDisplay("UmitTV-Car", c.width, c.height, c.dpi, surface,
                        base or DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC)
                } catch (t: Throwable) {
                    Log.w("UmitCar", "PUBLIC sanal ekran reddedildi, özel ekrana dönülüyor", t)
                    null
                } ?: dm.createVirtualDisplay("UmitTV-Car", c.width, c.height, c.dpi, surface, base)
                    ?: throw IllegalStateException("VirtualDisplay oluşturulamadı")
                Log.i("UmitCar", "VirtualDisplay oluşturuldu; id=${vd?.display?.displayId}, flags=${vd?.display?.flags}")
            } else {
                cur.surface = surface
                cur.resize(c.width, c.height, c.dpi)
            }
            launchAttempts = 0
            h.removeCallbacks(launchRun)
            h.removeCallbacks(verifyRun)
            launchPending = false
            // Etkinlik kapanırsa (Çıkış/Geri/çökme) araç ekranı sessizce siyah kalmasın.
            CarMainActivity.onGone = {
                h.post {
                    if (!released && vd != null && CarMainActivity.current == null) {
                        Log.w("UmitCar", "CarMainActivity kapandı")
                        setStatus("ÜmitTV kapandı. Yeniden açmak için Çıkış'a basıp uygulamayı tekrar başlatın.")
                    }
                }
            }
            // Surface callback ile VirtualDisplay'nin gerçekten hazır olması arasında bazı
            // Android 11 cihazlarında kısa gecikme olabiliyor; başlatmayı ana kuyruğa al.
            h.post(launchRun)
        } catch (t: Throwable) {
            Log.e("UmitCar", "sanal ekran açılamadı", t)
            setStatus("Sanal ekran açılamadı: ${t.javaClass.simpleName}: ${t.message ?: ""}".take(160))
        }
    }


    override fun onSurfaceDestroyed(c: SurfaceContainer) {
        endDrag()
        h.removeCallbacks(launchRun)
        h.removeCallbacks(verifyRun)
        launchPending = false
        try { vd?.surface = null } catch (_: Throwable) {}
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {}
    override fun onStableAreaChanged(stableArea: Rect) {}

    // ───── Dokunuş aktarımı ─────

    private fun inject(action: Int, x: Float, y: Float) {
        val a = CarMainActivity.current ?: return
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downTime = now
        val e = MotionEvent.obtain(downTime, now, action, x, y, 0)
        e.source = InputDevice.SOURCE_TOUCHSCREEN
        try { a.dispatchTouchEvent(e) } finally { e.recycle() }
    }

    private fun endDrag() {
        h.removeCallbacks(upRun)
        if (dragging) { dragging = false; inject(MotionEvent.ACTION_UP, cx, cy) }
    }

    override fun onClick(x: Float, y: Float) {
        endDrag()
        cx = x; cy = y
        inject(MotionEvent.ACTION_DOWN, x, y)
        h.postDelayed({ inject(MotionEvent.ACTION_UP, x, y) }, 50)
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        if (!dragging) { dragging = true; inject(MotionEvent.ACTION_DOWN, cx, cy) }
        cx = (cx - distanceX).coerceIn(0f, (w - 1).toFloat())
        cy = (cy - distanceY).coerceIn(0f, (hgt - 1).toFloat())
        inject(MotionEvent.ACTION_MOVE, cx, cy)
        h.removeCallbacks(upRun)
        h.postDelayed(upRun, 180)
    }

    fun release() {
        released = true
        CarMainActivity.onGone = null
        endDrag()
        h.removeCallbacks(launchRun)
        h.removeCallbacks(verifyRun)
        launchPending = false
        try { vd?.release() } catch (_: Throwable) {}
        vd = null
        CarMainActivity.current?.finish()
    }
}
