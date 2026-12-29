package org.xbery.artbeams.media.repository

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.mockk
import org.springframework.jdbc.datasource.DelegatingDataSource
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import java.sql.Connection
import java.util.UUID

/**
 * Selection of one size of a stored file, with a real database.
 * @author Radek Beran
 */
@EnabledIf(DockerCondition::class)
class MediaFileSelectionTest :
    StringSpec({
        val db = autoClose(TestDatabase())
        val statements = mutableListOf<String>()
        val recording = object : DelegatingDataSource(db.dataSource) {
            override fun getConnection(): Connection {
                val connection = super.getConnection()
                val handler = InvocationHandler { _, method, args ->
                    if (method.name == "prepareStatement") statements += args[0] as String
                    method.invoke(connection, *args.orEmpty())
                }
                return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Connection::class.java), handler) as Connection
            }
        }
        val repository = MediaRepository(recording, mockk())

        fun store(filename: String, vararg widths: Int?) = widths.forEach { width ->
            val data = "data-$width".toByteArray()
            db.dsl.execute(
                "INSERT INTO media (id, filename, content_type, size, data, private_access, width, height) VALUES (?, ?, 'image/webp', ?, ?, false, ?, 10)",
                UUID.randomUUID().toString(),
                filename,
                data.size,
                data,
                width
            )
        }

        fun find(filename: String, size: String?): String? = repository.findFile(filename, size)?.data?.decodeToString()

        "the best size is found" {
            store("a.webp", 50, 400, 800, 1200)
            mapOf(
                null to "data-50",
                "" to "data-50",
                "wrong" to "data-50",
                "400" to "data-400",
                "1200" to "data-1200",
                "700" to "data-400",
                "2000" to "data-1200",
                "10" to "data-50",
                "5000" to "data-1200",
                "150" to "data-400"
            ).forEach { (size, expected) -> (size to find("a.webp", size)) shouldBe (size to expected) }
        }

        "file with unknown dimensions is returned, but a known size is preferred" {
            store("b.pdf", null)
            store("c.webp", null, 100)

            find("b.pdf", null) shouldBe "data-null"
            find("b.pdf", "400") shouldBe "data-null"
            find("c.webp", "1000") shouldBe "data-100"
        }

        "names of existing files are found" {
            store("d (1).webp", 50, 400)
            repository.findExistingNames(setOf("d (1).webp", "missing.webp", "d%")) shouldBe setOf("d (1).webp")
            repository.findExistingNames(emptySet()) shouldBe emptySet()
        }

        "missing file is not found" { find("missing.webp", "400") shouldBe null }

        "attributes belong to the selected size" {
            store("d.webp", 50, 1200)
            val file = checkNotNull(repository.findFile("d.webp", "1200"))

            file.filename shouldBe "d.webp"
            file.contentType shouldBe "image/webp"
            file.width shouldBe 1200
            file.height shouldBe 10
            file.size shouldBe file.data.size.toLong()
            file.privateAccess shouldBe false
        }

        "only the data of the selected size are read from the database" {
            store("e.webp", 50, 400, 800, 1200)
            statements.clear()

            find("e.webp", "800") shouldBe "data-800"

            val readingData = statements.filter { Regex("\\bdata\\b").containsMatchIn(it) }
            readingData shouldHaveSize 1
            readingData.single() shouldContain "WHERE id = ?"
        }
    })
