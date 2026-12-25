package org.xbery.artbeams.common.security

/** Best-effort masking of personal data in texts that are stored or logged for debugging. */
object PersonalDataMasker {
    // Reason: %40 is @ in a URL. The lookbehind keeps the time linear for long texts without spaces.
    private val EMAIL_REGEX = Regex("(?<![A-Z0-9._%+-])[A-Z0-9._%+-]+(?:@|%40)[A-Z0-9.-]+\\.[A-Z]{2,}", RegexOption.IGNORE_CASE)

    /**
     * Long runs of letters with a digit, e.g. tokens in links. Characters / = - are not included, so that IDs of entities (UUID)
     * and paths stay readable. A token that contains them loses its long parts, the rest is useless.
     */
    private val TOKEN_REGEX = Regex("(?<![A-Za-z0-9+_])(?=[A-Za-z0-9+_]*\\d)[A-Za-z0-9+_]{24,}")

    /** Values of a row in an error of PostgreSQL, e.g. "Failing row contains (1, Jane, +420...)" or "Key (login)=(jane) already exists". */
    private val DATABASE_VALUES_REGEX =
        Regex(
            "(Failing row contains \\(|Key \\([^)]*\\)=).*?(?=\\n[ \\t]+(?:at |Where:|Hint:|\\.\\.\\.)|\\nCaused by:|\\z)",
            RegexOption.DOT_MATCHES_ALL
        )

    /** Masks all e-mail addresses, tokens and values in errors of the database. */
    fun mask(text: String): String =
        TOKEN_REGEX.replace(maskEmails(DATABASE_VALUES_REGEX.replace(text) { "${it.groupValues[1]}***" }), "***")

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
