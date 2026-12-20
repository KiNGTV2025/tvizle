package com.umitm0d.tvizle

                                                                                              
object UpdateUtil {
    private val SHA256 = Regex("^[0-9a-f]{64}$")

                                          
    fun isValidSha256(s: String): Boolean = SHA256.matches(s)

                                        
    fun codeFromTag(tag: String): Int = Regex("\\d+").find(tag)?.value?.toIntOrNull() ?: -1

                                                                                                 
    fun versionCode(name: String): Int {
        val m = Regex("^(\\d+)\\.(\\d{1,2})$").matchEntire(name.trim()) ?: return -1
        return m.groupValues[1].toInt() * 100 + m.groupValues[2].toInt()
    }
}
