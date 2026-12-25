package com.umitm0d.tvizle

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.system.Os
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

   
                                                                                       
                                                                                  
  
                                                                          
                                                                                                                   
   
object SecurePage {
    private const val KS_ALIAS = "utv_pk_wrap"

    @Volatile private var refreshing = false

       
                                                                                                         
                                                                                                       
                                                             
       
    @Synchronized
    fun load(ctx: Context, blobUrl: String, keyUrls: List<String>, appSecret: String, certSha: String, cacheFirst: Boolean = false, onUpdated: (() -> Unit)? = null): ByteArray? {
        if (cacheFirst) {
            val cached = runCatching { loadCached(ctx) }
                .onFailure { CrashReporter.appendOnvoLog(ctx, "PAGE_CACHE_FAIL", it.toString()) }
                .getOrNull()
            if (cached == null) CrashReporter.appendOnvoLog(ctx, "PAGE_CACHE_MISS", "pg=${File(ctx.filesDir, ".pg").exists()}")
            if (cached != null) {
                if (!refreshing) {
                    refreshing = true
                    Thread({
                        val started = android.os.SystemClock.elapsedRealtime()
                        try {
                            val before = runCatching { File(ctx.filesDir, ".pg").takeIf { it.exists() }?.readBytes()?.copyOfRange(4, 20)?.let(::hex) }.getOrNull()
                            val updated = runCatching { loadNet(ctx, blobUrl, keyUrls, appSecret, certSha) }.getOrNull()
                            val after = runCatching { File(ctx.filesDir, ".pg").takeIf { it.exists() }?.readBytes()?.copyOfRange(4, 20)?.let(::hex) }.getOrNull()
                                                                                                               
                            if (updated != null && before != null && after != null && before != after) runCatching { onUpdated?.invoke() }
                            android.util.Log.i("UmitBootPerf", "background_refresh_ms=${android.os.SystemClock.elapsedRealtime() - started} updated=${updated != null}")
                        } finally { refreshing = false }
                    }, "UmitPageRefresh").start()
                }
                return cached
            }
        }
        return loadNet(ctx, blobUrl, keyUrls, appSecret, certSha)
    }

                                                                                            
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
                                                                 
        val fetchStarted = android.os.SystemClock.elapsedRealtime()
        val bust = blobUrl + (if (blobUrl.contains('?')) "&" else "?") + "_=" + System.currentTimeMillis()
        val fresh = runCatching { download(bust) }.getOrNull()
        android.util.Log.i("UmitBootPerf", "network_blob_ms=${android.os.SystemClock.elapsedRealtime() - fetchStarted} bytes=${fresh?.size ?: 0}")
        val cached = runCatching { cacheBlob.readBytes() }.getOrNull()
        val candidates = listOfNotNull(fresh?.let { it to true }, cached?.let { it to false })
        for ((blob, isFresh) in candidates) {
            if (blob.size < 4 + 16 + 12 + 16 || String(blob, 0, 4, Charsets.US_ASCII) != "UTV1") continue
            val buildId = blob.copyOfRange(4, 20)
            val key = getKey(ctx, buildId, keyUrls, appSecret, certSha) ?: continue
            val html = runCatching { decrypt(blob, key) }.getOrNull() ?: continue
                                                                                                                 
            if (isFresh) runCatching { writeAtomic(cacheBlob, blob) }
            return html
        }
        return null
    }

                                          
    private fun getKey(ctx: Context, buildId: ByteArray, keyUrls: List<String>, secret: String, cert: String): ByteArray? {
        val idHex = hex(buildId)
        val f = File(ctx.filesDir, ".pk_$idHex")
                                                       
        runCatching { if (f.exists()) return unwrap(f.readBytes()) }
                                                                                      
                                                                                           
                                                                                      
        val ts = (System.currentTimeMillis() / 1000).toString()
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }.let(::hex)
        val sig = hex(hmac(secret.toByteArray(Charsets.UTF_8), listOf(idHex, ts, nonce, cert).joinToString(".")))
        if (keyUrls.isEmpty()) return null

        val started = android.os.SystemClock.elapsedRealtime()
        val pool = Executors.newFixedThreadPool(minOf(5, keyUrls.size))
        val completion = ExecutorCompletionService<String?>(pool)
        try {
            keyUrls.forEach { keyUrl ->
                completion.submit {
                    val u = "$keyUrl?b=$idHex&t=$ts&n=$nonce&c=$cert&s=$sig"
                    runCatching { String(downloadKey(u), Charsets.US_ASCII).trim() }.getOrNull()
                }
            }
            var body: String? = null
            val deadline = android.os.SystemClock.elapsedRealtime() + 10_000L
            while (android.os.SystemClock.elapsedRealtime() < deadline) {
                val remain = deadline - android.os.SystemClock.elapsedRealtime()
                val finished = completion.poll(remain, TimeUnit.MILLISECONDS) ?: break
                val response = runCatching { finished.get() }.getOrNull()
                if (response != null && Regex("^[0-9a-f]{64}$").matches(response)) {
                    body = response
                    break
                }
            }
            if (body == null) {
                android.util.Log.w("UmitBootPerf", "key_fetch_failed_ms=${android.os.SystemClock.elapsedRealtime() - started} urls=${keyUrls.size}")
                return null
            }
            val key = unhex(body)
                                                                                        
            val keyStored = runCatching { writeAtomic(f, wrap(key)) }.isSuccess
            if (keyStored) {
                ctx.filesDir.listFiles { x -> x.name.startsWith(".pk_") && x.name != f.name }?.forEach { it.delete() }
            }
            android.util.Log.i("UmitBootPerf", "key_fetch_ms=${android.os.SystemClock.elapsedRealtime() - started}")
            return key
        } finally {
            pool.shutdownNow()
        }
    }

    private fun decrypt(blob: ByteArray, key: ByteArray): ByteArray {
        val started = android.os.SystemClock.elapsedRealtime()
        val iv = blob.copyOfRange(20, 32)
        val ct = blob.copyOfRange(32, blob.size)                                                                 
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val gz = c.doFinal(ct)
        val aesDone = android.os.SystemClock.elapsedRealtime()
        val html = GZIPInputStream(ByteArrayInputStream(gz)).use { it.readBytes() }
        val done = android.os.SystemClock.elapsedRealtime()
        android.util.Log.i("UmitBootPerf", "decrypt_aes_ms=${aesDone - started} inflate_ms=${done - aesDone} html_bytes=${html.size}")
        return html
    }

                                                                     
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

                                              
    private fun downloadKey(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 8000
        c.useCaches = false
        c.setRequestProperty("Cache-Control", "no-cache")
        c.setRequestProperty("Accept", "text/plain")
        try {
            if (c.responseCode !in 200..299) error("http ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

                                                                                                                 
    private fun writeAtomic(target: File, bytes: ByteArray) {
        val parent = target.parentFile ?: error("cache parent missing")
        val temp = File.createTempFile(target.name.take(80) + ".", ".tmp", parent)
        try {
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            Os.rename(temp.absolutePath, target.absolutePath)
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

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
