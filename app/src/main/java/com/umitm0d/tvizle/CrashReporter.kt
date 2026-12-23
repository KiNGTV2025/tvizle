package com.umitm0d.tvizle

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.content.ContentValues
import android.provider.MediaStore
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

                                                                                                    
object CrashReporter {
    private const val ENDPOINT = "https://sorun.umittv.workers.dev/report"
    private const val SESSION = "umit_crash_session.json"
    private const val PENDING = "umit_crash_pending.json"
    private const val MAX_EVENTS = 180
    private const val MEMBER_PREFS = "umit_crash_member"
    private const val MEMBER_FILE = "umit_crash_member.json"
    private val lock = Any()

    private fun cleanMember(value: String?, max: Int): String =
        (value ?: "").replace(Regex("[\\u0000-\\u001F]"), " ").trim().take(max)

    private fun savedMember(ctx: Context): JSONObject? {
                                                                                                        
        val p = ctx.getSharedPreferences(MEMBER_PREFS, Context.MODE_PRIVATE)
        val fromPrefs = runCatching {
            val uid = p.getString("uid", "").orEmpty()
            if (uid.isBlank()) null else JSONObject()
                .put("uid", uid)
                .put("username", p.getString("username", "-") ?: "-")
                .put("package", p.getString("package", "-") ?: "-")
                .put("status", p.getString("status", "Bilinmiyor") ?: "Bilinmiyor")
        }.getOrNull()
        if (fromPrefs != null) return fromPrefs
        return runCatching {
            val f = file(ctx, MEMBER_FILE)
            if (!f.exists()) null else JSONObject(f.readText()).takeIf { it.optString("uid").isNotBlank() }
        }.getOrNull()
    }

                                                                                             
    fun setMemberIdentity(ctx: Context, uid: String, username: String, memberPackage: String, status: String) {
        val safeUid = cleanMember(uid, 128)
        if (safeUid.isBlank()) return
        val safeName = cleanMember(username, 100).ifBlank { "-" }
        val safePackage = cleanMember(memberPackage, 100).ifBlank { "-" }
        val safeStatus = cleanMember(status, 60).ifBlank { "Bilinmiyor" }
        synchronized(lock) {
            runCatching {
                val member = JSONObject()
                    .put("uid", safeUid).put("username", safeName)
                    .put("package", safePackage).put("status", safeStatus)
                                                                                                                  
                val committed = ctx.getSharedPreferences(MEMBER_PREFS, Context.MODE_PRIVATE).edit()
                    .putString("uid", safeUid).putString("username", safeName)
                    .putString("package", safePackage).putString("status", safeStatus).commit()
                if (committed) file(ctx, MEMBER_FILE).writeText(member.toString(), Charsets.UTF_8)
                val f = file(ctx, SESSION)
                if (f.exists()) {
                    val j = JSONObject(f.readText()).put("member", savedMember(ctx))
                    f.writeText(j.toString())
                }
            }
        }
    }

                                                                                                  
    fun setMembershipVerification(ctx: Context, state: String, detail: String, uid: String) {
        val safeState = state.takeIf { it in setOf("pending", "verified", "denied", "unverified", "no_login") } ?: "unverified"
        val safeDetail = cleanMember(detail, 240)
        val safeUid = cleanMember(uid, 128)
        synchronized(lock) {
            runCatching {
                val committed = ctx.getSharedPreferences(MEMBER_PREFS, Context.MODE_PRIVATE).edit()
                    .putString("verification_state", safeState)
                    .putString("verification_detail", safeDetail)
                    .putString("verification_uid", safeUid)
                    .commit()
                if (committed) {
                    val f = file(ctx, SESSION)
                    if (f.exists()) {
                        val j = JSONObject(f.readText())
                            .put("membershipVerificationState", safeState)
                            .put("membershipVerificationDetail", safeDetail)
                            .put("membershipVerificationUid", safeUid)
                        f.writeText(j.toString())
                    }
                }
            }
        }
    }

