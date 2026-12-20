package com.umitm0d.tvizle.cs

import com.umitm0d.tvizle.DevicePerformance

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Resources
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.DrmExtractorLink
import dalvik.system.PathClassLoader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

   
                             
                                                     
                                                                          
                                                                                              
                                                                                        
   
object CsEngine {
    private const val TAG = "CsEngine"
    private const val PREFS = "umit_cs"
    private const val UA = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var appCtx: Context
    @Volatile private var inited = false
    @Volatile private var initComplete = false
    private val initReady = CompletableDeferred<Unit>()
    private val plugins = ConcurrentHashMap<String, BasePlugin>()                            
    private val loadLock = Any()

                                                                     
    data class DrmMeta(
        val uuid: String,
        val kid: String?,
        val key: String?,
        val kty: String?,
        val licenseUrl: String?,
        val keyRequestParameters: Map<String, String>,
    )
    data class LinkMeta(
        val referer: String,
        val headers: Map<String, String>,
        val type: String = "VIDEO",
        val drm: DrmMeta? = null,
    )
                                                                              
                                                                                 
    private val linkMeta = Collections.synchronizedMap(object : LinkedHashMap<String, LinkMeta>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LinkMeta>?): Boolean = size > 256
    })
    fun metaFor(url: String): LinkMeta? = synchronized(linkMeta) { linkMeta[url] }

                                                                             
    fun putMeta(a: JSONObject): String {
        val url = a.getString("url")
        val headers = HashMap<String, String>()
        a.optJSONObject("headers")?.let { h -> h.keys().forEach { k -> headers[k] = h.optString(k) } }
        val path = url.substringBefore('?').lowercase()
        val type = when {
            path.endsWith(".m3u8") -> "M3U8"
            path.endsWith(".mpd") -> "DASH"
            else -> "VIDEO"
        }
        synchronized(linkMeta) { linkMeta[url] = LinkMeta(a.optString("referer"), headers, type) }
        return "{\"ok\":true}"
    }

                                                             
    suspend fun settingsPlugins(): List<Pair<String, Plugin>> {
        awaitInit()
        return synchronized(loadLock) {
            plugins.entries.mapNotNull { (path, p) ->
                (p as? Plugin)?.takeIf { it.openSettings != null }?.let { File(path).nameWithoutExtension to it }
            }.sortedBy { it.first.lowercase() }
        }
    }

    private fun dir(): File = File(appCtx.filesDir, "cs_plugins").also { it.mkdirs() }
    private fun prefs() = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

                                                                                    
    @Synchronized fun init(ctx: Context) {
        if (inited) return
        appCtx = ctx.applicationContext
        runCatching { com.lagradost.api.setContext(java.lang.ref.WeakReference(appCtx)) }
                                                                                               
        runCatching { com.lagradost.cloudstream3.CloudStreamApp.context = appCtx }
        inited = true
        scope.launch {
            try {
                loadAllInstalled()
            } catch (t: Throwable) {
                android.util.Log.e(TAG, "Installed plugin bootstrap failed", t)
            } finally {
                initComplete = true
                initReady.complete(Unit)
            }
        }
    }

    private suspend fun awaitInit() {
        check(inited) { "ÜmitStream motoru henüz başlatılmadı" }
        initReady.await()
    }

                                                               
    private fun httpGet(url: String, maxBytes: Int = 8_000_000): String {
        require(maxBytes > 0) { "Geçersiz yanıt boyutu sınırı" }
        var u = url
        repeat(5) {
            val c = (URL(u).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 30000
                setRequestProperty("User-Agent", UA)
                instanceFollowRedirects = false
            }
            try {
                val code = c.responseCode
                if (code in 300..399) {
                    u = URL(URL(u), c.getHeaderField("Location") ?: error("redirect?")).toString()
                    return@repeat
                }
                if (code !in 200..299) error("HTTP $code")
                val declared = c.contentLengthLong
                if (declared > maxBytes) error("Yanıt boyutu sınırı aşıldı (${declared} bayt)")
                val out = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
                val buffer = ByteArray(16 * 1024)
                var total = 0
                c.inputStream.use { input ->
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) error("Yanıt boyutu sınırı aşıldı ($maxBytes bayt)")
                        out.write(buffer, 0, n)
                    }
                }
                return out.toString(Charsets.UTF_8.name())
            } finally {
                c.disconnect()
            }
        }
        error("too many redirects")
    }

    private fun httpDownload(url: String, out: File) {
        var u = url
        repeat(5) {
            val c = (URL(u).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000; readTimeout = 60000
                setRequestProperty("User-Agent", UA); instanceFollowRedirects = false
            }
            val code = c.responseCode
            if (code in 300..399) { u = URL(URL(u), c.getHeaderField("Location") ?: error("redirect?")).toString(); c.disconnect(); return@repeat }
            if (code !in 200..299) { c.disconnect(); error("HTTP $code") }
            val tmp = File.createTempFile("cs3_", ".tmp", appCtx.cacheDir)
            c.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            if (out.exists()) { runCatching { out.setWritable(true) }; out.delete() }
            tmp.copyTo(out, overwrite = true); tmp.delete()
            return
        }
        error("too many redirects")
    }

                                                               
    private fun httpDownloadTo(url: String, out: File) {
        val maxPluginBytes = 128L * 1024L * 1024L
        var u = url
        repeat(5) {
            val c = (URL(u).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 40000
                setRequestProperty("User-Agent", UA)
                instanceFollowRedirects = false
            }
            try {
                val code = c.responseCode
                if (code in 300..399) {
                    u = URL(URL(u), c.getHeaderField("Location") ?: error("redirect?")).toString()
                    return@repeat
                }
                if (code !in 200..299) error("HTTP $code")
                if (c.contentLengthLong > maxPluginBytes) error("Eklenti 128 MB sınırını aşıyor")
                var total = 0L
                c.inputStream.use { input ->
                    out.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > maxPluginBytes) error("Eklenti 128 MB sınırını aşıyor")
                            output.write(buffer, 0, n)
                        }
                    }
                }
                return
            } finally {
                c.disconnect()
            }
        }
        error("too many redirects")
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return "sha256-" + md.digest().joinToString("") { "%02x".format(it) }
    }

                                                               
    fun normalizeRepoUrl(raw: String): String? {
        var s = raw.trim()
        s = s.replace(Regex("^(cloudstreamrepo://)|(https://cs\\.repo/\\?)"), "")
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://$s"
                                                                                                
        val gh = Regex("^https?://github\\.com/([^/]+)/([^/]+)/?$", RegexOption.IGNORE_CASE).matchEntire(s)
        if (gh != null) s = "https://raw.githubusercontent.com/${gh.groupValues[1]}/${gh.groupValues[2]}/main/repo.json"
        return s.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    }

                                                                      
    private fun normalizeRepoAsset(raw: String): String {
        val s = raw.trim()
        val m = Regex("^https?://github\\.com/([^/]+)/([^/]+)/(?:blob|raw)/([^/]+)/(.*)$", RegexOption.IGNORE_CASE).matchEntire(s)
            ?: return s
        return "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}/${m.groupValues[3]}/${m.groupValues[4]}"
    }

                                                                                              
    private fun pluginDownloadRetry(url: String, out: File) {
        var last: Throwable? = null
        for (attempt in 0..2) {
            try {
                if (out.exists()) out.delete()
                httpDownloadTo(url, out)
                if (!out.exists() || out.length() <= 0L) error("İndirilen eklenti dosyası boş")
                return
            } catch (t: Throwable) {
                last = t
                runCatching { out.delete() }
                if (attempt < 2) Thread.sleep(400L * (attempt + 1))
            }
        }
        throw IllegalStateException("Eklenti 3 denemede indirilemedi: ${last?.message ?: "bilinmeyen ağ hatası"}", last)
    }

                                                                                                      
    private fun repoGetRetry(url: String, maxBytes: Int = 8_000_000): String {
        var last: Throwable? = null
        for (attempt in 0..2) {
            try { return httpGet(normalizeRepoAsset(url), maxBytes) }
            catch (t: Throwable) { last = t; if (attempt < 2) Thread.sleep(250L * (attempt + 1)) }
        }
        throw IllegalStateException(last?.message ?: "Repo isteği başarısız")
    }

                                                                                                                                                            
    fun repoPlugins(repoUrl: String): String {
        val url = normalizeRepoUrl(repoUrl) ?: error("Geçersiz repo adresi")
        val base = normalizeRepoAsset(url).replace(Regex("^https://github\\.com/([^/]+)/([^/]+)/(?:blob|raw)/"), "https://raw.githubusercontent.com/$1/$2/")
        val tries = listOf(base, base.replace("/main/", "/master/"), base.replace("/master/", "/main/")).distinct()
        var body: String? = null
        var used = base
        var last: Throwable? = null
        for (t in tries) {
            try { body = repoGetRetry(t).trim().removePrefix("\uFEFF").trim(); used = t; break }
            catch (e: Exception) { last = e }
        }
        val text = body ?: error("Repo adresine ulaşılamadı: ${last?.message}")
        if (text.startsWith("<")) error("Bu adres repo.json değil, web sayfası döndürdü")
        val repo = if (text.startsWith("[")) JSONObject() else JSONObject(text)
        val arrays = mutableListOf<JSONArray>()
        val warnings = JSONArray()
        if (text.startsWith("[")) arrays.add(JSONArray(text))
        else {
            val lists = repo.optJSONArray("pluginLists") ?: error("repo.json içinde pluginLists yok")
            for (i in 0 until lists.length()) {
                val rawLink = lists.optString(i).trim()
                if (rawLink.isBlank()) { warnings.put("Boş pluginLists girdisi ($i)"); continue }
                val link = normalizeRepoAsset(runCatching { URL(URL(used), rawLink).toString() }.getOrDefault(rawLink))
                try { arrays.add(JSONArray(repoGetRetry(link).trim().removePrefix("\uFEFF"))) }
                catch (e: Exception) { warnings.put("${rawLink.take(180)}: ${e.message ?: "indirilemedi"}") }
            }
            if (arrays.isEmpty() && warnings.length() > 0) error("Eklenti listeleri indirilemedi: ${warnings.length()} hata. ${warnings.optString(0)}")
        }
        val out = JSONArray()
        for (arr in arrays) for (j in 0 until arr.length()) {
            val p = arr.optJSONObject(j) ?: continue
            if (p.optInt("status", 1) == 0) continue
            p.put("repo", url)
            out.put(p)
        }
        return JSONObject().put("name", repo.optString("name")).put("description", repo.optString("description"))
            .put("plugins", out).put("warnings", warnings).toString()
    }

                                                                            
    private fun installedMap(): JSONObject = runCatching { JSONObject(prefs().getString("installed", "{}")!!) }.getOrDefault(JSONObject())
    private fun saveInstalled(o: JSONObject) { prefs().edit().putString("installed", o.toString()).apply() }
    private fun safeName(s: String) = s.replace(Regex("[^A-Za-z0-9._-]"), "_")

    fun installedList(): String {
        val m = installedMap(); val arr = JSONArray()
        m.keys().forEach { k -> arr.put(m.getJSONObject(k)) }
        return arr.toString()
    }

                                                                      
                                                                                    
                                                                                    
    fun install(pluginJson: String): String {
        val oldPrio = runCatching { android.os.Process.getThreadPriority(android.os.Process.myTid()) }.getOrDefault(0)
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
        try { return installInner(pluginJson) } finally { runCatching { android.os.Process.setThreadPriority(oldPrio) } }
    }

    private fun installInner(pluginJson: String): String {
        val p = JSONObject(pluginJson)
        val internal = p.optString("internalName").ifBlank { safeName(p.optString("name")) }
        val url = p.getString("url")
        val file = File(dir(), safeName(internal) + ".cs3")
        val want = p.optString("fileHash", "")
        val hasHash = want.isNotBlank() && want != "null"
        val ver = p.optInt("version", 0)
                                                                         
        val prev = installedMap().optJSONObject(internal)
        if (hasHash && prev != null && prev.optInt("version", -1) == ver && prev.optString("fileHash") == want &&
            file.exists() && plugins.containsKey(file.absolutePath)) {
            return JSONObject().put("ok", true).put("providers", prev.optJSONArray("providers") ?: JSONArray()).toString()
        }
                                              
        val tmp = File(appCtx.cacheDir, "cs3_" + safeName(internal) + "_" + System.nanoTime() + ".tmp")
        try {
            pluginDownloadRetry(url, tmp)
            if (hasHash && want != sha256(tmp)) error("Dosya özeti uyuşmadı (bozuk indirme)")
                                       
            synchronized(loadLock) {
                unloadFile(file.absolutePath)
                if (file.exists()) { runCatching { file.setWritable(true) }; file.delete() }
                if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
                val before = APIHolder.allProviders.map { it.name }.toSet()
                loadFile(file)
                val added = APIHolder.allProviders.filter { it.name !in before }.map { it.name }
                val m = installedMap()
                m.put(internal, JSONObject().put("internalName", internal).put("name", p.optString("name", internal))
                    .put("version", ver).put("url", url).put("repo", p.optString("repo"))
                    .put("language", p.optString("language")).put("iconUrl", p.optString("iconUrl"))
                    .put("fileHash", want).put("file", file.absolutePath).put("providers", JSONArray(added)))
                saveInstalled(m)
                return JSONObject().put("ok", true).put("providers", JSONArray(added)).toString()
            }
        } finally {
            runCatching { if (tmp.exists()) tmp.delete() }
        }
    }

    fun uninstall(internalName: String): String {
        synchronized(loadLock) {
            val m = installedMap()
            val o = m.optJSONObject(internalName)
            val path = o?.optString("file") ?: File(dir(), safeName(internalName) + ".cs3").absolutePath
            unloadFile(path); runCatching { File(path).also { it.setWritable(true) }.delete() }
            m.remove(internalName); saveInstalled(m)
        }
        return "{\"ok\":true}"
    }

    private fun loadAllInstalled() {
                                                                               
                                                                                  
                                                                                    
        val files = synchronized(loadLock) {
            val m = installedMap()
            m.keys().asSequence().mapNotNull { k ->
                runCatching { File(m.getJSONObject(k).optString("file")) }.getOrNull()
            }.filter { it.exists() }.toList()
        }
        files.forEachIndexed { index, file ->
            try {
                synchronized(loadLock) { loadFile(file) }
            } catch (t: Throwable) {
                android.util.Log.w(TAG, "Plugin bootstrap skipped: ${file.name}", t)
            }
                                                                                    
            if (index % 2 == 1) try { Thread.sleep(12L) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); return }
        }
    }

    private fun unloadFile(path: String) {
        val inst = plugins.remove(path) ?: return
        runCatching { inst.beforeUnload() }
        APIHolder.allProviders.removeAll { it.sourcePlugin == path }
        runCatching { com.lagradost.cloudstream3.utils.extractorApis.removeAll { it.sourcePlugin == path } }
    }

                                                        
    private fun loadFile(file: File) {
        val path = file.absolutePath
        if (plugins.containsKey(path)) return
        runCatching { file.setReadOnly() }                                            
        val loader = PathClassLoader(path, appCtx.classLoader)
        val manifest = loader.getResourceAsStream("manifest.json").use { s ->
            JSONObject(String(s?.readBytes() ?: error("manifest.json yok"), Charsets.UTF_8))
        }
        val cls = loader.loadClass(manifest.getString("pluginClassName"))
        val inst = cls.getDeclaredConstructor().newInstance() as BasePlugin
        inst.filename = path
        if (manifest.optBoolean("requiresResources", false)) {
            val am = AssetManager::class.java.getDeclaredConstructor().newInstance()
            AssetManager::class.java.getMethod("addAssetPath", String::class.java).invoke(am, path)
            @Suppress("DEPRECATION")
            (inst as? Plugin)?.resources = Resources(am, appCtx.resources.displayMetrics, appCtx.resources.configuration)
        }
        plugins[path] = inst
        try {
            if (inst is Plugin) inst.load(appCtx) else inst.load()
        } catch (t: Throwable) {
            plugins.remove(path); APIHolder.allProviders.removeAll { it.sourcePlugin == path }
            throw t
        }
    }

                                                                       
    private fun providerSnapshot(): JSONArray {
        val arr = JSONArray()
        synchronized(loadLock) {
                                                                 
            val m = installedMap()
            val byFile = HashMap<String, JSONObject>()
            m.keys().forEach { k -> val o = m.getJSONObject(k); byFile[o.optString("file")] = o }
            APIHolder.allProviders.toList().forEach { a ->
                val src = byFile[a.sourcePlugin]
                arr.put(JSONObject().put("plugin", src?.optString("name") ?: "").put("repo", src?.optString("repo") ?: "")
                    .put("name", a.name).put("lang", a.lang).put("mainUrl", a.mainUrl)
                    .put("hasMainPage", a.hasMainPage).put("types", JSONArray(a.supportedTypes.map { it.name })))
            }
        }
        return arr
    }

                                                                                 
    suspend fun providers(): String = providerSnapshot().toString()

    fun providerStatus(): String = JSONObject()
        .put("ready", initComplete)
        .put("providers", providerSnapshot())
        .toString()

    private suspend fun api(name: String): MainAPI {
                                                                                   
                                                                                  
        return synchronized(loadLock) {
            APIHolder.allProviders.toList().firstOrNull { it.name == name }
                ?: error("Sağlayıcı henüz yüklenmedi: $name")
        }
    }

    suspend fun search(apiName: String, query: String): String {
        val a = api(apiName)
        val res = try { a.search(query, 1)?.items } catch (_: NotImplementedError) { null } ?: a.search(query) ?: emptyList()
        val arr = JSONArray()
        res.take(60).forEach { r ->
            arr.put(JSONObject().put("name", r.name).put("url", r.url).put("apiName", a.name)
                .put("type", r.type?.name ?: "").put("poster", r.posterUrl ?: ""))
        }
        return arr.toString()
    }

                                                                                       
    private fun srJson(r: SearchResponse, a: MainAPI) = JSONObject().put("name", r.name).put("url", r.url).put("apiName", a.name)
        .put("type", r.type?.name ?: "").put("poster", r.posterUrl ?: "")

                                                                                                                        
    private const val HOME_FIRST_CATEGORIES = 5

       
                                                                                                                                                                                                                  
                                                                                                                     
       
    suspend fun mainPage(apiName: String, idx: Int, page: Int): String {
        val a = api(apiName)
        val defs = a.mainPage
        val out = JSONObject()
        out.put("pages", JSONArray(defs.map { it.name }))
        val targets: List<Pair<Int, MainPageRequest>> =
            if (defs.isEmpty()) listOf(0 to MainPageRequest("", "", false))
            else {
                val idxs = if (idx in defs.indices) listOf(idx) else defs.indices.take(if (DevicePerformance.isLowEnd(appCtx)) 1 else HOME_FIRST_CATEGORIES)
                idxs.map { i -> i to MainPageRequest(defs[i].name, defs[i].data, defs[i].horizontalImages) }
            }
        val results = coroutineScope {
            targets.map { (i, req) ->
                async {
                    var err: String? = null
                    var finished = false
                    val r = withTimeoutOrNull(25_000) {
                        try { a.getMainPage(page, req).also { finished = true } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (t: Throwable) {
                            android.util.Log.w(TAG, "getMainPage ${a.name}/${req.name}", t)
                            err = (t.message ?: "").let { m -> t.javaClass.simpleName + if (m.isNotBlank()) ": $m" else "" }; null
                        }
                    }
                    if (!finished && err == null) err = "zaman aşımı (25 sn)"
                    Triple(i, r, err)
                }
            }.awaitAll()
        }
        val sections = JSONArray()
        val errors = LinkedHashSet<String>()
        results.forEach { (i, resp, err) ->
            if (err != null) errors.add(err)
            resp?.items?.forEach { hl ->
                val items = JSONArray()
                hl.list.take(if (idx < 0) 24 else 60).forEach { items.put(srJson(it, a)) }
                if (items.length() > 0) sections.put(JSONObject().put("name", hl.name).put("idx", i)
                    .put("hasNext", resp.hasNext).put("items", items))
            }
        }
        out.put("sections", sections)
        out.put("errors", JSONArray(errors.toList().take(3)))
        return out.toString()
    }

    private fun epJson(e: Episode, tag: String = "") = JSONObject().put("data", e.data)
        .put("name", (e.name ?: "") + tag).put("season", e.season ?: JSONObject.NULL).put("episode", e.episode ?: JSONObject.NULL)
        .put("poster", e.posterUrl ?: "").put("desc", e.description ?: "")

    suspend fun load(apiName: String, url: String): String {
        val a = api(apiName)
        val r: LoadResponse = a.load(url) ?: error("İçerik açılamadı")
        val o = JSONObject().put("name", r.name).put("url", r.url).put("apiName", a.name).put("type", r.type.name)
            .put("poster", r.posterUrl ?: "").put("plot", r.plot ?: "").put("year", r.year ?: JSONObject.NULL)
        val eps = JSONArray()
        when (r) {
            is MovieLoadResponse -> o.put("movieData", r.dataUrl)
            is LiveStreamLoadResponse -> o.put("movieData", r.dataUrl)
            is TvSeriesLoadResponse -> r.episodes.forEach { eps.put(epJson(it)) }
            is AnimeLoadResponse -> r.episodes.forEach { (dub, list) ->
                val tag = if (r.episodes.size > 1) " [${dub.name}]" else ""
                list.forEach { eps.put(epJson(it, tag)) }
            }
            else -> {}
        }
        return o.put("episodes", eps).toString()
    }

                                                                                          
                                                                                    
                                                                                      
                                                                                   
    suspend fun links(apiName: String, data: String): String {
        val a = api(apiName)
        val links = Collections.synchronizedList(mutableListOf<ExtractorLink>())
        val subs = Collections.synchronizedList(mutableListOf<SubtitleFile>())
        val startedAt = System.currentTimeMillis()
        var loadError: Throwable? = null
        var timedOut = false
        val job = scope.launch {
            try {
                withTimeoutOrNull(35_000) {
                    a.loadLinks(data, false, { s -> subs.add(s) }, { l -> links.add(l) })
                } ?: run { timedOut = true }
            } catch (t: kotlinx.coroutines.CancellationException) {
                throw t
            } catch (t: Throwable) {
                loadError = t
                android.util.Log.e(TAG, "loadLinks failed: provider=${a.name}, type=${t.javaClass.simpleName}", t)
            }
        }
        job.join()
        val elapsed = System.currentTimeMillis() - startedAt
        android.util.Log.i(TAG, "loadLinks finished: provider=${a.name}, links=${links.size}, subs=${subs.size}, timeout=$timedOut, error=${loadError?.javaClass?.simpleName ?: "none"}, elapsedMs=$elapsed")
        val arr = JSONArray(); val seen = HashSet<String>()
        links.toList().forEach { l ->
            if (l.url.isBlank()) return@forEach
            if (!seen.add(l.url)) return@forEach
            if (l.type.name == "TORRENT" || l.type.name == "MAGNET") return@forEach
            val drmLink = l as? DrmExtractorLink
            val drm = drmLink?.let {
                DrmMeta(
                    uuid = it.uuid.toString(),
                    kid = it.kid,
                    key = it.key,
                    kty = it.kty,
                    licenseUrl = it.licenseUrl,
                    keyRequestParameters = it.keyRequestParameters.toMap(),
                )
            }
            synchronized(linkMeta) { linkMeta[l.url] = LinkMeta(l.referer, l.headers.toMap(), l.type.name, drm) }
            val headerJson = JSONObject().apply { l.headers.forEach { (k, v) -> put(k, v) } }
            arr.put(JSONObject().put("url", l.url).put("name", l.name).put("source", l.source).put("quality", l.quality)
                .put("referer", l.referer).put("headers", headerJson)
                .put("isM3u8", l.type.name == "M3U8").put("isDash", l.type.name == "DASH").put("type", l.type.name))
        }
        val sa = JSONArray()
        subs.toList().forEach { s -> sa.put(JSONObject().put("lang", s.lang).put("url", s.url)) }
        return JSONObject().put("links", arr).put("subs", sa)
            .put("timedOut", timedOut)
            .put("error", loadError?.let { it.javaClass.simpleName + ": " + (it.message ?: "") } ?: JSONObject.NULL)
            .put("elapsedMs", elapsed).toString()
    }

                                                                                                           
    fun fetchText(url: String): String {
        require(url.startsWith("https://")) { "yalnızca https" }
        return httpGet(url)
    }
}
