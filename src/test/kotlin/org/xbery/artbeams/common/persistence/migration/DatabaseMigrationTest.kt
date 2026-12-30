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
        val postgres = PostgreSQLContainer("postgres:17")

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

        /** Adds a delivery with its workflow and run, all with the same ID. */
        fun insertDelivery(database: String, id: String, columns: String, values: String) {
            connect(database) {
                it.createStatement().execute(
                    "INSERT INTO products (id, slug, title, price_regular) VALUES ('p1', 'p', 'P', 1) ON CONFLICT DO NOTHING;" +
                        "INSERT INTO email_workflows (id, created, created_by, modified, modified_by, product_id, name) " +
                        "VALUES ('w1', now(), 'test', now(), 'test', 'p1', 'Workflow') ON CONFLICT DO NOTHING"
                )
            }
            insertRun(database, id)
            connect(database) {
                it.createStatement().execute(
                    "INSERT INTO email_workflow_deliveries (id, run_id, template_id, scheduled_at, $columns) " +
                        "SELECT '$id', '$id', id, now(), $values FROM email_templates WHERE template_key = 'password-setup'"
                )
            }
        }

        /**
         * Schema of the last version deployed before Flyway, with a few rows.
         * Production does not have two of its tables and has nullable audit columns in roles.
         */
        fun createDatabaseBeforeFlyway(database: String, missingTables: List<String> = listOf("product_course", "queue")) {
            createDatabase(database)
            runScript(database, "src/test/resources/sql/create_tables_bc16e1f.sql")
            missingTables.forEach { table -> connect(database) { it.createStatement().execute("DROP TABLE $table") } }
            connect(database) {
                it.createStatement().execute(
                    "ALTER TABLE roles ALTER created DROP NOT NULL, ALTER created_by DROP NOT NULL, " +
                        "ALTER modified DROP NOT NULL, ALTER modified_by DROP NOT NULL;" +
                        "INSERT INTO roles VALUES ('r1', '2020-01-01', 'u1', '2021-01-01', 'u1', 'admin')"
                )
                it.createStatement().execute(
                    "INSERT INTO search_index (id, entity_type, entity_id, title, created, modified) " +
                        "VALUES ('s1', 'ARTICLE', 'a1', 'Healthy sleep', now(), now());" +
                        "INSERT INTO products (id, slug, title, price_regular) VALUES ('p1', 'product', 'Product', 100)"
                )
            }
        }

        fun runLegacyScripts(database: String, vararg scripts: String) {
            scripts.forEach { runScript(database, "docs/database/legacy-migrations/$it") }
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

        test("database of the last version before Flyway gets the baseline and only the newer migrations") {
            createDatabaseBeforeFlyway("before_flyway")

            migrate("before_flyway")

            history("before_flyway").take(2).shouldContainExactly("1 BASELINE", "2 SQL")
            dumpSchema("before_flyway") shouldBe dumpSchema("empty_db")
            query("before_flyway", "SELECT id FROM search_index WHERE search_vector @@ plainto_tsquery('simple', 'sleep')")
                .shouldContainExactly("s1")
            query("before_flyway", "SELECT template_key FROM email_templates ORDER BY template_key")
                .shouldContainExactly(
                    "member-section-access",
                    "order-refunded",
                    "password-recovery",
                    "password-setup",
                    "release-notification-confirmation"
                )
            query("before_flyway", "SELECT available_for_sale || ' ' || return_period_days FROM products")
                .shouldContainExactly("false 30")

            val historyAfterFirstRun = history("before_flyway")
            migrate("before_flyway")
            history("before_flyway") shouldBe historyAfterFirstRun
        }

        test("database where the manual scripts were already run passes too and keeps its data") {
            createDatabaseBeforeFlyway("manual_scripts", missingTables = emptyList())
            // The original search script created the table itself.
            connect("manual_scripts") { it.createStatement().execute("DROP TABLE search_index") }
            runLegacyScripts(
                "manual_scripts",
                "migration_search_index.sql",
                "migration_search_index_fix_types.sql",
                "add_contact_form_domain_blacklist.sql",
                "add_email_templates.sql",
                "add_email_workflows.sql"
            )
            connect("manual_scripts") {
                it.createStatement().execute(
                    "INSERT INTO email_workflows (id, created, created_by, modified, modified_by, product_id, name) " +
                        "VALUES ('w1', now(), 'test', now(), 'test', 'p1', 'Workflow');" +
                        "UPDATE email_templates SET subject = 'Edited' WHERE template_key = 'password-setup'"
                )
            }
            insertRun("manual_scripts", "r1")
            insertRun("manual_scripts", "r2")

            migrate("manual_scripts")

            dumpSchema("manual_scripts") shouldBe dumpSchema("empty_db")
            query("manual_scripts", "SELECT subject FROM email_templates WHERE template_key = 'password-setup'")
                .shouldContainExactly("Edited")
            insertRun("manual_scripts", "inserted-by-previous-version")
            val tokens = query("manual_scripts", "SELECT unsubscribe_token FROM email_workflow_runs")
            tokens.size shouldBe 3
            tokens.shouldBeUnique()
        }

        test("missing values in roles are filled in before the columns become mandatory, media accept long content types") {
            createDatabaseBeforeFlyway("missing_values")
            connect("missing_values") {
                it.createStatement().execute(
                    "INSERT INTO roles (id, created, name) VALUES ('r2', '2020-01-01', 'member');" +
                        "INSERT INTO roles (id, name) VALUES ('r3', 'redactor');" +
                        "INSERT INTO users (id, created, modified, login, password) VALUES ('u1', now(), now(), 'user', 'x');" +
                        "INSERT INTO user_role (user_id, role_id) VALUES ('u1', 'r2')"
                )
            }

            migrate("missing_values")

            dumpSchema("missing_values") shouldBe dumpSchema("empty_db")
            val roleAttributes = "concat_ws(' ', created::date, created_by, modified::date, modified_by)"
            query("missing_values", "SELECT $roleAttributes FROM roles WHERE id < 'r3' ORDER BY id")
                .shouldContainExactly("2020-01-01 u1 2021-01-01 u1", "2020-01-01 0 2020-01-01 0")
            // Type of a .docx file.
            connect("missing_values") {
                it.createStatement().execute(
                    "INSERT INTO media (id, filename, content_type, size) VALUES ('m1', 'a.docx', " +
                        "'application/vnd.openxmlformats-officedocument.wordprocessingml.document', 1)"
                )
            }
        }

        test("missing indexes are created and extensions can be in another schema") {
            createDatabaseBeforeFlyway("other_schema")
            connect("other_schema") {
                it.createStatement().execute(
                    "CREATE SCHEMA heroku_ext; CREATE EXTENSION pg_trgm SCHEMA heroku_ext; CREATE EXTENSION unaccent SCHEMA heroku_ext;" +
                        "ALTER TABLE search_index ALTER COLUMN metadata TYPE jsonb USING NULL;" +
                        "DROP INDEX idx_orders_state, idx_articles_draft"
                )
            }

            migrate("other_schema")

            val indexes = "SELECT indexname FROM pg_indexes WHERE schemaname = 'public' ORDER BY indexname"
            query("other_schema", indexes).minus("flyway_schema_history_pk") shouldBe
                query("empty_db", indexes).minus("flyway_schema_history_pk")
            query("other_schema", "SELECT data_type FROM information_schema.columns WHERE column_name = 'metadata'")
                .shouldContainExactly("text")
        }

        test("production check accepts the schema before Flyway and reports differences that would break the deploy") {
            val check = File("docs/database/production-check.sql").readText()
            createDatabaseBeforeFlyway("check_ok")
            connect("check_ok") { it.createStatement().execute("INSERT INTO sequences VALUES ('orderNumber', 1)") }
            createDatabaseBeforeFlyway("check_problem")
            connect("check_problem") { it.createStatement().execute("ALTER TABLE articles DROP COLUMN draft; DROP TABLE faq_entries") }

            query("check_ok", check).toSet() shouldBe setOf("OK", "info")
            query("check_problem", check).count { it == "PROBLEM" } shouldBe 2

            connect("check_ok") { it.createStatement().execute("CREATE TABLE post_payment_tasks (id integer)") }
            query("check_ok", check).toSet() shouldBe setOf("OK", "info")
            connect("check_ok") { it.createStatement().execute("INSERT INTO post_payment_tasks VALUES (1)") }
            query("check_ok", check).count { it == "PROBLEM" } shouldBe 1

            createDatabase("check_deliveries")
            migrate("check_deliveries", "--spring.flyway.target=8")
            insertDelivery("check_deliveries", "sent", "next_attempt_at, sent_at", "now(), now()")
            query("check_deliveries", check).count { it == "PROBLEM" } shouldBe 0
            insertDelivery("check_deliveries", "planned", "next_attempt_at", "now()")
            query("check_deliveries", check).count { it == "PROBLEM" } shouldBe 1
        }

        test("migrated database without Flyway history can be migrated again with the baseline of its version") {
            createDatabase("without_history")
            migrate("without_history")
            val lastVersion = history("without_history").last().substringBefore(' ')
            connect("without_history") { it.createStatement().execute("DROP TABLE flyway_schema_history") }

            // Reason: V2 creates an index on a column that V9 dropped.
            shouldThrowAny { migrate("without_history") }
            dumpSchema("without_history") shouldBe dumpSchema("empty_db")
            connect("without_history") { it.createStatement().execute("DROP TABLE flyway_schema_history") }

            migrate("without_history", "--spring.flyway.baseline-version=$lastVersion")

            history("without_history").shouldContainExactly("$lastVersion BASELINE")
            dumpSchema("without_history") shouldBe dumpSchema("empty_db")
        }

        test("table queue with rows stops the migration and keeps the rows") {
            createDatabaseBeforeFlyway("used_queue", missingTables = listOf("product_course"))
            connect("used_queue") {
                it.createStatement().execute("INSERT INTO queue (id, entered_time, entered_origin) VALUES ('q1', now(), 'test')")
            }

            shouldThrowAny { migrate("used_queue") }

            history("used_queue").last() shouldBe "5 SQL"
            query("used_queue", "SELECT id FROM queue").shouldContainExactly("q1")
        }

        test("table post_payment_tasks with rows stops the migration and keeps the rows") {
            createDatabase("used_tasks")
            migrate("used_tasks", "--spring.flyway.target=7")
            history("used_tasks").last() shouldBe "7 SQL"
            connect("used_tasks") {
                it.createStatement().execute(
                    "INSERT INTO orders (id, created, created_by, modified, modified_by, order_number, state) " +
                        "VALUES ('o1', now(), 'u1', now(), 'u1', '1', 'PAID');" +
                        "INSERT INTO post_payment_tasks (id, order_id, task_type, subject_id, status, created) " +
                        "VALUES ('t1', 'o1', 'ACCESS_EMAIL', 'o1', 'PENDING', now())"
                )
            }

            shouldThrowAny { migrate("used_tasks") }

            history("used_tasks").last() shouldBe "7 SQL"
            query("used_tasks", "SELECT id FROM post_payment_tasks").shouldContainExactly("t1")

            connect("used_tasks") { it.createStatement().execute("DELETE FROM post_payment_tasks") }
            migrate("used_tasks")
            dumpSchema("used_tasks") shouldBe dumpSchema("empty_db")
        }

        test("delivery planned by next_attempt_at stops the migration, other deliveries stay without the dropped columns") {
            createDatabase("planned_deliveries")
            migrate("planned_deliveries", "--spring.flyway.target=8")
            insertDelivery("planned_deliveries", "sent", "attempts, next_attempt_at, sent_at", "1, now(), now()")
            insertDelivery(
                "planned_deliveries",
                "cancelled",
                "next_attempt_at, cancelled_at, last_error",
                "now(), now(), 'Delivery failed after 10 attempts: [400] rejected: jana@example.com'"
            )
            insertDelivery("planned_deliveries", "in-queue", "attempts", "0")
            insertDelivery("planned_deliveries", "planned", "next_attempt_at", "now()")

            shouldThrowAny { migrate("planned_deliveries") }

            history("planned_deliveries").last() shouldBe "8 SQL"
            query("planned_deliveries", "SELECT id FROM email_workflow_deliveries WHERE next_attempt_at IS NOT NULL ORDER BY id")
                .shouldContainExactly("cancelled", "planned", "sent")

            connect("planned_deliveries") {
                it.createStatement().execute("UPDATE email_workflow_deliveries SET next_attempt_at = NULL WHERE id = 'planned'")
            }
            migrate("planned_deliveries")
            query("planned_deliveries", "SELECT id FROM email_workflow_deliveries ORDER BY id")
                .shouldContainExactly("cancelled", "in-queue", "planned", "sent")
            query("planned_deliveries", "SELECT last_error FROM email_workflow_deliveries WHERE last_error IS NOT NULL")
                .shouldContainExactly("Delivery failed after 10 attempts")
            dumpSchema("planned_deliveries") shouldBe dumpSchema("empty_db")
        }

        test("failed migration ends with an exception and leaves no changes") {
            createDatabaseBeforeFlyway("failed")
            // V2 fails on the missing columns of this table, after it created other tables.
            connect("failed") { it.createStatement().execute("CREATE TABLE email_workflow_deliveries (id integer)") }

            shouldThrowAny { migrate("failed") }

            history("failed").shouldContainExactly("1 BASELINE")
            shouldThrow<SQLException> { query("failed", "SELECT id FROM email_workflows") }
        }
    })

/**
 * Runs tests with a database in Docker only when the environment variable [VARIABLE] is "true". They are heavy, so the default is to skip them.
 * GitHub CI and the build before a deploy set the variable, the build on Heroku does not. When it is set and Docker is not available,
 * the tests fail, so a missing Docker cannot hide a mistake.
 */
class DockerCondition : Condition {
    override fun evaluate(kclass: KClass<out Spec>): Boolean = System.getenv(VARIABLE) == "true"

    companion object {
        const val VARIABLE = "ARTBEAMS_DB_TESTS"
    }
}
