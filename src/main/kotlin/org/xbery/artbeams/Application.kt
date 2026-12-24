package org.xbery.artbeams

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.xbery.artbeams.common.persistence.migration.DatabaseMigrationApplication

@SpringBootApplication
open class Application

/**
 * Application entry point.
 * @param args command line arguments
 */
fun main(args: Array<String>) {
    if (DatabaseMigrationApplication.isRequested(args)) {
        DatabaseMigrationApplication.run(args)
    } else {
        runApplication<Application>(*args)
    }
}
