package org.xbery.artbeams.userproducts.controller

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.userproducts.service.UserProductService
import java.time.Instant

class UserProductControllerTest :
    StringSpec({
        "does not allow downloading a refunded order even when the product is now free" {
            UserProductController.isEligibleForDownload(
                order(OrderState.REFUNDED),
                isFreeProduct = true
            ) shouldBe false
        }

        "allows a free product from an existing non-refunded order" {
            UserProductController.isEligibleForDownload(
                order(OrderState.CONFIRMED),
                isFreeProduct = true
            ) shouldBe true
        }

        "returns 404 page when the user does not own a product with given slug" {
            val userProductService = mockk<UserProductService> { every { findUserProductBySlug(any(), any()) } returns null }
            val components = mockk<ControllerComponents>(relaxed = true) { every { getLoggedUser(any()) } returns null }
            val controller = UserProductController(
                userProductService,
                mockk(),
                mockk(),
                mockk(),
                mockk(),
                mockk(),
                mockk(),
                mockk(),
                mockk(),
                mockk(),
                mockk(),
                components
            )

            val result = controller.userProductDetail("unknown", MockHttpServletRequest()) as ModelAndView

            result.viewName shouldBe "error404"
            result.status shouldBe HttpStatus.NOT_FOUND
        }
    }) {
    companion object {
        private fun order(state: OrderState) = Order(
            common = AssetAttributes("order-1", Instant.EPOCH, "user-1", Instant.EPOCH, "user-1"),
            orderNumber = "2026001",
            state = state,
            items = emptyList()
        )
    }
}
