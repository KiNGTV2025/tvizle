package com.umitm0d.tvizle

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.SurfaceView
import android.view.SurfaceHolder
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import org.json.JSONObject

   
                                                                           
                                                                                                                        
                                                                      
   
class GridVideo(
    private val act: Activity,
    private val root: FrameLayout,
    private val web: WebView,
    private val toJs: (String) -> Unit
) {
    companion object {
        private const val UA = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
        private const val MAX_CELLS = 4
        private const val MAX_SILENT_RETRIES = 3
    }

    private class Cell(val holder: FrameLayout, val surface: SurfaceView) {
        var player: ExoPlayer? = null
        var loaded = false
        var showWanted = false
        var url = ""; var ua = ""; var ref = ""; var kind = ""
        var altTried = false; var everReady = false; var retries = 0
        var muted = true
        var ratio = 0f
        var resumeOnStart = false
        var gen = 0; var t0 = 0L; var lastErr = ""
        var src = ""; var rgen = 0; var vavooRetried = false
        var refreshGen = 0; var refreshTask: Runnable? = null
        var lastRect: DoubleArray? = null
                                                                                                                                           
        var tex: TextureView? = null; var useTex = false; var forceTex = false
        var preferSw = false
        var frameShown = false; var hasVideo = false
        var readySince = 0L; var frameFix = 0; var wgen = 0
        var revealed = false                                                        
        var bufSince = 0L; var bgen = 0; var sgen = 0; var stgen = 0
    }

    private val handler = Handler(Looper.getMainLooper())
    private val cells = arrayOfNulls<Cell>(MAX_CELLS)
    val hasActiveCells: Boolean get() = cells.any { it?.loaded == true }
    private val playerLimit by lazy { DevicePerformance.maxGridPlayers(act).coerceIn(1, MAX_CELLS) }

    private fun cell(i: Int): Cell? {
        if (i < 0 || i >= MAX_CELLS) return null
        cells[i]?.let { return it }
        val holder = FrameLayout(act)
        holder.clipChildren = true
        holder.visibility = View.INVISIBLE
        val surface = SurfaceView(act)
                                                                   
                                                                                     
                                                                                      
                                                                
        holder.addView(surface, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        val c = Cell(holder, surface)
                                                                                           
                                                                                      
                                                                                
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {
                handler.post {
                    if (cells.getOrNull(i) !== c || !c.loaded) return@post
                    c.holder.visibility = View.VISIBLE
                    c.surface.visibility = View.VISIBLE
                                                                          
                                                                                       
                    if (!c.useTex) {
                        c.player?.let { p ->
                            runCatching { p.setVideoSurfaceView(c.surface) }
                        }
                    }
                    c.holder.requestLayout()
                    applyFit(c)
                }
            }
            override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (width > 0 && height > 0) handler.post {
                    if (cells.getOrNull(i) === c && c.loaded && !c.useTex) {
                        c.player?.let { p -> runCatching { p.setVideoSurfaceView(c.surface) } }
                    }
                }
            }
            override fun surfaceDestroyed(h: SurfaceHolder) {
                                                                                  
            }
        })
        val at = root.indexOfChild(web).let { if (it < 0) 0 else it }
        root.addView(holder, at, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.START))
        cells[i] = c
        return c
    }

    private fun ensurePlayer(i: Int, c: Cell): ExoPlayer {
        c.player?.let { return it }
        val sel = DecoderTweaks.selector { c.preferSw }
        val renderers = DecoderTweaks.renderers(act).setMediaCodecSelector(sel).setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)                                                                                                                                                                              
        val lowEndGrid = DevicePerformance.isLowEnd(act)
        val lcBuilder = DefaultLoadControl.Builder().setBufferDurationsMs(
            if (lowEndGrid) 4500 else 8000,
            if (lowEndGrid) 12000 else 20000,
            if (lowEndGrid) 1000 else 1500,
            if (lowEndGrid) 2500 else 3000
        )
        if (lowEndGrid) {
            lcBuilder.setTargetBufferBytes(8 * 1024 * 1024)
            lcBuilder.setPrioritizeTimeOverSizeThresholds(false)
        }
        val lc = lcBuilder.build()
        val p = ExoPlayer.Builder(act, renderers)
            .setLoadControl(lc)
            .setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), false)
            .setHandleAudioBecomingNoisy(true)
            .build()
                                                                                                             
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
            .setPreferredAudioLanguage("tr")
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    c.everReady = true; c.retries = 0; c.bufSince = 0L; c.bgen++
                                                                                                                       
                                                                                                            
                    if (c.frameShown || !c.hasVideo) reveal(i, c)
                    else {
                        val sg = ++c.sgen
                        handler.postDelayed({
                            if (c.sgen == sg && c.loaded && c.player?.playbackState == Player.STATE_READY) reveal(i, c)
                        }, 1200)
                    }
                } else {
                    c.readySince = 0L
                    if (state == Player.STATE_BUFFERING) {
                        if (c.bufSince == 0L) c.bufSince = SystemClock.elapsedRealtime()
                        if (c.revealed) {
                                                                                                                
                            val bg = ++c.bgen
                            handler.postDelayed({
                                if (c.bgen == bg && c.loaded && c.player?.playbackState == Player.STATE_BUFFERING)
                                    send(i, JSONObject().put("t", "st").put("s", "buf"))
                            }, 1200)
                        }
                    }
                }
            }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                c.hasVideo = tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
            }
            override fun onRenderedFirstFrame() {
                c.frameShown = true
                if (!c.everReady) { c.everReady = true; c.retries = 0 }
                refresh(c)
                reveal(i, c)
                send(i, JSONObject().put("t", "fr"))
            }
            override fun onVideoSizeChanged(vs: VideoSize) {
                if (vs.height >= 2000) setTexture(c, true)                                                                           
                else if (vs.height in 1..1500) setTexture(c, c.forceTex)
                if (vs.height > 0) {
                    c.ratio = vs.width * vs.pixelWidthHeightRatio / vs.height
                    applyFit(c)
                    send(i, JSONObject().put("t", "sz").put("w", vs.width).put("h", vs.height))
                }
            }
            override fun onPlayerError(e: PlaybackException) = handleError(i, c, e)
        })
        val t = c.tex
        if (c.useTex && t != null) p.setVideoTextureView(t) else p.setVideoSurfaceView(c.surface)
        p.volume = if (c.muted) 0f else 1f
        c.player = p
        return p
    }

                                                                                                                    
    private fun reveal(i: Int, c: Cell) {
        c.revealed = true
        send(i, JSONObject().put("t", "ready"))
    }

                                                                                                     
    private fun watchStall(i: Int, c: Cell) {
        val g = ++c.stgen
        val r = object : Runnable {
            override fun run() {
                if (c.stgen != g || cells.getOrNull(i) !== c || !c.loaded) return
                val p = c.player
                if (p != null && c.everReady && p.playbackState == Player.STATE_BUFFERING && c.bufSince != 0L &&
                    SystemClock.elapsedRealtime() - c.bufSince > 15_000L) {
                    c.bufSince = SystemClock.elapsedRealtime()
                    send(i, JSONObject().put("t", "st").put("s", "rec"))
                    p.seekToDefaultPosition(); p.prepare(); p.playWhenReady = true
                }
                handler.postDelayed(this, 2000)
            }
        }
        handler.postDelayed(r, 2000)
    }

    private fun buildSource(c: Cell, kind: String): androidx.media3.exoplayer.source.MediaSource {
        val http = ExoConfig.http(act, c.ua, c.ref)
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS)
            .setConstantBitrateSeekingEnabled(true)
        val item = MediaItem.Builder().setUri(c.url)
        val low = c.url.lowercase()
        when {
            kind == "hls" || low.contains(".m3u8") -> item.setMimeType(MimeTypes.APPLICATION_M3U8)
            low.contains(".mpd") -> item.setMimeType(MimeTypes.APPLICATION_MPD)
        }
        if (kind == "hls" || low.contains(".m3u8") || low.contains(".mpd")) {
            item.setLiveConfiguration(MediaItem.LiveConfiguration.Builder()
                .setTargetOffsetMs(6_000).setMinOffsetMs(5_000).setMaxOffsetMs(10_000)
                .setMinPlaybackSpeed(0.97f).setMaxPlaybackSpeed(1.04f).build())
        }
        return DefaultMediaSourceFactory(DefaultDataSource.Factory(act, http), extractors)
            .setLoadErrorHandlingPolicy(ExoConfig.loadErrorPolicy())
            .createMediaSource(item.build())
    }

                                                                             
    fun load(i: Int, url: String, ua: String, ref: String, kind: String) {
        if (i !in 0 until MAX_CELLS) return
        val existing = cells[i]
        val activeOthers = cells.count { it?.loaded == true && it !== existing }
        if (existing?.loaded != true && activeOthers >= playerLimit) {
            send(i, JSONObject().put("t", "er").put("c", -4)
                .put("m", "Bu cihazda aynı anda en fazla $playerLimit çoklu ekran kanalı açılabilir"))
            return
        }
        val c = cell(i) ?: return
        val p = ensurePlayer(i, c)
                                                                                     
                                                                                   
                                                                                   
                                                                               
                                                                                                                 
                                                                                                                                
        c.forceTex = act is CarMainActivity
        setTexture(c, false)
        val g = ++c.rgen
        c.src = url; c.vavooRetried = false
        c.refreshGen++
        c.refreshTask?.let { handler.removeCallbacks(it) }; c.refreshTask = null
        c.kind = kind
        c.altTried = false; c.everReady = false; c.retries = 0; c.ratio = 0f
        c.frameShown = false; c.hasVideo = false; c.readySince = 0L; c.frameFix = 0
        c.revealed = false; c.bufSince = 0L; c.sgen++
        c.loaded = true
        p.stop()
                                                                               
                                                                                 
                                                        
        c.holder.visibility = View.VISIBLE
        c.surface.visibility = View.VISIBLE
        refresh(c)
        c.holder.post {
            if (cells.getOrNull(i) === c && c.loaded && !c.useTex && c.surface.holder.surface.isValid) {
                runCatching { c.player?.setVideoSurfaceView(c.surface) }
            }
        }
        startDiag(i, c)
        watchFrames(i, c)
        watchStall(i, c)
        if (!VavooResolver.matches(url)) {
            startSource(c, url, ua, ref)
            return
        }
                                                                                                                                
        resolveThenStart(i, c, g)
    }

    private fun resolveThenStart(i: Int, c: Cell, g: Int) {
        val src = c.src
        VavooResolver.cached(src)?.let {
            startSource(c, it, VavooResolver.UA_APP, VavooResolver.REFERER); return
        }
        VavooResolver.resolveAsync(src) { r ->
            handler.post {
                if (c.rgen != g || !c.loaded) return@post
                if (r != null) startSource(c, r, VavooResolver.UA_APP, VavooResolver.REFERER)
                else send(i, JSONObject().put("t", "er").put("c", -3).put("m", ObfuscatedText.get(25)))
            }
        }
    }

    private fun scheduleVavooRefresh(i: Int, c: Cell) {
        if (!VavooResolver.matches(c.src) || !c.loaded) return
        val g = ++c.refreshGen
        val task = object : Runnable {
            override fun run() {
                if (!c.loaded || c.refreshGen != g || cells.getOrNull(i) !== c) return
                val original = c.src
                                                                
                VavooResolver.resolveAsync(original) { fresh ->
                    if (fresh == null || fresh == c.url) {
                        handler.post {
                            if (c.loaded && c.refreshGen == g && c.src == original && cells.getOrNull(i) === c)
                                handler.postDelayed(this, if (fresh == null) 10_000L else 4 * 60 * 1000L)
                        }
                        return@resolveAsync
                    }
                                                                                                
                    VavooResolver.preflightAsync(fresh) { ready ->
                        handler.post {
                            if (!c.loaded || c.refreshGen != g || c.src != original || cells.getOrNull(i) !== c) return@post
                            if (ready) {
                                val p = c.player ?: return@post
                                val wasPlaying = p.playWhenReady
                                val live = p.isCurrentMediaItemLive
                                val pos = p.currentPosition
                                c.url = fresh; c.ua = VavooResolver.UA_APP; c.ref = VavooResolver.REFERER
                                p.setMediaSource(buildSource(c, c.kind))
                                if (!live && pos > 0L) p.seekTo(pos) else p.seekToDefaultPosition()
                                p.playWhenReady = wasPlaying
                                p.prepare()
                                handler.postDelayed(this, 4 * 60 * 1000L)
                            } else {
                                handler.postDelayed(this, 10_000L)
                            }
                        }
                    }
                }
            }
        }
        c.refreshTask = task
        handler.postDelayed(task, 4 * 60 * 1000L)
    }

    private fun startSource(c: Cell, url: String, ua: String, ref: String) {
        val p = c.player ?: return
        c.url = url; c.ua = ua; c.ref = ref
        p.setMediaSource(buildSource(c, c.kind))
        p.playWhenReady = true
        p.prepare()
        val i = cells.indexOf(c)
        if (i >= 0) scheduleVavooRefresh(i, c)
    }

    fun mute(i: Int, muted: Boolean) {
        val c = cell(i) ?: return
        c.muted = muted
        c.player?.volume = if (muted) 0f else 1f
    }

    fun stop(i: Int) {
        val c = cells.getOrNull(i) ?: return
        c.loaded = false; c.revealed = false; c.rgen++; c.wgen++; c.bgen++; c.sgen++; c.stgen++; c.refreshGen++
        c.refreshTask?.let { handler.removeCallbacks(it) }; c.refreshTask = null
        c.player?.let { it.stop(); it.clearMediaItems() }
        refresh(c)
    }

    fun stopAll() {
        handler.removeCallbacksAndMessages(null)
        for (i in 0 until MAX_CELLS) {
            val c = cells[i] ?: continue
            c.loaded = false; c.showWanted = false; c.refreshGen++
            c.refreshTask?.let { handler.removeCallbacks(it) }; c.refreshTask = null
            c.player?.release(); c.player = null
            c.holder.visibility = View.INVISIBLE
            root.removeView(c.holder)
            cells[i] = null
        }
    }

    private fun webOffX(): Int = (web.layoutParams as? ViewGroup.MarginLayoutParams)?.leftMargin ?: 0
    private fun webOffY(): Int = (web.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin ?: 0
                                                                                                    
    fun reapply() {
        for (c in cells) {
            if (c == null) continue
            val r = c.lastRect ?: continue
            val sx = if (r[4] > 0 && web.width > 0) web.width / r[4] else 1.0
            val sy = if (r[5] > 0 && web.height > 0) web.height / r[5] else 1.0
            val lp = c.holder.layoutParams as? FrameLayout.LayoutParams ?: continue
            val nx = (r[0] * sx).toInt() + webOffX(); val ny = (r[1] * sy).toInt() + webOffY()
            if (lp.leftMargin != nx || lp.topMargin != ny) { lp.leftMargin = nx; lp.topMargin = ny; c.holder.layoutParams = lp }
        }
    }

    fun rect(i: Int, x: Double, y: Double, w: Double, h: Double, iw: Double, ih: Double, show: Boolean) {
        val c = cell(i) ?: return
        c.lastRect = doubleArrayOf(x, y, w, h, iw, ih)
        val sx = if (iw > 0 && web.width > 0) web.width / iw else 1.0
        val sy = if (ih > 0 && web.height > 0) web.height / ih else 1.0
        val nx = (x * sx).toInt() + webOffX(); val ny = (y * sy).toInt() + webOffY()
        val nw = (w * sx).toInt().coerceAtLeast(0); val nh = (h * sy).toInt().coerceAtLeast(0)
        val lp = c.holder.layoutParams as FrameLayout.LayoutParams
        if (lp.leftMargin != nx || lp.topMargin != ny || lp.width != nw || lp.height != nh) {
            lp.gravity = Gravity.TOP or Gravity.START
            lp.leftMargin = nx; lp.topMargin = ny; lp.width = nw; lp.height = nh
            c.holder.layoutParams = lp
        }
        c.showWanted = show
        refresh(c)
        applyFit(c)
    }

                                                
    fun onHostStop() {
        for (c in cells) {
            val p = c?.player ?: continue
            c.resumeOnStart = c.loaded && p.playWhenReady
            if (c.resumeOnStart) p.playWhenReady = false
        }
    }
    fun onHostStart() {
        for (c in cells) {
            if (c != null && c.resumeOnStart) { c.player?.playWhenReady = true; c.resumeOnStart = false }
            if (c != null) handler.postDelayed({ if (c.loaded && !c.frameShown) reattach(c) }, 400)                                                      
        }
    }
    fun release() { stopAll() }

                                           
    private fun refresh(c: Cell) {
        val lp = c.holder.layoutParams
                                                                                                                               
                                                                                                                      
                                                                                                                                           
        val visible = c.loaded && lp.width > 0 && lp.height > 0 && (c.showWanted || !c.frameShown)
        c.holder.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    private fun applyFit(c: Cell) {
        val lp = c.holder.layoutParams
        val w = lp.width; val h = lp.height
        val vv = vview(c)
        val sl = vv.layoutParams as FrameLayout.LayoutParams
        var nw = ViewGroup.LayoutParams.MATCH_PARENT
        var nh = ViewGroup.LayoutParams.MATCH_PARENT
        if (c.ratio > 0f && w > 0 && h > 0) {                                        
            if (w.toFloat() / h > c.ratio) { nh = h; nw = (h * c.ratio).toInt() }
            else { nw = w; nh = (w / c.ratio).toInt() }
        }
        if (sl.width != nw || sl.height != nh) {
            sl.width = nw; sl.height = nh; sl.gravity = Gravity.CENTER
            vv.layoutParams = sl
        }
    }

    private fun vview(c: Cell): View = if (c.useTex) (c.tex ?: c.surface) else c.surface

    private fun setTexture(c: Cell, on: Boolean) {
        if (on == c.useTex) return
        val p = c.player ?: return
        c.useTex = on
        if (on) {
            val t = c.tex ?: TextureView(act).also {
                c.tex = it
                c.holder.addView(it, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
            }
            t.visibility = View.VISIBLE
            c.surface.visibility = View.GONE
            p.setVideoTextureView(t)
        } else {
            c.tex?.visibility = View.GONE
            c.surface.visibility = View.VISIBLE
            p.setVideoSurfaceView(c.surface)
        }
        applyFit(c)
    }

    private fun reattach(c: Cell) {
        val p = c.player ?: return
        try {
            val t = c.tex
            if (c.useTex && t != null) { p.clearVideoTextureView(t); p.setVideoTextureView(t) }
            else { p.clearVideoSurfaceView(c.surface); p.setVideoSurfaceView(c.surface) }
        } catch (_: Throwable) {}
        c.holder.requestLayout()
        refresh(c)
        applyFit(c)
    }

    private fun rebuildSoftware(i: Int, c: Cell) {
        val old = c.player ?: return
                                                                                      
                                                                          
        c.preferSw = true
        c.player = null
        old.release()
        val p = ensurePlayer(i, c)
        p.setMediaSource(buildSource(c, c.kind))
        p.playWhenReady = true
        p.prepare()
    }

                                                                                                                                                  
    private fun watchFrames(i: Int, c: Cell) {
        val g = ++c.wgen
        val r = object : Runnable {
            override fun run() {
                if (c.wgen != g || !c.loaded || c.frameShown) return
                val p = c.player
                if (p != null && c.hasVideo && p.playbackState == Player.STATE_READY && p.playWhenReady) {
                    val now = SystemClock.elapsedRealtime()
                    if (c.readySince == 0L) c.readySince = now
                    else {
                        val el = now - c.readySince
                        when {
                            c.frameFix == 0 && el > 2500 -> { c.frameFix = 1; c.readySince = now; reattach(c) }
                            c.frameFix == 1 && el > 3000 -> {
                                c.frameFix = 2; c.readySince = now
                                if (!c.useTex) { c.forceTex = true; setTexture(c, true) } else reattach(c)
                            }
                            c.frameFix == 2 && el > 3500 -> { c.frameFix = 3; c.readySince = now; rebuildSoftware(i, c) }
                        }
                    }
                } else c.readySince = 0L
                handler.postDelayed(this, 500)
            }
        }
        handler.postDelayed(r, 500)
    }

    private fun handleError(i: Int, c: Cell, e: PlaybackException) {
        val p = c.player ?: return
        c.lastErr = e.errorCodeName + (e.cause?.message?.let { ": " + it.take(70) } ?: "")
        if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) { p.seekToDefaultPosition(); p.prepare(); return }
        if (c.everReady && c.retries < MAX_SILENT_RETRIES) {
            c.retries++
            handler.postDelayed({ c.player?.let { it.prepare(); it.playWhenReady = true } }, 1500)
            return
        }
        if (!c.everReady && !c.vavooRetried && VavooResolver.matches(c.src)) {                                                                
            c.vavooRetried = true
            VavooResolver.invalidate(c.src)
            resolveThenStart(i, c, ++c.rgen)
            return
        }
        if (!c.everReady && !c.altTried && e.errorCode in 3000..3999) {                                                         
            c.altTried = true
            c.kind = if (c.kind == "hls") "raw" else "hls"
            p.setMediaSource(buildSource(c, c.kind))
            p.playWhenReady = true
            p.prepare()
            return
        }
        send(i, JSONObject().put("t", "er").put("c", e.errorCode).put("m", e.errorCodeName))
    }


                                                                                                                                      
    private fun stateName(s: Int) = when (s) {
        Player.STATE_IDLE -> "IDLE"; Player.STATE_BUFFERING -> "BUFFERING"
        Player.STATE_READY -> "READY"; Player.STATE_ENDED -> "ENDED"; else -> "?"
    }

                                                                                             
    private fun dbg(i: Int, s: String) {
        send(i, JSONObject().put("t", "dg").put("m", s))
    }

    private fun startDiag(i: Int, c: Cell) {
        val g = ++c.gen
        c.t0 = SystemClock.elapsedRealtime()
        c.lastErr = ""
        val r = object : Runnable {
            override fun run() {
                if (c.gen != g || !c.loaded || c.frameShown || c.revealed) return
                val sec = (SystemClock.elapsedRealtime() - c.t0) / 1000
                val st = c.player?.let { stateName(it.playbackState) } ?: "yok"
                val sf = if (c.useTex) {
                    if (c.tex?.isAvailable == true) "Texture var" else "Texture YOK"
                } else {
                    if (c.surface.holder.surface.isValid) "Surface var" else "Surface YOK"
                }
                dbg(i, st + " · " + sf + " · " + sec + "s" + (if (c.lastErr.isNotEmpty()) " · " + c.lastErr else ""))
                if (sec >= 30) { send(i, JSONObject().put("t", "er").put("c", -1).put("m", "zaman aşımı: $st yüzey $sf ${c.lastErr}")); return }
                handler.postDelayed(this, 1000)
            }
        }
        handler.post(r)
    }

                                                                                                  
    fun reject(i: Int, url: String) {
        dbg(i, "adres http değil: " + url.take(40))
        send(i, JSONObject().put("t", "er").put("c", -2).put("m", "bad url"))
    }

    private fun send(i: Int, j: JSONObject) {
        j.put("i", i)
        toJs("window.__umitGV&&window.__umitGV($j)")
    }
}
