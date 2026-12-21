package org.xbery.artbeams.banktransfer.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.xbery.artbeams.banktransfer.domain.BankTransferInstructions
import org.xbery.artbeams.banktransfer.domain.BankTransferInstructionsResult
import org.xbery.artbeams.banktransfer.domain.CzechBankAccount
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.PaymentMethod
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Normalizer

/**
 * Prepares bank transfer instructions (incl. QR Platba payload) for an order.
 * Uses only real data of the order and configured bank account; never falls back to any default value.
 * Instructions are prepared only for an order recorded as paid by bank transfer: a customer who pays (or paid)
 * online through a payment gateway, or whose payment method is unknown, must not be asked to transfer money.
 *
 * @author Radek Beran
 */
@Service
class BankTransferInstructionsService(
    private val appConfig: AppConfig
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    fun prepareInstructions(order: Order, paymentMessage: String): BankTransferInstructionsResult {
        if (order.state.isAfterPayment()) {
            return BankTransferInstructionsResult.Unavailable(MSG_ALREADY_PAID)
        }
        if (order.state != OrderState.CREATED && order.state != OrderState.CONFIRMED) {
            return BankTransferInstructionsResult.Unavailable(MSG_NOT_PAYABLE)
        }
        if (order.paymentMethod == PaymentMethod.PAYMENT_GATEWAY) {
            return BankTransferInstructionsResult.Unavailable(MSG_GATEWAY_PAYMENT_PENDING)
        }
        if (order.paymentMethod != PaymentMethod.BANK_TRANSFER) {
            logger.info(
                "Bank transfer instructions are not shown for order ${order.orderNumber} with payment method " +
                    "${order.paymentMethod}, only for ${PaymentMethod.BANK_TRANSFER}"
            )
            return BankTransferInstructionsResult.Unavailable(MSG_PAYMENT_METHOD_UNKNOWN)
        }

        val account = findBankAccount() ?: return unavailable(order, "bank account is not configured or is invalid")
        val total = order.totalPrice() ?: return unavailable(order, "order total price cannot be determined")
        if (total.price <= BigDecimal.ZERO) {
            return unavailable(order, "order total price ${total.price} is not positive")
        }
        if (!CURRENCY_REGEX.matches(total.currency)) {
            return unavailable(order, "order currency is invalid")
        }
        val amount = total.price.setScale(2, RoundingMode.HALF_UP)
        if (amount.precision() - amount.scale() > MAX_AMOUNT_INTEGER_DIGITS) {
            return unavailable(order, "order total price ${total.price} is too high for QR payment")
        }
        val variableSymbol = order.orderNumber
        if (!VARIABLE_SYMBOL_REGEX.matches(variableSymbol)) {
            return unavailable(order, "order number cannot be used as variable symbol (max. 10 digits)")
        }
        val message = sanitizeMessage(paymentMessage)
        val spdPayload = buildSpdPayload(account, amount, total.currency, variableSymbol, message)
        return BankTransferInstructionsResult.Available(
            BankTransferInstructions(
                account = account,
                amount = total.copy(price = amount),
                variableSymbol = variableSymbol,
                message = message,
                spdPayload = spdPayload
            )
        )
    }

    private fun findBankAccount(): CzechBankAccount? {
        val accountNumber = appConfig.findConfig(ACCOUNT_NUMBER_KEY)?.trim()
        val bankCode = appConfig.findConfig(BANK_CODE_KEY)?.trim()
        if (accountNumber.isNullOrEmpty() || bankCode.isNullOrEmpty()) {
            logger.error("Bank transfer account is not configured, set $ACCOUNT_NUMBER_KEY and $BANK_CODE_KEY in config")
            return null
        }
        return try {
            CzechBankAccount.parse(accountNumber, bankCode)
        } catch (e: IllegalArgumentException) {
            logger.error("Configured bank transfer account ($ACCOUNT_NUMBER_KEY, $BANK_CODE_KEY) is invalid: ${e.message}")
            null
        }
    }

    private fun unavailable(order: Order, reason: String): BankTransferInstructionsResult.Unavailable {
        logger.error("Cannot show bank transfer payment for order ${order.orderNumber} (${order.id}): $reason")
        return BankTransferInstructionsResult.Unavailable(MSG_PAYMENT_DATA_MISSING)
    }

    companion object {
        const val ACCOUNT_NUMBER_KEY = "bankTransfer.accountNumber"
        const val BANK_CODE_KEY = "bankTransfer.bankCode"

        const val MSG_ALREADY_PAID = "Objednávka je již zaplacena. Děkujeme!"
        const val MSG_NOT_PAYABLE = "Tato objednávka již nečeká na platbu."
        const val MSG_PAYMENT_DATA_MISSING =
            "Platební údaje teď nelze zobrazit. Pro platbu použijte údaje z e-mailu s potvrzením objednávky, " +
                "nebo nás prosím kontaktujte."
        const val MSG_GATEWAY_PAYMENT_PENDING =
            "Platbu online zpracovává platební brána. Nic dalšího převádět nemusíte. Jakmile platbu obdržíme, " +
                "pošleme vám e-mail s přístupem k produktu."
        const val MSG_PAYMENT_METHOD_UNKNOWN =
            "Pokud jste platili online (např. kartou), nic dalšího převádět nemusíte - o přijetí platby vás budeme " +
                "informovat e-mailem. Pokud jste zvolili platbu převodem, platební údaje najdete v e-mailu " +
                "s potvrzením objednávky."
        const val MSG_ORDER_NOT_FOUND =
            "Objednávku jsme zatím nenašli. Pokud jste platili online (např. kartou), nic dalšího převádět nemusíte - " +
                "o přijetí platby vás budeme informovat e-mailem. Pokud jste zvolili platbu převodem, platební údaje " +
                "najdete v e-mailu s potvrzením objednávky."

        /** Czech variable symbol: up to 10 digits. */
        private val VARIABLE_SYMBOL_REGEX = Regex("^[0-9]{1,10}$")
        private val CURRENCY_REGEX = Regex("^[A-Z]{3}$")
        private const val MAX_AMOUNT_INTEGER_DIGITS = 7
        private const val MAX_MESSAGE_LENGTH = 60

        /**
         * Builds QR Platba (Short Payment Descriptor 1.0) payload.
         * See https://qr-platba.cz/pro-vyvojare/specifikace-formatu/
         */
        internal fun buildSpdPayload(
            account: CzechBankAccount,
            amount: BigDecimal,
            currency: String,
            variableSymbol: String,
            message: String
        ): String {
            val fields = mutableListOf(
                "SPD",
                "1.0",
                "ACC:${account.toIban()}",
                "AM:${amount.setScale(2, RoundingMode.HALF_UP).toPlainString()}",
                "CC:$currency",
                "X-VS:$variableSymbol"
            )
            if (message.isNotEmpty()) {
                fields.add("MSG:$message")
            }
            return fields.joinToString("*")
        }

        /**
         * Removes diacritics and characters not allowed in SPD values ('*' is the field separator) and shortens
         * the message to maximal allowed length.
         */
        internal fun sanitizeMessage(message: String): String = Normalizer
            .normalize(message, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^A-Za-z0-9 .,:/+\\-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_MESSAGE_LENGTH)
            .trim()
    }
}
