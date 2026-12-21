package org.xbery.artbeams.payments.comgate

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.xbery.artbeams.config.repository.TestAppConfig
import org.xbery.artbeams.payments.comgate.ComgateIpAllowList.Decision
import org.xbery.artbeams.payments.comgate.config.ComgateConfig
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class ComgateIpAllowListTest :
    FunSpec({
        lateinit var server: MockWebServer

        beforeTest {
            server = MockWebServer()
            server.start()
        }

        afterTest { server.shutdown() }

        class MutableClock(
            var now: Instant
        ) : Clock() {
            override fun getZone() = ZoneOffset.UTC

            override fun withZone(zone: java.time.ZoneId?) = this

            override fun instant(): Instant = now
        }

        fun allowList(clock: Clock, vararg extra: Pair<String, String>) = ComgateIpAllowList(
            ComgateConfig(
                TestAppConfig(mapOf(ComgateConfig.IP_LIST_URL_KEY to server.url("/ips-v4").toString()) + extra.toMap()),
                "1",
                "s"
            ),
            clock
        )

        test("allows only addresses from the Comgate list") {
            server.enqueue(MockResponse().setBody("89.185.236.55/32\n93.185.101.0/24\ninvalid line\n\n"))
            val list = allowList(Clock.systemUTC())

            list.check("89.185.236.55") shouldBe Decision.ALLOWED
            list.check("93.185.101.200") shouldBe Decision.ALLOWED
            list.check("::ffff:89.185.236.55") shouldBe Decision.ALLOWED
            list.check("89.185.236.56") shouldBe Decision.DENIED
            list.check("2001:db8::1") shouldBe Decision.DENIED
            list.check(null) shouldBe Decision.DENIED
            server.requestCount shouldBe 1
        }

        test("list is not available when it was never loaded, retried after one minute") {
            val clock = MutableClock(Instant.parse("2026-12-21T10:00:00Z"))
            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(MockResponse().setBody("89.185.236.55\n"))
            val list = allowList(clock)

            list.check("89.185.236.55") shouldBe Decision.LIST_UNAVAILABLE
            list.check("89.185.236.55") shouldBe Decision.LIST_UNAVAILABLE
            server.requestCount shouldBe 1

            clock.now = clock.now.plusSeconds(61)
            list.check("89.185.236.55") shouldBe Decision.ALLOWED
        }

        test("failed refresh keeps the previous list") {
            val clock = MutableClock(Instant.parse("2026-12-21T10:00:00Z"))
            server.enqueue(MockResponse().setBody("89.185.236.55\n"))
            server.enqueue(MockResponse().setResponseCode(503))
            val list = allowList(clock)

            list.check("89.185.236.55") shouldBe Decision.ALLOWED
            clock.now = clock.now.plusSeconds(25 * 3600)
            list.check("89.185.236.55") shouldBe Decision.ALLOWED
            server.requestCount shouldBe 2
        }

        test("extra ranges and disabled check") {
            server.enqueue(MockResponse().setBody("89.185.236.55\n"))
            allowList(Clock.systemUTC(), ComgateConfig.NOTIFICATION_IP_RANGES_KEY to "127.0.0.0/8")
                .check("127.0.0.1") shouldBe Decision.ALLOWED
            allowList(Clock.systemUTC(), ComgateConfig.NOTIFICATION_IP_CHECK_KEY to "false")
                .check("1.2.3.4") shouldBe Decision.ALLOWED
        }

        test("IPv4 range parsing") {
            Ipv4Range.parse("10.0.0.0/8")!!.contains(Ipv4Range.parseAddress("10.255.1.1")!!) shouldBe true
            Ipv4Range.parse("0.0.0.0/0")!!.contains(Ipv4Range.parseAddress("8.8.8.8")!!) shouldBe true
            Ipv4Range.parse("256.1.1.1") shouldBe null
            Ipv4Range.parse("1.1.1.1/33") shouldBe null
            Ipv4Range.parse("example.com") shouldBe null
        }
    })
