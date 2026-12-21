package org.xbery.artbeams.simpleshop.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.simpleshop.config.SimpleShopConfig

class SimpleShopPaymentMethodResolverTest :
    StringSpec({
        fun resolver(bankTransferIds: Set<String> = setOf("7", "8"), gatewayIds: Set<String> = setOf("9")): SimpleShopPaymentMethodResolver {
            val config = mockk<SimpleShopConfig>()
            every { config.getBankTransferPaymentMethodIds() } returns bankTransferIds
            every { config.getGatewayPaymentMethodIds() } returns gatewayIds
            return SimpleShopPaymentMethodResolver(config)
        }

        "resolves configured bank transfer and gateway payment method IDs" {
            resolver().resolveOrderedPaymentMethod("8") shouldBe PaymentMethod.BANK_TRANSFER
            resolver().resolveOrderedPaymentMethod(" 9 ") shouldBe PaymentMethod.PAYMENT_GATEWAY
        }

        "unknown, missing or empty payment method ID is never guessed" {
            resolver().resolveOrderedPaymentMethod("42") shouldBe PaymentMethod.SIMPLESHOP
            resolver().resolveOrderedPaymentMethod(null) shouldBe PaymentMethod.SIMPLESHOP
            resolver().resolveOrderedPaymentMethod("  ") shouldBe PaymentMethod.SIMPLESHOP
            // Unfilled SimpleShop variable must not match anything
            resolver().resolveOrderedPaymentMethod("{id_payment_method}") shouldBe PaymentMethod.SIMPLESHOP
            resolver(emptySet(), emptySet()).resolveOrderedPaymentMethod("9") shouldBe PaymentMethod.SIMPLESHOP
        }

        "payment method ID configured as both bank transfer and gateway is a config error" {
            resolver(setOf("9"), setOf("9")).resolveOrderedPaymentMethod("9") shouldBe PaymentMethod.SIMPLESHOP
        }

        "payment callback uses method from callback, or keeps specific method recorded at order time" {
            resolver().resolvePaidPaymentMethod("9", PaymentMethod.BANK_TRANSFER) shouldBe PaymentMethod.PAYMENT_GATEWAY
            resolver().resolvePaidPaymentMethod(null, PaymentMethod.PAYMENT_GATEWAY) shouldBe PaymentMethod.PAYMENT_GATEWAY
            resolver().resolvePaidPaymentMethod("42", PaymentMethod.BANK_TRANSFER) shouldBe PaymentMethod.BANK_TRANSFER
            resolver().resolvePaidPaymentMethod(null, PaymentMethod.SIMPLESHOP) shouldBe PaymentMethod.SIMPLESHOP
            resolver().resolvePaidPaymentMethod(null, null) shouldBe PaymentMethod.SIMPLESHOP
            resolver().resolvePaidPaymentMethod(null, PaymentMethod.ADMIN_MANUAL) shouldBe PaymentMethod.SIMPLESHOP
        }
    })
