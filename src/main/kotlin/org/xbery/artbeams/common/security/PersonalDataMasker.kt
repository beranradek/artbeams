package org.xbery.artbeams.common.security

/** Best-effort masking of personal data in texts that are stored or logged for debugging. */
object PersonalDataMasker {
    // Reason: %40 is @ in a URL.
    private val EMAIL_REGEX = Regex("[A-Z0-9._%+-]+(?:@|%40)[A-Z0-9.-]+\\.[A-Z]{2,}", RegexOption.IGNORE_CASE)

    private const val UUID = "[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"
    private const val TOKEN_CHARACTER = "[A-Za-z0-9+/=_-]"

    /** Long texts with a digit, e.g. tokens in links. UUIDs are IDs of entities, they are needed for debugging. */
    private val TOKEN_REGEX = Regex("(?<!$TOKEN_CHARACTER)(?!$UUID(?!$TOKEN_CHARACTER))(?=$TOKEN_CHARACTER*\\d)$TOKEN_CHARACTER{24,}")

    /** Masks all e-mail addresses and tokens in the text. */
    fun mask(text: String): String = TOKEN_REGEX.replace(maskEmails(text), "***")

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
