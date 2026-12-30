package org.xbery.artbeams.common.persistence.migration

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.string.shouldContain
import java.io.File

/**
 * Reason: the build on Heroku runs all tests without Docker. CI has Docker, so a missing condition would be found only by a failed deploy.
 * A missing variable in CI would not be found at all.
 * @author Radek Beran
 */
class DockerConditionTest :
    StringSpec({
        "all tests with a database in Docker have the condition" {
            val startsDatabase = Regex("""\b(TestDatabase\(|McpTestServer\(|PostgreSQLContainer\(|TestPostgres\.)""")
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

        "GitHub runs them before a merge and before a deploy, Gradle knows the variable" {
            listOf(".github/workflows/gradle.yml", ".github/workflows/deploy-heroku.yml").forEach { path ->
                val build = File(path).readText().substringAfter("run: ./gradlew build\n").substringBefore("- name:")
                withClue(path) { build shouldContain "${DockerCondition.VARIABLE}: \"true\"" }
            }
            File("build.gradle").readText() shouldContain "environmentVariable(\"${DockerCondition.VARIABLE}\")"
        }
    })
