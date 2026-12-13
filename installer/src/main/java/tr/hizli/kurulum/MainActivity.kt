package tr.hizli.kurulum

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * ÜmitTV kurulum ekranı. İçine gömülü APK'yı tek dokunuşla, Android Auto kurulum kaynağı kontrolünde denenmiş
 * yöntemlerle kurar; Android sürümü ve üreticiye göre sonuç değişebilir.
 *
 * Yöntem otomatik seçilir: Samsung → Klasik, Shizuku hazırsa → Shizuku, Xiaomi + root → Root, yoksa Klasik.
 * Olmazsa sıradaki yöntem önerilir.
 *
 * Güncelleme: ÜmitTV yeni sürümü indirip bu ekranı APK ile (Intent data = content://) açabilir;
 * aynı paket adına sahip ve daha yeni olan APK kabul edilir.
 */
@Suppress("DEPRECATION")
class MainActivity : Activity() {

    enum class Method(val title: String) { CLASSIC("Normal yöntem"), SHIZUKU("Shizuku"), ROOT("Root") }

    companion object {
        const val SHIZUKU_REQ = 41
        val SHIZUKU_PKGS = listOf("moe.shizuku.privileged.api", "moe.shizuku.manager", "rikka.shizuku", "moe.shizuku.manager.dev")
        // Şifre çözme anahtarının parçaları, sdeobf çağrılmadan ÖNCE başlatılmalı.
        // Aksi halde companion object ilk yüklenirken S_P1..S_P4 null kalır ve uygulama açılışta çöker.
        private const val S_MASK = 0x7E
        private val S_P1 = intArrayOf(2, 107, 150, 153, 63, 36, 85, 248)
        private val S_P2 = intArrayOf(89, 141, 206, 157, 242, 101, 75, 108)
        private val S_P3 = intArrayOf(137, 42, 164, 216, 187, 239, 55, 95)
        private val S_P4 = intArrayOf(159, 205, 163, 170, 157, 218, 218, 111)
        val LATEST_APK_URL = sdeobf("Wr+BpNa3bQqJTYW6hJnSPjzkaorIZaAykMM+UnpiwXqe3gl5mePG3b8Z7ehGDobjZt0CBSE1fYY7/9PQMaHFhsiHKQO+nijdoA==")   // https://gncel5.goldtowerumit1.workers.dev/apk
        const val MAX_APK_BYTES = 300L * 1024L * 1024L
        const val SHIZUKU_NEXT_URL = "https://github.com/rushiranpise/Shizuku-Next/releases"
        // ───── ÜmitTV'nin kendi (app modülü) EXPECTED_SIG_SHA256 ile AYNI şifreli metin: tek bir imza anahtarıyla
        // her ikisi de imzalanıyor, bu yüzden aynı SHA-256 beklenir. Kurulum yardımcısı başka bir anahtarla yeniden
        // imzalanmışsa (modlanmışsa) bu karşılaştırma başarısız olur ve uygulama çalışmayı reddeder.
        private val EXPECTED_SIG_SHA256 = sdeobf("TxmzIJG59Ex9hRjuLS/VMHxoS3bsgveHZrn++SDrOgKtVy4A6K6AxHkg/DruQxuo3a/0eoPblshnnBTZh2zhf07dH/PkumJiPocOul8nWVjG8gdsEl44UjL0O5Q=")
        private fun sKey(): ByteArray {
            val seed = ByteArray(32)
            var i = 0
            for (p in arrayOf(S_P1, S_P2, S_P3, S_P4)) for (v in p) { seed[i] = (v xor S_MASK).toByte(); i++ }
            return MessageDigest.getInstance("SHA-256").digest(seed)
        }
        private fun sdeobf(b64: String): String {
            val data = android.util.Base64.decode(b64, android.util.Base64.NO_WRAP)
            val iv = data.copyOfRange(0, 12)
            val ct = data.copyOfRange(12, data.size)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(sKey(), "AES"), GCMParameterSpec(128, iv))
            return String(c.doFinal(ct), Charsets.UTF_8)
        }

        /** Kurulum APK'sının GERÇEK imza(lar)ının SHA-256'sını hesaplar (kolon yok, büyük harf). API 28+'ta
         *  tüm imza geçmişini (signing lineage) kontrol eder; eskide tek imzaya bakar. */
        private fun signatureSha256List(ctx: Context): List<String> = try {
            val pm = ctx.packageManager
            val sigs: Array<android.content.pm.Signature> = if (Build.VERSION.SDK_INT >= 28) {
                val info = pm.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
                val h = info.signingInfo
                if (h != null && h.hasMultipleSigners()) h.apkContentsSigners else (h?.signingCertificateHistory ?: emptyArray())
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.GET_SIGNATURES).signatures ?: emptyArray()
            }
            sigs.map { sig ->
                MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                    .joinToString("") { "%02X".format(it) }
            }
        } catch (_: Throwable) { emptyList() }

        /** true: APK resmi anahtarla imzalı. false: başka bir anahtarla yeniden imzalanmış (modlanmış) — çalışmayı reddet. */
        fun hasValidSignature(ctx: Context): Boolean =
            try { EXPECTED_SIG_SHA256 in signatureSha256List(ctx) } catch (_: Throwable) { false }
        // Galatasaray teması: bordo zemin, kırmızı ana düğme, sarı vurgu
        const val BG = 0xFF14070A.toInt()
        const val CARD = 0xFF211014.toInt()
        const val ACCENT = 0xFFC8102E.toInt()      // ana (kırmızı) düğme
        const val ACCENT_DARK = 0xFF8F0A20.toInt()
        const val YEL = 0xFFFFC400.toInt()         // Galatasaray sarısı
        const val SEC = 0       // ikincil (sarı çerçeveli) düğme işareti
        const val LAV = 0xFFE9D8C0.toInt()         // nötr metin (sıcak krem)
        const val GREEN = 0xFF4ADE80.toInt()
        const val RED = 0xFFFF4D4D.toInt()
        const val ORANGE = 0xFFFFB020.toInt()
    }

    private val ui = Handler(Looper.getMainLooper())
    private var apk: File? = null
    private var info: InstallUtils.ApkInfo? = null
    private val tried = linkedSetOf<Method>()
    private var lastMethod: Method? = null
    private var waiting = false
    private var fixTried = false
    private var pendingClassic = false
    private var pendingShizukuInstall = false
    private var checkGen = 0

    private lateinit var scroll: ScrollView
    private lateinit var titleTv: TextView
    private lateinit var stateTv: TextView
    private lateinit var installBtn: Button
    private lateinit var updateCheckBtn: Button
    private lateinit var hintTv: TextView
    private lateinit var resultCard: LinearLayout
    private lateinit var helpCard: LinearLayout
    private lateinit var resultTv: TextView
    private lateinit var altBox: LinearLayout
    private lateinit var shizukuCard: LinearLayout
    private lateinit var shizukuTv: TextView
    private lateinit var shizukuBtn: Button
    private lateinit var aaCard: LinearLayout
    private lateinit var diagTv: TextView
    private lateinit var diagBtn: Button
    private lateinit var copyBtn: Button

    // ---- Yaşam döngüsü ----

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!hasValidSignature(this)) {
            showTamperBlock()
            return
        }
        buildUi()

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageReceiver, f, ContextCompat.RECEIVER_EXPORTED)

        Shizuku.addRequestPermissionResultListener(shizukuPermission)
        Shizuku.addBinderReceivedListenerSticky(shizukuChanged)
        Shizuku.addBinderDeadListener(shizukuDead)

        prepare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        prepare(intent)
    }

    override fun onResume() {
        super.onResume()
        // "Bilinmeyen uygulamalar" izni verilip geri dönüldüyse kurulum kendiliğinden başlar
        if (pendingClassic && packageManager.canRequestPackageInstalls()) {
            pendingClassic = false
            install(Method.CLASSIC)
            return
        }
        pendingClassic = false
        if (pendingShizukuInstall && packageManager.canRequestPackageInstalls()) {
            pendingShizukuInstall = false
            installEmbeddedShizuku()
            return
        }
        pendingShizukuInstall = false
        // Yükleyici iptal edildiyse bekleme durumundan çık
        if (waiting && info?.let { InstallUtils.status(this, it.pkg) } != InstallUtils.AAStatus.PENDING) {
            ui.postDelayed({ if (waiting && !isFinishing) { waiting = false; refresh() } }, 2500)
        }
        refresh()
    }

    override fun onDestroy() {
        try { unregisterReceiver(packageReceiver) } catch (_: Exception) {}
        Shizuku.removeRequestPermissionResultListener(shizukuPermission)
        Shizuku.removeBinderReceivedListener(shizukuChanged)
        Shizuku.removeBinderDeadListener(shizukuDead)
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---- APK hazırlığı ----

    /** Gömülü APK'yı (veya güncelleme için gönderilen APK'yı) kurulabilir bir dosyaya kopyalar. */
    private fun prepare(intent: Intent?) {
        stateTv.text = "Hazırlanıyor…"
        installBtn.isEnabled = false
        val incoming = intent?.data
        thread {
            val dir = File(filesDir, "apk").apply { mkdirs() }
            val embedded = File(dir, "app.apk")
            var err: String? = null
            try {
                val prefs = getSharedPreferences("k", MODE_PRIVATE)
                val stamp = packageManager.getPackageInfo(packageName, 0).lastUpdateTime
                if (!embedded.exists() || prefs.getLong("stamp", 0) != stamp) {
                    assets.open("app.apk").use { i -> embedded.outputStream().use { o -> i.copyTo(o) } }
                    prefs.edit().putLong("stamp", stamp).apply()
                }
            } catch (e: Exception) {
                err = "Kurulum dosyası bulunamadı (assets/app.apk)."
            }
            var chosen = embedded
            var chosenInfo = InstallUtils.apkInfo(this, embedded)
            if (incoming != null && chosenInfo != null) {
                try {
                    val upd = File(dir, "update.apk")
                    contentResolver.openInputStream(incoming)?.use { i -> upd.outputStream().use { o -> i.copyTo(o) } }
                    val ui2 = InstallUtils.apkInfo(this, upd)
                    // Sadece aynı uygulamanın daha yeni sürümü kabul edilir
                    if (ui2 != null && ui2.pkg == chosenInfo.pkg && ui2.versionCode >= chosenInfo.versionCode) {
                        chosen = upd; chosenInfo = ui2
                    }
                } catch (_: Exception) {}
            }
            if (chosenInfo == null && err == null) err = "Kurulum dosyası okunamadı."
            ui.post {
                if (err != null) {
                    stateTv.text = err
                    stateTv.setTextColor(RED)
                    return@post
                }
                apk = chosen
                info = chosenInfo
                updateCheckBtn.isEnabled = true
                refresh()
                if (chosen.name == "update.apk") setHint("Yeni sürüm (v${chosenInfo?.versionName}) alındı. GÜNCELLE'ye dokunun.", GREEN)
                checkRemoteUpdate(silent = true)
            }
        }
    }

    /** Sunucudaki APK'yı indirir, paket kimliğini ve sürümünü doğrular; yalnızca daha yeniyse seçer. */
    private fun checkRemoteUpdate(silent: Boolean = false) {
        if (!::updateCheckBtn.isInitialized || !::installBtn.isInitialized) return
        updateCheckBtn.isEnabled = false
        updateCheckBtn.text = "GÜNCELLEME KONTROL EDİLİYOR…"
        if (!silent) setHint("Sunucudaki ÜmitTV sürümü kontrol ediliyor…", ORANGE)
        thread {
            var message: String
            var color = LAV
            var selected: Pair<File, InstallUtils.ApkInfo>? = null
            try {
                val base = info ?: throw IllegalStateException("Önce kurulum paketi hazırlanmalı.")
                val dir = File(filesDir, "apk").apply { mkdirs() }
                val temp = File(dir, "remote.part")
                val remote = File(dir, "remote.apk")
                val conn = (URL(LATEST_APK_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 45000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
                    setRequestProperty("User-Agent", "UmitTV-Installer/1.0")
                    connect()
                }
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) throw IllegalStateException("Sunucu HTTP $code yanıtı verdi.")
                    if (conn.contentLengthLong > MAX_APK_BYTES) throw IllegalStateException("İndirilen dosya izin verilen boyutu aşıyor.")
                    conn.inputStream.use { input ->
                        temp.outputStream().buffered().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var total = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > MAX_APK_BYTES) throw IllegalStateException("APK dosyası çok büyük.")
                                output.write(buf, 0, n)
                            }
                        }
                    }
                } finally { conn.disconnect() }
                val remoteInfo = InstallUtils.apkInfo(this, temp)
                    ?: throw IllegalStateException("Sunucudan gelen dosya geçerli bir APK değil.")
                if (remoteInfo.pkg != base.pkg) throw IllegalStateException("Sunucudaki APK farklı uygulamaya ait (${remoteInfo.pkg}).")
                // En son görülen sunucu sürümünü sakla: başlık uygulama yeniden açılınca da güncel sürümü göstersin.
                run {
                    val kp = getSharedPreferences("k", MODE_PRIVATE)
                    if (remoteInfo.versionCode > kp.getLong("latest_code", 0L)) {
                        kp.edit().putLong("latest_code", remoteInfo.versionCode).putString("latest_name", remoteInfo.versionName).apply()
                    }
                }
                val installed = InstallUtils.installedVersion(this, base.pkg)
                val currentChosen = info?.versionCode ?: base.versionCode
                when {
                    remoteInfo.versionCode <= installed -> {
                        val instName = InstallUtils.installedVersionName(this, base.pkg) ?: installed.toString()
                        message = "ÜmitTV güncel. Sunucudaki v${remoteInfo.versionName}, kurulu v$instName sürümünden daha yeni değil."
                        color = GREEN
                    }
                    remoteInfo.versionCode <= currentChosen -> {
                        message = "Sunucu kontrol edildi. İndirilen v${remoteInfo.versionName} mevcut kurulum paketinden daha yeni değil."
                        color = LAV
                    }
                    else -> {
                        if (remote.exists()) remote.delete()
                        if (!temp.renameTo(remote)) { temp.copyTo(remote, overwrite = true); temp.delete() }
                        selected = remote to remoteInfo
                        message = "Yeni sürüm bulundu: v${remoteInfo.versionName}. GÜNCELLE düğmesi hazır."
                        color = GREEN
                    }
                }
                if (selected == null) temp.delete()
            } catch (e: Exception) {
                message = "Güncelleme kontrolü yapılamadı: ${e.message ?: e.javaClass.simpleName}"
                color = ORANGE
            }
            ui.post {
                updateCheckBtn.isEnabled = true
                updateCheckBtn.text = "GÜNCELLEMEYİ KONTROL ET"
                selected?.let { (file, apkInfo) ->
                    apk = file
                    info = apkInfo
                    refresh()
                    installBtn.text = "GÜNCELLE"
                }
                refresh()
                setHint(message, color)
            }
        }
    }

    // ---- Kurulum ----

    private fun chooseMethod(): Method = when {
        InstallUtils.isSamsung -> Method.CLASSIC              // Samsung'da Shizuku yöntemi engelleniyor
        ShizukuUtils.ready() -> Method.SHIZUKU
        InstallUtils.isXiaomi && InstallUtils.looksRooted() -> Method.ROOT
        else -> Method.CLASSIC
    }

    private fun available(m: Method) = when (m) {
        Method.CLASSIC -> true
        Method.SHIZUKU -> !InstallUtils.isSamsung
        Method.ROOT -> InstallUtils.looksRooted()
    }

    private fun install(method: Method?) {
        val f = apk ?: return
        val m = method ?: chooseMethod()
        if (m == Method.SHIZUKU && !ShizukuUtils.ready()) { showShizukuCard(); scrollTo(shizukuCard); return }

        lastMethod = m
        tried += m
        fixTried = false
        waiting = true
        altBox.visibility = View.GONE
        resultCard.visibility = View.GONE
        setHint("${m.title} ile yükleyici açılıyor…\nAçılan ekranda \"Yükle\" / \"Güncelle\"ye dokunun.", ORANGE)

        when (m) {
            Method.CLASSIC -> {
                if (!packageManager.canRequestPackageInstalls()) {
                    waiting = false
                    pendingClassic = true
                    AlertDialog.Builder(this)
                        .setTitle("Bir kerelik izin")
                        .setMessage("Açılacak ekranda \"Bu kaynaktan izin ver\" seçeneğini açıp geri dönün. Kurulum kendiliğinden başlayacak.")
                        .setPositiveButton("Tamam") { _, _ ->
                            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                        }
                        .setNegativeButton("İptal") { _, _ -> pendingClassic = false; refresh() }
                        .show()
                    return
                }
                try {
                    InstallUtils.grantToInstallers(this, InstallUtils.contentUri(this, f))
                    @Suppress("DEPRECATION")
                    startActivityForResult(InstallUtils.classicIntent(this, f), 100)
                } catch (e: Exception) {
                    failed("Yükleyici açılamadı: ${e.message}")
                }
            }
            Method.SHIZUKU -> thread {
                val ok = ShizukuUtils.launchInstaller(this, f)
                ui.post { if (!ok) failed("Shizuku ile yükleyici açılamadı. Shizuku'nun çalıştığından emin olun.") }
            }
            Method.ROOT -> thread {
                val uri = InstallUtils.contentUri(this, f)
                InstallUtils.grantToInstallers(this, uri)
                val (ok, _) = RootUtils.launchInstallerAsShell(uri.toString())
                ui.post { if (!ok) failed("Root izni verilmedi ya da yükleyici açılamadı.") }
            }
        }
    }

    private fun failed(msg: String) {
        waiting = false
        setHint(msg, RED)
        refresh()
        showDiag()
        scrollTo(helpCard)
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val pkg = i.data?.schemeSpecificPart ?: return
            if (pkg == info?.pkg) startCheck()
            // Gömülü Shizuku kurulunca kartı hemen güncelle
            if (pkg in SHIZUKU_PKGS) ui.post { if (!isFinishing) { showShizukuCard(); refresh() } }
        }
    }

    /** Kurulumdan sonra "Installed by / Requested by" bilgisini okur (en fazla 6 sn). */
    private fun startCheck() {
        val pkg = info?.pkg ?: return
        val gen = ++checkGen
        setHint("Kurulum kontrol ediliyor…", ORANGE)
        thread {
            val start = System.currentTimeMillis()
            var delay = 100L
            var st = InstallUtils.status(this, pkg)
            while (st == InstallUtils.AAStatus.PENDING && System.currentTimeMillis() - start < 6000) {
                Thread.sleep(delay)
                delay = (delay * 2).coerceAtMost(600)
                st = InstallUtils.status(this, pkg)
            }
            // Xiaomi/MIUI yükleyici bilgisini yok sayabiliyor: yetki varsa sonradan düzeltmeyi bir kez dene
            if (st == InstallUtils.AAStatus.INCOMPATIBLE && !fixTried) {
                fixTried = true
                val fixed = when {
                    lastMethod == Method.ROOT -> RootUtils.setInstaller(pkg)
                    ShizukuUtils.ready() -> ShizukuUtils.setInstaller(this, pkg)
                    else -> false
                }
                if (fixed) {
                    Thread.sleep(1200)
                    st = InstallUtils.status(this, pkg)
                }
            }
            val result = st
            ui.post {
                if (gen != checkGen || isFinishing) return@post
                waiting = false
                refresh()
                when (result) {
                    InstallUtils.AAStatus.COMPATIBLE -> {
                        setHint("Kurulum tamam! Son adım: Android Auto ayarı (aşağıda).", GREEN)
                        scrollTo(aaCard)
                    }
                    InstallUtils.AAStatus.INCOMPATIBLE -> {
                        val next = Method.values().firstOrNull { it !in tried && available(it) }
                        setHint(
                            if (next != null) "Uygulama kuruldu ama Android Auto kabul etmiyor. Aşağıdan \"${next.title} ile dene\"ye dokunun."
                            else "Bu telefonda denenen yöntemler işe yaramadı. Aşağıdaki açıklamaya bakın.", RED
                        )
                        scrollTo(resultCard)
                    }
                    else -> {}
                }
            }
        }
    }

    // ---- Ekranı güncelle ----

    private fun refresh() {
        val i = info ?: return
        installBtn.isEnabled = !waiting
        val st = InstallUtils.status(this, i.pkg)
        val installed = InstallUtils.installedVersion(this, i.pkg)
        val instName = InstallUtils.installedVersionName(this, i.pkg)
        // Başlıkta HER ZAMAN bilinen en güncel sürüm: gömülü paket, kurulu ÜmitTV (uygulama içinden güncellenmiş olabilir)
        // ve en son görülen sunucu sürümü arasından en yükseği (kapatıp açınca da kalır).
        var bestCode = i.versionCode
        var bestName = i.versionName
        if (instName != null && installed > bestCode) { bestCode = installed; bestName = instName }
        val kp = getSharedPreferences("k", MODE_PRIVATE)
        val seenCode = kp.getLong("latest_code", 0L)
        val seenName = kp.getString("latest_name", null)
        if (seenName != null && seenCode > bestCode) { bestCode = seenCode; bestName = seenName }
        titleTv.text = "v$bestName"
        when {
            st == InstallUtils.AAStatus.NOT_INSTALLED -> {
                stateTv.text = "Henüz kurulu değil"
                installBtn.text = "YÜKLE"
            }
            installed < i.versionCode -> {
                stateTv.text = "Kurulu v${instName ?: "?"} · yeni sürüm hazır: v${i.versionName}"
                installBtn.text = "GÜNCELLE"
            }
            else -> {
                stateTv.text = "Kurulu v${instName ?: i.versionName} (son sürüm)"
                installBtn.text = "TEKRAR YÜKLE"
            }
        }
        stateTv.setTextColor(LAV)
        if (waiting) installBtn.text = "BEKLENİYOR…"

        // Sonuç kartı
        resultCard.visibility = if (st == InstallUtils.AAStatus.NOT_INSTALLED) View.GONE else View.VISIBLE
        when (st) {
            InstallUtils.AAStatus.COMPATIBLE -> {
                resultTv.text = "Kurulum kaynağı uygun görünüyor"
                resultTv.setTextColor(GREEN)
            }
            InstallUtils.AAStatus.INCOMPATIBLE -> {
                resultTv.text = "Android Auto bu kurulumu kabul etmiyor\n\n" + InstallUtils.sourceSummary(this, i.pkg)
                resultTv.setTextColor(RED)
            }
            InstallUtils.AAStatus.PENDING -> {
                resultTv.text = "Kontrol ediliyor…"
                resultTv.setTextColor(ORANGE)
            }
            else -> {}
        }

        // Sorun tespiti: düğme her zaman görünür; uyumsuzsa rapor kendiliğinden yazılır
        diagBtn.visibility = View.VISIBLE
        diagBtn.text = if (diagTv.visibility == View.VISIBLE) "Yeniden kontrol et" else "Telefonumu kontrol et"
        if (st == InstallUtils.AAStatus.INCOMPATIBLE) showDiag()

        // Diğer yöntemler (sadece uyumsuzsa)
        altBox.removeAllViews()
        if (st == InstallUtils.AAStatus.INCOMPATIBLE && !waiting) {
            val order = Method.values().sortedBy { if (it in tried) 1 else 0 }
            for (m in order) if (available(m)) altBox.addView(button("${m.title} ile dene", SEC) { install(m) })
            altBox.visibility = View.VISIBLE
        } else altBox.visibility = View.GONE

        // Shizuku kartı her zaman görünür: kurulu mu, çalışıyor mu, izin var mı açıkça yazılır
        showShizukuCard()

        aaCard.visibility = if (st == InstallUtils.AAStatus.COMPATIBLE) View.VISIBLE else View.GONE
    }

    /** Telefonu inceleyip sorunun nedenini ve yapılacakları yazar. */
    private fun showDiag() {
        if (!InstallUtils.isSamsung) showShizukuCard()
        diagTv.text = colorizeReport(Diag.build(this, info?.pkg))
        diagTv.visibility = View.VISIBLE
        copyBtn.visibility = View.VISIBLE
    }

    /** Düz rapor metni (kopyalama için); ekranda ise SVG/vektör ikonlu, renkli hali gösterilir. */
    private var diagRaw = ""

    /** [OK] → sarı onay ikonu, [UYARI] → kırmızı çarpı ikonu, [BİLGİ] → bilgi ikonu (res/drawable/ic_*.xml, SVG'den üretildi). */
    private fun colorizeReport(raw: String): CharSequence {
        diagRaw = raw
        val sb = android.text.SpannableStringBuilder()
        var cur = 0
        val size = (diagTv.textSize * 1.15f).toInt()
        fun icon(res: Int, at: Int) {
            val d = ContextCompat.getDrawable(this, res) ?: return
            d.setBounds(0, 0, size, size)
            sb.setSpan(android.text.style.ImageSpan(d, android.text.style.ImageSpan.ALIGN_BOTTOM), at, at + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        for (line in raw.split('\n')) {
            val start = sb.length
            var color = 0
            var bold = false
            var res = 0
            var body = line
            when {
                line.startsWith("[OK] ") -> { cur = YEL; color = YEL; bold = true; res = R.drawable.ic_ok; body = line.removePrefix("[OK] ") }
                line.startsWith("[UYARI] ") -> { cur = RED; color = RED; bold = true; res = R.drawable.ic_warn; body = line.removePrefix("[UYARI] ") }
                line.startsWith("[BİLGİ] ") -> { cur = 0; res = R.drawable.ic_info; body = line.removePrefix("[BİLGİ] ") }
                line.startsWith("SONUÇ") -> {
                    cur = 0; bold = true
                    color = if (line.contains("Kurulum doğru")) YEL else if (line.contains("Önce")) 0 else RED
                }
                line.startsWith("     ") -> color = cur      // önceki satırın devamı aynı rengi alır
                else -> cur = 0
            }
            if (res != 0) { sb.append('\uFFFC').append("  "); icon(res, start) }
            sb.append(body).append('\n')
            val end = sb.length - 1
            if (color != 0) sb.setSpan(android.text.style.ForegroundColorSpan(color), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (bold) sb.setSpan(android.text.style.StyleSpan(Typeface.BOLD), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (sb.isNotEmpty() && sb[sb.length - 1] == '\n') sb.delete(sb.length - 1, sb.length)
        return sb
    }

    // ---- Gömülü Shizuku (assets/shizuku.apk) ----

    private fun hasEmbeddedShizuku(): Boolean = try { assets.open("shizuku.apk").close(); true } catch (_: Exception) { false }

    /** assets/shizuku.apk dosyasını kopyalayıp sistem yükleyicisiyle kurar (aynı "bilinmeyen kaynak" izniyle). */
    private fun installEmbeddedShizuku() {
        if (!packageManager.canRequestPackageInstalls()) {
            pendingShizukuInstall = true
            AlertDialog.Builder(this)
                .setTitle("Bir kerelik izin")
                .setMessage("Açılacak ekranda \"Bu kaynaktan izin ver\" seçeneğini açıp geri dönün. Shizuku kurulumu kendiliğinden başlayacak.")
                .setPositiveButton("Tamam") { _, _ ->
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                }
                .setNegativeButton("İptal") { _, _ -> pendingShizukuInstall = false }
                .show()
            return
        }
        setHint("Shizuku kurulum ekranı açılıyor…", ORANGE)
        thread {
            var err: String? = null
            var file: File? = null
            try {
                val dir = File(filesDir, "apk").apply { mkdirs() }
                val f = File(dir, "shizuku.apk")
                assets.open("shizuku.apk").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                file = f
            } catch (e: Exception) { err = "Gömülü Shizuku dosyası okunamadı." }
            ui.post {
                if (isFinishing) return@post
                val f = file
                if (f == null) { setHint(err ?: "Shizuku kurulamadı.", RED); return@post }
                try {
                    InstallUtils.grantToInstallers(this, InstallUtils.contentUri(this, f))
                    @Suppress("DEPRECATION")
                    startActivityForResult(InstallUtils.classicIntent(this, f), 101)
                } catch (e: Exception) {
                    setHint("Shizuku yükleyicisi açılamadı: ${e.message}", RED)
                }
            }
        }
    }

    private fun showShizukuCard() {
        shizukuCard.visibility = View.VISIBLE
        val xiaomi = if (InstallUtils.isXiaomi)
            "\n\nXiaomi / POCO / Redmi: Geliştirici seçeneklerinde \"USB ile yükle\" ve \"USB hata ayıklama (Güvenlik ayarları)\" açık olmalı. Bu telefonlarda çoğu zaman root gerekir." else ""
        val mgr = InstallUtils.shizukuManagerPackage(this)
        when {
            ShizukuUtils.ready() -> {
                shizukuTv.text = "Shizuku yüklü, çalışıyor ve izin verilmiş." +
                    (if (InstallUtils.isSamsung) " Samsung'da normal yöntem kullanılır; Shizuku gerekirse hazır bekliyor." else " Gerekirse yukarıdan \"Shizuku ile dene\"ye dokunun.") + xiaomi
                shizukuTv.setTextColor(YEL); shizukuTv.typeface = Typeface.DEFAULT_BOLD
                shizukuBtn.visibility = View.GONE
            }
            ShizukuUtils.isAvailable() -> {
                shizukuTv.text = "Shizuku yüklü ve çalışıyor, ama Kurulum'a izin verilmemiş.$xiaomi"
                shizukuTv.setTextColor(RED); shizukuTv.typeface = Typeface.DEFAULT_BOLD
                shizukuBtn.text = "Shizuku izni ver"
                shizukuBtn.visibility = View.VISIBLE
                shizukuBtn.setOnClickListener { try { Shizuku.requestPermission(SHIZUKU_REQ) } catch (_: Throwable) {} }
            }
            mgr != null -> {
                shizukuTv.setTextColor(RED); shizukuTv.typeface = Typeface.DEFAULT_BOLD
                shizukuTv.text = "Shizuku yüklü ama çalışmıyor. Shizuku'yu açıp \"Başlat\"a dokunun, sonra buraya dönün.$xiaomi"
                shizukuBtn.text = "Shizuku'yu aç"
                shizukuBtn.visibility = View.VISIBLE
                shizukuBtn.setOnClickListener { packageManager.getLaunchIntentForPackage(mgr)?.let { startActivity(it) } }
            }
            hasEmbeddedShizuku() -> {
                shizukuTv.setTextColor(LAV); shizukuTv.typeface = Typeface.DEFAULT
                shizukuTv.text = "Shizuku bu uygulamanın içinde hazır; internet gerekmez. Tek dokunuşla kurun, " +
                    "sonra Shizuku'yu açıp başlatın.$xiaomi"
                shizukuBtn.text = "Shizuku'yu kur"
                shizukuBtn.visibility = View.VISIBLE
                shizukuBtn.setOnClickListener { installEmbeddedShizuku() }
            }
            else -> {
                shizukuTv.setTextColor(LAV); shizukuTv.typeface = Typeface.DEFAULT
                shizukuTv.text = "Normal yöntem bu telefonda yetmezse Shizuku gerekir. Shizuku-Next'i indirip kurun; " +
                    "telefon her açıldığında Wi-Fi olmadan da kendiliğinden başlayabilir.$xiaomi"
                shizukuBtn.text = "Shizuku-Next'i indir"
                shizukuBtn.visibility = View.VISIBLE
                shizukuBtn.setOnClickListener { openUrl(SHIZUKU_NEXT_URL) }
            }
        }
    }

    private val shizukuPermission = Shizuku.OnRequestPermissionResultListener { code, _ ->
        if (code == SHIZUKU_REQ) ui.post { refresh(); showShizukuCard() }
    }
    private val shizukuChanged = Shizuku.OnBinderReceivedListener { ui.post { if (shizukuCard.visibility == View.VISIBLE) showShizukuCard() } }
    private val shizukuDead = Shizuku.OnBinderDeadListener { ui.post { if (shizukuCard.visibility == View.VISIBLE) showShizukuCard() } }

    // ---- Yardımcılar ----

    private fun openAndroidAutoSettings() {
        val aa = "com.google.android.projection.gearhead"
        try {
            startActivity(Intent("$aa.SETTINGS").setPackage(aa).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            try {
                startActivity(Intent().setClassName(aa, "$aa.companion.settings.DefaultSettingsActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e2: Exception) {
                setHint("Android Auto bu telefonda bulunamadı.", RED)
            }
        }
    }

    private fun openUrl(u: String) = try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (_: Exception) {}

    private fun setHint(s: String, color: Int) {
        hintTv.text = s
        hintTv.setTextColor(color)
        hintTv.visibility = if (s.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun scrollTo(v: View) = scroll.post { scroll.smoothScrollTo(0, v.top) }

    /** İmza eşleşmezse (modlanmış/yeniden paketlenmiş APK): hiçbir kurulum işlevi kurulmadan sade uyarı ekranı gösterilir. */
    private fun showTamperBlock() {
        window.statusBarColor = BG
        window.navigationBarColor = BG
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(28))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF2E0A12.toInt(), BG))
        }
        col.addView(text("ÜmitTV Kurulum", 20f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER })
        col.addView(text(
            "Bu kurulum dosyası resmi ÜmitTV imzasıyla eşleşmiyor. Değiştirilmiş ya da farklı bir kaynaktan paketlenmiş olabilir; " +
                "güvenlik nedeniyle kurulum burada durduruldu.\n\nLütfen ÜmitTV'yi yalnızca resmi kaynaktan indirin.",
            15f, 0xFFD9C7B0.toInt()
        ).apply { gravity = Gravity.CENTER; setPadding(0, dp(16), 0, 0) })
        setContentView(col)
    }

    // ---- Arayüz (kod ile; XML yok) ----

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun round(color: Int, r: Int = 18) = GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }

    private fun text(s: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setLineSpacing(0f, 1.15f)
    }

    private fun button(s: String, color: Int, big: Boolean = false, click: () -> Unit) = Button(this).apply {
        text = s
        isAllCaps = false
        textSize = if (big) 22f else 17f
        val outline = color == SEC
        setTextColor(if (outline) YEL else Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            if (outline) intArrayOf(0, 0) else intArrayOf(ACCENT, ACCENT_DARK)
        ).apply {
            cornerRadius = dp(if (big) 22 else 16).toFloat()
            if (outline) setStroke(dp(2), YEL)
        }
        elevation = dp(2).toFloat()
        stateListAnimator = null
        setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(if (big) 68 else 52)).apply { topMargin = dp(12) }
    }

    private fun card(title: String, iconRes: Int? = null): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = android.graphics.drawable.LayerDrawable(arrayOf(
            GradientDrawable().apply { setColor(ACCENT); cornerRadius = dp(20).toFloat() },
            GradientDrawable().apply {
                setColor(CARD); cornerRadius = dp(20).toFloat(); setStroke(dp(1), 0xFF3A1A20.toInt())
            }
        )).apply { setLayerInset(1, dp(4), 0, 0, 0) }
        setPadding(dp(18), dp(18), dp(18), dp(20))
        elevation = dp(2).toFloat()
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }
        if (title.isNotEmpty()) {
            val head = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            if (iconRes != null) {
                val iv = ImageView(this@MainActivity).apply {
                    setImageResource(iconRes)
                    imageTintList = android.content.res.ColorStateList.valueOf(YEL)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                head.addView(iv, LinearLayout.LayoutParams(dp(23), dp(23)).apply { rightMargin = dp(10) })
            }
            head.addView(text(title, 18f, YEL, bold = true))
            addView(head)
        }
    }

    private fun buildUi() {
        window.statusBarColor = BG
        window.navigationBarColor = BG
        window.decorView.systemUiVisibility = 0
        scroll = ScrollView(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF2E0A12.toInt(), BG))
            isFillViewport = true
            clipToPadding = false
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(30))
        }
        scroll.addView(col)
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            } else v.setPadding(
                insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                insets.systemWindowInsetRight, insets.systemWindowInsetBottom
            )
            insets
        }

        // Üst marka alanı: sol üstte küçük, saydam logo + başlık ve dinamik sürüm rozeti
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.umit_logo)
            adjustViewBounds = true                 // oran korunur, kırpma/taşma olmaz
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "ÜmitTV Kurulum"
        }
        header.addView(logo, LinearLayout.LayoutParams(dp(104), LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(14) })
        val headText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headText.addView(text("Kurulum Merkezi", 21f, Color.WHITE, bold = true))
        titleTv = text("v…", 14f, 0xFF3B0B14.toInt(), bold = true).apply {
            background = round(YEL, 99)
            setPadding(dp(12), dp(3), dp(12), dp(3))
        }
        headText.addView(titleTv, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })
        header.addView(headText, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(header)
        col.addView(text("Android Auto için hızlı ve güvenli kurulum", 14f, 0xFFBFA995.toInt()).apply {
            setPadding(dp(2), dp(10), 0, dp(4))
        })

        // 1) Yükle
        val c1 = card("Uygulamayı yükle", R.drawable.ic_install)
        stateTv = text("Hazırlanıyor…", 14f, 0xFFE9D8C0.toInt()).apply {
            setPadding(0, dp(12), 0, dp(2))
        }
        c1.addView(stateTv)
        installBtn = button("YÜKLE", ACCENT, big = true) { install(null) }
        c1.addView(installBtn)
        updateCheckBtn = button("GÜNCELLEMEYİ KONTROL ET", SEC) { checkRemoteUpdate(silent = false) }.apply { isEnabled = false }
        c1.addView(updateCheckBtn)
        hintTv = text("", 14f).apply {
            visibility = View.GONE
            setPadding(0, dp(12), 0, 0)
        }
        c1.addView(hintTv)
        col.addView(c1)

        // 2) Kontrol
        resultCard = card("Kurulum durumu", R.drawable.ic_status).apply { visibility = View.GONE }
        resultTv = text("", 15f, bold = true).apply { setPadding(0, dp(12), 0, 0) }
        resultCard.addView(resultTv)
        altBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        resultCard.addView(altBox)
        col.addView(resultCard)

        // Yardım / tanılama
        helpCard = card("Yardım ve tanılama", R.drawable.ic_search)
        helpCard.addView(text(
            "Kurulum tamamlanmazsa veya ÜmitTV Android Auto'da görünmezse telefonunuzu tarayın. Eksik ayarlar ve önerilen adımlar burada gösterilir.",
            14f, 0xFFD9C7B0.toInt()
        ).apply { setPadding(0, dp(10), 0, 0) })
        diagBtn = button("Telefonu kontrol et", ACCENT) { showDiag(); scrollTo(helpCard) }
        helpCard.addView(diagBtn)
        diagTv = text("", 14f).apply {
            visibility = View.GONE
            setPadding(0, dp(14), 0, 0)
            setTextIsSelectable(true)
            setLineSpacing(dp(2).toFloat(), 1.08f)
        }
        helpCard.addView(diagTv)
        copyBtn = button("Tanılama raporunu kopyala", SEC) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("ÜmitTV rapor", diagRaw))
            android.widget.Toast.makeText(this, "Rapor kopyalandı", android.widget.Toast.LENGTH_SHORT).show()
        }
        copyBtn.visibility = View.GONE
        helpCard.addView(copyBtn)
        col.addView(helpCard)

        // Shizuku yardım
        shizukuCard = card("Shizuku bağlantısı", R.drawable.ic_shield).apply { visibility = View.GONE }
        shizukuTv = text("", 14f, 0xFFD9C7B0.toInt()).apply { setPadding(0, dp(10), 0, 0) }
        shizukuCard.addView(shizukuTv)
        shizukuBtn = button("Shizuku'yu aç", SEC) {}
        shizukuCard.addView(shizukuBtn)
        shizukuCard.addView(text(
            "Shizuku nasıl başlatılır (Android 11 ve üstü, Wi-Fi gerekir):\n" +
                "1. Ayarlar → Telefon hakkında → Derleme numarası'na 7 kez dokunun.\n" +
                "2. Geliştirici seçenekleri → Kablosuz hata ayıklama'yı açın.\n" +
                "3. Shizuku'yu açın, eşleştirme koduyla başlatın.\n" +
                "4. Shizuku çalışınca buraya dönüp izin verin.", 13f, 0xFFBFA995.toInt()
        ).apply { setPadding(0, dp(12), 0, 0) })
        shizukuCard.addView(button("Geliştirici seçeneklerini aç", SEC) {
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
            catch (_: Exception) { try { startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) } catch (_: Exception) {} }
        })
        col.addView(shizukuCard)

        // Android Auto ayarı
        aaCard = card("Android Auto ayarı", R.drawable.ic_car).apply { visibility = View.GONE }
        aaCard.addView(text(
            "1. Android Auto ayarlarını açın.\n" +
                "2. Sürüm satırına 10 kez dokunup geliştirici modunu etkinleştirin.\n" +
                "3. Menüden Geliştirici ayarları'na girin.\n" +
                "4. Bilinmeyen kaynaklar seçeneğini açın.\n" +
                "5. Telefonu araca yeniden bağlayın; gerekirse Başlatıcıyı özelleştir bölümünden ÜmitTV'yi etkinleştirin.",
            14f, 0xFFD9C7B0.toInt()
        ).apply { setPadding(0, dp(10), 0, 0) })
        aaCard.addView(button("Android Auto ayarlarını aç", ACCENT) { openAndroidAutoSettings() })
        aaCard.addView(button("ÜmitTV'yi aç", SEC) {
            info?.pkg?.let { p -> packageManager.getLaunchIntentForPackage(p)?.let { startActivity(it) } }
        })
        col.addView(aaCard)

        // Sık sorunlar
        val fc = card("Sorun giderme", R.drawable.ic_tools)
        fc.addView(text(
            "Android Auto'da görünmüyor\n" +
            "Kurulum kaynağını ve Android Auto geliştirici ayarlarındaki Bilinmeyen kaynaklar seçeneğini kontrol edin.\n\n" +
            "Samsung cihazlarda\n" +
            "Güvenlik ve gizlilik ayarlarından Auto Blocker durumunu kontrol edin. Gerekirse ÜmitTV için pil kullanımını Kısıtlama yok yapın.\n\n" +
            "Kuruldu ama başlatıcıda yok\n" +
            "Android Auto → Başlatıcıyı özelleştir bölümünde ÜmitTV'nin işaretli olduğunu doğrulayın.\n\n" +
            "Güncelleme\n" +
            "Yeni sürümü bu Kurulum uygulamasından yükleyin; kurulum yardımcısını telefonda tutun.\n\n" +
            "Sorun devam ederse\n" +
            "Yardım ve tanılama bölümünden rapor oluşturup destek ekibine gönderin.",
            14f, 0xFFD9C7B0.toInt()
        ).apply { setPadding(0, dp(12), 0, 0); setLineSpacing(dp(2).toFloat(), 1.08f) })
        col.addView(fc)

        col.addView(text(
            "ÜmitTV  •  ÜmitMod", 12f, 0xFF9C8576.toInt()
        ).apply { setPadding(0, dp(24), 0, dp(8)); gravity = Gravity.CENTER })

        setContentView(scroll)
    }
}
