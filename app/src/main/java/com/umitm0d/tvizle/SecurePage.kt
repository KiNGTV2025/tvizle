package com.umitm0d.tvizle

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Arrays
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Sayfa APK'da DÜZ HTML olarak bulunmaz. Sunucudan ŞİFRELİ blob (UTV1 biçimi) çekilir,
 * anahtar yalnızca Worker'dan (/pk) alınır, çözülen HTML sadece bellekte tutulur.
 *
 * Blob: "UTV1" | buildId(16) | iv(12) | AES-256-GCM(gzip(html)) + tag(16)
 * Çevrimdışı: şifreli blob + anahtar (Android Keystore ile sarılı) dosyada saklanır; düz HTML asla diske yazılmaz.
 */
object SecurePage {
    private const val KS_ALIAS = "utv_pk_wrap"

    // Önbellek bu süreden eskiyse soğuk açılışta taze blobu en fazla COLD_WAIT_MS kadar beklenir (yeni sürüm
    // eski sayfa açılıp "Yenile" şeridi çıkmadan doğrudan gelsin). Güncel önbellekte beklemeden açılır.
    private const val STALE_AFTER_MS = 15 * 60 * 1000L
    private const val COLD_WAIT_MS = 1_200L
    // Sayfa yenilemesi (Yenile düğmesi / otomatik tekrar): sürmekte olan indirmeyi en fazla bu kadar bekle.
    private const val RELOAD_WAIT_MS = 8_000L
    // Az önce tamamlanmış bir yenilemeyi bu süre içinde tekrar indirme (art arda yenilemede ağ/CPU israfı olmasın).
    private const val REFRESH_REUSE_MS = 3_000L

    private val refreshLock = Any()
    @Volatile private var refreshLatch: CountDownLatch? = null
    @Volatile private var refreshFinishedAt = 0L

    /**
     * cacheFirst=true: önbellekte şifreli blob + sarılı anahtar varsa HTML ağa gitmeden hemen döner;
     * taze blob arka planda (düşük öncelikli, tek seferde) indirilip önbelleğe yazılır.
     * awaitFresh=true (sayfa yenileme): sürmekte olan/yeni başlatılan indirmeyi bekleyip EN TAZE sürümü verir;
     * böylece "Yenile" bir basışta yeni sürümü getirir, eski kopya + tekrar yenileme döngüsü olmaz.
     * Önbellek yoksa/çözülemezse eski davranış: ağdan indir.
     */
    fun load(ctx: Context, blobUrl: String, keyUrls: List<String>, appSecret: String, certSha: String,
             cacheFirst: Boolean = false, awaitFresh: Boolean = false): ByteArray? {
        if (cacheFirst) {
            val cacheFile = File(ctx.filesDir, ".pg")
            val stale = cacheFile.exists() && System.currentTimeMillis() - cacheFile.lastModified() > STALE_AFTER_MS
            if (awaitFresh || stale) {
                val latch = startRefresh(ctx, blobUrl, keyUrls, appSecret, certSha)
                runCatching { latch.await(if (awaitFresh) RELOAD_WAIT_MS else COLD_WAIT_MS, TimeUnit.MILLISECONDS) }
                runCatching { loadCached(ctx) }.getOrNull()?.let { return it }
                return loadNet(ctx, blobUrl, keyUrls, appSecret, certSha)
            }
            val cached = runCatching { loadCached(ctx) }.getOrNull()
            if (cached != null) {
                startRefresh(ctx, blobUrl, keyUrls, appSecret, certSha)
                return cached
            }
        }
        return loadNet(ctx, blobUrl, keyUrls, appSecret, certSha)
    }

