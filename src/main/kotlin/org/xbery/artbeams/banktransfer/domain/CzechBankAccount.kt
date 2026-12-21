package org.xbery.artbeams.banktransfer.domain

import java.math.BigInteger

/**
 * Czech domestic bank account number ([prefix-]number/bankCode), validated by the official modulo 11 checksum.
 *
 * @author Radek Beran
 */
data class CzechBankAccount(
    val prefix: String?,
    val number: String,
    val bankCode: String
) {
    init {
        require(prefix == null || PREFIX_REGEX.matches(prefix)) { "Invalid account number prefix" }
        require(NUMBER_REGEX.matches(number)) { "Invalid account number" }
        require(BANK_CODE_REGEX.matches(bankCode)) { "Invalid bank code" }
        require(prefix == null || hasValidChecksum(prefix, PREFIX_WEIGHTS)) { "Invalid checksum of account number prefix" }
        require(hasValidChecksum(number, NUMBER_WEIGHTS)) { "Invalid checksum of account number" }
    }

    /** Account number for humans, e.g. 19-2000145399/0800. */
    val displayValue: String get() = (if (prefix != null) "$prefix-" else "") + "$number/$bankCode"

    /** IBAN of the account (without spaces), e.g. CZ6508000000192000145399. */
    fun toIban(): String {
        val bban = bankCode + (prefix ?: "").padStart(6, '0') + number.padStart(10, '0')
        // Reason: ISO 13616 check digits - BBAN + country code converted to digits (C=12, Z=35) + "00", modulo 97.
        val checkDigits = 98 - BigInteger(bban + "123500").mod(BigInteger.valueOf(97)).toInt()
        return "CZ" + checkDigits.toString().padStart(2, '0') + bban
    }

    companion object {
        private val PREFIX_REGEX = Regex("^[0-9]{1,6}$")
        private val NUMBER_REGEX = Regex("^[0-9]{2,10}$")
        private val BANK_CODE_REGEX = Regex("^[0-9]{4}$")
        private val PREFIX_WEIGHTS = intArrayOf(10, 5, 8, 4, 2, 1)
        private val NUMBER_WEIGHTS = intArrayOf(6, 3, 7, 9, 10, 5, 8, 4, 2, 1)

        /**
         * Parses account number in format [prefix-]number and bank code.
         * @throws IllegalArgumentException if the account is not a valid Czech bank account
         */
        fun parse(accountNumber: String, bankCode: String): CzechBankAccount {
            val parts = accountNumber.trim().split('-')
            require(parts.size in 1..2) { "Invalid account number format" }
            return if (parts.size == 2) {
                CzechBankAccount(parts[0], parts[1], bankCode.trim())
            } else {
                CzechBankAccount(null, parts[0], bankCode.trim())
            }
        }

        private fun hasValidChecksum(digits: String, weights: IntArray): Boolean {
            val padded = digits.padStart(weights.size, '0')
            val sum = padded.indices.sumOf { i -> (padded[i] - '0') * weights[i] }
            return sum % 11 == 0
        }
    }
}
