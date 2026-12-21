package org.xbery.artbeams.payments.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.xbery.artbeams.prices.domain.Price
import java.math.BigDecimal

class MinorUnitAmountTest :
    FunSpec({
        test("converts prices to minor units") {
            MinorUnitAmount.of(Price(BigDecimal("199.00"), "CZK")) shouldBe MinorUnitAmount(19900, "CZK")
            MinorUnitAmount.of(Price(BigDecimal("199.5"), "CZK")) shouldBe MinorUnitAmount(19950, "CZK")
            MinorUnitAmount.of(Price(BigDecimal("1"), "EUR")) shouldBe MinorUnitAmount(100, "EUR")
            MinorUnitAmount.of(Price(BigDecimal.ZERO, "CZK")) shouldBe MinorUnitAmount(0, "CZK")
        }

        test("rejects fractions of a minor unit") {
            shouldThrow<IllegalArgumentException> { MinorUnitAmount.of(Price(BigDecimal("0.001"), "CZK")) }
        }

        test("rejects unsupported currency and negative amount") {
            shouldThrow<IllegalArgumentException> { MinorUnitAmount.of(Price(BigDecimal("10"), "USD")) }
            shouldThrow<IllegalArgumentException> { MinorUnitAmount.of(Price(BigDecimal("-1"), "CZK")) }
        }
    })
