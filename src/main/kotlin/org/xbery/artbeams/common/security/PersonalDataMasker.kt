package org.xbery.artbeams.common.security

/** Best-effort masking of personal data in texts that are stored or logged for debugging. */
object PersonalDataMasker {
    private val EMAIL_REGEX = Regex("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", RegexOption.IGNORE_CASE)

    /** Masks all e-mail addresses in the text. */
    fun maskEmails(text: String): String = EMAIL_REGEX.replace(text) { maskEmail(it.value) }

    /** Keeps only the first character and the domain of the address. */
    fun maskEmail(email: String): String {
        val parts = email.split("@", limit = 2)
        if (parts.size != 2) return "***"
        val first = parts[0].firstOrNull()?.toString() ?: "*"
        return "$first***@${parts[1]}"
    }
}
