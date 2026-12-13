package com.umitm0d.tvizle

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Araç ekranı (HizliTV düzeni): solda kanal listesi, sağda video. Görünümler araç penceresinin bağlamıyla
 * oluşturulur. Yayın motoru yine sayfadır; liste sayfadan okunur, seçim playIdx ile oynatılır.
 * Videoya dokununca liste gizlenir/gösterilir.
 */
class CarTvPanel(private val ctx: Context) : LinearLayout(ctx) {
    private val handler = Handler(Looper.getMainLooper())
    private val names = ArrayList<String>()
    private var current = -1
    private val list = ListView(ctx)
    private val info = TextView(ctx)
    val surface = SurfaceView(ctx)

    private val adapter = object : ArrayAdapter<String>(ctx, 0, names) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val t = (convertView as? TextView) ?: TextView(ctx).apply {
                textSize = 20f
                setTextColor(Color.WHITE)
                setPadding(24, 22, 16, 22)
                maxLines = 1
            }
            t.text = "${position + 1}   ${names[position]}"
            t.setBackgroundColor(if (position == current) Color.parseColor("#B91C1C") else Color.TRANSPARENT)
            return t
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 3000L)
        }
    }

    init {
        orientation = LinearLayout.HORIZONTAL
        setBackgroundColor(Color.BLACK)

        val left = FrameLayout(ctx)
        left.setBackgroundColor(Color.parseColor("#14141C"))
        list.adapter = adapter
        info.setTextColor(Color.WHITE)
        info.textSize = 18f
        info.gravity = Gravity.CENTER
        info.text = "Kanal listesi yükleniyor…"
        left.addView(list, FrameLayout.LayoutParams(-1, -1))
        left.addView(info, FrameLayout.LayoutParams(-1, -1))
        addView(left, LinearLayout.LayoutParams(0, -1, 34f))

        val video = FrameLayout(ctx)
        surface.setZOrderMediaOverlay(true)
        video.addView(surface, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        // 16:9 oranını koru
        video.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val w = v.width
            val h = v.height
            if (w > 0 && h > 0) {
                val sw = minOf(w, h * 16 / 9)
                val sh = sw * 9 / 16
                val lp = surface.layoutParams as FrameLayout.LayoutParams
                if (lp.width != sw || lp.height != sh) {
                    lp.width = sw
                    lp.height = sh
                    v.post { surface.layoutParams = lp }
                }
            }
        }
        video.setOnClickListener {
            left.visibility = if (left.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        addView(video, LinearLayout.LayoutParams(0, -1, 66f))

        list.setOnItemClickListener { _, _, pos, _ ->
            current = pos
            adapter.notifyDataSetChanged()
            CarMainActivity.current?.carJs("try{playIdx($pos)}catch(e){}")
        }
    }

    private fun refresh() {
        val main = CarMainActivity.current ?: return
        val js = "(function(){try{return JSON.stringify({i:curIdx,n:channels.map(function(c){return c.name||''})})}" +
            "catch(e){return ''}})()"
        main.carJs(js) { raw ->
            runCatching {
                val o = JSONObject(JSONTokener(raw).nextValue() as String)
                val arr: JSONArray = o.getJSONArray("n")
                val fresh = List(arr.length()) { arr.getString(it) }
                val idx = o.optInt("i", -1)
                if (fresh != names || idx != current) {
                    val first = names.isEmpty()
                    names.clear()
                    names.addAll(fresh)
                    current = idx
                    adapter.notifyDataSetChanged()
                    if (first && idx >= 0) list.setSelection(idx)
                }
                info.visibility = if (names.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        NativeVideo.useCarSurface(surface)
        handler.post(poll)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(poll)
        NativeVideo.useCarSurface(null)
        super.onDetachedFromWindow()
    }
}
