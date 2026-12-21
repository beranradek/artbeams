package org.xbery.artbeams.banktransfer

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.xbery.artbeams.banktransfer.domain.CzechBankAccount

class CzechBankAccountTest :
    StringSpec({
        "converts account with prefix to IBAN" {
            val account = CzechBankAccount.parse("19-2000145399", "0800")
            account.toIban() shouldBe "CZ6508000000192000145399"
            account.displayValue shouldBe "19-2000145399/0800"
        }

        "converts account without prefix to IBAN" {
            CzechBankAccount.parse("2000145399", "0800").toIban() shouldBe "CZ7908000000002000145399"
        }

        "rejects account with invalid checksum" {
            shouldThrow<IllegalArgumentException> { CzechBankAccount.parse("19-2000145398", "0800") }
        }

        "rejects config placeholders and invalid bank code" {
            shouldThrow<IllegalArgumentException> { CzechBankAccount.parse("FILL IN YOUR ACCOUNT NUMBER", "0800") }
            shouldThrow<IllegalArgumentException> { CzechBankAccount.parse("2000145399", "FILL IN YOUR BANK CODE") }
            shouldThrow<IllegalArgumentException> { CzechBankAccount.parse("2000145399", "80") }
        }
    })
