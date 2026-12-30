package org.xbery.artbeams.web

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.xbery.artbeams.articles.ArticleTestServices
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.testimonials.domain.EditedTestimonial
import org.xbery.artbeams.testimonials.repository.TestimonialRepository
import org.xbery.artbeams.testimonials.repository.mapper.TestimonialMapper
import org.xbery.artbeams.testimonials.repository.mapper.TestimonialUnmapper
import org.xbery.artbeams.testimonials.service.TestimonialService

/** Content that is not published must not get to visitors. The search on the website has its own test. */
@EnabledIf(DockerCondition::class)
class HiddenContentTest :
    StringSpec({
        val database = autoClose(TestDatabase())

        "sales page gets only published testimonials of its product, sorted" {
            val service = TestimonialService(TestimonialRepository(database.dsl, TestimonialMapper(), TestimonialUnmapper()))
            val ctx = mockk<OperationCtx> { every { loggedUser } returns null }

            fun save(product: String, name: String, order: Int, published: Boolean = true) =
                service.save(product, EditedTestimonial("0", name, "Text", null, published, order.toString()), ctx)
            save("p1", "Second", 2)
            save("p1", "First", 1)
            save("p1", "Hidden", 3, published = false)
            save("p2", "Other product", 1)

            service.findPublished("p1").map { it.authorName } shouldBe listOf("First", "Second")
            service.findAll("p1").map { it.authorName } shouldBe listOf("First", "Second", "Hidden")
        }

        "members find only published lessons of the course" {
            val services = ArticleTestServices(database)

            fun save(slug: String, courseId: String?, draft: Boolean = false) = services.articleService.saveArticle(
                Article.EmptyEdited.copy(slug = slug, title = "Lesson $slug", bodyEdited = "text", draft = draft, courseId = courseId),
                ArticleTestServices.ctx("editor")
            )
            save("one", "c1")
            save("draft", "c1", draft = true)
            save("other-course", "c2")
            save("blog", null)

            services.articleRepository.findByQueryForCourse("c1", "lesson", 10).map { it.slug } shouldBe listOf("one")
        }
    })
