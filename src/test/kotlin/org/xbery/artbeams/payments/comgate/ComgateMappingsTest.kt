package org.xbery.artbeams.payments.comgate

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.gateway.PaymentGatewayException

class ComgateMappingsTest :
    FunSpec({
        test("maps every documented Comgate status") {
            ComgateMappings.toPaymentStatus("PENDING") shouldBe PaymentStatus.PENDING
            ComgateMappings.toPaymentStatus("AUTHORIZED") shouldBe PaymentStatus.AUTHORIZED
            ComgateMappings.toPaymentStatus("PAID") shouldBe PaymentStatus.PAID
            ComgateMappings.toPaymentStatus("CANCELLED") shouldBe PaymentStatus.CANCELLED
        }

        test("undocumented or missing status is an error") {
            shouldThrow<PaymentGatewayException> { ComgateMappings.toPaymentStatus("REFUNDED") }
            shouldThrow<PaymentGatewayException> { ComgateMappings.toPaymentStatus("paid") }
            shouldThrow<PaymentGatewayException> { ComgateMappings.toPaymentStatus(null) }
        }

        test("maps our methods to Comgate method groups") {
            ComgateMappings.toComgateMethod(PaymentMethod.ONLINE_CARD) shouldBe "CARD_ALL"
            ComgateMappings.toComgateMethod(PaymentMethod.ONLINE_BANK) shouldBe "BANK_ONLY"
            ComgateMappings.toComgateMethod(PaymentMethod.APPLE_PAY) shouldBe "APPLEPAY_REDIRECT"
            ComgateMappings.toComgateMethod(PaymentMethod.GOOGLE_PAY) shouldBe "GOOGLEPAY_REDIRECT"
            shouldThrow<PaymentGatewayException> { ComgateMappings.toComgateMethod(PaymentMethod.SIMPLESHOP) }
        }

        test("maps used Comgate methods back to our methods") {
            ComgateMappings.toUsedMethod("CARD_CZ_CSOB_2") shouldBe PaymentMethod.ONLINE_CARD
            ComgateMappings.toUsedMethod("BANK_CZ_KB_PSD2") shouldBe PaymentMethod.ONLINE_BANK
            ComgateMappings.toUsedMethod("APPLEPAY_REDIRECT") shouldBe PaymentMethod.APPLE_PAY
            ComgateMappings.toUsedMethod("GOOGLEPAY_REDIRECT") shouldBe PaymentMethod.GOOGLE_PAY
            ComgateMappings.toUsedMethod("LATER_TWISTO") shouldBe null
            ComgateMappings.toUsedMethod(null) shouldBe null
        }
    })
