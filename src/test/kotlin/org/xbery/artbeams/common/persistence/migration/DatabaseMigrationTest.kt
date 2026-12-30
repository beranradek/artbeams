package org.xbery.artbeams.common.persistence.migration

import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.assertions.withClue
import io.kotest.core.annotation.Condition
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.Spec
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.xbery.artbeams.common.persistence.TestPostgres
import org.xbery.artbeams.jooq.schema.DefaultSchema
import java.io.File
import kotlin.reflect.KClass

/**
 * Runs the real Heroku release phase command ([DatabaseMigrationApplication]) against a throwaway PostgreSQL in Docker.
 * Only general checks belong here. A test of the data move of one migration is not needed after the migration is deployed.
 */
@EnabledIf(DockerCondition::class)
class DatabaseMigrationTest :
    FunSpec({
        fun query(database: String, sql: String): List<String> =
            TestPostgres.connect(database) { connection ->
                val rows = connection.createStatement().executeQuery(sql)
                generateSequence { if (rows.next()) rows.getString(1) else null }.toList()
            }

        fun migrate(database: String, vararg args: String) {
            DatabaseMigrationApplication.run(
                arrayOf(
                    DatabaseMigrationApplication.MIGRATE_ARGUMENT,
                    "--spring.datasource.url=${TestPostgres.jdbcUrl(database)}",
                    "--spring.datasource.username=${TestPostgres.container.username}",
                    "--spring.datasource.password=${TestPostgres.container.password}",
                    *args
                )
            )
        }

        fun dumpSchema(database: String): String {
            val dump = TestPostgres.container.execInContainer(
                "pg_dump",
                "-U",
                TestPostgres.container.username,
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

        beforeSpec {
            listOf(MIGRATED, SCHEMA_FILE, FAILED).forEach { TestPostgres.execute("CREATE DATABASE $it") }
            migrate(MIGRATED)
        }
        afterSpec {
            listOf(MIGRATED, SCHEMA_FILE, FAILED).forEach { TestPostgres.execute("DROP DATABASE IF EXISTS $it WITH (FORCE)") }
        }

        test("schema of an empty database after all migrations is the same as create_tables.sql") {
            TestPostgres.execute(File("src/main/resources/sql/create_tables.sql").readText(), SCHEMA_FILE)

            withClue("Migrations and create_tables.sql differ, change the one that is wrong (docs/database/migrations.md)") {
                dumpSchema(MIGRATED) shouldBe dumpSchema(SCHEMA_FILE)
            }
        }

        test("generated jOOQ classes have the same tables and columns as the migrated database") {
            val postgres = DSL.using(SQLDialect.POSTGRES).configuration()
            val generated = DefaultSchema.DEFAULT_SCHEMA.tables.flatMap { table ->
                table.fields().map { field ->
                    val type = field.dataType.getSQLDataType() ?: field.dataType
                    val typeName = type.getTypeName(postgres).lowercase()
                    val size = when (typeName) {
                        "varchar" -> field.dataType.length().takeIf { it > 0 }
                        "decimal", "numeric" -> "${field.dataType.precision()},${field.dataType.scale()}"
                        else -> null
                    }
                    listOfNotNull(table.name, field.name, POSTGRES_NAMES[typeName] ?: typeName, size, field.dataType.nullable()).joinToString(" ")
                }
            }
            // Reason: jOOQ cannot parse tsvector, create_tables.sql gives it TEXT.
            val migrated = query(
                MIGRATED,
                "SELECT concat_ws(' ', table_name, column_name, replace(udt_name, 'tsvector', 'text'), character_maximum_length, " +
                    "CASE WHEN udt_name = 'numeric' THEN numeric_precision || ',' || numeric_scale END, " +
                    "(is_nullable = 'YES')::text) " +
                    "FROM information_schema.columns WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'"
            )

            migrated.shouldNotBeEmpty()
            withClue("Run ./gradlew jooqCodegen and commit the generated classes") {
                withClue("Missing in jOOQ") { (migrated - generated.toSet()).shouldBeEmpty() }
                withClue("Missing in the database") { (generated - migrated.toSet()).shouldBeEmpty() }
            }
        }

        test("failed migration ends with an exception and leaves no changes") {
            migrate(FAILED, "--spring.flyway.target=1")
            // V2 fails on the missing columns of this table, after it created other tables.
            TestPostgres.execute("CREATE TABLE email_workflow_deliveries (id integer)", FAILED)

            shouldThrowAny { migrate(FAILED) }

            query(FAILED, "SELECT version || ' ' || type FROM flyway_schema_history ORDER BY installed_rank").shouldContainExactly("1 SQL")
            query(FAILED, "SELECT to_regclass('email_workflows')::text").shouldBeEmpty()
        }
    }) {
    private companion object {
        const val MIGRATED = "migrated"
        const val SCHEMA_FILE = "schema_file"
        val POSTGRES_NAMES = mapOf(
            "smallint" to "int2",
            "int" to "int4",
            "integer" to "int4",
            "bigint" to "int8",
            "boolean" to "bool",
            "decimal" to "numeric"
        )
        const val FAILED = "failed_migration"
    }
}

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
