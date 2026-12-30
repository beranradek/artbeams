package org.xbery.artbeams.testimonials.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.every
import io.mockk.mockk
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.common.error.NotFoundException
import org.xbery.artbeams.testimonials.domain.EditedTestimonial
import org.xbery.artbeams.testimonials.domain.Testimonial
import org.xbery.artbeams.testimonials.repository.TestimonialRepository

/**
 * Service with testimonials stored in memory.
 * @author Radek Beran
 */
class TestimonialServiceTest :
    StringSpec({
        val stored = linkedMapOf<String, Testimonial>()
        val repository = mockk<TestimonialRepository> {
            every { findById(any()) } answers { stored[firstArg()] }
            every { findByProduct(any()) } answers { stored.values.filter { it.productId == firstArg() } }
            every { create(any()) } answers { firstArg<Testimonial>().also { stored[it.id] = it } }
            every { update(any()) } answers { firstArg<Testimonial>().also { stored[it.id] = it } }
            every { deleteById(any()) } answers { stored.remove(firstArg()) != null }
        }
        val service = TestimonialService(repository)
        val ctx = mockk<OperationCtx> { every { loggedUser } returns null }

        fun edited(name: String?, sortOrder: Int? = 1, text: String? = "Text", photo: String? = null, id: String? = "0", published: Boolean = true) =
            EditedTestimonial(id, name, text, photo, published, sortOrder?.toString())

        "words, quotes and lines of the text stay, spaces around and empty values are removed" {
            val text = "Řekla: \"Výborné\" <b> & 'dobré'...\n\nDruhý  odstavec ${'$'}{x} {{price}}"

            val saved = service.save("p3", edited(" Jana Nová ", null, " $text\n", " "), ctx)

            service.requireTestimonial("p3", saved.id).let {
                it.authorName shouldBe "Jana Nová"
                it.text shouldBe text
                it.photo shouldBe null
                it.sortOrder shouldBe 0
            }
        }

        "change keeps the ID and the time of creation, hiding keeps the rest" {
            val saved = service.save("p4", edited("Jana", photo = "/media/jana.jpg"), ctx)
            val created = service.requireTestimonial("p4", saved.id)

            service.save("p4", saved.toEdited().copy(authorName = "Jana N."), ctx)
            service.setPublished("p4", saved.id, false, ctx)

            val changed = service.findAll("p4").single()
            changed shouldBe created.copy(common = changed.common, authorName = "Jana N.", published = false)
            changed.common.created shouldBe created.common.created
            changed.common.modified shouldNotBe created.common.modified
            service.delete("p4", saved.id) shouldBe true
            service.findAll("p4").shouldBeEmpty()
        }

        "testimonial of another product cannot be changed" {
            val saved = service.save("p5", edited("Jana"), ctx)

            shouldThrow<NotFoundException> { service.save("p6", saved.toEdited(), ctx) }
            shouldThrow<NotFoundException> { service.setPublished("p6", saved.id, false, ctx) }
            shouldThrow<NotFoundException> { service.delete("p6", saved.id) }
            shouldThrow<NotFoundException> { service.save("p5", edited("Jana", id = "unknown"), ctx) }
            service.findAll("p5").single().id shouldBe saved.id
        }

        "missing or dangerous values are refused" {
            service.validate(edited("Jana", photo = "/static/images/jana.jpg")).shouldBeEmpty()
            service.validate(edited(null, text = " ")).size shouldBe 2
            listOf("x", "3.5", "1 000", "2147483648", "99999999999").forEach {
                service.validate(edited("Jana").copy(sortOrder = it)) shouldContainExactly listOf("Order must be a whole number.")
            }
            service.validate(edited("a".repeat(129))).size shouldBe 1
            service.validate(edited("Jana", photo = "/media/" + "a".repeat(255))).size shouldBe 1
            listOf("javascript:alert(1)", "https://example.com/a.jpg", "//example.com/a.jpg", "/media/../admin", "/media/a\" onerror=\"x").forEach {
                service.validate(edited("Jana", photo = it)).size shouldBe 1
            }
            shouldThrow<IllegalArgumentException> { service.save("p7", edited(""), ctx) }
        }
    })
