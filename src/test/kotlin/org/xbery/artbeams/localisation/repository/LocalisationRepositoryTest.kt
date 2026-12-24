package org.xbery.artbeams.localisation.repository

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * @author Radek Beran
 */
class LocalisationRepositoryTest :
    StringSpec({
        "short name of the website is derived from the title when it is missing or blank" {
            name("website.title" to "Brand - better sleep, more - energy") shouldBe "Brand"
            name("website.title" to "Brand | sleep", "website.name" to " ") shouldBe "Brand"
            name("website.title" to "Well-being") shouldBe "Well-being"
        }

        "filled in name is used" {
            name("website.title" to "Brand - better sleep", "website.name" to "My Brand") shouldBe "My Brand"
        }

        "there is no name without a title" {
            name() shouldBe null
        }
    }) {
    companion object {
        private fun name(vararg entries: Pair<String, String>): String? =
            LocalisationRepository.withWebsiteName(mapOf(*entries))["website.name"]
    }
}
