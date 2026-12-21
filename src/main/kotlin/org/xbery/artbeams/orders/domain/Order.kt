package org.xbery.artbeams.orders.domain

import org.xbery.artbeams.common.assets.domain.Asset
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.prices.domain.Price
import java.math.BigDecimal
import java.time.Instant

/**
 * Order entity.
 * @author Radek Beran
 */
data class Order(
    override val common: AssetAttributes,
    val orderNumber: String,
    val state: OrderState,
    val items: List<OrderItem>,
    val paidTime: Instant? = null,
    val paymentMethod: PaymentMethod? = null,
    val notes: String? = null
) : Asset() {
    /**
     * Total price of the order (sum of item prices multiplied by quantities), or null if the order has no items
     * or its items have different currencies (the total cannot be determined reliably).
     */
    fun totalPrice(): Price? {
        if (items.isEmpty()) return null
        val currencies = items.map { it.price.currency }.distinct()
        if (currencies.size != 1) return null
        val total = items.fold(BigDecimal.ZERO) { acc, item ->
            acc + item.price.price.multiply(BigDecimal.valueOf(item.quantity.toLong()))
        }
        return Price(total, currencies.single())
    }

    companion object {
        const val ORDER_NUMBER_SEQUENCE_NAME = "orderNumber"
    }
}
