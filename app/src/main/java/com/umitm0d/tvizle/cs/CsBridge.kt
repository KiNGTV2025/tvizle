package com.umitm0d.tvizle.cs

import android.webkit.JavascriptInterface
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Sayfadaki (tv-izle) Cloudstream ekranı ↔ CsEngine köprüsü. JS tarafı: window.UmitCS
 *   UmitCS.call(id, method, argsJson)  → sonuç sayfaya  window.__umitCsResult(id, ok, jsonString)  ile döner
 * Yöntemler: repo(url) · install(pluginJson) · uninstall(internalName) · installed() · providers()
 *            search({api,q}) · load({api,url}) · links({api,data}) · fetch(url)
 *            nxHttp({url,method,headers,body,bodyKind,follow}) · nxMeta({url,referer,headers})
 * Yalnızca güvenilen sayfadan çağrılır (trusted()).
 */
class CsBridge(
    private val trusted: () -> Boolean,
    private val evalJs: (String) -> Unit
) {
    @JavascriptInterface
    fun available(): Boolean = true

    @JavascriptInterface
    fun call(id: String, method: String, argsJson: String) {
        if (!trusted()) { reply(id, false, "güvensiz sayfa"); return }
        CsEngine.scope.launch {
            try {
                val a = if (argsJson.isBlank()) JSONObject() else runCatching { JSONObject(argsJson) }.getOrDefault(JSONObject())
                val out: String = when (method) {
                    "repo" -> CsEngine.repoPlugins(a.getString("url"))
                    "install" -> CsEngine.install(a.getJSONObject("plugin").toString())
                    "uninstall" -> CsEngine.uninstall(a.getString("internalName"))
                    "installed" -> CsEngine.installedList()
                    "providers" -> CsEngine.providers()
                    "providerStatus" -> CsEngine.providerStatus()
                    "mainPage" -> CsEngine.mainPage(a.getString("api"), a.optInt("idx", -1), a.optInt("page", 1))
                    "search" -> CsEngine.search(a.getString("api"), a.getString("q"))
                    "load" -> CsEngine.load(a.getString("api"), a.getString("url"))
                    "links" -> CsEngine.links(a.getString("api"), a.getString("data"))
                    "fetch" -> CsEngine.fetchText(a.getString("url"))
                    "nxHttp" -> NxHttp.request(a)
                    "nxMeta" -> CsEngine.putMeta(a)
                    "settings" -> {
                        val act = com.lagradost.cloudstream3.CommonActivity.activity ?: error("Ekran bulunamadı")
                        act.runOnUiThread { act.startActivity(android.content.Intent(act, CsSettingsActivity::class.java)) }
                        "{\"ok\":true}"
                    }
                    else -> error("bilinmeyen yöntem: $method")
                }
                reply(id, true, out)
            } catch (t: Throwable) {
                reply(id, false, (t.message ?: t.javaClass.simpleName).take(300))
            }
        }
    }

    private fun reply(id: String, ok: Boolean, payload: String) {
        val js = "window.__umitCsResult&&window.__umitCsResult(${JSONObject.quote(id)},$ok,${JSONObject.quote(payload)})"
        evalJs(js)
    }
}
