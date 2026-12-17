package com.umitm0d.tvizle.cs

import android.util.Base64
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** Nuvio eklentileri için CORS'suz HTTP (UmitCS.nxHttp). */
object NxHttp {
    private const val MAX_BYTES = 8L * 1024 * 1024

    // Üçüncü taraf eklenti kodu yerel ağa/cihaza erişemesin (yönlendirmeler dahil).
    private val blockLocal = Interceptor { chain ->
        val host = chain.request().url.host
        val a = InetAddress.getByName(host)
        if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || a.isAnyLocalAddress)
            throw java.io.IOException("Yerel adrese erişim engellendi")
        chain.proceed(chain.request())
    }

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .addNetworkInterceptor(blockLocal)
            .build()
    }

    fun request(a: JSONObject): String {
        val url = a.getString("url")
        require(url.startsWith("https://") || url.startsWith("http://")) { "Geçersiz adres" }
        val method = a.optString("method", "GET").uppercase()

        val builder = Request.Builder().url(url)
        var contentType: String? = null
        a.optJSONObject("headers")?.let { h ->
            h.keys().forEach { k ->
                val v = h.optString(k)
                if (k.equals("Content-Type", true)) contentType = v
                // Accept-Encoding elle verilirse OkHttp yanıtı açmaz; uzunluk/host'u da kendisi belirler.
                if (!k.equals("Accept-Encoding", true) && !k.equals("Content-Length", true))
                    runCatching { builder.header(k, v) }
            }
        }

        val raw = a.optString("body", "")
        val bytes = if (a.optString("bodyKind") == "base64") Base64.decode(raw, Base64.DEFAULT) else raw.toByteArray()
        val body = if (method == "GET" || method == "HEAD") null
                   else bytes.toRequestBody(contentType?.toMediaTypeOrNull())
        builder.method(method, body)

        val follow = a.optBoolean("follow", true)
        val c = if (follow) client else client.newBuilder().followRedirects(false).followSslRedirects(false).build()

        c.newCall(builder.build()).execute().use { r ->
            val headers = JSONObject()
            r.headers.names().forEach { n -> headers.put(n.lowercase(), r.headers.values(n).joinToString(", ")) }

            var data = ByteArray(0)
            var type: okhttp3.MediaType? = null
            r.body?.let { rb ->
                type = rb.contentType()
                val src = rb.source()
                if (src.request(MAX_BYTES + 1)) error("Yanıt çok büyük")
                data = src.buffer.readByteArray()
            }
            val charset = type?.charset(Charsets.UTF_8) ?: Charsets.UTF_8

            val out = JSONObject()
                .put("ok", r.isSuccessful)
                .put("status", r.code)
                .put("statusText", r.message)
                .put("url", r.request.url.toString())
                .put("headers", headers)
                .put("body", String(data, charset))

            val t = type?.toString()?.lowercase() ?: ""
            val textual = t.isEmpty() || listOf("text/", "json", "xml", "javascript", "mpegurl", "urlencoded").any { it in t }
            if (!textual) out.put("bodyBase64", Base64.encodeToString(data, Base64.NO_WRAP))
            return out.toString()
        }
    }
}