    fun clearMemberIdentity(ctx: Context) {
        synchronized(lock) {
            runCatching {
                ctx.getSharedPreferences(MEMBER_PREFS, Context.MODE_PRIVATE).edit()
                    .clear().putString("verification_state", "no_login")
                    .putString("verification_detail", "Üyelik oturumu bulunamadı")
                    .putString("verification_uid", "").commit()
                file(ctx, MEMBER_FILE).delete()
                val f = file(ctx, SESSION)
                if (f.exists()) f.writeText(JSONObject(f.readText())
                    .put("member", JSONObject.NULL)
                    .put("membershipVerificationState", "no_login")
                    .put("membershipVerificationDetail", "Üyelik oturumu bulunamadı")
                    .put("membershipVerificationUid", "").toString())
            }
        }
    }

    private fun file(ctx: Context, name: String) = File(ctx.filesDir, name)

                                                                                           
    private fun baseSession(ctx: Context): JSONObject {
        val now = System.currentTimeMillis()
        val appVersion = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?" }.getOrDefault("?")
        val webViewVersion = runCatching {
            if (Build.VERSION.SDK_INT >= 26) WebView.getCurrentWebViewPackage()?.versionName ?: "?" else "?"
        }.getOrDefault("?")
        val ram = runCatching {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo(); am.getMemoryInfo(mi)
            "boş ${mi.availMem / 1048576} MB / toplam ${mi.totalMem / 1048576} MB"
        }.getOrDefault("bilgi alınamadı")
        return JSONObject()
            .put("appName", "ÜMİT TV")
            .put("appVersion", appVersion)
            .put("deviceModel", runCatching { Build.MODEL }.getOrDefault("?").ifBlank { "?" })
            .put("manufacturer", runCatching { Build.MANUFACTURER }.getOrDefault("?").ifBlank { "?" })
            .put("androidVersion", runCatching { "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})" }.getOrDefault("?"))
            .put("webViewVersion", webViewVersion)
            .put("ram", ram)
            .put("startedAt", now)
            .put("stage", "application_start")
            .put("member", runCatching { savedMember(ctx) }.getOrNull() ?: JSONObject.NULL)
            .put("memberIdentityState", if (runCatching { savedMember(ctx)?.optString("uid").orEmpty().isNotBlank() }.getOrDefault(false)) "saved_identity_available" else "waiting_for_web_membership_sync")
            .put("membershipVerificationState", ctx.getSharedPreferences(MEMBER_PREFS, Context.MODE_PRIVATE).getString("verification_state", "not_checked") ?: "not_checked")
            .put("membershipVerificationDetail", ctx.getSharedPreferences(MEMBER_PREFS, Context.MODE_PRIVATE).getString("verification_detail", "") ?: "")
            .put("membershipVerificationUid", ctx.getSharedPreferences(MEMBER_PREFS, Context.MODE_PRIVATE).getString("verification_uid", "") ?: "")
            .put("events", JSONArray())
            .put("state", "running")
    }

    private fun writeJson(ctx: Context, name: String, json: JSONObject) {
        val target = file(ctx, name)
        val temp = File(ctx.filesDir, "$name.tmp")
        temp.writeText(json.toString(), Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            target.writeText(json.toString(), Charsets.UTF_8)
            temp.delete()
        }
    }

                                                                                                                
    private fun savePublicReport(ctx: Context, report: JSONObject) {
        runCatching {
            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
                .format(java.util.Date(report.optLong("detectedAt", System.currentTimeMillis())))
            val name = "umit-crash-$stamp.txt"
            val body = buildString {
                appendLine("ÜMİT TV - OTOMATİK HATA RAPORU")
                appendLine("Oluşturulma: $stamp")
                appendLine("----------------------------------------")
                append(report.toString(2))
                appendLine()
            }
            if (Build.VERSION.SDK_INT >= 29) {
                val resolver = ctx.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Ümittv")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("MediaStore rapor dosyası oluşturulamadı")
                resolver.openOutputStream(uri, "w")!!.bufferedWriter(Charsets.UTF_8).use { it.write(body) }
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Ümittv")
                if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("Download/Ümittv oluşturulamadı")
                File(dir, name).writeText(body, Charsets.UTF_8)
            }
        }
    }


