package com.umitm0d.tvizle

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.app.DownloadManager
import android.database.Cursor
import android.graphics.Color
import android.media.AudioTrack
import android.media.AudioFormat
import android.media.AudioAttributes
import android.graphics.drawable.GradientDrawable
import android.graphics.Shader
import android.graphics.RectF
import android.graphics.Path
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Canvas
import android.animation.ValueAnimator
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.Environment
import android.os.SystemClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

                                                                                                   
                                                                                          
open class MainActivity : com.lagradost.cloudstream3.MainActivity() {
    private lateinit var companionBridge: NativeCompanionBridge

                                                                                      
    @Volatile private var autoPipEnabled = true
                                                                                    
    @Volatile private var noPipUntil = 0L
    @Volatile private var ytOpened = false
                                                                                       
    @Volatile private var playerLaunchPending = false
    private fun suppressPip(ms: Long = 20000L) { noPipUntil = System.currentTimeMillis() + ms }
    private var pipLayoutActive = false
    @Volatile private var lastPipFailure: String = ""
                                                                                                               
    private val onTvDevice: Boolean by lazy { runCatching { DecoderTweaks.isTv(this) }.getOrDefault(false) }


                                                                                                                  
                                                                                        
    protected open val carHosted: Boolean get() = false

                                                                                                
    protected open fun extraHeadScript(): String = ""

                                                                                                                    
                                                                                                                 
                                                                                                              
                                                                                                               
