package org.xbery.artbeams.payments.comgate.api

/**
 * Documented limits of Comgate payment parameters.
 *
 * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-create (fields price, curr, label).
 *
 * @author Radek Beran
 */
object ComgateLimits {
    /**
     * Minimum and maximum price in minor units (cents or pennies) per currency:
     * min 1 CZK; 0,1 EUR; 1 PLN; 100 HUF; 1 USD; 1 GBP; 5 RON; 1 HRK; 0,5 NOK; 0,5 SEK,
     * max 1 000 000 CZK; 40 000 EUR; 170 000 PLN; 12 500 000 HUF; 45 000 USD; 35 000 GBP; 190 000 RON; 400 000 NOK; 390 000 SEK.
     * HRK has no documented maximum: the int32 maximum applies.
     */
    val PRICE_RANGES: Map<String, LongRange> = mapOf(
        "CZK" to 100L..100_000_000L,
        "EUR" to 10L..4_000_000L,
        "PLN" to 100L..17_000_000L,
        "HUF" to 10_000L..1_250_000_000L,
        "USD" to 100L..4_500_000L,
        "GBP" to 100L..3_500_000L,
        "RON" to 500L..19_000_000L,
        "HRK" to 100L..Int.MAX_VALUE.toLong(),
        "NOK" to 50L..40_000_000L,
        "SEK" to 50L..39_000_000L
    )

    const val LABEL_MAX_LENGTH = 16

    /** True if the price in minor units is allowed for the currency (HUF must end with 00). */
    fun isPriceAllowed(priceMinor: Long, currency: String): Boolean {
        val range = PRICE_RANGES[currency] ?: return false
        if (currency == "HUF" && priceMinor % 100 != 0L) return false
        return priceMinor in range
    }

    /**
     * Shortens text to a valid label (1-16 characters, counted in Unicode code points).
     * Blank text gives the fallback.
     */
    fun toLabel(text: String, fallback: String): String {
        val source = text.trim().ifEmpty { fallback.trim() }
        val codePoints = source.codePoints().limit(LABEL_MAX_LENGTH.toLong()).toArray()
        return String(codePoints, 0, codePoints.size).trim()
    }
}
