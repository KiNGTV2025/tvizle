package com.umitm0d.tvizle

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import org.json.JSONArray

/** TV için hafif canlı yayın ekranı: kategoriler | kanallar | önizleme. */
class TvFastActivity : Activity() {
    class Channel(val name: String, val group: String, val url: String, val ua: String, val ref: String,
                  val kind: Int, val key: String, val epg: String, val fav: Boolean) {
        val label get() = if (epg.isBlank()) clean(name) else "${clean(name)}\n${clean(epg)}"
    }

    companion object {
        @Volatile var channels: List<Channel> = emptyList()
        private var lastUrl = ""
        private val EMOJI = Regex("[\\p{So}\\x{1F3FB}-\\x{1F3FF}\\x{FE0F}\\x{200D}\\x{20E3}]")
        private val SPACES = Regex("\\s{2,}")
        fun clean(s: String) = s.replace(EMOJI, " ").replace(SPACES, " ").trim()
        /** Film, dizi, DRM ve özel çözümleme isteyen yayınlar web oynatıcısında açılır. */
        var handOff: ((Int, String) -> Unit)? = null

        fun load(json: String) {
            val a = JSONArray(json)
            channels = List(a.length()) { i ->
                val c = a.getJSONArray(i)
                Channel(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4),
                    c.getInt(5), c.getString(6), c.getString(7), c.getInt(8) == 1)
            }
        }
    }

    private lateinit var cats: ListView
    private lateinit var list: ListView
    private lateinit var view: PlayerView
    private lateinit var title: TextView
    private var player: ExoPlayer? = null
    private var shown: List<Channel> = emptyList()
    private var playing: Channel? = null
    private var full = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (channels.isEmpty()) { finish(); return }
        cats = ListView(this)
        list = ListView(this)
        view = PlayerView(this).apply { useController = false; isFocusable = false }
        title = TextView(this).apply { setTextColor(Color.WHITE); textSize = 20f; setPadding(16, 16, 16, 16) }
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(title, LinearLayout.LayoutParams(-1, -2))
        }
        setContentView(LinearLayout(this).apply {
            setBackgroundColor(Color.rgb(11, 18, 30))
            addView(cats, LinearLayout.LayoutParams(0, -1, 25f))
            addView(list, LinearLayout.LayoutParams(0, -1, 35f))
            addView(right, LinearLayout.LayoutParams(0, -1, 40f))
        })

        val groups = listOf(SEARCH, FAVS) + channels.map { it.group }.distinct()
        val kinds = channels.associate { it.group to it.kind }
        cats.adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_activated_1, groups) {
            override fun getView(i: Int, old: View?, parent: android.view.ViewGroup): View {
                val row = super.getView(i, old, parent) as TextView
                val g = groups[i]
                row.text = clean(g)
                val icon = when {
                    g == SEARCH -> R.drawable.ic_fast_search
                    g == FAVS -> R.drawable.ic_fast_star
                    kinds[g] == 1 -> R.drawable.ic_fast_film
                    kinds[g] == 2 -> R.drawable.ic_fast_series
                    else -> R.drawable.ic_fast_tv
                }
                row.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
                row.compoundDrawablePadding = 16
                return row
            }
        }
        cats.choiceMode = ListView.CHOICE_MODE_SINGLE
        cats.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, i: Int, id: Long) = showGroup(groups[i])
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        cats.setOnItemClickListener { _, _, i, _ ->
            if (groups[i] == SEARCH) askSearch() else { showGroup(groups[i]); list.requestFocus() }
        }
        list.setOnItemClickListener { _, _, i, _ ->
            val c = shown[i]
            if (c.url.isBlank()) open(c) else if (playing === c) setFull(true) else play(c)
        }

        val start = channels.firstOrNull { it.url.isNotBlank() && it.url == lastUrl } ?: channels[0]
        val g = groups.indexOf(start.group)
        cats.setSelection(g); cats.setItemChecked(g, true)
        showGroup(start.group)
        list.setSelection(shown.indexOf(start))
        list.requestFocus()
        playing = start.takeIf { it.url.isNotBlank() }
    }

    private val SEARCH = "Ara"
    private val FAVS = "Favoriler"

    private fun open(c: Channel) {
        handOff?.invoke(c.kind, c.key)
        finish()
    }

    private fun askSearch() {
        val input = EditText(this).apply { isSingleLine = true }
        android.app.AlertDialog.Builder(this).setTitle(SEARCH).setView(input)
            .setPositiveButton(SEARCH) { _, _ ->
                val q = input.text.toString().trim()
                if (q.length >= 2) {
                    group = null
                    fill(channels.filter { it.name.contains(q, ignoreCase = true) })
                    list.requestFocus()
                }
            }.show()
    }

    private fun fill(items: List<Channel>) {
        shown = items
        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, items.map { it.label })
    }

    private var group: String? = null
    private fun showGroup(g: String) {
        cats.setItemChecked(cats.selectedItemPosition.coerceAtLeast(0), true)
        if (g == group) return
        group = g
        fill(when (g) {
            SEARCH -> emptyList()
            FAVS -> channels.filter { it.fav }
            else -> channels.filter { it.group == g }
        })
    }

    private fun play(c: Channel) {
        playing = c
        lastUrl = c.url
        title.text = c.label
        player?.release()
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        if (c.ua.isNotBlank()) http.setUserAgent(c.ua)
        if (c.ref.isNotBlank()) http.setDefaultRequestProperties(mapOf("Referer" to c.ref))
        val renderers = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(http))
            .build().also {
                view.player = it
                it.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        open(c)
                    }
                })
                it.setMediaItem(MediaItem.fromUri(c.url))
                it.prepare()
                it.playWhenReady = true
            }
    }

    private fun setFull(on: Boolean) {
        full = on
        val v = if (on) View.GONE else View.VISIBLE
        cats.visibility = v; list.visibility = v; title.visibility = v
        if (!on) list.requestFocus()
    }

    private fun zap(step: Int) {
        val at = shown.indexOf(playing)
        if (at < 0) return
        val i = (at + step + shown.size) % shown.size
        list.setSelection(i)
        if (shown[i].url.isBlank()) { open(shown[i]); return }
        play(shown[i])
        Toast.makeText(this, clean(shown[i].name), Toast.LENGTH_SHORT).show()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        val k = e.keyCode
        if (full) {
            val step = when (k) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> 1
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> -1
                else -> 0
            }
            if (step != 0) { if (down && e.repeatCount == 0) zap(step); return true }
            if (k == KeyEvent.KEYCODE_BACK) { if (!down) setFull(false); return true }
            return super.dispatchKeyEvent(e)
        }
        if (down && k == KeyEvent.KEYCODE_DPAD_RIGHT && cats.hasFocus()) { list.requestFocus(); return true }
        if (down && k == KeyEvent.KEYCODE_DPAD_LEFT && list.hasFocus()) { cats.requestFocus(); return true }
        return super.dispatchKeyEvent(e)
    }

    override fun onStart() { super.onStart(); playing?.let { play(it) } }

    override fun onStop() {
        super.onStop()
        view.player = null
        player?.release()
        player = null
    }
}
