package org.xbery.artbeams.testimonials.admin

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.ui.freemarker.FreeMarkerTemplateUtils
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.freemarker.FreeMarkerTestConfiguration
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.repository.ProductRepository
import org.xbery.artbeams.testimonials.domain.EditedTestimonial
import org.xbery.artbeams.testimonials.domain.Testimonial
import org.xbery.artbeams.testimonials.repository.TestimonialRepository
import org.xbery.artbeams.testimonials.service.TestimonialService
import java.time.Instant

/**
 * @author Radek Beran
 */
class TestimonialAdminControllerTest :
    StringSpec({
        val context = AnnotationConfigApplicationContext(FreeMarkerTestConfiguration::class.java)
        val freeMarker = context.getBean(freemarker.template.Configuration::class.java).apply { outputEncoding = "UTF-8" }
        afterSpec { context.close() }

        val product = Product.Empty.copy(common = AssetAttributes("p1", Instant.EPOCH, "u", Instant.EPOCH, "u"), title = "Book <1>")
        val products = mockk<ProductRepository> { every { requireById("p1") } returns product }
        val repository = mockk<TestimonialRepository>()
        val controller = TestimonialAdminController(TestimonialService(repository), products, mockk<ControllerComponents>(relaxed = true))

        fun testimonial(id: String, published: Boolean, sortOrder: Int, text: String = "Text") = Testimonial(
            product.common.copy(id = id),
            "p1",
            "Jana <b>",
            text,
            "/media/jana.jpg",
            published,
            sortOrder
        )

        fun render(result: Any): String {
            val page = result as ModelAndView
            val model = page.model + mapOf(
                "_csrf" to mapOf("parameterName" to "_csrf", "token" to "csrf-token"),
                "_cspNonce" to "n",
                "_url" to "/",
                "xlat" to FreeMarkerTestConfiguration.defaultLocalisations()
            )
            return FreeMarkerTemplateUtils.processTemplateIntoString(freeMarker.getTemplate("${page.viewName}.ftl"), model)
        }

        fun saveRequest(vararg values: Pair<String, String>) = MockHttpServletRequest("POST", "/admin/products/p1/testimonials/save").apply {
            (mapOf("id" to "0", "authorName" to "Jana", "text" to "Text", "photo" to "", "sortOrder" to "3") + values).forEach { (name, value) ->
                addParameter("testimonial-$name", value)
            }
            addParameter("testimonial-published", "false", "true")
        }

        "list shows escaped values, the state and actions with CSRF tokens" {
            every { repository.findByProduct("p1") } returns listOf(testimonial("t1", true, 1, "<script>"), testimonial("t2", false, 1000))

            val html = render(controller.list(MockHttpServletRequest(), "p1"))

            html shouldContain "Testimonials: Book &lt;1&gt;"
            html shouldContain "Jana &lt;b&gt;"
            html shouldContain "&lt;script&gt;"
            html shouldContain "action=\"/admin/products/p1/testimonials/t1/published?value=false\""
            html shouldContain "action=\"/admin/products/p1/testimonials/t2/published?value=true\""
            Regex("/t[12]/(published|delete)[^>]*>\\s*<input type=\"hidden\" name=\"_csrf\" value=\"csrf-token\"").findAll(html).count() shouldBe 4
        }

        "new testimonial goes to the end" {
            every { repository.findByProduct("p1") } returns listOf(testimonial("t1", true, 1), testimonial("t2", false, 1233))

            render(controller.editForm(MockHttpServletRequest(), "p1", "0")) shouldContain "name=\"testimonial-sortOrder\" value=\"1234\""
        }

        "form keeps the text and is saved" {
            val saved = mutableListOf<Testimonial>()
            every { repository.create(capture(saved)) } answers { firstArg() }
            val text = "První.\r\n\r\n\"Druhý\" <b>"

            controller.save(saveRequest("text" to text), "p1") shouldBe "redirect:/admin/products/p1/testimonials"

            saved.single().toEdited().copy(id = null) shouldBe EditedTestimonial(null, "Jana", text, null, true, "3")
            every { repository.findById("t1") } returns testimonial("t1", true, 1, "\nPrvní </textarea>")
            render(controller.editForm(MockHttpServletRequest(), "p1", "t1")) shouldContain "\nPrvní &lt;/textarea&gt;</textarea>"
        }

        "wrong values are shown again with the reason and are not saved" {
            val html = render(controller.save(saveRequest("authorName" to "", "photo" to "https://example.com/x.jpg", "text" to "Long text"), "p1"))
            html shouldContain "Write the name of the author."
            html shouldContain "The photo must be"
            html shouldContain "Long text</textarea>"
            html shouldNotContain "whole number"

            val wrongNumber = render(controller.save(saveRequest("sortOrder" to "x", "text" to "Long text"), "p1"))
            wrongNumber shouldContain "Order must be a whole number."
            wrongNumber shouldContain "Long text</textarea>"
            verify(exactly = 1) { repository.create(any()) }
        }

        "testimonial of another product is not found" {
            every { repository.findById("t9") } returns testimonial("t9", true, 1).copy(productId = "p2")

            listOf(
                controller.editForm(MockHttpServletRequest(), "p1", "t9"),
                controller.setPublished(MockHttpServletRequest(), "p1", "t9", false),
                controller.delete(MockHttpServletRequest(), "p1", "t9")
            ).map { (it as ModelAndView).status?.value() } shouldContainExactly listOf(404, 404, 404)
        }
    })
