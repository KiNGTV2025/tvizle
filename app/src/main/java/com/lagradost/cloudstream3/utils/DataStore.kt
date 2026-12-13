@file:OptIn(com.lagradost.cloudstream3.InternalAPI::class)

package com.lagradost.cloudstream3.utils

import android.content.Context
import android.content.SharedPreferences
import com.lagradost.cloudstream3.InternalAPI
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJsonLiteral

const val PREFERENCES_NAME = "rebuild_preference"

/**
 * Cloudstream DataStore'unun ÜmitTV karşılığı (eklentilerin getKey/setKey çağrıları için).
 * Paket ve imzalar DEĞİŞTİRİLMEMELİ (inline fonksiyonlar eklenti içine gömülüdür).
 */
object DataStore {
    private fun prefs(c: Context): SharedPreferences = c.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun Context.getSharedPrefs(): SharedPreferences = prefs(this)

    fun getFolderName(folder: String, path: String): String = "$folder/$path"

    fun Context.getKeys(folder: String): List<String> {
        val f = folder.trimEnd('/') + "/"
        return getSharedPrefs().all.keys.filter { it.startsWith(f) }
    }

    fun Context.removeKey(folder: String, path: String) { removeKey(getFolderName(folder, path)) }

    fun Context.containsKey(folder: String, path: String): Boolean = containsKey(getFolderName(folder, path))
    fun Context.containsKey(path: String): Boolean = getSharedPrefs().contains(path)

    fun Context.removeKey(path: String) {
        try { val p = getSharedPrefs(); if (p.contains(path)) p.edit().remove(path).apply() } catch (_: Exception) {}
    }

    fun Context.removeKeys(folder: String): Int {
        val keys = getKeys("$folder/")
        try { val e = getSharedPrefs().edit(); keys.forEach { e.remove(it) }; e.apply(); return keys.size } catch (_: Exception) { return 0 }
    }

    fun <T> Context.setKey(path: String, value: T) {
        try { getSharedPrefs().edit().putString(path, value?.toJsonLiteral()).apply() } catch (_: Exception) {}
    }

    fun <T : Any> Context.getKey(path: String, valueType: Class<T>): T? = try {
        val json: String = getSharedPrefs().getString(path, null) ?: return null
        parseJson(json, valueType.kotlin)
    } catch (_: Exception) { null }

    fun <T> Context.setKey(folder: String, path: String, value: T) { setKey(getFolderName(folder, path), value) }

    inline fun <reified T : Any> Context.getKey(path: String, defVal: T?): T? = try {
        val json: String = getSharedPrefs().getString(path, null) ?: return defVal
        parseJson(json, T::class)
    } catch (_: Exception) { null }

    inline fun <reified T : Any> Context.getKey(path: String): T? = getKey(path, null)
    inline fun <reified T : Any> Context.getKey(folder: String, path: String): T? = getKey(getFolderName(folder, path), null)
    inline fun <reified T : Any> Context.getKey(folder: String, path: String, defVal: T?): T? = getKey(getFolderName(folder, path), defVal) ?: defVal
}
