package com.astrolife.app

import java.net.URI

internal object UpdatePolicy {
    const val REPO = "https://github.com/mishaulbutov1-ctrl/AstroLife/releases"
    const val MAX_APK = 80L * 1024 * 1024
    const val MAX_CODE = 2100000000L
    private val hosts = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")
    fun permittedUrl(value: String): Boolean = try {
        val u = URI(value)
        u.scheme == "https" && u.host in hosts && u.userInfo == null && u.fragment == null && (u.port == -1 || u.port == 443)
    } catch (_: Exception) { false }
    fun exactInteger(value: Any?): Long? = when (value) { is Int -> value.toLong(); is Long -> value; else -> null }
    fun valid(code: Long, size: Long, hash: String): Boolean = code in 1..MAX_CODE && size in 1..MAX_APK && hash.matches(Regex("[0-9a-f]{64}"))
    fun newer(code: Long, installed: Long): Boolean = code in 1..MAX_CODE && installed in 0..MAX_CODE && code > installed
    fun apkUrl(code: Long): String {
        require(code in 1..MAX_CODE)
        return "$REPO/download/build-$code/AstroLife.apk"
    }
    const val MANIFEST = "$REPO/latest/download/update.json"
    data class Release(val code: Long, val size: Long, val sha256: String)
    fun release(schema: Any?, pkg: Any?, version: Any?, code: Any?, size: Any?, hash: Any?): Release? {
        if (exactInteger(schema) != 1L || pkg != "com.astrolife.app" || version != "0.3.5") return null
        val c = exactInteger(code) ?: return null
        val s = exactInteger(size) ?: return null
        val h = hash as? String ?: return null
        return if (valid(c, s, h)) Release(c, s, h) else null
    }
    fun manifestUrlAllowed(value: String): Boolean {
        if (!permittedUrl(value)) return false
        val u = URI(value)
        if (u.host != "github.com") return true
        return u.rawQuery == null && (value == MANIFEST ||
            u.rawPath.matches(Regex("/mishaulbutov1-ctrl/AstroLife/releases/download/build-[0-9]{1,10}/update[.]json")))
    }
    fun releasePage(code: Long): String {
        require(code in 1..MAX_CODE)
        return "$REPO/tag/build-$code"
    }
    fun sameSigners(installed: Set<String>, candidate: Set<String>): Boolean = installed.isNotEmpty() && installed == candidate
}
