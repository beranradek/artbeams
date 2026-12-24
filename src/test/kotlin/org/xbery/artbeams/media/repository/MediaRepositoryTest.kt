package org.xbery.artbeams.media.repository

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import javax.sql.DataSource

/**
 * Unit tests of file metadata queries in [MediaRepository].
 */
class MediaRepositoryTest :
    StringSpec({

        "listFiles maps stored image dimensions and does not select binary data" {
            val db = MockedDb(listOf(row("a.webp", "image/webp", 800, 1120)))

            val file = db.repository.listFiles().single()

            file.filename shouldBe "a.webp"
            file.contentType shouldBe "image/webp"
            file.size shouldBe 1234L
            file.privateAccess shouldBe true
            file.width shouldBe 800
            file.height shouldBe 1120
            file.data.size shouldBe 0
            db.sql.captured
                .substringBefore(" FROM ")
                .split(Regex("\\W+")) shouldBe
                listOf("SELECT", "filename", "content_type", "size", "private_access", "width", "height")
            db.sql.captured shouldNotContain "WHERE"
        }

        "listFiles keeps NULL dimensions unknown instead of 0" {
            val db = MockedDb(listOf(row("a.pdf", null, null, null), row("b.webp", "image/webp", 50, 70)))

            val files = db.repository.listFiles()

            files.map { it.width } shouldBe listOf(null, 50)
            files.map { it.height } shouldBe listOf(null, 70)
            files[0].contentType shouldBe "application/octet-stream"
        }

        "searchFiles binds all filters in order and returns empty list when nothing matches" {
            val db = MockedDb(emptyList())

            db.repository.searchFiles("Foo", "image/", false).shouldBeEmpty()

            db.sql.captured
                .substringAfter("FROM ") shouldBe
                "media WHERE LOWER(filename) LIKE ? AND content_type LIKE ? AND private_access = ? ORDER BY filename"
            verify {
                db.statement.setString(1, "%foo%")
                db.statement.setString(2, "image/%")
                db.statement.setBoolean(3, false)
            }
        }
    })

private fun row(filename: String, contentType: String?, width: Int?, height: Int?): Map<String, Any?> = mapOf(
    "filename" to filename,
    "content_type" to contentType,
    "size" to 1234L,
    "private_access" to true,
    "width" to width,
    "height" to height
)

/** Mocked JDBC access that follows JDBC semantics of NULL numbers (getInt returns 0 and wasNull returns true). */
private class MockedDb(
    rows: List<Map<String, Any?>>
) {
    val sql = slot<String>()
    val statement = mockk<PreparedStatement>(relaxed = true)
    val repository: MediaRepository

    init {
        var index = -1
        var lastValue: Any? = null

        fun read(column: String): Any? = rows[index].getValue(column).also { lastValue = it }

        val resultSet = mockk<ResultSet>(relaxed = true)
        every { resultSet.next() } answers { ++index < rows.size }
        every { resultSet.getString(any<String>()) } answers { read(firstArg()) as String? }
        every { resultSet.getLong(any<String>()) } answers { read(firstArg()) as Long? ?: 0L }
        every { resultSet.getBoolean(any<String>()) } answers { read(firstArg()) as Boolean? ?: false }
        every { resultSet.getInt(any<String>()) } answers { read(firstArg()) as Int? ?: 0 }
        every { resultSet.wasNull() } answers { lastValue == null }
        every { statement.executeQuery() } returns resultSet

        val connection = mockk<Connection>(relaxed = true)
        every { connection.prepareStatement(capture(sql)) } returns statement
        val dataSource = mockk<DataSource>()
        every { dataSource.connection } returns connection
        repository = MediaRepository(dataSource, mockk())
    }
}
