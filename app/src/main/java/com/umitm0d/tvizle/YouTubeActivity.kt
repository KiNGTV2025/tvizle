package com.umitm0d.tvizle

import android.app.Activity
import android.app.DownloadManager
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Rational
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * ÜmitTV'ye GÖMÜLÜ "YouTube Pro 4.0" (ayrı APK gerekmez).
 * YouTube_Pro_4.0.apk'nın çalışma mantığı buraya taşındı:
 *  - m.youtube.com ana sayfası araya girilerek alınır, CSP başlığı/meta'sı silinir
 *  - sayfa yüklenince trustedTypes politikası + ytpro / bgplay / innertube betikleri enjekte edilir
 *    (betikler jsdelivr'den çekilir, ilk indirmeden sonra cihazda önbelleğe alınır → çevrimdışı da açılır)
 *  - "Android" JS köprüsü (bgStart/bgPlay/bgPause/bgStop, pipvid, downvid, parlaklık/ses, vb.)
 *  - arka planda oynatma: YtProService (MediaSession + bildirim: önceki/oynat-duraklat/sonraki)
 *  - izleme sayfasında ana ekrana çıkınca otomatik PiP (arka plan oynatma açıksa)
 * TV / kumandalı cihazda: youtube.com/tv (leanback, D-pad uyumlu).
 */
class YouTubeActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null
    private var tvMode = false
    private lateinit var backBtn: android.widget.TextView

    @Volatile private var bgActive = false      // YouTube Pro: MainActivity.b
    @Volatile private var bgStarted = false     // YouTube Pro: MainActivity.c
    @Volatile private var inPip = false
    private var bgTitle = ""; private var bgSub = ""; private var bgIcon = ""; private var bgDur = 0L
    private var receiver: BroadcastReceiver? = null

    // 16.2: YouTube iskelet (gri kutular) ekranında takılırsa eklentisiz "düz mod"a düşme güvenlik ağı
    @Volatile private var safeMode = false
    private var safeNotified = false
    private val uiHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val feedCheck = Runnable { checkFeed() }
    @Volatile private var reqLog = 0
    private var stage = 0   // 0: eklentili, 1: düz mod, 2: düz mod + temizlenmiş veri
    private val dbg = ArrayList<String>()

    /** Tanı günlüğü: İndirilenler/ytpro_log.txt */
    private val logEx = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var logUri: Uri? = null

    private fun dlog(m: String) {
        val line = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " " + m
        synchronized(dbg) { dbg.add(line); if (dbg.size > 150) dbg.removeAt(0) }
        try { logEx.execute { writeLog() } } catch (_: Throwable) {}
    }

    /** Günlüğün tamamını İndirilenler klasörüne yazar (Android 10+ MediaStore, eski sürümlerde doğrudan dosya). */
    private fun writeLog() {
        val text = synchronized(dbg) { dbg.joinToString("\n") }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val cr = contentResolver
                val col = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
                if (logUri == null) {
                    cr.query(col, arrayOf(android.provider.MediaStore.MediaColumns._ID),
                        android.provider.MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + android.provider.MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                        arrayOf("ytpro_log.txt", "Download/%"), null)?.use {
                        if (it.moveToFirst()) logUri = android.content.ContentUris.withAppendedId(col, it.getLong(0))
                    }
                    if (logUri == null) {
                        val v = android.content.ContentValues().apply {
                            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "ytpro_log.txt")
                            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        }
                        logUri = cr.insert(col, v)
                    }
                }
                logUri?.let { u -> cr.openOutputStream(u, "wt")?.use { it.write(text.toByteArray()) } }
            } else {
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ytpro_log.txt").writeText(text)
            }
        } catch (_: Throwable) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        alive = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        tvMode = intent.getBooleanExtra(EXTRA_TV, false)
        applyYtOrientation()
        // 16.6: YouTube Pro (gömülü) her zaman öncelikli. Eski sürümlerin kaydettiği "6 saat düz mod" kalıntısı silinir.
        safeMode = false
        getSharedPreferences("YTPRO", 0).edit().remove("safe_until").apply()
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        web = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            isFocusable = true
            isFocusableInTouchMode = true
        }
        root.addView(web, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        // ÜmitTV'ye dön düğmesi (dokunmatik + kumanda D-pad: odaklanınca vurgulanır, TAMAM/ENTER ile çalışır)
        val dp = resources.displayMetrics.density
        backBtn = android.widget.TextView(this).apply {
            text = if (tvMode) "ÜmitTV  (MENÜ / KIRMIZI)" else "ÜmitTV"
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_umit_back, 0, 0, 0)
            compoundDrawablePadding = (8 * dp).toInt()
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER
            setPadding((16 * dp).toInt(), (9 * dp).toInt(), (16 * dp).toInt(), (9 * dp).toInt())
            isFocusable = true
            isClickable = true
            isFocusableInTouchMode = false
            alpha = 1f
            elevation = 12 * dp
            fun bg(focused: Boolean) = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 24 * dp
                setColor(if (focused) Color.parseColor("#FF7A00") else Color.parseColor("#CC1A1A1A"))
                setStroke((2 * dp).toInt(), if (focused) Color.WHITE else Color.parseColor("#66FFFFFF"))
            }
            background = bg(false)
            setOnFocusChangeListener { _, f -> background = bg(f); animate().scaleX(if (f) 1.08f else 1f).scaleY(if (f) 1.08f else 1f).setDuration(120).start() }
            setOnClickListener { finish() }
            translationZ = 100 * dp
        }
        root.addView(backBtn, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.BOTTOM or android.view.Gravity.START)
            .apply { setMargins((12 * dp).toInt(), 0, 0, ((if (tvMode) 18 else 76) * dp).toInt()) })

        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.javaScriptCanOpenWindowsAutomatically = false
        s.setSupportMultipleWindows(false)
        s.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        if (tvMode) {
            s.userAgentString = TV_UA
            s.useWideViewPort = true
            s.loadWithOverviewMode = true
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }
        if (!tvMode) web.addJavascriptInterface(Bridge(), "Android")

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, cb: CustomViewCallback) {
                if (customView != null) { cb.onCustomViewHidden(); return }
                customView = view; customCb = cb
                root.addView(view, FrameLayout.LayoutParams(-1, -1))
                web.visibility = View.GONE
                backBtn.visibility = View.GONE
                hideSystemUi(true)
                applyYtOrientation()
            }
            override fun onHideCustomView() { leaveCustomView() }
            override fun onProgressChanged(v: WebView?, p: Int) { if (p % 25 == 0 || p == 100) dlog("ilerleme %" + p) }
            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR)
                    dlog("JS: " + m.message().take(150) + " @" + (m.sourceId() ?: "").takeLast(40) + ":" + m.lineNumber())
                return false
            }
            override fun onPermissionRequest(req: PermissionRequest) {
                // YouTube Pro: sesli arama için mikrofon izni (yalnızca youtube.com)
                runOnUiThread {
                    if (req.origin.host?.endsWith("youtube.com") == true) {
                        if (Build.VERSION.SDK_INT >= 23 &&
                            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 7)
                        }
                        req.grant(req.resources)
                    } else req.deny()
                }
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                val h = req.url.host ?: return true
                return !isAllowedHost(h)   // YouTube/Google dışına gitme
            }
            override fun shouldInterceptRequest(v: WebView, req: WebResourceRequest): WebResourceResponse? {
                val url = req.url.toString()
                if (reqLog < 70) { reqLog++; dlog("istek" + (if (req.isForMainFrame) "[ANA]" else "") + (if (tvMode || safeMode) "[düz]" else "") + " " + req.method + " " + url.take(110)) }
                if (tvMode || safeMode) return null
                val h = req.url.host ?: return null
                // giriş / hesap sayfalarına dokunma
                if (SIGNIN.any { url.contains(it) }) return null
                // ana sayfa HTML'i: CSP'yi sil (ytpro betikleri çalışabilsin)
                if (req.isForMainFrame && (h == "m.youtube.com" || h == "www.youtube.com") && req.method == "GET") {
                    return fetchPage(req, url)
                }
                if (url.startsWith("https://www.google.com/js/") || url.startsWith("https://www.google.com/recaptcha/")) {
                    return proxyGoogle(req, url)
                }
                if (url.contains("youtube.com/ytpro_cdn/")) return fetchPro(url)
                return null
            }
            override fun onPageFinished(v: WebView, url: String?) {
                if (tvMode) return
                val u = url ?: return
                val h = Uri.parse(u).host ?: return
                val yt = h.endsWith("youtube.com") && !SIGNIN.any { u.contains(it) }
                if (yt && !safeMode) {
                    // 16.2: reklam engelleyici + sayfa içi düğme artık HTML'e gömülmüyor (sayfa orijinaliyle aynı kalsın), burada enjekte edilir
                    v.evaluateJavascript(PRO_JS, null)
                    v.evaluateJavascript(TR_JS, null)
                    v.evaluateJavascript(ADBLOCK_JS, null)
                    v.evaluateJavascript("(function(){try{var o=screen.orientation;if(o){o.lock=function(){return Promise.resolve()};o.unlock=function(){}}}catch(e){}})();", null)
                    // 16.9: sayfa içi yedek ÜmitTV düğmesi kaldırıldı (yerel düğmeyle çift görünüyordu)
                    v.evaluateJavascript("var __b=document.getElementById('umit-back');if(__b)__b.remove();", null)
                }
                dlog("bitti " + u.take(80) + (if (safeMode) " [düz]" else " [pro]"))
                // izleme sayfasından çıkıldıysa arka plan servisini durdur
                if (!u.contains("youtube.com/watch") && !u.contains("youtube.com/shorts") && bgActive) stopBg()
            }
            override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) {
                dlog("başladı " + (url ?: "").take(80))
                if (!tvMode && (Uri.parse(url ?: "").host ?: "").endsWith("youtube.com")) scheduleFeedCheck()
            }
            override fun onReceivedError(v: WebView, req: WebResourceRequest, err: android.webkit.WebResourceError) {
                dlog("AĞ HATA " + err.errorCode + " " + err.description + " " + req.url.toString().take(90))
            }
            override fun onReceivedHttpError(v: WebView, req: WebResourceRequest, resp: WebResourceResponse) {
                if (resp.statusCode >= 400) dlog("HTTP " + resp.statusCode + " " + req.url.toString().take(90))
            }
        }
        val rcv = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                val js = when (i?.getStringExtra("actionname")) {
                    "PAUSE_ACTION" -> "pauseVideo();"
                    "PLAY_ACTION" -> "playVideo();"
                    "NEXT_ACTION" -> "playNext();"
                    "PREV_ACTION" -> "playPrev();"
                    "SEEKTO" -> "seekTo(${(i.getLongExtra("pos", 0L)) / 1000});"
                    else -> return
                }
                web.evaluateJavascript(js, null)
            }
        }
        receiver = rcv
        val f = IntentFilter(YtProService.ACTION)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rcv, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(rcv, f)

        web.loadUrl(if (tvMode) "https://www.youtube.com/tv" else "https://m.youtube.com/")
        backBtn.bringToFront()
        Toast.makeText(this, "ÜMİT TV DEN YOUTUBE SAYFASINA GEÇİLİYOR", Toast.LENGTH_SHORT).show()
        web.requestFocus()
    }

    // ---------------------------------------------------------------- iskelet ekranı güvenlik ağı (16.2)

    /** Ana sayfa yüklendikten 12 sn sonra hâlâ hiç video bağlantısı yoksa (gri iskelet kutuları) kontrol eder. */
    private fun scheduleFeedCheck() {
        uiHandler.removeCallbacks(feedCheck)
        uiHandler.postDelayed(feedCheck, 10000)
    }

    private fun checkFeed() {
        if (tvMode || isFinishing || isDestroyed || customView != null) return
        val u = web.url ?: return
        val p = Uri.parse(u).path ?: "/"
        if (p != "/" && p.isNotEmpty()) return          // yalnızca ana sayfa akışı
        web.evaluateJavascript(CHECK_JS) { r ->
            dlog("kontrol: video bağlantısı=" + r + " aşama=" + stage + " ilerleme=%" + web.progress)
            if (r?.trim() != "0") return@evaluateJavascript   // içerik var (ya da ölçülemedi) → dokunma
            stage++
            val last = synchronized(dbg) { dbg.filter { it.contains("HATA") || it.contains("HTTP") || it.contains("JS:") }.lastOrNull() ?: "hata kaydı yok" }
            when (stage) {
                1 -> {
                    // 16.6: önce YouTube Pro'yu önbelleği temizleyip yeniden dene (düz moda hemen düşme)
                    Toast.makeText(this, "YouTube Pro yeniden deneniyor\n" + last.takeLast(110), Toast.LENGTH_LONG).show()
                    try { web.stopLoading(); web.clearCache(true); web.resumeTimers() } catch (_: Throwable) {}
                    web.loadUrl("https://m.youtube.com/")
                }
                2 -> {
                    // YALNIZCA YouTube'un verisi silinir. deleteAllData()/removeAllCookies() ÜmitTV sayfasının da
                    // üyelik kaydını siliyor, kullanıcı "Erişim engellendi" ile üyelikten atılıyordu.
                    Toast.makeText(this, "YouTube verisi temizleniyor, Pro tekrar deneniyor", Toast.LENGTH_LONG).show()
                    try {
                        web.stopLoading()
                        val ws = android.webkit.WebStorage.getInstance()
                        ws.deleteOrigin("https://m.youtube.com")
                        ws.deleteOrigin("https://www.youtube.com")
                        web.clearCache(true); web.clearHistory()
                    } catch (_: Throwable) {}
                    web.loadUrl("https://m.youtube.com/")
                }
                else -> if (!safeNotified) {
                    safeNotified = true
                    Toast.makeText(this, "YouTube'a bağlanılamıyor (ağ/VPN/DPI?)\n" + last.takeLast(110), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // ---------------------------------------------------------------- ağ yardımcıları

    private fun isAllowedHost(h: String): Boolean =
        h.endsWith("youtube.com") || h.endsWith("google.com") || h.endsWith("googleusercontent.com") ||
            h.endsWith("gstatic.com") || h.endsWith("youtu.be") || h.endsWith("ytimg.com") ||
            h.endsWith("googlevideo.com") || h.endsWith("googleapis.com")

    private fun fetchPage(req: WebResourceRequest, url: String): WebResourceResponse? = try {
        val t0 = System.currentTimeMillis()
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "GET"
        c.connectTimeout = 10000; c.readTimeout = 15000
        for ((k, v) in req.requestHeaders) if (!k.equals("Accept-Encoding", true)) c.setRequestProperty(k, v)
        CookieManager.getInstance().getCookie(url)?.let { c.setRequestProperty("Cookie", it) }
        c.connect()
        val hdr = HashMap<String, String>()
        val cm = CookieManager.getInstance()
        for ((k, v) in c.headerFields) {
            if (k == null) continue
            val lk = k.lowercase()
            // 16.2: araya girilen yanıtlarda WebView çerezleri kendi kaydetmez (YSC, VISITOR_INFO1_LIVE...) → elle kaydet
            if (lk == "set-cookie") { for (ck in v) try { cm.setCookie(url, ck) } catch (_: Throwable) {}; continue }
            if (lk == "content-security-policy" || lk == "content-security-policy-report-only") continue
            // gövdeyi değiştirdiğimiz için uzunluk/sıkıştırma başlıkları artık yanlış → sayfa yarım kalıyordu
            if (lk == "content-length" || lk == "content-encoding" || lk == "transfer-encoding" || lk == "content-type" || lk == "etag") continue
            hdr[k] = v.joinToString(", ")
        }
        val rx = Regex("<meta[^>]*http-equiv=[\"']?Content-Security-Policy[\"']?[^>]*>", RegexOption.IGNORE_CASE)
        var html = c.inputStream.bufferedReader().readText()
        html = rx.replace(html, "")
        dlog("fetchPage " + c.responseCode + " " + html.length + " karakter, " + (System.currentTimeMillis() - t0) + " ms")
        WebResourceResponse("text/html", "utf-8", c.responseCode, "OK", hdr, ByteArrayInputStream(html.toByteArray()))
    } catch (e: Throwable) { dlog("fetchPage HATA " + e); null }

    private fun proxyGoogle(req: WebResourceRequest, url: String): WebResourceResponse? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        req.requestHeaders["User-Agent"]?.let { c.setRequestProperty("User-Agent", it) }
        c.setRequestProperty("Referer", "https://www.youtube.com/")
        c.instanceFollowRedirects = true
        c.connectTimeout = 10000; c.readTimeout = 10000
        c.connect()
        val ct = c.contentType?.substringBefore(';')?.trim() ?: "application/javascript"
        WebResourceResponse(ct, c.contentEncoding ?: "utf-8", c.responseCode, "OK", CORS, c.inputStream)
    } catch (_: Throwable) { null }

    /** youtube.com/ytpro_cdn/npm/…  → cdn.jsdelivr.net/npm/…  (esm → esm.sh). Cihazda önbelleğe alınır. */
    private fun fetchPro(url: String): WebResourceResponse? {
        var real = url
        if (real.contains("youtube.com/ytpro_cdn/esm")) real = real.replace("youtube.com/ytpro_cdn/esm", "esm.sh")
        if (real.contains("youtube.com/ytpro_cdn/npm")) real = real.replace("youtube.com/ytpro_cdn", "cdn.jsdelivr.net")
        val mime = if (real.contains(".css")) "text/css" else "application/javascript"
        val cache = File(cacheDir, "ytpro").apply { mkdirs() }
        val f = File(cache, real.hashCode().toString() + ".js")
        try {
            val c = URL(real).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = true
            c.useCaches = false
            c.setRequestProperty("User-Agent", "YTPRO")
            c.setRequestProperty("Accept", "*/*")
            c.setRequestProperty("Cache-Control", "no-cache, no-store, must-revalidate")
            c.setRequestProperty("Pragma", "no-cache")
            c.connectTimeout = 10000; c.readTimeout = 20000
            if (c.responseCode in 200..299) {
                val bytes = c.inputStream.readBytes()
                try { f.writeBytes(bytes) } catch (_: Throwable) {}
                dlog("ytpro ok " + real.takeLast(45))
                return WebResourceResponse(mime, "utf-8", 200, "OK", CORS, ByteArrayInputStream(bytes))
            }
            dlog("ytpro HTTP " + c.responseCode + " " + real.takeLast(45))
        } catch (e: Throwable) { dlog("ytpro HATA " + e + " " + real.takeLast(45)) }
        return if (f.exists()) WebResourceResponse(mime, "utf-8", 200, "OK", CORS, f.inputStream()) else null
    }

    // ---------------------------------------------------------------- arka plan oynatma

    private fun startBgService(action: String, pos: Long) {
        val i = Intent(applicationContext, YtProService::class.java)
            .putExtra("icon", bgIcon).putExtra("title", bgTitle).putExtra("subtitle", bgSub)
            .putExtra("duration", bgDur).putExtra("currentPosition", pos).putExtra("action", action)
        try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i) } catch (_: Throwable) {}
    }
    private fun stopBg() {
        bgActive = false; bgStarted = false
        try { stopService(Intent(applicationContext, YtProService::class.java)) } catch (_: Throwable) {}
    }

    inner class Bridge {
        @JavascriptInterface fun bgStart(icon: String, title: String, sub: String, dur: Long) {
            bgIcon = icon; bgTitle = title; bgSub = sub; bgDur = dur
            bgActive = true; bgStarted = true
            startBgService("play", 0L)
        }
        @JavascriptInterface fun bgUpdate(icon: String, title: String, sub: String, dur: Long) {
            bgIcon = icon; bgTitle = title; bgSub = sub; bgDur = dur
            bgActive = true
            startBgService("pause", 0L)
        }
        @JavascriptInterface fun bgPlay(pos: Long) { bgActive = true; startBgService("play", pos) }
        @JavascriptInterface fun bgPause(pos: Long) { bgActive = false; startBgService("pause", pos) }
        @JavascriptInterface fun bgBuffer(pos: Long) { bgActive = true; startBgService("buffer", pos) }
        @JavascriptInterface fun bgStop() { stopBg() }
        @JavascriptInterface fun setBgPlay(on: Boolean) {
            getSharedPreferences("YTPRO", 0).edit().putBoolean("bgplay", on).apply()
        }
        @JavascriptInterface fun fullScreen(on: Boolean) {
            runOnUiThread {
                dlog("fullScreen(" + on + ") " + (web.url ?: "").takeLast(40))
                // Tam ekran yalnızca sistem çubuklarını etkiler; cihaz yönü sabit kalır.
                desiredFs = on
                // Hızlı art arda gelen istekleri birleştir.
                uiHandler.removeCallbacks(fsApply)
                val wait = (1500L - (android.os.SystemClock.elapsedRealtime() - lastFsAt)).coerceAtLeast(0L)
                uiHandler.postDelayed(fsApply, wait)
            }
        }
        @JavascriptInterface fun showToast(t: String) { runOnUiThread { Toast.makeText(applicationContext, t, Toast.LENGTH_SHORT).show() } }
        @JavascriptInterface fun getInfo(): String = "4.0"   // YouTube Pro betikleri kendi sürüm numarasını bekler (ÜmitTV'nin 16.x'i değil)
        @JavascriptInterface fun getAllCookies(u: String): String? = CookieManager.getInstance().getCookie(u)
        @JavascriptInterface fun isWebViewSupported(): Boolean = false   // ikili port (indirme birleştirme) bu sürümde yok
        @JavascriptInterface fun hasStoragePermission(): Boolean = true
        @JavascriptInterface fun gohome(u: String?) { runOnUiThread { finish() } }   // ÜmitTV'ye dön
        @JavascriptInterface fun oplink(u: String) {
            runOnUiThread { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {} }
        }
        @JavascriptInterface fun pipvid(orientation: String) { runOnUiThread { enterYtPip(orientation == "portrait") } }
        @JavascriptInterface fun getBrightness(): Float = try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f * 100f
        } catch (_: Throwable) { 50f }
        @JavascriptInterface fun setBrightness(v: Float) {
            runOnUiThread { val lp = window.attributes; lp.screenBrightness = (v / 100f).coerceIn(0.01f, 1f); window.attributes = lp }
        }
        @JavascriptInterface fun getVolume(): Float {
            val a = getSystemService(AUDIO_SERVICE) as AudioManager
            return a.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)   // 0..1 (orijinal YouTube Pro gibi)
        }
        @JavascriptInterface fun setVolume(v: Float) {
            val a = getSystemService(AUDIO_SERVICE) as AudioManager
            a.setStreamVolume(AudioManager.STREAM_MUSIC, (v.coerceIn(0f, 1f) * a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).toInt(), 0)
        }
        /** Dosya adı, adres, mime → İndirilenler/YTPRO */
        @JavascriptInterface fun downvid(name: String, url: String, mime: String) {
            runOnUiThread {
                try {
                    val fn = java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                    val r = DownloadManager.Request(Uri.parse(url)).setTitle(name).setDescription(name).setMimeType(mime)
                        .setAllowedOverMetered(true).setAllowedOverRoaming(true)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fn)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(r)
                    Toast.makeText(this@YouTubeActivity, "İndirme başladı", Toast.LENGTH_SHORT).show()
                } catch (e: Throwable) { Toast.makeText(this@YouTubeActivity, e.toString(), Toast.LENGTH_LONG).show() }
            }
        }
        @JavascriptInterface fun muxVideoAudio(a: String, b: String, c: String) {
            showToast("Video+ses birleştirme bu sürümde yok")
        }
        @JavascriptInterface fun requestBinaryPort(k: String) {}
        @JavascriptInterface fun getSNlM0e(k: String) {}
    }

    // ---------------------------------------------------------------- PiP

    // Ekran yönü cihaz türüne göre sabittir: telefon dikey, tablet ve TV yatay (bkz. YtOrientation.kt).
    // YouTube tam ekran/Shorts istekleri cihaz yönünü değiştiremez; böylece
    // WebView resize + YouTube fullscreen olaylarının birbirini tetiklediği döngü önlenir.
    private var ytFullscreen = false
    private var desiredFs = false
    private var lastFsAt = 0L
    private val fsApply = Runnable {
        if (desiredFs != ytFullscreen) {
            ytFullscreen = desiredFs
            lastFsAt = android.os.SystemClock.elapsedRealtime()
            // Yalnızca sistem çubuklarını gizle/göster; ekran yönünü sabit tut.
            hideSystemUi(ytFullscreen)
        }
    }
    private fun applyYtOrientation() {
        // PiP/bölünmüş ekranda smallestScreenWidthDp pencereyi ölçer; yön kararını değiştirmesin.
        if (Build.VERSION.SDK_INT >= 24 && (isInPictureInPictureMode || isInMultiWindowMode)) return
        @Suppress("DEPRECATION")
        val mode = windowManager.defaultDisplay.mode   // physicalWidth/Height dönüşten bağımsızdır
        requestedOrientation = when (ytOrientationFor(
            tvMode || DecoderTweaks.isTv(this),
            resources.configuration.smallestScreenWidthDp,
            mode.physicalWidth > mode.physicalHeight
        )) {
            YtOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            YtOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            YtOrientation.SENSOR_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        applyYtOrientation()
        if (!::web.isInitialized) return
        val fix = Runnable {
            web.requestLayout()
            root.requestLayout()
            web.evaluateJavascript("window.dispatchEvent(new Event('resize'));", null)
        }
        web.post(fix)
        web.postDelayed(fix, 250)
        web.postDelayed(fix, 700)
    }

    private fun onWatchPage(): Boolean {
        val u = web.url ?: return false
        return u.contains("watch") || u.contains("shorts")
    }

    private fun enterYtPip(portrait: Boolean) {
        if (Build.VERSION.SDK_INT < 26) { Toast.makeText(this, "PiP bu Android sürümünde yok", Toast.LENGTH_SHORT).show(); return }
        try {
            val r = if (portrait) Rational(9, 16) else Rational(16, 9)
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(r).build())
        } catch (_: Throwable) {}
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (tvMode || Build.VERSION.SDK_INT < 26 || isFinishing) return
        // YouTube Pro: izleme/shorts sayfasındayken ve oynatma açıkken ana ekrana çıkınca PiP
        if (customView == null && onWatchPage() && bgActive) {
            enterYtPip(false)
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        web.evaluateJavascript(if (isInPictureInPictureMode) "PIPlayer();" else "removePIP();", null)
    }

    override fun onResume() {
        super.onResume()
        // 16.5: MainActivity daha önce pauseTimers() çağırmış olabilir (süreç geneli) → YouTube sayfası donmasın
        try { web.onResume(); web.resumeTimers() } catch (_: Throwable) {}
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    // ---------------------------------------------------------------- kumanda kısayolları
    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean {
        if (e.action == android.view.KeyEvent.ACTION_DOWN && customView == null) {
            when (e.keyCode) {
                // MENÜ / KIRMIZI / BİLGİ tuşu → doğrudan ÜmitTV'ye dön
                android.view.KeyEvent.KEYCODE_MENU, android.view.KeyEvent.KEYCODE_PROG_RED,
                android.view.KeyEvent.KEYCODE_INFO, android.view.KeyEvent.KEYCODE_BOOKMARK -> { finish(); return true }
                // Düğmeye odaklıyken AŞAĞI/YUKARI → sayfaya geri odaklan
                android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_DPAD_UP,
                android.view.KeyEvent.KEYCODE_DPAD_RIGHT ->
                    if (backBtn.isFocused) { backBtn.clearFocus(); web.requestFocus(); return true }
                else -> {}
            }
        }
        return super.dispatchKeyEvent(e)
    }

    // ---------------------------------------------------------------- tam ekran / geri

    private fun leaveCustomView() {
        val v = customView ?: return
        root.removeView(v)
        customView = null
        try { customCb?.onCustomViewHidden() } catch (_: Throwable) {}
        customCb = null
        web.visibility = View.VISIBLE
        backBtn.visibility = View.VISIBLE
        web.requestFocus()
        hideSystemUi(false)
        applyYtOrientation()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemUi(hide: Boolean) {
        window.decorView.systemUiVisibility = if (hide)
            (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        else View.SYSTEM_UI_FLAG_VISIBLE
    }

    private var lastBack = 0L

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val now = System.currentTimeMillis()
        when {
            customView != null -> leaveCustomView()
            // 1,5 sn içinde 2. kez geri → her durumda ÜmitTV'ye dön
            now - lastBack < 1500 -> finish()
            web.canGoBack() && !atYoutubeHome() -> {
                lastBack = now
                web.goBack()
                Toast.makeText(this, "ÜmitTV'ye dönmek için tekrar GERİ", Toast.LENGTH_SHORT).show()
            }
            else -> finish()
        }
    }

    /** Ana sayfadaysa geri tuşu YouTube'dan çıkıp ÜmitTV'ye döner. */
    private fun atYoutubeHome(): Boolean {
        val u = web.url ?: return true
        val p = Uri.parse(u).path ?: "/"
        return p == "/" || p == "/tv" || p == "/tv/" || p.isEmpty()
    }

    override fun finish() {
        super.finish()
        if (!isChangingConfigurations) {
            try {
                startActivity(Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            } catch (_: Throwable) {}
        }
    }

    override fun onDestroy() {
        alive = false
        uiHandler.removeCallbacksAndMessages(null)
        try { logEx.shutdown() } catch (_: Throwable) {}
        stopBg()
        try { receiver?.let { unregisterReceiver(it) } } catch (_: Throwable) {}
        try { (web.parent as? ViewGroup)?.removeView(web); web.destroy() } catch (_: Throwable) {}
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TV = "tv"
        /** YouTube ekranı açık mı? MainActivity.onStop bunu görürse WebView zamanlayıcılarını durdurmaz (süreç geneli etki). */
        @Volatile @JvmStatic var alive = false
        private const val TV_UA = "Mozilla/5.0 (SMART-TV; LINUX; Tizen 6.0) AppleWebKit/537.36 (KHTML, like Gecko) 76.0.3809.146/6.0 TV Safari/537.36"
        private val SIGNIN = listOf("accounts.google.com", "myaccount.google.com", "accounts.youtube.com",
            "google.com/signin", "google.com/oauth", "googleapis.com/oauth", "/signin", "SetSID")
        private val CORS = mapOf(
            "Access-Control-Allow-Origin" to "*", "Access-Control-Allow-Methods" to "GET, POST, OPTIONS",
            "Access-Control-Allow-Headers" to "*", "Cross-Origin-Resource-Policy" to "cross-origin")
        /** Reklam engelleyici: oynatıcı yanıtlarından reklam alanlarını siler, kalan reklamı atlar/gizler. */
        private const val ADBLOCK_JS = "(function(){try{if(window.__umAd)return;window.__umAd=1;" +
            "var st=document.createElement('style');st.textContent='ytm-promoted-sparkles-web-renderer,ytm-promoted-video-renderer,ytm-companion-ad-renderer,ytm-ad-slot-renderer,ytm-in-feed-ad-layout-renderer,ytm-rich-item-renderer:has(ytm-ad-slot-renderer),ytm-rich-item-renderer:has(ytm-promoted-sparkles-web-renderer),ytm-statement-banner-renderer,ytm-companion-slot,.ad-container,.video-ads,.ytp-ad-module,.ytp-ad-overlay-container,#player-ads{display:none!important}';" +
            "(document.head||document.documentElement).appendChild(st);var mu=false;" +
            "setInterval(function(){try{var d=document,p=d.querySelector('.html5-video-player'),vd=d.querySelector('video');" +
            "if(p&&p.classList.contains('ad-showing')&&vd){if(!mu){mu=true;vd.dataset.umm=vd.muted?'1':'0'}vd.muted=true;" +
            "var b=d.querySelector('.ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button__text');if(b)b.click();" +
            "if(isFinite(vd.duration)&&vd.duration>0)vd.currentTime=vd.duration;}" +
            "else if(mu&&vd){mu=false;if(vd.dataset.umm==='0')vd.muted=false}}catch(e){}},300);}catch(e){}})();"
        /** Sayfa içi "ÜmitTV" düğmesi (yerel düğme görünmezse yedek): Android.gohome() → ÜmitTV'ye döner. */
        private const val BACKBTN_JS = "(function(){try{if(window.__umBk)return;window.__umBk=1;function mk(){try{if(!window.Android||!document.body)return;" +
            "var b=document.getElementById('umit-back');var fs=!!(document.fullscreenElement||document.webkitFullscreenElement);" +
            "if(b){b.style.display=fs?'none':'flex';return}" +
            "b=document.createElement('div');b.id='umit-back';b.setAttribute('role','button');b.tabIndex=0;" +
            "b.style.cssText='position:fixed;left:12px;bottom:78px;z-index:2147483647;display:flex;align-items:center;gap:8px;background:#1a1a1a;color:#fff;border:2px solid #FF7A00;border-radius:24px;padding:9px 16px;font:700 14px sans-serif;box-shadow:0 2px 10px rgba(0,0,0,.6)';" +
            "b.innerHTML='<svg width=\\'20\\' height=\\'20\\' viewBox=\\'0 0 24 24\\' fill=\\'#fff\\'><path d=\\'M20,3H10L7.5,5.5V8H9.5V5H20V16H11V18H20A2,2 0 0,0 22,16V5A2,2 0 0,0 20,3ZM2,13.5L7,9V12H14V15H7V18Z\\'/></svg><span>ÜmitTV</span>';" +
            "b.onclick=function(e){e.preventDefault();e.stopPropagation();try{Android.gohome('')}catch(x){}};" +
            "document.body.appendChild(b)}catch(e){}}setInterval(mk,700);}catch(e){}})();"
        /** Ana sayfada gerçek video/shorts bağlantısı sayısı; 0 = hâlâ iskelet (gri kutular). */
        private const val CHECK_JS = "(function(){try{if(document.querySelector('ytm-feed-nudge-renderer'))return 1;var n=0,l=document.links;for(var i=0;i<l.length;i++){var h=l[i].getAttribute('href')||'';" +
            "if(h.indexOf('/watch')>-1||h.indexOf('/shorts/')>-1)n++}return n}catch(e){return -1}})()"
        private const val TT = "if (window.trustedTypes && window.trustedTypes.createPolicy && !window.trustedTypes.defaultPolicy) {" +
            "window.trustedTypes.createPolicy('default', {createHTML: (string) => string,createScriptURL: string => string, createScript: string => string, });}"
        /** YT PRO ayar ekranı: Türkçe çeviri, Instagram→Telegram (@umitmod), imza "By ÜmitMod", disclaimer silinir. */
        private const val TR_JS = """(function(){try{if(window.__umTr)return;window.__umTr=1;
var D={'YT PRO Settings':'YT PRO Ayarları','Liked Videos':'Beğenilen Videolar','Check for Updates':'Güncellemeleri Denetle','Autoskip Sponsors':'Sponsorları Otomatik Atla','Gesture Controls':'Hareket Kontrolleri','Miniplayer Gesture':'Mini Oynatıcı Hareketi','Force Zoom':'Zorla Yakınlaştır','Background Play':'Arka Planda Oynat','Please follow Habitius on Instagram':'Telegram\'da bize katılın','For daily habit,lifestyle and health tips':'İletişim: @umitmod','Made with':'','by Prateek Chaubey':'By ÜmitMod','Prateek Chaubey':'By ÜmitMod','Enter Youtube URL':'YouTube bağlantısını girin','Picture in Picture':'Pencere İçinde Pencere','Picture-in-Picture':'Pencere İçinde Pencere','Block Ads':'Reklamları Engelle','Ad Block':'Reklam Engelleyici','Download':'İndir','Downloads':'İndirilenler','Close':'Kapat','Cancel':'İptal','Save':'Kaydet','Update':'Güncelle','Dark Mode':'Karanlık Mod','Theme':'Tema','Language':'Dil','Quality':'Kalite','Speed':'Hız','Autoplay':'Otomatik Oynat','Loop':'Döngü','Volume':'Ses','Brightness':'Parlaklık'};
var DISC=/disclaimer|not affiliated|unofficial|trademark|educational|javascript injection|source code|github\.com|prateek|YTPRO|responsib/i;
function tg(el){var pill=el;while(pill.parentElement&&pill.parentElement.textContent.trim()===pill.textContent.trim())pill=pill.parentElement;
if(pill.dataset.umtg)return;pill.dataset.umtg='1';pill.style.background='linear-gradient(90deg,#1b6fa8,#229ED9)';pill.style.borderColor='#229ED9';
var im=pill.querySelectorAll('img,svg');for(var i=0;i<im.length;i++){var sp=document.createElement('span');sp.innerHTML='<svg width="46" height="46" viewBox="0 0 24 24"><circle cx="12" cy="12" r="12" fill="#fff"/><path fill="#229ED9" d="M16.906 7.224c.1-.002.321.023.465.14a.506.506 0 0 1 .171.325c.016.093.036.306.02.472-.18 1.898-.962 6.502-1.36 8.627-.168.9-.499 1.201-.82 1.23-.696.065-1.225-.46-1.9-.902-1.056-.693-1.653-1.124-2.678-1.8-1.185-.78-.417-1.21.258-1.91.177-.184 3.247-2.977 3.307-3.23.007-.032.014-.15-.056-.212s-.174-.041-.249-.024c-.106.024-1.793 1.14-5.061 3.345-.48.33-.913.49-1.302.48-.428-.008-1.252-.241-1.865-.44-.752-.245-1.349-.374-1.297-.789.027-.216.325-.437.893-.663 3.498-1.524 5.83-2.529 6.998-3.014 3.332-1.386 4.025-1.627 4.476-1.635z"/></svg>';sp.style.cssText='display:flex;margin:0 12px;flex:none';im[i].replaceWith(sp)}}
function pass(){try{
var w=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT),n,list=[];while(n=w.nextNode())list.push(n);
for(var i=0;i<list.length;i++){n=list[i];var t=n.nodeValue.trim();if(!t)continue;
if(D.hasOwnProperty(t)){var pe=n.parentElement;n.nodeValue=D[t];
if(t==='For daily habit,lifestyle and health tips'&&pe)tg(pe);
if(/Prateek/.test(t)&&pe){var a=pe.closest('a');if(a)a.removeAttribute('href')}}
else if(DISC.test(t)&&t.length<900){var e=n.parentElement;if(!e||e.closest('[data-umtg]'))continue;
var BAD=/Developer Mode|Report Bugs|Become a Sponsor|Ayarları|ÜmitMod|Telegram|Background Play|Arka Planda/;
if(BAD.test(e.textContent)||e.querySelector('input,button,[role=switch]'))continue;
while(e.parentElement&&e.parentElement!==document.body&&!BAD.test(e.parentElement.textContent)&&!e.parentElement.querySelector('input,button,[role=switch]'))e=e.parentElement;
e.remove()}}
var ins=document.querySelectorAll('input[placeholder]');for(var j=0;j<ins.length;j++){var ph=ins[j].getAttribute('placeholder');if(D[ph])ins[j].setAttribute('placeholder',D[ph])}
}catch(e){}}
document.addEventListener('click',function(ev){var p=ev.target&&ev.target.closest&&ev.target.closest('[data-umtg]');if(!p)return;
ev.preventDefault();ev.stopPropagation();ev.stopImmediatePropagation();
try{Android.oplink('https://t.me/umitmod')}catch(x){window.open('https://t.me/umitmod','_blank')}},true);
setInterval(pass,400);pass();}catch(e){}})();"""
        private fun inj(src: String, module: Boolean = false) =
            "(function () { var script = document.createElement('script');" + (if (module) "script.type='module';" else "") +
                "script.src='https://youtube.com/ytpro_cdn/npm/$src'; document.body.appendChild(script);  })();"
        private val PRO_JS = TT + inj("ytpro@latest") + inj("ytpro@latest/bgplay.js") + inj("ytpro@latest/innertube.js", true)
    }
}
