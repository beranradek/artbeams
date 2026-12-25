package org.xbery.artbeams.common.controller

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.xbery.artbeams.categories.domain.Category
import org.xbery.artbeams.categories.service.CategoryService

/**
 * @author Radek Beran
 */
class ControllerComponentsTest :
    StringSpec({
        val categoryService = mockk<CategoryService>()
        val components = ControllerComponents(mockk(), mockk(), mockk(), mockk(), mockk(), categoryService)

        "footer contains the first five categories" {
            val categories = (1..6).map { Category.Empty.copy(slug = "category$it") }
            every { categoryService.findCategories() } returns categories

            components.findFooterCategories() shouldBe categories.take(5)
        }
    })
