package org.xbery.artbeams.simpleshop.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.simpleshop.config.SimpleShopConfig

/**
 * Maps SimpleShop payment method ID (webhook variable {id_payment_method}) to [PaymentMethod].
 * Only configured IDs are mapped to a specific method; an unknown or missing ID is never guessed
 * and gives the generic [PaymentMethod.SIMPLESHOP].
 *
 * @author Radek Beran
 */
@Service
class SimpleShopPaymentMethodResolver(
    private val config: SimpleShopConfig
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /**
     * Payment method chosen by the customer in the SimpleShop order form ("Webhook po objednání").
     */
    fun resolveOrderedPaymentMethod(simpleShopPaymentMethodId: String?): PaymentMethod {
        val id = simpleShopPaymentMethodId?.trim()
        if (id.isNullOrEmpty()) {
            return PaymentMethod.SIMPLESHOP
        }
        val isBankTransfer = id in config.getBankTransferPaymentMethodIds()
        val isGateway = id in config.getGatewayPaymentMethodIds()
        return when {
            isBankTransfer && isGateway -> {
                logger.error(
                    "SimpleShop payment method ID $id is configured both in ${SimpleShopConfig.BANK_TRANSFER_PAYMENT_METHOD_IDS_KEY} " +
                        "and ${SimpleShopConfig.GATEWAY_PAYMENT_METHOD_IDS_KEY}, it is recorded as ${PaymentMethod.SIMPLESHOP}"
                )
                PaymentMethod.SIMPLESHOP
            }

            isBankTransfer -> {
                PaymentMethod.BANK_TRANSFER
            }

            isGateway -> {
                PaymentMethod.PAYMENT_GATEWAY
            }

            else -> {
                logger.info("SimpleShop payment method ID $id is not configured, it is recorded as ${PaymentMethod.SIMPLESHOP}")
                PaymentMethod.SIMPLESHOP
            }
        }
    }

    /**
     * Payment method of a confirmed payment ("Webhook po uhrazení").
     * @param currentPaymentMethod payment method already recorded for the order (from "Webhook po objednání")
     * @return method resolved from the payment callback; if the callback does not identify a specific method,
     * the specific method recorded at order time is kept
     */
    fun resolvePaidPaymentMethod(simpleShopPaymentMethodId: String?, currentPaymentMethod: PaymentMethod?): PaymentMethod {
        val resolved = resolveOrderedPaymentMethod(simpleShopPaymentMethodId)
        if (resolved != PaymentMethod.SIMPLESHOP) {
            return resolved
        }
        // Reason: older webhook URLs may not send {id_payment_method} on payment; do not lose the specific method.
        return currentPaymentMethod?.takeIf { it in SIMPLESHOP_SPECIFIC_METHODS } ?: PaymentMethod.SIMPLESHOP
    }

    companion object {
        private val SIMPLESHOP_SPECIFIC_METHODS = setOf(PaymentMethod.BANK_TRANSFER, PaymentMethod.PAYMENT_GATEWAY)
    }
}
