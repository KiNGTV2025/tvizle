package com.umitm0d.tvizle

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import com.google.android.apps.auto.sdk.CarActivity

   
                                                             
                                                                                       
   
class UmitProjectionActivity : CarActivity() {
    private lateinit var host: FrameLayout
    private val handler = Handler(Looper.getMainLooper())
    private var tries = 0
    @Volatile private var projectionDestroyed = false

    private val attachRun = object : Runnable {
        override fun run() {
            if (projectionDestroyed) return
            val main = CarMainActivity.current
            if (main != null && main.attachToProjectionHost(host)) return
            if (tries++ < 80) handler.postDelayed(this, 250L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setIgnoreConfigChanges(-1)
        runCatching { carUiController.statusBarController.hideAppHeader() }
        runCatching { carUiController.menuController.hideMenuButton() }
        host = FrameLayout(this)
        host.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setContentView(host)

                                                                                       
        val launch = Intent(this, CarMainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { startActivity(launch) }
        handler.post(attachRun)
    }

    override fun onDestroy() {
        projectionDestroyed = true
        handler.removeCallbacks(attachRun)
        runCatching { CarMainActivity.current?.detachProjectionHost() }
        super.onDestroy()
    }
}
