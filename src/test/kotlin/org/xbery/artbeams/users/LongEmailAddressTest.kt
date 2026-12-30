package org.xbery.artbeams.users

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.formio.servlet.ServletRequestParams
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.form.validation.ChainedEmailValidator
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.consents.domain.ConsentType
import org.xbery.artbeams.consents.repository.ConsentRepository
import org.xbery.artbeams.consents.repository.mapper.ConsentMapper
import org.xbery.artbeams.consents.repository.mapper.ConsentUnmapper
import org.xbery.artbeams.consents.service.ConsentService
import org.xbery.artbeams.mailing.api.MailingApi
import org.xbery.artbeams.news.controller.NewsSubscriptionController
import org.xbery.artbeams.news.service.NewsSubscriptionService
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.orders.repository.OrderItemRepository
import org.xbery.artbeams.orders.repository.OrderRepository
import org.xbery.artbeams.orders.repository.mapper.OrderItemMapper
import org.xbery.artbeams.orders.repository.mapper.OrderItemUnmapper
import org.xbery.artbeams.orders.repository.mapper.OrderMapper
import org.xbery.artbeams.orders.repository.mapper.OrderUnmapper
import org.xbery.artbeams.orders.service.OrderServiceImpl
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.users.admin.UserForm
import org.xbery.artbeams.users.repository.RoleRepository
import org.xbery.artbeams.users.repository.UserRepository
import org.xbery.artbeams.users.repository.mapper.RoleMapper
import org.xbery.artbeams.users.repository.mapper.RoleUnmapper
import org.xbery.artbeams.users.repository.mapper.UserMapper
import org.xbery.artbeams.users.repository.mapper.UserUnmapper
import org.xbery.artbeams.users.service.UserServiceImpl
import org.xbery.artbeams.users.service.UserSubscriptionServiceImpl
import org.xbery.artbeams.web.FreeProductController
import org.xbery.artbeams.web.PaidProductController
import java.math.BigDecimal

/**
 * New customers with long e-mail addresses, real controllers and services against a throwaway PostgreSQL in Docker.
 * @author Radek Beran
 */
