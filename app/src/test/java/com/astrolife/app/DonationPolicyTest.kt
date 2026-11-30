package com.astrolife.app
import org.junit.Test
import org.junit.Assert.*
class DonationPolicyTest {
    @Test fun noUnverifiedUnlock() { assertFalse(DonationPolicy.confirmationReady()); assertFalse(DonationPolicy.confirmedForCurrentUser()) }
    @Test fun disabledByDefault() { assertNull(DonationPolicy.configuredUrl()) }
    @Test fun approvedHttpsOnly() {
        val host = "payments.example.org"
        val good = "https://payments.example.org/donate"
        assertEquals(good, DonationPolicy.validate(good, host))
        for (u in listOf("", "http://payments.example.org/donate", "https://payments.example.org.evil.test/donate", "https://payments.example.org@evil.test/donate", "https://evil@payments.example.org/donate", "https://payments.example.org:444/donate", "https://payments.example.org/donate#x", "javascript:alert(1)", "https://payments.example.org\\@evil.test/donate", " https://payments.example.org/donate", "https://payments.example.org/donate\n")) assertNull(u, DonationPolicy.validate(u, host))
    }
}
