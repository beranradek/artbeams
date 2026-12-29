package org.xbery.artbeams.web

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.banktransfer.domain.BankTransferInstructions
import org.xbery.artbeams.banktransfer.service.BankTransferInstructionsService
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.assets.domain.Validity
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderItem
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductPageService
import org.xbery.artbeams.products.service.ProductService
import java.math.BigDecimal
import java.time.Instant
import jakarta.servlet.http.HttpServletRequest

class PaidProductControllerThankYouPageTest :
    StringSpec({
        val now = Instant.parse("2026-12-01T10:00:00Z")

        fun attrs(id: String) = AssetAttributes(id, now, "user-1", now, "user-1")

        val product = Product(
            attrs("product-1"),
            "kniha",
            "Kniha",
            null,
            null,
            null,
            null,
            null,
            null,
            Price(BigDecimal("490"), "CZK"),
            Price(BigDecimal("390"), "CZK"),
            null
        )
        val article = Article(
            attrs("article-1"),
            Validity.Empty,
            null,
            "kniha-podekovani",
            "Děkujeme",
            null,
            "p",
            "",
            "",
            "",
            true,
            false,
            "md",
            null,
            null
        )
        val order = Order(
            common = attrs("order-1"),
            orderNumber = "2512010001",
            state = OrderState.CONFIRMED,
            paymentMethod = PaymentMethod.BANK_TRANSFER,
            // Order price differs from current product price - the order price must be used
            items = listOf(OrderItem(attrs("item-1"), "order-1", "product-1", 1, Price(BigDecimal("450"), "CZK"), null))
        )

        class Fixture(
            bankConfig: Map<String, String?> = mapOf(
                BankTransferInstructionsService.ACCOUNT_NUMBER_KEY to "19-2000145399",
                BankTransferInstructionsService.BANK_CODE_KEY to "0800"
            )
        ) {
            val orderService = mockk<OrderService>(relaxed = true)
            val appConfig = mockk<AppConfig>()
            val request = mockk<HttpServletRequest>(relaxed = true)
            val controller: PaidProductController

            init {
                val productService = mockk<ProductService>()
                val articleService = mockk<ArticleService>()
                every { productService.findBySlug("kniha") } returns product
                every { articleService.findBySlugPublic("kniha-podekovani") } returns article
                every { appConfig.findConfig(any()) } answers { bankConfig[firstArg()] }
                controller = PaidProductController(
                    mockk(relaxed = true),
                    productService,
                    ProductPageService(articleService, mockk(), mockk { every { getEntries() } returns emptyMap() }),
                    mockk(relaxed = true),
                    mockk(relaxed = true),
                    orderService,
                    mockk(relaxed = true),
                    mockk(relaxed = true),
                    mockk(relaxed = true),
                    mockk(relaxed = true),
                    BankTransferInstructionsService(appConfig)
                )
            }
        }

        fun render(f: Fixture, orderNumber: String?): Map<String, Any?> {
            val mav = f.controller.showProductThankYouPage(f.request, "kniha", orderNumber) as ModelAndView
            mav.viewName shouldBe "products/productOrderConfirmed"
            return mav.model
        }

        "shows QR payment with real order number and order price" {
            val f = Fixture()
            every { f.orderService.findByOrderNumber("2512010001") } returns order

            val model = render(f, "2512010001")

            val instructions = model["bankTransfer"] as BankTransferInstructions
            instructions.variableSymbol shouldBe "2512010001"
            instructions.amount.price shouldBe BigDecimal("450.00")
            instructions.spdPayload shouldContain "ACC:CZ6508000000192000145399"
            instructions.spdPayload shouldContain "AM:450.00"
            instructions.spdPayload shouldContain "X-VS:2512010001"
            model["paymentInfoMessage"].shouldBeNull()
        }

        "shows message instead of QR when order number is missing and user is not logged in" {
            val f = Fixture()

            val model = render(f, null)

            model["bankTransfer"].shouldBeNull()
            model["paymentInfoMessage"] shouldBe BankTransferInstructionsService.MSG_ORDER_NOT_FOUND
        }

        "shows message instead of QR when order does not exist" {
            val f = Fixture()
            every { f.orderService.findByOrderNumber("2512019999") } returns null

            val model = render(f, "2512019999")

            model["bankTransfer"].shouldBeNull()
            model["paymentInfoMessage"] shouldBe BankTransferInstructionsService.MSG_ORDER_NOT_FOUND
        }

        "shows message instead of QR when order is of another product" {
            val f = Fixture()
            every { f.orderService.findByOrderNumber("2512010001") } returns
                order.copy(items = listOf(order.items.single().copy(productId = "product-2")))

            val model = render(f, "2512010001")

            model["bankTransfer"].shouldBeNull()
            model["paymentInfoMessage"].shouldNotBeNull()
        }

        "shows message instead of QR when bank account is not configured" {
            val f = Fixture(emptyMap())
            every { f.orderService.findByOrderNumber("2512010001") } returns order

            val model = render(f, "2512010001")

            model["bankTransfer"].shouldBeNull()
            model["paymentInfoMessage"] shouldBe BankTransferInstructionsService.MSG_PAYMENT_DATA_MISSING
        }

        "shows already paid message instead of QR for paid order" {
            val f = Fixture()
            every { f.orderService.findByOrderNumber("2512010001") } returns order.copy(state = OrderState.PAID)

            val model = render(f, "2512010001")

            model["bankTransfer"].shouldBeNull()
            model["paymentInfoMessage"] shouldBe BankTransferInstructionsService.MSG_ALREADY_PAID
        }

        "shows no QR to a customer who paid by card before the payment callback arrived" {
            val f = Fixture()
            every { f.orderService.findByOrderNumber("2512010001") } returns
                order.copy(paymentMethod = PaymentMethod.PAYMENT_GATEWAY)

            val model = render(f, "2512010001")

            model["bankTransfer"].shouldBeNull()
            model["paymentInfoMessage"] shouldBe BankTransferInstructionsService.MSG_GATEWAY_PAYMENT_PENDING
        }

        "shows no QR for order with unknown SimpleShop payment method" {
            val f = Fixture()
            every { f.orderService.findByOrderNumber("2512010001") } returns order.copy(paymentMethod = PaymentMethod.SIMPLESHOP)

            val model = render(f, "2512010001")

            model["bankTransfer"].shouldBeNull()
            model["paymentInfoMessage"] shouldBe BankTransferInstructionsService.MSG_PAYMENT_METHOD_UNKNOWN
        }
    })
