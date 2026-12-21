package org.xbery.artbeams.payments.domain

import org.xbery.artbeams.prices.domain.Price
import java.math.BigDecimal

/**
 * Money amount in minor units of the currency (e.g. haléře for CZK, cents for EUR).
 *
 * @author Radek Beran
 */
data class MinorUnitAmount(
    val value: Long,
    val currency: String
) {
    init {
        require(value >= 0) { "Amount must not be negative" }
        require(currency in SUPPORTED_CURRENCIES) { "Unsupported currency $currency" }
    }

    override fun toString(): String = "$value $currency (minor units)"

    companion object {
        /** Currencies sold by this application; all have 2 decimal places (ISO 4217 exponent 2). */
        val SUPPORTED_CURRENCIES: Set<String> = setOf("CZK", "EUR")

        private const val DECIMAL_PLACES = 2

        /**
         * Converts a price to minor units.
         * @throws IllegalArgumentException if the price has more than 2 decimal places, is negative,
         * or its currency is not supported
         */
        fun of(price: Price): MinorUnitAmount {
            require(price.currency in SUPPORTED_CURRENCIES) { "Unsupported currency ${price.currency}" }
            val minor: BigDecimal = price.price.movePointRight(DECIMAL_PLACES).stripTrailingZeros()
            // Reason: longValueExact fails for fractions of a minor unit instead of silently rounding the amount.
            val value = try {
                minor.longValueExact()
            } catch (e: ArithmeticException) {
                throw IllegalArgumentException("Price ${price.price} cannot be expressed in minor units", e)
            }
            return MinorUnitAmount(value, price.currency)
        }
    }
}
