package com.umitm0d.tvizle

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.validation.HostValidator

/** Android Auto'nun "Navigasyon" kategorisinde ÜmitTV'yi gösteren servis (Fermata'nın FS modu gibi). */
class UmitCarService : CarAppService() {
    // 28.6: Bu uygulama Android Auto'nun yanında OEM/özel araç hostlarında da çalışır.
    // Örnek allowlist yalnızca Google'ın örnek hostlarını kapsayabilir ve gerçek araçta
    // CarAppService'in "beklenmedik hata" ekranına düşmesine neden olabilir.
    // Servis yalnızca ÜmitTV'nin kendi ekranını sunar; kullanıcı verisi/hesap API'si açmaz.
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
    override fun onCreateSession(): Session { CarLog.w(this, "servis: onCreateSession"); return UmitCarSession() }
    override fun onCreateSession(sessionInfo: SessionInfo): Session { CarLog.w(this, "servis: onCreateSession(info)"); return UmitCarSession() }
}

class UmitCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        CarLog.w(carContext, "oturum: onCreateScreen API=${carContext.carAppApiLevel}")
        runCatching { routeVoice(intent) }.onFailure { CarLog.w(carContext, "routeVoice hatası", it) }
        return try { UmitCarScreen(carContext) } catch (t: Throwable) { CarLog.w(carContext, "UmitCarScreen kurulamadı", t); throw t }
    }

    /** Asistan "… git/navigasyon" olarak yönlendirirse (geo:0,0?q=Show TV) kanal adı araç ekranındaki TV İzle'ye iletilir. */
    override fun onNewIntent(intent: Intent) {
        routeVoice(intent)
    }

    private fun routeVoice(intent: Intent) {
        val u = intent.data?.takeIf { it.scheme == "geo" } ?: return
        // geo: opak bir URI'dir (getQueryParameter çalışmaz) → şema-özel kısım elle ayrıştırılır
        val ssp = u.schemeSpecificPart ?: return
        val raw = Regex("[?&]q=([^&]*)").find(ssp)?.groupValues?.get(1)?.replace('+', ' ')?.trim().orEmpty()
        var q = raw
        Regex("\\(([^)]*)\\)").find(q)?.let { q = it.groupValues[1].trim() }   // "q=lat,lng(Etiket)" biçimi

        // 21.9: harita (bölünmüş mod) açıkken "… git" hedef arar / rota çizer; kapalıyken eskisi gibi kanal adı olarak TV'ye gider.
        if (CarMirror.split) {
            val act = CarMainActivity.current ?: return
            val coord = Regex("^\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)")
            val m = coord.find(ssp.substringBefore('?')) ?: coord.find(raw)
            val lat = m?.groupValues?.get(1)?.toDoubleOrNull()
            val lng = m?.groupValues?.get(2)?.toDoubleOrNull()
            if (lat != null && lng != null && (lat != 0.0 || lng != 0.0)) {
                act.navGoTo(lat, lng, q.ifEmpty { "Hedef" })
            } else if (q.isNotEmpty()) {
                act.navSearch(q)
            }
            return
        }
        if (q.isEmpty()) return
        CarMainActivity.current?.deliverExternalVoice(q)
    }
}
