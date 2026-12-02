package com.umitm0d.tvizle

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.net.HttpURLConnection
import java.net.URL

/**
 * Uygulamanın içine gömülü YouTube ekranı (ayrı YouTube Pro APK'sı gerekmez).
 *  - TV / kumandalı cihaz: youtube.com/tv (leanback arayüzü, D-pad ile tam uyumlu)
 *  - Telefon / tablet: m.youtube.com + YouTube Pro (ytpro) betikleri (arka planda oynatma vb.)
 * Geri tuşu: tam ekran videoyu kapatır → sayfada geri gider → uygulamaya döner.
 */
class YouTubeActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null
    private var tvMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        tvMode = intent.getBooleanExtra(EXTRA_TV, false)
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        web = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            isFocusable = true
            isFocusableInTouchMode = true
        }
        root.addView(web, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.javaScriptCanOpenWindowsAutomatically = false
        s.setSupportMultipleWindows(false)
        if (tvMode) {
            s.userAgentString = TV_UA
            s.useWideViewPort = true
            s.loadWithOverviewMode = true
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, cb: CustomViewCallback) {
                if (customView != null) { cb.onCustomViewHidden(); return }
                customView = view; customCb = cb
                root.addView(view, FrameLayout.LayoutParams(-1, -1))
                web.visibility = View.GONE
                hideSystemUi(true)
            }
            override fun onHideCustomView() { leaveCustomView() }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                val h = req.url.host ?: return true
                return !isAllowedHost(h)   // YouTube/Google dışına gitme
            }
            override fun shouldInterceptRequest(v: WebView, req: WebResourceRequest): WebResourceResponse? {
                val u = req.url
                val h = u.host ?: return null
                val p = u.path ?: return null
                // youtube.com/ytpro_cdn/<yol>  →  cdn.jsdelivr.net/<yol>  (YouTube Pro betikleri)
                if (!tvMode && h.endsWith("youtube.com") && p.startsWith("/ytpro_cdn/")) {
                    return fetchJsdelivr(u)
                }
                return null
            }
            override fun onPageFinished(v: WebView, url: String?) {
                if (tvMode) return
                val h = Uri.parse(url ?: "").host ?: return
                if (h.endsWith("youtube.com") && !(url ?: "").contains("accounts.")) v.evaluateJavascript(PRO_JS, null)
            }
            override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) {}
        }
        web.loadUrl(if (tvMode) "https://www.youtube.com/tv" else "https://m.youtube.com/")
        web.requestFocus()
    }

    private fun isAllowedHost(h: String): Boolean =
        h.endsWith("youtube.com") || h.endsWith("google.com") || h.endsWith("googleusercontent.com") ||
            h.endsWith("gstatic.com") || h.endsWith("youtu.be") || h.endsWith("ytimg.com") ||
            h.endsWith("googlevideo.com") || h.endsWith("accounts.google.com")

    private fun fetchJsdelivr(u: Uri): WebResourceResponse? {
        return try {
            val rest = u.encodedPath!!.removePrefix("/ytpro_cdn")
            val c = URL("https://cdn.jsdelivr.net$rest" + (u.encodedQuery?.let { "?$it" } ?: "")).openConnection() as HttpURLConnection
            c.connectTimeout = 10000; c.readTimeout = 15000
            val code = c.responseCode
            if (code !in 200..299) return null
            val mime = when {
                rest.endsWith(".css") -> "text/css"
                rest.endsWith(".json") -> "application/json"
                else -> "application/javascript"
            }
            WebResourceResponse(mime, "utf-8", code, "OK", mapOf("Access-Control-Allow-Origin" to "*"), c.inputStream)
        } catch (_: Throwable) { null }
    }

    private fun leaveCustomView() {
        val v = customView ?: return
        root.removeView(v)
        customView = null
        try { customCb?.onCustomViewHidden() } catch (_: Throwable) {}
        customCb = null
        web.visibility = View.VISIBLE
        web.requestFocus()
        hideSystemUi(false)
    }

    @Suppress("DEPRECATION")
    private fun hideSystemUi(hide: Boolean) {
        window.decorView.systemUiVisibility = if (hide)
            (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        else View.SYSTEM_UI_FLAG_VISIBLE
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Kullanıcı YouTube'dan geri çıktığında YouTube geçmişinde gezinmek yerine
        // doğrudan ÜmitTV ekranına dön. Tam ekrandaki videoda ilk geri tam ekranı kapatır.
        if (customView != null) {
            leaveCustomView()
            return
        }
        finish()
    }

    override fun onDestroy() {
        try { (web.parent as? ViewGroup)?.removeView(web); web.destroy() } catch (_: Throwable) {}
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TV = "tv"
        private const val TV_UA = "Mozilla/5.0 (SMART-TV; LINUX; Tizen 6.0) AppleWebKit/537.36 (KHTML, like Gecko) 76.0.3809.146/6.0 TV Safari/537.36"
        private fun inj(src: String, module: Boolean = false) =
            "var s=document.createElement('script');" + (if (module) "s.type='module';" else "") +
                "s.src='https://youtube.com/ytpro_cdn/npm/$src';document.body.appendChild(s);"
        private val PRO_JS = "(function(){if(window.__ytproInj)return;window.__ytproInj=1;try{" +
            "(function(){" + inj("ytpro@latest") + "})();" +
            "(function(){" + inj("ytpro@latest/bgplay.js") + "})();" +
            "(function(){" + inj("ytpro@latest/innertube.js", true) + "})();" +
            "}catch(e){}})();"
    }
}
