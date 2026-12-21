package org.xbery.artbeams.emailworkflows.service

/** Unsubscribe link parts that every e-mail workflow message must contain. */
object EmailSeriesMessage {
    const val UNSUBSCRIBE_PATH = "/email-serie/odhlaseni"
    const val UNSUBSCRIBE_URL_VARIABLE = "unsubscribeUrl"

    private const val UNSUBSCRIBE_FOOTER =
        "<hr style=\"border:none;border-top:1px solid #dddddd;margin:24px 0 12px\"/>" +
            "<p style=\"font-size:12px;line-height:1.5;color:#777777\">Tento e-mail patří do série e-mailů k produktu " +
            "{{productTitle}}. Pokud už další e-maily této série nechcete dostávat, " +
            "<a href=\"{{unsubscribeUrl}}\" style=\"color:#777777\">odhlaste se zde</a>.</p>"

    fun unsubscribePath(token: String): String = "$UNSUBSCRIBE_PATH/$token"

    /** Appends an unsubscribe footer when the template body does not place the unsubscribe link itself. */
    fun withUnsubscribeFooter(bodyHtml: String): String =
        if (bodyHtml.contains("{{$UNSUBSCRIBE_URL_VARIABLE}}")) bodyHtml else bodyHtml + UNSUBSCRIBE_FOOTER

    /** RFC 2369 and RFC 8058 (one-click) headers recognized by Gmail, Yahoo and other mailbox providers. */
    fun unsubscribeHeaders(unsubscribeUrl: String): Map<String, String> = mapOf(
        "List-Unsubscribe" to "<$unsubscribeUrl>",
        "List-Unsubscribe-Post" to "List-Unsubscribe=One-Click"
    )
}
