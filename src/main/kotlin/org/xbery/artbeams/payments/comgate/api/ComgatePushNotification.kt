package org.xbery.artbeams.payments.comgate.api

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/**
 * Payment result delivered by Comgate in the background (push notification) to our Result URL.
 * For REST v2.0 payments the body is JSON, for HTTP POST v1.0 it is form data with the same parameter names.
 * Only identification and authentication fields are modelled; the status in the notification is NOT trusted and the
 * real status is always verified with the status method.
 * The object contains the shared secret: never log it or the raw body.
 *
 * Docs: https://apidoc.comgate.cz/en/push-notifikace ("Push Notification Parameters", "Secure Verification of Payment Status").
 *
 * @author Radek Beran
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class ComgatePushNotification(
    /** Unique transaction ID. */
    val transId: String? = null,
    /** E-shop identifier in the Comgate system. */
    val merchant: String? = null,
    /** Security key for communication (secret of the shop connection). */
    val secret: String? = null,
    /** "true" for a test payment, "false" for production. */
    val test: String? = null,
    /** Payment reference (our order number). */
    val refId: String? = null,
    /** Current transaction status claimed by the notification (PAID, CANCELLED, AUTHORIZED); informative only. */
    val status: String? = null
) {
    override fun toString(): String = "ComgatePushNotification(transId=$transId, refId=$refId, status=$status, test=$test)"

    companion object {
        /** Creates the notification from form parameters (HTTP POST protocol variant). */
        fun fromFormParameters(params: Map<String, String>): ComgatePushNotification = ComgatePushNotification(
            transId = params["transId"],
            merchant = params["merchant"],
            secret = params["secret"],
            test = params["test"],
            refId = params["refId"],
            status = params["status"]
        )
    }
}
