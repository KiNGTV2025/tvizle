package com.umitm0d.tvizle

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.util.Locale

/**
 * Android Auto bölünmüş ekranında ÜmitTV yayınının yanında görünen yerleşik navigasyon paneli.
 * Sayfa: assets/car_nav.html (MapLibre + OpenFreeMap harita, Valhalla rota, Photon arama).
 * Konum telefonun GPS'inden gelir; Türkçe sesli yönlendirme TextToSpeech ile verilir.
 */
@SuppressLint("SetJavaScriptEnabled")
class CarNavView(ctx: Context) : WebView(ctx) {
    companion object {
        private const val TAG = "UmitCar"
        private const val PAGE = "file:///android_asset/car_nav.html"
    }

    private val app: Context = ctx.applicationContext
    private val h = Handler(Looper.getMainLooper())
    private var ready = false
    private val queue = ArrayList<String>()
    private var locOn = false
    private var locMgr: LocationManager? = null
    private var tts: TextToSpeech? = null
    private var ttsInit = false
    private var ttsOk = false
    private val say = ArrayList<String>()
    private var focusReq: AudioFocusRequest? = null

    init {
        setup()
        addJavascriptInterface(Bridge(), "UmitNavNative")
        loadUrl(PAGE)
    }

    @Suppress("DEPRECATION")
    private fun setup() {
        setBackgroundColor(Color.parseColor("#0B0F14"))
        val s = settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = true
        // file:// sayfasından https harita/rota/arama isteklerine izin (CORS'a takılmasın)
        s.allowFileAccessFromFileURLs = true
        s.allowUniversalAccessFromFileURLs = true
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.mediaPlaybackRequiresUserGesture = false
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                ready = true
                for (js in queue) evaluateJavascript(js, null)
                queue.clear()
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage?): Boolean {
                if (m != null) Log.i(TAG, "nav js: ${m.message()} (${m.lineNumber()})")
                return true
            }
        }
    }

    private fun runJs(js: String) {
        if (ready) evaluateJavascript(js, null) else queue.add(js)
    }

    // ───── Dışarıdan çağrılar (CarMainActivity) ─────

    private var splitOn = false
    private var surfaceOn = true
    private var routeOn = false

    /** Bölünmüş mod açık/kapalı (sağdaki panel görünür mü). */
    fun setSplit(on: Boolean) { splitOn = on; refresh() }

    /** Araç yüzeyi (ÜmitTV) ön planda mı; başka uygulama öne geçince konum/ses durur (iki uygulama aynı anda konuşmasın). */
    fun setSurface(on: Boolean) { surfaceOn = on; refresh() }

    /** Konum akışı: yüzey açıkken ve (panel görünür ya da aktif rota varken) çalışır; aksi halde durur (pil/GPS). */
    private fun refresh() {
        if (surfaceOn && (splitOn || routeOn)) startLoc() else stopLoc()
        runJs("window.umitNav&&umitNav.setActive(${if (splitOn && surfaceOn) "true" else "false"})")
    }

    fun goTo(lat: Double, lng: Double, name: String) {
        runJs("window.umitNav&&umitNav.goTo($lat,$lng,${JSONObject.quote(name)})")
    }

    fun searchGo(q: String) {
        runJs("window.umitNav&&umitNav.searchGo(${JSONObject.quote(q)})")
    }

    fun release() {
        stopListen()
        stopLoc()
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
        runCatching { removeJavascriptInterface("UmitNavNative") }
        runCatching { stopLoading() }
        runCatching { destroy() }
    }

    override fun onSizeChanged(w: Int, hh: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, hh, ow, oh)
        if (ready) evaluateJavascript("window.umitNav&&umitNav.resize()", null)
    }

    // ───── Konum ─────

    private val locListener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            val brg = if (l.hasBearing()) l.bearing else -1f
            val spd = if (l.hasSpeed()) l.speed else 0f
            val acc = if (l.hasAccuracy()) l.accuracy else 0f
            runJs("window.umitNav&&umitNav.loc(${l.latitude},${l.longitude},$acc,$spd,$brg)")
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    @SuppressLint("MissingPermission")
    private fun startLoc() {
        if (locOn) return
        if (app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "nav: konum izni yok")
            return
        }
        try {
            val m = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            locMgr = m
            m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locListener, Looper.getMainLooper())
            // GPS ilk kareyi verene kadar son bilinen konumla başla
            val last = m.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: m.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (last != null) locListener.onLocationChanged(last)
            locOn = true
        } catch (t: Throwable) {
            Log.e(TAG, "nav: konum başlatılamadı", t)
        }
    }

    private fun stopLoc() {
        if (!locOn) return
        locOn = false
        runCatching { locMgr?.removeUpdates(locListener) }
    }

    // ───── Sesli yönlendirme (Türkçe TTS, navigasyon ses akışı) ─────

    private fun navAttrs(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private fun initTts() {
        if (ttsInit) return
        ttsInit = true
        tts = TextToSpeech(app) { status ->
            h.post {
                val t = tts
                if (status != TextToSpeech.SUCCESS || t == null) return@post
                val r = t.setLanguage(Locale("tr", "TR"))
                ttsOk = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
                if (!ttsOk) { Log.w(TAG, "nav: Türkçe TTS yok"); return@post }
                t.setAudioAttributes(navAttrs())
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { h.post { releaseAudioDuck() } }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) { h.post { releaseAudioDuck() } }
                })
                val q = ArrayList(say); say.clear()
                q.lastOrNull()?.let { speakNow(it) }
            }
        }
    }

    private fun speakNow(text: String) {
        val t = tts
        if (t == null || !ttsOk) {
            say.add(text)
            if (say.size > 3) say.removeAt(0)
            initTts()
            return
        }
        requestAudioDuck()
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "umitnav")
    }

    private fun requestAudioDuck() {
        runCatching {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (Build.VERSION.SDK_INT >= 26) {
                val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(navAttrs())
                    .build()
                focusReq = r
                am.requestAudioFocus(r)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            }
        }
    }

    private fun releaseAudioDuck() {
        runCatching {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (Build.VERSION.SDK_INT >= 26) {
                focusReq?.let { am.abandonAudioFocusRequest(it) }
                focusReq = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
    }

    // ───── Sesli komut (telefonun SpeechRecognizer'ı, Türkçe) ─────

    private var rec: SpeechRecognizer? = null

    private fun jsErr(code: String) = runJs("window.umitNav&&umitNav.voiceErr(${JSONObject.quote(code)})")

    private fun startListen() {
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "nav: mikrofon izni yok"); jsErr("perm"); return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(app)) { jsErr("na"); return }
        stopListen()
        requestAudioDuck()   // TV sesi kısılsın ki komut daha iyi duyulsun
        try {
            val r = SpeechRecognizer.createSpeechRecognizer(app)
            rec = r
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(t: Int, b: Bundle?) {}
                override fun onPartialResults(b: Bundle?) {
                    val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                    runJs("window.umitNav&&umitNav.heard(${JSONObject.quote(t)})")
                }
                override fun onResults(b: Bundle?) {
                    val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    Log.i(TAG, "nav: ses sonucu: $t")
                    cleanupRec()
                    if (t.isBlank()) jsErr("nomatch") else runJs("window.umitNav&&umitNav.voice(${JSONObject.quote(t)})")
                }
                override fun onError(e: Int) {
                    Log.w(TAG, "nav: ses tanıma hatası $e")
                    cleanupRec()
                    jsErr(when (e) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "nomatch"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "timeout"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "net"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "perm"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "busy"
                        else -> "err"
                    })
                }
            })
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
            }
            r.startListening(i)
        } catch (t: Throwable) {
            Log.e(TAG, "nav: ses tanıma başlatılamadı", t)
            cleanupRec(); jsErr("err")
        }
    }

    private fun cleanupRec() {
        runCatching { rec?.destroy() }
        rec = null
        releaseAudioDuck()
    }

    private fun stopListen() {
        if (rec != null) cleanupRec()
    }

    // ───── JS köprüsü ─────

    private inner class Bridge {
        @JavascriptInterface
        fun speak(text: String?) {
            val t = text?.trim().orEmpty()
            if (t.isNotEmpty()) h.post { speakNow(t) }
        }

        /** Aktif rota var/yok: rota varken panel gizli olsa da konum + sesli yönlendirme sürer. */
        @JavascriptInterface
        fun route(on: Boolean) {
            h.post { routeOn = on; refresh() }
        }

        @JavascriptInterface
        fun listen() { h.post { startListen() } }

        @JavascriptInterface
        fun stopListen() { h.post { this@CarNavView.stopListen() } }

        @JavascriptInterface
        fun log(s: String?) {
            Log.i(TAG, "nav: $s")
        }
    }
}
