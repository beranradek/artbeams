package org.xbery.artbeams.common.seo

/**
 * Verification of the website owner in Seznam Webmaster (https://reporter.seznam.cz/wm) by a meta tag on the homepage.
 * @author Radek Beran
 */
object SeznamWebmaster {
    /** Optional key in the administration of configuration. The code is public. */
    const val VERIFICATION_CONFIG_KEY = "seznam.webmaster.verification"

    private val CONTENT_ATTRIBUTE = Regex("""\scontent\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+?)(?=\s|/?>))""", RegexOption.IGNORE_CASE)

    /**
     * Returns the verification code, or null when there is none.
     * @param configValue the code, or the whole meta tag as it is displayed by Seznam
     */
    fun verificationCode(configValue: String?): String? {
        val value = configValue?.trim().orEmpty()
        val code = if (value.startsWith("<")) {
            CONTENT_ATTRIBUTE
                .find(value)
                ?.groupValues
                ?.drop(1)
                ?.firstOrNull { it.isNotEmpty() }
        } else {
            value
        }
        return code?.trim()?.takeIf { it.isNotEmpty() }
    }
}
