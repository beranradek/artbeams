package org.xbery.artbeams.payments.comgate.api

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withData
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.xbery.artbeams.config.repository.TestAppConfig
import org.xbery.artbeams.payments.comgate.config.ComgateConfig
import org.xbery.artbeams.payments.gateway.PaymentGatewayException
import org.xbery.artbeams.payments.gateway.PaymentGatewayTimeoutException
import tools.jackson.module.kotlin.jacksonObjectMapper
import tools.jackson.module.kotlin.readValue
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Integration test of [ComgateApiClient] against a mock Comgate server (no real payments).
 */
class ComgateApiClientTest :
    FunSpec({
        val objectMapper = jacksonObjectMapper()
        lateinit var server: MockWebServer
        lateinit var client: ComgateApiClient

        beforeTest {
            server = MockWebServer()
            server.start()
            val config = ComgateConfig(
                TestAppConfig(
                    mapOf(
                        ComgateConfig.API_BASE_URL_KEY to server.url("/").toString(),
                        ComgateConfig.REQUEST_TIMEOUT_KEY to "1"
                    )
                ),
                MERCHANT,
                SECRET
            )
            client = ComgateApiClient(config, objectMapper)
        }

        afterTest {
            server.shutdown()
        }

        fun json(code: Int, body: String, extra: String = ""): MockResponse = MockResponse()
            .setResponseCode(code)
            .setHeader("Content-Type", "application/json")
            .setBody(body + extra)

        val expectedAuth = "Basic " + Base64.getEncoder().encodeToString("$MERCHANT:$SECRET".toByteArray())

        val createRequest = ComgateCreatePaymentRequest(
            test = true,
            country = "CZ",
            price = 19900,
            curr = "CZK",
            label = "E-book Zdraví",
            refId = "22411251",
            method = "CARD_ALL",
            email = "jan@example.com",
            fullName = "Jan Novák",
            name = "ebook-zdravi",
            lang = "cs",
            category = ComgateCreatePaymentRequest.CATEGORY_OTHER,
            delivery = ComgateCreatePaymentRequest.DELIVERY_ELECTRONIC,
            urlPaid = "https://example.com/platba/vysledek?id=\${id}&refId=\${refId}"
        )

        test("create payment sends documented request and returns transId and redirect") {
            server.enqueue(
                json(
                    201,
                    """{"code":0,"message":"OK","transId":"AB12-CD34-EF56",""" +
                        """"redirect":"https://payments.comgate.cz/client/instructions/index?id=AB12-CD34-EF56"}"""
                )
            )

            val response = client.createPayment(createRequest)

            response.transId shouldBe "AB12-CD34-EF56"
            response.redirect shouldBe "https://payments.comgate.cz/client/instructions/index?id=AB12-CD34-EF56"
            val recorded = server.takeRequest()
            recorded.method shouldBe "POST"
            recorded.path shouldBe "/v2.0/payment.json"
            recorded.getHeader("Authorization") shouldBe expectedAuth
            val body: Map<String, Any?> = objectMapper.readValue(recorded.body.readUtf8())
            body["test"] shouldBe true
            body["price"] shouldBe 19900
            body["curr"] shouldBe "CZK"
            body["label"] shouldBe "E-book Zdraví"
            body["refId"] shouldBe "22411251"
            body["method"] shouldBe "CARD_ALL"
            body["email"] shouldBe "jan@example.com"
            body["fullName"] shouldBe "Jan Novák"
            body["url_paid"] shouldBe "https://example.com/platba/vysledek?id=\${id}&refId=\${refId}"
            body.containsKey("url_cancelled") shouldBe false
            body.containsKey("urlPaid") shouldBe false
        }

        context("create payment maps documented error codes") {
            withData(
                1100 to true,
                1102 to false,
                1103 to false,
                1104 to false,
                1107 to false,
                1200 to true,
                1301 to false,
                1303 to false,
                1304 to false,
                1305 to false,
                1306 to false,
                1308 to false,
                1309 to false,
                1310 to false,
                1311 to false,
                1316 to false,
                1317 to false,
                1319 to false,
                1399 to true,
                1400 to false,
                1500 to true
            ) { (code, retryable) ->
                server.enqueue(json(201, """{"code":$code,"message":"error"}"""))
                val e = shouldThrow<ComgateApiException> { client.createPayment(createRequest) }
                e.resultCode shouldBe code
                e.retryable shouldBe retryable
                e.documentedCode?.code shouldBe code
                e.message!! shouldNotContain SECRET
            }
        }

        test("create payment with code 0 but without redirect fails") {
            server.enqueue(json(201, """{"code":0,"message":"OK","transId":"AB12-CD34-EF56"}"""))
            shouldThrow<ComgateApiException> { client.createPayment(createRequest) }
        }

        test("status returns payment fields") {
            server.enqueue(
                json(
                    200,
                    """{"code":0,"message":"OK","test":"true","price":"19900","curr":"CZK","label":"E-book",""" +
                        """"refId":"22411251","method":"CARD_CZ_CSOB_2","email":"jan@example.com","transId":"AB12-CD34-EF56",""" +
                        """"status":"PAID","fee":"unknown","newUndocumentedField":"x"}"""
                )
            )

            val status = client.getStatus("AB12-CD34-EF56")

            status.status shouldBe "PAID"
            status.price shouldBe "19900"
            status.test shouldBe "true"
            status.refId shouldBe "22411251"
            status.method shouldBe "CARD_CZ_CSOB_2"
            val recorded = server.takeRequest()
            recorded.method shouldBe "GET"
            recorded.path shouldBe "/v2.0/payment/transId/AB12-CD34-EF56.json"
            recorded.getHeader("Authorization") shouldBe expectedAuth
        }

        context("status maps documented error codes") {
            withData(1100 to true, 1200 to true, 1400 to false, 1500 to true) { (code, retryable) ->
                server.enqueue(json(200, """{"code":$code,"message":"error"}"""))
                val e = shouldThrow<ComgateApiException> { client.getStatus("AB12-CD34-EF56") }
                e.resultCode shouldBe code
                e.retryable shouldBe retryable
            }
        }

        test("status rejects transaction id that could change the URL path") {
            shouldThrow<PaymentGatewayException> { client.getStatus("../refund") }
            server.requestCount shouldBe 0
        }

        test("refund sends documented request") {
            server.enqueue(json(200, """{"code":0,"message":"OK"}"""))

            client.refund(ComgateRefundRequest("AB12-CD34-EF56", 19900, test = true, refId = "22411251"))

            val recorded = server.takeRequest()
            recorded.method shouldBe "POST"
            recorded.path shouldBe "/v2.0/refund.json"
            val body: Map<String, Any?> = objectMapper.readValue(recorded.body.readUtf8())
            body shouldBe mapOf("transId" to "AB12-CD34-EF56", "amount" to 19900, "test" to true, "refId" to "22411251")
        }

        context("refund maps documented error codes") {
            withData(1100, 1200, 1400, 1401, 1402, 1500) { code ->
                server.enqueue(json(200, """{"code":$code,"message":"error"}"""))
                val e = shouldThrow<ComgateApiException> {
                    client.refund(ComgateRefundRequest("AB12-CD34-EF56", 19900, test = true))
                }
                e.resultCode shouldBe code
            }
        }

        test("cancel uses DELETE and maps code 1400") {
            server.enqueue(json(200, """{"code":0,"message":"OK"}"""))
            client.cancel("AB12-CD34-EF56")
            val recorded = server.takeRequest()
            recorded.method shouldBe "DELETE"
            recorded.path shouldBe "/v2.0/payment/transId/AB12-CD34-EF56.json"

            server.enqueue(json(200, """{"code":1400,"message":"cannot cancel"}"""))
            val e = shouldThrow<ComgateApiException> { client.cancel("AB12-CD34-EF56") }
            e.documentedCode shouldBe ComgateResultCode.BAD_REQUEST
        }

        context("HTTP errors") {
            withData(400 to false, 403 to false, 405 to false, 500 to true, 503 to true) { (httpStatus, retryable) ->
                server.enqueue(MockResponse().setResponseCode(httpStatus))
                val e = shouldThrow<ComgateApiException> { client.getStatus("AB12-CD34-EF56") }
                e.httpStatus shouldBe httpStatus
                e.resultCode shouldBe null
                e.retryable shouldBe retryable
            }
        }

        test("HTTP 204 no content is an error") {
            server.enqueue(MockResponse().setResponseCode(204))
            val e = shouldThrow<ComgateApiException> { client.getStatus("AB12-CD34-EF56") }
            e.httpStatus shouldBe 204
        }

        test("unreadable response is an error") {
            server.enqueue(json(200, "<html>maintenance</html>"))
            shouldThrow<ComgateApiException> { client.getStatus("AB12-CD34-EF56") }
        }

        test("read timeout is a retryable timeout error") {
            server.enqueue(
                json(200, """{"code":0,"message":"OK"}""").setHeadersDelay(3, TimeUnit.SECONDS)
            )
            val e = shouldThrow<PaymentGatewayException> { client.getStatus("AB12-CD34-EF56") }
            e.shouldBeInstanceOf<PaymentGatewayTimeoutException>()
            e.retryable shouldBe true
        }

        test("missing credentials fail before any request") {
            val noCredentials = ComgateApiClient(
                ComgateConfig(TestAppConfig(mapOf(ComgateConfig.API_BASE_URL_KEY to server.url("/").toString())), "", ""),
                objectMapper
            )
            shouldThrow<PaymentGatewayException> { noCredentials.getStatus("AB12-CD34-EF56") }
            server.requestCount shouldBe 0
        }
    }) {
    companion object {
        const val MERCHANT = "123456"
        const val SECRET = "gx4q8OV3TJt6noJnfhjqJKyX3Z6Ych0y"
    }
}
