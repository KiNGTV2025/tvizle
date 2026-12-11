package com.umitm0d.tvizle

import android.Manifest
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Android Auto'da ÜmitTV arayüzünün sahibi. Etkinlik telefonun normal ekranında açılır (Android 11, sanal ekrana
 * etkinlik başlatmayı reddediyor); MainActivity'nin arayüz kökü (WebView + video) araç ekranındaki sanal ekranda
 * bir [CarPresentation] penceresine taşınır. Araç dokunuşları [dispatchCarTouch] ile o pencereye iletilir.
 */
class CarMainActivity : MainActivity() {
    companion object {
        @Volatile
        var current: CarMainActivity? = null
        private const val REQ_NAV_LOC = 7301
    }

    private var presentation: CarPresentation? = null

    /** Kendi isteğimizle kapatırken (yeniden oluşturma / onDestroy) true: dismiss dinleyicisi geri açmaya çalışmasın. */
    private var detaching = false
    private val uiHandler = Handler(Looper.getMainLooper())
    private val reattachRun = Runnable { reattachIfNeeded() }
    private var reattachCount = 0
    private var reattachWindowStart = 0L

    /** 21.9: bölünmüş modun sağ paneli (yerleşik navigasyon). İlk açılışta tembel oluşturulur. */
    private val navHolder by lazy { FrameLayout(this) }
    private var navView: CarNavView? = null
    private var surfaceOn = true
    private var waitingPerm = false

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
        CarMirror.loadSplit(applicationContext)
        askLocationOnce()
        CarMirror.display?.let { if (it.isValid) attachToDisplay(it) }
    }

    /** Yerleşik navigasyon telefonun GPS'ini ve (sesli komut için) mikrofonunu kullanır: eksik izinler araç bağlanınca
     *  telefonda sorulur (her biri en çok 2 kez). */
    private fun askLocationOnce() {
        if (Build.VERSION.SDK_INT < 23) return
        val sp = getSharedPreferences("umit_car", MODE_PRIVATE)
        val need = ArrayList<String>()
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            sp.getInt("loc_asked", 0) < 2) { need.add(Manifest.permission.ACCESS_FINE_LOCATION); sp.edit().putInt("loc_asked", sp.getInt("loc_asked", 0) + 1).apply() }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED &&
            sp.getInt("mic_asked", 0) < 2) { need.add(Manifest.permission.RECORD_AUDIO); sp.edit().putInt("mic_asked", sp.getInt("mic_asked", 0) + 1).apply() }
        if (need.isEmpty()) return
        waitingPerm = true
        runCatching { requestPermissions(need.toTypedArray(), REQ_NAV_LOC) }
            .onFailure { waitingPerm = false }
        // Kullanıcı yanıtlamazsa telefon ekranında takılı kalmasın
        Handler(Looper.getMainLooper()).postDelayed({
            if (waitingPerm) {
                waitingPerm = false
                if (!isFinishing && !isDestroyed && presentation != null) runCatching { moveTaskToBack(true) }
            }
        }, 20000L)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code != REQ_NAV_LOC) return
        waitingPerm = false
        applySplit(CarMirror.split)   // izin verildiyse konum akışı başlar
        Handler(Looper.getMainLooper()).postDelayed({
            if (!isFinishing && !isDestroyed && presentation != null) runCatching { moveTaskToBack(true) }
        }, 500L)
    }

    /** Arayüz kökünü verilen sanal ekrandaki Presentation penceresine taşır. Ana iş parçacığında çağrılır. */
    fun attachToDisplay(d: Display) {
        if (isFinishing || isDestroyed) return
        val r = carRoot() ?: return
        val old = presentation
        if (old != null && old.isShowing && old.display.displayId == d.displayId) return
        detaching = true
        runCatching { old?.dismiss() }
        detaching = false
        (r.parent as? ViewGroup)?.removeView(r)
        (navHolder.parent as? ViewGroup)?.removeView(navHolder)
        try {
            val p = CarPresentation(this, d, r, navHolder, CarMirror.split)
            // Android, sanal ekranın boyutu/yoğunluğu değişince Presentation'ı KENDİ kapatır ("display metrics have changed").
            // Bu, yüzey her geri geldiğinde olur (resize) ve araçta siyah ekran bırakıyordu: pencereyi yeniden kur.
            p.setOnDismissListener {
                if (presentation === p) {
                    presentation = null
                    if (!detaching && !isFinishing && !isDestroyed) scheduleReattach()
                }
            }
            p.show()
            presentation = p
            p.applyArea(CarMirror.visible)
            applySplit(CarMirror.split)
            CarKeepAliveService.start(applicationContext)
            // Etkinlik telefonda görünür kalmasın: saydam tema + arka plana al (telefon kilidi/önceki ekran geri gelir).
            Handler(Looper.getMainLooper()).postDelayed({
                if (!isFinishing && !isDestroyed && presentation != null && !waitingPerm) runCatching { moveTaskToBack(true) }
            }, 500L)
            android.util.Log.i("UmitCar", "Arayüz Presentation'a taşındı; display=${d.displayId}")
        } catch (t: Throwable) {
            android.util.Log.e("UmitCar", "Presentation açılamadı; display=${d.displayId}", t)
            presentation = null
            (r.parent as? ViewGroup)?.removeView(r)
            runCatching { setContentView(r) }
        }
    }

    private fun scheduleReattach() {
        uiHandler.removeCallbacks(reattachRun)
        uiHandler.postDelayed(reattachRun, 120L)
    }

    private fun reattachIfNeeded() {
        if (isFinishing || isDestroyed || presentation != null) return
        val d = CarMirror.display?.takeIf { it.isValid } ?: return
        // Sonsuz döngü koruması: 3 sn içinde en çok 6 yeniden kurma
        val now = android.os.SystemClock.uptimeMillis()
        if (now - reattachWindowStart > 3000L) { reattachWindowStart = now; reattachCount = 0 }
        if (++reattachCount > 6) {
            android.util.Log.w("UmitCar", "Presentation çok sık kapandı; yeniden kurma durduruldu")
            return
        }
        android.util.Log.i("UmitCar", "Presentation sistem tarafından kapatıldı; yeniden kuruluyor; display=${d.displayId}")
        attachToDisplay(d)
    }

    /** Projection hostundan gelen gerçek araç penceresine mevcut WebView/video kökünü taşır. */
    fun attachToProjectionHost(host: FrameLayout): Boolean {
        if (isFinishing || isDestroyed) return false
        val r = carRoot() ?: return false
        detaching = true
        runCatching { presentation?.dismiss() }
        presentation = null
        detaching = false
        (r.parent as? ViewGroup)?.removeView(r)
        (navHolder.parent as? ViewGroup)?.removeView(navHolder)
        host.removeAllViews()
        host.addView(r, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        CarKeepAliveService.start(applicationContext)
        android.util.Log.i("UmitCar", "WebView/video kökü Projection Activity penceresine taşındı")
        return true
    }

    /** Projection hostu kapanınca kökü telefon etkinliğine geri bırak. */
    fun detachProjectionHost() {
        val r = carRoot() ?: return
        (r.parent as? ViewGroup)?.removeView(r)
        if (!isFinishing && !isDestroyed) {
            runCatching { setContentView(r) }
        }
    }

    /** Araç hostu görünür alanı değiştirdi (ör. navigasyonla bölünmüş ekran): pencereyi o alana sığdır. */
    fun applyVisibleArea(r: android.graphics.Rect?) { presentation?.applyArea(r) }

    /** Araç yüzeyi gizlenince (başka uygulama öne geçti) medya kartına canlı kare gönder; görününce kes. */
    fun onCarSurfaceVisible(visible: Boolean) {
        surfaceOn = visible
        navView?.setSurface(visible)
        setCarArt(!visible)
    }

    /** Bölünmüş mod: solda TV yayını, sağda yerleşik navigasyon (Çıkış / harita düğmesi araç ekranından değiştirir). */
    fun applySplit(on: Boolean) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (on && navView == null) {
                navView = CarNavView(this).also {
                    navHolder.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            }
            presentation?.setSplit(on)
            navView?.let { it.setSplit(on); it.setSurface(surfaceOn) }
        }
    }

    /** Asistan "… git" (geo:lat,lng) → doğrudan rota. */
    fun navGoTo(lat: Double, lng: Double, name: String) { runOnUiThread { navView?.goTo(lat, lng, name) } }

    /** Asistan "… git" (geo:0,0?q=metin) → metni arayıp ilk sonuca rota. */
    fun navSearch(q: String) { runOnUiThread { navView?.searchGo(q) } }

    /** Araç ekranındaki dokunuşu Presentation penceresine iletir. */
    fun dispatchCarTouch(e: MotionEvent): Boolean = presentation?.dispatchTouchEvent(e) ?: false

    /** Araçta sayfanın başına eklenir: odak/görünürlük yanlış algılanmasın, dokunuştan sonra odak/hover temizlensin ki
     *  oynatıcı kontrolleri (üst menü, alt çubuk) kendi zamanlayıcısıyla gizlenebilsin. */
    override fun extraHeadScript(): String = CAR_JS

    override fun onDestroy() {
        detaching = true
        uiHandler.removeCallbacks(reattachRun)
        CarKeepAliveService.stop(applicationContext)
        runCatching { presentation?.dismiss() }
        presentation = null
        runCatching { navView?.release() }
        navView = null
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