@EnabledIf(DockerCondition::class)
class LongEmailAddressTest :
    StringSpec({
        val db = autoClose(TestDatabase())
        listOf(0, 490).forEach {
            db.dsl.execute(
                "INSERT INTO products (id, created, created_by, modified, modified_by, slug, title, price_regular) " +
                    "VALUES ('p$it', now(), 'u1', now(), 'u1', 'kniha$it', 'Kniha', $it)"
            )
        }
        val roles = RoleRepository(db.dsl, RoleMapper(), RoleUnmapper())
        val users = UserRepository(db.dsl, UserMapper(), UserUnmapper(), roles)
        val consents = ConsentService(ConsentRepository(db.dsl, ConsentMapper(), ConsentUnmapper()))
        val userService = UserServiceImpl(users, roles, consents, mockk(), mockk(), mockk(), db.transactions)
        val orders = OrderRepository(db.dsl, OrderMapper(), OrderUnmapper())
        val orderService = OrderServiceImpl(
            orders,
            OrderItemRepository(db.dsl, OrderItemMapper(), OrderItemUnmapper()),
            mockk { every { generateOrderNumber() } answers { "F" + System.nanoTime() } },
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(),
            db.transactions
        )
        val subscriptions = UserSubscriptionServiceImpl(userService, orderService, mockk(relaxed = true))

        fun product(price: Int) = Product.Empty.copy(
            common = AssetAttributes.EMPTY.copy(id = "p$price"),
            slug = "kniha",
            priceRegular = Price(BigDecimal(price), "CZK"),
            mailingGroupId = "1"
        )

        fun productService(product: Product) = mockk<ProductService> { every { requireBySlug("kniha") } returns product }

        fun verifyCustomer(email: String, productId: String) {
            val user = userService.findByLogin(email)
            user shouldNotBe null
            orderService.findOrderItemsOfUserAndProduct(user!!.id, productId).size shouldBe 1
            consents.hasValidConsent(email, ConsentType.NEWS) shouldBe true
        }

        fun openFreeProductLink(email: String, mailingApi: MailingApi): Any {
            val controller = FreeProductController(
                mockk(relaxed = true),
                productService(product(0)),
                mockk(),
                subscriptions,
                userService,
                consents,
                orderService,
                mockk(relaxed = true),
                mockk(relaxed = true),
                mockk(),
                mockk(),
                mailingApi,
                mockk(),
                mockk()
            )
            return controller.confirmSubscriptionAndSendProduct(MockHttpServletRequest().apply { addParameter("email", email) }, "kniha")
        }

        fun sendPaidOrder(email: String): HttpStatusCode {
            val controller = PaidProductController(
                mockk(relaxed = true),
                productService(product(490)),
                mockk(),
                subscriptions,
                userService,
                orderService,
                mockk(relaxed = true),
                mockk(relaxed = true),
                mockk(relaxed = true) {
                    every { resolveOrderedPaymentMethod(any()) } returns
                        PaymentMethod.SIMPLESHOP
                },
                mockk(relaxed = true),
                mockk()
            )
            return controller.createOrder(MockHttpServletRequest(), "kniha", email, "251201${email.length}", "secret", null).statusCode
        }

        listOf(32, 33, 100, 254).forEach { length ->
            "new customer with $length characters gets the free e-book" {
                val email = emailOf("free", length)
                val mailingApi = mockk<MailingApi>(relaxed = true)

                openFreeProductLink(email, mailingApi) shouldBe "redirect:/produkt/kniha/odeslano"
                verifyCustomer(email, "p0")
                verify(exactly = 1) { mailingApi.resubscribeToGroup(email, "", "1", any()) }
            }

            "new customer with $length characters makes a paid order" {
                val email = emailOf("paid", length)

                sendPaidOrder(email) shouldBe HttpStatus.OK
                verifyCustomer(email, "p490")
            }
        }

        "longer address than the maximum is refused as a wrong input" {
            val email = emailOf("over", 255)
            val mailingApi = mockk<MailingApi>()

            (openFreeProductLink(email, mailingApi) as ModelAndView).status shouldBe HttpStatus.BAD_REQUEST
            sendPaidOrder(email) shouldBe HttpStatus.BAD_REQUEST
            userService.findByLogin(email) shouldBe null
            ChainedEmailValidator.isValidEmail(email) shouldBe false
            ChainedEmailValidator.isValidEmail(emailOf("over", 254)) shouldBe true
        }

        "login in the administration has the same limit, but does not have to be an address" {
            fun isValid(login: String) = UserForm.definition
                .bind(
                    ServletRequestParams(
                        MockHttpServletRequest().apply {
                            listOf("id", "password", "password2", "firstName", "lastName", "roleIds").forEach { addParameter("user-$it", "") }
                            addParameter("user-login", login)
                        }
                    )
                ).isValid

            isValid("admin") shouldBe true
            isValid(emailOf("user", 254)) shouldBe true
            isValid(emailOf("user", 255)) shouldBe false
        }

        "link of the newsletter with a wrong address changes nothing" {
            val newsletter = mockk<NewsSubscriptionService> { every { confirmSubscription(any(), any()) } returns true }
            val controller = NewsSubscriptionController(mockk(relaxed = true), newsletter, mockk(), mockk())

            fun open(email: String) = controller.confirmSubscription(MockHttpServletRequest().apply { addParameter("email", email) })

            listOf(emailOf("news", 255), "nonsense").forEach { (open(it) as ModelAndView).status shouldBe HttpStatus.BAD_REQUEST }
            verify(exactly = 0) { newsletter.confirmSubscription(any(), any()) }
            open(emailOf("news", 254)) shouldBe "redirect:/news/confirmed"
        }

        "all columns for addresses and logins have the same length" {
            val lengths = db.dsl
                .fetch(
                    "SELECT table_name || '.' || column_name, character_maximum_length FROM information_schema.columns " +
                        "WHERE table_schema = 'public' AND (column_name IN ('email', 'login') OR (table_name = 'auth_code' AND column_name = 'user_id'))"
                ).associate { it.get(0, String::class.java) to it.get(1, Int::class.java) }

            lengths shouldBe
                listOf("users.login", "users.email", "comments.email", "news_subscription.email", "consents.login", "auth_code.user_id")
                    .associateWith { ChainedEmailValidator.MAX_LENGTH }
        }
    }) {
    companion object {
        /** Valid address of the given length: up to 64 characters before @, parts of the domain up to 63. */
        fun emailOf(prefix: String, length: Int): String {
            val local = prefix.padEnd(minOf(64, length - 12), 'a')
            var domain = "example.com"
            while (local.length + 1 + domain.length < length) {
                val missing = length - local.length - 1 - domain.length
                domain = "b".repeat(minOf(63, missing - 1).let { if (missing - 1 - it == 1) it - 1 else it }) + "." + domain
            }
            return "$local@$domain"
        }
    }
}