    /** Tek bir arka plan yenilemesi çalıştırır; sürüyorsa (ya da az önce bittiyse) aynı kilidi döndürür. */
    private fun startRefresh(ctx: Context, blobUrl: String, keyUrls: List<String>, appSecret: String, certSha: String): CountDownLatch {
        val app = ctx.applicationContext
        return synchronized(refreshLock) {
            val running = refreshLatch
            val reusable = running != null &&
                (running.count > 0L || System.currentTimeMillis() - refreshFinishedAt < REFRESH_REUSE_MS)
            if (reusable && running != null) {
                running
            } else {
                val latch = CountDownLatch(1)
                refreshLatch = latch
                Thread(Runnable {
                    try {
                        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
                        runCatching { refreshCache(app, blobUrl, keyUrls, appSecret, certSha) }
                    } finally {
                        refreshFinishedAt = System.currentTimeMillis()
                        latch.countDown()
                    }
                }, "utv-page-refresh").start()
                latch
            }
        }
    }

    /**
     * Taze blobu indirir; önbellektekiyle birebir aynıysa şifre çözme/anahtar işi yapmadan çıkar (açılışta WebView
     * sayfayı ayrıştırırken CPU'yu boşuna yormaz). Farklıysa GCM doğrulamasıyla sınar ve ATOMİK yazar
     * (güncelleme sırasında süreç öldürülse bile yarım/bozuk önbellek kalmaz).
     */
    private fun refreshCache(ctx: Context, blobUrl: String, keyUrls: List<String>, appSecret: String, certSha: String) {
        val dir = ctx.filesDir
        val cacheBlob = File(dir, ".pg")
        val bust = blobUrl + (if (blobUrl.contains('?')) "&" else "?") + "_=" + System.currentTimeMillis()
        val fresh = download(bust)
        if (fresh.size < 4 + 16 + 12 + 16 || String(fresh, 0, 4, Charsets.US_ASCII) != "UTV1") return
        val idHex = hex(fresh.copyOfRange(4, 20))
        val cached = runCatching { if (cacheBlob.exists()) cacheBlob.readBytes() else null }.getOrNull()
        if (cached != null && Arrays.equals(cached, fresh) && File(dir, ".pk_$idHex").exists()) {
            runCatching { cacheBlob.setLastModified(System.currentTimeMillis()) }   // "az önce doğrulandı"
            return
        }
        val key = getKey(ctx, fresh.copyOfRange(4, 20), keyUrls, appSecret, certSha) ?: return
        runCatching { decrypt(fresh, key) }.getOrNull() ?: return
        writeAtomically(cacheBlob, fresh)
        pruneKeys(dir, idHex)
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) { target.writeBytes(bytes); tmp.delete() }
        }
    }

    /** Eski build anahtarlarını, yeni blob güvenle yazıldıktan SONRA temizle. */
    private fun pruneKeys(dir: File, keepIdHex: String) {
        dir.listFiles { x -> x.name.startsWith(".pk_") && x.name != ".pk_$keepIdHex" }?.forEach { it.delete() }
    }

    /** Yalnızca yerel veriyle (ağ yok): önbellekteki blob + Keystore ile sarılı anahtar. */
    private fun loadCached(ctx: Context): ByteArray? {
        val started = android.os.SystemClock.elapsedRealtime()
        val blob = File(ctx.filesDir, ".pg").takeIf { it.exists() }?.readBytes() ?: return null
        if (blob.size < 4 + 16 + 12 + 16 || String(blob, 0, 4, Charsets.US_ASCII) != "UTV1") return null
        val keyFile = File(ctx.filesDir, ".pk_" + hex(blob.copyOfRange(4, 20)))
        if (!keyFile.exists()) return null
        val key = unwrap(keyFile.readBytes())
        val html = decrypt(blob, key)
        android.util.Log.i("UmitBootPerf", "cache_load_ms=${android.os.SystemClock.elapsedRealtime() - started} blob_bytes=${blob.size} html_bytes=${html.size}")
        return html
    }

    private fun loadNet(ctx: Context, blobUrl: String, keyUrls: List<String>, appSecret: String, certSha: String): ByteArray? {
        val dir = ctx.filesDir
        val cacheBlob = File(dir, ".pg")
        // 1) ağdan taze blob; olmazsa önbellekteki şifreli kopya
        val bust = blobUrl + (if (blobUrl.contains('?')) "&" else "?") + "_=" + System.currentTimeMillis()   // CDN kenar önbelleğini atla: yeni sürüm hemen gelsin
        val fresh = runCatching { download(bust) }.getOrNull()
        for ((blob, isFresh) in listOf(fresh to true, runCatching { cacheBlob.readBytes() }.getOrNull() to false)) {
            if (blob == null || blob.size < 4 + 16 + 12 + 16 || String(blob, 0, 4, Charsets.US_ASCII) != "UTV1") continue
            val buildId = blob.copyOfRange(4, 20)
            val key = getKey(ctx, buildId, keyUrls, appSecret, certSha) ?: continue
            val html = runCatching { decrypt(blob, key) }.getOrNull() ?: continue
            if (isFresh) runCatching { writeAtomically(cacheBlob, blob); pruneKeys(dir, hex(buildId)) }
            return html
        }
        return null
    }

    // ───────────── anahtar ─────────────
    private fun getKey(ctx: Context, buildId: ByteArray, keyUrls: List<String>, secret: String, cert: String): ByteArray? {
        val idHex = hex(buildId)
        val f = File(ctx.filesDir, ".pk_$idHex")
        // önbellekteki (Keystore ile sarılmış) anahtar
        runCatching { if (f.exists()) return unwrap(f.readBytes()) }
        // Worker'dan iste
        val ts = (System.currentTimeMillis() / 1000).toString()
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }.let(::hex)
        val sig = hex(hmac(secret.toByteArray(Charsets.UTF_8), listOf(idHex, ts, nonce, cert).joinToString(".")))
        // Birden çok Worker: ilk geçerli cevabı veren kullanılır
        var body: String? = null
        for (keyUrl in keyUrls) {
            val u = "$keyUrl?b=$idHex&t=$ts&n=$nonce&c=$cert&s=$sig"
            val r = runCatching { String(download(u), Charsets.US_ASCII).trim() }.getOrNull()
            if (r != null && Regex("^[0-9a-f]{64}$").matches(r)) { body = r; break }
        }
        if (body == null) return null
        val key = unhex(body)
        // yenisini sarıp sakla (eski anahtarlar, yeni blob yazıldıktan sonra pruneKeys ile silinir)
        runCatching { f.writeBytes(wrap(key)) }
        return key
    }

    private fun decrypt(blob: ByteArray, key: ByteArray): ByteArray {
        val started = android.os.SystemClock.elapsedRealtime()
        val iv = blob.copyOfRange(20, 32)
        val ct = blob.copyOfRange(32, blob.size)           // şifreli veri + 16 bayt tag (JCE tag'i sonda bekler)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val gz = c.doFinal(ct)
        val aesDone = android.os.SystemClock.elapsedRealtime()
        val html = GZIPInputStream(ByteArrayInputStream(gz)).use { it.readBytes() }
        val done = android.os.SystemClock.elapsedRealtime()
        android.util.Log.i("UmitBootPerf", "decrypt_aes_ms=${aesDone - started} inflate_ms=${done - aesDone} html_bytes=${html.size}")
        return html
    }

    // ───────────── Android Keystore ile anahtar sarma ─────────────
    private fun wrapKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KS_ALIAS, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(KS_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build()
        )
        return kg.generateKey()
    }
    private fun wrap(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, wrapKey())
        return c.iv + c.doFinal(plain)
    }
    private fun unwrap(data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        return c.doFinal(data.copyOfRange(12, data.size))
    }

    // ───────────── yardımcılar ─────────────
    private fun download(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12000; c.readTimeout = 20000; c.useCaches = false
        c.setRequestProperty("Cache-Control", "no-cache")
        try {
            if (c.responseCode !in 200..299) error("http ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }
    private fun hmac(key: ByteArray, msg: String): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(msg.toByteArray(Charsets.UTF_8))
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
