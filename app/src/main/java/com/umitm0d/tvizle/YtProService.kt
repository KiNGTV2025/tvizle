package com.umitm0d.tvizle

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import java.net.URL

   
                                                                    
                                                                                      
                                      
   
class YtProService : Service() {
    private var session: MediaSession? = null
    private var art: Bitmap? = null
    private var artUrl: String? = null
    private var title = ""
    private var sub = ""
    private var duration = 0L

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(CH, "Background Play", NotificationManager.IMPORTANCE_LOW))
        }
        session = MediaSession(this, "YTPROMediaSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = send("PLAY_ACTION")
                override fun onPause() = send("PAUSE_ACTION")
                override fun onSkipToNext() = send("NEXT_ACTION")
                override fun onSkipToPrevious() = send("PREV_ACTION")
                override fun onSeekTo(pos: Long) { send("SEEKTO", pos) }
            })
            isActive = true
        }
    }

    private fun send(name: String, pos: Long = 0L) {
        sendBroadcast(Intent(ACTION).setPackage(packageName).putExtra("actionname", name).putExtra("pos", pos))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent != null) {
            val icon = intent.getStringExtra("icon") ?: ""
            title = intent.getStringExtra("title") ?: title
            sub = intent.getStringExtra("subtitle") ?: sub
            duration = intent.getLongExtra("duration", duration)
            val pos = intent.getLongExtra("currentPosition", 0L)
            val action = intent.getStringExtra("action") ?: "play"
            if (icon.isNotEmpty() && icon != artUrl) {
                artUrl = icon
                Thread {
                    try {
                        val b = BitmapFactory.decodeStream(URL(icon).openStream())
                        if (b != null) { art = b; update(pos, action) }
                    } catch (_: Throwable) {}
                }.start()
            }
            update(pos, action, first = true)
        }
        return START_NOT_STICKY
    }

    private fun update(posSec: Long, action: String, first: Boolean = false) {
        val s = session ?: return
        try {
            val md = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, sub)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, "YT PRO")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, duration * 1000)
            art?.let { md.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
            s.setMetadata(md.build())
            val st = when (action) { "pause" -> PlaybackState.STATE_PAUSED; "buffer" -> PlaybackState.STATE_BUFFERING; else -> PlaybackState.STATE_PLAYING }
            s.setPlaybackState(PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO)
                .setState(st, posSec * 1000, if (st == PlaybackState.STATE_PLAYING) 1f else 0f).build())
            val playing = st != PlaybackState.STATE_PAUSED
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else @Suppress("DEPRECATION") Notification.Builder(this)
            b.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title).setContentText(sub)
                .setLargeIcon(art)
                .setOngoing(playing)
                .setContentIntent(PendingIntent.getActivity(this, 0,
                    Intent(this, YouTubeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                    PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)))
                .addAction(android.R.drawable.ic_media_previous, "Previous", pi("PREV_ACTION", 1))
                .addAction(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (playing) "Pause" else "Play", pi(if (playing) "PAUSE_ACTION" else "PLAY_ACTION", 2))
                .addAction(android.R.drawable.ic_media_next, "Next", pi("NEXT_ACTION", 3))
                .setStyle(Notification.MediaStyle().setMediaSession(s.sessionToken).setShowActionsInCompactView(0, 1, 2))
            startForeground(ID, b.build())
        } catch (_: Throwable) {}
    }

    private fun pi(name: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(this, code, Intent(ACTION).setPackage(packageName).putExtra("actionname", name),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0))

    override fun onDestroy() {
        try { session?.release() } catch (_: Throwable) {}
        session = null
        super.onDestroy()
    }

    companion object {
        const val ACTION = "TRACKS_TRACKS"
        private const val CH = "Media"
        private const val ID = 4107
    }
}
