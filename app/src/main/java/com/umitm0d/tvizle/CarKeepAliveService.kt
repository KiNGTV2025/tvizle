package com.umitm0d.tvizle

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder

   
                                                                                                                              
                                                                             
   
class CarKeepAliveService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(NotificationChannel(CH, "Araç oynatma", NotificationManager.IMPORTANCE_LOW))
            }
            @Suppress("DEPRECATION")
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else Notification.Builder(this)
            b.setSmallIcon(R.drawable.car_attr)
                .setContentTitle("ÜmitTV")
                .setContentText("Araç ekranında çalışıyor")
                .setOngoing(true)
            startForeground(ID, b.build())
        } catch (_: Throwable) {}
        return START_NOT_STICKY
    }

    companion object {
        private const val CH = "umitcar_keep"
        private const val ID = 7102
        fun start(c: Context) {
            runCatching {
                val i = Intent(c, CarKeepAliveService::class.java)
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
            }
        }
        fun stop(c: Context) { runCatching { c.stopService(Intent(c, CarKeepAliveService::class.java)) } }
    }
}
