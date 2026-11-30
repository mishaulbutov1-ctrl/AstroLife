package com.astrolife.app
import org.junit.Assert.*
import org.junit.Test
class FeedbackPolicyTest {
    @Test fun unconfigured() { assertNull(FeedbackPolicy.configuredEmail()) }
    @Test fun validDraft() {
        val d = FeedbackPolicy.draft("idea", "Имя", "user@example.org", "@contact", "Текст\nещё")!!
        assertEquals("AstroLife — Предложение", d.subject)
        assertTrue(d.body.contains("user@example.org"))
        assertTrue(d.body.contains("@contact"))
    }
    @Test fun optionalContact() { assertNotNull(FeedbackPolicy.draft("comment", "", "", "", "Текст")) }
    @Test fun rejectsInvalid() {
        assertNull(FeedbackPolicy.draft("bad", "", "", "", "Текст"))
        assertNull(FeedbackPolicy.draft("bug", "", "bad", "", "Текст"))
        assertNull(FeedbackPolicy.draft("bug", "x\nBCC", "", "", "Текст"))
        assertNull(FeedbackPolicy.draft("bug", "", "", "", "x".repeat(2001)))
        assertFalse(FeedbackPolicy.validEmail("a@example.org?bcc=x@y.org"))
    }
}
