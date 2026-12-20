package com.umitm0d.tvizle

import android.content.Context
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import java.io.File

                                                           
  
                                                                                                                 
                                                                                                                      
                                                                                                        
object MicAccessibility {
    const val ACTION_MIC_UP = "com.umitm0d.tvizle.MIC_KEY_UP"
    const val FG = "mic_fg"
    const val SVC = "mic_svc"

                                                                                                                                      
                                                                                    
    fun isTypingKey(e: KeyEvent): Boolean =
        e.deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD || e.isPrintingKey || e.unicodeChar != 0

    fun isMic(e: KeyEvent): Boolean {
        if (isTypingKey(e)) return false
        val c = e.keyCode
                                                                                                         
                                                                           
        if (c == KeyEvent.KEYCODE_SEARCH || c == KeyEvent.KEYCODE_VOICE_ASSIST ||
            c == KeyEvent.KEYCODE_ASSIST || c == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return true
        val sc = e.scanCode
        return sc == 217 || sc == 582 || sc == 583
    }

    fun writeFlag(ctx: Context, name: String, on: Boolean) {
        runCatching { File(ctx.filesDir, name).writeText(if (on) "1" else "0") }
    }
    fun readFlag(ctx: Context, name: String): Boolean =
        runCatching { File(ctx.filesDir, name).readText().trim() == "1" }.getOrDefault(false)

    fun writeForegroundFlag(ctx: Context, on: Boolean) {
        runCatching { File(ctx.filesDir, FG).writeText(if (on) SystemClock.elapsedRealtime().toString() else "0") }
    }
    fun readForegroundFlag(ctx: Context): Boolean = runCatching {
        val stamp = File(ctx.filesDir, FG).readText().trim().toLongOrNull() ?: return@runCatching false
        stamp > 0L && SystemClock.elapsedRealtime() - stamp in 0L..12_000L
    }.getOrDefault(false)
}
