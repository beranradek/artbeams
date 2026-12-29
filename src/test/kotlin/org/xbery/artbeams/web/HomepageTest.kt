package org.xbery.artbeams.web

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.mock.web.MockServletContext
import org.springframework.security.web.csrf.DefaultCsrfToken
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.freemarker.FreeMarkerTestConfiguration
import org.xbery.artbeams.config.domain.Config
import org.xbery.artbeams.config.service.ConfigService
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import org.xbery.artbeams.web.filter.ContentSecurityPolicyServletFilter

/**
 * Tests of the public homepage rendered by the real templates.
 * @author Radek Beran
 */
class HomepageTest :
    StringSpec({
        "head contains the verification code of Seznam Webmaster" {
            verificationTags(" $CODE\n") shouldBe listOf(TAG)
        }

        "there is no verification tag when the code is missing or blank" {
            listOf(null, "", "  \n").forEach { value -> withClue(value) { verificationTags(value) shouldBe emptyList() } }
        }

        "code is taken from the whole pasted tag" {
            listOf(
                "<meta name=\"seznam-wmt\" content=\"$CODE\" />",
                " <META content = '$CODE' name='seznam-wmt'>\n",
                "<meta name=seznam-wmt content=$CODE>",
                "<meta name=seznam-wmt content=$CODE/>"
            ).forEach { value -> withClue(value) { verificationTags(value) shouldBe listOf(TAG) } }
        }

        "a pasted tag without a code is ignored" {
            listOf("<meta name=\"seznam-wmt\">", "<meta name=\"seznam-wmt\" content=\"\">").forEach { value ->
                withClue(value) { verificationTags(value) shouldBe emptyList() }
            }
        }

        "code is escaped" {
            val html = homepage("a\"><i>zz</i>&")

            html shouldNotContain "<i>zz</i>"
            html shouldContain "<meta name=\"seznam-wmt\" content=\"a&quot;&gt;&lt;i&gt;zz&lt;/i&gt;&amp;\">"
        }
    }) {
    @Configuration
    @EnableWebMvc
    @Import(FreeMarkerTestConfiguration::class)
    open class TestConfig {
        @Bean
        open fun webController(): WebController {
            val components = ControllerComponents(
                mockk { every { getLoggedUser(any()) } returns null },
                mockk(relaxed = true),
                localisationRepository,
                configService,
                mockk(),
                mockk { every { findCategories() } returns emptyList() }
            )
            return WebController(
                mockk { every { findLatest(any()) } returns emptyList() },
                mockk { every { findCategories() } returns emptyList() },
                mockk(),
                mockk(),
                components,
                mockk(),
                mockk { every { findByEntity(any(), any()) } returns emptyList() },
                mockk()
            )
        }
    }

    companion object {
        private const val KEY = "seznam.webmaster.verification"
        private const val CODE = "AbC123-x_9"
        private const val TAG = "<meta name=\"seznam-wmt\" content=\"$CODE\">"
        private val VERIFICATION_TAG = Regex("<meta name=\"seznam-wmt\"[^>]*>")

        private val localisationRepository = mockk<LocalisationRepository> {
            every { getEntries() } returns FreeMarkerTestConfiguration.defaultLocalisations()
        }
        private val configService = mockk<ConfigService>()

        private val mockMvc: MockMvc by lazy {
            val context = AnnotationConfigWebApplicationContext().apply {
                servletContext = MockServletContext()
                register(TestConfig::class.java)
                refresh()
            }
            MockMvcBuilders
                .webAppContextSetup(context)
                .addFilters<DefaultMockMvcBuilder>(ContentSecurityPolicyServletFilter())
                .build()
        }

        private fun verificationTags(value: String?): List<String> =
            VERIFICATION_TAG.findAll(homepage(value).substringBefore("</head>")).map { it.value }.toList()

        private fun homepage(value: String?): String {
            every { configService.findByKey(any()) } returns null
            every { configService.findByKey(KEY) } returns value?.let { Config(KEY, it) }
            val response = mockMvc
                .perform(get("/").requestAttr("_csrf", DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token")))
                .andReturn()
                .response
            response.status shouldBe 200
            return response.contentAsString
        }
    }
}
