package org.xbery.artbeams.payments.comgate.config

import java.util.Base64

/**
 * Credentials of a Comgate shop connection: merchant identifier and secret.
 * Values come only from environment configuration; [toString] masks them.
 *
 * Docs: https://apidoc.comgate.cz/en/zabezpeceni ("Authentication to the API").
 *
 * @author Radek Beran
 */
class ComgateCredentials(
    val merchantId: String,
    val secret: String
) {
    init {
        require(merchantId.isNotBlank()) { "Comgate merchant id must not be blank" }
        require(secret.isNotBlank()) { "Comgate secret must not be blank" }
    }

    /**
     * Value of REST API Authorization header: "Basic " + base64(merchant:secret).
     * Docs: https://apidoc.comgate.cz/en/api/rest/ (header parameter "authorization" of every method).
     */
    fun basicAuthorizationHeader(): String =
        "Basic " + Base64.getEncoder().encodeToString("$merchantId:$secret".toByteArray(Charsets.UTF_8))

    override fun toString(): String = "ComgateCredentials(merchantId=${mask(merchantId)}, secret=***)"

    companion object {
        /** Masks a value for logs: keeps at most the first 2 characters. */
        fun mask(value: String): String = if (value.length <= 2) "***" else value.take(2) + "***"
    }
}
