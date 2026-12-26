package com.umitm0d.tvizle

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Build
import android.view.PixelCopy
import android.widget.ImageView
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

   
                                                                                         
  
          
                                                                                                                   
                                                                                   
                                                                                                          
                                                                                                 
                                                                                       
                                                                                                                       
   
class NativeVideo(
    private val act: Activity,
    private val root: FrameLayout,
    private val web: WebView,
    private val toJs: (String) -> Unit
) {
    companion object {
                                                                                                                                
        private val instances = java.util.Collections.newSetFromMap(java.util.WeakHashMap<NativeVideo, Boolean>())
        fun refreshAllVolumes() {
            val list = synchronized(instances) { instances.toList() }
            for (n in list) n.handler.post { runCatching { n.player?.let { n.applyVolume(it) } } }
        }
        private const val UA = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
        private const val TICK_MS = 250L
        private const val QUIET_STALL_MS = 4000L                                                                        
        private const val MAX_SILENT_RETRIES = 6                                                                         
        private const val MAX_RESOLVE_TRIES = 3                                                                           
        private const val MAX_MID_RESOLVES = 3                                                    
        private const val VAVOO_REFRESH_MS = 3 * 60 * 1000L                                                                     
    }

    private val handler = Handler(Looper.getMainLooper())
    private val statusTickMs = if (DevicePerformance.isLowEnd(act)) 750L else TICK_MS

                                                                                                                 
                                                                                                                             
                                                                                                                               
                                                                                                                                 
    @Volatile private var uiBusyUntil = 0L
    private var lastPeriodicPushAt = 0L

                                                                                         
    fun noteUserActivity(holdMs: Long = 900L) {
        uiBusyUntil = android.os.SystemClock.uptimeMillis() + holdMs
    }

    private fun uiBusy(): Boolean = android.os.SystemClock.uptimeMillis() < uiBusyUntil

    private fun livePlaying(): Boolean {
        val p = player ?: return false
        return p.playbackState == Player.STATE_READY && p.playWhenReady &&
            (p.isCurrentMediaItemLive || p.duration == C.TIME_UNSET)
    }

                                                                                                               
    private fun pushStatePeriodic() {
        val now = android.os.SystemClock.uptimeMillis()
        // Player.Listener reports state transitions immediately. Periodic snapshots
        // are deliberately slower to avoid redundant WebView JS work during playback.
        val minGap = when {
            now < uiBusyUntil -> 2500L
            livePlaying() -> 1800L
            else -> 1000L
        }
        if (minGap > 0L && now - lastPeriodicPushAt < minGap) return
        lastPeriodicPushAt = now
        pushState()
    }
    private var player: ExoPlayer? = null
    private val holder = FrameLayout(act)
    private var surface = SurfaceView(act)
                                                                                                                           
    private val freezeImg = ImageView(act).apply { scaleType = ImageView.ScaleType.FIT_XY; visibility = View.GONE }
                                                                                                                                   
                                                                                                               
    private val shield = View(act).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE }
    private var anyFrameEver = false
    private fun updateShield() {
        shield.visibility = if (!anyFrameEver && !firstFrame && !freezeHold && loaded) View.VISIBLE else View.GONE
    }
                                                                                                                                   
    private var tex: TextureView? = null
                                                                                                            
                                                                                                       
    private fun prefersTextureView(): Boolean {
        val id = listOf(Build.MANUFACTURER, Build.BRAND, Build.MODEL, Build.DEVICE, Build.PRODUCT)
            .joinToString(" ").lowercase(java.util.Locale.ROOT)
                                                                           
                                                                                   
                                                                                           
        return id.contains("xiaomi") || id.contains("mibox") || id.contains("mi box") ||
            id.contains("mdz-22") || id.contains("once") || id.contains("sabrina") ||
            id.contains("mondrian") || id.contains("google tv")
    }
    private var useTex = false
                                                                                       
                                                                  
    private fun tex4kAllowed(): Boolean = runCatching {
        "on".equals(act.getSharedPreferences("umittv", android.content.Context.MODE_PRIVATE).getString("tex4k", "off"), ignoreCase = true)
    }.getOrDefault(true)
    private var droppedAt4k = 0
    private var capped4k = false
    private val vview: View get() = if (useTex) (tex ?: surface) else surface

    private fun prepareTextureView(): TextureView {
        val t = tex ?: TextureView(act).also {
            tex = it
            holder.addView(it, holder.indexOfChild(freezeImg).coerceAtLeast(0), FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        }
        useTex = true
        t.visibility = View.VISIBLE
        surface.visibility = View.GONE
        return t
    }
    private fun setTexture(on: Boolean) {
        if (on == useTex) return
        val p = player ?: return
        useTex = on
        if (on) {
            val t = prepareTextureView()
            p.setVideoTextureView(t)
        } else {
            tex?.visibility = View.GONE
            surface.visibility = View.VISIBLE
            p.setVideoSurfaceView(surface)
        }
        applyFit()
        applyFx()
    }

                                                                                                                               
                                                       
    private var fxC = 1f
    private var fxS = 1f
    private var fxOn = false
    fun fx(c: Float, s: Float) {
        fxC = c.coerceIn(0.4f, 1.6f); fxS = s.coerceIn(0f, 2f)
        fxOn = Math.abs(fxC - 1f) > 0.01f || Math.abs(fxS - 1f) > 0.01f
        val p = player ?: return
        if (fxOn) setTexture(true)
        else if (!forceTex && p.videoSize.height < 2000) setTexture(false)
        applyFx()
    }
    private fun applyFx() {
        val t = tex ?: return
        if (!useTex || !fxOn) { t.setLayerType(View.LAYER_TYPE_NONE, null); return }
        val cm = ColorMatrix().apply { setSaturation(fxS) }
        val k = 128f * (1f - fxC)
        cm.postConcat(ColorMatrix(floatArrayOf(fxC, 0f, 0f, 0f, k, 0f, fxC, 0f, 0f, k, 0f, 0f, fxC, 0f, k, 0f, 0f, 0f, 1f, 0f)))
        t.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = ColorMatrixColorFilter(cm) })
    }

    private var forceTex = (act is CarMainActivity) || prefersTextureView()                                                                                       
    private var frameFix = 0                                                                                                     
    private var loaded = false                                                                             
    private var everReady = false
    private var retries = 0
                                                                                           
    private val adaptiveEngine = AdaptivePlaybackEngine()
    private var lastAdaptiveReportAt = 0L
    @Volatile private var curUrl = ""
                                                                                   
    fun recSource(): Array<String> = arrayOf(curUrl, lastUa, lastRef, vavooSrc)
    val isPlayingForPip: Boolean get() = loaded && (player?.isPlaying == true || player?.playWhenReady == true)
                                                                          
                                                                                      
    val hasMediaForPip: Boolean get() = loaded && player != null && player?.playbackState != Player.STATE_IDLE
    fun pipAspectRatio(): android.util.Rational {
        val w = videoRatio.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
        val clamped = w.coerceIn(0.5f, 2.39f)
        return android.util.Rational((clamped * 1000).toInt().coerceAtLeast(500), 1000)
    }

                                                                        
                                                                                         
                                                                                     
       
    private var pipOn = false
    private var pageColor = Color.BLACK
                                                                                                    
    var hostPaused = false
    fun setPipMode(enabled: Boolean) {
        pipOn = enabled
        if (enabled) {
            rectPend?.let { handler.removeCallbacks(it); rectPend = null }
            root.setBackgroundColor(Color.BLACK)                                        
            holder.visibility = if (loaded) View.VISIBLE else View.INVISIBLE
                                                                                                                   
            holder.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER)
            holder.post {
                if (loaded) {
                    holder.visibility = View.VISIBLE
                    vview.layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER)
                    holder.requestLayout()
                    vview.requestLayout()
                    holder.invalidate()
                    ensureVideoOutput(500L)                                                                        
                }
            }
        } else {
                                                                                                               
            (holder.parent as? ViewGroup)?.let { par ->
                if (par.indexOfChild(holder) != 0) {
                    val lp = holder.layoutParams
                    par.removeView(holder)
                    par.addView(holder, 0, lp)
                }
            }
            root.setBackgroundColor(pageColor)
                                                                                                                           
            handler.postDelayed({
                val r = lastRect
                if (!pipOn && r != null) rect(r[0], r[1], r[2], r[3], r[4], r[5], showWanted, fitMode)
                if (!pipOn) ensureVideoOutput(500L)                                                
            }, 200)
        }
    }
    private var fitMode = "contain"
    private var altTried = false
    @Volatile private var lastUa = ""; @Volatile private var lastRef = ""; private var lastKind = ""
    @Volatile private var lastCsMeta: com.umitm0d.tvizle.cs.CsEngine.LinkMeta? = null
    private var videoRatio = 0f
    private var dropped = 0
    private var volume = 1f
    private var muted = false
    private var rate = 1f
    private var showWanted = false
    private var resumeOnStart = false
                                                                                  
                                                                                      
    @Volatile private var pendingResumeSeekMs: Long = C.TIME_UNSET

                                                                                             
    private var resolveGen = 0                                                                         
    @Volatile private var vavooSrc = ""                                                                    
    private var vavooRetried = false                                                          
    private var vavooMidRetries = 0                                                                                     
    private var readyStableAt = 0L
    private var playedOk = false                                                                                                              
    private var resolveTries = 0                                                  
    private var proactiveRefreshGen = 0
                                                                                          
    private var vavooHlsProxy: VavooHlsProxy? = null
    private var pendingVavooUrl: String? = null
    private val proactiveVavooRefresh = object : Runnable {
        override fun run() {
            val src = vavooSrc
            val gen = proactiveRefreshGen
            if (!loaded || src.isBlank() || !VavooResolver.matches(src)) return
                                                                          
            VavooResolver.resolveAsync(src) { fresh ->
                if (fresh == null || fresh == curUrl) {
                    handler.post {
                        if (loaded && gen == proactiveRefreshGen && src == vavooSrc)
                            handler.postDelayed(this, if (fresh == null) 10_000L else VAVOO_REFRESH_MS)
                    }
                    return@resolveAsync
                }
                VavooResolver.preflightAsync(fresh) { ready ->
                    handler.post {
                        if (!loaded || gen != proactiveRefreshGen || src != vavooSrc) return@post
                        if (ready) {
                                                                                                             
                                                                                                                      
                            val proxy = vavooHlsProxy
                            if (proxy != null) {
                                proxy.updateOrigin(fresh)
                                curUrl = fresh
                                pendingVavooUrl = null
                            } else {
                                                                                                              
                                                                                                                   
                                pendingVavooUrl = fresh
                            }
                            handler.postDelayed(this, VAVOO_REFRESH_MS)
                        } else {
                            handler.postDelayed(this, 10_000L)
                        }
                    }
                }
            }
        }
    }

    private fun closeVavooProxy() {
        runCatching { vavooHlsProxy?.close() }
        vavooHlsProxy = null
        pendingVavooUrl = null
    }

    private fun playbackUrl(kind: String = lastKind): String {
        val isHls = kind == "hls" || curUrl.substringBefore('?').endsWith(".m3u8", true)
        return if (isHls) vavooHlsProxy?.localUrl ?: curUrl else curUrl
    }

    private fun configureVavooProxy(kind: String) {
        if (vavooSrc.isNotBlank() && VavooResolver.matches(vavooSrc) &&
            (kind == "hls" || curUrl.substringBefore('?').endsWith(".m3u8", true))) {
            if (vavooHlsProxy == null) {
                vavooHlsProxy = VavooHlsProxy.create(curUrl, lastUa, lastRef)
            } else {
                vavooHlsProxy?.updateOrigin(curUrl)
            }
        } else {
            closeVavooProxy()
        }
    }

                                                                                                                      
    private var preferSw = false                                                                                                                     
    private var hwRebuilds = 0                                                                                         
    private var decName = ""
    private var audioDecName = ""
    private var lastAudioUnderrunLogAt = 0L
    private var lastVideoLateLogAt = 0L
    private var lastDiag = ""
    private var firstFrame = false
    private var readySince = 0L
    private var swTried = false
    private var hasVideoTrack = false
    init { DecoderTweaks.demoteAllwinner = act.getSharedPreferences("umittv", android.content.Context.MODE_PRIVATE).getString("dec", "") == "demoteAw" }
    private val codecSelector = DecoderTweaks.selector { preferSw }

    private var levelRefs: List<Pair<Tracks.Group, Int>> = emptyList()
    private var audioRefs: List<Tracks.Group> = emptyList()

    val isActive: Boolean get() = loaded

    init {
        holder.clipChildren = true
        holder.visibility = View.INVISIBLE
        holder.addView(surface, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        holder.addView(freezeImg, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        holder.addView(shield, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
                                                                                  
                                                                                      
                                                                          
        if (forceTex) prepareTextureView()
                                                                                 
        root.addView(holder, 0, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.START))
    }

       
                                                                                          
                                                                                      
                                                                                    
                                                                       
       
    // Film/dizide kare hızı eşleme: 24/25 fps içerik 60 Hz ekranda düzensiz kare basar (hafif takılma).
    private var vodFrameRateHint = 0f
    private var afrModeSet = false
    @Volatile private var afrCollect = false
    private val afrDeltas = LongArray(48)
    private var afrCount = 0
    private var afrLastPtsUs = -1L

    private val afrListener = androidx.media3.exoplayer.video.VideoFrameMetadataListener { ptsUs, _, _, _ ->
        if (afrCollect) {
            val d = ptsUs - afrLastPtsUs
            // 15-61 fps dışındaki farklar (sarma, atlanan kare) sayılmaz
            if (afrLastPtsUs >= 0L && d in 16_000L..66_000L) afrDeltas[afrCount++] = d
            afrLastPtsUs = ptsUs
            if (afrCount >= afrDeltas.size) {
                afrCollect = false
                val sorted = afrDeltas.sortedArray()
                val mid = sorted[sorted.size / 2]
                val avg = sorted.filter { kotlin.math.abs(it - mid) <= mid / 20 }.average()
                if (avg > 0.0) handler.post { runCatching { matchRefreshRate((1_000_000.0 / avg).toFloat()) } }
            }
        }
    }

    private fun applyVodFrameRateHint() {
        val p = player ?: return
        if (act is CarMainActivity || p.isCurrentMediaItemLive || !DecoderTweaks.isTv(act)) return
        afrCollect = false
        afrCount = 0
        afrLastPtsUs = -1L
        afrCollect = true
    }

    private fun matchRefreshRate(fps: Float) {
        val p = player ?: return
        if (!loaded || p.isCurrentMediaItemLive || fps < 20f || fps > 61f) return
        if (!useTex) {
            val applied = VideoFrameRateHint.apply(surface.holder.surface, fps, false)
            if (applied > 0f) vodFrameRateHint = applied
        }
        @Suppress("DEPRECATION")
        val d = act.windowManager.defaultDisplay
        val cur = d.mode
        // Ekran hızı içeriğin tam katıysa (30 fps / 60 Hz gibi) dokunma
        fun err(rate: Float): Float {
            val n = Math.round(rate / fps)
            return if (n < 1) Float.MAX_VALUE else kotlin.math.abs(rate / n - fps)
        }
        if (err(cur.refreshRate) < 0.01f) return
        val best = d.supportedModes
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight && err(it.refreshRate) < 0.06f }
            .minWithOrNull(compareBy<android.view.Display.Mode>({ err(it.refreshRate) }, { it.refreshRate }))
        if (best == null || best.modeId == cur.modeId) {
            send(JSONObject().put("t", "dbg").put("m", "Kare hızı $fps: ekran ${cur.refreshRate} Hz, daha uygun mod yok"))
            return
        }
        val w = act.window
        val lp = w.attributes
        lp.preferredDisplayModeId = best.modeId
        w.attributes = lp
        afrModeSet = true
        send(JSONObject().put("t", "dbg").put("m", "Kare hızı $fps: ekran ${best.refreshRate} Hz yapıldı"))
    }

    private fun clearVodFrameRateHint() {
        afrCollect = false
        if (afrModeSet) {
            afrModeSet = false
            runCatching {
                val w = act.window
                val lp = w.attributes
                lp.preferredDisplayModeId = 0
                w.attributes = lp
            }
        }
        if (vodFrameRateHint <= 0f) return
        VideoFrameRateHint.clear(surface.holder.surface)
        vodFrameRateHint = 0f
    }

    private var carFrameRateHint = 0f
    private fun applyCarFrameRateHint() {
        if (Build.VERSION.SDK_INT < 30 || act !is CarMainActivity || useTex) return
        val fps = player?.videoFormat?.frameRate ?: return
        if (!fps.isFinite() || fps < 20f || fps > 120f) return
        if (kotlin.math.abs(fps - carFrameRateHint) < 0.5f) return
        try {
            val s = surface.holder.surface
            if (s.isValid) {
                s.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                carFrameRateHint = fps
                send(JSONObject().put("t", "dbg").put("m", "Android Auto görüntü zamanlaması: ${"%.2f".format(java.util.Locale.US, fps)} FPS"))
            }
        } catch (_: Throwable) {}
    }

    private fun clearCarFrameRateHint() {
        if (Build.VERSION.SDK_INT < 30 || act !is CarMainActivity || carFrameRateHint <= 0f) return
        try {
            val s = surface.holder.surface
            if (s.isValid) s.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
        } catch (_: Throwable) {}
        carFrameRateHint = 0f
    }

                                            
    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val renderers = DecoderTweaks.renderers(act)
            .setMediaCodecSelector(codecSelector)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)                                                                                                                                                                              
        val loadControl = ExoConfig.loadControl(act)                                          
        val p = ExoPlayer.Builder(act, renderers)
            .setLoadControl(loadControl)
            .setBandwidthMeter(ExoConfig.bandwidthMeter(act))
            .setTrackSelector(ExoConfig.trackSelector(act))
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), false)                                                                                                              
            .setHandleAudioBecomingNoisy(true)
            .build()
                                                                                                                        
        p.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        p.setVideoFrameMetadataListener(afrListener)
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                adaptiveEngine.onPlaybackState(state)
                if (state == Player.STATE_BUFFERING) { if (stallSince == 0L) stallSince = android.os.SystemClock.elapsedRealtime() } else stallSince = 0L
                if (state == Player.STATE_READY) {
                    everReady = true; playedOk = true; retries = 0; resolveTries = 0
                    if (readyStableAt == 0L) readyStableAt = android.os.SystemClock.elapsedRealtime()
                    applyPendingResumeSeek()
                } else if (state != Player.STATE_BUFFERING) readyStableAt = 0L
                pushState()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = pushState()
            override fun onAudioSessionIdChanged(audioSessionId: Int) { attachEnhancer(audioSessionId) }
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                applyPendingResumeSeek()
                pushState()
            }
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) = pushState()
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                applyCarFrameRateHint()
                if (videoSize.height > 0) applyDisplayMode(videoSize.height)
                                                                                                                           
                                                                                                                              
                                                                                                                             
                                                        
                                                                                                        
                                                                                                                  
                                                                                                                            
                if (videoSize.height >= 2000) setTexture(tex4kAllowed() || prefersTextureView() || forceTex || fxOn)
                else if (videoSize.height in 1..1500) setTexture(prefersTextureView() || forceTex || fxOn)
                if (videoSize.height > 0) runCatching {
                                                                                                     
                    act.getSharedPreferences("umittv", android.content.Context.MODE_PRIVATE).edit()
                        .putBoolean("el_heavy", videoSize.height > 1088).apply()
                }
                if (videoSize.height > 0) {
                    videoRatio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                    applyFit()
                }
                pushState()
            }
            override fun onTracksChanged(tracks: Tracks) {
                pushTracks(tracks)
                if (audioRefs.isEmpty()) {
                    val bad = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && !it.isSupported }
                    if (bad.isNotEmpty()) send(JSONObject().put("t", "dbg")
                        .put("m", "Ses codec'i desteklenmiyor: " + (bad[0].getTrackFormat(0).sampleMimeType ?: "?")))
                }
            }
            override fun onRenderedFirstFrame() {
                frameStamp++
                applyCarFrameRateHint()
                applyVodFrameRateHint()
                firstFrame = true
                anyFrameEver = true
                updateShield()
                newFrameSeen = true
                onFirstFrameCb?.let { cb -> handler.post { runCatching { cb() } } }
                if (freezeHold && freezeEndWanted) handler.postDelayed({ if (freezeEndWanted) freezeClear() }, 90)                                                      
                send(JSONObject().put("t", "rf"))
                try {                                                                                          
                    val f = player?.videoFormat
                    val d = (f?.sampleMimeType ?: "?").removePrefix("video/") + " " + (f?.width ?: 0) + "x" + (f?.height ?: 0) +
                        " | " + (if (decName.isEmpty()) "?" else decName) + (if (preferSw || DecoderTweaks.isSwName(decName)) " [SW]" else " [HW]") +
                        " | Ses: " + (if (audioDecName.isEmpty()) "?" else audioDecName)
                    if (d != lastDiag) { lastDiag = d; send(JSONObject().put("t", "dbg").put("m", d)) }
                } catch (_: Throwable) {}
            }
            override fun onPlayerError(error: PlaybackException) = handleError(error)
        })
        p.addAnalyticsListener(object : AnalyticsListener {
                                                                  
            override fun onVideoEnabled(eventTime: AnalyticsListener.EventTime, decoderCounters: androidx.media3.exoplayer.DecoderCounters) { vCounters = decoderCounters }
            override fun onVideoDisabled(eventTime: AnalyticsListener.EventTime, decoderCounters: androidx.media3.exoplayer.DecoderCounters) { if (vCounters === decoderCounters) vCounters = null }
                                                                                                                                                            
            override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
                adaptiveEngine.onBandwidth(totalLoadTimeMs, totalBytesLoaded, bitrateEstimate)
                if (totalLoadTimeMs > 0 && totalBytesLoaded > 0L) {
                    val inst = totalBytesLoaded * 8000.0 / totalLoadTimeMs
                    val old = measuredBps
                    measuredBps = if (old <= 0.0 || android.os.SystemClock.elapsedRealtime() - measuredAt > 30000L) inst else old * 0.6 + inst * 0.4
                    measuredAt = android.os.SystemClock.elapsedRealtime()
                }
            }
            override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                dropped += droppedFrames
            }
            override fun onVideoFrameProcessingOffset(
                eventTime: AnalyticsListener.EventTime,
                totalProcessingOffsetUs: Long,
                frameCount: Int
            ) {
                if (frameCount <= 0) return
                val averageOffsetMs = totalProcessingOffsetUs / frameCount / 1000L
                val now = android.os.SystemClock.elapsedRealtime()
                if (averageOffsetMs < -40L && now - lastVideoLateLogAt > 8000L) {
                    lastVideoLateLogAt = now
                    send(JSONObject().put("t", "dbg").put(
                        "m",
                        "GÖRÜNTÜ-DEKODER GECİKMESİ: ortalama ${averageOffsetMs}ms / ${frameCount} kare. Ses gecikmesinden ayrı video işleme sorunu."
                    ))
                }
            }
            override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) {
                healAudio("ses çıkışı hatası")
            }
            override fun onAudioCodecError(eventTime: AnalyticsListener.EventTime, audioCodecError: Exception) {
                healAudio("ses dekoder hatası")
            }
            override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
                                                   initializedTimestampMs: Long, initializationDurationMs: Long) {
                audioDecName = decoderName
                lastDiag = ""                                                          
            }
            override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int,
                                         bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastAudioUnderrunLogAt > 5000L) {
                    lastAudioUnderrunLogAt = now
                    android.util.Log.w("UmitNV", "Ses tamponu yetişemedi: ${bufferSizeMs}ms / besleme gecikmesi ${elapsedSinceLastFeedMs}ms")                             
                }
            }
            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
                                                   initializedTimestampMs: Long, initializationDurationMs: Long) {
                decName = decoderName
            }
        })
        p.trackSelectionParameters = applyCap(p.trackSelectionParameters.buildUpon())
            .setPreferredAudioLanguage("tr")
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)                               
            .build()
        if (prefersTextureView()) prepareTextureView()
        if (useTex && tex != null) p.setVideoTextureView(tex) else p.setVideoSurfaceView(surface)
        applyVolume(p)
        p.setPlaybackSpeed(rate)
        player = p
        requestCarAudioFocus()
        if (!ffmpegChecked) {                                                                
            ffmpegChecked = true
            val ok = runCatching {
                Class.forName("androidx.media3.decoder.ffmpeg.FfmpegLibrary").getMethod("isAvailable").invoke(null) as? Boolean
            }.getOrNull()
            send(JSONObject().put("t", "dbg").put("m", "FFmpeg ses: " + when (ok) { true -> "AÇIK"; false -> "yüklenemedi"; else -> "pakette yok" }))
        }
        handler.removeCallbacks(healRun); handler.postDelayed(healRun, 5000)
        return p
    }

                                                                                                        
    private var lastHeal = 0L
    private var ffmpegChecked = false
    private val healRun = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && loaded && p.playbackState == Player.STATE_READY && p.playWhenReady &&
                p.audioFormat == null && audioRefs.isNotEmpty()) healAudio("ses parçası çalmıyor")
            handler.postDelayed(this, 5000)
        }
    }
                                                                                                                      
                                                                                  
    private var carFocus: android.media.AudioFocusRequest? = null
    private fun requestCarAudioFocus() {
        if (act !is CarMainActivity || Build.VERSION.SDK_INT < 26) return
        runCatching {
            val am = act.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
            val req = carFocus ?: android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build())
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener { }
                .build().also { carFocus = it }
            am.requestAudioFocus(req)
        }
    }

    private var healCount = 0
    private fun healAudio(why: String) {
        val p = player ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastHeal < 8000L) return
        healCount = if (now - lastHeal > 60000L) 1 else healCount + 1
        lastHeal = now
        requestCarAudioFocus()
                                                                                                               
        if (healCount >= 3) { healCount = 0; runCatching { p.prepare() } }
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        handler.postDelayed({
            player?.let {
                it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).build()
                applyVolume(it)
            }
        }, if (act is CarMainActivity) 800 else 300)
        send(JSONObject().put("t", "dbg").put("m", "Ses yeniden başlatılıyor: $why"))
    }

    @OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun buildSource(
        url: String,
        ua: String,
        referer: String,
        kind: String,
        csMeta: com.umitm0d.tvizle.cs.CsEngine.LinkMeta? = lastCsMeta,
    ): androidx.media3.exoplayer.source.MediaSource {
        val http = ExoConfig.http(act, ua, referer, csMeta?.headers ?: emptyMap())
        val extractors = ExoConfig.extractors()
        val item = MediaItem.Builder().setUri(url)
        val low = url.lowercase()
        val isHls = low.contains(".m3u8") || kind == "hls" || csMeta?.type == "M3U8"
        val isDash = low.contains(".mpd") || kind == "dash" || csMeta?.type == "DASH"
        when {
            isHls -> item.setMimeType(MimeTypes.APPLICATION_M3U8)
            isDash -> item.setMimeType(MimeTypes.APPLICATION_MPD)
        }
        if (isHls || isDash) {
            item.setLiveConfiguration(MediaItem.LiveConfiguration.Builder()
                .setTargetOffsetMs(12_000)
                .setMinOffsetMs(8_000)
                .setMaxOffsetMs(25_000)
                .setMinPlaybackSpeed(0.97f)
                .setMaxPlaybackSpeed(1.04f)
                .build())
        }
        val policy = ExoConfig.loadErrorPolicy()
        val drm = csMeta?.drm
        if (isHls && vavooSrc.isNotBlank() && drm == null) {
                                                                 
            return androidx.media3.exoplayer.hls.HlsMediaSource.Factory(DefaultDataSource.Factory(act, http))
                .setAllowChunklessPreparation(true)
                .setLoadErrorHandlingPolicy(policy)
                .createMediaSource(item.build())
        }
        val factory = DefaultMediaSourceFactory(DefaultDataSource.Factory(act, http), extractors)
        factory.setLoadErrorHandlingPolicy(policy)
        if (drm != null) {
            val uuid = parseDrmUuid(drm.uuid)
            val clearKeyUuid = UUID.fromString("e2719d58-a985-b3c9-781a-b030af78d30e")
            val callback = if (uuid == clearKeyUuid) {
                val kid = drm.kid?.takeIf { it.isNotBlank() }
                    ?: throw IllegalArgumentException("ClearKey DRM için KID bilgisi eksik")
                val key = drm.key?.takeIf { it.isNotBlank() }
                    ?: throw IllegalArgumentException("ClearKey DRM için anahtar bilgisi eksik")
                val clearKeyJson = JSONObject()
                    .put("keys", org.json.JSONArray().put(JSONObject()
                        .put("kty", drm.kty?.takeIf { it.isNotBlank() } ?: "oct")
                        .put("k", key)
                        .put("kid", kid)))
                    .put("type", "temporary")
                LocalMediaDrmCallback(clearKeyJson.toString().toByteArray(Charsets.UTF_8))
            } else {
                val licenseUrl = drm.licenseUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                    ?: throw IllegalArgumentException("DRM lisans adresi eksik veya geçersiz; erişim koruması aşılamaz")
                                                                                        
                                                                                      
                                                                                      
                HttpMediaDrmCallback(licenseUrl, http).also { callback ->
                    drmHeadersForLicense(csMeta?.headers ?: emptyMap()).forEach { (name, value) ->
                        callback.setKeyRequestProperty(name, value)
                    }
                }
            }
            val manager = DefaultDrmSessionManager.Builder()
                .setPlayClearSamplesWithoutKeys(true)
                .setMultiSession(uuid != clearKeyUuid)
                .setKeyRequestParameters(HashMap(drm.keyRequestParameters))
                .setUuidAndExoMediaDrmProvider(uuid, FrameworkMediaDrm.DEFAULT_PROVIDER)
                .build(callback)
            factory.setDrmSessionManagerProvider { manager }
        }
        return factory.createMediaSource(item.build())
    }

                                                                            
    private fun drmHeadersForLicense(headers: Map<String, String>): Map<String, String> {
        val blocked = setOf("host", "content-length", "connection", "transfer-encoding", "accept-encoding")
        return headers.entries.mapNotNull { (name, value) ->
            val key = name.trim()
            val v = value.trim()
            if (key.isEmpty() || v.isEmpty() || key.lowercase() in blocked ||
                key.any { it <= ' ' || it == ':' } || v.any { it == '\r' || it == '\n' }) null
            else key to v
        }.toMap()
    }

    private fun parseDrmUuid(value: String): UUID {
        val raw = value.trim().replace("-", "")
        val canonical = if (raw.length == 32 && raw.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            "${raw.substring(0, 8)}-${raw.substring(8, 12)}-${raw.substring(12, 16)}-${raw.substring(16, 20)}-${raw.substring(20)}"
        } else value.trim()
        return UUID.fromString(canonical)
    }

                                                                                                 
    private var earlyHold = false
    @Volatile private var measuredBps = 0.0
    @Volatile private var measuredAt = 0L
                                                                           
    fun measuredMbps(): Double =
        if (measuredBps > 0.0 && android.os.SystemClock.elapsedRealtime() - measuredAt < 20000L) measuredBps / 1e6 else -1.0
    @Volatile var onFirstFrameCb: (() -> Unit)? = null
                                                                                                                  
    fun positionMs(): Long = runCatching { player?.currentPosition ?: -1L }.getOrDefault(-1L)

                                                                                                             
    fun earlyHealthy(): Boolean {
        val p = player
        if (loaded && p != null && p.playbackState != Player.STATE_IDLE) return true
        return !loaded && vavooSrc.isNotBlank()                                    
    }
                                                                        
    fun earlyShow() {
        earlyHold = true
        showWanted = true
        val dm = act.resources.displayMetrics
                                                                                                                          
        val fw = if (act is CarMainActivity) ViewGroup.LayoutParams.MATCH_PARENT else dm.widthPixels
        val fh = if (act is CarMainActivity) ViewGroup.LayoutParams.MATCH_PARENT else dm.heightPixels
        val lp = (holder.layoutParams as? FrameLayout.LayoutParams) ?: FrameLayout.LayoutParams(fw, fh)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.leftMargin = 0; lp.topMargin = 0; lp.width = fw; lp.height = fh
        holder.layoutParams = lp
        refreshVisibility()
        applyFit()
    }
                                                            
    fun earlyRelease() {
        if (!earlyHold) return
        earlyHold = false
        val r = lastRect ?: return
        rect(r[0], r[1], r[2], r[3], r[4], r[5], showWanted, fitMode)
    }
                                                                                                                         
    fun resendInfo() {
        val p = player ?: return
        runCatching { pushTracks(p.currentTracks) }
        pushState()
        if (firstFrame) send(JSONObject().put("t", "rf"))
    }

                                                                                               
                                                                                                                       
    @Volatile private var lastReqUrl = ""
    fun isSameRequest(url: String): Boolean = loaded && lastReqUrl == url

                                                                                                                                           
    fun loadFresh(
        url: String, ua: String, referer: String, startMs: Long, autoplay: Boolean, kind: String,
        csMeta: com.umitm0d.tvizle.cs.CsEngine.LinkMeta? = null,
    ) {
        freezeCapturePending = false; pendingStopAfterFreeze = false; pendingLoadAfterFreeze = null                                                            
        runCatching { player?.let { it.stop(); it.release() } }
        player = null
        loaded = false
        load(url, ua, referer, startMs, autoplay, kind, csMeta)
    }

    fun load(
        url: String, ua: String, referer: String, startMs: Long, autoplay: Boolean, kind: String,
        csMeta: com.umitm0d.tvizle.cs.CsEngine.LinkMeta? = null,
    ) {
        lastReqUrl = url
        lastCsMeta = csMeta
                                                                                                                       
        (act as? MainActivity)?.let { m -> if (m !is CarMainActivity) runCatching { m.mirrorLoadToCar(url, ua, referer, startMs, autoplay, kind, csMeta) } }
        val gen = ++resolveGen
        proactiveRefreshGen++
        handler.removeCallbacks(proactiveVavooRefresh)
        closeVavooProxy()
        newFrameSeen = false                                                                      
        playedOk = false                                                                          
        if (!VavooResolver.matches(url)) {
            vavooSrc = ""
            loadResolved(url, ua, referer, startMs, autoplay, kind)
            return
        }
        vavooSrc = url
        vavooRetried = false; vavooMidRetries = 0; resolveTries = 0
        resolveVavoo(url, gen, startMs, autoplay, kind)
    }

                                                                                                   
    private fun resolveVavoo(src: String, gen: Int, startMs: Long, autoplay: Boolean, kind: String) {
        VavooResolver.cached(src)?.let {
            loadResolved(it, VavooResolver.UA_APP, VavooResolver.REFERER, startMs, autoplay, kind)
            return
        }
        VavooResolver.resolveAsync(src) { r ->
            handler.post {
                if (gen != resolveGen) return@post                                          
                if (r != null) {
                    resolveTries = 0
                    loadResolved(r, VavooResolver.UA_APP, VavooResolver.REFERER, startMs, autoplay, kind)
                } else if (++resolveTries < MAX_RESOLVE_TRIES) {
                                                                                                                                             
                    send(JSONObject().put("t", "dbg").put("m", String.format(java.util.Locale.ROOT, ObfuscatedText.get(24), resolveTries, MAX_RESOLVE_TRIES)))
                    handler.postDelayed({ if (gen == resolveGen) resolveVavoo(src, gen, startMs, autoplay, kind) }, 1500L * resolveTries)
                } else {
                    resolveTries = 0
                    send(JSONObject().put("t", "er").put("cat", "net").put("c", 0).put("hc", 0)
                        .put("m", ObfuscatedText.get(25)))
                }
            }
        }
    }

    private fun loadResolved(url: String, ua: String, referer: String, startMs: Long, autoplay: Boolean, kind: String) {
        if (freezeCapturePending) {
                                                                                                       
                                                                                                    
            pendingLoadAfterFreeze = { loadResolved(url, ua, referer, startMs, autoplay, kind) }
            return
        }
        clearVodFrameRateHint()
        pendingResumeSeekMs = C.TIME_UNSET
        // Arka plandan sonraki ilk oynatma: oynatıcıyı ve video görünümünü sıfırdan kur (uygulama yeni açılmış gibi)
        val rebuild = videoLost || bgNeedsRebind
        if (rebuild) {
            videoLost = false; bgNeedsRebind = false
            handler.removeCallbacks(retryRun)
            runCatching { player?.release() }
            player = null
            runCatching { newVideoView() }
        }
        val p = ensurePlayer()
        if (rebuild) {
            refreshVisibility()
            applyFit()
            applyFx()
            ensureVideoOutput(1500L)
        }
        adaptiveEngine.beginSession()
        lastAdaptiveReportAt = 0L
        measuredBps = 0.0
        measuredAt = 0L
        curUrl = url; everReady = false; retries = 0; dropped = 0; droppedAt4k = 0; capped4k = false
        altTried = false; lastUa = ua; lastRef = referer; lastKind = kind
        configureVavooProxy(kind)
        firstFrame = false; readySince = 0L; swTried = false; hwRebuilds = 0; hasVideoTrack = false; readyStableAt = 0L; frameFix = 0
        levelRefs = emptyList(); audioRefs = emptyList()                                                                                                                         
        loaded = true
        updateShield()
        if (vavooSrc.isNotBlank() && VavooResolver.matches(vavooSrc)) {
            proactiveRefreshGen++
            handler.removeCallbacks(proactiveVavooRefresh)
            handler.postDelayed(proactiveVavooRefresh, VAVOO_REFRESH_MS)
        }
        handler.removeCallbacks(retryRun)
        val mediaSource = try {
            buildSource(playbackUrl(kind), ua, referer, kind)
        } catch (e: Exception) {
            loaded = false
            send(JSONObject().put("t", "er").put("cat", "net").put("c", 0).put("hc", 0)
                .put("m", e.message ?: "Yayın kaynağı hazırlanamadı"))
            return
        }
        p.setMediaSource(mediaSource)
        if (startMs > 0) p.seekTo(startMs)
        p.playWhenReady = autoplay
        p.prepare()
        refreshVisibility()
        handler.removeCallbacks(tick); handler.post(tick)
    }

    fun play() { player?.let { p ->
        if (p.playbackState == Player.STATE_ENDED) p.seekToDefaultPosition()
        p.playWhenReady = true
    } }
    fun pause() { player?.playWhenReady = false }

                                                                                
                                                                                        
    private var externalPauseActive = false
    private var externalWasPlaying = false
    private var externalSavedVolume = 1f
    private var externalSavedMuted = false

    fun pauseForExternalScreen() {
        val p = player ?: return
        if (!externalPauseActive) {
            externalWasPlaying = loaded && p.playWhenReady
            externalSavedVolume = volume
            externalSavedMuted = muted
            externalPauseActive = true
        }
        p.playWhenReady = false
        p.volume = 0f
    }

    fun resumeAfterExternalScreen() {
        if (!externalPauseActive) return
        volume = externalSavedVolume.coerceIn(0f, 1f)
        muted = false                                                           
        player?.let { p ->
            applyVolume(p)
            if (loaded && externalWasPlaying) p.playWhenReady = true
        }
        externalPauseActive = false
        externalWasPlaying = false
    }
    fun seek(ms: Long) {
        val target = ms.coerceAtLeast(0L)
        val p = player
        if (p == null || p.playbackState == Player.STATE_IDLE || !p.isCurrentMediaItemSeekable) {
                                                                            
                                                                                   
            pendingResumeSeekMs = target
            return
        }
        // Tamponlanırken de hemen uygula; eski bekleyen hedef yenisini ezmesin.
        pendingResumeSeekMs = C.TIME_UNSET
        val duration = p.duration
        p.seekTo(if (duration > 0L) target.coerceAtMost(duration) else target)
    }

    private fun applyPendingResumeSeek() {
        val target = pendingResumeSeekMs
        if (target == C.TIME_UNSET || target < 0L) return
        val p = player ?: return
        if (p.playbackState != Player.STATE_READY || !p.isCurrentMediaItemSeekable) return
        pendingResumeSeekMs = C.TIME_UNSET
        val duration = p.duration
        p.seekTo(if (duration > 0L) target.coerceAtMost(duration) else target)
    }
                                                                           
                                                               
    private var gridSnapVol = -1f
    private var gridSnapMuted = false
    private var gridSnapPlaying = false
    private var gridEndAt = 0L
                                                                                                       
    private var gridHide = false
    fun gridBegin() {
        if (gridSnapVol >= 0f) return
        gridHide = true; holder.visibility = View.INVISIBLE
        gridSnapVol = volume
        gridSnapMuted = muted
        gridSnapPlaying = player?.playWhenReady == true
    }
    fun gridEnd() {
        if (gridSnapVol < 0f) return
                                                                                                                         
                                                                                  
        volume = if (gridSnapVol > 0.01f) gridSnapVol.coerceIn(0f, 1f) else 1f
        muted = false
        val restorePlaying = gridSnapPlaying || player?.isCurrentMediaItemLive == true
        gridSnapVol = -1f
        gridHide = false; refreshVisibility()
        gridEndAt = android.os.SystemClock.elapsedRealtime()
                                                                                                                                       
        handler.postDelayed({ lastHeal = 0L; if (loaded) healAudio("çoklu ekrandan çıkış") }, 800)
        handler.postDelayed({ player?.let { applyVolume(it) } }, 2000)
                                                                                                      
        handler.postDelayed({ recoverAfterGrid(false) }, 400)
        handler.postDelayed({ recoverAfterGrid(true) }, 1500)
        handler.postDelayed({ recoverAfterGrid(true) }, 3500)
        player?.let { p ->
            applyVolume(p)
            if (restorePlaying && loaded) {
                if (p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED) p.prepare()
                p.playWhenReady = true
            }
        }
    }
                                                                                                        
    fun recoverAfterGrid(reattach: Boolean) {
        if (gridSnapVol >= 0f || !loaded) return                                                  
        gridHide = false
        val lr = lastRect
        if (lr != null && lr[2] > 2.0 && lr[3] > 2.0) showWanted = true
        refreshVisibility()
        if (reattach && (!firstFrame || holder.visibility != View.VISIBLE)) reattachSurface()
        else { holder.requestLayout(); applyFit() }
        if (reattach) ensureVideoOutput(600L)                                                                                   
    }
    fun volume(v: Double, m: Boolean) {
                                                                              
                                                                                  
                                                     
        if (gridSnapVol >= 0f) return
                                                                                       
        if (m && android.os.SystemClock.elapsedRealtime() - gridEndAt < 2500L) return
        val was = muted
        volume = v.toFloat().coerceIn(0f, 1f); muted = m; player?.let { applyVolume(it) }
        if (m != was) {
            val dbg = "SES-TANI ana: " + (if (m) "SESSİZ" else "AÇIK") + " (sayfa istedi, vol=" + (volume * 100).toInt() + ")"
            act.runOnUiThread { runCatching { web.evaluateJavascript("window.__vlmDbg&&window.__vlmDbg('" + dbg + "')", null) } }
        }
    }
    fun rate(r: Double) { rate = if (r > 0) r.toFloat() else 1f; player?.setPlaybackSpeed(rate) }
    fun retry() {
        val p = player ?: return
        handler.removeCallbacks(retryRun)
        p.prepare(); p.playWhenReady = true
    }

    fun stop() {
        resolveGen++
        proactiveRefreshGen++
        handler.removeCallbacks(proactiveVavooRefresh)
        closeVavooProxy()
        handler.removeCallbacks(tick); handler.removeCallbacks(retryRun)
        if (freezeCapturePending) {
                                                                                               
                                                                                            
            pendingStopAfterFreeze = true
            return
        }
        stopPlayerNow()
    }

    private fun stopPlayerNow() {
        loaded = false; everReady = false
        clearCarFrameRateHint()
        clearVodFrameRateHint()
        restoreDisplayMode()
        player?.let { it.stop(); it.clearMediaItems() }
        levelRefs = emptyList(); audioRefs = emptyList()
        refreshVisibility()
    }

                                                                 
                                                                                                                           
                                                                                                                          
    private var dispModeSet = false
                                                                                                                                             
    private val AUTO_4K_MODE = false
    private fun applyDisplayMode(h: Int) {
        if (android.os.Build.VERSION.SDK_INT < 23) return
        try {
            val w = act.window
            val lp = w.attributes
            if (AUTO_4K_MODE && h >= 2000 && !dispModeSet) {
                @Suppress("DEPRECATION")
                val d = act.windowManager.defaultDisplay
                val cur = d.mode
                if (cur.physicalHeight >= 2160) return
                val best = d.supportedModes
                    .filter { it.physicalHeight >= 2160 && it.physicalWidth >= 3840 }
                    .minByOrNull { Math.abs(it.refreshRate - cur.refreshRate) } ?: return
                lp.preferredDisplayModeId = best.modeId
                w.attributes = lp
                dispModeSet = true
                send(JSONObject().put("t", "dbg").put("m", "Ekran çıkışı 4K moduna alındı (" + best.physicalWidth + "x" + best.physicalHeight + ")"))
            } else if (h in 1..1500) restoreDisplayMode()
        } catch (_: Throwable) {}
    }
    private fun restoreDisplayMode() {
        if (!dispModeSet || android.os.Build.VERSION.SDK_INT < 23) return
        try {
            val w = act.window
            val lp = w.attributes
            lp.preferredDisplayModeId = 0
            w.attributes = lp
        } catch (_: Throwable) {}
        dispModeSet = false
    }

                                                                                              
    fun setDecoder(mode: String) {
        val sw = mode.equals("sw", ignoreCase = true)
        act.getSharedPreferences("umittv", android.content.Context.MODE_PRIVATE).edit().putString("dec", if (sw) "sw" else "hw").apply()
        if (sw == preferSw) return
        preferSw = sw
        val old = player ?: return
        if (!loaded) return
        val pos = old.currentPosition
        val live = old.isCurrentMediaItemLive
        handler.removeCallbacks(retryRun)
        old.release(); player = null
        val p = ensurePlayer()
        p.setMediaSource(buildSource(playbackUrl(lastKind), lastUa, lastRef, lastKind))
        if (!live && pos > 1000) p.seekTo(pos)
        p.playWhenReady = true
        p.prepare()
        lastDiag = ""
    }

                                                                                                        
    private var maxH = 0
    private fun applyCap(b: androidx.media3.common.TrackSelectionParameters.Builder): androidx.media3.common.TrackSelectionParameters.Builder =
        if (maxH > 0) b.setMaxVideoSize(Int.MAX_VALUE, if (maxH >= 1080) maxH + 8 else maxH)
        else b
    fun setMaxHeight(h: Int) {
        maxH = if (h in 144..4320) h else 0
        val p = player ?: return
        p.trackSelectionParameters = applyCap(p.trackSelectionParameters.buildUpon()).build()
    }

    fun level(i: Int) {
        val p = player ?: return
        val b = p.trackSelectionParameters.buildUpon()
        if (i < 0 || i >= levelRefs.size) b.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        else { val (g, idx) = levelRefs[i]; b.setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, listOf(idx))) }
        p.trackSelectionParameters = b.build()
    }

    fun audio(i: Int) {
        val p = player ?: return
        if (i < 0 || i >= audioRefs.size) return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(audioRefs[i].mediaTrackGroup, 0)).build()
    }

                                                                                                               
    private var rectPend: Runnable? = null
    private var lastRectApplyAt = 0L
    private val lowEndRect by lazy { DevicePerformance.isLowEnd(act) }
    private var lastRect: DoubleArray? = null
                                                                                                                            
    private fun webOffX(): Int = (web.layoutParams as? ViewGroup.MarginLayoutParams)?.leftMargin ?: 0
    private fun webOffY(): Int = (web.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin ?: 0
                                                                                                              
    fun reapply() {
        if (earlyHold) return
        val r = lastRect ?: return
        val iw = r[4]; val ih = r[5]
        val sx = if (iw > 0 && web.width > 0) web.width / iw else 1.0
        val sy = if (ih > 0 && web.height > 0) web.height / ih else 1.0
        val lp = holder.layoutParams as? FrameLayout.LayoutParams ?: return
        val nx = (r[0] * sx).toInt() + webOffX(); val ny = (r[1] * sy).toInt() + webOffY()
        if (lp.leftMargin != nx || lp.topMargin != ny) { lp.leftMargin = nx; lp.topMargin = ny; holder.layoutParams = lp }
    }
    fun rect(x: Double, y: Double, w: Double, h: Double, iw: Double, ih: Double, show: Boolean, fit: String) {
                                                                                                                  
        if (earlyHold) { fitMode = fit; showWanted = show; lastRect = doubleArrayOf(x, y, w, h, iw, ih); return }
                                                                                                                
        if (pipOn) return
        if (hostPaused && (!show || w <= 2.0 || h <= 2.0)) return
                                                                                                                            
                                                                                                                                 
        if (!show && w > 2.0 && h > 2.0 && loaded && !gridHide &&
            android.os.SystemClock.uptimeMillis() - hostStartAt < 1500L) return
                                                                                                              
        if (freezeHold && (!show || w <= 2.0 || h <= 2.0)) return
        if (freezeHold && fit != fitMode) freezeClear()                                                                                   
        fitMode = fit
        showWanted = show
        lastRect = doubleArrayOf(x, y, w, h, iw, ih)
        val sx = if (iw > 0 && web.width > 0) web.width / iw else 1.0
        val sy = if (ih > 0 && web.height > 0) web.height / ih else 1.0
        val nx = (x * sx).toInt() + webOffX(); val ny = (y * sy).toInt() + webOffY()
        val nw = (w * sx).toInt().coerceAtLeast(0); val nh = (h * sy).toInt().coerceAtLeast(0)
        val apply = Runnable {
            rectPend = null
            lastRectApplyAt = android.os.SystemClock.uptimeMillis()
            val lp = holder.layoutParams as FrameLayout.LayoutParams
            if (lp.leftMargin != nx || lp.topMargin != ny || lp.width != nw || lp.height != nh) {
                lp.gravity = Gravity.TOP or Gravity.START
                lp.leftMargin = nx; lp.topMargin = ny; lp.width = nw; lp.height = nh
                holder.layoutParams = lp
            }
            refreshVisibility()
            applyFit()
        }
        rectPend?.let { handler.removeCallbacks(it); rectPend = null }
        val cur = holder.layoutParams
                                                                                                                     
                                                                                                                   
        val nowMs = android.os.SystemClock.uptimeMillis()
        if (useTex && show && cur.width > 0 && cur.height > 0 && nw > 0 && nh > 0) {
            rectPend = apply
            handler.postDelayed(apply, 180)
        } else if (lowEndRect && show && cur.width > 0 && cur.height > 0 && nw > 0 && nh > 0 &&
            nowMs - lastRectApplyAt < 120L) {
                                                                                                                 
                                                                                                                             
            rectPend = apply
            handler.postDelayed(apply, 120L - (nowMs - lastRectApplyAt))
        } else apply.run()
    }

    fun background(color: Int) { pageColor = color; if (!pipOn) root.setBackgroundColor(color) }

                                                                                                          
                                                                                                                
                                                                                                                                        
    private var freezeHold = false
    private var freezeEndWanted = false
    private var newFrameSeen = true
    private var freezeSeq = 0
                                                                                           
                                                                                                          
    private var freezeCapturePending = false
    private var pendingStopAfterFreeze = false
    private var pendingLoadAfterFreeze: (() -> Unit)? = null
    private val freezeCaptureTimeout = Runnable { finishFreezeCapture() }
    private fun finishFreezeCapture() {
        if (!freezeCapturePending) return
        freezeCapturePending = false
        handler.removeCallbacks(freezeCaptureTimeout)
        if (pendingStopAfterFreeze) {
            pendingStopAfterFreeze = false
            stopPlayerNow()
        }
        val next = pendingLoadAfterFreeze
        pendingLoadAfterFreeze = null
        next?.invoke()
    }
    private val freezeTimeout = Runnable { freezeClear() }                                                         

    fun freezeBegin(): Boolean {
        if (freezeHold) {                                                           
            freezeEndWanted = false
            handler.removeCallbacks(freezeTimeout); handler.postDelayed(freezeTimeout, 20000)
            return true
        }
        if (!loaded || !firstFrame || holder.visibility != View.VISIBLE) return false
        val v = vview
        val w = v.width; val h = v.height
        if (w <= 0 || h <= 0) return false
        freezeHold = true
        freezeEndWanted = false
        val seq = ++freezeSeq
        handler.removeCallbacks(freezeTimeout); handler.postDelayed(freezeTimeout, 20000)
        try {
            val sc = Math.min(1f, 960f / Math.max(w, h))
            val bmp = Bitmap.createBitmap(Math.max(2, (w * sc).toInt()), Math.max(2, (h * sc).toInt()), Bitmap.Config.ARGB_8888)
            val t = tex
            if (useTex && t != null) {
                t.getBitmap(bmp)
                showFreezeBitmap(bmp, seq)
            } else if (Build.VERSION.SDK_INT >= 24) {
                freezeCapturePending = true
                handler.removeCallbacks(freezeCaptureTimeout)
                handler.postDelayed(freezeCaptureTimeout, 650L)
                PixelCopy.request(surface, bmp, { res ->
                    if (res == PixelCopy.SUCCESS) showFreezeBitmap(bmp, seq)
                                                                                                  
                                                                                   
                    finishFreezeCapture()
                }, handler)
            } else {
                freezeClear()
                return false
            }
                                                                                                    
            return true
        } catch (_: Throwable) { finishFreezeCapture(); return false }
    }

    private fun showFreezeBitmap(bmp: Bitmap, seq: Int) {
        if (!freezeHold || seq != freezeSeq) return
        freezeImg.animate().cancel()
        freezeImg.alpha = 1f
        freezeImg.setImageBitmap(bmp)
        freezeImg.visibility = View.VISIBLE
    }

                                                                                           
    fun freezeEnd(force: Boolean) {
        if (!freezeHold) return
        if (force || newFrameSeen) freezeClear()
        else {                                                                 
            freezeEndWanted = true
            handler.removeCallbacks(freezeTimeout); handler.postDelayed(freezeTimeout, 15000)
        }
    }

    private fun freezeClear() {
        handler.removeCallbacks(freezeTimeout)
        handler.removeCallbacks(freezeCaptureTimeout)
        freezeCapturePending = false
        pendingStopAfterFreeze = false
        pendingLoadAfterFreeze = null
        if (!freezeHold) return
        freezeHold = false; freezeEndWanted = false
        freezeSeq++
        if (freezeImg.visibility == View.VISIBLE) {
            freezeImg.animate().alpha(0f).setDuration(160).withEndAction {
                if (!freezeHold) { freezeImg.visibility = View.GONE; freezeImg.setImageDrawable(null) }
            }.start()
        }
        refreshVisibility()
    }

                                                                                                    
    fun snapshot(w: Int): Bitmap? {
        if (!loaded || !firstFrame || w < 16) return null
        val t = tex ?: return null
        if (!useTex || !t.isAvailable || t.width < 1 || t.height < 1) return null
        return try {
            val h = (w.toLong() * t.height / t.width).toInt().coerceIn(9, 4 * w)
            t.getBitmap(w, h)
        } catch (_: Throwable) { null }
    }

                                                                                                                                             
    fun sample(w: Int, h: Int) {
        if (!loaded || !firstFrame || w < 1 || h < 1 || w > 64 || h > 64 || holder.visibility != View.VISIBLE) return
        try {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val t = tex
            if (useTex && t != null) { t.getBitmap(bmp); pushSample(bmp) }
            else if (Build.VERSION.SDK_INT >= 24) PixelCopy.request(surface, bmp, { res -> if (res == PixelCopy.SUCCESS) pushSample(bmp) }, handler)
        } catch (_: Throwable) {}
    }

    private fun pushSample(bmp: Bitmap) {
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val a = JSONArray()
        for (c in px) { a.put((c shr 16) and 255); a.put((c shr 8) and 255); a.put(c and 255) }
        send(JSONObject().put("t", "amb").put("w", w).put("h", h).put("d", a))
    }

                                                
                                                                                                                                 
                                                                                             
    private var bgNeedsRebind = false
    private var hostStartAt = 0L
    fun onHostStop() {
        bgNeedsRebind = true
        val p = player ?: return
        resumeOnStart = loaded && p.playWhenReady
        if (resumeOnStart) p.playWhenReady = false
    }
                                                        
    private var videoLost = false
    private var frameStamp = 0
    private var rebinding = false
    private var rebindGen = 0
                                                                     
    private var lostAt = 0L
    fun onSurfaceLost() { if (loaded) { videoLost = true; lostAt = android.os.SystemClock.elapsedRealtime() } }

                                                                                                                
                                                                   
    private fun rebindVideo() {
        val p = player ?: return
        if (!loaded || !hasVideoTrack) return
        val gen = ++rebindGen
        val live = p.isCurrentMediaItemLive
        handler.removeCallbacks(retryRun)
        rebinding = true
        try {
            p.stop()
            recreateVideoView(p)
            reattachSurface()
            if (live) p.seekToDefaultPosition()
            p.prepare()
        } finally { rebinding = false }
        verifyFrame(gen, frameStamp, 0)
    }

                                                                                                              
    // Arka plandan dönüşte eski görüntü yüzeyi siyah kalabiliyor (ses gelir, görüntü gelmez): yüzeyi yenile
    private fun recreateVideoView(p: ExoPlayer) {
        runCatching {
            val old = tex
            if (useTex && old != null) p.clearVideoTextureView(old) else p.clearVideoSurfaceView(surface)
            newVideoView()
            val t = tex
            if (useTex && t != null) p.setVideoTextureView(t) else p.setVideoSurfaceView(surface)
            applyFit()
            applyFx()
        }
    }
    // Eski görünümü gizle-göster yapmak yetmiyor: görünümü kaldırıp yenisini ekle
    private fun newVideoView() {
        val old = tex
        if (useTex && old != null) {
            holder.removeView(old)
            tex = null
            prepareTextureView()
        } else {
            val i = holder.indexOfChild(surface).coerceAtLeast(0)
            holder.removeView(surface)
            surface = SurfaceView(act)
            holder.addView(surface, i, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        }
    }
    private fun verifyFrame(gen: Int, stamp: Int, waits: Int) {
        handler.postDelayed({
            val p = player
            if (p == null || gen != rebindGen || !loaded || hostPaused || frameStamp != stamp) return@postDelayed
            if (p.playbackState == Player.STATE_BUFFERING && waits < 5) { verifyFrame(gen, stamp, waits + 1); return@postDelayed }
            if (p.playbackState == Player.STATE_READY && holder.visibility == View.VISIBLE) {
                if (!useTex) {
                    forceTex = true; setTexture(true)
                    p.seekTo(p.currentPosition)
                } else if (lastReqUrl.isNotBlank() && !externalPauseActive) {
                    reloadAfterBackground()
                }
            }
        }, 3000L)
    }

                                         
                                                                                                                                     
                                                                                                           
    private var vCounters: androidx.media3.exoplayer.DecoderCounters? = null
    private var guardGen = 0
    private fun renderedCount(): Int {
        val c = vCounters ?: return -1
        return runCatching { c.ensureUpdated(); c.renderedOutputBufferCount }.getOrDefault(-1)
    }
                                                                                                                                                             
    fun ensureVideoOutput(delayMs: Long = 600L) {
        val gen = ++guardGen
        handler.postDelayed({ checkVideoOutput(gen, 0) }, delayMs)
    }
    private fun checkVideoOutput(gen: Int, step: Int) {
        val p = player ?: return
        if (gen != guardGen || !loaded || hostPaused || gridHide || !hasVideoTrack) return
        if (p.playbackState == Player.STATE_BUFFERING) { if (step < 8) handler.postDelayed({ checkVideoOutput(gen, step + 1) }, 600L); return }
        if (p.playbackState != Player.STATE_READY) return
        if (!p.playWhenReady) {
                                                                                                                         
            if (!p.isCurrentMediaItemLive && !pipOn) runCatching { p.seekTo(p.currentPosition) }
            return
        }
        val before = renderedCount()
        handler.postDelayed({
            val q = player ?: return@postDelayed
            if (gen != guardGen || !loaded || hostPaused || gridHide) return@postDelayed
            if (q.playbackState != Player.STATE_READY || !q.playWhenReady) return@postDelayed
            val after = renderedCount()
            if (before >= 0 && after > before) return@postDelayed                               
            if (step == 0) {
                send(JSONObject().put("t", "dbg").put("m", "Kare akışı yok; görüntü yüzeyi yeniden bağlanıyor"))
                reattachSurface()
                handler.postDelayed({ checkVideoOutput(gen, 1) }, 900L)
            } else if (step == 1) {
                send(JSONObject().put("t", "dbg").put("m", "Kare akışı hâlâ yok; görüntü çözücüsü yeniden kuruluyor"))
                rebindVideo()
            }
        }, 500L)
    }

    private fun reloadAfterBackground() {
        val p = player ?: return
        val pos = if (p.isCurrentMediaItemLive) 0L else p.currentPosition.coerceAtLeast(0L)
        val play = p.playWhenReady
        send(JSONObject().put("t", "dbg").put("m", "Arka plandan dönüş: oynatıcı yeniden kuruluyor"))
        loadFresh(lastReqUrl, lastUa, lastRef, pos, play, lastKind, lastCsMeta)
        ensureVideoOutput(2500L)
    }
    fun onHostStart() {
        hostStartAt = android.os.SystemClock.uptimeMillis()
        if (videoLost) {
            videoLost = false
            val away = android.os.SystemClock.elapsedRealtime() - lostAt
            handler.postDelayed({
                if (loaded && !hostPaused) {
                    // Uzun süre arka planda: çözücü/yüzey bayatlamış olabilir, oynatıcıyı baştan kur
                    if (away > 20_000L && !externalPauseActive && lastReqUrl.isNotBlank()) reloadAfterBackground()
                    else rebindVideo()
                }
            }, 300)
        } else if (loaded) ensureVideoOutput(700L)                                                                                                                 
        if (resumeOnStart) { player?.playWhenReady = true; resumeOnStart = false }
    }
    fun release() {
        runCatching { enhancer?.release() }; enhancer = null
        proactiveRefreshGen++
        handler.removeCallbacks(proactiveVavooRefresh)
        closeVavooProxy()
        handler.removeCallbacksAndMessages(null)
        restoreDisplayMode()
        clearVodFrameRateHint()
        player?.release(); player = null
        runCatching { enhancer?.release() }
        enhancer = null
        loaded = false
        runCatching { root.removeView(holder) }
    }

                                           
       
                                                                                                                 
                                                                                                                
                                                               
                                                                                                                      
                                                                                                                           
       
    private fun curve(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        if (c <= 0.004f) return 0f
        return Math.max(Math.pow(c.toDouble(), 1.5).toFloat(), 0.012f)
    }
                                                                                                                 
    private fun appCurve(x: Float): Float { val c = x.coerceIn(0f, 1f); return if (c <= 0.004f) 0f else Math.max(c, 0.012f) }
                                                                                                                                
    private fun yieldToCar(): Boolean {
        if (act is CarMainActivity) return false
        val c = CarMainActivity.current ?: return false
        return !c.isFinishing && !c.isDestroyed
    }
                                                                                                                                      
                                                                                                                                
    private val tvBox: Boolean by lazy { runCatching { DecoderTweaks.isTv(act) }.getOrDefault(false) }
    private fun applyVolume(p: ExoPlayer) {
        val appPart = if (tvBox) 1f else appCurve(appGain)
        p.volume = if (muted || appMuted || yieldToCar()) 0f else (curve(volume) * appPart).coerceIn(0f, 1f)
    }

                                                                                                  
    private val appPrefs by lazy { act.getSharedPreferences("umit_audio", android.content.Context.MODE_PRIVATE) }
    private var appGain = 1f
    private var appMuted = false
    private var enhancer: android.media.audiofx.LoudnessEnhancer? = null
       
                                                                    
                                                                             
                                                                                          
                                                                                    
       
    private val boostMb: Int
        get() {
            val uiMode = act.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK
            val isTv = uiMode == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
                act.packageManager.hasSystemFeature("android.software.leanback")
            return if (isTv) 0 else 800
        }

    init {
        appGain = appPrefs.getFloat("app_gain", 1f).coerceIn(0f, 1f)
                                                                                                          
        if (runCatching { DecoderTweaks.isTv(act) }.getOrDefault(false) && appGain < 1f) { appGain = 1f; appPrefs.edit().putFloat("app_gain", 1f).apply() }
        synchronized(instances) { instances.add(this) }
    }

    fun appVolumePct(): Int = if (appMuted) 0 else Math.round(appGain * 100f)
    fun isAppMuted(): Boolean = appMuted

                                                                                             
    fun setAppVolume(percent: Int, muted: Boolean = percent <= 0): Int {
        val pct = percent.coerceIn(0, 100)
        if (pct > 0) appGain = pct / 100f
        appMuted = muted || pct <= 0
        appPrefs.edit().putFloat("app_gain", appGain).apply()
        player?.let { applyVolume(it) }
        return appVolumePct()
    }

                                        
    fun adjustAppVolume(delta: Float): Int = setAppVolume(
        Math.round((appGain + delta) * 100f).coerceIn(0, 100), false
    )

    fun setAppMuted(muted: Boolean): Boolean {
        appMuted = muted
        player?.let { applyVolume(it) }
        return appMuted
    }

    fun toggleAppMute(): Boolean = setAppMuted(!appMuted)

    private fun attachEnhancer(sessionId: Int) {
                                                                                
                                                                                  
        runCatching { enhancer?.release() }
        enhancer = null
                                                                                                                                   
                                                                                                                             
        val tablet = runCatching { DecoderTweaks.isTablet(act) }.getOrDefault(false)
        if (tablet && act !is CarMainActivity && sessionId != 0) {
            enhancer = runCatching {
                android.media.audiofx.LoudnessEnhancer(sessionId).also { it.setTargetGain(1000); it.enabled = true }
            }.getOrNull()
        }
        val dbg = "SES-TANI cihaz: tablet=" + tablet + " handheld=" + runCatching { DecoderTweaks.isHandheld(act) }.getOrDefault(false) +
            " tv=" + runCatching { DecoderTweaks.isTv(act) }.getOrDefault(false) +
            " sw=" + act.resources.configuration.smallestScreenWidthDp + "dp enh=" + (enhancer != null) +
            " vol=" + (volume * 100).toInt() + " app=" + appVolumePct() + " model=" + Build.MODEL
        act.runOnUiThread { runCatching { web.evaluateJavascript("window.__vlmDbg&&window.__vlmDbg('" + dbg.replace("'", "") + "')", null) } }
    }

    private fun refreshVisibility() {
        updateShield()
                                                                                                                                
        if (pipOn) { holder.visibility = if (loaded) View.VISIBLE else View.INVISIBLE; return }
        val lp = holder.layoutParams
        holder.visibility = if (!gridHide && (loaded || freezeHold) && showWanted && lp.width > 0 && lp.height > 0) View.VISIBLE else View.INVISIBLE
    }

                                                                                                     
    private fun applyFit() {
        val p = player ?: return
        val lp = holder.layoutParams
        val w = lp.width; val h = lp.height
        val vv = vview
        val sl = vv.layoutParams as FrameLayout.LayoutParams
        var nw = ViewGroup.LayoutParams.MATCH_PARENT
        var nh = ViewGroup.LayoutParams.MATCH_PARENT
        when (fitMode) {
            "cover" -> p.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
            "fill" -> p.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
            else -> {
                p.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
                val vr = if (videoRatio > 0f) videoRatio else (16f / 9f)
                if (w > 0 && h > 0) {
                    if (w.toFloat() / h > vr) { nh = h; nw = (h * vr).toInt() }
                    else { nw = w; nh = (w / vr).toInt() }
                }
            }
        }
        if (sl.width != nw || sl.height != nh) {
            sl.width = nw; sl.height = nh; sl.gravity = Gravity.CENTER
            vv.layoutParams = sl
        }
        syncFreezeBox(nw, nh)
    }

                                                                                                                        
    private fun syncFreezeBox(nw: Int, nh: Int) {
        val fl = freezeImg.layoutParams as? FrameLayout.LayoutParams ?: return
        if (fl.width != nw || fl.height != nh) {
            fl.width = nw; fl.height = nh; fl.gravity = Gravity.CENTER
            freezeImg.layoutParams = fl
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!loaded) return
            pushStatePeriodic()
            checkFirstFrame()
            guard4k()
            adaptiveWatchdog()
            if ((vavooMidRetries > 0 || vavooRetried) && readyStableAt != 0L && android.os.SystemClock.elapsedRealtime() - readyStableAt > 30000L) { vavooMidRetries = 0; vavooRetried = false }
                                                                                      
                                                                                     
            handler.postDelayed(this, statusTickMs)
        }
    }

                                                                                                          
    private fun adaptiveWatchdog() {
        val p = player ?: return
        if (adaptiveEngine.shouldRecoverStall(
                p.playbackState == Player.STATE_BUFFERING && p.playWhenReady,
                firstFrame,
                p.isCurrentMediaItemLive
            )) {
            send(JSONObject().put("t", "dbg").put("m", "Akıllı yayın motoru: uzun tamponlama algılandı, akış güvenli biçimde yenileniyor"))
            if (p.isCurrentMediaItemLive) p.seekToDefaultPosition() else p.seekTo(p.currentPosition)
            p.prepare()
            p.playWhenReady = true
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (firstFrame && now - lastAdaptiveReportAt > 4_000L && !uiBusy()) {
            lastAdaptiveReportAt = now
            val a = adaptiveEngine.snapshot()
            val grade = when (a.grade) {
                AdaptivePlaybackEngine.NetworkGrade.WEAK -> "Zayıf"
                AdaptivePlaybackEngine.NetworkGrade.FAIR -> "Orta"
                AdaptivePlaybackEngine.NetworkGrade.GOOD -> "İyi"
                else -> "Ölçülüyor"
            }
            send(JSONObject().put("t", "dbg").put("m", "Akıllı yayın motoru: ağ $grade, açılış ${if (a.startupMs >= 0) a.startupMs else 0} ms, tampon ${a.bufferingMs / 1000} sn / ${a.bufferEvents} olay"))
        }
    }

       
                                                                                  
                                                                                          
                                                                                                       
       
    private fun guard4k() {                                              }

    private fun checkFirstFrame() {
        val p = player ?: return
        if (firstFrame || !hasVideoTrack) return
        if (p.playbackState == Player.STATE_READY && p.playWhenReady) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (readySince == 0L) { readySince = now; return }
            val el = now - readySince
                                                                                                                                               
            if (frameFix == 0 && el > 2500) { frameFix = 1; reattachSurface(); return }
            if (el > 4500) {
                readySince = now
                if (!swTried) { swTried = true; rebuildSoftware() }
                else if (frameFix < 2 && !useTex) {                                                                         
                    frameFix = 2; forceTex = true; setTexture(true)
                    send(JSONObject().put("t", "dbg").put("m", "Görüntü yüzeyi TextureView'a alındı"))
                }
                else {
                    val f = p.videoFormat
                    send(JSONObject().put("t", "dbg").put("m", "Video çözülemedi: " + (f?.sampleMimeType ?: "?") + " " + (f?.width ?: 0) + "x" + (f?.height ?: 0)))
                    swTried = false; readySince = Long.MAX_VALUE / 2                        
                }
            }
        } else readySince = 0L
    }

                                                                                                                  
    private fun reattachSurface() {
        val p = player ?: return
        try {
            if (useTex && tex != null) { p.clearVideoTextureView(tex); p.setVideoTextureView(tex) }
            else { p.clearVideoSurfaceView(surface); p.setVideoSurfaceView(surface) }
        } catch (_: Throwable) {}
        holder.requestLayout()
        refreshVisibility()
        applyFit()
    }

                                                                                                           
    private fun rebuildSoftware() {
        val old = player ?: return
        val pos = old.currentPosition
        val live = old.isCurrentMediaItemLive
        preferSw = true
        handler.removeCallbacks(retryRun)
        old.release(); player = null
        val p = ensurePlayer()
        p.setMediaSource(buildSource(playbackUrl(lastKind), lastUa, lastRef, lastKind))
        if (!live && pos > 1000) p.seekTo(pos)
        p.playWhenReady = true
        p.prepare()
        send(JSONObject().put("t", "dbg").put("m", "Donanım görüntü vermedi; yazılım dekoder deneniyor…"))
    }

    private val retryRun = Runnable {
        player?.let {
            if (it.isCurrentMediaItemLive) it.seekToDefaultPosition()
            it.prepare(); it.playWhenReady = true
        }
    }

    private fun curLevelIndex(p: ExoPlayer): Int {
        val f = p.videoFormat ?: return -1
        var best = -1
        for (i in levelRefs.indices) {
            val lf = levelRefs[i].first.getTrackFormat(levelRefs[i].second)
            if (lf.height == f.height) {
                if (lf.bitrate == f.bitrate) return i
                if (best < 0) best = i
            }
        }
        return best
    }

    private val tlWindow = Timeline.Window()
    private var stallSince = 0L
    private fun pushState() {
        val p = player ?: return
        if (!loaded) return
        if (rebinding && p.playbackState == Player.STATE_IDLE) return                                                         
        var st = when (p.playbackState) {
            Player.STATE_IDLE -> 0
            Player.STATE_BUFFERING -> 1
            Player.STATE_READY -> 2
            else -> 3
        }
                                                                                                                           
                                                                                                                     
                                                                                                            
        if (st == 1 && playedOk && firstFrame && !freezeHold && p.isCurrentMediaItemLive && stallSince != 0L &&
            android.os.SystemClock.elapsedRealtime() - stallSince < QUIET_STALL_MS) st = 2
        val dur = p.duration
        val live = p.isCurrentMediaItemLive || (dur == C.TIME_UNSET && st != 0)
        var dp = -1L
        if (p.isCurrentMediaItemLive) {
            val tl = p.currentTimeline
            if (!tl.isEmpty) {
                val w = tl.getWindow(p.currentMediaItemIndex, tlWindow)
                if (w.defaultPositionMs != C.TIME_UNSET) dp = w.defaultPositionMs
            }
        }
        val j = JSONObject()
            .put("t", "st").put("s", st)
            .put("p", p.currentPosition.coerceAtLeast(0L))
            .put("d", if (dur == C.TIME_UNSET) -1L else dur)
            .put("b", p.bufferedPosition.coerceAtLeast(0L))
            .put("pw", p.playWhenReady && st != 3)
            .put("lv", live)
            .put("w", p.videoSize.width).put("h", p.videoSize.height)
            .put("df", dropped)
            .put("dp", dp)
            .put("lvc", curLevelIndex(p))
        send(j)
    }

    private fun pushTracks(tracks: Tracks) {
        val levels = ArrayList<Pair<Tracks.Group, Int>>()
        for (g in tracks.groups) {
            if (g.type != C.TRACK_TYPE_VIDEO) continue
            for (i in 0 until g.length) if (g.isTrackSupported(i)) levels.add(Pair(g, i))
        }
        levelRefs = levels
        hasVideoTrack = tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }
        val audios = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
        audioRefs = audios

        val la = JSONArray()
        var fps = 0f
        for ((g, i) in levels) {
            val f = g.getTrackFormat(i)
            if (f.frameRate > fps) fps = f.frameRate
            la.put(JSONObject().put("w", f.width).put("h", f.height).put("b", f.bitrate.coerceAtLeast(0))
                .put("vc", f.codecs ?: "").put("fps", if (f.frameRate > 0) f.frameRate.toDouble() else 0.0))
        }
        val aa = JSONArray()
        audios.forEachIndexed { idx, g ->
            val f = g.getTrackFormat(0)
            aa.put(JSONObject().put("i", idx).put("n", f.label ?: "").put("l", f.language ?: "")
                .put("ch", f.channelCount.coerceAtLeast(0)).put("sel", g.isSelected))
        }
                                           
        val ac = audios.firstOrNull { it.isSelected }?.getTrackFormat(0)?.codecs ?: audios.firstOrNull()?.getTrackFormat(0)?.codecs ?: ""
        for (k in 0 until la.length()) la.getJSONObject(k).put("ac", ac)
        val p = player
        send(JSONObject().put("t", "tr").put("levels", la).put("audio", aa)
            .put("lv", if (p != null) curLevelIndex(p) else -1).put("fps", fps.toDouble()))
    }

    private fun handleError(e: PlaybackException) {
        val p = player ?: return
        if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {                                              
            p.seekToDefaultPosition(); p.prepare(); return
        }
                                                                                                                                     
        if (e.errorCode in 4000..4999 && hwRebuilds < 2) {
            hwRebuilds++
            send(JSONObject().put("t", "dbg").put("m", "Dekoder hatası (" + e.errorCodeName + "): donanım dekoder yeniden başlatılıyor"))
            rebuildSoftware()                                                                
            return
        }
        var hc0 = 0
        run { var c: Throwable? = e.cause; while (c != null) { if (c is HttpDataSource.InvalidResponseCodeException) { hc0 = c.responseCode; break }; c = c.cause } }
        val diag = e.errorCodeName + (if (hc0 > 0) " HTTP $hc0" else "")
                                                                                                                                               
                                                                                                           
        if (playedOk) {
                                                                                           
                                                                      
            if (vavooSrc.isNotEmpty() && hc0 in setOf(401, 403, 410) &&
                vavooMidRetries < MAX_MID_RESOLVES) {
                vavooMidRetries++
                send(JSONObject().put("t", "dbg").put("m", String.format(java.util.Locale.ROOT, ObfuscatedText.get(26), vavooMidRetries, MAX_MID_RESOLVES)))
                val readyUrl = pendingVavooUrl
                if (readyUrl != null) {
                    pendingVavooUrl = null
                    loadResolved(readyUrl, VavooResolver.UA_APP, VavooResolver.REFERER, 0L, true, lastKind)
                } else {
                    VavooResolver.invalidate(vavooSrc)
                    resolveVavoo(vavooSrc, ++resolveGen, 0L, true, lastKind)
                }
                return
            }
                                                                                               
            if (retries == 0) {
                retries++
                send(JSONObject().put("t", "dbg").put("m", "Yayın koptu ($diag): yeniden bağlanılıyor"))
                handler.removeCallbacks(retryRun)
                val delay = adaptiveEngine.retryDelayMs(hc0, e.errorCode)
                handler.postDelayed(retryRun, delay.coerceAtLeast(500L))
                return
            }
                                                                                  
            if (vavooSrc.isNotEmpty() && vavooMidRetries < MAX_MID_RESOLVES) {
                vavooMidRetries++
                send(JSONObject().put("t", "dbg").put("m", String.format(java.util.Locale.ROOT, ObfuscatedText.get(27), diag, vavooMidRetries, MAX_MID_RESOLVES)))
                val readyUrl = pendingVavooUrl
                if (readyUrl != null) {
                    pendingVavooUrl = null
                    loadResolved(readyUrl, VavooResolver.UA_APP, VavooResolver.REFERER, 0L, true, lastKind)
                } else {
                    VavooResolver.invalidate(vavooSrc)
                    resolveVavoo(vavooSrc, ++resolveGen, 0L, true, lastKind)
                }
                return
            }
                                                                   
            if (retries < MAX_SILENT_RETRIES) {
                retries++
                handler.removeCallbacks(retryRun)
                val delay = adaptiveEngine.retryDelayMs(hc0, e.errorCode)
                handler.postDelayed(retryRun, delay.coerceAtLeast((1000L * retries).coerceAtMost(4000L)))
                return
            }
        } else if (vavooSrc.isNotEmpty() && !vavooRetried) {                                                                     
            vavooRetried = true
            VavooResolver.invalidate(vavooSrc)
            resolveVavoo(vavooSrc, ++resolveGen, 0L, true, lastKind)
            return
        }
        val code = e.errorCode
        if (!everReady && !altTried && code in 3000..3999) {                                                                              
            altTried = true
            val nk = if (lastKind == "hls") "raw" else "hls"
            lastKind = nk
            configureVavooProxy(nk)
            p.setMediaSource(buildSource(playbackUrl(nk), lastUa, lastRef, nk))
            p.playWhenReady = true
            p.prepare()
            return
        }
        val cat = when {
            code == PlaybackException.ERROR_CODE_TIMEOUT ||
                code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "timeout"
            code in 2000..2999 -> "net"
            code in 3000..3999 -> "parse"
            code in 4000..5999 -> "decode"
            else -> "other"
        }
        var hc = 0
        var c: Throwable? = e.cause
        while (c != null) {
            if (c is HttpDataSource.InvalidResponseCodeException) { hc = c.responseCode; break }
            c = c.cause
        }
        send(JSONObject().put("t", "er").put("cat", cat).put("c", code).put("hc", hc).put("m", e.errorCodeName))
    }

    private fun send(j: JSONObject) {
        toJs("window.__umitNV&&window.__umitNV($j)")
    }
}
