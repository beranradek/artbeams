package org.xbery.artbeams.common.persistence.migration

import org.springframework.boot.Banner
import org.springframework.boot.WebApplicationType
import org.springframework.boot.autoconfigure.ImportAutoConfiguration
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration

/**
 * Minimal application that only runs DB migrations and ends. It is the Heroku release phase command (see Procfile):
 * an exception ends the process with a non-zero exit code, so Heroku does not start the new version.
 * It uses the same datasource and Flyway configuration as the main application.
 */
// Reason: not a @Configuration, component scan of the main application must not find it.
@ImportAutoConfiguration(DataSourceAutoConfiguration::class, FlywayAutoConfiguration::class)
open class DatabaseMigrationApplication {
    companion object {
        const val MIGRATE_ARGUMENT = "--migrate-db"

        fun isRequested(args: Array<String>): Boolean = MIGRATE_ARGUMENT in args

        fun run(args: Array<String>) {
            SpringApplicationBuilder(DatabaseMigrationApplication::class.java)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .properties(
                    // Reason: the old version still runs and holds its connections, the limit of the Heroku Postgres plan is low.
                    "spring.datasource.hikari.maximum-pool-size=2",
                    // Reason: a migration that waits for a table lock blocks all queries on the table. Fail instead and keep the web up.
                    "spring.flyway.init-sqls=SET lock_timeout = '15s'",
                    // Reason: Flyway logs the database URL here and the output is visible in the public log of GitHub Actions.
                    "logging.level.org.flywaydb.core.FlywayExecutor=WARN"
                ).run(*args)
                .close()
        }
    }
}
