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
        const val LATEST_APK_URL = "https://gncel5.goldtowerumit1.workers.dev/apk"
        const val MAX_APK_BYTES = 300L * 1024L * 1024L
        const val SHIZUKU_NEXT_URL = "https://github.com/rushiranpise/Shizuku-Next/releases"
        const val BG = 0xFF1A0B3D.toInt()
        const val CARD = 0xFF2A1368.toInt()
        const val ACCENT = 0xFF8B5CF6.toInt()
        const val LAV = 0xFFC9B6F5.toInt()
        const val GREEN = 0xFF34D399.toInt()
        const val RED = 0xFFF87171.toInt()
        const val ORANGE = 0xFFFBBF24.toInt()
    }

    private val ui = Handler(Looper.getMainLooper())
    private var apk: File? = null
    private var info: InstallUtils.ApkInfo? = null
    private val tried = linkedSetOf<Method>()
    private var lastMethod: Method? = null
    private var waiting = false
    private var fixTried = false
    private var pendingClassic = false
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
                val installed = InstallUtils.installedVersion(this, base.pkg)
                val currentChosen = info?.versionCode ?: base.versionCode
                when {
                    remoteInfo.versionCode <= installed -> {
                        message = "ÜmitTV güncel. Sunucudaki v${remoteInfo.versionName}, kurulu v${installed} sürümünden daha yeni değil."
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
        titleTv.text = "ÜmitTV  v${i.versionName}"
        val st = InstallUtils.status(this, i.pkg)
        val installed = InstallUtils.installedVersion(this, i.pkg)
        when {
            st == InstallUtils.AAStatus.NOT_INSTALLED -> {
                stateTv.text = "Henüz kurulu değil"
                installBtn.text = "YÜKLE"
            }
            installed < i.versionCode -> {
                stateTv.text = "Kurulu · yeni sürüm hazır"
                installBtn.text = "GÜNCELLE"
            }
            else -> {
                stateTv.text = "Kurulu (son sürüm)"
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
            for (m in order) if (available(m)) altBox.addView(button("${m.title} ile dene", CARD) { install(m) })
            altBox.visibility = View.VISIBLE
        } else altBox.visibility = View.GONE

        // Shizuku kartı: uyumsuzsa ya da Shizuku zaten kuruluysa göster
        if (st == InstallUtils.AAStatus.INCOMPATIBLE && !InstallUtils.isSamsung) showShizukuCard()
        else if (shizukuCard.visibility == View.VISIBLE) showShizukuCard()

        aaCard.visibility = if (st == InstallUtils.AAStatus.COMPATIBLE) View.VISIBLE else View.GONE
    }

    /** Telefonu inceleyip sorunun nedenini ve yapılacakları yazar. */
    private fun showDiag() {
        if (!InstallUtils.isSamsung) showShizukuCard()
        diagTv.text = Diag.build(this, info?.pkg)
        diagTv.visibility = View.VISIBLE
        copyBtn.visibility = View.VISIBLE
    }

    private fun showShizukuCard() {
        shizukuCard.visibility = View.VISIBLE
        val xiaomi = if (InstallUtils.isXiaomi)
            "\n\nXiaomi / POCO / Redmi: Geliştirici seçeneklerinde \"USB ile yükle\" ve \"USB hata ayıklama (Güvenlik ayarları)\" açık olmalı. Bu telefonlarda çoğu zaman root gerekir." else ""
        val mgr = InstallUtils.shizukuManagerPackage(this)
        when {
            ShizukuUtils.ready() -> {
                shizukuTv.text = "✅  Shizuku hazır. Yukarıdan \"Shizuku ile dene\"ye dokunun.$xiaomi"
                shizukuBtn.visibility = View.GONE
            }
            ShizukuUtils.isAvailable() -> {
                shizukuTv.text = "Shizuku çalışıyor ama izin verilmemiş.$xiaomi"
                shizukuBtn.text = "Shizuku izni ver"
                shizukuBtn.visibility = View.VISIBLE
                shizukuBtn.setOnClickListener { try { Shizuku.requestPermission(SHIZUKU_REQ) } catch (_: Throwable) {} }
            }
            mgr != null -> {
                shizukuTv.text = "Shizuku kurulu ama çalışmıyor. Shizuku'yu açıp \"Başlat\"a dokunun, sonra buraya dönün.$xiaomi"
                shizukuBtn.text = "Shizuku'yu aç"
                shizukuBtn.visibility = View.VISIBLE
                shizukuBtn.setOnClickListener { packageManager.getLaunchIntentForPackage(mgr)?.let { startActivity(it) } }
            }
            else -> {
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
        setTextColor(Color.WHITE)
        if (big) typeface = Typeface.DEFAULT_BOLD
        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            if (color == ACCENT) intArrayOf(0xFF9B6BFF.toInt(), 0xFF7545E8.toInt()) else intArrayOf(color, color)
        ).apply { cornerRadius = dp(if (big) 22 else 16).toFloat() }
        elevation = dp(2).toFloat()
        stateListAnimator = null
        setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(if (big) 68 else 52)).apply { topMargin = dp(12) }
    }

    private fun card(title: String, iconRes: Int? = null): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF261747.toInt(), 0xFF1D1436.toInt())
        ).apply { cornerRadius = dp(22).toFloat(); setStroke(dp(1), 0xFF49336F.toInt()) }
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
                    imageTintList = android.content.res.ColorStateList.valueOf(LAV)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                head.addView(iv, LinearLayout.LayoutParams(dp(23), dp(23)).apply { rightMargin = dp(10) })
            }
            head.addView(text(title, 18f, LAV, bold = true))
            addView(head)
        }
    }

    private fun buildUi() {
        window.statusBarColor = 0xFF100B22.toInt()
        window.navigationBarColor = 0xFF100B22.toInt()
        window.decorView.systemUiVisibility = 0
        scroll = ScrollView(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF100B22.toInt(), 0xFF160D2D.toInt()))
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

        // Üst marka alanı
        val eyebrow = text("ÜMİTMOD  /  KURULUM MERKEZİ", 11f, 0xFFB8A2E8.toInt(), bold = true)
        eyebrow.letterSpacing = 0.12f
        col.addView(eyebrow)
        titleTv = text("ÜmitTV", 34f, Color.WHITE, bold = true).apply {
            setPadding(0, dp(5), 0, 0)
        }
        col.addView(titleTv)
        col.addView(text("Android Auto için hızlı ve güvenli kurulum", 14f, 0xFFB8AECF.toInt()).apply {
            setPadding(0, dp(2), 0, dp(4))
        })

        // 1) Yükle
        val c1 = card("Uygulamayı yükle", R.drawable.ic_install)
        stateTv = text("Hazırlanıyor…", 14f, 0xFFD6C9F2.toInt()).apply {
            setPadding(0, dp(12), 0, dp(2))
        }
        c1.addView(stateTv)
        installBtn = button("YÜKLE", ACCENT, big = true) { install(null) }
        c1.addView(installBtn)
        updateCheckBtn = button("GÜNCELLEMEYİ KONTROL ET", 0xFF38245E.toInt()) { checkRemoteUpdate(silent = false) }.apply { isEnabled = false }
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
            14f, 0xFFE5DDF5.toInt()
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
        copyBtn = button("Tanılama raporunu kopyala", 0xFF38245E.toInt()) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("ÜmitTV rapor", diagTv.text))
            android.widget.Toast.makeText(this, "Rapor kopyalandı", android.widget.Toast.LENGTH_SHORT).show()
        }
        copyBtn.visibility = View.GONE
        helpCard.addView(copyBtn)
        col.addView(helpCard)

        // Shizuku yardım
        shizukuCard = card("Shizuku bağlantısı", R.drawable.ic_shield).apply { visibility = View.GONE }
        shizukuTv = text("", 14f, 0xFFE5DDF5.toInt()).apply { setPadding(0, dp(10), 0, 0) }
        shizukuCard.addView(shizukuTv)
        shizukuBtn = button("Shizuku'yu aç", 0xFF38245E.toInt()) {}
        shizukuCard.addView(shizukuBtn)
        shizukuCard.addView(text(
            "Shizuku nasıl başlatılır (Android 11 ve üstü, Wi-Fi gerekir):\n" +
                "1. Ayarlar → Telefon hakkında → Derleme numarası'na 7 kez dokunun.\n" +
                "2. Geliştirici seçenekleri → Kablosuz hata ayıklama'yı açın.\n" +
                "3. Shizuku'yu açın, eşleştirme koduyla başlatın.\n" +
                "4. Shizuku çalışınca buraya dönüp izin verin.", 13f, 0xFFC9BEDF.toInt()
        ).apply { setPadding(0, dp(12), 0, 0) })
        shizukuCard.addView(button("Geliştirici seçeneklerini aç", 0xFF38245E.toInt()) {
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
            14f, 0xFFE5DDF5.toInt()
        ).apply { setPadding(0, dp(10), 0, 0) })
        aaCard.addView(button("Android Auto ayarlarını aç", ACCENT) { openAndroidAutoSettings() })
        aaCard.addView(button("ÜmitTV'yi aç", 0xFF38245E.toInt()) {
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
            14f, 0xFFE5DDF5.toInt()
        ).apply { setPadding(0, dp(12), 0, 0); setLineSpacing(dp(2).toFloat(), 1.08f) })
        col.addView(fc)

        col.addView(text(
            "ÜmitTV  •  ÜmitMod", 12f, 0xFF8F80AD.toInt()
        ).apply { setPadding(0, dp(24), 0, dp(8)); gravity = Gravity.CENTER })

        setContentView(scroll)
    }
}
