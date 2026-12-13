package com.umitm0d.tvizle

import android.app.NotificationManager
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
    }

    private var presentation: CarPresentation? = null

    /** Kendi isteğimizle kapatırken (yeniden oluşturma / onDestroy) true: dismiss dinleyicisi geri açmaya çalışmasın. */
    private var detaching = false
    private val uiHandler = Handler(Looper.getMainLooper())
    private val reattachRun = Runnable { reattachIfNeeded() }
    private var reattachCount = 0
    private var reattachWindowStart = 0L

    /** Video oynatıcı projection ekranı; navigasyon paneli devre dışı. */
    private val navHolder by lazy { FrameLayout(this) }
    private var navView: CarNavView? = null
    private var surfaceOn = true

    /** Telefon ekranı kapansa / başka uygulama öne gelse de yayın araç ekranında sürsün. */
    override val carHosted: Boolean get() = true

    override fun onCreate(b: Bundle?) {
        // CarMirror dokunma ve yaşam döngüsü kontrolleri bunu kullanır.
        current = this
        try {
            super.onCreate(b)
        } catch (t: Throwable) {
            if (current === this) current = null
            CarLog.w(applicationContext, "CarMainActivity onCreate başarısız", t)
            runCatching { CrashReporter.event(applicationContext, "car_oncreate_failed", t.toString() + " | " + (t.stackTrace.take(6).joinToString(" < "))) }
            finish()
            throw t
        }
        // Telefon ekranı açık tutulmasın: arayüz araç ekranında; telefon kilitli kalabilsin.
        runCatching { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        runCatching { getSystemService(NotificationManager::class.java)?.cancel(CarMirror.NOTIF_ID) }
        CarMirror.loadSplit(applicationContext)
        // ÜmitTV Android Auto sürümü yalnızca video oynatıcıdır; eski bölünmüş navigasyon tercihini sıfırla.
        CarMirror.setSplitMode(applicationContext, false)
        CarMirror.display?.let { if (it.isValid) attachToDisplay(it) }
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
                if (!isFinishing && !isDestroyed && presentation != null) runCatching { moveTaskToBack(true) }
            }, 500L)
            NativeVideo.refreshAllVolumes()
            CarLog.w(applicationContext, "Arayüz Presentation'a taşındı; display=${d.displayId}")
        } catch (t: Throwable) {
            CarLog.w(applicationContext, "Presentation açılamadı; display=${d.displayId}", t)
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
        r.visibility = android.view.View.VISIBLE
        r.requestLayout()
        CarKeepAliveService.start(applicationContext)
        // Etkinlik telefonda görünür kalmasın (kök araç penceresine taşındı); telefon kilit/önceki ekranına dönsün.
        uiHandler.postDelayed({
            if (!isFinishing && !isDestroyed) runCatching { moveTaskToBack(true) }
        }, 500L)
        NativeVideo.refreshAllVolumes()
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
    override fun extraHeadScript(): String = CAR_JS.replace("__CARW__", carCssWidth().toString())

    override fun onDestroy() {
        detaching = true
        uiHandler.removeCallbacks(reattachRun)
        CarKeepAliveService.stop(applicationContext)
        runCatching { presentation?.dismiss() }
        presentation = null
        runCatching { navView?.release() }
        navView = null
        if (current === this) current = null
        NativeVideo.refreshAllVolumes()
        super.onDestroy()
    }

    /** Araç arayüzünün hedef CSS genişliği (SharedPreferences "umit_car"/"carw", 960..2560; varsayılan 1280). */
    private fun carCssWidth(): Int =
        getSharedPreferences("umit_car", MODE_PRIVATE).getInt("carw", 1280).coerceIn(960, 2560)

    private val CAR_JS = """
(function(){try{
var d=document,w=window;w.__umitCar=true;
function def(o,k,v){try{Object.defineProperty(o,k,{get:function(){return v},configurable:true});}catch(e){}}
try{d.hasFocus=function(){return true;};}catch(e){}
def(d,'hidden',false);def(d,'visibilityState','visible');
d.addEventListener('DOMContentLoaded',function(){try{d.documentElement.classList.add('umit-car');}catch(e){}});
/* 28.1: Araçta arayüz telefonun yoğunluğuyla (~555 CSS px) çiziliyordu → sıkışık görünüm. Sayfa her zaman en az CAR_W CSS px genişliğinde kurulur,
   WebView bunu araç penceresine sığacak şekilde küçültür (tam ekran, TV düzeni). */
var CAR_W=__CARW__;
function vp(){try{var h=d.head||d.documentElement;if(!h)return;var m=d.querySelector('meta[name=viewport]');
 var c='width='+CAR_W+',initial-scale=1,minimum-scale=0.1,maximum-scale=1,user-scalable=no';
 if(!m){m=d.createElement('meta');m.name='viewport';h.appendChild(m);}
 if(m.getAttribute('content')!==c)m.setAttribute('content',c);}catch(e){}}
vp();
try{new MutationObserver(vp).observe(d.documentElement,{childList:true,subtree:true,attributes:true,attributeFilter:['content']});}catch(e){}
d.addEventListener('DOMContentLoaded',function(){vp();try{var st=d.createElement('style');
 st.textContent='html.umit-car *,html.umit-car *::before,html.umit-car *::after{animation:none!important;transition:none!important;backdrop-filter:none!important;-webkit-backdrop-filter:none!important;filter:none!important;text-shadow:none!important;box-shadow:none!important;scroll-behavior:auto!important}'+
 'html.umit-car,html.umit-car body,html.umit-car #app{width:100%!important;height:100%!important;margin:0!important;overflow:hidden!important;background:#000!important;background-image:none!important}'+
 /* Android Auto iki panel: kategori şeridi üstte, kanal listesi altta solda; oynatıcı sağda. */
 'html.umit-car #body{display:flex!important;flex-direction:row!important;align-items:stretch!important;gap:0!important;padding:0!important;box-sizing:border-box!important;min-width:0!important;min-height:0!important;height:100%!important;overflow:hidden!important;background:#000!important}'+
 'html.umit-car #sidebar{display:none!important;width:0!important;min-width:0!important;flex:0 0 0!important;padding:0!important;border:0!important;margin:0!important;overflow:hidden!important}'+
 'html.umit-car #chpanel,html.umit-car #chpanel.open{position:static!important;inset:auto!important;transform:none!important;display:flex!important;flex:0 0 clamp(290px,32vw,430px)!important;width:clamp(290px,32vw,430px)!important;min-width:260px!important;max-width:42vw!important;height:100%!important;max-height:100%!important;min-height:0!important;flex-direction:column!important;overflow:hidden!important;border:0!important;border-right:1px solid rgba(255,255,255,.14)!important;border-radius:0!important;box-shadow:none!important;background:#101014!important;z-index:2!important}'+
 'html.umit-car #chpanel-search{flex:0 0 auto!important;padding:6px 8px!important;min-height:0!important}'+
 'html.umit-car #mob-cats{display:flex!important;flex:0 0 auto!important;width:100%!important;max-width:100%!important;box-sizing:border-box!important;gap:7px!important;padding:8px 9px!important;overflow-x:auto!important;overflow-y:hidden!important;white-space:nowrap!important;border-bottom:1px solid rgba(255,255,255,.14)!important}'+
 'html.umit-car #mob-cats .catbtn,html.umit-car #mob-cats .mcatbtn{flex:0 0 auto!important;min-width:76px!important;min-height:48px!important;padding:7px 10px!important;font-size:13px!important;border-radius:9px!important}'+
 'html.umit-car #chpanel-toolbar{flex:0 0 auto!important;max-height:48px!important;overflow-x:auto!important;overflow-y:hidden!important;white-space:nowrap!important}'+
 'html.umit-car #chFlipWrap{flex:1 1 0!important;min-height:0!important;overflow:hidden!important}'+
 'html.umit-car #chlist{height:100%!important;min-height:0!important;overflow-y:auto!important;grid-template-columns:repeat(auto-fill,minmax(112px,1fr))!important;gap:8px!important;padding:9px!important;align-content:start!important}'+
 'html.umit-car #main{display:flex!important;position:relative!important;flex:1 1 0!important;width:auto!important;min-width:0!important;max-width:none!important;height:100%!important;min-height:0!important;overflow:hidden!important;background:#000!important;border:0!important;border-radius:0!important;box-shadow:none!important}'+
 'html.umit-car #pw{position:relative!important;flex:1 1 auto!important;width:100%!important;height:100%!important;min-width:0!important;min-height:0!important;aspect-ratio:auto!important;border:0!important;border-radius:0!important;box-shadow:none!important;background:#000!important}'+
 'html.umit-car #vid,html.umit-car #pw video,html.umit-car .vjs-tech{width:100%!important;height:100%!important;max-width:100%!important;max-height:100%!important;object-fit:contain!important}'+
 'html.umit-car #mbtn{display:none!important}'+
 '@media(max-width:700px){html.umit-car #chpanel,html.umit-car #chpanel.open{flex-basis:42vw!important;width:42vw!important;min-width:230px!important}html.umit-car #chlist{grid-template-columns:repeat(auto-fill,minmax(96px,1fr))!important}}';
 (d.head||d.documentElement).appendChild(st);}catch(e){}});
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
