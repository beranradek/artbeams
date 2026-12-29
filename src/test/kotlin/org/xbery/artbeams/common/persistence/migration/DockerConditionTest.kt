package org.xbery.artbeams.common.persistence.migration

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import java.io.File

/**
 * Reason: the build on Heroku runs all tests without Docker. CI has Docker, so a missing condition would be found only by a failed deploy.
 * @author Radek Beran
 */
class DockerConditionTest :
    StringSpec({
        "tests with a database in Docker are skipped where Docker is not available" {
            val startsDatabase = Regex("""\b(TestDatabase|PostgreSQLContainer)\(""")
            val isTest = Regex("""\b[A-Z]\w*Spec\(""")
            val tests = File("src/test/kotlin")
                .walk()
                .filter { it.extension == "kt" }
                .map { it.name to it.readText() }
                .filter { (_, code) -> isTest.containsMatchIn(code) && startsDatabase.containsMatchIn(code) }
                .toList()

            tests.shouldNotBeEmpty()
            tests.filter { (_, code) -> "@EnabledIf(DockerCondition::class)" !in code }.map { it.first }.shouldBeEmpty()
        }
    })
