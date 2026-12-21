package org.xbery.artbeams.simpleshop.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.xbery.artbeams.common.error.CommonErrorCode
import org.xbery.artbeams.common.error.ForbiddenException
import org.xbery.artbeams.common.error.StatusCode
import org.xbery.artbeams.error.OperationException
import org.xbery.artbeams.simpleshop.config.SimpleShopConfig
import java.security.MessageDigest

/**
 * Authenticates callbacks (webhooks and redirects) from SimpleShop.cz.
 *
 * SimpleShop webhooks are plain GET requests to a configured URL template; SimpleShop does not sign them,
 * does not send custom headers and does not publish a list of source IP addresses. The only authentication
 * SimpleShop supports is a secret placed in the URL. Optionally, a payment callback is additionally verified
 * against SimpleShop API, so a leaked secret alone is not enough to mark an order as paid.
 *
 * @author Radek Beran
 */
@Service
class SimpleShopCallbackVerifier(
    private val config: SimpleShopConfig,
    private val apiClient: SimpleShopApiClient
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /**
     * Verifies secret of a server-to-server webhook (/ordered, /paid).
     * Uses dedicated webhook secret if configured, otherwise the (older) delivery page secret.
     * @throws ForbiddenException if the secret is missing, not configured or does not match
     */
    fun verifyWebhookSecret(providedSecret: String?) {
        val webhookSecret = config.getWebhookSecret()
        val expectedSecret = webhookSecret ?: config.getDeliveryPageSecret()?.also {
            logger.warn(
                "${SimpleShopConfig.WEBHOOK_SECRET_KEY} is not configured, SimpleShop webhooks are verified with " +
                    "${SimpleShopConfig.DELIVERY_PAGE_SECRET_KEY}, which is visible to customers on the delivery page. " +
                    "Configure a separate webhook secret."
            )
        }
        verifySecret(providedSecret, expectedSecret, "webhook")
    }

    /**
     * Verifies secret of the delivery page (/doruceni) the customer's browser is redirected to by SimpleShop.
     * @throws ForbiddenException if the secret is missing, not configured or does not match
     */
    fun verifyDeliveryPageSecret(providedSecret: String?) {
        verifySecret(providedSecret, config.getDeliveryPageSecret(), "delivery page")
    }

    /**
     * Verifies against SimpleShop API that the SimpleShop document is paid and belongs to the given order,
     * when this verification is enabled (see [SimpleShopConfig.isPaymentVerificationViaApiEnabled]).
     * @param documentId SimpleShop document ID from the callback (webhook variable {id}), null if not sent
     * @throws ForbiddenException if the document is missing, not paid, cancelled or belongs to another order
     * @throws OperationException with [StatusCode.SERVICE_UNAVAILABLE] if SimpleShop API cannot be used now
     */
    fun verifyPaymentViaApiIfEnabled(documentId: String?, orderNumber: String) {
        if (!config.isPaymentVerificationViaApiEnabled()) {
            return
        }
        if (documentId == null) {
            throw ForbiddenException(
                "Payment of order $orderNumber cannot be verified: SimpleShop document ID (parameter id) is missing"
            )
        }
        val invoice = apiClient.getInvoice(documentId)
            ?: throw OperationException(
                CommonErrorCode.INTERNAL_ERROR,
                "Payment of order $orderNumber cannot be verified now: SimpleShop document $documentId is not available",
                StatusCode.SERVICE_UNAVAILABLE
            )
        if (!invoice.matchesOrderNumber(orderNumber)) {
            throw ForbiddenException("SimpleShop document $documentId does not belong to order $orderNumber")
        }
        if (invoice.isCancelled) {
            throw ForbiddenException("SimpleShop document $documentId of order $orderNumber is cancelled")
        }
        if (!invoice.isPaid) {
            throw ForbiddenException("SimpleShop document $documentId of order $orderNumber is not paid")
        }
        logger.info("Payment of order $orderNumber was verified via SimpleShop API (document $documentId)")
    }

    private fun verifySecret(providedSecret: String?, expectedSecret: String?, callbackKind: String) {
        if (expectedSecret == null) {
            logger.error("Secret for SimpleShop $callbackKind callbacks is not configured, rejecting the callback")
            throw ForbiddenException("Integration with invoicing system is not configured")
        }
        if (expectedSecret.length < SimpleShopConfig.RECOMMENDED_MIN_SECRET_LENGTH) {
            logger.warn(
                "Secret for SimpleShop $callbackKind callbacks is shorter than " +
                    "${SimpleShopConfig.RECOMMENDED_MIN_SECRET_LENGTH} characters, use a longer random secret"
            )
        }
        if (providedSecret == null || !constantTimeEquals(providedSecret, expectedSecret)) {
            // Reason: Never log the provided value, it may be a (slightly wrong) real secret.
            throw ForbiddenException("Invalid secret of SimpleShop $callbackKind callback")
        }
    }

    companion object {
        /**
         * Compares secrets in time that does not depend on the position of the first different character.
         */
        fun constantTimeEquals(provided: String, expected: String): Boolean =
            MessageDigest.isEqual(provided.toByteArray(Charsets.UTF_8), expected.toByteArray(Charsets.UTF_8))
    }
}
