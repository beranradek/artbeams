package org.xbery.artbeams.web

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.mockk
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.jooq.tools.jdbc.MockConnection
import org.jooq.tools.jdbc.MockDataProvider
import org.jooq.tools.jdbc.MockResult
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.ui.freemarker.FreeMarkerTemplateUtils
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.error.CommonErrorCode
import org.xbery.artbeams.common.error.StatusCode
import org.xbery.artbeams.common.freemarker.FreeMarkerTestConfiguration
import org.xbery.artbeams.error.OperationException
import org.xbery.artbeams.jooq.schema.tables.references.LOCALISATION
import org.xbery.artbeams.localisation.repository.LocalisationRepository
import java.lang.reflect.Modifier
import java.sql.SQLException
import jakarta.servlet.RequestDispatcher

/**
 * Error pages must work without the database and all services. The strict mocks here fail on any call.
 * @author Radek Beran
 */
class ErrorPagesTest :
    StringSpec({
        val context = AnnotationConfigApplicationContext(FreeMarkerTestConfiguration::class.java)
        val freeMarker = context.getBean(freemarker.template.Configuration::class.java)
        afterSpec { context.close() }

        fun controller(localisations: LocalisationRepository) =
            ApplicationErrorController(ControllerComponents(mockk(), mockk(), localisations, mockk(), mockk(), mockk()))

        fun allErrorPages(controller: ApplicationErrorController): Map<String, String> {
            fun request(status: Int) = MockHttpServletRequest("GET", "/error").apply { setAttribute(RequestDispatcher.ERROR_STATUS_CODE, status) }
            val consent = OperationException(CommonErrorCode.UNAUTHORIZED_ACCESS, "Failure", StatusCode.UNAUTHORIZED)
            return mapOf(
                "404" to controller.handleError(request(404)),
                "500" to controller.handleError(request(500)),
                "without status" to controller.handleError(MockHttpServletRequest()),
                "access denied" to controller.accessDenied(MockHttpServletRequest()),
                "not found from a controller" to controller.notFound(MockHttpServletRequest()),
                "exception in a controller" to controller.errorResponse(MockHttpServletRequest(), consent)
            ).mapValues { (_, page) ->
                page as ModelAndView
                FreeMarkerTemplateUtils.processTemplateIntoString(freeMarker.getTemplate("${page.viewName}.ftl"), page.model)
            }
        }

        "are rendered without footer when the database fails and no texts are loaded" {
            var queries = 0
            val dsl = DSL.using(
                MockConnection {
                    queries++
                    throw SQLException("no database")
                },
                SQLDialect.POSTGRES
            )

            val pages = allErrorPages(controller(LocalisationRepository(dsl, mockk(), mockk())))

            pages.getValue("404") shouldContain "Tato stránka neexistuje."
            pages.getValue("500") shouldContain "Interní chyba serveru"
            pages.values.forEach {
                it shouldContain "<a class=\"navbar-brand\" href=\"/\">Domů</a>"
                it shouldNotContain "<footer"
                it.trimEnd().endsWith("</html>") shouldBe true
            }
            queries shouldBe 0
        }

        "show the menu from texts that are already in memory, without another query" {
            var queries = 0
            val provider = MockDataProvider {
                queries++
                val result = DSL.using(SQLDialect.POSTGRES).newResult(LOCALISATION)
                mapOf("website.name" to "Example", "menu.item1.title" to "Blog", "menu.item1.url" to "/blog").forEach { (key, value) ->
                    result.add(
                        LOCALISATION.newRecord().apply {
                            entryKey = key
                            entryValue = value
                        }
                    )
                }
                arrayOf(MockResult(result.size, result))
            }
            val localisations = LocalisationRepository(DSL.using(MockConnection(provider), SQLDialect.POSTGRES), mockk(), mockk())
            localisations.reloadEntries()

            allErrorPages(controller(localisations)).values.forEach {
                it shouldContain "<a class=\"navbar-brand\" href=\"/\">Example</a>"
                it shouldContain "<a class=\"nav-link\" href=\"/blog\">Blog</a>"
                it shouldNotContain "<footer"
            }
            queries shouldBe 1
        }

        "texts are read from the repository behind the Spring proxy" {
            // Reason: a final method would read the empty field of the CGLIB proxy, so the menu would be always missing.
            Modifier.isFinal(LocalisationRepository::class.java.getMethod("getLoadedEntries").modifiers) shouldBe false
        }
    })