    /** Writes a plain-text diagnostic trail to Downloads/Ümittv/Ümittvlog.txt and app-private storage. */
    fun appendOnvoLog(ctx: Context, tag: String, detail: String = "") {
        val line = "${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())} [$tag] ${maskSite(cleanMember(detail, 1200))}\n"
        synchronized(lock) {
            runCatching {
                val local = file(ctx, "Ümittvlog.txt")
                if (local.exists() && local.length() > 1024L * 1024L) {
                    val old = File(ctx.filesDir, "Ümittvlog.old.txt")
                    local.copyTo(old, overwrite = true); local.writeText("-- log rotated --\n")
                }
                local.appendText(line, Charsets.UTF_8)
            }
            if (Build.VERSION.SDK_INT >= 29) runCatching {
                val resolver = ctx.contentResolver
                val relative = Environment.DIRECTORY_DOWNLOADS + "/Ümittv/"
                val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val projection = arrayOf(android.provider.MediaStore.MediaColumns._ID)
                val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
                var uri: android.net.Uri? = null
                resolver.query(collection, projection, selection, arrayOf("Ümittvlog.txt", relative), null)?.use { c ->
                    if (c.moveToFirst()) uri = android.content.ContentUris.withAppendedId(collection, c.getLong(0))
                }
                if (uri == null) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, "Ümittvlog.txt")
                        put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                    }
                    uri = resolver.insert(collection, values)
                }
                uri?.let { resolver.openOutputStream(it, "wa")?.bufferedWriter(Charsets.UTF_8)?.use { w -> w.append(line) } }
            }
        }
    }

    fun begin(ctx: Context) {
        synchronized(lock) {
                                                                                                       
            runCatching {
                val old = file(ctx, SESSION)
                if (old.exists()) {
                    val previous = runCatching { JSONObject(old.readText()) }.getOrNull()
                    if (previous != null && previous.optString("state") == "running" && !file(ctx, PENDING).exists()) {
                        previous.put("error", "Uygulama önceki oturumda beklenmedik şekilde kapandı veya sistem tarafından sonlandırıldı")
                        previous.put("failureType", "unexpected_process_exit")
                        previous.put("detectedAt", System.currentTimeMillis())
                        val priorMember = runCatching { savedMember(ctx) }.getOrNull()
                        val reportMember = previous.optJSONObject("member")
                        if ((reportMember == null || reportMember.optString("uid").isBlank()) && priorMember != null) previous.put("member", priorMember)
                        previous.put("memberIdentityState", if (previous.optJSONObject("member")?.optString("uid").orEmpty().isNotBlank()) "saved_identity_attached" else "no_identity_was_saved_before_this_startup")
                        writeJson(ctx, PENDING, previous)
                        savePublicReport(ctx, previous)
                    }
                }
                val session = baseSession(ctx)
                writeJson(ctx, SESSION, session)
            }
        }
        appendOnvoLog(ctx, "APP_START", "model=${Build.MANUFACTURER} ${Build.MODEL}; android=${Build.VERSION.RELEASE}; sdk=${Build.VERSION.SDK_INT}; app=${runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()}")
        uploadPending(ctx)
    }

    fun event(ctx: Context, stage: String, detail: String = "") {
        appendOnvoLog(ctx, stage, detail)
        synchronized(lock) {
            runCatching {
                val f = file(ctx, SESSION)
                val j = if (f.exists()) runCatching { JSONObject(f.readText()) }.getOrNull() ?: baseSession(ctx) else baseSession(ctx)
                j.put("stage", stage)
                val events = j.optJSONArray("events") ?: JSONArray()
                events.put("${System.currentTimeMillis()} $stage ${maskSite(detail).take(700)}")
                while (events.length() > MAX_EVENTS) events.remove(0)
                j.put("events", events)
                f.writeText(j.toString())
            }
        }
    }

    fun javascriptError(ctx: Context, message: String) = event(ctx, "javascript_error", message)
    fun rendererGone(ctx: Context, crashed: Boolean, priority: Int, url: String?) {
        @Suppress("NAME_SHADOWING") val url = url?.let { maskSite(it) }
        synchronized(lock) {
            runCatching {
                val f = file(ctx, SESSION)
                val j = if (f.exists()) runCatching { JSONObject(f.readText()) }.getOrNull() ?: baseSession(ctx) else baseSession(ctx)
                j.put("stage", "webview_renderer_gone")
                j.put("error", "WebView renderer sonlandı; crashed=$crashed priority=$priority url=${url.orEmpty().take(250)}")
                j.put("failureType", "webview_renderer_gone")
                val events = j.optJSONArray("events") ?: JSONArray()
                events.put("${System.currentTimeMillis()} webview_renderer_gone")
                j.put("events", events)
                file(ctx, PENDING).writeText(j.toString())
                savePublicReport(ctx, j)
            }
        }
        uploadPending(ctx)
    }

    fun fatal(ctx: Context, thread: Thread, error: Throwable) {
        synchronized(lock) {
            runCatching {
                val f = file(ctx, SESSION)
                val j = if (f.exists()) runCatching { JSONObject(f.readText()) }.getOrNull() ?: baseSession(ctx) else baseSession(ctx)
                j.put("stage", "native_uncaught_exception")
                j.put("failureType", "native_crash")
                j.put("error", "${error.javaClass.name}: ${error.message}\nThread: ${thread.name}\n${error.stackTraceToString().take(9000)}")
                j.put("detectedAt", System.currentTimeMillis())
                file(ctx, PENDING).writeText(j.toString())
                savePublicReport(ctx, j)
            }
        }
    }

                                                                                                                        
    fun markRunning(ctx: Context) {
        synchronized(lock) {
            runCatching {
                val f = file(ctx, SESSION)
                if (f.exists()) {
                    val j = JSONObject(f.readText())
                    if (j.optString("state") == "clean") f.writeText(j.put("state", "running").toString())
                }
            }
        }
    }

    fun markClean(ctx: Context) {
        synchronized(lock) {
            runCatching {
                val f = file(ctx, SESSION)
                if (f.exists()) {
                    val j = JSONObject(f.readText()).put("state", "clean")
                    f.writeText(j.toString())
                }
            }
        }
    }

                                                                                                          
    fun consumeLastSentAt(ctx: Context): Long {
        val prefs = ctx.getSharedPreferences("umit_crash_report_ui", Context.MODE_PRIVATE)
        val sentAt = prefs.getLong("sent_at", 0L)
        if (sentAt > 0L) prefs.edit().remove("sent_at").apply()
        return sentAt
    }

    fun hasPendingReport(ctx: Context): Boolean = file(ctx, PENDING).exists()

    private fun uploadPending(ctx: Context) {
        val pending = file(ctx, PENDING)
        if (!pending.exists()) return
        Thread {
            var conn: HttpURLConnection? = null
            try {
                val payload = pending.readText()
                conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8000
                    readTimeout = 12000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setFixedLengthStreamingMode(payload.toByteArray(Charsets.UTF_8).size)
                }
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val response = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code in 200..299 && JSONObject(response).optBoolean("ok")) {
                    pending.delete()
                                                                                                   
                    ctx.getSharedPreferences("umit_crash_report_ui", Context.MODE_PRIVATE)
                        .edit().putLong("sent_at", System.currentTimeMillis()).apply()
                }
            } catch (_: Exception) {
                                                                                                 
            } finally { conn?.disconnect() }
        }.apply { name = "UmitCrashReportUpload"; isDaemon = true }.start()
    }
}

private val OWN_SITE = Regex("""(?:https?://)?[\w.-]*(?:github\.io|githubusercontent\.com|github\.com|workers\.dev)(?:/[^\s"'<>)]*)?|(?:/?Alakart/)?Umitm0dTam1Ka[^\s"'<>)]*""", RegexOption.IGNORE_CASE)
/** Loglarda kendi site adreslerimizi gizler. */
fun maskSite(s: String): String = OWN_SITE.replace(s, "ÜmitTV sunucuları")
