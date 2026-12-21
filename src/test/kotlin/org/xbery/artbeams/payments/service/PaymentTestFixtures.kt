package org.xbery.artbeams.payments.service

import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderItem
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.payments.domain.MinorUnitAmount
import org.xbery.artbeams.payments.domain.Payment
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.gateway.ProviderPaymentState
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import java.math.BigDecimal
import java.time.Instant

/** Shared test data of payment services. */
object PaymentTestFixtures {
    const val USER_ID = "user-1"
    const val ORDER_ID = "order-1"
    const val ORDER_NUMBER = "22411251"
    const val TRANS_ID = "AB12-CD34-EF56"

    private val common = AssetAttributes("x", Instant.EPOCH, USER_ID, Instant.EPOCH, USER_ID)

    val product = Product(
        AssetAttributes("product-1", Instant.EPOCH, USER_ID, Instant.EPOCH, USER_ID),
        "snadna-cesta",
        "Snadná cesta ke zdraví",
        null,
        null,
        null,
        null,
        null,
        null,
        Price(BigDecimal("199.00"), "CZK"),
        null,
        null
    )

    fun order(state: OrderState = OrderState.CREATED): Order = Order(
        common = common.copy(id = ORDER_ID),
        orderNumber = ORDER_NUMBER,
        state = state,
        items = listOf(
            OrderItem(common.copy(id = "item-1"), ORDER_ID, product.id, 1, Price(BigDecimal("199.00"), "CZK"), null)
        ),
        paymentMethod = PaymentMethod.ONLINE_CARD
    )

    fun payment(status: PaymentStatus = PaymentStatus.PENDING, test: Boolean = true): Payment = Payment(
        common = common.copy(id = "payment-1"),
        orderId = ORDER_ID,
        provider = PaymentProvider.COMGATE,
        method = PaymentMethod.ONLINE_CARD,
        providerReference = TRANS_ID,
        status = status,
        amount = MinorUnitAmount(19900, "CZK"),
        test = test,
        redirectUrl = "https://pay1.comgate.cz/init?id=$TRANS_ID",
        providerStatus = null,
        errorReason = null,
        statusChecked = null
    )

    fun state(status: PaymentStatus, raw: String = status.name): ProviderPaymentState = ProviderPaymentState(
        providerReference = TRANS_ID,
        status = status,
        rawStatus = raw,
        amount = MinorUnitAmount(19900, "CZK"),
        orderNumber = ORDER_NUMBER,
        test = true,
        usedMethod = PaymentMethod.ONLINE_BANK,
        errorReason = null
    )
}
