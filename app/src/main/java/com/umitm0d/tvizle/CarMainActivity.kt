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

    /** Araç ekranındaki yerel kanal listesi sayfadaki kanalları bu yolla okur ve oynatır. */
    fun carJs(js: String, result: (String) -> Unit = {}) { runOnUiThread { evalPage(js, result) } }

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
 'html.umit-car #sidebar{display:flex!important;flex:0 0 68px!important;width:68px!important;min-width:68px!important;max-width:68px!important;height:100%!important;flex-direction:column!important;align-items:center!important;justify-content:flex-start!important;gap:9px!important;padding:12px 6px!important;margin:0!important;overflow-y:auto!important;overflow-x:hidden!important;background:#090a0e!important;border-right:1px solid rgba(255,255,255,.10)!important;z-index:5!important}'+
 'html.umit-car #body{gap:0!important}'+
 'html.umit-car:not(.mm-nonlive) #chpanel,html.umit-car:not(.mm-nonlive) #chpanel.open{position:static!important;inset:auto!important;transform:none!important;display:flex!important;flex:0 0 clamp(270px,25vw,330px)!important;width:clamp(270px,25vw,330px)!important;min-width:230px!important;max-width:30vw!important;height:100%!important;max-height:100%!important;min-height:0!important;flex-direction:column!important;overflow:hidden!important;border:0!important;border-right:1px solid rgba(255,255,255,.12)!important;border-radius:0!important;box-shadow:none!important;background:#101116!important;z-index:2!important}'+
 'html.umit-car #chpanel-search{flex:0 0 auto!important;padding:6px 8px!important;min-height:0!important}'+
 'html.umit-car #mob-cats{display:flex!important;flex:0 0 auto!important;width:100%!important;max-width:100%!important;box-sizing:border-box!important;gap:6px!important;padding:7px 8px!important;overflow-x:auto!important;overflow-y:hidden!important;white-space:nowrap!important;scrollbar-width:thin!important;border-bottom:1px solid rgba(255,255,255,.12)!important;overscroll-behavior-x:contain!important}'+
 'html.umit-car #mob-cats .catbtn,html.umit-car #mob-cats .mcatbtn{flex:0 0 auto!important;min-width:72px!important;min-height:44px!important;padding:6px 9px!important;font-size:12px!important;border-radius:8px!important}'+
 'html.umit-car #chpanel-toolbar{flex:0 0 auto!important;max-height:46px!important;overflow-x:auto!important;overflow-y:hidden!important;white-space:nowrap!important}'+
 'html.umit-car #chFlipWrap{flex:1 1 0!important;min-height:0!important;overflow:hidden!important}'+
 'html.umit-car #chlist{height:100%!important;min-height:0!important;overflow-y:auto!important;overflow-x:hidden!important;grid-template-columns:repeat(auto-fill,minmax(104px,1fr))!important;gap:7px!important;padding:8px!important;align-content:start!important;overscroll-behavior:contain!important;scrollbar-width:thin!important}'+
 'html.umit-car:not(.mm-nonlive) #main{display:flex!important;position:relative!important;flex:1 1 0!important;width:auto!important;min-width:0!important;max-width:none!important;height:100%!important;min-height:0!important;overflow:hidden!important;background:#000!important;border:0!important;border-radius:0!important;box-shadow:none!important}'+
 'html.umit-car:not(.mm-nonlive) #pw{position:relative!important;flex:1 1 auto!important;width:100%!important;height:100%!important;min-width:0!important;min-height:0!important;aspect-ratio:auto!important;border:0!important;border-radius:0!important;box-shadow:none!important;background:#000!important}'+
 'html.umit-car #vid,html.umit-car #pw video,html.umit-car .vjs-tech{width:100%!important;height:100%!important;max-width:100%!important;max-height:100%!important;object-fit:contain!important}'+
 'html.umit-car.mm-nonlive #chpanel,html.umit-car.mm-nonlive #main{display:none!important}'+
 'html.umit-car:not(.mm-nonlive) #vodview{display:none!important}'+
 'html.umit-car.mm-nonlive #vodview{display:flex!important;flex:1 1 0!important;width:0!important;min-width:0!important;max-width:none!important;height:100%!important;min-height:0!important;overflow:hidden!important;flex-direction:column!important;background:#0b0c10!important}'+
 'html.umit-car.mm-nonlive #vodcats{display:flex!important;flex:0 0 auto!important;width:100%!important;max-width:100%!important;min-height:48px!important;max-height:58px!important;flex-direction:row!important;gap:6px!important;overflow-x:auto!important;overflow-y:hidden!important;white-space:nowrap!important;padding:6px 10px!important;border-bottom:1px solid rgba(255,255,255,.12)!important;overscroll-behavior-x:contain!important;scrollbar-width:thin!important}'+
 'html.umit-car.mm-nonlive #vodcats-catlist{display:flex!important;flex:0 0 auto!important;flex-direction:row!important;gap:6px!important;width:max-content!important;min-width:max-content!important;overflow:visible!important}'+
 'html.umit-car.mm-nonlive #vodcats .vcatbtn{flex:0 0 auto!important;min-height:38px!important;padding:7px 12px!important;font-size:12px!important;border-radius:8px!important}'+
 'html.umit-car.mm-nonlive #vodgrid-wrap{flex:1 1 0!important;width:100%!important;min-width:0!important;height:0!important;min-height:0!important;overflow-y:auto!important;overflow-x:hidden!important;overscroll-behavior:contain!important;scrollbar-width:thin!important;padding-bottom:8px!important}'+
 'html.umit-car.mm-nonlive #vodgrid{display:grid!important;grid-template-columns:repeat(auto-fill,minmax(116px,1fr))!important;gap:10px!important;padding:14px!important;align-content:start!important}'+
 'html.umit-car.mm-nonlive #vodContinueRow{flex:0 0 auto!important;max-height:116px!important;overflow-x:auto!important;overflow-y:hidden!important}'+
 'html.umit-car #mbtn{display:none!important}'+
 'html.umit-car .car-nav-btn{width:54px!important;min-height:58px!important;flex:0 0 auto!important;display:flex!important;flex-direction:column!important;align-items:center!important;justify-content:center!important;gap:3px!important;padding:5px 2px!important;border:1px solid transparent!important;border-radius:11px!important;background:transparent!important;color:#aeb4c0!important;font:600 9px/1.1 Arial,sans-serif!important;cursor:pointer!important}'+
 'html.umit-car .car-nav-btn svg{width:23px!important;height:23px!important;display:block!important;fill:none!important;stroke:currentColor!important;stroke-width:2!important;stroke-linecap:round!important;stroke-linejoin:round!important}'+
 'html.umit-car .car-nav-btn.active{background:rgba(255,255,255,.12)!important;border-color:var(--acc,#d6ad55)!important;color:var(--acc2,var(--acc,#f0c45a))!important}'+
 'html.umit-car .car-nav-btn:focus{outline:2px solid var(--acc,#f0c45a)!important;outline-offset:1px!important;background:rgba(255,255,255,.15)!important}'+
 '@media(max-width:700px){html.umit-car #sidebar{flex-basis:58px!important;width:58px!important;min-width:58px!important;max-width:58px!important;padding-left:3px!important;padding-right:3px!important}html.umit-car #chpanel,html.umit-car #chpanel.open{flex-basis:27vw!important;width:27vw!important;min-width:205px!important}html.umit-car #chlist{grid-template-columns:repeat(auto-fill,minmax(88px,1fr))!important}html.umit-car.mm-nonlive #vodcats{min-height:46px!important}html.umit-car #vodgrid{grid-template-columns:repeat(auto-fill,minmax(96px,1fr))!important}}';
 (d.head||d.documentElement).appendChild(st);}catch(e){}});
