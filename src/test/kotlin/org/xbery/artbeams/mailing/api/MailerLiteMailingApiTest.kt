package org.xbery.artbeams.mailing.api

import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.springframework.web.client.HttpStatusCodeException
import org.springframework.web.client.RestTemplate
import org.xbery.artbeams.common.json.ObjectMappers
import java.net.InetSocketAddress
import java.net.URLDecoder

/**
 * Client with a local replacement of MailerLite. It answers as described at https://developers.mailerlite.com/docs/subscribers.html:
 * a subscription of an address that is not active needs the "resubscribe" parameter, otherwise the answer is 422.
 * @author Radek Beran
 */
class MailerLiteMailingApiTest :
    StringSpec({
        val email = "jana+news@example.com"

        class MailerLite(
            vararg known: Pair<String, String>,
            private val canResubscribe: Boolean = true,
            private val isDataWrong: Boolean = false,
            private val beforeStatus: MailerLite.() -> Unit = {}
        ) : AutoCloseable {
            val statuses = known.toMap().toMutableMap()
            val groups = mutableListOf<Any?>()
            val calls = mutableListOf<String>()
            private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
                createContext("/api/subscribers") { exchange ->
                    val body = exchange.requestBody.readBytes().decodeToString()
                    val (code, answer) = when (exchange.requestMethod) {
                        "POST" -> {
                            subscribe(ObjectMappers.DEFAULT_MAPPER.readValue(body, Map::class.java))
                        }

                        "GET" -> {
                            calls += "GET"
                            beforeStatus()
                            find(
                                URLDecoder.decode(
                                    exchange.requestURI.rawPath
                                        .substringAfterLast('/')
                                        .replace("+", "%2B"),
                                    Charsets.UTF_8
                                )
                            )
                        }

                        else -> {
                            404 to "{}"
                        }
                    }
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(code, answer.length.toLong())
                    exchange.responseBody.use { it.write(answer.toByteArray()) }
                }
                start()
            }
            val api = MailerLiteMailingApi(
                RestTemplate(),
                mockk {
                    every { baseUrl } returns "http://127.0.0.1:${server.address.port}"
                    every { token } returns "token"
                }
            )

            private fun subscribe(request: Map<*, *>): Pair<Int, String> {
                val address = request["email"] as String
                val isForced = request["resubscribe"] == true
                calls += if (request.containsKey("resubscribe")) "POST resubscribe=${request["resubscribe"]}" else "POST"
                val isKnown = address in statuses
                if (isDataWrong) return 422 to "{}"
                if (statuses[address] in setOf("unsubscribed", "bounced", "junk", "forgotten")) {
                    if (!isForced) return 422 to """{"message":"The given data was invalid."}"""
                    if (canResubscribe) statuses[address] = "active"
                }
                statuses.putIfAbsent(address, "active")
                groups += request["groups"]
                return (if (isKnown) 200 else 201) to subscriber(address)
            }

            private fun find(address: String) = if (address in statuses) 200 to subscriber(address) else 404 to "{}"

            private fun subscriber(address: String) = """{"data":{"id":"1","email":"$address","status":"${statuses[address]}","groups":[]}}"""

            override fun close() = server.stop(0)
        }

        fun MailerLite.confirm() = api.subscribeWithConfirmedConsent(email, "123", "192.0.2.1")

        "new and active address is subscribed by one ordinary call" {
            listOf(MailerLite(), MailerLite(email to "active"), MailerLite(email to "unconfirmed")).forEach { mailerLite ->
                mailerLite.use {
                    it.confirm() shouldBe ConfirmedSubscriptionResult.SUBSCRIBED
                    it.calls shouldContainExactly listOf("POST")
                    it.groups shouldContainExactly listOf(listOf("123"))
                }
            }
        }

        "address that unsubscribed is active again after a confirmed consent" {
            MailerLite(email to "unsubscribed").use {
                it.confirm() shouldBe ConfirmedSubscriptionResult.RESUBSCRIBED
                it.statuses[email] shouldBe "active"
                it.calls shouldContainExactly listOf("POST", "GET", "POST resubscribe=true")
                it.groups shouldContainExactly listOf(listOf("123"))
            }
        }

        "bounced, junk and unknown status is never forced" {
            listOf("bounced", "junk", "forgotten").forEach { status ->
                MailerLite(email to status).use {
                    it.confirm() shouldBe ConfirmedSubscriptionResult.REFUSED
                    it.statuses[email] shouldBe status
                    it.calls shouldContainExactly listOf("POST", "GET")
                    it.groups.size shouldBe 0
                }
            }
        }

        "address that stays unsubscribed is not reported as subscribed" {
            MailerLite(email to "unsubscribed", canResubscribe = false).use { it.confirm() shouldBe ConfirmedSubscriptionResult.REFUSED }
        }

        "double click ends well also when the first click has just activated the address" {
            MailerLite(email to "unsubscribed", beforeStatus = { statuses[email] = "active" }).use {
                it.confirm() shouldBe ConfirmedSubscriptionResult.SUBSCRIBED
                it.calls shouldContainExactly listOf("POST", "GET", "POST")
            }
        }

        "refused data of a new or active address are an error" {
            MailerLite(isDataWrong = true).use { shouldThrow<HttpStatusCodeException> { it.confirm() }.statusCode.value() shouldBe 404 }
            MailerLite(email to "active", isDataWrong = true).use {
                shouldThrow<HttpStatusCodeException> { it.confirm() }.statusCode.value() shouldBe 422
            }
        }

        "other subscriptions never activate an address that unsubscribed" {
            MailerLite(email to "unsubscribed").use {
                shouldThrow<HttpStatusCodeException> { it.api.subscribeToGroup(email, null, "123", null) }.statusCode.value() shouldBe 422
                // Forms of the free e-book and of the newsletter
                shouldThrow<HttpStatusCodeException> { it.api.resubscribeToGroup(email, "", "123", null) }.statusCode.value() shouldBe 422
                it.statuses[email] shouldBe "unsubscribed"
                it.calls shouldContainExactly listOf("POST", "POST")
            }
        }
    })
