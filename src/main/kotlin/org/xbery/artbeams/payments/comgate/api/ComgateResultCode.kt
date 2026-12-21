package org.xbery.artbeams.payments.comgate.api

/**
 * Return codes ("code" response field) of Comgate REST API v2.0 methods, with the documented descriptions.
 *
 * Docs (response "code" of each method):
 * - create: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-create
 * - status: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-status
 * - refund: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-refund
 * - cancel: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-cancel
 *
 * @param retryable true if the documented meaning is a temporary server side error
 *
 * @author Radek Beran
 */
enum class ComgateResultCode(
    val code: Int,
    val description: String,
    val retryable: Boolean = false
) {
    OK(0, "OK"),
    UNKNOWN_ERROR(1100, "unknown error", retryable = true),
    LANGUAGE_NOT_SUPPORTED(1102, "specified language is not supported"),
    METHOD_INCORRECTLY_SPECIFIED(1103, "method incorrectly specified"),
    UNABLE_TO_LOAD_PAYMENT(1104, "unable to load payment"),
    PRICE_NOT_SUPPORTED(1107, "payment price not supported"),
    DATABASE_ERROR(1200, "database error", retryable = true),
    UNKNOWN_ESHOP(1301, "unknown e-shop"),
    MISSING_LINK_OR_LANGUAGE(1303, "missing link or language"),
    INVALID_CATEGORY(1304, "invalid category"),
    PRODUCT_DESCRIPTION_MISSING(1305, "product description missing"),
    CHOOSE_CORRECT_METHOD(1306, "choose the correct method"),
    METHOD_NOT_ALLOWED(1308, "selected payment method is not allowed"),
    INCORRECT_AMOUNT(1309, "incorrect amount"),
    UNKNOWN_CURRENCY(1310, "unknown currency"),
    INVALID_ACCOUNT(1311, "invalid Client's bank account identifier"),
    RECURRING_NOT_ALLOWED(1316, "e-shop does not allow recurring payments"),
    METHOD_NOT_RECURRING(1317, "invalid method - does not support recurring payments"),
    INITIAL_PAYMENT_NOT_FOUND(1318, "initial payment not found"),
    BANK_PROBLEM(1319, "payment cannot be created, problem on the bank's side"),
    INVALID_RECURRING_EMAIL(1320, "invalid email for recurring"),
    UNEXPECTED_DATABASE_RESULT(1399, "unexpected result from database", retryable = true),

    /**
     * "bad request"; for cancel it means: the payment cannot be changed to CANCELLED status
     * (payment not found, payment is not in PENDING status, unauthorized access).
     */
    BAD_REQUEST(1400, "bad request"),
    REFUNDED_PAYMENT_CANCELLED(1401, "refunded payment is in CANCELLED status"),
    REFUND_AMOUNT_TOO_HIGH(1402, "refund amount higher than allowed"),
    UNEXPECTED_ERROR(1500, "unexpected error", retryable = true);

    companion object {
        private val BY_CODE = entries.associateBy { it.code }

        /** Returns the documented code, or null for a code not listed in the docs. */
        fun fromCode(code: Int): ComgateResultCode? = BY_CODE[code]
    }
}
