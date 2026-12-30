package org.xbery.artbeams.articles.repository

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import org.xbery.artbeams.articles.ArticleTestServices
import org.xbery.artbeams.articles.ArticleTestServices.Companion.ctx
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition

/** Search in the member section with the real database. */
@EnabledIf(DockerCondition::class)
class CourseArticleSearchTest :
    StringSpec({
        lateinit var database: TestDatabase
        lateinit var services: ArticleTestServices

        beforeSpec {
            database = TestDatabase()
            services = ArticleTestServices(database)
        }
        afterSpec { database.close() }
        beforeTest { services.reset() }

        fun save(slug: String, isDraft: Boolean, courseId: String?) = services.articleService.saveArticle(
            Article.EmptyEdited.copy(slug = slug, title = "Lesson $slug", bodyEdited = "text", draft = isDraft, courseId = courseId),
            ctx("editor")
        )

        "members find published lessons of the course" {
            save("one", isDraft = false, courseId = "c1")
            save("other-course", isDraft = false, courseId = "c2")
            save("blog", isDraft = false, courseId = null)
            val lessons = services.articleRepository.findByQueryForCourse("c1", "lesson", 10)
            lessons.map { it.slug } shouldContainExactly listOf("one")
        }

        "members do not find drafts" {
            save("draft", isDraft = true, courseId = "c1")
            services.articleRepository.findByQueryForCourse("c1", "lesson", 10).shouldBeEmpty()
        }
    })
