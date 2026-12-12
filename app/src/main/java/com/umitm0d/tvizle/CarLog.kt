package com.umitm0d.tvizle

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 28.5: Araç (Navigasyon) girişi için görünür günlük. Android Auto host'u hata ekranı gösterdiğinde uygulama
 * çökmediği için CrashReporter rapor yazmıyor; bu dosya her aşamayı ve hatayı Download/Ümittv/umit-car-log.txt
 * içine ekler (Android 10+ MediaStore, ek izin gerekmez).
 */
object CarLog {
    private const val NAME = "umit-car-log.txt"
    private var uri: Uri? = null
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun w(ctx: Context, msg: String, t: Throwable? = null) {
        Log.i("UmitCar", msg, t)
        runCatching {
            val app = ctx.applicationContext
            val line = fmt.format(Date()) + " " + msg + (if (t != null) "\n" + t.stackTraceToString().take(3500) else "") + "\n"
            if (Build.VERSION.SDK_INT >= 29) {
                val r = app.contentResolver
                var u = uri
                if (u == null) {
                    // Önceki oturumdan kalan aynı adlı dosya varsa yeniden kullan
                    r.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID),
                        MediaStore.MediaColumns.DISPLAY_NAME + "=?", arrayOf(NAME), null)?.use { c ->
                        if (c.moveToFirst()) u = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0))
                    }
                    if (u == null) {
                        val v = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, NAME)
                            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Ümittv")
                        }
                        u = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
                    }
                    uri = u
                }
                u?.let { r.openOutputStream(it, "wa")?.use { o -> o.write(line.toByteArray()) } }
            }
        }
    }
}
