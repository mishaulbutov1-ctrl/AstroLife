package com.astrolife.app

internal object FeedbackPolicy {
    // Set only to the project owner's verified public support mailbox.
    private const val SUPPORT_EMAIL = ""
    private val mailbox = Regex("[A-Za-z0-9._+\\-]{1,64}@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+")
    fun validEmail(value: String): Boolean = value.length <= 254 && mailbox.matches(value)
    fun configuredEmail(): String? = SUPPORT_EMAIL.takeIf(::validEmail)
    data class Draft(val subject: String, val body: String)
    fun draft(topic: String, name: String, email: String, contact: String, text: String): Draft? {
        val title = when (topic) {
            "wish" -> "Пожелание"
            "idea" -> "Предложение"
            "bug" -> "Ошибка"
            "comment" -> "Комментарий"
            else -> return null
        }
        if (name.length > 80 || email.length > 254 || contact.length > 160 || text.length > 2000) return null
        val fields = listOf(name, email, contact)
        if (fields.any { it.any(Char::isISOControl) } || (email.isNotBlank() && !validEmail(email.trim()))) return null
        if (text.trim().length < 3 || text.any { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' }) return null
        val body = buildString {
            appendLine(text.trim())
            if (name.isNotBlank()) appendLine("\nИмя: ${name.trim()}")
            if (email.isNotBlank()) appendLine("Почта для ответа: ${email.trim()}")
            if (contact.isNotBlank()) appendLine("Другой контакт: ${contact.trim()}")
        }
        return Draft("AstroLife — $title", body)
    }
}