    fun mirrorLoadToCar(
        url: String, ua: String, referer: String, startMs: Long, autoplay: Boolean, kind: String,
        csMeta: com.umitm0d.tvizle.cs.CsEngine.LinkMeta? = null,
    ) {
        if (this is CarMainActivity) return
        val car = CarMainActivity.current ?: return
        if (car.isFinishing || car.isDestroyed) return
        car.runOnUiThread {
                                                                                                        
            if (car.nv.isSameRequest(url)) return@runOnUiThread
                                                                                                                                                      
                                                                                              
            val js = "(function(u){try{if(typeof channels==='undefined'||typeof playIdx!=='function')return 0;" +
                "var i=channels.findIndex(function(c){return c&&c.url===u});if(i<0)return 0;playIdx(i);return 1;}catch(e){return 0;}})(" +
                org.json.JSONObject.quote(url) + ")"
            val fallback = { runCatching { car.nv.loadFresh(url, ua, referer, startMs, autoplay, kind, csMeta) }; Unit }
            try {
                car.runWebJs(js) { r -> if (r?.trim() != "1") car.runOnUiThread { fallback() } }
            } catch (_: Throwable) { fallback() }
        }
    }

                                                                         
    fun runWebJs(js: String, cb: (String?) -> Unit) { web.evaluateJavascript(js) { cb(it) } }

                                                                                                     
    fun carRoot(): FrameLayout? = if (this::root.isInitialized) root else null

                                                                                                                              
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(UiScale.wrap(base, this is CarMainActivity))
    }

    companion object {
                                                                                                        
        @Volatile var current: java.lang.ref.WeakReference<MainActivity>? = null
        @Volatile var micServiceOn = false
                                                                                                 
        private const val REQ_FILE = 4101
        private const val REQ_AUDIO = 4102
        private const val REQ_SPEECH_INTENT = 4105
        private const val REQ_STORAGE = 4103
        private const val REQ_WEB_MEDIA = 4104
                                                                                                       
        private const val SHOW_KEYCODES = false
                                                                                                  
                                                                                                   
        private const val OBF_KEY = 0x5A

                                                                                                         
                                                                                                       
                                                                                                      
        private const val S_MASK = 0x7E
        private val S_P1 = intArrayOf(2, 107, 150, 153, 63, 36, 85, 248)
        private val S_P2 = intArrayOf(89, 141, 206, 157, 242, 101, 75, 108)
        private val S_P3 = intArrayOf(137, 42, 164, 216, 187, 239, 55, 95)
        private val S_P4 = intArrayOf(159, 205, 163, 170, 157, 218, 218, 111)
        private fun sKey(): ByteArray {
            val seed = ByteArray(32)
            var i = 0
            for (p in arrayOf(S_P1, S_P2, S_P3, S_P4)) for (v in p) { seed[i] = (v xor S_MASK).toByte(); i++ }
            return MessageDigest.getInstance("SHA-256").digest(seed)
        }
                                                                                                         
        private fun sdeobf(b64: String): String {
            val data = android.util.Base64.decode(b64, android.util.Base64.NO_WRAP)
            val iv = data.copyOfRange(0, 12)
            val ct = data.copyOfRange(12, data.size)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(sKey(), "AES"), GCMParameterSpec(128, iv))
            return String(c.doFinal(ct), Charsets.UTF_8)
        }
                                                                                                
        private const val REC_COOLDOWN_MS = 250L                                                                    
                                                                                                                             
        private const val REC_REUSE = false
                                                                                                  
        private const val REC_DESTROY_DELAY_MS = 300L
                                                                                           
        private const val REC_READY_TIMEOUT_MS = 6000L
                                                                                       
        private const val REC_STOP_GRACE_MS = 4000L
                                                                                                            
                                                                                                                 
                                                                                                   
        private val REMOTE_URL = sdeobf("KFbhd3CFmVZZ25071PS+RQS7dYsbYE84+CwLl4qap7u1pI3hPs7rxmcy+DNtxlBTgj8/3hwe/x1Fknx6wJNFEntwd+iUDy493BpP")

                                                                                                                                    
        private val UPDATE_MANIFEST_URL = sdeobf("1Slcw75nbapZQYImNhOmyCwGqcKE7+HqNq578Kx4Eyg7la/u45CpTkwj29iqokvtsVeCKHEdZQ44sDdvUqZM9QeiHZDBZHoaOVnShFFYUPg=")
        private val TRUSTED_PREFIX = sdeobf("okekkDQySlNzMYzkDDpnseCTpOSwO91caKGc4hJTCKrCztm+1CRiM3SwQO/MhrnZQ2L4hHOU")
        private const val UPDATE_CHECK_MIN_GAP_MS = 30L * 1000                                                                     
                                                                  
        private const val UPDATE_POLL_MS = 60L * 1000
                                                                                                                                         
        private val UPDATE_WORKER_URL = sdeobf("fdsmMrt5wooAjrK/yu4vbhpAHl05P3U8NHEsLr9KJ9DNo9qRgjV9JNaObXWKYt6VKxAst0cHJPqtoiuGxQ==")
                                                                                          
        private val UPDATE_WORKER_KEY = sdeobf("DoGl3C15eN6/yeaxYS1KwLhqi2RZgiCxBqe36H3NrJIuP829TrLIF3kG1bo3iaPV9XCKvtcj5Q6l5z80QE4FVAYJrK07atKG5DI7iA==")
                                                                                               
                                                                                                
                                                                                                   
        private var localSigCache: String = ""
        private val GITHUB_LATEST_API = sdeobf("PM0+LaTe5yHrgOGbOlAZz+W4fueh3GKJSerrpJG5WCFhLMQOivLC6pXekDuXsJR2iOicxgmTFZH8nY8CCU+yuzYIuxIWD/OPF4uhZNo2yudhMS3is+g8aDgRf/XZZyjun2XU")

                                                     
                                                                                                              
                                                                                                
                                                                                                                             
                                                                                                       
        private val EXPECTED_SIG_SHA256 = sdeobf("TxmzIJG59Ex9hRjuLS/VMHxoS3bsgveHZrn++SDrOgKtVy4A6K6AxHkg/DruQxuo3a/0eoPblshnnBTZh2zhf07dH/PkumJiPocOul8nWVjG8gdsEl44UjL0O5Q=")
                                                                                                                  
                                                                                                                            
        private val INTEGRITY_URL = sdeobf("zE7oMOCAZWNukbeDTn80qebhywPewUFGlvaaJaL3UhtQFAzXLXRBjt7kumetfafExx6CCuyjleCrf+GeOp9WEw4UjsDiRTo3M3szuRFTFLKFIqw=")
                                                                                           
        private val BLOB_URL = REMOTE_URL + ".dat"
                                                                                                               
                                                                                           
        private val EXTRA_WORKER_URLS: List<String> = listOf(
            sdeobf("4EAGXdEB2EUAgIlaSICYEpOyPlQSq6XNouBQPG1djCNQiFxLaGZVb/scRm5GdmW9MxbrFoS+P4C1hhr7dg=="),                                       
            sdeobf("Dx9/Jt3QkexVczl321v7M7ubYgGcpGqjo5PN8OOl30lsi5uIpkdtduoecmF+orx/mot6eCbZ5HBvFUs8Jkw7VsioxklNQDg="),                                                 
            sdeobf("zl+ejeiOJ9gGZBfPkKF51mb7DpLPqYzHhofWe7r/pENVGZmtlqfLd4LSV0U015pc/eJAWLJZTU+YTB6te4c1nSg="),                                           
            sdeobf("wjIVtxrwDAYdE/UXF14Rd7l1KFuCbOFkCuid09bgAMVvZyy3DWdqn3cElrzX3LLH0Souhv05NzdKOVb7nQpBxMsfEFDZ"),                                               
        )
                                                                                                                  
        private val WORKER_URLS: List<String> by lazy {
            (listOf(UPDATE_WORKER_URL) + EXTRA_WORKER_URLS).map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }.distinct().shuffled()
        }
        private val KEY_URLS: List<String> by lazy { WORKER_URLS.map { "$it/pk" } }
                                                                                                      
        private val APP_SEC: String by lazy {
            if (BuildConfig.APP_SEC.isBlank()) "" else NativeGuard.unlockSecret(localSigCache, EXPECTED_SIG_SHA256, BuildConfig.APP_SEC, OBF_KEY)
        }
                                                                                                                                                     
        private const val PAGE_CACHE_FIRST = true
        private const val PAGE_RETRY_WINDOW_MS = 90_000L
        private const val PAGE_WAIT_S = 125L
        private const val REQ_INSTALL_SRC = 4104
                                                                                                                                        
        private const val USE_BUILTIN_PLAYER = true
                                                                                                                     
                                                                                                                 
        private const val NATIVE_MAIN_PLAYER = false
                                                                                                               
                                                                                                                            
        private val PIP_SHIM_JS = """(function(){
var U=window.UmitVideo;if(!U||typeof U.enterPip!=='function')return;
function go(){try{return !!U.enterPip();}catch(e){return false;}}
function why(){var m='';try{m=U.pipLastError();}catch(e){}return m||'PiP başlatılamadı: yayın henüz hazır değil';}
try{Object.defineProperty(document,'pictureInPictureEnabled',{configurable:true,get:function(){return true;}});}catch(e){}
try{HTMLVideoElement.prototype.requestPictureInPicture=function(){
  if(go())return Promise.resolve({});
  var m=why();setTimeout(function(){try{if(typeof toast==='function')toast(m,'warn');}catch(e){}},700);
  return Promise.reject(new DOMException(m,'NotAllowedError'));};}catch(e){}
try{Object.defineProperty(HTMLVideoElement.prototype,'disablePictureInPicture',{configurable:true,get:function(){return false;},set:function(){}});}catch(e){}
})();"""
        private val HOOK_JS = """(function(){
if(window.__umitHook)return;window.__umitHook=1;
var lastU='',lastT=0;
function stopWeb(){try{document.querySelectorAll('video,audio').forEach(function(v){try{v.pause();v.removeAttribute('src');v.load();}catch(e){}});}catch(e){}}
function go(u){
  if(window.__umitNativeOwn)return false;
  try{u=new URL(u,location.href).href;}catch(e){return false;}
  if(!/^https?:/i.test(u))return false;
  var n=Date.now();
  if((u===lastU&&n-lastT<30000)||n-lastT<1500){return true;}
  lastU=u;lastT=n;
  try{UmitNative.playNative(u,'','');}catch(e){return false;}
  setTimeout(stopWeb,50);
  return true;
}
var d=Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype,'src');
if(d&&d.set){Object.defineProperty(HTMLMediaElement.prototype,'src',{configurable:true,get:function(){return d.get.call(this);},set:function(v){if(v&&!/^(blob|data):/i.test(v)&&go(v))return;d.set.call(this,v);}});}
function patchHls(H){
  if(!H||!H.prototype||H.prototype.__u)return;
  var o=H.prototype.loadSource;
  H.prototype.loadSource=function(u){if(go(u))return;return o.apply(this,arguments);};
  H.prototype.__u=1;
}
var _H=window.Hls;
try{Object.defineProperty(window,'Hls',{configurable:true,get:function(){return _H;},set:function(v){_H=v;patchHls(v);}});}catch(e){}
patchHls(_H);
function patchTs(name){
  var _M=window[name];
  function p(M){if(!M||M.__u||!M.createPlayer)return;var o=M.createPlayer;M.createPlayer=function(c){try{if(c&&c.url)go(c.url);}catch(e){}return o.apply(this,arguments);};M.__u=1;}
  try{Object.defineProperty(window,name,{configurable:true,get:function(){return _M;},set:function(v){_M=v;p(v);}});}catch(e){}
  p(_M);
}
patchTs('mpegts');patchTs('flvjs');
var re=/\.(m3u8|mpd|flv)(\?|#|$)/i;
var xo=XMLHttpRequest.prototype.open;
XMLHttpRequest.prototype.open=function(m,u){try{if(re.test(String(u)))go(u);}catch(e){}return xo.apply(this,arguments);};
if(window.fetch){var of=window.fetch;window.fetch=function(r){try{var u=(r&&r.url)||String(r);if(re.test(u))go(u);}catch(e){}return of.apply(this,arguments);};}
})();"""
        private val OFFLINE_HTML = """<!DOCTYPE html><html lang="tr"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>body{margin:0;height:100vh;display:flex;flex-direction:column;align-items:center;justify-content:center;
background:#140b05;color:#ffb366;font-family:sans-serif;text-align:center;padding:24px;box-sizing:border-box}
h2{margin:0 0 12px}p{margin:0 0 28px;color:#e0c2a0}
a{background:#ff8a1f;color:#140b05;padding:14px 32px;border-radius:12px;font-weight:bold;text-decoration:none}</style></head>
<body><h2>Sunucuya ulaşılamadı</h2><p>İnternet bağlantını kontrol edip tekrar dene.</p>
<a href="$REMOTE_URL">Tekrar dene</a>
<script>var a=document.querySelector('a');a.focus();setTimeout(function(){location.href=a.href},5000);window.addEventListener('online',function(){location.href=a.href});</script></body></html>"""
    }

    private lateinit var web: WebView
    @Volatile private var pageTask: FutureTask<ByteArray?>? = null
    @Volatile private var pageLoading = false
    private lateinit var root: FrameLayout
                                                                                                             
    private var launchSplash: View? = null
    private fun hideLaunchSplash(force: Boolean = false) {
                                                                                                  
                                                                                                 
                                                                                       
        if (!force && (!pageIsReady || (earlyActive && !earlyRevealed))) return
        val v = launchSplash ?: return
        launchSplash = null
        runCatching { v.animate().alpha(0f).setDuration(120).withEndAction { runCatching { root.removeView(v) } }.start() }
            .onFailure { runCatching { root.removeView(v) } }
    }
                                            
    private val jsErrors = ArrayList<String>()
    private val siteRegex = Regex("""(?:https?://)?(?:[\w-]+\.)*github(?:usercontent)?\.(?:io|com)(?:/[^\s"'<>():]*)?|[\w./-]*tam1ka[\w-]*""", RegexOption.IGNORE_CASE)
    private fun hideSite(s: String): String = maskSite(siteRegex.replace(s, "ÜmitTV sunucuları"))
    @Volatile private var pageIsReady = false
    private var diagSeqIdx = 0
    private var diagSeqAt = 0L
    private val diagSeq = intArrayOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP)
    private var diagShown = false
                                                                                                      
    private fun showDiag() {
        if (isFinishing || isDestroyed) return
        val wv = runCatching {
            val pk = if (Build.VERSION.SDK_INT >= 26) android.webkit.WebView.getCurrentWebViewPackage() else null
            if (pk != null) pk.packageName + " " + pk.versionName else "?"
        }.getOrDefault("?")
        val mi = android.app.ActivityManager.MemoryInfo()
        runCatching { (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(mi) }
        val sp = getSharedPreferences("umittv", MODE_PRIVATE)
        val err = synchronized(jsErrors) { if (jsErrors.isEmpty()) "yok" else jsErrors.joinToString("\n") { "• $it" } }
        val msg = "ÜmitTV ${currentVersionName()} · Android ${Build.VERSION.RELEASE} · ${Build.MODEL}\n" +
            "WebView: $wv\n" +
            "RAM: boş ${mi.availMem / 1048576} MB / toplam ${mi.totalMem / 1048576} MB · hafif profil: ${DevicePerformance.isLowEnd(this)}\n" +
            "Sayfa hazır: $pageIsReady · önceki açılış tamam: ${sp.getBoolean("boot_ok", true)}\n" +
            "Sayfa adresi: ÜmitTV sunucuları\n" +
            "JS hataları:\n$err"
        runCatching { AlertDialog.Builder(this).setTitle("Tanı bilgisi (ekran görüntüsü al)").setMessage(hideSite(msg)).setPositiveButton("Kapat", null).show() }
    }
                                                                                                                                                       
    private fun diagKey(e: KeyEvent) {
        if (e.action != KeyEvent.ACTION_DOWN || e.repeatCount != 0) return
        val now = SystemClock.uptimeMillis()
        if (diagSeqIdx > 0 && now - diagSeqAt > 6000L) diagSeqIdx = 0
        if (e.keyCode == diagSeq[diagSeqIdx]) {
            if (diagSeqIdx == 0) diagSeqAt = now
            diagSeqIdx++
            if (diagSeqIdx == diagSeq.size) { diagSeqIdx = 0; showDiag() }
        } else diagSeqIdx = if (e.keyCode == diagSeq[0]) { diagSeqAt = now; 1 } else 0
    }

                                         
    private var earlyActive = false
    private var earlyAdopted = false
    private var earlyAdoptAt = 0L                                             
    private var earlyUserKey = false                                                  
    private val launchAt = android.os.SystemClock.elapsedRealtime()                        
    @Volatile private var userKeyAt = 0L                                                                          
    private var earlyRevealed = false
    private var earlyFirstFrame = false                                                                                           
    private var earlySafetyPosted = false
    private var earlyUrl = ""
    /* false: aslan logo ve ÜmitTV yazısı bitmeden son yayın gösterilmez */
    private val EARLY_PLAYBACK = false
    private fun earlyStart() {
                                                                                      
                                                                                         
        try {
            if (this::class != MainActivity::class || !onTvDevice) return
            if (extractExternalQuery(intent) != null) return
            val sp = getSharedPreferences("umittv", MODE_PRIVATE)
            val url = sp.getString("el_url", "") ?: ""
            if (!EARLY_PLAYBACK || !(url.startsWith("http://") || url.startsWith("https://"))) {
                earlyActive = false
                earlyRevealed = true
                runCatching { web.alpha = 1f }
                runCatching { web.requestFocus() }
                return
            }
            earlyUrl = url
                                                                                                               
            val earlyVod = sp.getBoolean("el_vod", false)
            if (!earlyVod) qLoadAsync(url)
            earlyActive = true
            earlyAdopted = false
            earlyRevealed = false
            earlySafetyPosted = true
            earlyFirstFrame = false
            earlyCssOn = false
                                                                                         
                                                                                             
                                                                                                           
                                                                                                                 
                                                                                                       
                                                                                               
            nv.onFirstFrameCb = {
                uiHandler.post {
                    earlyFirstFrame = true
                    hideLaunchSplash(true)
                }
            }
                                                                                                    
            val earlyPos = if (earlyVod) sp.getLong("el_pos", 0L).coerceAtLeast(0L) else 0L
            nv.load(url, sp.getString("el_ua", "") ?: "", sp.getString("el_ref", "") ?: "", earlyPos, true, sp.getString("el_kind", "") ?: "")
            nv.earlyShow()
            runCatching { web.requestFocus() }
                                                                                    
                                                                 
                                                                                                           
                                                                                                             
            uiHandler.postDelayed({
                if (earlyActive && !earlyRevealed && !earlyFirstFrame && !isFinishing && !isDestroyed) earlyReveal()
            }, 8_000L)
            uiHandler.postDelayed({
                if (earlyActive && !earlyRevealed && !isFinishing && !isDestroyed) earlyReveal()
            }, 25_000L)
        } catch (e: Exception) {
            earlyActive = false
            earlyRevealed = true
            runCatching { web.alpha = 1f }
            runCatching { web.requestFocus() }
        }
    }
    @Volatile private var earlyCssOn = false
    private val EARLY_CSS_JS = "(function(){try{if(document.getElementById('umit-early'))return;var s=document.createElement('style');s.id='umit-early';" +
        "s.textContent='html,body{background:transparent!important}body>*{visibility:hidden!important}';" +
        "(document.head||document.documentElement).appendChild(s);}catch(e){}})()"
    private fun injectEarlyCss() {
        if (earlyActive && !earlyRevealed) { earlyCssOn = true; web.evaluateJavascript(EARLY_CSS_JS, null) }
    }
                                                                                                 
                                                                                                                          
                                                                                           
    private class QCh(val n: String, val o: String, val u: String, val a: String, val r: String)
    private var qList: List<QCh> = emptyList()
    private var qIdx = -1
    private var qSel = 0
    private var qOpen = false
    private var qLastKey = 0L
    @Volatile private var qZapRaw: String? = null
    private var qPanel: FrameLayout? = null
    private var qListView: android.widget.ListView? = null
    private var qLabel: android.widget.TextView? = null
    private val qHideLabel = Runnable { qLabel?.visibility = View.GONE }

    private fun qLoadAsync(startUrl: String) {
        Thread {
            val l = runCatching {
                val f = File(filesDir, "ch.json")
                if (!f.exists()) return@runCatching emptyList<QCh>()
                val a = JSONArray(f.readText(Charsets.UTF_8))
                val out = ArrayList<QCh>(a.length())
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    val u = o.optString("u")
                    if (!u.startsWith("http")) continue
                    out.add(QCh(o.optString("n"), o.optString("o", u), u, o.optString("a"), o.optString("r")))
                }
                out as List<QCh>
            }.getOrDefault(emptyList())
            uiHandler.post {
                qList = l
                qIdx = l.indexOfFirst { it.u == startUrl }
            }
        }.start()
    }

    private fun qShowLabel(text: String) {
        val lb = qLabel ?: android.widget.TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 22f
            setBackgroundColor(0xAA000000.toInt())
            val p = (resources.displayMetrics.density * 14).toInt()
            setPadding(p, p / 2, p, p / 2)
            root.addView(this, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).also { lp ->
                lp.setMargins(p * 2, p * 2, 0, 0)
            })
        }.also { qLabel = it }
        lb.text = text
        lb.visibility = View.VISIBLE
        lb.bringToFront()
        uiHandler.removeCallbacks(qHideLabel)
        uiHandler.postDelayed(qHideLabel, 2500L)
    }

    private fun qPlay(i: Int) {
        val c = qList.getOrNull(i) ?: return
        qIdx = i
        qZapRaw = c.o
        earlyUrl = c.u
        earlyAdopted = false
        getSharedPreferences("umittv", MODE_PRIVATE).edit()
            .putString("el_url", c.u).putString("el_ua", c.a).putString("el_ref", c.r).putString("el_kind", "")
            .remove("el_vod").remove("el_pos").apply()
        nv.load(c.u, c.a, c.r, 0L, true, "")
        qShowLabel("${i + 1}  ${c.n}")
                                                                         
        uiHandler.postDelayed({ qZapRaw = null }, 45_000L)
    }

    private fun qOpenList() {
        if (qList.isEmpty()) return
        val dm = resources.displayMetrics
        qSel = if (qIdx >= 0) qIdx else 0
        val lv = qListView ?: android.widget.ListView(this).apply {
            divider = null
            isFocusable = false
            isFocusableInTouchMode = false
            adapter = object : android.widget.BaseAdapter() {
                override fun getCount() = qList.size
                override fun getItem(p: Int) = qList[p]
                override fun getItemId(p: Int) = p.toLong()
                override fun getView(p: Int, cv: View?, parent: ViewGroup?): View {
                    val t = (cv as? android.widget.TextView) ?: android.widget.TextView(this@MainActivity).apply {
                        setTextColor(Color.WHITE); textSize = 20f; maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        val pd = (dm.density * 12).toInt()
                        setPadding(pd, pd / 2, pd, pd / 2)
                    }
                    t.text = "${p + 1}  ${qList[p].n}"
                    t.setBackgroundColor(if (p == qSel) 0xFFF97316.toInt() else Color.TRANSPARENT)
                    return t
                }
            }
        }.also { qListView = it }
        val panel = qPanel ?: FrameLayout(this).apply {
            setBackgroundColor(0xDD000000.toInt())
            addView(lv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            root.addView(this, FrameLayout.LayoutParams((dm.widthPixels * 0.42f).toInt(), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
        }.also { qPanel = it }
        (lv.adapter as android.widget.BaseAdapter).notifyDataSetChanged()
        lv.setSelection(maxOf(0, qSel - 4))
        panel.visibility = View.VISIBLE
        panel.bringToFront()
        qOpen = true
    }

    private fun qCloseList() { qPanel?.visibility = View.GONE; qOpen = false }

    private fun qMoveSel(delta: Int) {
        val n = qList.size
        if (n == 0) return
        qSel = ((qSel + delta) % n + n) % n
        val lv = qListView ?: return
        (lv.adapter as android.widget.BaseAdapter).notifyDataSetChanged()
        if (qSel < lv.firstVisiblePosition + 1 || qSel > lv.lastVisiblePosition - 1) lv.setSelection(maxOf(0, qSel - 4))
    }

                                                                                                   
    private fun qHandleKey(e: KeyEvent): Boolean {
        if (qList.isEmpty()) return false
        val down = e.action == KeyEvent.ACTION_DOWN
        val k = e.keyCode
        val n = qList.size
        if (qOpen) {
            if (!down) return true
            when (k) {
                KeyEvent.KEYCODE_DPAD_UP -> qMoveSel(-1)
                KeyEvent.KEYCODE_DPAD_DOWN -> qMoveSel(1)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { qPlay(qSel); qCloseList() }
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_DPAD_LEFT -> qCloseList()
            }
            return true
        }
        val step = when (k) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> 1
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> -1
            else -> 0
        }
        if (step != 0) {
            if (down) {
                val now = SystemClock.uptimeMillis()
                if (now - qLastKey >= 180) { qLastKey = now; qPlay(((if (qIdx < 0) 0 else qIdx) + step + n) % n) }
            }
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (down && e.repeatCount == 0) qOpenList()
            return true
        }
        return false
    }

    private fun earlyReveal(fromKey: Boolean = false) {
        if (!earlyActive || earlyRevealed) return
        earlyRevealed = true
        earlyCssOn = false
        nv.earlyRelease()
        hideLaunchSplash(true)
        web.evaluateJavascript("(function(){try{var e=document.getElementById('umit-early');if(e)e.remove();}catch(x){}})()", null)
        web.alpha = 1f
        web.requestFocus()                                          
        qCloseList()
        qZapRaw?.let { raw ->
                                                                                                       
            web.evaluateJavascript("(function(){try{window.umitPlayByUrl&&umitPlayByUrl(" + JSONObject.quote(raw) + ");}catch(e){}})()", null)
        }
                                                                                                 
                                                                                   
                                                                                           
                                                                                            
                                                                                        
                                           
    }

    protected lateinit var nv: NativeVideo
    private lateinit var gv: GridVideo
    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null

                   
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var pickImagesOnly = false

               
    private var pendingPermReq: PermissionRequest? = null
    private var pendingSpeech: (() -> Unit)? = null
    private var recognizer: SpeechRecognizer? = null
    private var recGen = 0
    private var startToken = 0                                                      
    private var lastRecDestroyAt = 0L                                                                  
                                                                                                                   
                                                                                                                             
    private var keepRec: SpeechRecognizer? = null
    private val keepIdleRunnable = Runnable { destroyParked("boşta 60 sn") }
    private fun destroyParked(why: String) {
        uiHandler.removeCallbacks(keepIdleRunnable)
        val k = keepRec ?: return
        keepRec = null
        runCatching { k.setRecognitionListener(noopRecListener) }
        runCatching { k.cancel() }
        lastRecDestroyAt = SystemClock.uptimeMillis() + REC_DESTROY_DELAY_MS
        uiHandler.postDelayed({ runCatching { k.destroy() }; slog("park edilmiş tanıyıcı yok edildi ($why)") }, REC_DESTROY_DELAY_MS)
    }
    private fun parkRecognizer(r: SpeechRecognizer, gen: Int) {
        if (gen != recGen || recognizer !== r) return
        if (silentFails >= 2) { destroyRecognizer(sessionEnded = true); return }                                  
        recGen++; startToken++; sessLive = false; recognizer = null
        runCatching { r.setRecognitionListener(noopRecListener) }
        destroyParked("yenisi park edildi")
        keepRec = r
        uiHandler.postDelayed(keepIdleRunnable, 60_000L)
        slog("tanıyıcı park edildi (yok edilmedi)")
    }
    @Volatile private var sessLive = false                                                                            

                                                                                                                                     
    private fun recServices(): List<android.content.ComponentName> = runCatching {
        packageManager.queryIntentServices(Intent(android.speech.RecognitionService.SERVICE_INTERFACE), 0)
            .mapNotNull { ri -> ri.serviceInfo?.let { android.content.ComponentName(it.packageName, it.name) } }
                                                                                                                      
                                                                                                                                    
            .filter { !it.packageName.contains("katniss") && !it.className.contains("tvsearch", ignoreCase = true) }
            .sortedByDescending { it.packageName.startsWith("com.google.") }
    }.getOrDefault(emptyList())

                         
    private var mediaSession: MediaSession? = null
    private var lastZap = 0L
    private var btnReceiverOn = false

    private val match = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
    )

                                                                                                                       
    @Suppress("DEPRECATION")
    private fun sigSha256(): String = try {
        val sig = if (Build.VERSION.SDK_INT >= 28) {
            val info = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val si = info.signingInfo
            val arr = if (si?.hasMultipleSigners() == true) si.apkContentsSigners else si?.signingCertificateHistory
            arr?.firstOrNull()
        } else {
            packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()
        }
        val bytes = sig?.toByteArray() ?: return ""
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        digest.joinToString("") { "%02X".format(it) }
    } catch (e: Exception) { "" }

                                                                                                              
    private fun showModBlockedScreen(msg: String = "Bu uygulama modlanmış olduğu için çalışmamaktadır.") {
        val tv = android.widget.TextView(this).apply {
            text = msg
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(64, 0, 64, 0)
        }
        val layout = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        }
        setContentView(layout)
    }

                                                                                                                
                                                                                                     
                                                                                         
    private fun checkRemoteKillSwitch(localSig: String) {
        Thread {
            try {
                val conn = (URL(INTEGRITY_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000; readTimeout = 8000; requestMethod = "GET"
                }
                val code = conn.responseCode
                if (code !in 200..299) return@Thread
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
                conn.disconnect()
                val j = JSONObject(body)
                val enabled = j.optBoolean("enabled", true)
                var sigOk = true
                if (j.has("sig")) {
                    val arr = j.optJSONArray("sig")
                    sigOk = false
                    if (arr != null) for (i in 0 until arr.length())
                        if (arr.optString(i, "").equals(localSig, ignoreCase = true)) { sigOk = true; break }
                }
                if (!enabled) runOnUiThread { showModBlockedScreen("Bu sürüm geçici olarak devre dışı bırakıldı. Lütfen uygulamayı güncelleyin veya daha sonra tekrar deneyin.") }
                else if (!sigOk) runOnUiThread { showModBlockedScreen() }
            } catch (e: Exception) {
                                                                                      
            }
        }.start()
    }

    /** Slider ve kısa videolardaki (controls=0) YouTube orta butonunu çerçevenin içinde gizler. */
    private fun hideYouTubeCenterButton() {
        if (!androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val js = """
            (function(){
              var h=location.hostname;
              if(!/(^|\.)youtube(-nocookie)?\.com$/.test(h)){window.__umitYtHide=1;return;}
              if(location.pathname.indexOf('/embed/')!==0||!/[?&]controls=0(&|$)/.test(location.search))return;
              var s=document.createElement('style');
              s.textContent='body *{visibility:hidden!important}video,.ytp-caption-window-container,.ytp-caption-window-container *{visibility:visible!important}';
              (document.head||document.documentElement).appendChild(s);
            })();
        """.trimIndent()
        runCatching { androidx.webkit.WebViewCompat.addDocumentStartJavaScript(web, js, setOf("*")) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
                                                                                        
                                                                                                           
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC)
                                                                                                                     
                                                                                                                       
                                                                                                 
                                                                                                 
                                                                                           
        val localSig = sigSha256()
        localSigCache = localSig
        if (localSig.isEmpty() || !NativeGuard.sigOk(localSig, EXPECTED_SIG_SHA256)) { showModBlockedScreen(); return }
                                                                                                                               
        checkRemoteKillSwitch(localSig)
                                                                                                                      
        pageTask = newPageTask()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        web = SlopWebView(this).apply { setBackgroundColor(Color.TRANSPARENT); isFocusable = true }                                                    
                                                                                                                     
        runCatching {
            web.overScrollMode = View.OVER_SCROLL_NEVER
            web.isVerticalScrollBarEnabled = false
            web.isHorizontalScrollBarEnabled = false
            if (Build.VERSION.SDK_INT >= 26) {
                                                                            
                                                                
                web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
            }
        }
        root.addView(web, match)
        nv = NativeVideo(this, root, web) { js -> web.evaluateJavascript(js, null) }                                     
        gv = GridVideo(this, root, web) { js -> web.evaluateJavascript(js, null) }                                                    
        setContentView(root)
                                                                                  
        launchSplash = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(11, 11, 11))
            isClickable = false; isFocusable = false
            // Aslan, sayfadaki #umit-intro ile aynı boyda (38vmin); 432/323 ikonun saydam kenar payı
            val dm = resources.displayMetrics
            val sz = (minOf(dm.widthPixels, dm.heightPixels) * 0.38f * 432f / 323f).toInt()
            addView(android.widget.ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_launcher_fg)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            }, FrameLayout.LayoutParams(sz, sz, Gravity.CENTER))
        }.also { root.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
                                                                           
                                                                                      
                                                                                       
                                                                                                                          
        var bootWaits = 0
        lateinit var bootWatch: Runnable
        bootWatch = Runnable {
            if (launchSplash != null && !pageIsReady && !isFinishing && !isDestroyed) {
                if (pageLoading && bootWaits++ < 3) uiHandler.postDelayed(bootWatch, 15_000L)
                else showOfflinePage("boot_timeout_20s")
            }
        }
        uiHandler.postDelayed(bootWatch, 20_000L)
                                                                                   
        uiHandler.post { earlyStart() }

        with(web.settings) {
                                                                                                   
                                                                                      
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            allowFileAccess = true                                                                                                  
                                                                                                                         
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            javaScriptCanOpenWindowsAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            cacheMode = WebSettings.LOAD_DEFAULT
                                                                                                                              
            if (Build.VERSION.SDK_INT >= 23) runCatching { @Suppress("DEPRECATION") setOffscreenPreRaster(false) }
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }

                                                                                                       
        hideYouTubeCenterButton()
        web.addJavascriptInterface(SpeechBridge(), "UmitNative")
                                                                                                 
        companionBridge = NativeCompanionBridge(this, { trustedForBridge() }, { onTvDevice })
        web.addJavascriptInterface(companionBridge, "UmitCompanion")
                                                                                                                     
        web.addJavascriptInterface(object {
            @JavascriptInterface
            fun setMemberIdentity(uid: String, username: String, memberPackage: String, status: String) {
                if (!trustedForBridge()) return
                runCatching { CrashReporter.setMemberIdentity(this@MainActivity, uid, username, memberPackage, status) }
            }
            @JavascriptInterface
            fun clearMemberIdentity() {
                if (!trustedForBridge()) return
                runCatching { CrashReporter.clearMemberIdentity(this@MainActivity) }
            }
            @JavascriptInterface
            fun setMembershipVerification(state: String, detail: String, uid: String) {
                if (!trustedForBridge()) return
                runCatching { CrashReporter.setMembershipVerification(this@MainActivity, state, detail, uid) }
            }
        }, "UmitCrash")
                                                                                                            
        CrashReporter.begin(this)
        CrashReporter.event(this, "activity_on_create", "MainActivity oluşturuldu")
                                                                                                             
        runCatching {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                runCatching { CrashReporter.fatal(this, thread, error) }
                runCatching { companionBridge.appendVodLogRaw("NATIVE_UNCAUGHT thread=${thread.name} error=${error.javaClass.name}: ${error.message} stack=${error.stackTraceToString().take(1800)}") }
                previous?.uncaughtException(thread, error)
            }
        }
                                                                                                                    
                                                                                               
        runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                val am = getSystemService(android.app.ActivityManager::class.java)
                val prefs = getSharedPreferences("umit_diag", MODE_PRIVATE)
                val lastTs = prefs.getLong("exit_ts", 0L)
                var maxTs = lastTs
                am.getHistoricalProcessExitReasons(packageName, 0, 5).sortedBy { it.timestamp }.forEach { r ->
                    if (r.timestamp > lastTs) {
                        companionBridge.appendVodLogRaw("NATIVE_PREV_EXIT reason=${r.reason} status=${r.status} importance=${r.importance} pssKb=${r.pss} rssKb=${r.rss} desc=${r.description} at=${r.timestamp}")
                        if (r.timestamp > maxTs) maxTs = r.timestamp
                    }
                }
                prefs.edit().putLong("exit_ts", maxTs).apply()
            }
        }
                                                                                                                   
        web.addJavascriptInterface(VideoBridge(), "UmitVideo")
        // Sanal klavye "Yapıştır": WebView panoyu okuyamadığı için native köprü
        web.addJavascriptInterface(object {
            @JavascriptInterface
            fun get(): String {
                if (!trustedForBridge()) return ""
                return runCatching {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.primaryClip?.takeIf { it.itemCount > 0 }
                        ?.getItemAt(0)?.coerceToText(applicationContext)?.toString()?.take(2000) ?: ""
                }.getOrDefault("")
            }
        }, "UmitClip")
                                                                                
        runCatching { com.umitm0d.tvizle.cs.CsEngine.init(this) }
        web.addJavascriptInterface(
            com.umitm0d.tvizle.cs.CsBridge({ trustedForBridge() }, { js -> runOnUiThread { runCatching { web.evaluateJavascript(js, null) } } }),
            "UmitCS")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                                                                                                                        
                val u = req.url.toString()
                val launchOk = launchAllowed(req)
                return when {
                    u.startsWith("http://action_exit") -> { if (pageTrusted()) exitCompletely(); true }                                
                    u.startsWith("intent:") -> { if (launchOk && !tryBuiltinPlayer(u)) openIntent(u); true }                                                    
                    u.startsWith("file:") -> true
                    u.startsWith("http:") || u.startsWith("https:") ||
                        u.startsWith("blob:") || u.startsWith("data:") || u.startsWith("about:") -> false
                    else -> { if (launchOk) runCatching { startActivity(Intent(Intent.ACTION_VIEW, req.url)) }; true }
                }
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                                                                                                
                val cm = m.message() ?: ""
                val corsNoise = cm.startsWith("Access to fetch at") && cm.contains("blocked by CORS policy") &&
                    Regex("\\.(jpe?g|png|webp|gif)(\\?|')", RegexOption.IGNORE_CASE).containsMatchIn(cm)                                                          
                if (!corsNoise && m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                    val jsLine = hideSite((m.message() ?: "").take(500) + " @" + (m.sourceId() ?: "") + ":" + m.lineNumber())
                    runCatching { CrashReporter.appendOnvoLog(this@MainActivity, "WEB_CONSOLE_ERROR", jsLine) }
                    synchronized(jsErrors) {
                        jsErrors.add(jsLine.take(400))
                        while (jsErrors.size > 8) jsErrors.removeAt(0)
                    }
                    runCatching { CrashReporter.javascriptError(this@MainActivity, jsLine) }
                }
                return true
            }
            // Varsayılan JS pencereleri başlıkta site adresini gösterir
            private fun jsDialog(message: String?, result: android.webkit.JsResult, cancel: Boolean, input: android.widget.EditText? = null): Boolean {
                if (isFinishing || isDestroyed) { result.cancel(); return true }
                val b = AlertDialog.Builder(this@MainActivity)
                    .setTitle("ÜmitTV sunucuları")
                    .setMessage(hideSite(message ?: ""))
                    .setPositiveButton("Tamam") { _, _ ->
                        if (input != null && result is android.webkit.JsPromptResult) result.confirm(input.text.toString()) else result.confirm()
                    }
                    .setOnCancelListener { result.cancel() }
                if (cancel) b.setNegativeButton("İptal") { _, _ -> result.cancel() }
                if (input != null) b.setView(input)
                runCatching { b.show() }.onFailure { result.cancel() }
                return true
            }
            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: android.webkit.JsResult): Boolean =
                jsDialog(message, result, false)
            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: android.webkit.JsResult): Boolean =
                jsDialog(message, result, true)
            override fun onJsPrompt(view: WebView?, url: String?, message: String?, defaultValue: String?, result: android.webkit.JsPromptResult): Boolean =
                jsDialog(message, result, true, android.widget.EditText(this@MainActivity).apply { setText(defaultValue ?: ""); setSingleLine() })
            override fun onShowCustomView(v: View, cb: CustomViewCallback) {
                if (customView != null || nv.isActive) { cb.onCustomViewHidden(); return }
                customView = v; customCb = cb
                web.visibility = View.GONE
                root.addView(v, match)
            }
            override fun onHideCustomView() {
                customView?.let { root.removeView(it) }
                customView = null
                customCb?.onCustomViewHidden(); customCb = null
                web.visibility = View.VISIBLE
                web.requestFocus()
            }

                                                                                               
            override fun onPermissionRequest(request: PermissionRequest) {
                slog("web izin isteği: origin=${request.origin} kaynak=${request.resources.joinToString()} kamera=${hasCameraPerm()} mik=${hasAudioPerm()}")
                                                                                                                      
                if (!permOriginOk(request)) { slog("web izin reddedildi: origin uyuşmadı"); request.deny(); return }
                val wantsAudio = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                val wantsVideo = request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                if (!wantsAudio && !wantsVideo) { request.deny(); return }
                if (!wantsVideo) {
                                                   
                    if (hasAudioPerm()) {
                        request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                    } else {
                        pendingPermReq?.deny()
                        pendingPermReq = request
                        requestAudioPerm()
                    }
                    return
                }
                val need = ArrayList<String>()
                if (!hasCameraPerm()) need.add(Manifest.permission.CAMERA)
                if (wantsAudio && !hasAudioPerm()) need.add(Manifest.permission.RECORD_AUDIO)
                if (need.isEmpty()) {
                    request.grant(grantable(request))
                } else {
                    pendingPermReq?.deny()
                    pendingPermReq = request
                    if (Build.VERSION.SDK_INT >= 23) requestPermissions(need.toTypedArray(), REQ_WEB_MEDIA)
                    else request.grant(grantable(request))
                }
            }

                                                                                       
            override fun onShowFileChooser(
                w: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams
            ): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = cb
                // Logo seçimi (resim) için uygulama içi listede yalnızca desteklenen türler görünsün
                pickImagesOnly = params.acceptTypes.any { it.contains("image", ignoreCase = true) }
                val i = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                // TV box'larda sistem seçici çoğu zaman yok ya da boş bir "stub": istek hata vermeden sessizce düşer.
                val picker = runCatching { i.resolveActivity(packageManager) }.getOrNull()
                if (onTvDevice || picker == null || picker.packageName.contains("packagestubs")) {
                    pickFileFallback()
                } else try {
                    startActivityForResult(i, REQ_FILE)
                } catch (e: Exception) {
                    pickFileFallback()
                }
                return true
            }
        }

        setupMediaSession()
        askAudioOnce()
        askOverlayOnce()

        WebView.setWebContentsDebuggingEnabled(false)
                                                                                                                        
        web.webViewClient = remoteClient()
        web.loadUrl(REMOTE_URL)
        web.requestFocus()
        extractExternalQuery(intent)?.let { deliverExternalVoice(it) }
        onAssistIntent(intent)
    }

                                                                           
                                                                                                                
    protected fun extractExternalQuery(i: Intent?): String? {
        if (i == null) return null
        val q: String? = when (i.action) {
            "android.media.action.MEDIA_PLAY_FROM_SEARCH",
            "com.google.android.gms.actions.SEARCH_ACTION",
            Intent.ACTION_SEARCH -> i.getStringExtra(android.app.SearchManager.QUERY)
            Intent.ACTION_VIEW -> i.data?.takeIf { it.scheme == "umittv" }
                ?.let { it.getQueryParameter("q") ?: it.getQueryParameter("kanal") ?: it.lastPathSegment }
            else -> null
        }
        return q?.trim()?.takeIf { it.isNotEmpty() }
    }

                                                                                                                                                              
    fun deliverExternalVoice(q: String) {
        if (!::web.isInitialized) return
        val quoted = org.json.JSONObject.quote(q)
        var tries = 0
        fun attempt() {
            if (isFinishing || isDestroyed) return
            web.evaluateJavascript(
                "(function(){try{return window.umitExternalVoice?(umitExternalVoice($quoted)?1:2):0}catch(e){return 0}})()"
            ) { r ->
                if (r == "0" && ++tries < 40) uiHandler.postDelayed({ attempt() }, 750)
            }
        }
        attempt()
    }

    override fun onNewIntent(i: Intent?) {
        super.onNewIntent(i)
        setIntent(i)
        extractExternalQuery(i)?.let { deliverExternalVoice(it) }
        onAssistIntent(i)
    }

                                                    
                                                                                                       
    private val trustedHost: String by lazy { Uri.parse(TRUSTED_PREFIX).host ?: "" }

                                                                                         
    private fun pageTrusted(): Boolean = isTrustedUrl(web.url)

                                                                                                                                    
    private fun openYoutubeScreen(): Boolean {
        suppressPip(3600000L)
        runOnUiThread {
            try { nv.pauseForExternalScreen() } catch (_: Throwable) {}
            try { web.evaluateJavascript("(function(){try{document.querySelectorAll('video,audio').forEach(function(m){m.pause();});}catch(e){}})()", null) } catch (_: Throwable) {}
            try { gv.stopAll() } catch (_: Throwable) {}
            ytOpened = true
            val tube = if (onTvDevice) null else packageManager.getLaunchIntentForPackage("com.umitm0d.umittube")
            val opened = tube != null && runCatching { startActivity(tube) }.isSuccess
            if (!opened) try { startActivity(Intent(this, YouTubeActivity::class.java).putExtra(YouTubeActivity.EXTRA_TV, onTvDevice).addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION)) } catch (_: Throwable) {}
        }
        return true
    }

                                                                                                            
    private fun trustedForBridge(): Boolean {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return pageTrusted()
        val result = java.util.concurrent.atomic.AtomicBoolean(false)
        val latch = java.util.concurrent.CountDownLatch(1)
        runOnUiThread { try { result.set(pageTrusted()) } catch (_: Exception) {} finally { latch.countDown() } }
        return try { latch.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS) && result.get() } catch (_: Exception) { false }
    }

                                                                                             
                                                                                            
                                                                                         
                                                                                
    private fun isTrustedUrl(u: String?): Boolean {
        if (u.isNullOrBlank()) return false
        val uri = runCatching { Uri.parse(u) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase() ?: return false
        val allowedHosts = listOf(REMOTE_URL, TRUSTED_PREFIX)
            .mapNotNull { raw -> runCatching { Uri.parse(raw).host?.lowercase() }.getOrNull() }
            .filter { it.isNotBlank() }
            .toSet()
        return host in allowedHosts
    }

                                                                                                                        
    private val EXTERNAL_PLAYER_PKGS = setOf(
        "org.videolan.vlc", "com.mxtech.videoplayer.ad", "com.mxtech.videoplayer.pro",
        "com.brouken.player", "is.xyz.mpv", "com.google.android.exoplayer2.demo"
    )

                                                                                                     
    private fun permOriginOk(r: PermissionRequest): Boolean {
        val o = r.origin ?: return false
        return o.scheme == "https" && o.host == trustedHost && trustedHost.isNotEmpty()
    }

                                                                                                                                      
    private fun launchAllowed(req: WebResourceRequest): Boolean =
        pageTrusted() || (Build.VERSION.SDK_INT >= 24 && req.hasGesture())

    private fun newPageTask(cacheFirst: Boolean = PAGE_CACHE_FIRST): FutureTask<ByteArray?> {
        val app = applicationContext
        val sig = sigSha256()
        return FutureTask<ByteArray?> {
            // TV soğuk açılışta ağ çoğu zaman henüz hazır olmaz: hata göstermeden önce sessizce yeniden dene.
            val deadline = SystemClock.elapsedRealtime() + PAGE_RETRY_WINDOW_MS
            var wait = 1_000L
            var attempt = 1
            var bytes: ByteArray?
            while (true) {
                bytes = runCatching { SecurePage.load(app, BLOB_URL, KEY_URLS, APP_SEC, sig, cacheFirst, onUpdated = { onNewPageDownloaded() }) }.getOrNull()
                if (bytes != null || isFinishing || isDestroyed || SystemClock.elapsedRealtime() + wait >= deadline) break
                bootPerf("page_retry", "attempt=$attempt waitMs=$wait")
                try { Thread.sleep(wait) } catch (e: InterruptedException) { break }
                wait = minOf(wait + 1_000L, 5_000L)
                attempt++
            }
            bytes
        }.also { Thread(it, "UmitPageLoad").start() }
    }

                                                                                                                 
                                                                                                                      
    private fun onNewPageDownloaded() {
        uiHandler.post {
            if (isFinishing || isDestroyed) return@post
            val sinceLaunch = SystemClock.elapsedRealtime() - launchAt
            if (sinceLaunch > 120_000L) return@post
            runCatching {
                pageTask = newPageTask(cacheFirst = true)                                        
                web.loadUrl(REMOTE_URL)
            }
        }
    }

                                                                                                         
    private fun showOfflinePage(reason: String) {
        if (isFinishing || isDestroyed) return
        pageIsReady = true
        bootPerf("offline_fallback", reason)
        runCatching {
            web.stopLoading()
            web.settings.cacheMode = WebSettings.LOAD_DEFAULT
            web.loadDataWithBaseURL(null, OFFLINE_HTML, "text/html", "UTF-8", null)
        }.onFailure {
            hideLaunchSplash(true)
        }
                                                                                         
        uiHandler.postDelayed({ if (launchSplash != null) hideLaunchSplash(true) }, 500L)
    }

                                                                            
    private fun bootPerf(stage: String, detail: String = "") {
        runCatching { CrashReporter.appendOnvoLog(this, "BOOT_$stage", detail) }
        val elapsed = SystemClock.elapsedRealtime() - launchAt
        runCatching { companionBridge.appendVodLogRaw("BOOT_PERF stage=$stage elapsedMs=$elapsed $detail") }
        runCatching { CrashReporter.event(this, stage, "elapsedMs=$elapsed $detail") }
    }

                                                                                                         
    private fun serveBundledFont(req: WebResourceRequest): WebResourceResponse? {
        val uri = req.url
        if (uri.host != Uri.parse(REMOTE_URL).host) return null
        val name = uri.path?.removePrefix("/.umit-fonts/") ?: return null
        if (!Regex("font-0[1-7]\\.woff").matches(name)) return null
        return runCatching {
            val stream = assets.open("umit-fonts/$name")
            WebResourceResponse(
                "font/woff", null, 200, "OK",
                mapOf("Cache-Control" to "public, max-age=31536000", "Access-Control-Allow-Origin" to "*"),
                stream
            )
        }.getOrNull()
    }

                                                                                                 
    private fun servePage(): WebResourceResponse {
                                                                                       
                                                                                                    
        val t = pageTask ?: newPageTask(cacheFirst = false)
        pageTask = null
        val waitStarted = SystemClock.elapsedRealtime()
        pageLoading = true
        val bytes = try { t.get(PAGE_WAIT_S, TimeUnit.SECONDS) } catch (e: Exception) { null } finally { pageLoading = false }
        bootPerf("page_response", "waitMs=${SystemClock.elapsedRealtime() - waitStarted} htmlBytes=${bytes?.size ?: 0}")
        val hdr = mapOf("Cache-Control" to "no-store")
        return if (bytes != null)
            WebResourceResponse("text/html", "UTF-8", 200, "OK", hdr, ByteArrayInputStream(withSpeechShim(bytes)))
        else
            WebResourceResponse("text/html", "UTF-8", 200, "OK", hdr, ByteArrayInputStream(OFFLINE_HTML.toByteArray(Charsets.UTF_8)))
    }

                                                                                                                      
    private val speechShim: String by lazy {
        runCatching { assets.open("umit_native.js").bufferedReader(Charsets.UTF_8).use { it.readText() } }.getOrDefault("")
    }

                                                                                                                        
                                                                                                           
                                                                                               
                                                                                                     
                                                                                                                  
    private fun lowEndTvBootstrap(): String {
        val lowEnd = runCatching { DevicePerformance.isLowEnd(this) }.getOrDefault(false)
        if (!lowEnd) return ""
        val hw = listOf(Build.HARDWARE, Build.BOARD, Build.DEVICE, Build.PRODUCT, Build.MANUFACTURER)
            .joinToString(" ").lowercase()
        val allwinner = hw.contains("allwinner") || hw.contains("sunxi")
        if (!onTvDevice && !allwinner) return ""
        val mem = android.app.ActivityManager.MemoryInfo()
        runCatching { (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(mem) }
        val oneGb = if (mem.totalMem in 1L until 1_600L * 1024L * 1024L)
            "try{if(localStorage.getItem('umit_1gb')!=='0'){window.__umit1gb=true;document.documentElement.classList.add('umit-1gb');}}catch(e){}" else ""
        return oneGb + "(function(){try{var r=document.documentElement;if(!r)return;window.__umitLowEnd=true;window.__umitUltra=true;r.classList.add('umit-lowend','umit-lowend-tv','perf-lite','umit-lite','umit-vidlean','umit-hd-lean');}catch(e){}})();"
    }

    private fun withSpeechShim(src: ByteArray): ByteArray {
                                                                                                          
        // JS hatasının yığın izini tanı penceresine yazar (satır:sütun ile yerini bulmak için)
        val errTrace = "window.addEventListener('error',function(e){try{if(e.error&&e.error.stack)console.error('STACK '+String(e.error.stack).slice(0,350));}catch(x){}});\n"
        val shim = errTrace + speechShim + "\n;" + lowEndTvBootstrap() + extraHeadScript()
        if (shim.isEmpty()) return src
        val head = String(src, 0, minOf(src.size, 8192), Charsets.ISO_8859_1)                                            
        val m = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(head) ?: return src
        val at = m.range.last + 1
        val ins = ("<script>" + shim.replace("</script", "<\\/script") + "</script>").toByteArray(Charsets.UTF_8)
        val out = ByteArray(src.size + ins.size)
        System.arraycopy(src, 0, out, 0, at)
        System.arraycopy(ins, 0, out, at, ins.size)
        System.arraycopy(src, at, out, at + ins.size, src.size - at)
        return out
    }

                                                                                                           
    private fun remoteClient(): WebViewClient = object : WebViewClient() {
        private var phase = 0                                                                 
        private var mainDocGeneration = 0
        private var finishedGeneration = -1
        private fun isMainDocument(v: WebView, url: String?): Boolean =
            url != null && url == v.url && (url.startsWith(REMOTE_URL) || url.startsWith("data:"))
        override fun shouldInterceptRequest(v: WebView, req: WebResourceRequest): WebResourceResponse? {
            if (!req.isForMainFrame) return serveBundledFont(req)
            val clean = req.url.buildUpon().clearQuery().fragment(null).build().toString().trimEnd('/')
            return if (clean == REMOTE_URL) servePage() else null
        }
        override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
            val u = req.url.toString()
            val launchOk = launchAllowed(req)
            return when {
                u.startsWith("http://action_exit") -> { if (pageTrusted()) exitCompletely(); true }
                u.startsWith("intent:") -> { if (launchOk && !tryBuiltinPlayer(u)) openIntent(u); true }
                                                                                                                     
                u.startsWith("file:") -> true
                u.startsWith("http:") || u.startsWith("https:") ||
                    u.startsWith("blob:") || u.startsWith("data:") || u.startsWith("about:") -> false
                else -> { if (launchOk) runCatching { startActivity(Intent(Intent.ACTION_VIEW, req.url)) }; true }
            }
        }
        @Suppress("OVERRIDE_DEPRECATION")
        override fun onRenderProcessGone(v: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                                                                                              
                                                                                                  
            slog("WebView renderer sonlandı: crashed=${detail.didCrash()}, priority=${detail.rendererPriorityAtExit()}")
            runCatching { companionBridge.appendVodLogRaw("NATIVE_RENDERER_GONE crashed=${detail.didCrash()} priority=${detail.rendererPriorityAtExit()} url=${v.url ?: ""}") }
            runCatching { CrashReporter.rendererGone(this@MainActivity, detail.didCrash(), detail.rendererPriorityAtExit(), v.url) }
            if (v === web && !isFinishing && !isDestroyed && !rendererRecoveryInProgress) {
                                                                                                         
                                                                                                                         
                rendererRecoveryInProgress = true
                val relaunch = Intent(applicationContext, this@MainActivity::class.java).apply {
                    action = intent.action
                    data = intent.data
                    replaceExtras(intent)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                val appCtx = applicationContext
                uiHandler.post {
                    if (!isFinishing && !isDestroyed) {
                        runCatching { if (::nv.isInitialized) nv.onHostStop() }
                        runCatching { if (::gv.isInitialized) gv.onHostStop() }
                        runCatching { v.stopLoading() }
                        val now = SystemClock.elapsedRealtime()
                        rendererGoneCount = if (now - rendererGoneAt < 120_000L) rendererGoneCount + 1 else 1
                        rendererGoneAt = now
                        val delay = when {
                            rendererGoneCount >= 3 -> 8000L
                            rendererGoneCount == 2 -> 3000L
                            else -> 1500L
                        }
                        finish()
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                            runCatching { appCtx.startActivity(relaunch) }
                        }, delay)
                    }
                }
            }
            return true
        }
        override fun onPageCommitVisible(v: WebView, url: String?) {
            super.onPageCommitVisible(v, url)
            if (!isMainDocument(v, url)) return
            bootPerf("first_commit_visible", "url=${url ?: ""}")
            injectEarlyCss()
            hideLaunchSplash()
        }
        override fun onPageFinished(v: WebView, url: String?) {
            super.onPageFinished(v, url)
                                                                                                               
            if (!isMainDocument(v, url)) return
            if (url != null && url.startsWith(REMOTE_URL)) {
                if (finishedGeneration == mainDocGeneration) return
                finishedGeneration = mainDocGeneration
            }
            bootPerf("page_finished", "url=${url ?: ""}")
            runCatching { CrashReporter.appendOnvoLog(this@MainActivity, "WEB_PAGE_FINISHED", "generation=$mainDocGeneration") }
            injectEarlyCss()
                                                                                                                     
            runCatching { if (::nv.isInitialized) nv.ensureVideoOutput(2500L) }
                                                                                                          
                                                                                                             
                                                                                               
            if (earlyActive && !earlyRevealed && !earlySafetyPosted) {
                earlySafetyPosted = true
                uiHandler.postDelayed({ earlyReveal() }, 25000)
            }
            if (onTvDevice && !diagShown) { diagShown = true; uiHandler.postDelayed({ if (!pageIsReady) showDiag() }, 45000) }
            hideLaunchSplash()
            if (!onTvDevice) v.evaluateJavascript(PIP_SHIM_JS, null)                                                             
            if (onTvDevice && DevicePerformance.isLowEnd(this@MainActivity)) {
                v.evaluateJavascript("(function(){window.__umitLowEnd=true;var r=document.documentElement;if(r)r.classList.add('umit-lowend-tv','perf-lite','umit-vidlean','umit-hd-lean');})();", null)
            }
            if (NATIVE_MAIN_PLAYER && url != null && url.startsWith(REMOTE_URL)) v.evaluateJavascript(HOOK_JS, null)
            if (url != null && url.startsWith(REMOTE_URL)) {
                                                                                                          
                fun deliverNativeReport(attempt: Int) {
                    runCatching {
                        val sentAt = CrashReporter.consumeLastSentAt(this@MainActivity)
                        if (sentAt > 0L) {
                            v.evaluateJavascript("(function(){var t=$sentAt;if(window.umitShowIssueSentModal){window.umitShowIssueSentModal(t);}else{window.__umitPendingIssueSentAt=t;}})();", null)
                        } else if (attempt < 60 && CrashReporter.hasPendingReport(this@MainActivity) && !isFinishing && !isDestroyed) {
                            uiHandler.postDelayed({ deliverNativeReport(attempt + 1) }, 1000L)
                        }
                    }
                }
                deliverNativeReport(0)
            }
        }
        override fun onPageStarted(v: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            super.onPageStarted(v, url, favicon)
            if (url != null && url == v.url && url.startsWith(REMOTE_URL)) mainDocGeneration++
            if (!isMainDocument(v, url)) return
            bootPerf("page_started", "url=${url ?: ""}")
            runCatching { CrashReporter.appendOnvoLog(this@MainActivity, "WEB_PAGE_STARTED", "generation=$mainDocGeneration") }
            injectEarlyCss()
            if (!onTvDevice) v.evaluateJavascript(PIP_SHIM_JS, null)                                                             
            if (NATIVE_MAIN_PLAYER && url != null && url.startsWith(REMOTE_URL)) v.evaluateJavascript(HOOK_JS, null)
                                                                              
            if (phase == 2 && url == REMOTE_URL) {
                phase = 0
                v.settings.cacheMode = WebSettings.LOAD_DEFAULT
            }
        }
        @Suppress("DEPRECATION")
        override fun onReceivedError(v: WebView, code: Int, desc: String?, url: String?) {
            runCatching { CrashReporter.appendOnvoLog(this@MainActivity, "WEB_RESOURCE_ERROR", "code=$code description=${desc.orEmpty()} url=${url.orEmpty()}") }
            if (url != REMOTE_URL || phase == 2) return
            if (phase == 0) {
                phase = 1
                toast("Sunucuya ulaşılamadı, son açılan sürüm deneniyor")
                v.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                v.loadUrl(REMOTE_URL)
                return
            }
            phase = 2
            showOfflinePage("webview_network_error_$code")
        }
    }

                                                                    
               
                                                                    
    private fun hasAudioPerm(): Boolean =
        Build.VERSION.SDK_INT < 23 ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun hasCameraPerm(): Boolean =
        Build.VERSION.SDK_INT < 23 ||
            checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

                                                                         
    private fun grantable(r: PermissionRequest): Array<String> = r.resources.filter {
        (it == PermissionRequest.RESOURCE_VIDEO_CAPTURE && hasCameraPerm()) ||
            (it == PermissionRequest.RESOURCE_AUDIO_CAPTURE && hasAudioPerm())
    }.toTypedArray()

    private fun requestAudioPerm() {
        if (Build.VERSION.SDK_INT >= 23)
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO)
    }

                                                                                                                                
                                                                                                
    private fun askOverlayOnce() {
        if (carHosted || onTvDevice) return
        runCatching {
            if (android.provider.Settings.canDrawOverlays(this)) return
            val sp = getSharedPreferences("umittv", MODE_PRIVATE)
                                                                                                                      
            val asked = sp.getInt("overlay_asked_n", 0)
            if (asked >= 4) return
            sp.edit().putInt("overlay_asked_n", asked + 1).apply()
            toast("Araçta açılması için ÜmitTV'ye \"Diğer uygulamaların üzerinde göster\" izni verin")
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")))
        }
    }

                                                                                      
    private fun askAudioOnce() {
        val sp = getSharedPreferences("umittv", MODE_PRIVATE)
        if (!hasAudioPerm() && !sp.getBoolean("audio_asked", false)) {
            sp.edit().putBoolean("audio_asked", true).apply()
            requestAudioPerm()
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        val ok = res.isNotEmpty() && res[0] == PackageManager.PERMISSION_GRANTED
        when (code) {
            REQ_AUDIO -> {
                pendingPermReq?.let {
                    if (ok) it.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) else it.deny()
                }
                pendingPermReq = null
                val p = pendingSpeech; pendingSpeech = null
                if (ok) p?.invoke() else if (p != null) {
                    toast("Mikrofon izni verilmedi – Ayarlar > Uygulamalar > ÜmitTV > İzinler")
                    jsSR("error", JSONObject().put("error", "not-allowed")); jsSR("end")
                }
            }
            REQ_WEB_MEDIA -> {
                pendingPermReq?.let {
                    val g = grantable(it)
                    if (g.isNotEmpty()) it.grant(g) else it.deny()
                    if (!hasCameraPerm() && it.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                        toast("Kamera izni verilmedi – Ayarlar > Uygulamalar > ÜmitTV > İzinler")
                }
                pendingPermReq = null
            }
            REQ_STORAGE -> {
                if (!ok && pickImagesOnly) {
                    logoEvent(JSONObject().put("t", "error").put("stage", "depolama izni")
                        .put("msg", "Depolama izni verilmedi. Ayarlar > Uygulamalar > ÜmitTV > İzinler")
                        .put("detail", "READ_EXTERNAL_STORAGE reddedildi. Android SDK ${Build.VERSION.SDK_INT}"))
                    finishFile(null)
                } else showDirDialog(Environment.getExternalStorageDirectory())
            }
        }
    }

                                                                    
                                                           
                                                                    
                                                                                                                 
                                                           
    inner class VideoBridge {
        private fun trusted(): Boolean = isTrustedUrl(web.url)
        private fun ui(f: () -> Unit) = runOnUiThread { if (trusted()) f() }

        @JavascriptInterface
        fun load(url0: String, ua0: String, referer0: String, startMs: Double, autoplay: Boolean, kind: String) = ui {
                                                                                          
            val csMeta = com.umitm0d.tvizle.cs.CsEngine.metaFor(url0)
            val url = url0
            val referer = csMeta?.referer?.takeIf { it.isNotBlank() } ?: referer0
            val ua = csMeta?.headers?.entries?.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: ua0
            val sourceKind = when (csMeta?.type?.uppercase()) {
                "M3U8" -> "hls"
                "DASH" -> "dash"
                else -> kind
            }
            if (url.startsWith("http://") || url.startsWith("https://") || (url.startsWith("file:///") && isRecFile(url))) {
                                                                                                                                                
                if (qZapRaw != null && url != earlyUrl) return@ui
                if (earlyActive && !earlyAdopted) {
                    earlyAdopted = true
                    earlyAdoptAt = android.os.SystemClock.elapsedRealtime()
                                                                                                       
                    if (url == earlyUrl && nv.earlyHealthy()) { nv.resendInfo(); mirrorLoadToCar(url, ua, referer, startMs.toLong(), autoplay, sourceKind, csMeta); return@ui }
                }
                nv.load(url, ua, referer, startMs.toLong(), autoplay, sourceKind, csMeta)
            }
        }

                                                                                                                                          
        @JavascriptInterface
        fun lastLive(url: String, ua: String, referer: String, kind: String, live: Boolean) = ui {
            if (qZapRaw != null && url != earlyUrl) return@ui
            val e = getSharedPreferences("umittv", MODE_PRIVATE).edit()
            if (live && (url.startsWith("http://") || url.startsWith("https://")))
                e.putString("el_url", url).putString("el_ua", ua).putString("el_ref", referer).putString("el_kind", kind)
                    .remove("el_vod").remove("el_pos")
            else e.remove("el_url").remove("el_vod").remove("el_pos")
            e.apply()
        }

                                                                                                                   
        @JavascriptInterface
        fun chList(json: String) = ui {
            Thread {
                runCatching {
                    val t = File(filesDir, "ch.json.tmp")
                    t.writeText(json, Charsets.UTF_8)
                    t.renameTo(File(filesDir, "ch.json"))
                }
            }.start()
        }

                                                                                                                  
        @JavascriptInterface
        fun qSynced() = ui { qZapRaw = null }

                                                                                                                              
        @JavascriptInterface
        fun lastVod(url: String, ua: String, referer: String, kind: String, contentId: String) = ui {
            if (qZapRaw != null && url != earlyUrl) return@ui
            if (!(url.startsWith("http://") || url.startsWith("https://"))) return@ui
            val sp = getSharedPreferences("umittv", MODE_PRIVATE)
            val e = sp.edit()
            val oldId = sp.getString("el_vod_id", "") ?: ""
            val sameContent = contentId.isNotBlank() && oldId.isNotBlank() && contentId == oldId
                                                                                                       
                                                                                               
            val sameLegacyUrl = contentId.isBlank() && sp.getString("el_url", "") == url
            if (!sp.getBoolean("el_vod", false) || (!sameContent && !sameLegacyUrl)) e.putLong("el_pos", 0L)
            e.putString("el_url", url).putString("el_ua", ua).putString("el_ref", referer).putString("el_kind", kind)
                .putString("el_vod_id", contentId).putBoolean("el_vod", true).apply()
        }

                                                                                                                                          
        @JavascriptInterface
        fun watchNext(kind: String, title: String, subtitle: String, posterUrl: String, posMs: Double, durMs: Double) = ui {
            val ctx = applicationContext
            Thread {
                runCatching { WatchNext.publish(ctx, kind, title, subtitle, posterUrl, posMs.toLong(), durMs.toLong()) }
            }.start()
        }

                                                                                                
        @JavascriptInterface
        fun appVersion(): String = currentVersionName()

        /* Uyku zamanlayıcısı: cihazın ekranını kapatıp uykuya alır (Cihaz Yöneticisi izni ister) */
        @JavascriptInterface
        fun canDeviceSleep(): Boolean = runCatching {
            val dpm = getSystemService(android.content.Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
            dpm.isAdminActive(android.content.ComponentName(this@MainActivity, UmitAdminReceiver::class.java))
        }.getOrDefault(false)

        @JavascriptInterface
        fun requestDeviceSleep() {
            runOnUiThread {
                runCatching {
                    startActivity(android.content.Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                            android.content.ComponentName(this@MainActivity, UmitAdminReceiver::class.java))
                        .putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "Uyku zamanlayıcısı süre dolunca ekranı kapatabilsin."))
                }
            }
        }

        @JavascriptInterface
        fun deviceSleep(): Boolean = runCatching {
            (getSystemService(android.content.Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager).lockNow()
            true
        }.getOrDefault(false)

                                                                                       
        @JavascriptInterface
        fun streamMbps(): Double = try { nv.measuredMbps() } catch (e: Throwable) { -1.0 }

                                                                                                                        
        @JavascriptInterface
        @Suppress("DEPRECATION")
        fun wifiMbps(): Int = try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val nc = cm.getNetworkCapabilities(cm.activeNetwork)
            if (nc == null || !nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) -1
            else {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
                val ls = wm.connectionInfo?.linkSpeed ?: -1
                if (ls > 0) ls else -1
            }
        } catch (e: Throwable) { -1 }

                                                                                                                                           
        @JavascriptInterface
        fun isEarly(): Boolean = earlyActive && !earlyRevealed

                                                                                                                   
        @JavascriptInterface
        fun pageReady() = ui {
            runCatching { getSharedPreferences("umittv", MODE_PRIVATE).edit().putBoolean("boot_ok", true).apply() }
            val firstReady = !pageIsReady
            pageIsReady = true
            if (firstReady) bootPerf("page_ready")
            if (earlyActive) earlyReveal() else hideLaunchSplash(true)
        }

                                                                                                            
        private fun isRecFile(u: String): Boolean = try {
            val p = Uri.parse(u).path ?: return false
            java.io.File(p).canonicalPath.startsWith(recDir.canonicalPath + java.io.File.separator)
        } catch (e: Exception) { false }

                                                                                         
        private val recDir by lazy { (getExternalFilesDir("kayitlar") ?: java.io.File(filesDir, "kayitlar")).also { it.mkdirs() } }
        private val rec by lazy { Recorder(recDir) { nv.recSource() } }
                                                                                                     
                                                                                         
        private fun recOk(): Boolean {
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return pageTrusted()
            val res = java.util.concurrent.atomic.AtomicBoolean(false)
            val latch = java.util.concurrent.CountDownLatch(1)
            runOnUiThread { try { res.set(pageTrusted()) } catch (_: Exception) {} finally { latch.countDown() } }
            return try { latch.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS) && res.get() } catch (_: Exception) { false }
        }
                                                                                                           
                                                                                                                                         
                                                                                                       
        private val nfStore = java.util.concurrent.ConcurrentHashMap<String, String>()
        private val NF_MAX_CHARS = 48 * 1024 * 1024

        private fun nfGet(url0: String, ua: String, referer: String, timeoutMs: Int): Pair<Int, String> {
            var url = url0
            var hops = 0
            while (true) {
                val conn = (URL(url).openConnection() as HttpURLConnection)
                try {
                    conn.connectTimeout = timeoutMs
                    conn.readTimeout = timeoutMs
                    conn.instanceFollowRedirects = false
                    conn.requestMethod = "GET"
                    conn.setRequestProperty("User-Agent",
                        if (ua.isNotBlank()) ua
                        else "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36")
                    conn.setRequestProperty("Accept", "*/*")
                    if (referer.isNotBlank()) conn.setRequestProperty("Referer", referer)
                    val code = conn.responseCode
                    if (code in 301..308 && code != 304 && code != 306) {
                        val loc = conn.getHeaderField("Location")
                        if (loc.isNullOrBlank()) return Pair(code, "")
                        if (++hops > 8) throw java.io.IOException("Çok fazla yönlendirme")
                        url = URL(URL(url), loc).toString()
                        if (!(url.startsWith("http://") || url.startsWith("https://"))) throw java.io.IOException("Geçersiz yönlendirme")
                        continue
                    }
                    val stream = if (code >= 400) conn.errorStream else conn.inputStream
                    val bos = NfBuf()
                    if (stream != null) stream.use { ins ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            bos.write(buf, 0, n)
                            if (bos.size() > NF_MAX_CHARS) throw java.io.IOException("Yanıt çok büyük")
                        }
                    }
                    var raw: ByteArray = bos.rawBuf()
                    var rawLen = bos.size()
                                                                                                             
                    if (rawLen > 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()) {
                        val out = NfBuf()
                        java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(raw, 0, rawLen)).use { gz ->
                            val b2 = ByteArray(64 * 1024)
                            while (true) {
                                val n = gz.read(b2)
                                if (n < 0) break
                                out.write(b2, 0, n)
                                if (out.size() > NF_MAX_CHARS) throw java.io.IOException("Açılmış yanıt çok büyük")
                            }
                        }
                        raw = out.rawBuf()
                        rawLen = out.size()
                    }
                    var text = String(raw, 0, rawLen, Charsets.UTF_8)
                    raw = ByteArray(0)
                    if (text.isNotEmpty() && text[0] == '\uFEFF') text = text.substring(1)
                    return Pair(code, text)
                } finally {
                    try { conn.disconnect() } catch (_: Throwable) {}
                }
            }
        }

        @JavascriptInterface
        fun httpFetch(id: String, url: String, ua: String, referer: String, timeoutMs: Int): Boolean {
            if (!recOk()) return false
            if (id.isEmpty() || id.length > 64) return false
            if (!(url.startsWith("http://") || url.startsWith("https://"))) return false
            val to = timeoutMs.coerceIn(3000, 60000)
            val t = Thread {
                var status = 0
                var err: String? = null
                var text = ""
                try {
                    val r = nfGet(url, ua, referer, to)
                    status = r.first
                    text = r.second
                } catch (e: Throwable) {
                    err = ((e.javaClass.simpleName) + ": " + (e.message ?: "")).take(200)
                }
                if (err == null) {
                    while (nfStore.size >= 2) { val k = nfStore.keys.firstOrNull() ?: break; nfStore.remove(k) }                                                                           
                    nfStore[id] = text
                }
                val len = text.length
                val errJs = if (err == null) "null" else JSONObject.quote(err)
                val js = "window.__umitNF&&window.__umitNF(" + JSONObject.quote(id) + "," + status + "," + len + "," + errJs + ")"
                runOnUiThread { try { web.evaluateJavascript(js, null) } catch (_: Throwable) {} }
            }
            t.name = "umit-nf"
            t.isDaemon = true
            t.start()
            return true
        }

        @JavascriptInterface
        fun httpFetchChunk(id: String, off: Int, len: Int): String {
            if (!recOk()) return ""
            val t = nfStore[id] ?: return ""
            if (off < 0 || off >= t.length) return ""
            return t.substring(off, minOf(t.length, off + len.coerceIn(1, 1 shl 20)))
        }

        @JavascriptInterface
        fun httpFetchFree(id: String) { nfStore.remove(id) }

        @JavascriptInterface fun recSupported(): Boolean = true
                                                             
        @JavascriptInterface
        fun recStart(): String {
            if (!recOk()) return ""
            val s = nv.recSource()
            if (!(s[0].startsWith("http://") || s[0].startsWith("https://"))) return ""
            return rec.start(s[0], s[1], s[2], s.getOrElse(3) { "" })
        }
        @JavascriptInterface fun recStop(): String = if (recOk()) rec.stop() else "{}"
        @JavascriptInterface fun recStat(): String = if (recOk()) rec.stat() else "{}"
                                                            
        @JavascriptInterface
        fun recUrl(name: String): String = if (!recOk()) "" else (rec.fileOf(name)?.let { Uri.fromFile(it).toString() } ?: "")
        @JavascriptInterface
        fun recDelete(name: String): Boolean = if (!recOk()) false else (rec.fileOf(name)?.delete() ?: true)
                                                     
        @JavascriptInterface
        fun recExport(name: String): Boolean {
            if (!recOk()) return false
            val src = rec.fileOf(name) ?: return false
            return try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val cv = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
                        put(android.provider.MediaStore.Downloads.MIME_TYPE, when (src.extension.lowercase()) { "mp4" -> "video/mp4"; "ts" -> "video/mp2t"; else -> "application/octet-stream" })
                        put(android.provider.MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return false
                    contentResolver.openOutputStream(uri)?.use { o -> src.inputStream().use { it.copyTo(o) } }
                } else {
                    val d = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS); d.mkdirs()
                    src.copyTo(java.io.File(d, name), true)
                }
                true
            } catch (e: Exception) { false }
        }
                                                                                 
                                                                                     
        @Volatile private var pipLastError: String = ""

        @JavascriptInterface
        fun pipSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !onTvDevice

                                                                                                         
        @JavascriptInterface
        fun isTvDevice(): Boolean = onTvDevice

        @JavascriptInterface
        fun pipLastError(): String = if (lastPipFailure.isNotBlank()) lastPipFailure else pipLastError

        @JavascriptInterface
        fun enterPip(): Boolean {
            pipLastError = ""
            lastPipFailure = ""
            if (inPip()) return true
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                pipLastError = "Android 8.0 veya üzeri gerekli"
                return false
            }
                                                                                     
                                                                             
                                                                                                                
                                                                                                                 
            val job = {
                if (!pageTrusted()) {
                    pipLastError = "Güvenilir ÜmitTV sayfası algılanamadı: ${hideSite(web.url ?: "URL yok")}"
                    false
                } else enterNativePip()
            }
            val res = try {
                if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                    job()
                } else {
                    val task = FutureTask<Boolean> { job() }
                    runOnUiThread(task)
                    task.get(5, TimeUnit.SECONDS)
                }
            } catch (e: Exception) {
                pipLastError = "PiP isteği çalıştırılamadı: ${e.javaClass.simpleName} ${e.message ?: ""}".take(180)
                false
            }
                                                                                                 
            val msg = if (res) "PiP açıldı" else "PiP başarısız: " + pipLastError()
            runOnUiThread { android.widget.Toast.makeText(this@MainActivity, msg, android.widget.Toast.LENGTH_LONG).show() }
            return res
        }

        @JavascriptInterface
        fun setAutoPip(enabled: Boolean) {
            autoPipEnabled = enabled                                                               
        }

        @JavascriptInterface fun openYoutube(): Boolean = openYoutubeScreen()
                                                                    
        @JavascriptInterface fun isPlaying(): Boolean = nv.isPlayingForPip
                                                                                                                      
        @JavascriptInterface fun setAvDelay(ms: Int) { AvSync.set(this@MainActivity, ms) }
        @JavascriptInterface fun getAvDelay(): Int = AvSync.get(this@MainActivity)
                                                                                                                                 
        @JavascriptInterface fun boostSupported(): Boolean = true
        @JavascriptInterface fun getBoost(): Int = UmitBoost.percent
        @JavascriptInterface fun setBoost(p: Int) { UmitBoost.save(this@MainActivity, p) }
        /* Cihazın gerçek medya sesi. Basamak 0 ise (sabit ses, ör. bazı HDMI kutuları) sayfa eski davranışa döner. */
        @JavascriptInterface fun getDeviceSteps(): Int = runCatching {
            val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            if (am.isVolumeFixed) 0 else am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
        }.getOrDefault(0)
        @JavascriptInterface fun getDeviceVolume(): Int = runCatching {
            val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            Math.round(am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * 100f / max)
        }.getOrDefault(100)
        @JavascriptInterface fun setDeviceVolume(percent: Int) {
            runCatching {
                val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, Math.round(percent.coerceIn(0, 100) * max / 100f), 0)
            }
        }
        @JavascriptInterface fun fxSupported(): Boolean = true
        @JavascriptInterface fun fxSetEq(band: Int, db: Double) { UmitAudioFx.setEq(band, db.toFloat()) }
        @JavascriptInterface fun fxSetTrim(g: Double) { UmitAudioFx.setTrim(g.toFloat()) }
        @JavascriptInterface fun fxSetComp(th: Double, knee: Double, ratio: Double, att: Double, rel: Double, gain: Double) {
            UmitAudioFx.setComp(th.toFloat(), knee.toFloat(), ratio.toFloat(), att.toFloat(), rel.toFloat(), gain.toFloat())
        }
        @JavascriptInterface fun fxLevelDb(): Double = UmitAudioFx.levelNow().toDouble()
        @JavascriptInterface fun play() = ui { nv.play() }
                                                                                    
        @JavascriptInterface fun pauseUser() = ui { nv.pause() }
        @JavascriptInterface fun pause() = ui { nv.pause() }
        @JavascriptInterface fun seek(ms: Double) = ui { nv.seek(ms.toLong()) }
        @JavascriptInterface fun volume(v: Double, muted: Boolean) = ui { nv.volume(v, muted) }
        @JavascriptInterface fun appVolumePct(): Int = nv.appVolumePct()
        @JavascriptInterface fun appMuted(): Boolean = nv.isAppMuted()
        @JavascriptInterface fun setAppVolume(percent: Int, muted: Boolean) = ui {
            val pct = nv.setAppVolume(percent, muted)
            runCatching { web.evaluateJavascript("window.__umitVolumeSync&&window.__umitVolumeSync($pct,${nv.isAppMuted()})", null) }
        }
        @JavascriptInterface fun setAppMuted(muted: Boolean) = ui {
            nv.setAppMuted(muted)
            val pct = nv.appVolumePct()
            runCatching { web.evaluateJavascript("window.__umitVolumeSync&&window.__umitVolumeSync($pct,${nv.isAppMuted()})", null) }
        }
        @JavascriptInterface fun rate(r: Double) = ui { nv.rate(r) }
        @JavascriptInterface fun stop() = ui { nv.stop() }
                                                                                        
        @JavascriptInterface fun freezeBegin(): Boolean {
                                                                                            
                                                                                              
            return try {
                val task = FutureTask<Boolean> { if (trusted()) nv.freezeBegin() else false }
                if (Looper.myLooper() == Looper.getMainLooper()) task.run() else runOnUiThread(task)
                task.get(2, TimeUnit.SECONDS)
            } catch (_: Throwable) { false }
        }
        @JavascriptInterface fun freezeEnd(force: Boolean) = ui { nv.freezeEnd(force) }
        @JavascriptInterface fun sample(w: Int, h: Int) = ui { nv.sample(w, h) }
        @JavascriptInterface fun retry() = ui { nv.retry() }
                                                                                        
        @JavascriptInterface
        fun orient(mode: String) = ui {
            requestedOrientation = when (mode) {
                "landscape" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                "portrait" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
                                                    
        @JavascriptInterface
        fun gLoad(i: Int, url: String, ua: String, referer: String, kind: String) = ui {
            if (url.startsWith("http://") || url.startsWith("https://")) { nv.gridBegin(); gv.load(i, url, ua, referer, kind) } else gv.reject(i, url)
        }
        @JavascriptInterface fun gStop(i: Int) = ui { gv.stop(i) }
        @JavascriptInterface fun gStopAll() = ui { gv.stopAll(); nv.gridEnd() }
                                                                                                 
        @JavascriptInterface fun mainRecover() = ui { nv.recoverAfterGrid(true) }
        @JavascriptInterface fun gMute(i: Int, muted: Boolean) = ui { gv.mute(i, muted) }
        @JavascriptInterface
        fun gRect(i: Int, x: Double, y: Double, w: Double, h: Double, iw: Double, ih: Double, show: Boolean) =
            ui { gv.rect(i, x, y, w, h, iw, ih, show) }
        @JavascriptInterface fun level(i: Int) = ui { nv.level(i) }
        @JavascriptInterface fun maxHeight(h: Int) = ui { nv.setMaxHeight(h) }
        @JavascriptInterface fun decoder(mode: String) = ui { nv.setDecoder(mode) }
        @JavascriptInterface fun audio(i: Int) = ui { nv.audio(i) }
        @JavascriptInterface
        fun rect(x: Double, y: Double, w: Double, h: Double, iw: Double, ih: Double, show: Boolean, fit: String) =
            ui { nv.rect(x, y, w, h, iw, ih, show, fit) }
        @JavascriptInterface
        fun fx(c: Float, s: Float) = ui { nv.fx(c, s) }
                                                                                                                    
        @JavascriptInterface
        fun bg(css: String) = ui {
            val m = Regex("""rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)""").find(css)
            if (m != null) {
                val r = m.groupValues[1].toInt(); val g = m.groupValues[2].toInt(); val b = m.groupValues[3].toInt()
                val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
                                                                                                                                    
                nv.background(if (mx > 90 && mx - mn > 60) Color.BLACK else Color.rgb(r, g, b))
            }
        }
    }

                                                                    
                                                  
                                                                    
    inner class SpeechBridge {
        @JavascriptInterface
        fun startListening(lang: String, interim: Boolean, maxAlt: Int) {
            runOnUiThread {
                val u = web.url
                                                                                                            
                                                                                         
                val ok = u != null && (u.startsWith(REMOTE_URL) || isTrustedUrl(u))
                if (!ok) {
                    slog("startListening reddedildi, url=$u")
                    jsSR("error", JSONObject().put("error", "not-allowed")); jsSR("end")
                    return@runOnUiThread
                }
                slog("WebView sesli komut isteği: lang=$lang tv=$onTvDevice izin=${hasAudioPerm()}")
                                                                                      
                                                                                        
                scheduleSpeechLogExport(18_000L)
                try {
                    startSpeech(lang.ifBlank { "tr-TR" }, interim, maxAlt.coerceIn(1, 5))
                } catch (t: Throwable) {
                    slog("sesli komut başlatma istisnası: ${t.javaClass.simpleName} ${t.message}")
                    jsSR("error", JSONObject().put("error", if (!hasAudioPerm()) "not-allowed" else "audio-capture"))
                    jsSR("end")
                }
            }
        }
                                                                                                                            
        @JavascriptInterface
        fun scanQr() {
            runOnUiThread {
                if (!isTrustedUrl(web.url)) { jsQr(null, "fail"); return@runOnUiThread }
                startQrScan()
            }
        }
                                                                                                   
                                                                                     
        @JavascriptInterface
        fun playNative(url: String, ua: String, referer: String) {
            runOnUiThread {
                val page = web.url
                if (page == null || !page.startsWith(REMOTE_URL)) return@runOnUiThread
                val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return@runOnUiThread
                if (parsed.scheme !in setOf("http", "https") || parsed.host.isNullOrBlank()) return@runOnUiThread
                val headers = android.os.Bundle().apply {
                    if (ua.isNotBlank()) putString("User-Agent", ua.take(512))
                    if (referer.isNotBlank()) putString("Referer", referer.take(2048))
                }
                val path = (parsed.lastPathSegment ?: "").substringAfterLast('.', "").lowercase()
                val preferredMime = when (path) {
                    "m3u8", "m3u" -> "application/vnd.apple.mpegurl"
                    "mpd" -> "application/dash+xml"
                    "mp4", "m4v" -> "video/mp4"
                    "mkv" -> "video/x-matroska"
                    "webm" -> "video/webm"
                    "avi" -> "video/x-msvideo"
                    "mov" -> "video/quicktime"
                    "ts", "m2ts" -> "video/mp2t"
                    else -> "video/*"
                }
                val mimeTypes = listOf(preferredMime, "video/*", "application/vnd.apple.mpegurl",
                    "application/x-mpegURL", "application/dash+xml", "application/octet-stream", "*/*").distinct()
                val targets = linkedMapOf<String, Intent>()
                for (mime in mimeTypes) {
                    val probe = Intent(Intent.ACTION_VIEW).setDataAndType(parsed, mime)
                        .addCategory(Intent.CATEGORY_DEFAULT)
                    if (headers.size() > 0) probe.putExtra("com.android.browser.headers", headers)
                    val matches = runCatching { packageManager.queryIntentActivities(probe, 0) }.getOrDefault(emptyList())
                    for (match in matches) {
                        val info = match.activityInfo ?: continue
                        if (info.packageName == packageName) continue
                        if (!targets.containsKey(info.packageName)) {
                            targets[info.packageName] = Intent(probe)
                                .setClassName(info.packageName, info.name)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    }
                }
                if (targets.isNotEmpty()) {
                    val choices = targets.values.toList()
                    val chooser = Intent.createChooser(choices.first(), "Videoyu hangi uygulamada açmak istiyorsunuz?")
                    if (choices.size > 1) {
                        chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, choices.drop(1).take(8).toTypedArray())
                    }
                    runCatching { startActivity(chooser) }.onFailure {
                        toast("Harici oynatıcı açılamadı; ÜmitTV oynatıcısı kullanılıyor")
                        openBuiltinPlayer(url, ua, referer)
                    }
                } else {
                    toast("Uyumlu harici oynatıcı bulunamadı; ÜmitTV oynatıcısı açılıyor")
                    openBuiltinPlayer(url, ua, referer)
                }
            }
        }

        private fun openBuiltinPlayer(url: String, ua: String, referer: String) {
            if (url.isBlank() || isFinishing || isDestroyed) return
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                playerLaunchPending = true
                try {
                    startActivity(Intent(this@MainActivity, PlayerActivity::class.java)
                        .putExtra(PlayerActivity.EXTRA_URL, url)
                        .putExtra(PlayerActivity.EXTRA_UA, ua)
                        .putExtra(PlayerActivity.EXTRA_REFERER, referer))
                } catch (t: Throwable) {
                    playerLaunchPending = false
                    android.util.Log.e("UmitTV", "Yerleşik oynatıcı açılamadı", t)
                    Toast.makeText(this@MainActivity, "Oynatıcı açılamadı: ${t.javaClass.simpleName}", Toast.LENGTH_LONG).show()
                }
            }
        }
                                                                           
        @JavascriptInterface
        fun openYoutube(): Boolean = openYoutubeScreen()
                                                                                                                  
        @JavascriptInterface
        fun apkUpdatePending(): Boolean = updArgs != null
                                                                                                                                 
        @JavascriptInterface
        fun getUpdateMode(): String = this@MainActivity.updateMode()
        @JavascriptInterface
        fun setUpdateMode(mode: String) {
            runOnUiThread {
                val u = web.url
                if (u == null || !u.startsWith(REMOTE_URL)) return@runOnUiThread
                this@MainActivity.getSharedPreferences("umittv", MODE_PRIVATE).edit()
                    .putString("upd_mode", if (mode == "manual") "manual" else "auto").apply()
            }
        }
        @JavascriptInterface
        fun getAutoInstall(): Boolean = this@MainActivity.getSharedPreferences("umittv", MODE_PRIVATE).getBoolean("upd_autoinstall", false)
        @JavascriptInterface
        fun setAutoInstall(on: Boolean) {
            runOnUiThread {
                val u = web.url
                if (u == null || !u.startsWith(REMOTE_URL)) return@runOnUiThread
                this@MainActivity.getSharedPreferences("umittv", MODE_PRIVATE).edit().putBoolean("upd_autoinstall", on).apply()
                if (on) maybeAutoInstall()
            }
        }
        @JavascriptInterface
        fun checkUpdateNow() {
            runOnUiThread {
                val u = web.url
                if (u == null || !u.startsWith(REMOTE_URL)) return@runOnUiThread
                this@MainActivity.checkUpdateNow()
            }
        }
        @JavascriptInterface
        fun stopListening() {
            runOnUiThread {
                val r = recognizer ?: return@runOnUiThread
                if (!sessLive) { slog("stopListening yoksayıldı: oturum zaten bitti"); return@runOnUiThread }
                val g = recGen
                                                                                 
                                                                                  
                runCatching { r.stopListening() }.onFailure { slog("stopListening hata: ${it.javaClass.simpleName}") }
                                                                                         
                uiHandler.postDelayed({
                    if (g == recGen && recognizer === r) {
                        slog("stopListening watchdog: zorla kapatıldı " + micDiag())
                        destroyRecognizer(immediate = true)
                        jsSR("end")
                    }
                }, REC_STOP_GRACE_MS)
            }
        }
        @JavascriptInterface
        fun exportSpeechLog() { runOnUiThread { if (isTrustedUrl(web.url)) this@MainActivity.exportSpeechLog(force = true) } }
        @JavascriptInterface
        fun cancelListening() { runOnUiThread { destroyRecognizer(immediate = true) } }
        @JavascriptInterface
        fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(this@MainActivity)
    }

                                                                                                                       
    private fun startQrScan() {
        try {
            val opts = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE)
                .build()
            com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(this, opts)
                .startScan()
                .addOnSuccessListener { b -> jsQr(b.rawValue ?: "", "") }
                .addOnCanceledListener { jsQr(null, "cancel") }
                .addOnFailureListener { e -> slog("qr tarayıcı hatası: ${e.javaClass.simpleName} ${e.message}"); jsQr(null, "fail") }
        } catch (t: Throwable) {
            slog("qr tarayıcı başlatılamadı: ${t.javaClass.simpleName} ${t.message}")
            jsQr(null, "fail")
        }
    }

    private fun jsQr(text: String?, err: String) {
        web.evaluateJavascript("window.__umitQR&&window.__umitQR(${JSONObject.quote(text ?: "")},${JSONObject.quote(err)})", null)
    }

    private fun jsSR(type: String, data: JSONObject = JSONObject()) {
        web.evaluateJavascript("window.__umitSR&&window.__umitSR('$type',$data)", null)
    }

    private val noopRecListener = object : RecognitionListener {
        override fun onReadyForSpeech(p: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onError(e: Int) {}
        override fun onResults(b: Bundle?) {}
        override fun onPartialResults(b: Bundle?) {}
        override fun onEvent(t: Int, b: Bundle?) {}
    }

                                                                                                                            
                                                                                                                   
                                                                                                                      
                                         
    private fun destroyRecognizer(sessionEnded: Boolean = false, immediate: Boolean = false) {
        recGen++
        startToken++                                                      
        sessLive = false
        val r = recognizer
        recognizer = null
        if (r == null) return
        runCatching { r.setRecognitionListener(noopRecListener) }                                          
        if (!sessionEnded) runCatching { r.cancel() }
                                                                                                                                         
                                                                                                                                      
                                                                                                                                                         
        val delay = if (sessionEnded) 450L else REC_DESTROY_DELAY_MS                                                              
        lastRecDestroyAt = SystemClock.uptimeMillis() + delay                                                   
        uiHandler.postDelayed({
            runCatching { r.destroy() }
            slog("tanıyıcı yok edildi " + micDiag())
        }, delay)
    }

                                                                          
                                                                                                                             
                                                                                                                   
                                                                                                                           
                                                                
    private var lastSvcKillAt = 0L
    private fun killVoiceServices(why: String) {
        lastSvcKillAt = SystemClock.uptimeMillis()
        try {
            val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
            for (pkg in listOf("com.google.android.katniss", "com.google.android.googlequicksearchbox")) {
                runCatching { am.killBackgroundProcesses(pkg) }
            }
            slog("ses servisi süreçleri sonlandırıldı ($why)")
        } catch (t: Throwable) { slog("ses servisi sonlandırılamadı: ${t.javaClass.simpleName}") }
    }
    private fun canKillVoiceServices() = lastSvcKillAt == 0L || SystemClock.uptimeMillis() - lastSvcKillAt > 15_000L

                                                       
    private var keyAt = 0L                                                                                                   
    private var silentFails = 0                                                      
    private var sessStartAt = 0L

                                                                                                            
    private val speechLogExportTask = Runnable {
        if (!isDestroyed) exportSpeechLog(force = true, notify = false)
    }

    private fun slog(msg: String) {
        android.util.Log.i("UmitSpeech", msg)
        runCatching {
            val f = File(getExternalFilesDir(null) ?: filesDir, "speech_log.txt")
            f.parentFile?.mkdirs()
            if (f.length() > 100_000L) f.writeText("")
            f.appendText(java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date()) + " " + msg + "\n")
        }.onFailure { android.util.Log.w("UmitSpeech", "özel günlük yazılamadı", it) }
                                                                                                 
        scheduleSpeechLogExport(1_200L)
    }

    private var lastLogExport = 0L

                                                                                                            
    private fun exportSpeechLog(force: Boolean = false, notify: Boolean = force) {
        val now = SystemClock.uptimeMillis()
        if (!force && lastLogExport != 0L && now - lastLogExport < 5_000L) return
        lastLogExport = now
        try {
            val src = File(getExternalFilesDir(null) ?: filesDir, "speech_log.txt")
            if (!src.exists() || src.length() == 0L) { if (notify) toast("Henüz ses günlüğü yok"); return }
            val bytes = src.readBytes()
            runCatching {
                val txt = String(bytes, Charsets.UTF_8).takeLast(60_000)
                web.evaluateJavascript("try{window.umitSpeechLogUpload&&window.umitSpeechLogUpload(" + org.json.JSONObject.quote(txt) + ")}catch(e){}", null)
            }
            var saved = false
            if (Build.VERSION.SDK_INT >= 29) {
                val resolver = contentResolver
                val collection = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val projection = arrayOf(android.provider.MediaStore.MediaColumns._ID)
                val selection = android.provider.MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + android.provider.MediaStore.MediaColumns.RELATIVE_PATH + "=?"
                val args = arrayOf("umit_speech_log.txt", android.os.Environment.DIRECTORY_DOWNLOADS + "/")
                var existing: android.net.Uri? = null
                runCatching { resolver.query(collection, projection, selection, args, null)?.use { c -> if (c.moveToFirst()) existing = android.content.ContentUris.withAppendedId(collection, c.getLong(0)) } }
                val uri = existing ?: resolver.insert(collection, android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "umit_speech_log.txt")
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
                })
                if (uri != null) {
                    resolver.openOutputStream(uri, if (existing != null) "wt" else "w")?.use { it.write(bytes); it.flush(); saved = true }
                }
            } else {
                val d = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                if (d.exists() || d.mkdirs()) { File(d, "umit_speech_log.txt").writeBytes(bytes); saved = true }
            }
            if (!saved) {
                val appDownloads = getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: File(filesDir, "Download")
                if (!appDownloads.exists()) appDownloads.mkdirs()
                File(appDownloads, "umit_speech_log.txt").writeBytes(bytes)
                saved = true
                android.util.Log.w("UmitSpeech", "Ortak Downloads yazımı başarısız; uygulama Downloads klasörüne yedeklendi: ${appDownloads.absolutePath}")
            }
            android.util.Log.i("UmitSpeech", "günlük dışa aktarıldı bytes=${bytes.size} ortakDownloads=$saved")
            if (notify) toast("Ses günlüğü kaydedildi")
        } catch (t: Throwable) {
            android.util.Log.e("UmitSpeech", "günlük dışa aktarılamadı: ${t.message}", t)
            if (notify) toast("Günlük kaydedilemedi: ${t.message ?: "izin/depolama hatası"}")
        }
    }

                                                                       
    private fun scheduleSpeechLogExport(delayMs: Long = 700L) {
        uiHandler.removeCallbacks(speechLogExportTask)
        uiHandler.postDelayed(speechLogExportTask, delayMs.coerceAtLeast(0L))
    }

                                                                                                                     
    private fun micDiag(): String = try {
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        val ins = if (Build.VERSION.SDK_INT >= 23)
            am.getDevices(android.media.AudioManager.GET_DEVICES_INPUTS).joinToString(",") { it.type.toString() } else "?"
        var act = 0; var sil = 0
        if (Build.VERSION.SDK_INT >= 24) {
            val l = am.activeRecordingConfigurations
            act = l.size
            if (Build.VERSION.SDK_INT >= 29) sil = l.count { it.isClientSilenced }
        }
        "giris=[$ins] aktifKayit=$act sessiz=$sil mod=${am.mode} micMute=${am.isMicrophoneMute}"
    } catch (e: Throwable) { "diag-hata" }

                                                                                                                                     
    private fun prepareAudioForMic() {
        try {
            val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            if (am.isMicrophoneMute) { am.isMicrophoneMute = false; slog("mic mute kapatıldı") }
            if (am.mode == android.media.AudioManager.MODE_IN_COMMUNICATION) { am.mode = android.media.AudioManager.MODE_NORMAL; slog("ses modu NORMAL'e döndürüldü") }
        } catch (e: Throwable) { }
        slog("hazırlık: tv=$onTvDevice izin=${hasAudioPerm()} tanıma=${SpeechRecognizer.isRecognitionAvailable(this)} servisler=${recServices().joinToString { it.flattenToShortString() }} " + micDiag())
        try {                                                                                                 
            val svc = android.provider.Settings.Secure.getString(contentResolver, "voice_recognition_service")
            val am2 = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            val names = if (Build.VERSION.SDK_INT >= 23) am2.getDevices(android.media.AudioManager.GET_DEVICES_INPUTS).joinToString(";") { "${it.type}:${it.productName}" } else "?"
            slog("servis=$svc cihazlar=$names")
        } catch (_: Throwable) {}
    }

                                                                                                               
                                                                                                                            
                                                                            
                                                                              
                                                                                         
    private var speechIntentPending = false
    private fun launchSystemSpeechIntent(lang: String, maxAlt: Int, reason: String) {
        if (speechIntentPending || isFinishing || isDestroyed) return
        if (!hasAudioPerm()) {
            pendingSpeech = { launchSystemSpeechIntent(lang, maxAlt, "izin sonrası") }
            requestAudioPerm()
            return
        }
        val tag = if (lang.length == 2) lang.lowercase() + "-" + lang.uppercase() else lang
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, maxAlt.coerceIn(1, 5))
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Ümit TV – Sesli arama")
        }
        val handler = runCatching { packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) }.getOrNull()
        if (handler == null) {
            slog("sistem ses tanıma arayüzü bulunamadı ($reason)")
            jsSR("error", JSONObject().put("error", "service-not-allowed")); jsSR("end")
            return
        }
        try {
            speechIntentPending = true
            slog("Android sistem ses tanıma yedeği açılıyor: $reason / $tag")
            startActivityForResult(intent, REQ_SPEECH_INTENT)
        } catch (t: Throwable) {
            speechIntentPending = false
            slog("sistem ses tanıma açılamadı: ${t.javaClass.simpleName} ${t.message}")
            jsSR("error", JSONObject().put("error", "service-not-allowed")); jsSR("end")
        }
    }

    private fun startSpeech(lang: String, interim: Boolean, maxAlt: Int, attempt: Int = 0) {
                                                                                                     
                                                                                                
        if (!hasAudioPerm()) {
            pendingSpeech = { startSpeech(lang, interim, maxAlt) }
            requestAudioPerm()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            slog("yerel SpeechRecognizer servisi yok → Android sistem tanıma arayüzü")
            destroyParked("servis yok")
            destroyRecognizer(immediate = true)
            launchSystemSpeechIntent(lang, maxAlt, "SpeechRecognizer kullanılamıyor")
            return
        }
        prepareAudioForMic()
        if (silentFails >= 2) slog("üst üste $silentFails sessiz oturum → tam sıfırlama")
        if (silentFails >= 2) destroyParked("tam sıfırlama")
        if (silentFails >= 2 && canKillVoiceServices()) killVoiceServices("üst üste $silentFails sessiz oturum")
                                                                                    
                                                                       
        val hasParkedRecognizer = keepRec != null
        destroyRecognizer(immediate = true)
        val token = startToken
        val wait = if (hasParkedRecognizer) 0L else
            (lastRecDestroyAt + REC_COOLDOWN_MS - SystemClock.uptimeMillis()).coerceIn(0L, REC_COOLDOWN_MS + REC_DESTROY_DELAY_MS)
        if (wait > 0L) {
            slog("önceki tanıyıcı kapanışı için ${wait}ms bekleniyor")
            uiHandler.postDelayed({ if (token == startToken) beginSpeech(lang, interim, maxAlt, attempt) }, wait)
        } else {
            beginSpeech(lang, interim, maxAlt, attempt)
        }
    }

                                                                                                                     
                                                                                                                       
    private var noMatchStreak = 0
    private var lastNoMatchAt = 0L

                                                                            
                                                                      

    private fun beginSpeech(lang: String, interim: Boolean, maxAlt: Int, attempt: Int) {
        val gen = recGen
        if (noMatchStreak > 0 && SystemClock.uptimeMillis() - lastNoMatchAt > 90_000L) noMatchStreak = 0
        val variant = if (onTvDevice) noMatchStreak % 3 else 0
                                                                                                      
                                                                                                   
                                                                                                                                                          
        val svcs = if (silentFails >= 2) recServices() else emptyList()
                                                                                            
                                                                                      
        val serviceIndex = if (silentFails >= 2) Math.floorMod(silentFails - 2, svcs.size.coerceAtLeast(1))
            else Math.floorMod(attempt, svcs.size.coerceAtLeast(1))
        val comp = svcs.getOrNull(serviceIndex)
        val reuse = if (comp == null) keepRec else null
        if (reuse != null) { keepRec = null; uiHandler.removeCallbacks(keepIdleRunnable); slog("park edilmiş tanıyıcı yeniden kullanılıyor") }
        else destroyParked("yeni oturum")
        val r = reuse ?: try {
            if (comp != null) { slog("alternatif servis: ${comp.flattenToShortString()}"); SpeechRecognizer.createSpeechRecognizer(this, comp) }
            else SpeechRecognizer.createSpeechRecognizer(this)
        } catch (t: Throwable) { slog("servis seçilemedi: ${t.javaClass.simpleName}"); SpeechRecognizer.createSpeechRecognizer(this) }
        recognizer = r
        sessLive = true
        var gotAny = false
        var lastPartial: JSONArray? = null
        var ready = false
        var heard = false
        var rmsMax = -100f                                                                                                                          
        sessStartAt = SystemClock.uptimeMillis()
        val tag = if (lang.length == 2) lang.lowercase() + "-" + lang.uppercase() else lang
        slog("oturum başladı attempt=$attempt lang=$lang locale=$tag maxAlt=${maxAlt.coerceIn(3, 5)} tv=$onTvDevice varyant=$variant")

        r.setRecognitionListener(object : RecognitionListener {
            private fun live() = gen == recGen
            override fun onReadyForSpeech(p: Bundle?) { if (live()) { ready = true; slog("hazır (" + (SystemClock.uptimeMillis() - sessStartAt) + " ms, tuştan " + (if (keyAt > 0L) (SystemClock.uptimeMillis() - keyAt).toString() else "?") + " ms)"); jsSR("start"); jsSR("audiostart") } }
            override fun onBeginningOfSpeech() { if (live()) { heard = true; slog("konuşma algılandı rmsMax=" + rmsMax); jsSR("speechstart") } }
            override fun onRmsChanged(v: Float) { if (v > rmsMax) rmsMax = v }
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { if (live()) jsSR("speechend") }
            override fun onEvent(t: Int, b: Bundle?) {}
            override fun onPartialResults(b: Bundle?) {
                if (!live()) return
                val a = alts(b)
                if (a.length() > 0) {
                    gotAny = true
                    lastPartial = a
                    jsSR("result", JSONObject().put("alts", a).put("final", false))
                }
            }
            override fun onResults(b: Bundle?) {
                if (!live()) return
                val a = alts(b)
                sessLive = false
                slog("sonuç: ${a.length()} alternatif")
                scheduleSpeechLogExport(500L)
                if (a.length() > 0) { silentFails = 0; noMatchStreak = 0; jsSR("result", JSONObject().put("alts", a).put("final", true)) }
                jsSR("end")
                releaseRecognizer(r, gen)                                                                             
            }
            override fun onError(e: Int) {
                if (!live()) return
                sessLive = false
                slog("hata kodu=$e heard=$heard ready=$ready gotAny=$gotAny rmsMax=$rmsMax " + micDiag())
                                                                                               
                val p = lastPartial
                if (p != null && e == SpeechRecognizer.ERROR_NO_MATCH) {
                    silentFails = 0; noMatchStreak = 0
                    jsSR("result", JSONObject().put("alts", p).put("final", true)); jsSR("end")
                    releaseRecognizer(r, gen)
                    return
                }
                if (onTvDevice && heard && !gotAny && e == SpeechRecognizer.ERROR_NO_MATCH) {
                    noMatchStreak++; lastNoMatchAt = SystemClock.uptimeMillis()
                    slog("boş sonuç (kod 7) → sonraki deneme varyantı=${noMatchStreak % 3}")
                }
                                                                                     
                                                                                            
                if (onTvDevice && !gotAny && !speechIntentPending &&
                    (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                        e == SpeechRecognizer.ERROR_AUDIO || e == SpeechRecognizer.ERROR_CLIENT ||
                        e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)) {
                    slog("TV: yerel tanıma kod=$e → Android sistem tanıma yedeği")
                    destroyRecognizer(sessionEnded = true)
                    val t = startToken
                    uiHandler.postDelayed({ if (t == startToken) launchSystemSpeechIntent(lang, maxAlt, "yerel tanıma kodu $e") }, REC_COOLDOWN_MS + 250L)
                    return
                }
                scheduleSpeechLogExport(500L)
                                                                                                                                                        
                if (!heard && !gotAny && rmsMax <= -1.5f && attempt == 0 && canKillVoiceServices() &&
                    (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                    silentFails++
                    destroyRecognizer(sessionEnded = true)
                    val t = startToken
                    uiHandler.postDelayed({ if (t == startToken) killVoiceServices("mikrofon ölü rms=$rmsMax") }, 800L)
                    uiHandler.postDelayed({ if (t == startToken) beginSpeech(lang, interim, maxAlt, attempt + 1) }, 800L + REC_COOLDOWN_MS + 700L)
                    return
                }
                                                                                                  
                if (!gotAny && attempt < 2 && (e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                            e == SpeechRecognizer.ERROR_CLIENT || e == 10                              )) {
                    destroyRecognizer(sessionEnded = true)
                    val t = startToken
                    uiHandler.postDelayed({
                        if (t == startToken) beginSpeech(lang, interim, maxAlt, attempt + 1)
                    }, REC_COOLDOWN_MS + 250L)
                    return
                }
                                                                                                            
                if (!heard && !gotAny && (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                            e == SpeechRecognizer.ERROR_AUDIO || e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY)) {
                    silentFails++
                    if (silentFails == 2) toast("Mikrofon sesi gelmiyor (kod $e) – ${micDiag()} tetik=" + (if (SystemClock.uptimeMillis() - lastMicSourceAt < 20_000L) lastMicSource else "sayfa"))
                    if (silentFails >= 2) uiHandler.postDelayed({ exportSpeechLog() }, 20_000L)
                } else if (heard || gotAny) silentFails = 0
                val code = when (e) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "no-speech"
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                    SpeechRecognizer.ERROR_SERVER -> "network"
                    SpeechRecognizer.ERROR_AUDIO -> "audio-capture"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "not-allowed"
                    SpeechRecognizer.ERROR_CLIENT -> "aborted"
                    12, 13 -> "language-not-supported"
                    else -> "service-not-allowed"
                }
                jsSR("error", JSONObject().put("error", code))
                jsSR("end")
                releaseRecognizer(r, gen)
            }
        })

        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                if (variant == 2) RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH else RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
                                                                                                                                        
                                                                                                                                           
            if (!onTvDevice) putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, variant != 1)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, if (variant == 1) 1 else maxAlt.coerceIn(3, 5))
            if (!onTvDevice) {
                                                                                    
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
                putExtra("android.speech.extra.SPEECH_INPUT_MINIMUM_LENGTH_MILLIS", 700)
                putExtra("android.speech.extra.SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS", 1100)
                putExtra("android.speech.extra.SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS", 1650)
            }
                                                                                                                  
            if (!onTvDevice && Build.VERSION.SDK_INT >= 33) {
                putStringArrayListExtra("android.speech.extra.BIASING_STRINGS", arrayListOf(
                    "kanal aç", "sonraki kanal", "önceki kanal", "geri dön", "duraklat", "oynat", "devam et",
                    "kaldığım yerden devam et", "ses aç", "ses kapat", "sesi yükselt", "sesi azalt",
                    "TRT 1", "TRT Haber", "ATV", "Kanal D", "Show TV", "Star TV", "NOW TV", "TV8",
                    "beIN Sports", "A Spor", "A Haber", "NTV", "CNN Türk", "HaberTürk", "Bloomberg HT"
                ))
            }
            if (!onTvDevice) putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
                                                                                   
                                                                    
        val startListeningNow = {
            if (gen == recGen && recognizer === r) {
                try {
                    r.startListening(i)
                } catch (e: Exception) {
                    slog("startListening hata: ${e.javaClass.simpleName}")
                    destroyRecognizer()
                    jsSR("error", JSONObject().put("error", "service-not-allowed")); jsSR("end")
                }
            }
        }
        try {
            if (onTvDevice || variant == 1) throw IllegalStateException("bip atlandı (TV: 36.x'te bip yoktu, mikrofon yolunu etkiliyor)")                                                 
            val tone = android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 45)
            tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 85)
            uiHandler.postDelayed({ runCatching { tone.release() } }, 180L)
            uiHandler.postDelayed({ startListeningNow() }, 120L)
        } catch (_: Throwable) {
            startListeningNow()
        }
                                                                                                                     
        uiHandler.postDelayed({
            if (gen == recGen && recognizer === r && !ready) {
                slog("bekçi: 6 sn'de hazır olmadı")
                silentFails++                                                                                                 
                destroyRecognizer()
                val t = startToken
                if (attempt < 2) {
                    uiHandler.postDelayed({ if (t == startToken) beginSpeech(lang, interim, maxAlt, attempt + 1) }, REC_COOLDOWN_MS + REC_DESTROY_DELAY_MS + 100L)
                } else {
                    jsSR("error", JSONObject().put("error", "no-speech")); jsSR("end")
                }
            }
        }, REC_READY_TIMEOUT_MS)
    }

                                                                                                                   
    private fun releaseRecognizer(r: SpeechRecognizer, gen: Int) {
        uiHandler.post { if (gen == recGen && recognizer === r) { if (REC_REUSE) parkRecognizer(r, gen) else destroyRecognizer(sessionEnded = true) } }
    }

    private fun alts(b: Bundle?): JSONArray {
        val arr = JSONArray()
        if (b == null) return arr
        val l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return arr
        val c = b.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
        for (i in l.indices) {
            arr.put(JSONObject().put("t", l[i]).put("c", (c?.getOrNull(i) ?: 0.9f).toDouble()))
        }
        return arr
    }

                                                                    
                    
                                                                    
    private fun finishFile(uris: Array<Uri>?) {
        fileCb?.onReceiveValue(uris)
        fileCb = null
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        if (req == REQ_SPEECH_INTENT) {
            speechIntentPending = false
            if (res == Activity.RESULT_OK && data != null) {
                val matches = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty()
                    .map { it.trim() }.filter { it.isNotEmpty() }.take(5)
                if (matches.isNotEmpty()) {
                    val alts = JSONArray()
                    matches.forEachIndexed { index, value ->
                        alts.put(JSONObject().put("t", value).put("c", if (index == 0) 0.95 else 0.75))
                    }
                    jsSR("start"); jsSR("audiostart")
                    jsSR("result", JSONObject().put("alts", alts).put("final", true))
                    jsSR("end")
                    slog("Android sistem ses tanıma sonucu alındı (${matches.size} alternatif)")
                } else {
                    jsSR("error", JSONObject().put("error", "no-speech")); jsSR("end")
                }
            } else {
                jsSR("error", JSONObject().put("error", "aborted")); jsSR("end")
                slog("Android sistem ses tanıma kullanıcı tarafından kapatıldı")
            }
            return
        }
        if (req == REQ_FILE) {
            val r = WebChromeClient.FileChooserParams.parseResult(res, data)
            finishFile(r)
            return
        }
        if (req == REQ_INSTALL_SRC) {
            checkPendingInstallResume(fromResult = true)
            return
        }
        @Suppress("DEPRECATION")
        super.onActivityResult(req, res, data)
    }

                                                                                                
    private fun pickFileFallback() {
        if (Build.VERSION.SDK_INT >= 23 &&
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), REQ_STORAGE)
            return
        }
        showDirDialog(Environment.getExternalStorageDirectory())
    }

    // ── Logo yükleme: dosyayı WebView yerine uygulama okur, ilerleme ve hata sayfaya bildirilir ──
    private fun logoEvent(o: JSONObject) {
        runOnUiThread {
            if (isFinishing || isDestroyed || !::web.isInitialized || !pageTrusted()) return@runOnUiThread
            web.evaluateJavascript("window.__umitLogo&&window.__umitLogo($o)", null)
        }
    }

    private fun cancelFilePick() {
        if (pickImagesOnly) logoEvent(JSONObject().put("t", "cancel"))
        finishFile(null)
    }

    private fun pickLogoFile(f: File) {
        // Sayfa eski sürümse (__umitLogo yoksa) önceki yöntem aynen çalışır.
        web.evaluateJavascript("typeof window.__umitLogo") { r ->
            if (r?.trim('"') == "function" && pageTrusted()) {
                finishFile(null)
                Thread({ readLogo(f) }, "UmitLogoRead").start()
            } else finishFile(arrayOf(Uri.fromFile(f)))
        }
    }

    private fun readLogo(f: File) {
        var stage = "dosya kontrolü"
        fun progress(pct: Int, text: String) =
            logoEvent(JSONObject().put("t", "progress").put("pct", pct).put("text", text))
        fun info(): String =
            "Dosya: ${f.absolutePath}\nBoyut: ${f.length()} bayt\nVar: ${f.exists()}  Okunabilir: ${f.canRead()}\n" +
                "Depolama izni: ${Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED}\n" +
                "Cihaz: ${Build.MANUFACTURER} ${Build.MODEL}  Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
        try {
            progress(0, "Dosya açılıyor: ${f.name}")
            val size = f.length()
            if (!f.isFile || size <= 0L) throw java.io.IOException("Dosya boş ya da bulunamadı")
            if (size > 25L * 1024 * 1024) throw java.io.IOException("Dosya çok büyük (en fazla 25 MB)")

            stage = "dosya okuma"
            val out = java.io.ByteArrayOutputStream(size.toInt())
            f.inputStream().use { input ->
                val buf = ByteArray(32 * 1024)
                var done = 0L
                var last = -1
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (done > 25L * 1024 * 1024) throw java.io.IOException("Dosya çok büyük (en fazla 25 MB)")
                    val pct = (done * 60 / size).toInt().coerceAtMost(60)
                    if (pct >= last + 5 || pct == 60) { last = pct; progress(pct, "Okunuyor: ${done / 1024} / ${size / 1024} KB") }
                }
            }
            val bytes = out.toByteArray()

            stage = "resim çözme"
            progress(70, "Resim çözülüyor…")
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0)
                throw java.io.IOException("Bu dosya resim olarak açılamadı (bozuk ya da desteklenmeyen biçim)")
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 384) sample *= 2
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            var bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                ?: throw java.io.IOException("Resim çözülemedi (${bounds.outWidth}x${bounds.outHeight}, ${bounds.outMimeType})")

            stage = "küçültme"
            progress(85, "Küçültülüyor: ${bounds.outWidth}x${bounds.outHeight}")
            val k = minOf(1f, 384f / maxOf(bmp.width, bmp.height))
            val m = android.graphics.Matrix()
            m.postScale(k, k)
            // Telefon fotoğraflarındaki yön bilgisi
            val turn = runCatching {
                when (android.media.ExifInterface(java.io.ByteArrayInputStream(bytes))
                    .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                    3 -> 180f
                    6 -> 90f
                    8 -> 270f
                    else -> 0f
                }
            }.getOrDefault(0f)
            m.postRotate(turn)
            bmp = android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)

            stage = "sayfaya aktarma"
            progress(95, "Uygulamaya aktarılıyor…")
            val png = java.io.ByteArrayOutputStream()
            if (!bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, png))
                throw java.io.IOException("PNG'ye dönüştürülemedi")
            val url = "data:image/png;base64," + android.util.Base64.encodeToString(png.toByteArray(), android.util.Base64.NO_WRAP)
            logoEvent(JSONObject().put("t", "data").put("url", url).put("info", info()))
        } catch (e: Throwable) {
            slog("logo yükleme hatası ($stage): $e")
            logoEvent(JSONObject().put("t", "error").put("stage", stage)
                .put("msg", e.message ?: e.javaClass.simpleName)
                .put("detail", "${e.javaClass.name}: ${e.message}\n${info()}"))
        }
    }

    private fun showDirDialog(dir: File) {
        val items = ArrayList<Pair<String, File>>()
        dir.parentFile?.let { items.add(Pair("⬆  ..  (üst klasör)", it)) }
        // Dahili hafızanın kökünde takılı USB / SD kartları da listele
        if (dir == Environment.getExternalStorageDirectory()) {
            getExternalFilesDirs(null).filterNotNull()
                .map { File(it.absolutePath.substringBefore("/Android/")) }
                .filter { it != dir }
                .forEach { items.add(Pair("💾  USB / SD: " + it.name, it)) }
        }
        val kids = (dir.listFiles() ?: emptyArray<File>())
            .filter { !it.name.startsWith(".") && it.canRead() }
            .filter { !pickImagesOnly || it.isDirectory || it.extension.lowercase() in listOf("png", "jpg", "jpeg", "webp", "gif", "bmp") }
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
        for (k in kids) items.add(Pair((if (k.isDirectory) "📁  " else "📄  ") + k.name, k))

        AlertDialog.Builder(this)
            .setTitle(dir.absolutePath)
            .setItems(items.map { it.first }.toTypedArray()) { d, which ->
                val f = items[which].second
                d.dismiss()
                if (f.isDirectory) showDirDialog(f) else if (pickImagesOnly) pickLogoFile(f) else finishFile(arrayOf(Uri.fromFile(f)))
            }
            .setNegativeButton("İptal") { _, _ -> cancelFilePick() }
            .setOnCancelListener { cancelFilePick() }
            .show()
    }

                                                                    
                                           
                                                                    
                                                              
    private fun zapDirection(code: Int): Int = when (code) {
        KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT, 272                          -> 1
        KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS, 273                           -> -1
        else -> 0
    }

                                                                                                               
    private fun zap(next: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (now - lastZap < 120) return                                                             
        lastZap = now
        val js = "(function(n){try{" +
            "var live=(typeof mediaMode!=='undefined'&&mediaMode==='live');" +
            "var key=live?(n?'ChannelUp':'ChannelDown'):(n?'MediaTrackNext':'MediaTrackPrevious');" +
            "var kc=live?(n?166:167):(n?87:88);" +
            "var o={key:key,code:key,keyCode:kc,which:kc,bubbles:true,cancelable:true};" +
            "var t=document.activeElement||document.body;" +
            "t.dispatchEvent(new KeyboardEvent('keydown',o));" +
            "t.dispatchEvent(new KeyboardEvent('keyup',o));" +
            "}catch(e){}})(" + (if (next) "true" else "false") + ")"
        web.evaluateJavascript(js, null)
    }

    private fun playPause() {
        web.evaluateJavascript(
            "(function(){try{var o={key:'MediaPlayPause',code:'MediaPlayPause',keyCode:179,which:179,bubbles:true,cancelable:true};" +
                "var t=document.activeElement||document.body;t.dispatchEvent(new KeyboardEvent('keydown',o));" +
                "t.dispatchEvent(new KeyboardEvent('keyup',o));}catch(e){}})()", null
        )
    }

                                                                                           
    private fun expandFromPip() {
        runCatching {
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun inPip(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode

                                                                                                               
    private var micHintShown = false
                                                                                                                              
    private val micFgHeartbeat = object : Runnable {
        override fun run() {
            if (!onTvDevice || inPip() || isFinishing || isDestroyed) return
            MicAccessibility.writeForegroundFlag(applicationContext, true)
            uiHandler.postDelayed(this, 4_000L)
        }
    }
    private fun publishMicFg(forceOff: Boolean = false) {
        val on = !forceOff && onTvDevice && !inPip()
                                                                                           
                                                                                            
        uiHandler.removeCallbacks(micFgHeartbeat)
        MicAccessibility.writeForegroundFlag(applicationContext, on)
        if (on) uiHandler.postDelayed(micFgHeartbeat, 4_000L)
    }
    private var micRecvOn = false
                                                              
    private val micUpReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action != MicAccessibility.ACTION_MIC_UP) return
            val action = i.getIntExtra("action", KeyEvent.ACTION_DOWN)
            if (action == KeyEvent.ACTION_UP) {
                onMicKeyUpFromService()
            } else {
                slog("mikrofon tuşu (servis süreci, DOWN) kod=${i.getIntExtra("kc", -1)} tarama=${i.getIntExtra("sc", -1)}")
                onMicKeyFromService()
            }
        }
    }
    private fun registerMicReceiver() {
        if (micRecvOn) return
        runCatching { registerReceiver(micUpReceiver, IntentFilter(MicAccessibility.ACTION_MIC_UP)); micRecvOn = true }
    }
    private fun unregisterMicReceiver() {
        if (!micRecvOn) return
        runCatching { unregisterReceiver(micUpReceiver) }; micRecvOn = false
    }
                                                                                                                                    
    private fun micServiceEnabled(): Boolean = runCatching {
        val v = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        v.contains("$packageName/") && v.contains("MicAccessibility")
    }.getOrDefault(false) || MicAccessibility.readFlag(this, MicAccessibility.SVC)

    private fun isAssistIntent(i: Intent?): Boolean = when (i?.action) {
        Intent.ACTION_ASSIST, Intent.ACTION_VOICE_COMMAND, Intent.ACTION_SEARCH_LONG_PRESS, "android.intent.action.VOICE_ASSIST" -> true
        else -> false
    }
                                                                                                                                       
    private fun onAssistIntent(i: Intent?) {
        if (!isAssistIntent(i) || !onTvDevice) return
        keyAt = SystemClock.uptimeMillis(); silentFails = 0; slog("asistan niyeti yakalandı: ${i?.action}")
        var tries = 0
        fun attempt() {
            if (isFinishing || isDestroyed || !::web.isInitialized) return
            if (!isTrustedUrl(web.url)) { if (++tries < 40) uiHandler.postDelayed({ attempt() }, 750); return }
            web.evaluateJavascript(
                "(function(){try{if(typeof toggleVoiceCommand==='function'){if(typeof voiceListening!=='undefined'&&voiceListening)return 2;toggleVoiceCommand();return 1}}catch(e){}return 0})()"
            ) { r -> if (r == "0" && ++tries < 40) uiHandler.postDelayed({ attempt() }, 750) }
        }
        attempt()
    }

                                                                                 
                                                                                    
                                                                                                
    private var lastMicKeyTriggerAt = 0L
    private var lastMicSource = ""
    private var lastMicSourceAt = 0L
    private fun triggerInAppVoiceFromKey(source: String) {
        lastMicSource = source; lastMicSourceAt = SystemClock.uptimeMillis()
        val now = SystemClock.uptimeMillis()
        if (now - lastMicKeyTriggerAt in 0L..650L) {
            slog("yinelenen mikrofon olayı atlandı: $source")
            return
        }
        lastMicKeyTriggerAt = now
        keyAt = now
        silentFails = 0                                                                                         
        slog("sesli komut tuşu: $source")
        triggerInAppVoice()
                                                                                                                 
                                                                                                                
        uiHandler.postDelayed({ exportSpeechLog() }, 20_000L)
    }

                                                                          
    fun onMicKeyFromService() {
        if (!onTvDevice || inPip()) return
        triggerInAppVoiceFromKey("erişilebilirlik servisi")
    }
    private fun onMicKeyUpFromService() {
        if (!onTvDevice || inPip()) return
        if (keyAt > 0L && SystemClock.uptimeMillis() - keyAt > 600L) {
            val r = recognizer
            if (r != null && sessLive) { slog("servis tuş bırakıldı → stopListening"); runCatching { r.stopListening() } }
        }
        keyAt = 0L
    }
                                                                                                      
    private fun hintMicService() {
                                                                            
        micHintShown = true
    }

    private var voiceTriggerGeneration = 0
    private fun triggerInAppVoice() {
        if (!::web.isInitialized) return
        val generation = ++voiceTriggerGeneration
        var attempts = 0
        fun tryStart() {
            if (generation != voiceTriggerGeneration || isFinishing || isDestroyed) return
            if (!::web.isInitialized || !isTrustedUrl(web.url)) {
                if (++attempts < 24) uiHandler.postDelayed({ tryStart() }, 250L)
                else slog("sesli komut başlatılamadı: güvenilir sayfa hazır değil")
                return
            }
            web.evaluateJavascript(
                "(function(){try{if(typeof toggleVoiceCommand!=='function')return 0;if(typeof voiceListening!=='undefined'&&voiceListening)return 2;toggleVoiceCommand();return 1}catch(e){return -1}})()"
            ) { result ->
                if (generation != voiceTriggerGeneration) return@evaluateJavascript
                val value = result?.trim('"')
                if (value == "1" || value == "2") {
                    slog(if (value == "2") "sesli komut zaten dinliyor" else "sesli komut arayüzü başlatıldı")
                } else if (++attempts < 24) {
                    uiHandler.postDelayed({ tryStart() }, 250L)
                } else {
                    slog("sesli komut JS köprüsü hazır değil; sonuç=$value")
                    toast("Sesli komut açılamadı. Uygulamayı yeniden başlatıp mikrofon iznini kontrol et")
                }
            }
        }
        tryStart()
    }

    override fun onSearchRequested(): Boolean {
        if (onTvDevice) { triggerInAppVoiceFromKey("onSearchRequested"); return true }
        return super.onSearchRequested()
    }

                                                                                                          
                                                                                                           
                                                                                                       
                                                                      
    private fun navKeyCodeFor(e: KeyEvent): Int {
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER -> return 0                    
            280                            -> return KeyEvent.KEYCODE_DPAD_UP
            281                              -> return KeyEvent.KEYCODE_DPAD_DOWN
            282                              -> return KeyEvent.KEYCODE_DPAD_LEFT
            283                               -> return KeyEvent.KEYCODE_DPAD_RIGHT
        }
                                                       
        if (e.keyCode == KeyEvent.KEYCODE_UNKNOWN || e.keyCode == 0) {
            return when (e.scanCode) {
                103 -> KeyEvent.KEYCODE_DPAD_UP                 
                108 -> KeyEvent.KEYCODE_DPAD_DOWN                       
                105 -> KeyEvent.KEYCODE_DPAD_LEFT                       
                106 -> KeyEvent.KEYCODE_DPAD_RIGHT                       
                352, 28 -> KeyEvent.KEYCODE_DPAD_CENTER                           
                else -> 0
            }
        }
        return 0
    }

    private var hatX = 0
    private var hatY = 0
    private fun sendNavKey(code: Int, down: Boolean) {
        val t = SystemClock.uptimeMillis()
        dispatchKeyEvent(KeyEvent(t, t, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, 0))
    }
    private fun hatToKeys(x: Int, y: Int) {
        if (x != hatX) {
            if (hatX != 0) sendNavKey(if (hatX < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT, false)
            if (x != 0) sendNavKey(if (x < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT, true)
            hatX = x
        }
        if (y != hatY) {
            if (hatY != 0) sendNavKey(if (hatY < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN, false)
            if (y != 0) sendNavKey(if (y < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN, true)
            hatY = y
        }
    }
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        try {
            val src = ev.source
            if (ev.action == MotionEvent.ACTION_MOVE &&
                (src and android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK) {
                val x = ev.getAxisValue(MotionEvent.AXIS_HAT_X).let { if (it > 0.5f) 1 else if (it < -0.5f) -1 else 0 }
                val y = ev.getAxisValue(MotionEvent.AXIS_HAT_Y).let { if (it > 0.5f) 1 else if (it < -0.5f) -1 else 0 }
                if (x != hatX || y != hatY) { hatToKeys(x, y); return true }
                if (x != 0 || y != 0) return true
            }
        } catch (_: Throwable) {}
        return super.dispatchGenericMotionEvent(ev)
    }

                                                                                                                       
                                                                                                                               
                                                                                                                               
                                                                                                                                
    private var lastNavPassAt = 0L
    private val navRepeatGapMs: Long by lazy { if (DevicePerformance.isLowEnd(this)) 120L else 80L }

    private fun isZapNavKey(code: Int): Boolean = when (code) {
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> true
        else -> false
    }

                                                                                                              
    private fun tooFastNavRepeat(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - lastNavPassAt < navRepeatGapMs) return true
        lastNavPassAt = now
        return false
    }

    private val backTimes = LongArray(3)
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
                                                                                                              
        val navFix = navKeyCodeFor(e)
        if (navFix != 0) {
            return dispatchKeyEvent(KeyEvent(e.downTime, e.eventTime, e.action, navFix, e.repeatCount, e.metaState))
        }
        diagKey(e)
                                                                                                                                     
        if (e.action == KeyEvent.ACTION_DOWN && isZapNavKey(e.keyCode)) {
            runCatching { nv.noteUserActivity() }
            if (e.repeatCount > 0) { if (tooFastNavRepeat()) return true } else lastNavPassAt = SystemClock.uptimeMillis()
        }
                                                                            
                                                                            
        if (e.action == KeyEvent.ACTION_DOWN && e.keyCode != KeyEvent.KEYCODE_UNKNOWN && userKeyAt == 0L) userKeyAt = SystemClock.uptimeMillis()
                                                                                                                                    
        if (!inPip() && (e.keyCode == KeyEvent.KEYCODE_VOLUME_UP || e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                e.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE || e.keyCode == 164         )) {
            val isMuteKey = e.keyCode != KeyEvent.KEYCODE_VOLUME_UP && e.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN
            if (e.action == KeyEvent.ACTION_DOWN && (e.repeatCount == 0 || !isMuteKey)) {                                                     
                val action = when (e.keyCode) {
                    KeyEvent.KEYCODE_VOLUME_UP -> "up"
                    KeyEvent.KEYCODE_VOLUME_DOWN -> "down"
                    else -> "mute"
                }
                runOnUiThread {
                    val js = "if(window.__umitAdjustVolumeFromNative){window.__umitAdjustVolumeFromNative('$action');}else{window.__umitShowVolumeModal&&window.__umitShowVolumeModal(50,false);}"
                    runCatching { web.evaluateJavascript(js, null) }
                }
            }
            return true
        }
                                                                                                    
                                                                                                            
        if (onTvDevice && !inPip() && e.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && !MicAccessibility.isTypingKey(e)) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
                triggerInAppVoiceFromKey("MediaPlayPause/179")
            } else if (e.action == KeyEvent.ACTION_UP && keyAt > 0L && SystemClock.uptimeMillis() - keyAt > 600L) {
                val r = recognizer
                if (r != null && sessLive) runCatching { r.stopListening() }
                keyAt = 0L
            }
            return true
        }
        if (onTvDevice && !inPip() && MicAccessibility.isMic(e)) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) { hintMicService(); triggerInAppVoiceFromKey("keyCode=${e.keyCode}, scanCode=${e.scanCode}") }
                                                                                                                                          
            if (e.action == KeyEvent.ACTION_UP && keyAt > 0L && SystemClock.uptimeMillis() - keyAt > 600L) {
                val r = recognizer
                if (r != null && sessLive) { slog("tuş bırakıldı → stopListening"); runCatching { r.stopListening() } }
            }
            return true
        }
                                                                                                                     
        if (inPip()) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_GUIDE,
                KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) expandFromPip()
                    return true
                }
            }
        }
        if (SHOW_KEYCODES && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0)
            toast("Tuş kodu: ${e.keyCode} (${KeyEvent.keyCodeToString(e.keyCode)})")
                                                                                                               
        // Küçük kapsül görünürken MENÜ / INFO / yeşil tuş büyütür
        if (updMini != null && (e.keyCode == KeyEvent.KEYCODE_MENU || e.keyCode == KeyEvent.KEYCODE_INFO || e.keyCode == KeyEvent.KEYCODE_PROG_GREEN)) {
            if (e.action == KeyEvent.ACTION_UP) { updHidden = false; ensureUpdBanner() }
            return true
        }
        val ub = updBanner
        if (ub != null && e.keyCode == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP) onUpdBack()
            return true
        }
                                                                                                                             
                                                                                     
        if (ub != null && !ub.hasFocus()) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (e.action == KeyEvent.ACTION_DOWN) {
                        val t: View? = updBtn?.takeIf { it.visibility == View.VISIBLE } ?: updInfoBtn ?: updCard
                        if (t?.requestFocus() == true) return true                                                         
                    } else if (updBtn?.hasFocus() == true || updCard?.hasFocus() == true) return true
                }
            }
        }
        if (ub != null && ub.hasFocus()) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> return true
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (e.action == KeyEvent.ACTION_DOWN) {
                        val i = updFocusables.indexOf(ub.findFocus())
                        val n = if (e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) i - 1 else i + 1
                        updFocusables.getOrNull(n)?.requestFocus()
                    }
                    return true
                }
            }
        }
        if (earlyAdoptAt != 0L && e.action == KeyEvent.ACTION_DOWN) earlyUserKey = true                                                 
                                                                                                            
        if (earlyActive && !earlyRevealed && qHandleKey(e)) return true
        if (earlyActive && !earlyRevealed && e.action == KeyEvent.ACTION_DOWN) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BACK -> { earlyUserKey = true; earlyReveal(true) }
            }
        }
        val dir = zapDirection(e.keyCode)
        if (dir != 0) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) zap(dir > 0)
            return true
        }
        return super.dispatchKeyEvent(e)
    }

                                                                                                                   
    private var carArtOn = false
    private val carArtRun = object : Runnable {
        override fun run() {
            if (!carArtOn || isDestroyed || isFinishing) return
            try {
                val b = nv.snapshot(480)
                val ms = mediaSession
                if (b != null && ms != null) {
                    ms.setMetadata(
                        MediaMetadata.Builder()
                            .putString(MediaMetadata.METADATA_KEY_TITLE, "ÜmitTV")
                            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Canlı TV")
                            .putBitmap(MediaMetadata.METADATA_KEY_ART, b)
                            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, b)
                            .build()
                    )
                }
            } catch (_: Throwable) {}
            uiHandler.postDelayed(this, 1500L)
        }
    }

                                                                                                   
    fun setCarArt(on: Boolean) {
        if (on == carArtOn) return
        carArtOn = on
        uiHandler.removeCallbacks(carArtRun)
        if (on) uiHandler.postDelayed(carArtRun, 800L)
        else runCatching {
            mediaSession?.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, "ÜmitTV")
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "Canlı TV")
                    .build()
            )
        }
    }

                                                                                                            
    private fun setupMediaSession() {
        try {
            val s = MediaSession(this, "UmitTV")
            @Suppress("DEPRECATION")
            s.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            s.setCallback(object : MediaSession.Callback() {
                override fun onSkipToNext() { zap(true) }
                override fun onSkipToPrevious() { zap(false) }
                override fun onPlay() { playPause() }
                override fun onPause() { playPause() }
                                                                                              
                override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                    val q = query?.trim().orEmpty()
                    if (q.isNotEmpty()) (CarMainActivity.current ?: this@MainActivity).deliverExternalVoice(q)
                }
            })
            s.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, "ÜmitTV")
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "Canlı TV")
                    .build()
            )
            s.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_FROM_SEARCH or
                            PlaybackState.ACTION_PLAY_PAUSE or
                            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    )
                    .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                    .build()
            )
            mediaSession = s
        } catch (e: Exception) { mediaSession = null }
    }

                                                          
    private val mediaBtnReceiver = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(c: Context, i: Intent) {
            val e: KeyEvent? = i.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
            if (e != null && e.action == KeyEvent.ACTION_DOWN) {
                val d = zapDirection(e.keyCode)
                if (d != 0) zap(d > 0)
            }
        }
    }

                                                                                                                                         
    private fun tryBuiltinPlayer(intentUrl: String): Boolean {
        if (!USE_BUILTIN_PLAYER) return false
        return try {
            val i = Intent.parseUri(intentUrl, Intent.URI_INTENT_SCHEME)
            val data = i.data?.toString() ?: return false
            val isStream = (i.type ?: "").startsWith("video/") && i.getPackage() == null
            if (!isStream || !(data.startsWith("http://") || data.startsWith("https://"))) return false
            startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_URL, data))
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun openIntent(url: String) {
        try {
            val i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            val pkg = i.getPackage()
            val scheme = i.data?.scheme
            val isVideo = (i.type ?: "").startsWith("video/") && (scheme == "http" || scheme == "https")
            if (!isVideo || (pkg != null && pkg !in EXTERNAL_PLAYER_PKGS)) {
                Toast.makeText(this, "Bu bağlantı açılamadı", Toast.LENGTH_SHORT).show(); return
            }
            i.addCategory(Intent.CATEGORY_BROWSABLE)
            i.component = null
            i.selector = null
            startActivity(i)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Harici oynatıcı bulunamadı (VLC / MX Player / Just Player kur)", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Harici oynatıcı açılamadı", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    private var volToast: Toast? = null
    private fun showVolToast(msg: String) {
        runOnUiThread {
            volToast?.cancel()
            volToast = Toast.makeText(this, msg, Toast.LENGTH_SHORT).also { it.show() }
        }
    }

                                                                                            
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (customView != null) { web.webChromeClient?.onHideCustomView(); return }
                                                                                
                                                                                                      
        val js = "(function(){try{if(typeof window.__umitHandleBack==='function'){window.__umitHandleBack();return 1;}" +
            "var o={key:'Escape',code:'Escape',keyCode:27,which:27,bubbles:true,cancelable:true};" +
            "var t=document.activeElement||document.body;" +
            "t.dispatchEvent(new KeyboardEvent('keydown',o));t.dispatchEvent(new KeyboardEvent('keyup',o));return 1;}catch(e){return 0;}})()"
        runCatching { web.evaluateJavascript(js, null) }
    }

    @Suppress("DEPRECATION")
    private fun immersive() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
    }

                                                                                       
    private fun exitCompletely() {
        runCatching { nv.stop() }
        runCatching { gv.stopAll() }
        runCatching { nv.onHostStop() }
        runCatching { gv.onHostStop() }
        runCatching {
            web.evaluateJavascript("(function(){try{document.querySelectorAll('video,audio').forEach(function(m){m.pause();m.muted=true;});}catch(e){}})()", null)
        }
                                                                                                                      
        runCatching { CrashReporter.markClean(this) }
        finishAndRemoveTask()
    }

                                                                                                     
    private fun enterNativePip(): Boolean {
        if (onTvDevice) { lastPipFailure = "Televizyonda PiP kullanılamaz"; return false }
        if (System.currentTimeMillis() <= noPipUntil) { lastPipFailure = "PiP geçici olarak kapalı"; return false }
        val ok = enterNativePipInner()
        return ok
    }

    private fun enterNativePipInner(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            lastPipFailure = "Android 8.0 veya üzeri gerekli"
            return false
        }
        if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            lastPipFailure = "Cihaz PiP özelliğini bildirmiyor (FEATURE_PICTURE_IN_PICTURE yok)"
            return false
        }
        if (isInPictureInPictureMode) { lastPipFailure = "Zaten PiP modunda"; return false }
        if (isFinishing || isDestroyed) { lastPipFailure = "Activity kapanıyor"; return false }
                                                                       
        if (gv.hasActiveCells) {
            runCatching { gv.stopAll() }
            runCatching { nv.gridEnd() }
        }
                                                                          
        if (!nv.hasMediaForPip) {
            lastPipFailure = "Ana oynatıcıda PiP'ye aktarılacak yayın bulunamadı"
            return false
        }
        return try {
            val ratio = nv.pipAspectRatio()
            val builder = android.app.PictureInPictureParams.Builder()
                .setAspectRatio(ratio)
            runCatching {
                val pi = android.app.PendingIntent.getActivity(
                    this, 7001,
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
                val act = android.app.RemoteAction(
                    android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_zoom),
                    "Tam ekran", "ÜmitTV'yi tam ekran yap", pi)
                builder.setActions(listOf(act))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setAutoEnterEnabled(false)
            }
            val accepted = enterPictureInPictureMode(builder.build())
            if (!accepted) {
                                                                                  
                lastPipFailure = "Android PiP isteğini reddetti. Ayarlar > Uygulamalar > ÜmitTV > Resim içinde resim iznini kontrol et."
            }
            accepted
        } catch (e: Throwable) {
            lastPipFailure = "Android PiP hatası: ${e.javaClass.simpleName} ${e.message ?: ""}".take(180)
            false
        }
    }

    @Suppress("DEPRECATION")
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
                                                                                                                     
                                                                                                                
                                                                                                            
                                                                                                  
        if (carHosted) return
                                                                              
                                                                                        
        if (inPip() || ytOpened || YouTubeActivity.alive || fileCb != null || awaitingInstallPermission) return
        if (onTvDevice) return                                                     
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { enterNativePip() }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipLayoutActive = isInPictureInPictureMode
        publishMicFg()
        if (isInPictureInPictureMode) {
                                                                                 
                                                                                      
            nv.setPipMode(true)                                                          
            web.visibility = View.GONE
        } else {
            web.visibility = View.VISIBLE
            nv.setPipMode(false)
            immersive()
            uiHandler.postDelayed({ runCatching { web.evaluateJavascript("window.__umitNvKick&&window.__umitNvKick()", null) } }, 350)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    private fun setRendererForegroundPriority(foreground: Boolean) {
        if (Build.VERSION.SDK_INT >= 26 && ::web.isInitialized) {
            runCatching { web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, !foreground) }
        }
    }

    override fun onStart() {
        super.onStart()
        setRendererForegroundPriority(true)
                                                                                  
                                                                                                  
        runCatching { web.resumeTimers() }
        runCatching { CrashReporter.markRunning(this) }
    }

    override fun onStop() {
        if (carHosted) { super.onStop(); return }                                                  
        setRendererForegroundPriority(false)
                                                                                                                                 
                                                                                                    
        runCatching { CrashReporter.markClean(this) }
                                                                                     
                                                                                           
        if (inPip()) {
            runCatching { nv.onHostStop() }
            runCatching { gv.onHostStop() }
            runCatching {
                web.evaluateJavascript(
                    "(function(){try{document.querySelectorAll('video,audio').forEach(function(m){m.pause();m.muted=true;});}catch(e){}})()",
                    null
                )
            }
            runCatching { CrashReporter.markClean(this) }
            finishAndRemoveTask()
        }
                                                                               
                                                                                   
                                                                                 
                                                                              
                                                                                                        
                                                                                                 
        if (!playerLaunchPending) {
            if (!YouTubeActivity.alive) runCatching { web.pauseTimers() }
            runCatching { nv.onSurfaceLost() }                                            
        }
        super.onStop()
    }

    /* TVBox: ses tuşunu sistem tüketirse de kendi ses penceremiz çıksın */
    private var volRecvOn = false
    private val volReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context?, i: Intent?) {
            if (i?.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) != android.media.AudioManager.STREAM_MUSIC) return
            val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            val js = "window.__umitShowVolumeModal&&window.__umitShowVolumeModal(${cur * 100 / max},${cur == 0})"
            runCatching { web.evaluateJavascript(js, null) }
        }
    }
    private fun volReceiverSet(on: Boolean) {
        if (!onTvDevice || on == volRecvOn) return
        runCatching {
            if (on) {
                val f = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
                if (Build.VERSION.SDK_INT >= 33) registerReceiver(volReceiver, f, android.content.Context.RECEIVER_EXPORTED)
                else registerReceiver(volReceiver, f)
            } else unregisterReceiver(volReceiver)
            volRecvOn = on
        }
    }

    override fun onResume() {
        super.onResume()
                                                                                    
        playerLaunchPending = false
        volReceiverSet(true)
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC)
        if (::nv.isInitialized) nv.hostPaused = false
        web.onResume(); immersive(); nv.onHostStart(); gv.onHostStart()
        if (ytOpened) {
                                                                                           
            runCatching { nv.resumeAfterExternalScreen() }
                                                                                                                          
                                                                                           
            runCatching {
                web.evaluateJavascript("(function(){try{var v=document.getElementById('vid');if(v){v.muted=false;if(!(v.volume>0.01)){var sl=document.getElementById('volsl');var sv=sl?parseFloat(sl.value):1;v.volume=sv>0.01?sv:1;}if(typeof updVolIcon==='function')updVolIcon(v.volume);window.__umitUserMuted=false;}}catch(e){}})()", null)
            }
            ytOpened = false
            noPipUntil = System.currentTimeMillis() + 3000L
        }
        current = java.lang.ref.WeakReference(this)
                                                                                                             
                                                                                                            
        if (!carHosted) {
            uiHandler.removeCallbacks(resumePositionSaver)
            uiHandler.postDelayed(resumePositionSaver, 8_000L)
        }
        com.lagradost.cloudstream3.CommonActivity.activity = this                           
        publishMicFg(); registerMicReceiver()
        mediaSession?.isActive = true                                                            
        if (!btnReceiverOn) {
            val f = IntentFilter(Intent.ACTION_MEDIA_BUTTON).apply { priority = 1000 }
            runCatching { registerReceiver(mediaBtnReceiver, f); btnReceiverOn = true }
        }
        checkPendingInstallResume()                                                                           
        maybeCheckForUpdate()
        startUpdateWatch()
        ensureUpdBanner()
    }

    override fun onPause() {
        if (carHosted) { super.onPause(); return }                                                                   
        uiHandler.removeCallbacks(resumePositionSaver)
        saveVodResumePosition()
        volReceiverSet(false)
        if (::nv.isInitialized) nv.hostPaused = true
        stopUpdateWatch()
        mediaSession?.isActive = false                                                                            
        if (btnReceiverOn) { runCatching { unregisterReceiver(mediaBtnReceiver) }; btnReceiverOn = false }
                                                                                          
        destroyParked("onPause")
        if (current?.get() === this) current = null
        publishMicFg(true); unregisterMicReceiver()
        destroyRecognizer(immediate = true)
        scheduleSpeechLogExport(700L)
        if (!playerLaunchPending && !pipLayoutActive && !(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode)) {
                                                                                    
                                                                                   
                                                                                               
            val enteringYouTube = ytOpened || YouTubeActivity.alive
            if (enteringYouTube) {
                                                                                         
                runCatching { nv.pauseForExternalScreen() }
                runCatching { gv.stopAll() }
            }
                                                                         
            runCatching {
                val js = if (enteringYouTube)
                    "(function(){try{window.dispatchEvent(new Event('umit-app-background'));}catch(e){}try{document.querySelectorAll('video,audio').forEach(function(m){m.pause();m.muted=true;m.volume=0;});}catch(e){}try{if(window.voiceRecognition){try{window.voiceRecognition.abort();}catch(e){}}}catch(e){}})()"
                else
                    "(function(){try{window.dispatchEvent(new Event('umit-app-background'));}catch(e){}try{document.querySelectorAll('video,audio').forEach(function(m){m.pause();});}catch(e){}try{if(window.voiceRecognition){try{window.voiceRecognition.abort();}catch(e){}}}catch(e){}})()"
                web.evaluateJavascript(js, null)
            }
            if (!enteringYouTube) { nv.onHostStop(); gv.onHostStop() }
        }
        web.onPause(); super.onPause()
    }

                                                                                     
    private fun relieveMemoryPressure(level: Int) {
        runCatching { companionBridge.appendVodLogRaw("NATIVE_TRIM_MEMORY level=$level") }
        runCatching {
            val rt = Runtime.getRuntime()
            val am = getSystemService(android.app.ActivityManager::class.java)
            val mi = android.app.ActivityManager.MemoryInfo()
            am?.getMemoryInfo(mi)
            CrashReporter.event(this, "trim_memory",
                "level=$level javaHeapMB=${(rt.totalMemory() - rt.freeMemory()) shr 20}/${rt.maxMemory() shr 20} availMB=${mi.availMem shr 20}")
        }
        runCatching {
            if (::web.isInitialized && web.visibility == View.VISIBLE)
                web.evaluateJavascript("try{window.__umitFreeMemory&&window.__umitFreeMemory($level)}catch(e){}", null)
        }
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
                                                                                      
            runCatching { if (::gv.isInitialized) gv.stopAll() }
            runCatching { if (::web.isInitialized) { web.clearCache(false); web.freeMemory() } }
            runCatching { Runtime.getRuntime().gc() }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching { CrashReporter.appendOnvoLog(this, "TRIM_MEMORY", "level=$level") }
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) relieveMemoryPressure(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { CrashReporter.appendOnvoLog(this, "LOW_MEMORY", "Android onLowMemory callback") }
        relieveMemoryPressure(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    override fun onDestroy() {
        uiHandler.removeCallbacks(resumePositionSaver)
        saveVodResumePosition()
        if (isFinishing) runCatching { CrashReporter.markClean(this) }
        publishMicFg(true); unregisterMicReceiver()
        destroyRecognizer(immediate = true)
        destroyParked("onDestroy")
        mediaSession?.release(); mediaSession = null
        fileCb?.onReceiveValue(null); fileCb = null
        if (dlReceiverOn) { runCatching { unregisterReceiver(dlCompleteReceiver) }; dlReceiverOn = false }
        stopUpdPoll()
        nv.release(); gv.release()
        root.removeAllViews(); web.destroy(); super.onDestroy()
    }

                                                                    
                                                                    
                                                                    
    private var updDialogShowing = false
    private var pendingApkUrl: String? = null
    private var pendingDownloadId: Long = -1L
    private var pendingApkName: String = "UmitTV_update.apk"
    private var awaitingInstallPermission = false
    private var dlReceiverOn = false

    private fun currentVersionCode(): Int =
        if (Build.VERSION.SDK_INT >= 28) packageManager.getPackageInfo(packageName, 0).longVersionCode.toInt()
        else @Suppress("DEPRECATION") packageManager.getPackageInfo(packageName, 0).versionCode

                                                                                                                   
    private val UPDATE_DEBUG = false
    private var lastHttp = 0
    private fun updDbg(msg: String) {
        if (!UPDATE_DEBUG) return
        runOnUiThread { Toast.makeText(this, "GÜNCELLEME: $msg", Toast.LENGTH_LONG).show() }
    }

                                                                                                    
    private fun httpGet(u: String): String? {
        val conn = (URL(u).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 8000; requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        return try {
            val rc = conn.responseCode; lastHttp = rc
            if (rc !in 200..299) null
            else conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
        } finally { conn.disconnect() }
    }

                                                                                                                              
    private var updWatchOn = false
    private val updWatch = object : Runnable {
        override fun run() {
            if (!updWatchOn || isFinishing) return
            maybeCheckForUpdate()
            uiHandler.postDelayed(this, UPDATE_POLL_MS)
        }
    }
    private fun startUpdateWatch() {
        if (updWatchOn) return
        updWatchOn = true
        uiHandler.postDelayed(updWatch, UPDATE_POLL_MS)
    }
    private fun stopUpdateWatch() { updWatchOn = false; uiHandler.removeCallbacks(updWatch) }

                                                                                                                          
    private fun maybeCheckForUpdate(manual: Boolean = false) {
        val sp = getSharedPreferences("umittv", MODE_PRIVATE)
        val last = sp.getLong("upd_last_check", 0L)
        val now = System.currentTimeMillis()
        if (manual) {
            if (pendingDownloadId != -1L || updArgs != null) { toastUpd("Güncelleme zaten hazır / indiriliyor"); return }
            sp.edit().remove("upd_snooze_until").remove("upd_snooze_code").remove("upd_dismissed").apply()                                         
            updLaterCode = 0
            toastUpd("Güncelleme kontrol ediliyor…")
        } else if ((updCheckedThisLaunch && now - last < UPDATE_CHECK_MIN_GAP_MS) || pendingDownloadId != -1L || updArgs != null) return
        updCheckedThisLaunch = true
        sp.edit().putLong("upd_last_check", now).apply()
        Thread {
            try {
                var remoteCode = -1
                var url = ""
                var vName = ""; var sizeB = 0L; var notes = ""
                var src = "yok"; var wHttp = 0; var gHttp = 0
                var sha = ""
                                                                                          
                                                                                                       
                for (w in WORKER_URLS) {
                    runCatching {
                        val q = if (UPDATE_WORKER_KEY.isNotBlank()) "?k=" + UPDATE_WORKER_KEY else ""
                        val j = JSONObject(httpGet("$w/latest$q") ?: "")
                        remoteCode = j.optInt("versionCode", -1)
                        url = j.optString("url", "")
                        vName = j.optString("versionName", ""); notes = j.optString("notes", ""); sizeB = j.optLong("size")
                        sha = j.optString("sha256", "").trim().lowercase()
                        if (remoteCode > 0) src = "Worker"
                    }
                    if (remoteCode > 0 && url.isNotBlank()) break
                }
                wHttp = lastHttp
                                                                                                             
                if (remoteCode <= 0 || url.isBlank()) runCatching {
                    val j = JSONObject(httpGet(GITHUB_LATEST_API) ?: "")
                    remoteCode = UpdateUtil.codeFromTag(j.optString("tag_name", ""))
                    vName = j.optString("name", "").ifBlank { j.optString("tag_name", "") }
                    notes = j.optString("body", "")
                    val assets = j.optJSONArray("assets")
                    if (assets != null) for (k in 0 until assets.length()) {
                        val a = assets.getJSONObject(k)
                        if (a.optString("name").endsWith(".apk", true)) { url = a.optString("url"); sizeB = a.optLong("size"); break }
                    }
                    if (remoteCode > 0) src = "GitHub"
                }.onFailure { updDbg("GitHub okunamadı: HTTP $lastHttp (${it.javaClass.simpleName})") }
                val ghHttp = lastHttp; gHttp = ghHttp
                                             
                if (remoteCode <= 0 || url.isBlank()) {
                    val j = JSONObject(httpGet(UPDATE_MANIFEST_URL) ?: run { if (manual) toastUpd("Kontrol edilemedi: sunucuya ulaşılamadı"); return@Thread })
                    remoteCode = j.optInt("versionCode", -1)
                    url = j.optString("url", "")
                    vName = j.optString("versionName", ""); notes = j.optString("notes", "")
                    src = "update.json"
                }
                updDbg("GitHub HTTP $ghHttp, uzak=$remoteCode, yerel=${currentVersionCode()}, apk=${if (url.isBlank()) "yok" else "var"}")
                if (remoteCode <= currentVersionCode() || url.isBlank()) {
                    if (manual) showUpdDiag(
                        if (remoteCode <= 0 || url.isBlank()) "Kontrol edilemedi" else "Güncel sürümdesin",
                        diagText(remoteCode, vName, src, wHttp, gHttp, url.isNotBlank(), null))
                    return@Thread
                }
                val quiet = !manual && updateMode() == "manual"
                if (!quiet && sp.getInt("upd_dismissed", 0) >= remoteCode) return@Thread
                if (!manual && !quiet && remoteCode == updLaterCode) return@Thread
                                                                                                                       
                if (!quiet && System.currentTimeMillis() < sp.getLong("upd_snooze_until", 0L) && remoteCode <= sp.getInt("upd_snooze_code", 0)) return@Thread
                val code = remoteCode; val u = url; val n = vName; val sz = sizeB; val nt = notes
                updExpectedSha = if (src == "Worker" && UpdateUtil.isValidSha256(sha)) sha else ""
                runOnUiThread {
                    if (!isFinishing) {
                                                                                                                              
                                                                                                                                       
                        if (!manual && updateMode() == "manual") { showUpdateNotice(n, code); return@runOnUiThread }
                        showUpdateBanner(u, n, sz, nt, code)
                                                                                   
                                                                                         
                        if (updArgs?.code == code && (updState == UPD_IDLE || updState == UPD_ERR) &&
                            pendingDownloadId == -1L && !ownDlActive) {
                            startUpdateFlow()
                        }
                    }
                }
            } catch (e: Exception) {
                                                                                    
                if (manual) showUpdDiag("Kontrol edilemedi", diagText(-1, "", "yok", lastHttp, lastHttp, false, e))
            }
        }.start()
    }

                                                                                                  
    private fun diagText(remote: Int, rName: String, src: String, wHttp: Int, gHttp: Int, hasApk: Boolean, err: Exception?): String {
        val sp = getSharedPreferences("umittv", MODE_PRIVATE)
        val sb = StringBuilder()
        sb.append("Yerel sürüm: v").append(currentVersionName()).append(" (kod ").append(currentVersionCode()).append(")\n")
        sb.append("Sunucudaki sürüm: ").append(if (remote > 0) "v$rName (kod $remote)" else "alınamadı").append("\n")
        sb.append("Kaynak: ").append(src).append("\n")
        sb.append("Worker HTTP: ").append(wHttp).append(if (WORKER_URLS.isEmpty()) " (Worker adresi tanımsız)" else "").append("\n")
        sb.append("GitHub HTTP: ").append(gHttp).append("\n")
        sb.append("APK adresi: ").append(if (hasApk) "var" else "yok").append("\n")
        sb.append("Bekletme: ").append(if (System.currentTimeMillis() < sp.getLong("upd_snooze_until", 0L)) "aktif (kod " + sp.getInt("upd_snooze_code", 0) + ")" else "yok").append("\n")
        if (err != null) sb.append("Hata: ").append(err.javaClass.simpleName).append(" ").append(err.message ?: "").append("\n")
        return sb.toString().trim()
    }

    private fun showUpdDiag(title: String, text: String) {
        runOnUiThread { if (!isFinishing) runCatching { android.app.AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("Tamam", null).show() } }
    }

    private fun toastUpd(msg: String) { runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() } }

    private fun currentVersionName(): String = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "?" } catch (e: Exception) { "?" }

    private fun updateMode(): String =
        if (getSharedPreferences("umittv", MODE_PRIVATE).getString("upd_mode", "auto") == "manual") "manual" else "auto"

    private var updNoticeCode = -1
    private var updNoticeView: View? = null

                                                                                                                                                   
    private fun showUpdateNotice(versionName: String, code: Int) {
        if (isFinishing || updNoticeCode == code) return
        updNoticeCode = code
        val host = findViewById<ViewGroup>(android.R.id.content) ?: return
        val ver = versionName.trim().removePrefix("ÜmitTV").trim()
        val verLabel = if (ver.isEmpty()) "yeni sürüm" else if (ver.first().isDigit()) "v$ver" else ver
        updNoticeView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        val sbH = resources.getIdentifier("status_bar_height", "dimen", "android").let { if (it > 0) resources.getDimensionPixelSize(it) else 0 }
        val tv = android.widget.TextView(this).apply {
            text = "Yeni sürüm var: ÜmitTV $verLabel"
            setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER; maxLines = 1
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply { setColor(0xE6141414.toInt()); cornerRadius = dp(20).toFloat(); setStroke(dp(1), 0x33FFFFFF) }
            isClickable = false; isFocusable = false; elevation = dp(12).toFloat(); alpha = 0f
        }
        host.addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = sbH + dp(10) })
        updNoticeView = tv
        playUpdateChime()
        tv.animate().alpha(1f).setDuration(200).start()
        uiHandler.postDelayed({
            tv.animate().alpha(0f).setDuration(300).withEndAction {
                (tv.parent as? ViewGroup)?.removeView(tv); if (updNoticeView === tv) updNoticeView = null
            }.start()
        }, 5000)
    }

                                                                                                                                         
    private fun checkUpdateNow() { maybeCheckForUpdate(true) }
    private var updCheckedThisLaunch = false
    private var updAutoCode = -1
    /** "Otomatik kur" açıksa indirme bitince kurulum ekranını kendiliğinden açar (sürüm başına bir kez). */
    private fun maybeAutoInstall(tries: Int = 0) {
        uiHandler.postDelayed({
            if (isFinishing || !getSharedPreferences("umittv", MODE_PRIVATE).getBoolean("upd_autoinstall", false)) return@postDelayed
            val code = updArgs?.code ?: return@postDelayed
            if (updState != UPD_READY || updAutoCode == code) return@postDelayed
            if (!hasWindowFocus()) { if (tries < 60) maybeAutoInstall(tries + 1); return@postDelayed }
            updAutoCode = code
            onUpdPrimaryClick()
        }, 1500L)
    }

                                                                    
    private var updBanner: View? = null                                                           
    private var updCard: View? = null
    private var updBtn: android.widget.TextView? = null                                                    
    private var updSecBtn: android.widget.TextView? = null              
    private var updStatusTv: android.widget.TextView? = null
    private var updPctTv: android.widget.TextView? = null
    private var updDetailTv: android.widget.TextView? = null
    private var updProgView: UpdFillDrawable? = null
    private var updTitleTv: android.widget.TextView? = null
    private var updTitle = ""
    private var updWaiting = false
    private var updProgBox: View? = null
    private var updInfoBtn: View? = null
                                                                                                  
    private var thBg = Color.parseColor("#FF1A1208"); private var thAcc = Color.parseColor("#FFF97316")
    private var thOn = Color.parseColor("#FF1A0F05"); private var thText = Color.parseColor("#FFFFF8E7")
    private var updThemeApply: (() -> Unit)? = null

    private fun withAlpha(c: Int, a: Float) = Color.argb((a * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))
    private fun blendColor(base: Int, over: Int, t: Float): Int = Color.rgb(
        (Color.red(base) * (1 - t) + Color.red(over) * t).toInt(),
        (Color.green(base) * (1 - t) + Color.green(over) * t).toInt(),
        (Color.blue(base) * (1 - t) + Color.blue(over) * t).toInt())
    private fun parseCssColor(v: String, def: Int): Int = try { Color.parseColor(v.trim().let { if (it.length == 4 && it[0] == '#') "#" + it[1] + it[1] + it[2] + it[2] + it[3] + it[3] else it }) or (0xFF shl 24) } catch (e: Exception) { def }

                                                                                                      
    private fun readPageTheme() {
        val js = "(function(){try{var s=getComputedStyle(document.documentElement);return ['--bg3','--acc','--on-acc','--text'].map(function(k){return s.getPropertyValue(k).trim()}).join('|')}catch(e){return ''}})()"
        runCatching {
            web.evaluateJavascript(js) { v ->
                val parts = (v ?: "").trim('"').split('|')
                if (parts.size == 4 && parts.all { it.startsWith("#") }) {
                    thBg = parseCssColor(parts[0], thBg); thAcc = parseCssColor(parts[1], thAcc)
                    thOn = parseCssColor(parts[2], thOn); thText = parseCssColor(parts[3], thText)
                    updThemeApply?.invoke()
                }
            }
        }
    }
    private var updFocusables: List<View> = emptyList()
    private var updIBtn: View? = null
    private var updBusy = false
    private var updHidden = false                                                               
    private var updState = UPD_IDLE
    private var updReadyApk: File? = null
    private class UpdArgs(val url: String, val ver: String, val size: Long, val notes: String, val code: Int)
    @Volatile private var updArgs: UpdArgs? = null                                               

    @Volatile private var rendererRecoveryInProgress = false
    private var rendererGoneAt = 0L
    private var rendererGoneCount = 0
    private val uiHandler = android.os.Handler(android.os.Looper.getMainLooper())

                                                                                                     
    private fun saveVodResumePosition() {
        if (!::nv.isInitialized) return
        runCatching {
            val sp = getSharedPreferences("umittv", MODE_PRIVATE)
            if (!sp.getBoolean("el_vod", false)) return
            val pos = nv.positionMs()
            if (pos > 0L) {
                                                                                                                         
                val safePos = if (pos > 3_000L) pos - 3_000L else pos
                sp.edit().putLong("el_pos", safePos).apply()
            }
        }
    }

    private val resumePositionSaver = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            saveVodResumePosition()
            uiHandler.postDelayed(this, 8_000L)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

                                                                                                                 
    private fun closeUpdateBanner(dismiss: Boolean) {
        if (dismiss) updArgs?.let { getSharedPreferences("umittv", MODE_PRIVATE).edit().putInt("upd_dismissed", it.code).apply() }
        removeUpdModalViews()
        updBusy = false; updState = UPD_IDLE; updArgs = null; updHidden = false; updReadyApk = null
        stopUpdPoll()
        web.requestFocus()
    }

                                                                               
    private fun snoozeUpdate() {
        getSharedPreferences("umittv", MODE_PRIVATE).edit()
            .putLong("upd_snooze_until", System.currentTimeMillis() + 6L * 60 * 60 * 1000).putInt("upd_snooze_code", updArgs?.code ?: Int.MAX_VALUE).apply()
        closeUpdateBanner(false)
    }

                                                                                             
    private fun hideUpdateModal() {
        updHidden = true
        removeUpdModalViews()
        if (updState == UPD_DL || updState == UPD_PREP) showUpdMini()
        web.requestFocus()
    }

    private fun onUpdBack() { if (updState == UPD_READY) laterUpdate() else if (updBusy) hideUpdateModal() else snoozeUpdate() }

    private var webTopAnim: ValueAnimator? = null
                                                                                                       
    private fun animateWebTop(target: Int) {
        var lp = web.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp === match) { lp = FrameLayout.LayoutParams(lp); web.layoutParams = lp }                                   
        if (lp.topMargin == target) return
        webTopAnim?.cancel()
        webTopAnim = ValueAnimator.ofInt(lp.topMargin, target).apply {
            duration = 320; interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener {
                val l = web.layoutParams as? FrameLayout.LayoutParams ?: return@addUpdateListener
                                                                                                                           
                                                                                                              
                val v = it.animatedValue as Int
                l.topMargin = v; l.bottomMargin = -v; web.layoutParams = l
                runCatching { nv.reapply(); gv.reapply() }                                               
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    val l = web.layoutParams as? FrameLayout.LayoutParams ?: return
                    if (l.topMargin == 0 && l.bottomMargin != 0) { l.bottomMargin = 0; web.layoutParams = l }
                    runCatching { nv.reapply(); gv.reapply() }
                }
            })
            start()
        }
    }

    private fun removeUpdModalViews() {
        uiHandler.removeCallbacks(updCollapse)
        removeUpdMini()
        val ov = updBanner
        updBanner = null; updCard = null; updBtn = null; updSecBtn = null
        updStatusTv = null; updTitleTv = null; updPctTv = null; updDetailTv = null; updProgView = null; updProgBox = null; updInfoBtn = null; updThemeApply = null
        updFocusables = emptyList()
        if (ov == null) return
        ov.animate().translationY(-(ov.height + dp(40)).toFloat()).alpha(0f).setDuration(280)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction { (ov.parent as? ViewGroup)?.removeView(ov) }.start()
    }

                                                                                                                  
    private fun finishUpdateModal() {
        getSharedPreferences("umittv", MODE_PRIVATE).edit()
            .putLong("upd_snooze_until", System.currentTimeMillis() + 10L * 60 * 1000).putInt("upd_snooze_code", updArgs?.code ?: Int.MAX_VALUE).apply()
        closeUpdateBanner(false)
    }

                                                                                                            
    private fun ensureUpdBanner() {
        val a = updArgs ?: return
        if (updHidden) return
        if (updBanner == null) showUpdateBanner(a.url, a.ver, a.size, a.notes, a.code, false)
    }

    private fun fmtMb(bytes: Long): String = String.format(java.util.Locale.forLanguageTag("tr-TR"), "%.1f", bytes / 1048576.0)

    private fun fmtSpeed(bps: Float): String =
        if (bps >= 1048576f) String.format(java.util.Locale.forLanguageTag("tr-TR"), "%.1f MB/sn", bps / 1048576f)
        else String.format(java.util.Locale.forLanguageTag("tr-TR"), "%d KB/sn", (bps / 1024f).toInt())

    private var updIdleText = "Güncelleme var"
    private var updNotesDlg: android.app.Dialog? = null

                                                                                            
    private fun noSysHighlight(v: View) {
        if (Build.VERSION.SDK_INT >= 26) runCatching { v.setDefaultFocusHighlightEnabled(false) }
    }

       
                                                                                                
                                                                                                                
       
    private fun focusBg(fill: Int, ring: Int, focused: Boolean): android.graphics.drawable.Drawable {
        val ringD = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = dp(40).toFloat(); setColor(Color.TRANSPARENT)
            if (focused) setStroke(dp(3), ring)
        }
        val fillD = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = dp(40).toFloat(); setColor(fill) }
        return android.graphics.drawable.LayerDrawable(arrayOf<android.graphics.drawable.Drawable>(ringD, fillD))
            .apply { setLayerInset(1, dp(4), dp(4), dp(4), dp(4)) }
    }

                                                                                        
    private fun upBtnFill(kind: Int, focused: Boolean): Int =
        if (kind == 0) (if (focused) blendColor(thAcc, Color.WHITE, 0.20f) else thAcc)
        else withAlpha(thText, if (focused) 0.26f else 0.10f)

    private fun styleUpdBtn(v: View, kind: Int) {
        noSysHighlight(v)
        v.background = focusBg(upBtnFill(kind, v.isFocused), thText, v.isFocused)
        v.setOnFocusChangeListener { _, f ->
            v.background = focusBg(upBtnFill(kind, f), thText, f)
            v.animate().scaleX(if (f) 1.06f else 1f).scaleY(if (f) 1.06f else 1f).setDuration(120).start()
        }
    }

                                                                                                                
    private fun showUpdNotes(title: String, msg: String) {
        runCatching {
            updNotesDlg?.dismiss()
            val dlg = android.app.Dialog(this)
            dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            val box = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(dp(24), dp(22), dp(24), dp(14))
                background = GradientDrawable().apply {
                    setColor(thBg); cornerRadius = dp(24).toFloat(); setStroke(dp(1), withAlpha(thText, 0.16f))
                }
            }
            val t = android.widget.TextView(this).apply {
                text = title; textSize = 18f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(thText)
            }
            box.addView(t)
            val maxH = (resources.displayMetrics.heightPixels * 0.55f).toInt()
            val sc = UpdMaxHeightScroll(this, maxH).apply { isFocusable = true; isVerticalScrollBarEnabled = false; noSysHighlight(this) }
            val body = android.widget.TextView(this).apply {
                text = msg; textSize = 14.5f; setTextColor(withAlpha(thText, 0.86f)); setLineSpacing(0f, 1.18f)
            }
            sc.addView(body)
            box.addView(sc, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
            val ok = android.widget.TextView(this).apply {
                text = "Tamam"; textSize = 15f; gravity = Gravity.CENTER
                setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(thOn)
                isFocusable = true; isClickable = true; setPadding(dp(28), 0, dp(28), 0)
                setOnClickListener { dlg.dismiss() }
            }
            styleUpdBtn(ok, 0)
            box.addView(ok, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52)).apply { topMargin = dp(10); gravity = Gravity.END })
            dlg.setContentView(box)
            dlg.window?.apply {
                setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                val w = Math.min((resources.displayMetrics.widthPixels * 0.92f).toInt(), dp(560))
                setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
                setDimAmount(0.6f)
            }
            dlg.setOnDismissListener { updNotesDlg = null }
            updNotesDlg = dlg
            dlg.show()
            ok.requestFocus()
            // uzun notlarda kumanda ok tuşlarıyla kaydırılabilsin
            sc.post { if (sc.canScrollVertically(1)) sc.requestFocus() }
        }
    }

                                                                                                                         
    private fun showUpdateBanner(apkUrl: String, versionName: String, sizeBytes: Long, notes: String, code: Int, chime: Boolean = true) {
        if (updBanner != null || isFinishing) return
        updHidden = false
        removeUpdMini()
        updArgs = UpdArgs(apkUrl, versionName, sizeBytes, notes, code)
        val ver = versionName.trim().removePrefix("ÜmitTV").trim().ifBlank { "yeni sürüm" }
        val verLabel = if (ver.firstOrNull()?.isDigit() == true) "v$ver" else ver
        val sizeTxt = if (sizeBytes > 0) Math.max(1L, Math.round(sizeBytes / 1048576.0)).toString() + " MB" else ""
        val title = "ÜmitTV " + verLabel.removePrefix("v")
        updIdleText = if (sizeTxt.isNotEmpty()) "Yeni sürüm  •  $sizeTxt" else "Yeni sürüm"
        val sbH = resources.getIdentifier("status_bar_height", "dimen", "android").let { if (it > 0) resources.getDimensionPixelSize(it) else 0 }

                                                                                                                               
        // Aslan kapsülü: halkalı logo + başlık + yuvarlak indirme düğmesi (inerken yüzde)
        val prog = UpdFillDrawable(resources.displayMetrics.density)
        val card = FrameLayout(this).apply {
            background = prog; clipToOutline = true
            elevation = if (onTvDevice) 0f else dp(8).toFloat()
        }
        noSysHighlight(card)
        val row = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        // Logo: indirme halkası içinde; dokununca sürüm notları
        val infoBtn = FrameLayout(this).apply {
            isFocusable = true; isClickable = true
            contentDescription = "Sürüm notları"
            setOnClickListener { showUpdNotes("ÜmitTV $verLabel", notes.trim().ifBlank { "Yeni sürüm yayınlandı." }) }
            setOnFocusChangeListener { v, f ->
                v.foreground = if (f) GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(dp(3), thText) } else null
                v.animate().scaleX(if (f) 1.12f else 1f).scaleY(if (f) 1.12f else 1f).setDuration(120).start()
            }
        }
        noSysHighlight(infoBtn)
        val lionBox = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#FF111111")) }
            clipToOutline = true
        }
        val lion = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_fg); scaleX = 432f / 323f; scaleY = 432f / 323f   // saydam payı kırp; halka tam görünsün
        }
        lionBox.addView(lion, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        infoBtn.addView(lionBox, FrameLayout.LayoutParams(dp(68), dp(68), Gravity.CENTER))
        row.addView(infoBtn, android.widget.LinearLayout.LayoutParams(dp(68), dp(68)))

        val texts = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL }
        val titleTv = android.widget.TextView(this).apply {
            text = title; textSize = 18f; setTypeface(typeface, android.graphics.Typeface.BOLD); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        texts.addView(titleTv)
        val subTv = android.widget.TextView(this).apply {
            text = updIdleText; textSize = 12.5f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        texts.addView(subTv)
        // Sürüm notunun (sürümbilgisi.txt) ilk satırı
        val news = notes.lineSequence().map { it.trim().trimStart('•', '-', '*', '✦', '#', ' ') }.firstOrNull { it.isNotBlank() } ?: ""
        val newsTv = android.widget.TextView(this).apply {
            text = "✦ $news"; textSize = 12f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            visibility = if (news.isEmpty()) View.GONE else View.VISIBLE
        }
        texts.addView(newsTv)
        row.addView(texts, android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(14); rightMargin = dp(8) })

        val pctTv = android.widget.TextView(this).apply {
            textSize = 24f; gravity = Gravity.CENTER; visibility = View.GONE
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        row.addView(pctTv, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(14) })
        val priBtn = android.widget.TextView(this).apply {
            text = "İndir"; textSize = 16f; gravity = Gravity.CENTER; includeFontPadding = false
            minWidth = dp(84); setPadding(dp(20), 0, dp(20), 0)
            setTypeface(typeface, android.graphics.Typeface.BOLD); isFocusable = true; isClickable = true
            setOnClickListener { onUpdPrimaryClick() }
        }
        noSysHighlight(priBtn)
        row.addView(priBtn, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)).apply { rightMargin = dp(10) })
        // "Sonra": kapsülü yukarı kaydır ya da geri tuşu. Bu görünmez düğme yalnızca durum kodu için tutulur.
        val xBtn = android.widget.TextView(this).apply {
            text = "Sonra"; textSize = 14f; gravity = Gravity.CENTER; isFocusable = true; isClickable = true
            visibility = View.GONE; setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { laterUpdate() }
        }
        noSysHighlight(xBtn)
        row.addView(xBtn, row.indexOfChild(priBtn), android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)).apply { rightMargin = dp(6) })
        // "i": sürüm bilgisinin tamamı (kumanda ve dokunmatik)
        val iBtn = android.widget.TextView(this).apply {
            text = "i"; textSize = 20f; gravity = Gravity.CENTER
            setTypeface(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD_ITALIC); setTextColor(thText)
            contentDescription = "Sürüm bilgisi"; isFocusable = true; isClickable = true
            val ring = { focused: Boolean -> GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(if (focused) 3 else 1), if (focused) thAcc else withAlpha(thText, 0.45f))
            } }
            background = ring(false)
            setOnFocusChangeListener { v, f -> v.background = ring(f); v.animate().scaleX(if (f) 1.12f else 1f).scaleY(if (f) 1.12f else 1f).setDuration(120).start() }
            setOnClickListener { showUpdNotes("ÜmitTV $verLabel", notes.trim().ifBlank { "Yeni sürüm yayınlandı." }) }
        }
        noSysHighlight(iBtn)
        updIBtn = iBtn
        row.addView(iBtn, row.indexOfChild(xBtn), android.widget.LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(8) })
        fun laterBg(f: Boolean) = GradientDrawable().apply {
            setColor(withAlpha(thText, if (f) 0.24f else 0.10f)); cornerRadius = dp(24).toFloat()
            if (f) setStroke(dp(3), thText)
        }
        xBtn.setOnFocusChangeListener { v, f -> v.background = laterBg(f) }

        card.addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.isFocusable = true
        var downY = 0f
        card.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = e.rawY
                MotionEvent.ACTION_UP -> {
                    val dy = e.rawY - downY
                    if (dy < -dp(24)) onUpdBack()
                    else if (Math.abs(dy) < dp(12)) { v.performClick(); if (!updBusy) onUpdPrimaryClick() }
                }
            }
            true
        }

        val errRed = 0xFFFF5A5A.toInt()
        fun roundBtn(focused: Boolean) = GradientDrawable().apply {
            setColor(if (updState == UPD_ERR) Color.WHITE else thAcc)
            cornerRadius = dp(24).toFloat()
            if (focused) setStroke(dp(3), if (updState == UPD_ERR) errRed else thText)
        }
        priBtn.setOnFocusChangeListener { v, f ->
            v.background = roundBtn(f)
            v.animate().scaleX(if (f) 1.1f else 1f).scaleY(if (f) 1.1f else 1f).setDuration(120).start()
        }

        // Renkler seçili temadan; hata kırmızı, bağlantı beklerken gri
        updThemeApply = {
            val err = updState == UPD_ERR
            val grey = blendColor(thBg, thText, 0.22f)
            when {
                err -> prog.setColors(thBg, blendColor(thBg, errRed, 0.34f), blendColor(thBg, errRed, 0.34f), errRed)
                updWaiting -> prog.setColors(thBg, grey, grey, withAlpha(thText, 0.50f))
                updState == UPD_READY -> prog.setColors(thBg, blendColor(thBg, thAcc, 0.40f), blendColor(thBg, thAcc, 0.55f), thAcc)
                else -> prog.setColors(thBg, blendColor(thBg, thAcc, 0.28f), blendColor(thBg, thAcc, 0.46f), thAcc)
            }
            titleTv.setTextColor(thText)
            subTv.setTextColor(withAlpha(thText, if (err) 0.94f else 0.76f))
            pctTv.setTextColor(thText)
            newsTv.setTextColor(withAlpha(thText, 0.90f))
            newsTv.visibility = if (news.isEmpty() || err) View.GONE else View.VISIBLE
            xBtn.setTextColor(thText); xBtn.background = laterBg(xBtn.isFocused)
            priBtn.setTextColor(if (err) 0xFF7A0C08.toInt() else thOn)
            priBtn.background = roundBtn(priBtn.isFocused)
        }
        updThemeApply?.invoke()
        readPageTheme()
        uiHandler.postDelayed({ if (updBanner === card) readPageTheme() }, 1500)                                                                       

        updBanner = card; updCard = card; updBtn = priBtn; updSecBtn = xBtn; updInfoBtn = infoBtn
        updStatusTv = subTv; updTitleTv = titleTv; updTitle = title; updPctTv = pctTv; updDetailTv = android.widget.TextView(this)
        updProgView = prog; updProgBox = card

                                                                                                              
        val cutTop = if (!onTvDevice && Build.VERSION.SDK_INT >= 28) window.decorView.rootWindowInsets?.displayCutout?.safeInsetTop ?: 0 else 0
        val side = dp(if (onTvDevice) 28 else 12)
        val maxW = resources.displayMetrics.widthPixels - side * 2
        val lp = FrameLayout.LayoutParams(Math.min(maxW, dp(440)), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = if (onTvDevice) sbH + dp(20) else cutTop + dp(6)
        }
        root.addView(card, lp)
        card.bringToFront()

                                          
        card.alpha = 0f; card.translationY = -dp(160).toFloat()
        card.animate().alpha(1f).translationY(0f).setDuration(380)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()

        setUpdState(updState)
        if (updState == UPD_DL && updFrac > 0f) { prog.indeterminate = false; prog.setTarget(updFrac); pctTv.text = "%" + (updFrac * 100).toInt(); pctTv.visibility = View.VISIBLE }
        if (updState == UPD_DL && pendingDownloadId != -1L) startUpdPoll()
        if (chime) {
            playUpdateChime()
            runCatching { card.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK) }
        }
    }

    private fun onUpdPrimaryClick() {
        when (updState) {
            UPD_IDLE, UPD_ERR -> startUpdateFlow()
            UPD_READY -> {
                val apk = updReadyApk
                if (apk != null && apk.exists()) {
                    if (!installApk(apk)) { apk.delete(); updReadyApk = null; setUpdState(UPD_ERR, "İndirilen dosya geçersiz") }
                } else startUpdateFlow()
            }
            else -> {                       }
        }
    }

    private fun startUpdateFlow() {
        val a = updArgs ?: return
        updReadyApk = null
        setUpdFrac(0f)
        val sp = getSharedPreferences("umittv", MODE_PRIVATE)
        val saved = File(sp.getString("upd_ready_path", "") ?: "")
        if (a.code > 0 && sp.getInt("upd_ready_code", 0) == a.code && saved.isFile &&
            (updExpectedSha.isEmpty() || fileSha256(saved) == updExpectedSha)) {
            updReadyApk = saved; setUpdState(UPD_READY); return
        }
        setUpdState(UPD_PREP)
        beginDownload(a.url)
    }

                                                        
    private fun setUpdState(st: Int, msg: String = "") {
        updState = st
        updBusy = st == UPD_PREP || st == UPD_PERM || st == UPD_DL || st == UPD_INSTALLING
        val pri = updBtn ?: return
        val x = updSecBtn ?: return
        val sub = updStatusTv; val pv = updProgView
        updWaiting = false
        updTitleTv?.text = updTitle
        sub?.maxLines = if (st == UPD_ERR) 10 else 2   // uzun hata mesajı kesilmesin, kapsül uzasın
        if (st != UPD_DL) { updPctTv?.text = ""; updPctTv?.visibility = View.GONE }
        fun buttons(showPri: Boolean, showX: Boolean) {
            pri.visibility = if (showPri) View.VISIBLE else View.GONE
            x.visibility = if (showX) View.VISIBLE else View.GONE
        }
        when (st) {
            UPD_IDLE -> { buttons(true, true); pri.text = "İndir"; sub?.text = updIdleText; pv?.indeterminate = false; pv?.setTarget(0f) }
            UPD_PREP -> { buttons(false, false); sub?.text = "Hazırlanıyor…"; pv?.indeterminate = true; pv?.setTarget(0f) }
            UPD_PERM -> { buttons(false, false); sub?.text = "İzin bekleniyor… (açılan ekranda izni aç, sonra geri dön)"; pv?.indeterminate = true }
            UPD_DL -> { buttons(false, false); sub?.text = "İndiriliyor…"; if (pv != null && pv.target <= 0f) pv.indeterminate = true }
            UPD_INSTALLING -> { buttons(false, false); sub?.text = "Kuruluma geçiliyor…"; pv?.indeterminate = false; pv?.setTarget(1f) }
            UPD_READY -> { buttons(true, true); pri.text = "Kur"; sub?.text = "Kurulmaya hazır"; pv?.indeterminate = false; pv?.setTarget(1f) }
            UPD_ERR -> {
                buttons(true, true); pri.text = "Tekrar"
                val pct = ((pv?.target ?: 0f) * 100).toInt()
                val why = msg.ifBlank { "Bir sorun oluştu" }
                updTitleTv?.text = if (why.startsWith("İndir")) "İndirilemedi" else "Güncellenemedi"
                sub?.text = if (pct in 1..99) "Durduğu yer: %$pct\n$why" else why
                pv?.indeterminate = false   // dolgu kaldığı yerde kalır
            }
        }
        x.visibility = if (st == UPD_READY) View.VISIBLE else View.GONE
        updThemeApply?.invoke()
        if (st == UPD_READY) maybeAutoInstall()
        uiHandler.removeCallbacks(updCollapse)
        if (st == UPD_DL) uiHandler.postDelayed(updCollapse, 4000L)
        val info = updInfoBtn
        updFocusables = listOfNotNull(info, updIBtn, x.takeIf { it.visibility == View.VISIBLE }, pri.takeIf { it.visibility == View.VISIBLE })
        if (st == UPD_READY) x.requestFocus() else if (pri.visibility == View.VISIBLE) pri.requestFocus() else (updCard ?: info)?.requestFocus()                                 
    }

                                                                      
    private var updPollOn = false
    private var updLastBytes = 0L
    private var updLastT = 0L
    private var updSpeed = 0f
    private val updPoll = object : Runnable {
        override fun run() {
            if (!updPollOn || pendingDownloadId == -1L) { updPollOn = false; return }
            pollDownloadOnce()
            uiHandler.postDelayed(this, 500)
        }
    }

    private fun startUpdPoll() {
        if (updPollOn) return
        updPollOn = true; updLastBytes = 0L; updLastT = SystemClock.uptimeMillis(); updSpeed = 0f
        uiHandler.post(updPoll)
    }

    private fun stopUpdPoll() { updPollOn = false; uiHandler.removeCallbacks(updPoll) }

    private fun measureSpeed(got: Long) {
        val now = SystemClock.uptimeMillis()
        val dt = now - updLastT
        if (dt < 400L) return
        val inst = maxOf(0L, got - updLastBytes) * 1000f / dt
        updSpeed = if (updSpeed <= 0f) inst else updSpeed * 0.7f + inst * 0.3f
        updLastBytes = got; updLastT = now
    }

    private fun speedLine(got: Long, total: Long): String {
        if (updSpeed <= 20_000f) return fmtMb(got) + " / " + fmtMb(total) + " MB"
        val left = ((total - got) / updSpeed).toInt()
        return fmtSpeed(updSpeed) + "  •  " + (if (left < 60) "$left sn" else "${(left + 30) / 60} dk") + " kaldı"
    }

    private fun pollDownloadOnce() {
        val id = pendingDownloadId
        if (id == -1L) return
        val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        var cur: Cursor? = null
        try {
            cur = dm.query(DownloadManager.Query().setFilterById(id))
            if (cur == null || !cur.moveToFirst()) return
            val st = cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val got = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            var total = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            if (total <= 0L) total = updArgs?.size ?: 0L
            val pv = updProgView
            if ((st == DownloadManager.STATUS_PENDING || (st == DownloadManager.STATUS_RUNNING && got <= 0L)) &&
                SystemClock.uptimeMillis() - dlStartT > 8000L && !ownDlTried) {
                fallbackToOwnDownload(); return                                                      
            }
            if (st == DownloadManager.STATUS_PENDING) {
                updStatusTv?.text = "Sıraya alındı…"; pv?.indeterminate = true; return
            }
            if (st == DownloadManager.STATUS_PAUSED) {
                updStatusTv?.text = "İnternet bekleniyor…"
                if (!updWaiting) { updWaiting = true; updThemeApply?.invoke() }
                return
            }
                                               
            if (updWaiting) { updWaiting = false; updThemeApply?.invoke(); updLastT = SystemClock.uptimeMillis(); updLastBytes = got }
            measureSpeed(got)
            updStatusTv?.text = "İndiriliyor…"
            if (total > 0L) {
                val p = (got.toFloat() / total).coerceIn(0f, 1f)
                pv?.indeterminate = false; pv?.setTarget(p); setUpdFrac(p)
                updPctTv?.text = "%" + (p * 100).toInt(); updPctTv?.visibility = View.VISIBLE
                updStatusTv?.text = speedLine(got, total)
            } else {
                pv?.indeterminate = true
                updPctTv?.text = ""
                updDetailTv?.text = fmtMb(got) + " MB indirildi"
            }
        } catch (e: Exception) {
                           
        } finally { cur?.close() }
    }

                                                                                         
    private fun playUpdateChime() {
        Thread {
            var track: AudioTrack? = null
            try {
                val sr = 44100
                val secs = 2.0
                val n = (sr * secs).toInt()
                val dry = FloatArray(n)
                val freq = doubleArrayOf(659.25, 880.00, 1108.73, 1318.51)                                  
                val start = doubleArrayOf(0.00, 0.10, 0.20, 0.32)
                val amp = doubleArrayOf(0.50, 0.46, 0.42, 0.56)
                for (k in freq.indices) {
                    val s0 = (start[k] * sr).toInt()
                    val decay = if (k == 3) 2.2 else 3.4
                    for (i in s0 until n) {
                        val t = (i - s0) / sr.toDouble()
                        if (t > 1.7) break
                        val env = (1.0 - Math.exp(-t * 700.0)) * Math.exp(-t * decay)
                        val w = 2.0 * Math.PI * freq[k] * t
                        val s = Math.sin(w) +
                            0.30 * Math.sin(2.0 * w) * Math.exp(-t * 3.0) +
                            0.10 * Math.sin(3.01 * w) * Math.exp(-t * 6.0) +
                            0.04 * Math.sin(5.4 * w) * Math.exp(-t * 12.0)
                        dry[i] += (amp[k] * env * s).toFloat()
                    }
                }
                                
                val d1 = (0.16 * sr).toInt(); val d2 = (0.33 * sr).toInt()
                val mix = FloatArray(n)
                for (i in 0 until n) {
                    var v = dry[i]
                    if (i >= d1) v += dry[i - d1] * 0.26f
                    if (i >= d2) v += dry[i - d2] * 0.12f
                    mix[i] = v
                }
                var peak = 0.0001f
                for (v in mix) { val a = Math.abs(v); if (a > peak) peak = a }
                val g = 0.55f / peak
                val fade = (0.25 * sr).toInt()
                val pcm = ShortArray(n)
                for (i in 0 until n) {
                    var v = mix[i] * g
                    val left = n - i
                    if (left < fade) v *= left / fade.toFloat()
                    pcm[i] = (v.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                }
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track = t
                t.write(pcm, 0, pcm.size)
                t.play()
                Thread.sleep((secs * 1000).toLong() + 200L)
            } catch (e: Throwable) {
                                               
            } finally {
                try { track?.stop() } catch (e: Throwable) { }
                try { track?.release() } catch (e: Throwable) { }
            }
        }.start()
    }

    private fun showUpdateDialog(apkUrl: String, versionName: String, notes: String) {
        if (updDialogShowing || isFinishing) return
        updDialogShowing = true
        val msg = buildString {
            if (versionName.isNotBlank()) append("Yeni sürüm: $versionName\n\n")
            append(if (notes.isNotBlank()) notes else "Uygulamanın yeni bir sürümü hazır.")
        }
        AlertDialog.Builder(this)
            .setTitle("Güncelleme mevcut")
            .setMessage(msg)
            .setCancelable(false)
            .setPositiveButton("Güncelle") { d, _ -> d.dismiss(); updDialogShowing = false; beginDownload(apkUrl) }
            .setNegativeButton("Daha sonra") { d, _ -> d.dismiss(); updDialogShowing = false }
            .show()
    }

    private fun canInstallUnknown(): Boolean =
        Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()

       
                                                                                      
                                                                                             
                                                                             
       
    private fun openInstallPermissionSettings(): Boolean {
        if (Build.VERSION.SDK_INT < 26) return true
        val intents = listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        )
        for (intent in intents) {
            val opened = runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
                startActivityForResult(intent, REQ_INSTALL_SRC)
                true
            }.getOrDefault(false)
            if (opened) return true
        }
        return false
    }

    private fun beginDownload(apkUrl: String) {
        if (!canInstallUnknown()) {
                                                                                       
            pendingApkUrl = apkUrl
            awaitingInstallPermission = true
                                                                                                                                        
            getSharedPreferences("umittv", MODE_PRIVATE).edit().putString("upd_perm_url", apkUrl).putLong("upd_perm_at", System.currentTimeMillis()).apply()
            persistUpdArgs()
            setUpdState(UPD_PERM)
            toast("Kurulum için bir sonraki ekranda ÜmitTV'ye izin ver")
            suppressPip(60000L)
            if (!openInstallPermissionSettings()) {
                awaitingInstallPermission = false
                pendingApkUrl = null
                getSharedPreferences("umittv", MODE_PRIVATE).edit()
                    .remove("upd_perm_url").remove("upd_perm_at").remove("upd_perm_args").apply()
                setUpdState(UPD_ERR, "Bu TV'de bilinmeyen kaynak ayarı açılamadı. TV Ayarları > Uygulamalar > Ümit TV > Bilinmeyen uygulamaları yükle bölümünden izin verip Güncelle'yi tekrar deneyin.")
                toast("Kurulum izni ekranı açılamadı; uygulama çökmesi önlendi")
            }
            return
        }
        startApkDownload(apkUrl)
    }

                                                                                                                                          
    private fun persistUpdArgs() {
        val a = updArgs ?: return
        runCatching {
            val j = JSONObject().put("url", a.url).put("ver", a.ver).put("size", a.size)
                .put("notes", a.notes).put("code", a.code).put("sha", updExpectedSha)
            getSharedPreferences("umittv", MODE_PRIVATE).edit().putString("upd_perm_args", j.toString()).apply()
        }
    }

    private fun restoreUpdArgs(url: String) {
        if (updArgs != null) return
        val sp = getSharedPreferences("umittv", MODE_PRIVATE)
        val j = runCatching { JSONObject(sp.getString("upd_perm_args", "") ?: "") }.getOrNull()
        updArgs = if (j != null) UpdArgs(j.optString("url", url).ifBlank { url }, j.optString("ver", ""), j.optLong("size", 0L), j.optString("notes", ""), j.optInt("code", 0))
        else UpdArgs(url, "", 0L, "", 0)
        val sh = j?.optString("sha", "") ?: ""
        if (updExpectedSha.isEmpty() && UpdateUtil.isValidSha256(sh)) updExpectedSha = sh
    }

                                                                                                                                   
    private fun checkPendingInstallResume(fromResult: Boolean = false) {
        if (!awaitingInstallPermission) {
                                                                                                                                     
            val sp = getSharedPreferences("umittv", MODE_PRIVATE)
            val pu = sp.getString("upd_perm_url", null) ?: return
            val fresh = System.currentTimeMillis() - sp.getLong("upd_perm_at", 0L) < 10L * 60 * 1000
            if (fresh) restoreUpdArgs(pu)
            sp.edit().remove("upd_perm_url").remove("upd_perm_at").remove("upd_perm_args").apply()
            if (!fresh || isFinishing) return
            updHidden = false
            ensureUpdBanner()
            if (updState == UPD_DL || updState == UPD_PREP || pendingDownloadId != -1L || ownDlActive) return
            if (canInstallUnknown()) { setUpdState(UPD_PREP); startApkDownload(pu) }
            else setUpdState(UPD_ERR, "Kurulum izni verilmedi")
            return
        }
        val granted = canInstallUnknown()
        if (!granted && !fromResult) return                                                         
        awaitingInstallPermission = false
        getSharedPreferences("umittv", MODE_PRIVATE).edit().remove("upd_perm_url").remove("upd_perm_at").remove("upd_perm_args").apply()
        val u = pendingApkUrl; pendingApkUrl = null
        updHidden = false
        ensureUpdBanner()
        if (granted && u != null) {
            setUpdState(UPD_PREP)
            startApkDownload(u)
        } else {
            setUpdState(UPD_ERR, "Kurulum izni verilmedi")
        }
    }

                                                                                                                                   
                                                                                                                           
    @Volatile private var updExpectedSha: String = ""

    private fun fileSha256(f: File): String = try {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins -> val buf = ByteArray(64 * 1024); while (true) { val n = ins.read(buf); if (n <= 0) break; md.update(buf, 0, n) } }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (e: Exception) { "" }

    private fun startApkDownload(apkUrl: String) {
        if (!apkUrl.startsWith("https://api.github.com/")) { enqueueApk(apkUrl); return }
        Thread {
            var signed: String? = null
            try {
                val c = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000; readTimeout = 10000; instanceFollowRedirects = false
                    setRequestProperty("Accept", "application/octet-stream")
                }
                if (c.responseCode in 300..399) signed = c.getHeaderField("Location")
                c.disconnect()
            } catch (e: Exception) { }
            runOnUiThread {
                if (signed.isNullOrBlank()) setUpdState(UPD_ERR, "Güncelleme adresi alınamadı") else enqueueApk(signed!!)
            }
        }.start()
    }

    private fun enqueueApk(apkUrl: String) {
        try {
            if (File(updDir(), updPartName()).length() > 0L) { lastApkUrl = apkUrl; startOwnDownload(apkUrl); return }
            registerDownloadReceiverIfNeeded()
                                                                            
            runCatching {
                getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.listFiles()
                    ?.filter { it.name.startsWith("UmitTV_update") && it.name != updPartName() }?.forEach { it.delete() }
            }
            pendingApkName = "UmitTV_update_" + System.currentTimeMillis() + ".apk"
            lastApkUrl = apkUrl; ownDlTried = false; dlStartT = SystemClock.uptimeMillis()
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val req = DownloadManager.Request(Uri.parse(apkUrl))
                .setTitle("ÜmitTV güncelleme")
                .setDescription("İndiriliyor…")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, pendingApkName)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
            pendingDownloadId = dm.enqueue(req)
            setUpdState(UPD_DL)
            startUpdPoll()
        } catch (e: Exception) {
                                                                                                          
            startOwnDownload(apkUrl)
        }
    }

                                                                                                                         
    private var lastApkUrl = ""
    private var dlStartT = 0L
    private var ownDlTried = false
    @Volatile private var ownDlActive = false

    private fun fallbackToOwnDownload() {
        val id = pendingDownloadId
        stopUpdPoll()
        pendingDownloadId = -1L
        if (id != -1L) runCatching { (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).remove(id) }
        startOwnDownload(lastApkUrl)
    }

    private fun ownProgress(got: Long, total: Long) {
        val pv = updProgView
        if (updWaiting) { updWaiting = false; updThemeApply?.invoke(); updLastT = SystemClock.uptimeMillis(); updLastBytes = got }
        updStatusTv?.text = "İndiriliyor…"
        if (total > 0L) {
            val p = (got.toFloat() / total).coerceIn(0f, 1f)
            pv?.indeterminate = false; pv?.setTarget(p); setUpdFrac(p)
            updPctTv?.text = "%" + (p * 100).toInt(); updPctTv?.visibility = View.VISIBLE
            measureSpeed(got)
            updStatusTv?.text = speedLine(got, total)
        } else {
            pv?.indeterminate = true
            updDetailTv?.text = fmtMb(got) + " MB indirildi"
        }
    }

    private fun updPartName() = "UmitTV_update_" + (updArgs?.code ?: 0) + ".part"
    private fun updDir(): File = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: cacheDir

    // Yedek indirici: kaldığı yerden devam eder, bağlantı koparsa kendiliğinden yeniden dener.
    private fun startOwnDownload(url: String) {
        if (ownDlActive) return
        // Asıl adres kullanılır: GitHub'ın süreli (imzalı) adresi her denemede yenilenir.
        val src = updArgs?.url?.ifBlank { null } ?: url
        if (src.isBlank()) { setUpdState(UPD_ERR, "Güncelleme adresi yok"); return }
        ownDlTried = true; ownDlActive = true
        updLastBytes = 0L; updLastT = SystemClock.uptimeMillis(); updSpeed = 0f
        val dir = updDir()
        val part = File(dir, updPartName())
        runCatching {
            dir.mkdirs()
            dir.listFiles()?.filter { it.name.startsWith("UmitTV_update") && it.name != part.name }?.forEach { it.delete() }
        }
        pendingApkName = part.name.removeSuffix(".part") + ".apk"
        val out = File(dir, pendingApkName)
        setUpdState(UPD_DL)
        updStatusTv?.text = "İndiriliyor…"; updProgView?.indeterminate = true
        val expected = updArgs?.size ?: 0L
        Thread {
            var err: String? = null
            var fails = 0
            while (!isDestroyed) {
                var fatal = false
                val before = part.length()
                try {
                    if (expected > 0L && before == expected) { err = null; break }
                    fun open(addr: String): HttpURLConnection = (URL(addr).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15000; readTimeout = 25000; instanceFollowRedirects = false
                        setRequestProperty("Accept", "application/octet-stream")
                        setRequestProperty("User-Agent", "UmitTV")
                        if (before > 0L) setRequestProperty("Range", "bytes=$before-")
                    }
                    var u = src
                    var hops = 0
                    var conn = open(u)
                    var code = conn.responseCode
                    while (code in 300..399 && hops < 6) {
                        val loc = conn.getHeaderField("Location")
                        conn.disconnect()
                        if (loc.isNullOrBlank()) throw java.io.IOException("yönlendirme hatası")
                        u = URL(URL(u), loc).toString(); hops++
                        conn = open(u)
                        code = conn.responseCode
                    }
                    if (code == 416) { conn.disconnect(); part.delete(); throw java.io.IOException("HTTP 416") }
                    if (code !in 200..299) {
                        conn.disconnect()
                        fatal = code in 400..499 && code != 408 && code != 429
                        throw java.io.IOException("HTTP $code")
                    }
                    val resume = code == 206 && before > 0L
                    var got = if (resume) before else 0L
                    val len = conn.contentLength.toLong()
                    val total = if (len > 0L) got + len else expected
                    var lastUi = 0L
                    conn.inputStream.use { ins ->
                        java.io.FileOutputStream(part, resume).use { os ->
                            val buf = ByteArray(64 * 1024)
                            while (!isDestroyed) {
                                val n = ins.read(buf)
                                if (n < 0) break
                                os.write(buf, 0, n)
                                got += n
                                val now = SystemClock.uptimeMillis()
                                if (now - lastUi > 500L) { lastUi = now; val g = got; runOnUiThread { ownProgress(g, total) } }
                            }
                        }
                    }
                    conn.disconnect()
                    if (total > 0L && got < total) throw java.io.IOException("eksik indirme")
                    err = null; break
                } catch (e: Exception) {
                    err = e.message ?: "bağlantı hatası"
                    if (part.length() > before) fails = 0
                    fails++
                    if (fatal || fails > 30) break
                    runOnUiThread { ownWaiting() }
                    try { Thread.sleep(minOf(30_000L, 3_000L * fails)) } catch (x: InterruptedException) { break }
                }
            }
            runOnUiThread {
                ownDlActive = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (err == null && part.renameTo(out)) onApkDownloaded(out)
                else {
                    if (updHidden) { updHidden = false; ensureUpdBanner() }
                    setUpdState(UPD_ERR, "İndirme başarısız: " + (err ?: "dosya kaydedilemedi"))
                }
            }
        }.start()
    }

    private fun ownWaiting() {
        updStatusTv?.text = "İnternet bekleniyor…"
        updSpeed = 0f
        if (!updWaiting) { updWaiting = true; updThemeApply?.invoke() }
    }

    // ---- Küçük kapsül: üst ortada halka + yüzde. Kumanda tuşlarını almaz; dokununca büyür. ----
    private var updFrac = 0f
    private var updMini: View? = null
    private var updMiniRing: UpdRingView? = null
    private var updMiniPct: android.widget.TextView? = null
    private val updCollapse = Runnable { if (updState == UPD_DL && !updWaiting && updBanner != null) hideUpdateModal() }

    private fun showUpdMini() {
        removeUpdMini()
        val box = FrameLayout(this).apply {
            isClickable = true; isFocusable = false
            contentDescription = "Güncelleme indiriliyor"
            setOnClickListener { updHidden = false; ensureUpdBanner() }
        }
        val ring = UpdRingView(this, withAlpha(thText, 0.22f), thAcc).apply { frac = updFrac }
        box.addView(ring, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        val lion = android.widget.ImageView(this).apply { setImageResource(R.drawable.ic_launcher_fg); scaleX = 432f / 323f; scaleY = 432f / 323f }
        box.addView(lion, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(6) })
        val pct = android.widget.TextView(this).apply {
            text = "%" + (updFrac * 100).toInt(); textSize = 13f; gravity = Gravity.CENTER; setTextColor(thOn)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = GradientDrawable().apply { setColor(thAcc); cornerRadius = dp(11).toFloat() }
        }
        box.addView(pct, FrameLayout.LayoutParams(dp(52), dp(22), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        val cutTop = if (!onTvDevice && Build.VERSION.SDK_INT >= 28) window.decorView.rootWindowInsets?.displayCutout?.safeInsetTop ?: 0 else 0
        root.addView(box, FrameLayout.LayoutParams(dp(72), dp(78), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = if (onTvDevice) dp(16) else cutTop + dp(8) })
        box.bringToFront()
        updMini = box; updMiniRing = ring; updMiniPct = pct
    }

    private fun removeUpdMini() {
        updMini?.let { (it.parent as? ViewGroup)?.removeView(it) }
        updMini = null; updMiniRing = null; updMiniPct = null
    }

    private fun setUpdFrac(p: Float) {
        updFrac = p
        updMiniRing?.frac = p
        updMiniPct?.text = "%" + (p * 100).toInt()
    }

    private fun onApkDownloaded(apk: File) {
        val want = updExpectedSha
        if (want.isNotEmpty() && fileSha256(apk) != want) {
            runCatching { apk.delete() }
            if (updHidden) { updHidden = false; ensureUpdBanner() }
            setUpdState(UPD_ERR, "İndirilen dosya doğrulanamadı (SHA-256), tekrar dene")
            return
        }
        updReadyApk = apk
        getSharedPreferences("umittv", MODE_PRIVATE).edit()
            .putInt("upd_ready_code", updArgs?.code ?: 0).putString("upd_ready_path", apk.absolutePath).apply()
        if (updHidden) { updHidden = false; ensureUpdBanner() }
        setUpdState(UPD_READY)
    }

    private var updLaterCode = 0

    // "Sonra kur": indirilen dosya saklanır, uygulama bir sonraki açılışta yeniden sorar.
    private fun laterUpdate() {
        updLaterCode = updArgs?.code ?: 0
        getSharedPreferences("umittv", MODE_PRIVATE).edit().remove("upd_last_check").apply()
        closeUpdateBanner(false)
    }

    private fun registerDownloadReceiverIfNeeded() {
        if (dlReceiverOn) return
        val f = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        runCatching { registerReceiver(dlCompleteReceiver, f); dlReceiverOn = true }
    }

    private val dlCompleteReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id == -1L || id != pendingDownloadId) return
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            var cur: Cursor? = null
            try {
                cur = dm.query(DownloadManager.Query().setFilterById(id))
                if (cur != null && cur.moveToFirst()) {
                    val statusIdx = cur.getColumnIndex(DownloadManager.COLUMN_STATUS)
                    val status = if (statusIdx >= 0) cur.getInt(statusIdx) else -1
                    stopUpdPoll()
                    if (status == DownloadManager.STATUS_SUCCESSFUL) {
                        onApkDownloaded(File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), pendingApkName))
                    } else if (!ownDlTried && lastApkUrl.isNotBlank()) {
                        pendingDownloadId = -1L
                        startOwnDownload(lastApkUrl)                                                              
                    } else {
                        if (updHidden) { updHidden = false; ensureUpdBanner() }
                        setUpdState(UPD_ERR, "İndirme başarısız oldu")
                    }
                }
            } finally {
                cur?.close()
                pendingDownloadId = -1L
            }
        }
    }

    private fun installApk(apk: File): Boolean {
        if (!apk.exists()) { toast("Güncelleme dosyası bulunamadı"); return false }
                                                                                                                
        val info = runCatching { packageManager.getPackageArchiveInfo(apk.absolutePath, 0) }.getOrNull()
        if (info == null) { toast("İndirilen dosya bozuk (" + (apk.length() / 1024) + " KB), tekrar dene"); return false }
        val newCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
        if (info.packageName != packageName) {
            toast("İndirilen dosya ÜmitTV değil (paket: ${info.packageName}); güncelleme sunucusu yanlış APK verdi"); return false
        }
        if (newCode <= currentVersionCode()) {
            toast("İndirilen dosya eski sürüm (kod $newCode, kurulu ${currentVersionCode()}), tekrar dene"); return false
        }
        return try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apk)
                                                                                                                         
                                                                                                                 
                                                                                                                 
            @Suppress("DEPRECATION")
            val i = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                putExtra(Intent.EXTRA_INSTALLER_PACKAGE_NAME, "com.android.vending")
                putExtra("installerPackageName", "com.android.vending")
                putExtra("android.intent.extra.INSTALL_REASON", 1)
            }
            suppressPip(60000L)
            try {
                startActivity(i)
            } catch (e: Exception) {
                                                                              
                startActivity(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
            true
        } catch (e: Exception) {
            toast("Kurulum ekranı açılamadı: ${e.message}")
            false
        }
    }
}

                                                                    
private const val UPD_IDLE = 0
private const val UPD_PREP = 1
private const val UPD_PERM = 2
private const val UPD_DL = 3
private const val UPD_INSTALLING = 4
private const val UPD_READY = 5
private const val UPD_ERR = 6

                                                                                          
// Dolan kapsül: kartın içi indirme oranında dolar. Sürekli animasyon yok; yalnızca yüzde değişince çizilir.
private class UpdFillDrawable(private val d: Float) : android.graphics.drawable.Drawable() {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * d }
    private val rect = android.graphics.RectF()
    var target = 0f
        private set
    var indeterminate = false

    fun setTarget(p: Float) {
        val v = (p.coerceIn(0f, 1f) * 100).toInt() / 100f
        if (v != target) { target = v; invalidateSelf() }
    }

    private var c1 = 0xFF5A2A0E.toInt()
    private var c2 = c1

    fun setColors(back: Int, from: Int, to: Int, edge: Int) {
        bg.color = back; c1 = from; c2 = to; line.color = edge
        applyShader(); invalidateSelf()
    }

    private fun applyShader() {
        fill.shader = LinearGradient(0f, 0f, maxOf(1, bounds.width()).toFloat(), 0f, c1, c2, Shader.TileMode.CLAMP)
    }

    override fun onBoundsChange(b: android.graphics.Rect) { applyShader() }

    override fun draw(c: Canvas) {
        rect.set(bounds)
        val r = minOf(rect.height() / 2f, 44f * d)
        c.drawRoundRect(rect, r, r, bg)
        if (target > 0f) {
            c.save(); c.clipRect(rect.left, rect.top, rect.left + rect.width() * target, rect.bottom)
            c.drawRoundRect(rect, r, r, fill); c.restore()
        }
        val half = line.strokeWidth / 2f
        rect.inset(half, half)
        c.drawRoundRect(rect, r - half, r - half, line)
    }

    override fun getOutline(o: android.graphics.Outline) { o.setRoundRect(bounds, minOf(bounds.height() / 2f, 44f * d)) }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

