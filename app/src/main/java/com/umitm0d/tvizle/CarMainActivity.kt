package com.umitm0d.tvizle

import android.app.NotificationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager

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
        // Telefon ekranı açık tutulmasın: arayüz araç ekranında; telefon kilitli kalabilsin.
        runCatching { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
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
            p.applyArea(CarMirror.visible)
            CarKeepAliveService.start(applicationContext)
            // Etkinlik telefonda görünür kalmasın: saydam tema + arka plana al (telefon kilidi/önceki ekran geri gelir).
            Handler(Looper.getMainLooper()).postDelayed({
                if (!isFinishing && !isDestroyed && presentation != null) runCatching { moveTaskToBack(true) }
            }, 500L)
            android.util.Log.i("UmitCar", "Arayüz Presentation'a taşındı; display=${d.displayId}")
        } catch (t: Throwable) {
            android.util.Log.e("UmitCar", "Presentation açılamadı; display=${d.displayId}", t)
            presentation = null
            (r.parent as? ViewGroup)?.removeView(r)
            runCatching { setContentView(r) }
        }
    }

    /** Araç hostu görünür alanı değiştirdi (ör. navigasyonla bölünmüş ekran): pencereyi o alana sığdır. */
    fun applyVisibleArea(r: android.graphics.Rect?) { presentation?.applyArea(r) }

    /** Araç yüzeyi gizlenince (başka uygulama öne geçti) medya kartına canlı kare gönder; görününce kes. */
    fun onCarSurfaceVisible(visible: Boolean) = setCarArt(!visible)

    /** Araç ekranındaki dokunuşu Presentation penceresine iletir. */
    fun dispatchCarTouch(e: MotionEvent): Boolean = presentation?.dispatchTouchEvent(e) ?: false

    /** Araçta sayfanın başına eklenir: odak/görünürlük yanlış algılanmasın, dokunuştan sonra odak/hover temizlensin ki
     *  oynatıcı kontrolleri (üst menü, alt çubuk) kendi zamanlayıcısıyla gizlenebilsin. */
    override fun extraHeadScript(): String = CAR_JS

    override fun onDestroy() {
        CarKeepAliveService.stop(applicationContext)
        runCatching { presentation?.dismiss() }
        presentation = null
        if (current === this) current = null
        super.onDestroy()
    }

    private val CAR_JS = """
(function(){try{
var d=document,w=window;w.__umitCar=true;
function def(o,k,v){try{Object.defineProperty(o,k,{get:function(){return v},configurable:true});}catch(e){}}
try{d.hasFocus=function(){return true;};}catch(e){}
def(d,'hidden',false);def(d,'visibilityState','visible');
d.addEventListener('DOMContentLoaded',function(){try{d.documentElement.classList.add('umit-car');}catch(e){}});
var t=null;
function settle(){clearTimeout(t);t=setTimeout(function(){
 try{var a=d.activeElement;var tg=a&&a.tagName;if(a&&a!==d.body&&tg!=='INPUT'&&tg!=='TEXTAREA'&&a.blur)a.blur();}catch(e){}
 try{var b=d.body||d.documentElement;if(b){['mouseout','mouseleave','pointerout','pointerleave'].forEach(function(n){
  b.dispatchEvent(new MouseEvent(n,{bubbles:n.indexOf('out')>0,cancelable:true}));});}}catch(e){}
},1200);}
['touchend','pointerup','click'].forEach(function(n){d.addEventListener(n,settle,true);});
}catch(e){}})();
"""
}
