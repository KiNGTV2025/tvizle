package com.umitm0d.tvizle

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.net.Uri
import android.os.Build

/**
 * Android TV ana ekranındaki "Sıradaki / Devam et" satırına (Watch Next) kayıt ekler.
 * Tüm çağrılar try/catch içindedir: sağlayıcı yoksa (telefon, eski TV) sessizce atlanır, uygulama etkilenmez.
 * Derin bağlantı: umittv://play?q=...  (MainActivity.extractExternalQuery zaten işliyor).
 */
object WatchNext {
    const val KIND_VOD = "vod"
    const val KIND_LIVE = "live"
    private const val RESUME_QUERY = "kaldığım yerden devam"

    /** Saf mantık (birim testli): ilerleme yüzdesi 0..100, bilinmiyorsa -1. */
    fun percent(posMs: Long, durMs: Long): Int {
        if (durMs <= 0L || posMs < 0L) return -1
        return ((posMs * 100) / durMs).toInt().coerceIn(0, 100)
    }

    /** Bitmeye yakın (%95+) ya da hiç başlamamış (<5 sn) içerik "devam et" satırında gösterilmez. */
    fun shouldShow(posMs: Long, durMs: Long): Boolean {
        if (posMs < 5_000L) return false
        val p = percent(posMs, durMs)
        return p < 0 || p < 95
    }

    /** VOD için "kaldığım yerden devam" (sayfa son izlenen içeriği açar), canlı için kanal adı. */
    fun deepLink(kind: String, title: String): Uri {
        val q = if (kind == KIND_VOD) RESUME_QUERY else title
        return Uri.Builder().scheme("umittv").authority("play").appendQueryParameter("q", q).build()
    }

    /** Aynı içerik güncellenir, çoğalmaz. */
    fun providerId(kind: String, title: String): String =
        "umittv:" + kind + ":" + title.trim().lowercase().take(80)

    fun publish(ctx: Context, kind: String, title: String, subtitle: String, posterUrl: String, posMs: Long, durMs: Long) {
        if (Build.VERSION.SDK_INT < 26) return
        if (title.isBlank()) return
        val id = providerId(kind, title)
        try {
            if (!shouldShow(posMs, durMs)) { remove(ctx, kind, title); return }
            val intent = Intent(Intent.ACTION_VIEW, deepLink(kind, title)).setPackage(ctx.packageName)
            val v = ContentValues().apply {
                put(TvContract.WatchNextPrograms.COLUMN_TYPE,
                    if (kind == KIND_VOD) TvContract.WatchNextPrograms.TYPE_MOVIE else TvContract.WatchNextPrograms.TYPE_CLIP)
                put(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, System.currentTimeMillis())
                put(TvContract.WatchNextPrograms.COLUMN_TITLE, title.take(120))
                if (subtitle.isNotBlank()) put(TvContract.WatchNextPrograms.COLUMN_SHORT_DESCRIPTION, subtitle.take(200))
                if (posterUrl.startsWith("http")) {
                    put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, posterUrl)
                    put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.WatchNextPrograms.ASPECT_RATIO_2_3)
                }
                put(TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, id)
                put(TvContract.WatchNextPrograms.COLUMN_INTENT_URI, intent.toUri(Intent.URI_INTENT_SCHEME))
                if (durMs > 0L) {
                    put(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS, durMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                    put(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, posMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                }
            }
            val existing = findRowId(ctx, id)
            if (existing >= 0) {
                ctx.contentResolver.update(ContentUris.withAppendedId(TvContract.WatchNextPrograms.CONTENT_URI, existing), v, null, null)
            } else {
                ctx.contentResolver.insert(TvContract.WatchNextPrograms.CONTENT_URI, v)
            }
        } catch (_: Throwable) { /* sağlayıcı yok / izin yok: sessizce geç */ }
    }

    fun remove(ctx: Context, kind: String, title: String) {
        if (Build.VERSION.SDK_INT < 26) return
        try {
            val row = findRowId(ctx, providerId(kind, title))
            if (row >= 0) ctx.contentResolver.delete(ContentUris.withAppendedId(TvContract.WatchNextPrograms.CONTENT_URI, row), null, null)
        } catch (_: Throwable) {}
    }

    private fun findRowId(ctx: Context, providerId: String): Long {
        val proj = arrayOf(TvContract.WatchNextPrograms._ID, TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID)
        ctx.contentResolver.query(TvContract.WatchNextPrograms.CONTENT_URI, proj, null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == providerId) return c.getLong(0)
        }
        return -1L
    }
}
