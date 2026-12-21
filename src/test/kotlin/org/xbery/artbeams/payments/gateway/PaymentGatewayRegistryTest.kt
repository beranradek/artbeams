package org.xbery.artbeams.payments.gateway

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.xbery.artbeams.config.repository.TestAppConfig
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.payments.config.PaymentsConfig
import org.xbery.artbeams.payments.domain.PaymentProvider

class PaymentGatewayRegistryTest :
    FunSpec({
        fun gateway(provider: PaymentProvider, enabled: Boolean, vararg methods: PaymentMethod): PaymentGateway {
            val gateway = mockk<PaymentGateway>()
            every { gateway.provider } returns provider
            every { gateway.isEnabled() } returns enabled
            every { gateway.supportedMethods() } returns methods.toList()
            return gateway
        }

        fun config(vararg entries: Pair<String, String>) = PaymentsConfig(TestAppConfig(mapOf(*entries)))

        test("offers methods of enabled gateways in configured order and SimpleShop last") {
            val comgate = gateway(PaymentProvider.COMGATE, true, PaymentMethod.ONLINE_BANK, PaymentMethod.ONLINE_CARD)
            val registry = PaymentGatewayRegistry(listOf(comgate), config())

            registry.checkoutOptions() shouldBe listOf(
                CheckoutOption(PaymentMethod.ONLINE_BANK, PaymentProvider.COMGATE),
                CheckoutOption(PaymentMethod.ONLINE_CARD, PaymentProvider.COMGATE),
                CheckoutOption(PaymentMethod.SIMPLESHOP, null)
            )
            registry.anyGatewayEnabled() shouldBe true
        }

        test("disabled gateway and disabled SimpleShop offer nothing") {
            val comgate = gateway(PaymentProvider.COMGATE, false, PaymentMethod.ONLINE_CARD)
            val registry = PaymentGatewayRegistry(listOf(comgate), config(PaymentsConfig.SIMPLESHOP_ENABLED_KEY to "false"))

            registry.checkoutOptions() shouldBe emptyList()
            registry.anyGatewayEnabled() shouldBe false
            registry.findOnlineOption(PaymentMethod.ONLINE_CARD) shouldBe null
            shouldThrow<PaymentGatewayException> { registry.require(PaymentProvider.COMGATE) }
        }

        test("provider priority decides a method offered by two gateways") {
            val comgate = gateway(PaymentProvider.COMGATE, true, PaymentMethod.ONLINE_CARD)
            val stripe = gateway(PaymentProvider.STRIPE, true, PaymentMethod.ONLINE_CARD, PaymentMethod.APPLE_PAY)
            val registry = PaymentGatewayRegistry(
                listOf(comgate, stripe),
                config(PaymentsConfig.METHOD_PROVIDERS_KEY to "STRIPE,COMGATE", PaymentsConfig.SIMPLESHOP_ENABLED_KEY to "false")
            )

            registry.checkoutOptions() shouldBe listOf(
                CheckoutOption(PaymentMethod.ONLINE_CARD, PaymentProvider.STRIPE),
                CheckoutOption(PaymentMethod.APPLE_PAY, PaymentProvider.STRIPE)
            )
        }

        test("missing provider cannot be required") {
            val registry = PaymentGatewayRegistry(emptyList(), config())
            shouldThrow<PaymentGatewayException> { registry.require(PaymentProvider.STRIPE) }
            registry.findOnlineOption(PaymentMethod.SIMPLESHOP) shouldBe null
        }
    })