function initCarRail(){try{
 var sb=d.getElementById('sidebar');if(!sb||sb.__umitRail)return;sb.__umitRail=1;
 var items=[
  {m:'live',label:'Canlı TV',path:'M3 4h18v13H3z M8 21h8 M12 17v4'},
  {m:'vod',label:'Filmler',path:'M4 4h16v16H4z M8 4v16 M16 4v16 M4 9h4 M16 9h4 M4 15h4 M16 15h4'},
  {m:'series',label:'Diziler',path:'M4 5h16v14H4z M8 2v3 M16 2v3 M4 9h16 M9 13l2 2 4-4'},
  {m:'new',label:'Yeni',path:'M12 2l2.8 6.2L21 9l-4.7 4.4L17.5 20 12 16.7 6.5 20l1.2-6.6L3 9l6.2-.8z'}
 ];
 sb.innerHTML='';
 sb.addEventListener('keydown',function(ev){if(ev.key!=='ArrowUp'&&ev.key!=='ArrowDown')return;var ar=[].slice.call(sb.querySelectorAll('.car-nav-btn'));var ix=ar.indexOf(d.activeElement);if(ix<0)return;var nx=ix+(ev.key==='ArrowDown'?1:-1);if(nx<0||nx>=ar.length)return;ev.preventDefault();ar[nx].focus();if(ar[nx].scrollIntoView)ar[nx].scrollIntoView({block:'nearest'});});
 items.forEach(function(it){var b=d.createElement('button');b.type='button';b.className='car-nav-btn';b.setAttribute('data-car-mode',it.m);b.setAttribute('aria-label',it.label);b.title=it.label;
  b.innerHTML='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="'+it.path+'"/></svg><span>'+it.label+'</span>';
  b.addEventListener('click',function(){try{if(typeof w.setMediaMode==='function')w.setMediaMode(it.m);else if(it.m==='live'&&typeof w.onLiveTabClick==='function')w.onLiveTabClick();}catch(e){}setTimeout(syncCarRail,100);});
  sb.appendChild(b);
 });
 syncCarRail();
 }catch(e){}}
function syncCarRail(){try{var a=d.querySelector('#mmtabs .mmtab.on');var m=a&&a.dataset?a.dataset.m:(d.documentElement.classList.contains('mm-nonlive')?'vod':'live');var bs=d.querySelectorAll('#sidebar .car-nav-btn');for(var i=0;i<bs.length;i++){var on=bs[i].getAttribute('data-car-mode')===m;bs[i].classList.toggle('active',on);bs[i].setAttribute('aria-current',on?'page':'false');}}catch(e){}}
function watchCarRail(){try{initCarRail();var mt=d.getElementById('mmtabs');if(mt&&!mt.__umitRailWatch){mt.__umitRailWatch=1;mt.addEventListener('click',function(){setTimeout(syncCarRail,100);},true);}var ob=new MutationObserver(function(){syncCarRail();});if(mt)ob.observe(mt,{attributes:true,subtree:true,attributeFilter:['class']});}catch(e){}}
d.addEventListener('DOMContentLoaded',watchCarRail);setTimeout(watchCarRail,0);setTimeout(watchCarRail,500);setTimeout(watchCarRail,1500);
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
