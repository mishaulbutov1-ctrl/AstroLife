package com.astrolife.app

import java.net.URI

internal object DonationPolicy {
    // Configure only after the owner has verified the provider, recipient and payment terms.
    // A public payment link, never a secret API key or a user-supplied URL.
    private const val PAYMENT_URL = ""
    private const val PAYMENT_HOST = ""
    // Fail closed until a trusted payment provider and server-side receipt verification exist.
    // Never infer success from opening a browser, a redirect or a locally stored flag.
    fun confirmationReady(): Boolean = false
    fun confirmedForCurrentUser(): Boolean = false
    fun configuredUrl(): String? = validate(PAYMENT_URL, PAYMENT_HOST)
    fun validate(value: String, host: String): String? {
        if (value.isBlank() || host.isBlank() || value.length > 2048 || value.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
        return try {
            val u = URI(value)
            if (u.scheme == "https" && u.host.equals(host, ignoreCase = true) && u.rawUserInfo == null && (u.port == -1 || u.port == 443) && u.rawFragment == null && !u.isOpaque && u.rawPath.orEmpty().startsWith('/')) value else null
        } catch (_: Exception) { null }
    }
}
