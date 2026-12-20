package com.lagradost.cloudstream3.network

import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Response

   
                                                                                                          
                                                                                                       
   
class CloudflareKiller : Interceptor {
    companion object {
        const val TAG = "CloudflareKiller"
        fun parseCookieMap(cookie: String): Map<String, String> =
            cookie.split(";").associate {
                val s = it.split("=")
                (s.getOrNull(0)?.trim() ?: "") to (s.getOrNull(1)?.trim() ?: "")
            }.filter { it.key.isNotBlank() && it.value.isNotBlank() }
    }

    val savedCookies: MutableMap<String, Map<String, String>> = mutableMapOf()

    fun getCookieHeaders(url: String): Headers {
        val host = try { java.net.URI(url).host } catch (_: Exception) { null }
        val b = Headers.Builder()
        savedCookies[host]?.let { c -> b.add("Cookie", c.entries.joinToString("; ") { "${it.key}=${it.value}" }) }
        return b.build()
    }

    override fun intercept(chain: Interceptor.Chain): Response = chain.proceed(chain.request())
}
