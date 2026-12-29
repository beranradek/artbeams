package org.xbery.artbeams.prices.domain

import org.xbery.artbeams.common.Locales
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.*

/**
 * @author Radek Beran
 */
data class Price(
    val price: BigDecimal,
    val currency: String
) {
    fun isZero(): Boolean = price.compareTo(BigDecimal.ZERO) == 0

    operator fun plus(other: Price): Price {
        if (this.currency != other.currency) {
            throw IllegalArgumentException("Cannot sum prices with different currencies")
        }
        return Price(price + other.price, currency)
    }

    fun format(locale: Locale = Locale.getDefault()): String {
        val currencyInstance = NumberFormat.getCurrencyInstance(locale)
        currencyInstance.currency = Currency.getInstance(currency)
        return currencyInstance.format(price)
    }

    /** Price for visitors, without decimal places when it is a whole number: 490 Kč. */
    fun formatShort(): String {
        val format = NumberFormat.getCurrencyInstance(Locales.DEFAULT_LOCALE)
        format.currency = Currency.getInstance(currency)
        if (price.stripTrailingZeros().scale() <= 0) format.maximumFractionDigits = 0
        return format.format(price)
    }

    override fun toString(): String = format(Locales.DEFAULT_LOCALE)

    companion object {
        const val DEFAULT_CURRENCY = "CZK" // used also in QR code parameters
        val ZERO = Price(BigDecimal.ZERO, DEFAULT_CURRENCY)
    }
}
