package org.xbery.artbeams.articles.repository

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.xbery.artbeams.articles.ArticleTestServices
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.domain.EditedArticle
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import java.time.Duration
import java.time.Instant
import java.util.Date

/** Which articles hold their slug, so that a product cannot take it. */
@EnabledIf(DockerCondition::class)
class ArticlePublicSlugTest :
    StringSpec({
        lateinit var database: TestDatabase
        lateinit var services: ArticleTestServices
        beforeSpec {
            database = TestDatabase()
            services = ArticleTestServices(database)
        }
        afterSpec { database.close() }
        beforeTest { services.reset() }

        fun date(days: Long) = Date.from(Instant.now().plus(Duration.ofDays(days)))

        fun isHeld(change: (EditedArticle) -> EditedArticle): Boolean {
            val article = Article.EmptyEdited.copy(slug = "clanek", title = "Clanek", draft = false, validFrom = date(-1))
            services.articleService.saveArticle(change(article), ArticleTestServices.ctx("editor"))
            return services.articleRepository.existsPublicOrScheduled("clanek")
        }

        "a public and a scheduled article hold the slug" {
            isHeld { it } shouldBe true
            services.reset()
            isHeld { it.copy(validFrom = date(3)) } shouldBe true
            services.articleRepository.existsPublicOrScheduled("jiny") shouldBe false
        }

        "a draft and an expired article do not hold the slug" {
            isHeld { it.copy(draft = true) } shouldBe false
            services.reset()
            isHeld { it.copy(validFrom = date(-3), validTo = date(-1)) } shouldBe false
        }

        "an article of a course has another address" {
            isHeld { it.copy(courseId = "c1") } shouldBe false
        }
    })
