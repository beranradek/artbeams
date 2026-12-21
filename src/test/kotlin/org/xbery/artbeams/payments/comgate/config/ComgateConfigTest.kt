package org.xbery.artbeams.payments.comgate.config

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.xbery.artbeams.config.repository.TestAppConfig

class ComgateConfigTest :
    FunSpec({
        test("disabled by default and test mode by default") {
            val config = ComgateConfig(TestAppConfig(emptyMap()), "123456", "secret")
            config.isEnabled() shouldBe false
            config.isTest() shouldBe true
            config.apiBaseUrl() shouldBe "https://payments.comgate.cz"
            config.methodNames() shouldBe listOf("ONLINE_CARD", "ONLINE_BANK")
        }

        test("enabled flag without credentials is not enabled") {
            val config = ComgateConfig(TestAppConfig(mapOf(ComgateConfig.ENABLED_KEY to "true")), "", " ")
            config.credentials shouldBe null
            config.isEnabled() shouldBe false
        }

        test("enabled with credentials") {
            val config = ComgateConfig(TestAppConfig(mapOf(ComgateConfig.ENABLED_KEY to "true")), "123456", "secret")
            config.isEnabled() shouldBe true
        }

        test("credentials are masked in toString") {
            val credentials = ComgateCredentials("123456", "gx4q8OV3TJt6noJnfhjqJKyX3Z6Ych0y")
            credentials.toString() shouldNotContain "gx4q8OV3"
            credentials.toString() shouldNotContain "123456"
        }

        test("expiration time validation") {
            ComgateConfig.isValidExpirationTime("30m") shouldBe true
            ComgateConfig.isValidExpirationTime("10h") shouldBe true
            ComgateConfig.isValidExpirationTime("7d") shouldBe true
            ComgateConfig.isValidExpirationTime("29m") shouldBe false
            ComgateConfig.isValidExpirationTime("8d") shouldBe false
            ComgateConfig.isValidExpirationTime("1d2h") shouldBe false
            ComgateConfig.isValidExpirationTime("99999999999999999999d") shouldBe false
            val config = ComgateConfig(TestAppConfig(mapOf(ComgateConfig.EXPIRATION_TIME_KEY to "1w")), "1", "s")
            config.expirationTime() shouldBe null
        }
    })
