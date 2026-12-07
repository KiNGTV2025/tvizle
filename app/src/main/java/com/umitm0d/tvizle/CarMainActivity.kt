package com.umitm0d.tvizle

import android.app.NotificationManager
import android.graphics.Color
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Android Auto'da ÜmitTV arayüzünün sahibi. Etkinlik telefonun normal ekranında açılır (Android 11, sanal ekrana
 * etkinlik başlatmayı reddediyor); MainActivity'nin arayüz kökü (WebView + video) araç ekranındaki sanal ekranda
 * bir [CarPresentation] penceresine taşınır. Araç dokunuşları [dispatchCarTouch] ile o pencereye iletilir.
 */
class CarMainActivity : MainActivity() {
    companion object {
        @Volatile
        var current: CarMainActivity? = null
    }

    private var presentation: CarPresentation? = null

    /** Telefon ekranı kapansa / başka uygulama öne gelse de yayın araç ekranında sürsün. */
    override val carHosted: Boolean get() = true

    override fun onCreate(b: Bundle?) {
        // CarMirror dokunma ve yaşam döngüsü kontrolleri bunu kullanır.
        current = this
        try {
            super.onCreate(b)
        } catch (t: Throwable) {
            if (current === this) current = null
            android.util.Log.e("UmitCar", "CarMainActivity onCreate başarısız", t)
            finish()
            throw t
        }
        runCatching { getSystemService(NotificationManager::class.java)?.cancel(CarMirror.NOTIF_ID) }
        CarMirror.display?.let { if (it.isValid) attachToDisplay(it) }
    }

    /** Arayüz kökünü verilen sanal ekrandaki Presentation penceresine taşır. Ana iş parçacığında çağrılır. */
    fun attachToDisplay(d: Display) {
        if (isFinishing || isDestroyed) return
        val r = carRoot() ?: return
        val old = presentation
        if (old != null && old.isShowing && old.display.displayId == d.displayId) return
        runCatching { old?.dismiss() }
        (r.parent as? ViewGroup)?.removeView(r)
        try {
            val p = CarPresentation(this, d, r)
            p.setOnDismissListener { if (presentation === p) presentation = null }
            p.show()
            presentation = p
            showPhonePlaceholder()
            android.util.Log.i("UmitCar", "Arayüz Presentation'a taşındı; display=${d.displayId}")
        } catch (t: Throwable) {
            android.util.Log.e("UmitCar", "Presentation açılamadı; display=${d.displayId}", t)
            presentation = null
            (r.parent as? ViewGroup)?.removeView(r)
            runCatching { setContentView(r) }
        }
    }

    private fun showPhonePlaceholder() {
        val tv = TextView(this).apply {
            text = "ÜmitTV araç ekranında çalışıyor"
            setTextColor(Color.GRAY)
            textSize = 16f
            gravity = Gravity.CENTER
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })
    }

    /** Araç ekranındaki dokunuşu Presentation penceresine iletir. */
    fun dispatchCarTouch(e: MotionEvent): Boolean = presentation?.dispatchTouchEvent(e) ?: false

    override fun onDestroy() {
        runCatching { presentation?.dismiss() }
        presentation = null
        if (current === this) current = null
        super.onDestroy()
    }
}
