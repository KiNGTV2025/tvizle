package com.umitm0d.tvizle

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager

/**
 * Araç ekranındaki sanal ekranda (VirtualDisplay) tam ekran çalışan pencere.
 * Android 11 sanal ekrana ETKİNLİK başlatmayı reddettiği için (SecurityException / Permission Denial),
 * MainActivity'nin arayüz kökü (WebView + video katmanları) etkinlik başlatılmadan bu pencereye yerleştirilir.
 * Kendi oluşturduğumuz özel (private) sanal ekranda Presentation penceresi ek izin gerektirmez.
 */
class CarPresentation(outer: Context, display: Display, private val content: View) : Presentation(outer, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.BLACK))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            setGravity(Gravity.TOP or Gravity.START)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        setContentView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        window?.decorView?.setPadding(0, 0, 0, 0)
    }
}