private class UpdRingView(ctx: Context, private val back: Int, private val main: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f * resources.displayMetrics.density }
    private val oval = android.graphics.RectF()
    var frac = 0f
        set(v) { if (v != field) { field = v; invalidate() } }

    override fun onDraw(c: Canvas) {
        val pad = p.strokeWidth / 2f
        oval.set(pad, pad, width - pad, height - pad)
        p.color = back; c.drawOval(oval, p)
        p.color = main; c.drawArc(oval, -90f, 360f * frac, false, p)
    }
}

private class UpdMaxHeightScroll(ctx: Context, private val maxH: Int) : android.widget.ScrollView(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST))
    }
}

                                                                  
private class UpdCloudIcon(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    fun setIconColor(c: Int) { p.color = c; invalidate() }
    private val path = Path().apply {
        fillType = Path.FillType.EVEN_ODD
        moveTo(19.35f, 10.04f)
        cubicTo(18.67f, 6.59f, 15.64f, 4f, 12f, 4f)
        cubicTo(9.11f, 4f, 6.6f, 5.64f, 5.35f, 8.04f)
        cubicTo(2.34f, 8.36f, 0f, 10.91f, 0f, 14f)
        cubicTo(0f, 17.31f, 2.69f, 20f, 6f, 20f)
        lineTo(19f, 20f)
        cubicTo(21.76f, 20f, 24f, 17.76f, 24f, 15f)
        cubicTo(24f, 12.36f, 21.95f, 10.22f, 19.35f, 10.04f)
        close()
        moveTo(17f, 13f); lineTo(12f, 18f); lineTo(7f, 13f); lineTo(10f, 13f); lineTo(10f, 9f)
        lineTo(14f, 9f); lineTo(14f, 13f); lineTo(17f, 13f); close()
    }
    override fun onDraw(c: Canvas) {
        val sc = Math.min(width, height) / 24f
        c.save(); c.scale(sc, sc); c.drawPath(path, p); c.restore()
    }
}

                                                                                                                 
private class NfBuf : java.io.ByteArrayOutputStream(64 * 1024) {
    fun rawBuf(): ByteArray = buf
}
