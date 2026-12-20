package com.umitm0d.tvizle

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.ImageReader
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer

   
                                                                                                            
                                                                                                               
                                                                                             
                                                                      
   
class CarMirror(private val ctx: CarContext) : SurfaceCallback {
    companion object {
        private const val TAG = "UmitCar"
        const val NOTIF_ID = 7101
        private const val CHANNEL_ID = "umitcar"

                                                                                                      
        @Volatile var display: Display? = null
                                                                                                         
        @Volatile var dpi: Int = 0
                                                                                                                  
        @Volatile var visible: Rect? = null
                                                                                                                           
        @Volatile var split: Boolean = false

        fun loadSplit(c: Context) {
            split = c.getSharedPreferences("umit_car", Context.MODE_PRIVATE).getBoolean("split", false)
        }

        fun setSplitMode(c: Context, on: Boolean) {
            split = on
            c.getSharedPreferences("umit_car", Context.MODE_PRIVATE).edit().putBoolean("split", on).apply()
            CarMainActivity.current?.applySplit(on)
        }
    }

    private val h = Handler(Looper.getMainLooper())
    private var lastVis: Rect? = null
    private var lastStable: Rect? = null
                                                                                                                     
    private fun diag() {
        val m = "yüzey ${w}x$hgt dpi=$dpi | görünür=${lastVis?.toShortString() ?: "-"} | kararlı=${lastStable?.toShortString() ?: "-"}"
        Log.i(TAG, "TANI $m")
    }
    private var vd: VirtualDisplay? = null
    private var w = 0
    private var hgt = 0
    private var cx = 0f
    private var cy = 0f
    private var dragging = false
    private var downTime = 0L
    private val upRun = Runnable { endDrag() }
    private var hostAttempts = 0
    private var launchedAt = 0L
    private var fullW = 0
    private var fullH = 0
    private var fullDpi = 0
                                                                                                                         
    private var dummy: ImageReader? = null

    private val hostRun = Runnable { ensureHost() }
    private val launchCheckRun = Runnable { onLaunchTimeout() }

                                                                                                                  
    private fun ensureHost() {
        val d = vd?.display
        if (d == null || !d.isValid) {
            if (hostAttempts++ < 8) h.postDelayed(hostRun, 350L)
            else Log.e(TAG, "sanal ekran hazır olmadı")
            return
        }
        display = d
        val act = CarMainActivity.current
        if (act != null && !act.isFinishing) {
            act.attachToDisplay(d)
            return
        }
        launchPhoneActivity()
    }

