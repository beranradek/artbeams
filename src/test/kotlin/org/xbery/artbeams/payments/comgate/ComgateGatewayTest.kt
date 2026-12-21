package org.xbery.artbeams.payments.comgate

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.xbery.artbeams.config.repository.TestAppConfig
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.payments.comgate.api.ComgateApiClient
import org.xbery.artbeams.payments.comgate.api.ComgateCreatePaymentRequest
import org.xbery.artbeams.payments.comgate.api.ComgateCreatePaymentResponse
import org.xbery.artbeams.payments.comgate.api.ComgatePaymentStatusResponse
import org.xbery.artbeams.payments.comgate.api.ComgateRefundRequest
import org.xbery.artbeams.payments.comgate.api.ComgateResultResponse
import org.xbery.artbeams.payments.comgate.config.ComgateConfig
import org.xbery.artbeams.payments.domain.MinorUnitAmount
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.gateway.CreatePaymentRequest
import org.xbery.artbeams.payments.gateway.IncomingNotification
import org.xbery.artbeams.payments.gateway.PaymentGatewayAuthenticationException
import org.xbery.artbeams.payments.gateway.PaymentGatewayException
import org.xbery.artbeams.payments.gateway.RefundPaymentRequest
import org.xbery.artbeams.payments.gateway.ReturnUrls
import tools.jackson.module.kotlin.jacksonObjectMapper

