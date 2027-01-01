package org.xbery.artbeams.contact.service

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import java.io.File

@EnabledIf(DockerCondition::class)
class ContactBlacklistMigrationTest :
    StringSpec({
        "migration preserves configured domains and does not add duplicates" {
            TestDatabase().use { database ->
                val sql = database.dsl
                val key = "contact.blacklistedEmailDomains"
                val migration = File("src/main/resources/db/migration/V19__block_boostleadgen_contact_domain.sql").readText()

                fun value(): String? = sql.fetchOne("SELECT entry_value FROM config WHERE entry_key = ?", key)?.get(0, String::class.java)

                sql.execute("INSERT INTO config (entry_key, entry_value) VALUES (?, ?)", key, "custom.example")
                sql.execute(migration)
                sql.execute(migration)
                value() shouldBe "custom.example,boostleadgen.com"

                sql.execute("UPDATE config SET entry_value = ? WHERE entry_key = ?", " @BoostLeadGen.COM. ", key)
                sql.execute(migration)
                value() shouldBe " @BoostLeadGen.COM. "
            }
        }
    })