    private fun launchPhoneActivity() {
        val now = SystemClock.uptimeMillis()
        if (now - launchedAt < 4000L) return                               
        launchedAt = now
        val app = ctx.applicationContext
        if (Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.canDrawOverlays(app)) {
                                                                                                        
            runCatching { CarToast.makeText(ctx, "Telefonda ÜmitTV bildirimine dokunun (bir kez: Diğer uygulamaların üzerinde göster iznini verin)", CarToast.LENGTH_LONG).show() }
            showLaunchNotification()
        }
        val i = Intent(app, CarMainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
        try {
                                                                                                           
            app.startActivity(i)
            Log.i(TAG, "CarMainActivity telefon ekranında başlatıldı; API=${Build.VERSION.SDK_INT}")
        } catch (t: Throwable) {
            CarLog.w(ctx, "CarMainActivity başlatılamadı; API=${Build.VERSION.SDK_INT}", t)
        }
                                                                                                                 
        h.removeCallbacks(launchCheckRun)
        h.postDelayed(launchCheckRun, 8000L)                                                   
    }

    private fun onLaunchTimeout() {
        val act = CarMainActivity.current
        if (act != null && !act.isFinishing) {
            vd?.display?.takeIf { it.isValid }?.let { act.attachToDisplay(it) }
            return
        }
        CarLog.w(ctx, "CarMainActivity zamanında açılmadı")
        Log.w(TAG, "CarMainActivity 3 sn içinde açılmadı (arka plan başlatma engeli olabilir); bildirim yedeği gösteriliyor")
        runCatching { CarToast.makeText(ctx, "Telefondaki ÜmitTV bildirimine dokunun", CarToast.LENGTH_LONG).show() }
        showLaunchNotification()
    }

                                                                                                                       
    private fun showLaunchNotification() {
        runCatching {
            val app = ctx.applicationContext
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Araç ekranı", NotificationManager.IMPORTANCE_HIGH))
            }
            val i = Intent(app, CarMainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
            val pi = PendingIntent.getActivity(app, 0, i, flags)
            @Suppress("DEPRECATION")
            val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(app, CHANNEL_ID) else Notification.Builder(app)
            b.setSmallIcon(R.drawable.car_attr)
                .setContentTitle("ÜmitTV")
                .setContentText("Araç ekranında açmak için dokunun")
                .setContentIntent(pi)
                .setFullScreenIntent(pi, true)
                .setAutoCancel(true)
            nm.notify(NOTIF_ID, b.build())
        }
    }

    override fun onSurfaceAvailable(c: SurfaceContainer) {
        CarLog.w(ctx, "yüzey hazır: ${c.width}x${c.height} dpi=${c.dpi} surface=${c.surface != null}")
        val surface = c.surface ?: return
        w = c.width; hgt = c.height
        cx = w / 2f; cy = hgt / 2f
        try {
            val cur = vd
            if (cur == null) {
                dpi = c.dpi                                                                         
                val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
                val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
                vd = dm.createVirtualDisplay("UmitTV-Car", c.width, c.height, c.dpi, surface, flags)
                    ?: throw IllegalStateException("VirtualDisplay oluşturulamadı")
            } else {
                cur.surface = surface
                cur.resize(c.width, c.height, c.dpi)
                closeDummy()
            }
            fullW = c.width; fullH = c.height; fullDpi = c.dpi
            hostAttempts = 0
            h.removeCallbacks(hostRun)
                                                                                                               
            h.post(hostRun)
                                                                                                                               
            h.postDelayed(hostRun, 600L)
            CarMainActivity.current?.let { a ->
                a.applyVisibleArea(visible)
                a.onCarSurfaceVisible(true)
            }
        } catch (t: Throwable) {
            CarLog.w(ctx, "sanal ekran açılamadı", t)
        }
    }

    override fun onSurfaceDestroyed(c: SurfaceContainer) {
        endDrag()
        h.removeCallbacks(hostRun)
                                                                                                                    
                                                                                                     
        try {
            val d = vd
            if (d != null && fullW > 0) {
                closeDummy()
                val ir = ImageReader.newInstance(480, 270, PixelFormat.RGBA_8888, 2)
                ir.setOnImageAvailableListener({ r -> try { r.acquireLatestImage()?.close() } catch (_: Throwable) {} }, h)
                dummy = ir
                d.surface = ir.surface
                d.resize(480, 270, (fullDpi * 480f / fullW).toInt().coerceAtLeast(60))
                CarMainActivity.current?.let { a ->
                    a.applyVisibleArea(null)
                    a.onCarSurfaceVisible(false)
                }
            } else d?.surface = null
        } catch (_: Throwable) { try { vd?.surface = null } catch (_: Throwable) {} }
    }

    private fun closeDummy() {
        try { dummy?.close() } catch (_: Throwable) {}
        dummy = null
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
                                                                                              
                                                                                             
                                                                                              
                                                                                          
                                                                                            
        lastVis = Rect(visibleArea)
        visible = null
        Log.i(TAG, "host görünür alanı: $visibleArea; ÜmitTV tam yüzeye genişletildi (${w}x$hgt)")
        CarMainActivity.current?.applyVisibleArea(null)
    }
    override fun onStableAreaChanged(stableArea: Rect) { lastStable = Rect(stableArea);  }
    private val diagRun = Runnable { diag() }

                                   

    private fun inject(action: Int, x: Float, y: Float) {
        val a = CarMainActivity.current ?: return
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downTime = now
                                                                                         
        val ox = visible?.left ?: 0
        val oy = visible?.top ?: 0
        val e = MotionEvent.obtain(downTime, now, action, x - ox, y - oy, 0)
        e.source = InputDevice.SOURCE_TOUCHSCREEN
        try { a.dispatchCarTouch(e) } finally { e.recycle() }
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

                                                                                                                               
                                                                                                                            
                                                                                                                   
                                                                                                           
    private var gestureLegacy = false
    private val gestureEnd = Runnable { gestureLegacy = false; endDrag() }

    private fun fmt(v: Float): String = java.lang.String.format(java.util.Locale.US, "%.5f", v)

    override fun onScroll(distanceX: Float, distanceY: Float) {
        h.removeCallbacks(gestureEnd)
        h.postDelayed(gestureEnd, 260)
        val act = CarMainActivity.current
        if (gestureLegacy || act == null || w <= 0 || hgt <= 0) { legacyScroll(distanceX, distanceY); return }
        val js = "(window.__umitCarScroll&&window.__umitCarScroll(" + fmt(cx / w) + "," + fmt(cy / hgt) + "," +
            fmt(distanceX / w) + "," + fmt(distanceY / hgt) + "))||0"
        try {
            act.runWebJs(js) { r -> if (r?.trim() != "1") gestureLegacy = true }
        } catch (_: Throwable) { gestureLegacy = true }
    }

    private fun legacyScroll(distanceX: Float, distanceY: Float) {
        if (!dragging) { dragging = true; inject(MotionEvent.ACTION_DOWN, cx, cy) }
        cx = (cx - distanceX).coerceIn(0f, (w - 1).toFloat())
        cy = (cy - distanceY).coerceIn(0f, (hgt - 1).toFloat())
        inject(MotionEvent.ACTION_MOVE, cx, cy)
        h.removeCallbacks(upRun)
        h.postDelayed(upRun, 260)
    }

                                                                                                                                              
                                                                      
    override fun onFling(velocityX: Float, velocityY: Float) {
        val act = CarMainActivity.current
        if (act != null && w > 0 && hgt > 0) {
            val js = "(window.__umitCarFling&&window.__umitCarFling(" + fmt(velocityX / w) + "," + fmt(velocityY / hgt) + "))||0"
            try {
                act.runWebJs(js) { r -> if (r?.trim() != "1") legacyFling(velocityX, velocityY) }
                return
            } catch (_: Throwable) {                                  }
        }
        legacyFling(velocityX, velocityY)
    }

    private fun legacyFling(velocityX: Float, velocityY: Float) {
        endDrag()
        val dx = (velocityX * 0.18f).coerceIn(-w * 0.6f, w * 0.6f)
        val dy = (velocityY * 0.18f).coerceIn(-hgt * 0.6f, hgt * 0.6f)
        if (kotlin.math.abs(dx) < 4f && kotlin.math.abs(dy) < 4f) return
        val sx = cx; val sy = cy
        val steps = 8
        inject(MotionEvent.ACTION_DOWN, sx, sy)
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            h.postDelayed({
                inject(MotionEvent.ACTION_MOVE, (sx + dx * t).coerceIn(0f, (w - 1).toFloat()), (sy + dy * t).coerceIn(0f, (hgt - 1).toFloat()))
            }, 16L * i)
        }
        h.postDelayed({ inject(MotionEvent.ACTION_UP, (sx + dx).coerceIn(0f, (w - 1).toFloat()), (sy + dy).coerceIn(0f, (hgt - 1).toFloat())) }, 16L * (steps + 1))
    }

    fun release() {
        h.removeCallbacks(gestureEnd)
        endDrag()
        h.removeCallbacks(hostRun)
        h.removeCallbacks(launchCheckRun)
                                                                                                        
        CarMainActivity.current?.finish()
        try { vd?.release() } catch (_: Throwable) {}
        vd = null
        closeDummy()
        CarMainActivity.current?.onCarSurfaceVisible(true)
        display = null
        dpi = 0
        visible = null
        runCatching {
            (ctx.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIF_ID)
        }
    }
}
