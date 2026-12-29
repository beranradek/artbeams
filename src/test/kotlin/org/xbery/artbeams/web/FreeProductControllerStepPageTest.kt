package org.xbery.artbeams.web

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.common.access.service.UserAccessService
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.faq.domain.FaqEntityType
import org.xbery.artbeams.faq.domain.FaqEntry
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductPageService
import org.xbery.artbeams.products.service.ProductService

/**
 * Tests of pages with steps after a request for a free product.
 * @author Radek Beran
 */
class FreeProductControllerStepPageTest :
    StringSpec({
        "each step shows its own article and with FAQs and is not recorded as an access" {
            val userAccess = mockk<UserAccessService>(relaxed = true)
            val components = mockk<ControllerComponents>(relaxed = true) { every { userAccessService } returns userAccess }
            val controller = controller(components) { Article.Empty.copy(slug = it) }

            mapOf(
                "kniha-potvrzeni" to controller.showSubscriptionInfo(MockHttpServletRequest(), "kniha"),
                "kniha-odeslano" to controller.confirmSubscriptionAndSendProduct(MockHttpServletRequest(), "kniha")
            ).forEach { (articleSlug, page) ->
                val view = page.shouldBeInstanceOf<ModelAndView>()
                view.viewName shouldBe "productArticle"
                view.model["article"].shouldBeInstanceOf<Article>().slug shouldBe articleSlug
                view.model.containsKey("subscriptionFormMapping") shouldBe true
                view.model["faqs"] shouldBe listOf(FAQ)
            }
            verify(exactly = 0) { userAccess.saveUserAccess(any(), any()) }
        }

        "step without an article is not found" {
            val page = controller(mockk(relaxed = true)) { null }.showSubscriptionInfo(MockHttpServletRequest(), "kniha")

            page.shouldBeInstanceOf<ModelAndView>().viewName shouldBe "error404"
        }
    }) {
    companion object {
        private val FAQ = FaqEntry(AssetAttributes.EMPTY, FaqEntityType.PRODUCT, "kniha", "Otázka", "Odpověď")

        private fun controller(components: ControllerComponents, findArticle: (String) -> Article?) = FreeProductController(
            controllerComponents = components,
            productService = mockk<ProductService> { every { requireBySlug("kniha") } returns Product.Empty.copy(slug = "kniha") },
            productPageService = ProductPageService(
                mockk<ArticleService> { every { findBySlugPublic(any()) } answers { findArticle(firstArg()) } },
                mockk { every { findByEntity(any(), any()) } returns listOf(FAQ) },
                mockk { every { getEntries() } returns emptyMap() }
            ),
            userSubscriptionService = mockk(),
            userService = mockk(),
            consentService = mockk(),
            orderService = mockk(),
            productDownloadService = mockk(),
            userProductService = mockk(),
            mediaRepository = mockk(),
            mailSender = mockk(),
            mailingApi = mockk(),
            recaptchaService = mockk(),
            systemEventLogService = mockk()
        )
    }
}
