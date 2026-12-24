package org.xbery.artbeams.common.persistence.migration

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.assertions.withClue
import io.kotest.core.annotation.Condition
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.Spec
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeUnique
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.testcontainers.DockerClientFactory
import org.testcontainers.postgresql.PostgreSQLContainer
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import kotlin.reflect.KClass

/**
 * Runs the real Heroku release phase command ([DatabaseMigrationApplication]) against a throwaway PostgreSQL in Docker.
 */
@EnabledIf(DockerCondition::class)
class DatabaseMigrationTest :
    FunSpec({
        val postgres = PostgreSQLContainer("postgres:16")

        beforeSpec { postgres.start() }
        afterSpec { postgres.stop() }

        fun jdbcUrl(database: String) = "jdbc:postgresql://${postgres.host}:${postgres.firstMappedPort}/$database"

        fun <T> connect(database: String, block: (Connection) -> T): T =
            DriverManager.getConnection(jdbcUrl(database), postgres.username, postgres.password).use(block)

        fun createDatabase(database: String) {
            connect(postgres.databaseName) { it.createStatement().execute("CREATE DATABASE $database") }
        }

        fun runScript(database: String, path: String) {
            connect(database) { it.createStatement().execute(File(path).readText()) }
        }

        fun query(database: String, sql: String): List<String> =
            connect(database) { connection ->
                val rows = connection.createStatement().executeQuery(sql)
                generateSequence { if (rows.next()) rows.getString(1) else null }.toList()
            }

        fun migrate(database: String, vararg args: String) {
            DatabaseMigrationApplication.run(
                arrayOf(
                    DatabaseMigrationApplication.MIGRATE_ARGUMENT,
                    "--spring.datasource.url=${jdbcUrl(database)}",
                    "--spring.datasource.username=${postgres.username}",
                    "--spring.datasource.password=${postgres.password}",
                    *args
                )
            )
        }

        fun history(database: String) =
            query(database, "SELECT version || ' ' || type FROM flyway_schema_history ORDER BY installed_rank")

        fun dumpSchema(database: String): String {
            val dump = postgres.execInContainer(
                "pg_dump",
                "-U",
                postgres.username,
                "--schema-only",
                "--no-owner",
                "--no-privileges",
                "--exclude-table=flyway_schema_history",
                database
            )
            withClue(dump.stderr) { dump.exitCode shouldBe 0 }
            // Reason: \restrict and \unrestrict lines contain a random key.
            return dump.stdout
                .lines()
                .filterNot { it.startsWith("\\") }
                .joinToString("\n")
        }

        fun insertRun(database: String, id: String) {
            // The columns which the application version before the e-mail series fills in.
            connect(database) {
                it.createStatement().execute(
                    "INSERT INTO email_workflow_runs (id, workflow_id, user_id, product_id, acquisition_id, started_at) " +
                        "VALUES ('$id', 'w1', 'u1', 'p1', '$id', now())"
                )
            }
        }

        fun createDatabaseBeforeFlyway(database: String) {
            createDatabase(database)
            runScript(database, "$MIGRATIONS/V1__baseline.sql")
            connect(database) {
                it.createStatement().execute(
                    "INSERT INTO email_workflows (id, created, created_by, modified, modified_by, product_id, name) " +
                        "VALUES ('w1', now(), 'test', now(), 'test', 'p1', 'Workflow')"
                )
            }
            insertRun(database, "r1")
            insertRun(database, "r2")
        }

        test("schema of an empty database after all migrations is the same as create_tables.sql") {
            createDatabase("empty_db")
            createDatabase("schema_file")
            migrate("empty_db")
            runScript("schema_file", "src/main/resources/sql/create_tables.sql")

            withClue("Migrations and create_tables.sql differ, change the one that is wrong (docs/database/migrations.md)") {
                dumpSchema("empty_db") shouldBe dumpSchema("schema_file")
            }
        }

        test("database created before Flyway gets the baseline and only the newer migrations") {
            createDatabaseBeforeFlyway("before_flyway")

            migrate("before_flyway")

            history("before_flyway").take(2).shouldContainExactly("1 BASELINE", "2 SQL")
            dumpSchema("before_flyway") shouldBe dumpSchema("empty_db")
            insertRun("before_flyway", "inserted-by-previous-version")
            val tokens = query("before_flyway", "SELECT unsubscribe_token FROM email_workflow_runs")
            tokens.size shouldBe 3
            tokens.shouldBeUnique()

            val historyAfterFirstRun = history("before_flyway")
            migrate("before_flyway")
            history("before_flyway") shouldBe historyAfterFirstRun
        }

        test("database where the e-mail series script was already run by hand passes too") {
            createDatabaseBeforeFlyway("manual_series")
            runScript("manual_series", "$MIGRATIONS/V2__email_series.sql")

            migrate("manual_series")

            dumpSchema("manual_series") shouldBe dumpSchema("empty_db")
        }

        test("failed migration ends with an exception and leaves no changes") {
            createDatabaseBeforeFlyway("failed")
            // The second half of V2 fails on the missing table.
            connect("failed") { it.createStatement().execute("DROP TABLE email_workflow_deliveries") }

            shouldThrowAny { migrate("failed") }

            history("failed").shouldContainExactly("1 BASELINE")
            shouldThrow<SQLException> { query("failed", "SELECT trigger_event FROM email_workflows") }
        }
    }) {
    companion object {
        private const val MIGRATIONS = "src/main/resources/db/migration"
    }
}

/**
 * Skips the test where Docker is not available (build on Heroku, some local machines).
 * On CI the test always runs, so a missing Docker cannot hide a difference of schemas.
 */
class DockerCondition : Condition {
    override fun evaluate(kclass: KClass<out Spec>): Boolean =
        System.getenv("GITHUB_ACTIONS") == "true" || DockerClientFactory.instance().isDockerAvailable
}
