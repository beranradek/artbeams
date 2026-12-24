package org.xbery.artbeams.common.seo

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class NoIndexPagesTest :
    StringSpec({
        "utility pages are excluded from search engines" {
            listOf(
                "/search",
                "/login",
                "/password-setup",
                "/password-recovery/sent",
                "/news/confirmed",
                "/email-serie/odhlaseni/token",
                "/clenska-sekce",
                "/admin/articles",
                "/produkt/kniha/potvrzeni",
                "/produkt/kniha/podekovani/",
                "/kniha-odeslano",
                "/a/kniha-potvrzeni",
                "/news-confirmed"
            ).forEach { withClue(it) { NoIndexPages.contains(it) shouldBe true } }
        }

        "content pages stay indexable" {
            listOf(
                "",
                "/",
                "/kontakt",
                "/obchodni-podminky",
                "/ochrana-osobnich-udaju",
                "/muj-pribeh",
                "/kategorie/spanek",
                "/produkt/kniha",
                "/produkt/kniha/",
                "/newsletter-o-spanku",
                "/searching-for-sleep"
            ).forEach { withClue(it) { NoIndexPages.contains(it) shouldBe false } }
        }
    })
