package org.xbery.artbeams.common.seo

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.common.json.ObjectMappers

/**
 * @author Radek Beran
 */
class SiteIdentityTest :
    StringSpec({
        "organization and author are linked and have only filled in values" {
            val identity = SiteIdentity(
                SITE_URL,
                mapOf(
                    "website.name" to "Example",
                    "website.description" to "Blog",
                    "website.disclaimer" to "<b>Not</b> medical care.",
                    "fb.page.url" to "https://www.facebook.com/example",
                    "instagram.url" to "???",
                    "author.name" to "Jane",
                    "author.jobTitle" to "???",
                    "author.about" to "About Jane",
                    "author.knowsAbout" to "sleep, regeneration"
                )
            )

            identity.organization["sameAs"] shouldBe listOf("https://www.facebook.com/example")
            identity.organization["description"] shouldBe "Blog. Not medical care."
            identity.person["description"] shouldBe "About Jane"
            identity.person["knowsAbout"] shouldBe listOf("sleep", "regeneration")
            identity.person.keys.none { it in setOf("jobTitle", "sameAs", "image") } shouldBe true
            identity.person["affiliation"] shouldBe mapOf("@id" to identity.organization["@id"])
        }

        "author and publisher of an article have the same ids as on the homepage" {
            val identity = SiteIdentity(SITE_URL, mapOf("author.name" to "Jane"))
            val article = Article.Empty.copy(slug = "a", title = "A")

            val articleNode = MAPPER.readTree(StructuredDataGenerator.generateArticleJsonLd(article, emptyList(), SITE_URL, identity))
            val graph = MAPPER.readTree(identity.toJsonLd()).at("/@graph")

            articleNode.at("/publisher/@id") shouldBe graph.at("/0/@id")
            articleNode.at("/author/@id") shouldBe graph.at("/1/@id")
            articleNode.at("/author/name").asString() shouldBe "Jane"
        }

        "a value cannot close the script element" {
            SiteIdentity(SITE_URL, mapOf("website.name" to "</script>")).toJsonLd() shouldNotContain "</script>"
        }
    }) {
    companion object {
        private const val SITE_URL = "https://www.example.com"
        private val MAPPER = ObjectMappers.DEFAULT_MAPPER
    }
}
