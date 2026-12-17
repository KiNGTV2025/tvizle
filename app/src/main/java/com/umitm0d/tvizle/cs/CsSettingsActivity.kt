package com.umitm0d.tvizle.cs

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.plugins.Plugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Eklentilerin kendi ayar pencerelerini (Plugin.openSettings) açar.
 * Eklentiler Context'i AppCompatActivity'ye çevirdiği için ayrı bir AppCompat ekranı gerekir.
 */
class CsSettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Eklenti ayarları"
        CsEngine.init(applicationContext)
        CsEngine.scope.launch {
            val list = CsEngine.settingsPlugins()
            withContext(Dispatchers.Main) { if (!isFinishing) show(list) }
        }
    }

    override fun onResume() {
        super.onResume()
        CommonActivity.activity = this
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
        view.setOnItemClickListener { _, _, i, _ ->
            try {
                list[i].second.openSettings?.invoke(this)
            } catch (t: Throwable) {
                android.util.Log.e("CsSettings", "openSettings", t)
                Toast.makeText(this, "Ayar açılamadı: ${t.javaClass.simpleName}: ${t.message}", Toast.LENGTH_LONG).show()
            }
        }
        setContentView(view)
        view.requestFocus()
    }
}
