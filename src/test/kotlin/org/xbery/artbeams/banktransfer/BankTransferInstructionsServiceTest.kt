package org.xbery.artbeams.banktransfer

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import org.xbery.artbeams.banktransfer.domain.BankTransferInstructionsResult
import org.xbery.artbeams.banktransfer.service.BankTransferInstructionsService
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderItem
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.prices.domain.Price
import java.math.BigDecimal
import java.time.Instant

class BankTransferInstructionsServiceTest :
    StringSpec({
        val now = Instant.parse("2026-12-01T10:00:00Z")

        fun attrs(id: String) = AssetAttributes(id, now, "user-1", now, "user-1")

        fun item(price: String, quantity: Int = 1, currency: String = "CZK") =
            OrderItem(attrs("item-$price"), "order-1", "product-1", quantity, Price(BigDecimal(price), currency), null)

        fun order(
            vararg items: OrderItem,
            orderNumber: String = "2512010001",
            state: OrderState = OrderState.CONFIRMED,
            paymentMethod: PaymentMethod? = PaymentMethod.BANK_TRANSFER
        ) = Order(attrs("order-1"), orderNumber, state, items.toList(), paymentMethod = paymentMethod)

        fun service(accountNumber: String? = "19-2000145399", bankCode: String? = "0800"): BankTransferInstructionsService {
            val appConfig = mockk<AppConfig>()
            every { appConfig.findConfig(BankTransferInstructionsService.ACCOUNT_NUMBER_KEY) } returns accountNumber
            every { appConfig.findConfig(BankTransferInstructionsService.BANK_CODE_KEY) } returns bankCode
            return BankTransferInstructionsService(appConfig)
        }

        "builds QR Platba payload from order total" {
            val result = service().prepareInstructions(order(item("490"), item("100.5", 2)), "Objednávka 2512010001 - Kniha*")

            val instructions = result.shouldBeInstanceOf<BankTransferInstructionsResult.Available>().instructions
            instructions.spdPayload shouldBe
                "SPD*1.0*ACC:CZ6508000000192000145399*AM:691.00*CC:CZK*X-VS:2512010001*MSG:Objednavka 2512010001 - Kniha"
        }

        "does not show QR for order number that is not a valid variable symbol" {
            service()
                .prepareInstructions(order(item("490"), orderNumber = "25120100011"), "msg")
                .shouldBeInstanceOf<BankTransferInstructionsResult.Unavailable>()
            service()
                .prepareInstructions(order(item("490"), orderNumber = "INV-2025-1"), "msg")
                .shouldBeInstanceOf<BankTransferInstructionsResult.Unavailable>()
        }

        "does not show QR when bank account config is missing or a placeholder" {
            service(accountNumber = null).prepareInstructions(order(item("490")), "msg") shouldBe
                BankTransferInstructionsResult.Unavailable(BankTransferInstructionsService.MSG_PAYMENT_DATA_MISSING)
            service(accountNumber = "FILL IN YOUR ACCOUNT NUMBER").prepareInstructions(order(item("490")), "msg") shouldBe
                BankTransferInstructionsResult.Unavailable(BankTransferInstructionsService.MSG_PAYMENT_DATA_MISSING)
            service(bankCode = "").prepareInstructions(order(item("490")), "msg") shouldBe
                BankTransferInstructionsResult.Unavailable(BankTransferInstructionsService.MSG_PAYMENT_DATA_MISSING)
        }

        "does not show QR for order without items, with zero price or mixed currencies" {
            service().prepareInstructions(order(), "msg").shouldBeInstanceOf<BankTransferInstructionsResult.Unavailable>()
            service().prepareInstructions(order(item("0")), "msg").shouldBeInstanceOf<BankTransferInstructionsResult.Unavailable>()
            service()
                .prepareInstructions(order(item("10"), item("10", currency = "EUR")), "msg")
                .shouldBeInstanceOf<BankTransferInstructionsResult.Unavailable>()
        }

        "does not show QR for paid or cancelled order" {
            service().prepareInstructions(order(item("490"), state = OrderState.SHIPPED), "msg") shouldBe
                BankTransferInstructionsResult.Unavailable(BankTransferInstructionsService.MSG_ALREADY_PAID)
            service().prepareInstructions(order(item("490"), state = OrderState.CANCELLED), "msg") shouldBe
                BankTransferInstructionsResult.Unavailable(BankTransferInstructionsService.MSG_NOT_PAYABLE)
        }

        "does not show QR for unpaid order paid online through payment gateway" {
            service().prepareInstructions(order(item("490"), paymentMethod = PaymentMethod.PAYMENT_GATEWAY), "msg") shouldBe
                BankTransferInstructionsResult.Unavailable(BankTransferInstructionsService.MSG_GATEWAY_PAYMENT_PENDING)
        }

        "does not show QR for unpaid order with unknown payment method" {
            service().prepareInstructions(order(item("490"), paymentMethod = PaymentMethod.SIMPLESHOP), "msg") shouldBe
                BankTransferInstructionsResult.Unavailable(BankTransferInstructionsService.MSG_PAYMENT_METHOD_UNKNOWN)
            service().prepareInstructions(order(item("490"), paymentMethod = null), "msg") shouldBe
                BankTransferInstructionsResult.Unavailable(BankTransferInstructionsService.MSG_PAYMENT_METHOD_UNKNOWN)
        }

        "shows already paid message for paid gateway order" {
            service().prepareInstructions(
                order(item("490"), state = OrderState.PAID, paymentMethod = PaymentMethod.PAYMENT_GATEWAY),
                "msg"
            ) shouldBe BankTransferInstructionsResult.Unavailable(BankTransferInstructionsService.MSG_ALREADY_PAID)
        }
    })