class ComgateGatewayTest :
    FunSpec({
        val apiClient = mockk<ComgateApiClient>()
        val config = ComgateConfig(
            TestAppConfig(
                mapOf(
                    ComgateConfig.ENABLED_KEY to "true",
                    ComgateConfig.METHODS_KEY to "ONLINE_CARD, APPLE_PAY, SIMPLESHOP, UNKNOWN",
                    ComgateConfig.EXPIRATION_TIME_KEY to "2d"
                )
            ),
            MERCHANT,
            SECRET
        )
        val gateway = ComgateGateway(config, apiClient, jacksonObjectMapper())

        val request = CreatePaymentRequest(
            orderId = "order-1",
            orderNumber = "22411251",
            amount = MinorUnitAmount(19900, "CZK"),
            label = "Snadná cesta ke zdraví",
            productCode = "snadna-cesta",
            method = PaymentMethod.ONLINE_BANK,
            customerEmail = "jan@example.com",
            customerFullName = "Jan Novák",
            returnUrls = ReturnUrls("https://x/paid", "https://x/cancelled", "https://x/pending")
        )

        test("is enabled and offers only methods supported by Comgate") {
            gateway.isEnabled() shouldBe true
            gateway.supportedMethods() shouldBe listOf(PaymentMethod.ONLINE_CARD, PaymentMethod.APPLE_PAY)
        }

        test("creates payment with documented fields") {
            val sent = slot<ComgateCreatePaymentRequest>()
            every { apiClient.createPayment(capture(sent)) } returns
                ComgateCreatePaymentResponse(0, "OK", "AB12-CD34-EF56", "https://pay1.comgate.cz/init?id=AB12-CD34-EF56")

            val created = gateway.createPayment(request)

            created.providerReference shouldBe "AB12-CD34-EF56"
            created.redirectUrl shouldBe "https://pay1.comgate.cz/init?id=AB12-CD34-EF56"
            created.test shouldBe true
            with(sent.captured) {
                test shouldBe true
                price shouldBe 19900
                curr shouldBe "CZK"
                label shouldBe "Snadná cesta ke"
                refId shouldBe "22411251"
                method shouldBe "BANK_ONLY"
                fullName shouldBe "Jan Novák"
                country shouldBe "CZ"
                lang shouldBe "cs"
                category shouldBe "OTHER"
                delivery shouldBe "ELECTRONIC_DELIVERY"
                expirationTime shouldBe "2d"
                urlPaid shouldBe "https://x/paid"
                urlCancelled shouldBe "https://x/cancelled"
                urlPending shouldBe "https://x/pending"
            }
        }

        test("price outside Comgate limits is rejected before the call") {
            shouldThrow<PaymentGatewayException> { gateway.createPayment(request.copy(amount = MinorUnitAmount(50, "CZK"))) }
        }

        test("status is mapped and validated") {
            every { apiClient.getStatus("AB12-CD34-EF56") } returns statusResponse("PAID")

            val state = gateway.getPaymentStatus("AB12-CD34-EF56")

            state.status shouldBe PaymentStatus.PAID
            state.amount shouldBe MinorUnitAmount(19900, "CZK")
            state.orderNumber shouldBe "22411251"
            state.test shouldBe true
            state.usedMethod shouldBe PaymentMethod.ONLINE_CARD
        }

        test("status with a different transId or invalid data is an error") {
            every { apiClient.getStatus("AB12-CD34-EF56") } returns statusResponse("PAID").copy(transId = "XXXX-XXXX-XXXX")
            shouldThrow<PaymentGatewayException> { gateway.getPaymentStatus("AB12-CD34-EF56") }

            every { apiClient.getStatus("AB12-CD34-EF56") } returns statusResponse("PAID").copy(price = "abc")
            shouldThrow<PaymentGatewayException> { gateway.getPaymentStatus("AB12-CD34-EF56") }

            every { apiClient.getStatus("AB12-CD34-EF56") } returns statusResponse("PAID").copy(test = "maybe")
            shouldThrow<PaymentGatewayException> { gateway.getPaymentStatus("AB12-CD34-EF56") }

            every { apiClient.getStatus("AB12-CD34-EF56") } returns statusResponse("SOMETHING")
            shouldThrow<PaymentGatewayException> { gateway.getPaymentStatus("AB12-CD34-EF56") }
        }

        fun json(merchant: String, secret: String, transId: String? = "AB12-CD34-EF56") = IncomingNotification(
            "application/json",
            (
                """{"merchant":"$merchant","test":"true","price":"19900","curr":"CZK","label":"E-book","refId":"22411251",""" +
                    """"method":"CARD_CZ_CSOB_2","email":"jan@example.com","secret":"$secret","status":"PAID"""" +
                    (transId?.let { ""","transId":"$it"""" } ?: "") + "}"
            ).toByteArray(),
            "89.185.236.55"
        )

        test("valid JSON notification returns the transaction to verify") {
            gateway.parseNotification(json(MERCHANT, SECRET)).providerReference shouldBe "AB12-CD34-EF56"
        }

        test("valid form notification is accepted") {
            val body = "merchant=$MERCHANT&test=true&price=19900&curr=CZK&refId=22411251&transId=AB12-CD34-EF56" +
                "&secret=$SECRET&status=PAID&label=E-book%20Zdrav%C3%AD"
            val notification = IncomingNotification("application/x-www-form-urlencoded; charset=UTF-8", body.toByteArray(), null)
            gateway.parseNotification(notification).providerReference shouldBe "AB12-CD34-EF56"
        }

        test("wrong secret or merchant is rejected") {
            shouldThrow<PaymentGatewayAuthenticationException> { gateway.parseNotification(json(MERCHANT, "wrong")) }
            shouldThrow<PaymentGatewayAuthenticationException> { gateway.parseNotification(json("999999", SECRET)) }
            shouldThrow<PaymentGatewayAuthenticationException> { gateway.parseNotification(json(MERCHANT, "")) }
        }

        test("missing transId or unparsable body is rejected without leaking the secret") {
            shouldThrow<PaymentGatewayException> { gateway.parseNotification(json(MERCHANT, SECRET, transId = null)) }
            val e = shouldThrow<PaymentGatewayException> {
                gateway.parseNotification(IncomingNotification("application/json", "{secret:$SECRET".toByteArray(), null))
            }
            e.message!! shouldNotContain SECRET
        }

        test("refund sends test flag of the payment") {
            val sent = slot<ComgateRefundRequest>()
            every { apiClient.refund(capture(sent)) } returns ComgateResultResponse(0, "OK")

            gateway.refund(RefundPaymentRequest("AB12-CD34-EF56", MinorUnitAmount(19900, "CZK"), "22411251", test = false))

            sent.captured shouldBe ComgateRefundRequest("AB12-CD34-EF56", 19900, test = false, refId = "22411251")
        }

        test("refund of zero amount is rejected") {
            shouldThrow<PaymentGatewayException> {
                gateway.refund(RefundPaymentRequest("AB12-CD34-EF56", MinorUnitAmount(0, "CZK"), "1", test = true))
            }
        }

        test("cancel calls Comgate cancel") {
            every { apiClient.cancel("AB12-CD34-EF56") } returns ComgateResultResponse(0, "OK")
            gateway.cancelPayment("AB12-CD34-EF56")
            verify { apiClient.cancel("AB12-CD34-EF56") }
        }
    }) {
    companion object {
        const val MERCHANT = "123456"
        const val SECRET = "gx4q8OV3TJt6noJnfhjqJKyX3Z6Ych0y"

        fun statusResponse(status: String) = ComgatePaymentStatusResponse(
            code = 0,
            message = "OK",
            test = "true",
            price = "19900",
            curr = "CZK",
            label = "E-book",
            refId = "22411251",
            method = "CARD_CZ_CSOB_2",
            email = "jan@example.com",
            transId = "AB12-CD34-EF56",
            status = status
        )
    }
}
