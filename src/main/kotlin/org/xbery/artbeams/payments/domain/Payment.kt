package org.xbery.artbeams.payments.domain

import org.xbery.artbeams.common.assets.domain.Asset
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.orders.domain.PaymentMethod
import java.time.Instant

/**
 * One payment attempt of an order through a payment gateway. An order can have more attempts
 * (e.g. the first one was cancelled and the customer tries again).
 *
 * @author Radek Beran
 */
data class Payment(
    override val common: AssetAttributes,
    val orderId: String,
    val provider: PaymentProvider,
    /** Method selected by the customer; refined by the method really used, when the provider reports it. */
    val method: PaymentMethod,
    /** Transaction identifier of the provider (Comgate transId); null until the provider created the payment. */
    val providerReference: String?,
    val status: PaymentStatus,
    val amount: MinorUnitAmount,
    /** Payment was created in test mode of the provider. */
    val test: Boolean,
    /** Hosted payment page URL returned by the provider, used without modification. */
    val redirectUrl: String?,
    /** Last raw status reported by the provider (diagnostics). */
    val providerStatus: String?,
    /** Last error code or rejection reason (diagnostics). */
    val errorReason: String?,
    /** Time of the last server-side verification of the status with the provider. */
    val statusChecked: Instant?
) : Asset()
