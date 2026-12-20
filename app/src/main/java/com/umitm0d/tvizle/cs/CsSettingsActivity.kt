package com.umitm0d.tvizle.cs

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.StateListDrawable
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.plugins.Plugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

   
                                                                    
                                                                                              
   
class CsSettingsActivity : AppCompatActivity() {
    private var lastPlugin = ""
    private var resumed = false

    private class StopGuard : RuntimeException()

    companion object {
        private var guardActive = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
                                                                                                  
        super.onCreate(null)
        startGuard()
        title = "Eklenti ayarları"
        CsEngine.init(applicationContext)
        CsEngine.scope.launch {
            val list = CsEngine.settingsPlugins()
            withContext(Dispatchers.Main) { if (!isFinishing) show(list) }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        CommonActivity.activity = this
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    override fun onDestroy() {
        if (guardActive) Handler(Looper.getMainLooper()).post { throw StopGuard() }
        super.onDestroy()
    }

                                                                                        
    private fun startGuard() {
        if (guardActive) return
        guardActive = true
        Handler(Looper.getMainLooper()).post {
            while (true) {
                try {
                    Looper.loop()
                } catch (_: StopGuard) {
                    break
                } catch (t: Throwable) {
                    if (!resumed) { guardActive = false; throw t }                                            
                    report(t)
                }
            }
            guardActive = false
        }
    }

    private fun report(t: Throwable) {
        android.util.Log.e("CsSettings", "openSettings: $lastPlugin", t)
        val text = "Eklenti: $lastPlugin\n\n" + android.util.Log.getStackTraceString(t).take(3000)
        runCatching {
            AlertDialog.Builder(this)
                .setTitle("Ayar açılamadı")
                .setMessage(text)
                .setPositiveButton("Kopyala") { _, _ ->
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("hata", text))
                }
                .setNegativeButton("Kapat", null)
                .show()
        }
    }

    private fun show(list: List<Pair<String, Plugin>>) {
        if (list.isEmpty()) {
            setContentView(TextView(this).apply {
                text = "Ayarı olan kurulu eklenti yok."
                textSize = 18f
                setPadding(48, 48, 48, 48)
            })
            return
        }
        val view = ListView(this)
        view.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, list.map { it.first })
                                                                                                     
        view.selector = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), ColorDrawable(Color.argb(110, 255, 176, 32)))
            addState(intArrayOf(android.R.attr.state_selected), ColorDrawable(Color.argb(110, 255, 176, 32)))
            addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(Color.argb(90, 255, 176, 32)))
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        }
        view.setDrawSelectorOnTop(false)
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        view.setOnItemClickListener { _, _, i, _ ->
            lastPlugin = list[i].first
            try {
                list[i].second.openSettings?.invoke(this)
            } catch (t: Throwable) {
                report(t)
            }
        }
        setContentView(view)
        view.requestFocus()
        view.setSelection(0)
    }
}
