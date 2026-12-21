package org.xbery.artbeams.payments.controller

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.xbery.artbeams.config.repository.TestAppConfig
import org.xbery.artbeams.orders.domain.PaymentConfirmationResult
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.payments.comgate.ComgateGateway
import org.xbery.artbeams.payments.comgate.ComgateIpAllowList
import org.xbery.artbeams.payments.comgate.api.ComgateApiClient
import org.xbery.artbeams.payments.comgate.config.ComgateConfig
import org.xbery.artbeams.payments.config.PaymentsConfig
import org.xbery.artbeams.payments.domain.Payment
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.gateway.PaymentGatewayRegistry
import org.xbery.artbeams.payments.repository.PaymentRepository
import org.xbery.artbeams.payments.service.PaymentTestFixtures
import org.xbery.artbeams.payments.service.PaymentTestFixtures.ORDER_ID
import org.xbery.artbeams.payments.service.PaymentTestFixtures.TRANS_ID
import org.xbery.artbeams.payments.service.PaymentVerificationService
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Clock
import java.util.concurrent.TimeUnit

/**
 * Push notification end to end: controller -> verification service -> real Comgate gateway and API client
 * against a mock Comgate server. Repository and order service are in-memory fakes (no real payments, no DB).
 */
class ComgateNotificationIntegrationTest :
    FunSpec({
        val merchant = "123456"
        val secret = "gx4q8OV3TJt6noJnfhjqJKyX3Z6Ych0y"
        val comgateIp = "89.185.236.55"
        lateinit var comgate: MockWebServer
        lateinit var mockMvc: MockMvc
        val repository = mockk<PaymentRepository>()
        val orderService = mockk<OrderService>()
        var stored: Payment = PaymentTestFixtures.payment()
        var paidEmailsSent = 0

        beforeTest {
            comgate = MockWebServer()
            comgate.start()
            stored = PaymentTestFixtures.payment()
            paidEmailsSent = 0
            clearMocks(repository, orderService)

            val config = ComgateConfig(
                TestAppConfig(
                    mapOf(
                        ComgateConfig.ENABLED_KEY to "true",
                        ComgateConfig.API_BASE_URL_KEY to comgate.url("/").toString(),
                        ComgateConfig.IP_LIST_URL_KEY to comgate.url("/ips-v4").toString(),
                        ComgateConfig.REQUEST_TIMEOUT_KEY to "1"
                    )
                ),
                merchant,
                secret
            )
            val objectMapper = jacksonObjectMapper()
            val gateway = ComgateGateway(config, ComgateApiClient(config, objectMapper), objectMapper)
            val registry = PaymentGatewayRegistry(listOf(gateway), PaymentsConfig(TestAppConfig(emptyMap())))
            val verificationService = PaymentVerificationService(
                registry,
                repository,
                orderService,
                mockk<SystemEventLogService>(relaxed = true),
                mockk<ApplicationEventPublisher>(relaxed = true),
                Clock.systemUTC()
            )
            val controller = ComgateNotificationController(
                ComgateIpAllowList(config, Clock.systemUTC()),
                verificationService,
                mockk(relaxed = true)
            )
            mockMvc = MockMvcBuilders.standaloneSetup(controller).build()

            every { repository.findByProviderReference(PaymentProvider.COMGATE, TRANS_ID) } answers { stored }
            every { repository.findByProviderReference(PaymentProvider.COMGATE, "XXXX-XXXX-XXXX") } returns null
            every { repository.requireById(any()) } answers { stored }
            every { repository.recordStatusCheck(any(), any(), any(), any()) } returns true
            every { repository.compareAndSetStatus(any(), any(), any(), any(), any(), any(), any()) } answers {
                val newStatus = secondArg<PaymentStatus>()
                if (stored.status in newStatus.allowedPredecessors()) {
                    stored = stored.copy(status = newStatus)
                    true
                } else {
                    false
                }
            }
            every { orderService.requireByOrderId(ORDER_ID) } returns PaymentTestFixtures.order()
            // Idempotent order confirmation like OrderServiceImpl.confirmPayment: e-mail only on the first call.
            every { orderService.confirmPayment(ORDER_ID, any()) } answers {
                if (paidEmailsSent == 0) {
                    paidEmailsSent++
                    PaymentConfirmationResult.CONFIRMED
                } else {
                    PaymentConfirmationResult.ALREADY_PAID
                }
            }
        }

        afterTest { comgate.shutdown() }

        fun ipList() = MockResponse().setBody("$comgateIp/32\n")

        fun statusPaid() = MockResponse().setHeader("Content-Type", "application/json").setBody(
            """{"code":0,"message":"OK","test":"true","price":"19900","curr":"CZK","label":"E-book","refId":"22411251",""" +
                """"method":"CARD_CZ_CSOB_2","email":"jan@example.com","transId":"$TRANS_ID","status":"PAID"}"""
        )

        fun push(secretValue: String = secret, transId: String = TRANS_ID, status: String = "PAID") =
            """{"merchant":"$merchant","test":"true","price":"19900","curr":"CZK","label":"E-book","refId":"22411251",""" +
                """"method":"CARD_CZ_CSOB_2","email":"jan@example.com","transId":"$transId","secret":"$secretValue",""" +
                """"status":"$status","fullName":"Jan Novák"}"""

        fun send(body: String, ip: String = comgateIp, contentType: MediaType = MediaType.APPLICATION_JSON) =
            mockMvc.perform(
                post(ComgateNotificationController.NOTIFICATION_PATH)
                    .contentType(contentType)
                    .content(body)
                    .with {
                        it.remoteAddr = ip
                        it
                    }
            )

        test("valid push is verified by status API and pays the order") {
            comgate.enqueue(ipList())
            comgate.enqueue(statusPaid())

            send(push()).andExpect(status().isOk)

            stored.status shouldBe PaymentStatus.PAID
            paidEmailsSent shouldBe 1
            comgate.takeRequest().path shouldBe "/ips-v4"
            val statusRequest = comgate.takeRequest()
            statusRequest.path shouldBe "/v2.0/payment/transId/$TRANS_ID.json"
            statusRequest.method shouldBe "GET"
        }

        test("repeated push does not send e-mails again") {
            comgate.enqueue(ipList())
            comgate.enqueue(statusPaid())
            comgate.enqueue(statusPaid())
            comgate.enqueue(statusPaid())

            send(push()).andExpect(status().isOk)
            send(push()).andExpect(status().isOk)
            send(push()).andExpect(status().isOk)

            paidEmailsSent shouldBe 1
            stored.status shouldBe PaymentStatus.PAID
        }

        test("push claiming PAID is not trusted when status API says PENDING") {
            comgate.enqueue(ipList())
            comgate.enqueue(statusPaid().setBody(statusPaid().getBody()!!.readUtf8().replace("\"PAID\"", "\"PENDING\"")))

            send(push(status = "PAID")).andExpect(status().isOk)

            stored.status shouldBe PaymentStatus.PENDING
            paidEmailsSent shouldBe 0
        }

        test("invalid secret is rejected without calling the status API") {
            comgate.enqueue(ipList())

            send(push(secretValue = "forged")).andExpect(status().isForbidden)

            comgate.requestCount shouldBe 1
            stored.status shouldBe PaymentStatus.PENDING
        }

        test("push from a non-Comgate address is rejected") {
            comgate.enqueue(ipList())

            send(push(), ip = "203.0.113.7").andExpect(status().isForbidden)

            comgate.requestCount shouldBe 1
            stored.status shouldBe PaymentStatus.PENDING
        }

        test("unknown transaction is acknowledged without status call") {
            comgate.enqueue(ipList())

            send(push(transId = "XXXX-XXXX-XXXX")).andExpect(status().isOk)

            comgate.requestCount shouldBe 1
        }

        test("form encoded push of HTTP POST protocol is accepted") {
            comgate.enqueue(ipList())
            comgate.enqueue(statusPaid())
            val form = "merchant=$merchant&test=true&price=19900&curr=CZK&label=E-book&refId=22411251&transId=$TRANS_ID" +
                "&secret=$secret&status=PAID"

            send(form, contentType = MediaType.APPLICATION_FORM_URLENCODED).andExpect(status().isOk)

            stored.status shouldBe PaymentStatus.PAID
        }

        test("malformed push is a bad request") {
            comgate.enqueue(ipList())
            send("{not json").andExpect(status().isBadRequest)
        }

        test("status API timeout answers 503 so Comgate repeats the push") {
            comgate.enqueue(ipList())
            comgate.enqueue(statusPaid().setHeadersDelay(3, TimeUnit.SECONDS))

            send(push()).andExpect(status().isServiceUnavailable)

            stored.status shouldBe PaymentStatus.PENDING
            paidEmailsSent shouldBe 0
        }

        test("status API error code answers 503") {
            comgate.enqueue(ipList())
            comgate.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("""{"code":1500,"message":"error"}"""))

            send(push()).andExpect(status().isServiceUnavailable)
        }

        test("IP list not available answers 503") {
            comgate.enqueue(MockResponse().setResponseCode(500))
            send(push()).andExpect(status().isServiceUnavailable)
            stored.status shouldBe PaymentStatus.PENDING
        }
    })
