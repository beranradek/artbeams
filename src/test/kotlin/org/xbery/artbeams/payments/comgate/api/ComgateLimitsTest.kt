package org.xbery.artbeams.payments.comgate.api

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class ComgateLimitsTest :
    FunSpec({
        test("price limits per currency") {
            ComgateLimits.isPriceAllowed(100, "CZK") shouldBe true
            ComgateLimits.isPriceAllowed(99, "CZK") shouldBe false
            ComgateLimits.isPriceAllowed(100_000_000, "CZK") shouldBe true
            ComgateLimits.isPriceAllowed(100_000_001, "CZK") shouldBe false
            ComgateLimits.isPriceAllowed(10, "EUR") shouldBe true
            ComgateLimits.isPriceAllowed(9, "EUR") shouldBe false
            ComgateLimits.isPriceAllowed(10_050, "HUF") shouldBe false
            ComgateLimits.isPriceAllowed(1000, "XYZ") shouldBe false
        }

        test("label has 1-16 characters") {
            ComgateLimits.toLabel("Snadná cesta ke zdraví a vitalitě", "123") shouldBe "Snadná cesta ke"
            ComgateLimits.toLabel("E-book", "123") shouldBe "E-book"
            ComgateLimits.toLabel("  ", "22411251") shouldBe "22411251"
            ComgateLimits.toLabel("😀".repeat(20), "1").codePointCount(0, ComgateLimits.toLabel("😀".repeat(20), "1").length) shouldBe 16
        }
    })
