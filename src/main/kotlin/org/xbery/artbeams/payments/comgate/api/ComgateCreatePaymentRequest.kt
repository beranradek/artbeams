package org.xbery.artbeams.payments.comgate.api

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty

/**
 * Request body of Comgate "create" method, `POST /v2.0/payment.json`.
 * Only the fields used by this application are modelled; optional null fields are not sent.
 *
 * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-create (Request Body schema).
 *
 * @author Radek Beran
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class ComgateCreatePaymentRequest(
    /** true = test payment, false or missing = production payment. */
    val test: Boolean,
    /** Country code limiting the offered methods, e.g. "CZ" (default of Comgate). */
    val country: String,
    /** Price in cents or pennies (int32); min/max per currency, see [ComgateLimits]. */
    val price: Int,
    /** Currency code according to ISO 4217 (CZK, EUR, PLN, HUF, USD, GBP, RON, HRK, NOK, SEK). */
    val curr: String,
    /** Short description of the product, 1-16 characters. */
    val label: String,
    /** Variable symbol or order number on the Client's side (need not be unique). */
    val refId: String,
    /** Payment method from the payment methods table, "ALL" or a method expression. */
    val method: String,
    /** Payer's contact e-mail (either email or phone is required). */
    val email: String,
    /** Payer's full name, e.g. "Josef Novák" (required). */
    val fullName: String,
    /** Product identifier, shown in the daily csv as Product. */
    val name: String? = null,
    /** Language code (ISO 639-1) of the payment gateway, default "cs". */
    val lang: String? = null,
    /** Product category: PHYSICAL_GOODS_ONLY or OTHER (gift cards, vouchers, services). */
    val category: String? = null,
    /** Delivery method: HOME_DELIVERY, PICKUP or ELECTRONIC_DELIVERY. */
    val delivery: String? = null,
    /** Payment expiration, e.g. "30m", "10h", "2d" (30 minutes to 7 days). */
    val expirationTime: String? = null,
    /** Return URL after a paid payment; ${'$'}{id} and ${'$'}{refId} placeholders are replaced by Comgate. */
    @get:JsonProperty("url_paid")
    val urlPaid: String? = null,
    /** Return URL after a cancelled payment. */
    @get:JsonProperty("url_cancelled")
    val urlCancelled: String? = null,
    /** Return URL when the payment result is not known yet. */
    @get:JsonProperty("url_pending")
    val urlPending: String? = null
) {
    companion object {
        const val CATEGORY_OTHER = "OTHER"
        const val DELIVERY_ELECTRONIC = "ELECTRONIC_DELIVERY"
    }
}
