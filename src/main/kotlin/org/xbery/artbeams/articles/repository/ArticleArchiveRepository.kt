package org.xbery.artbeams.articles.repository

import org.jooq.DSLContext
import org.jooq.Record
import org.jooq.Table
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.xbery.artbeams.articles.domain.ArchivedArticleText
import org.xbery.artbeams.articles.domain.ArchivedArticleTextInfo
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage
import org.xbery.artbeams.common.repository.AbstractRecordFetcher
import org.xbery.artbeams.jooq.schema.tables.records.ArticlesArchiveRecord
import org.xbery.artbeams.jooq.schema.tables.references.ARTICLES_ARCHIVE

/**
 * Archive of article texts. Rows are immutable.
 * Reason: It does not extend AbstractMappingRepository, which offers update and delete.
 * @author Radek Beran
 */
@Repository
class ArticleArchiveRepository(
    override val dsl: DSLContext
) : AbstractRecordFetcher<ArticlesArchiveRecord> {
    override val table: Table<ArticlesArchiveRecord> = ARTICLES_ARCHIVE

    fun add(text: ArchivedArticleText) {
        val insertedCount = dsl
            .insertInto(ARTICLES_ARCHIVE)
            .set(ARTICLES_ARCHIVE.ID, text.info.id)
            .set(ARTICLES_ARCHIVE.ARTICLE_ID, text.info.articleId)
            .set(ARTICLES_ARCHIVE.BODY_EDITED, text.bodyEdited)
            .set(ARTICLES_ARCHIVE.EDITOR, text.info.editor)
            .set(ARTICLES_ARCHIVE.VALID_FROM, text.info.validFrom)
            .set(ARTICLES_ARCHIVE.VALID_TO, text.info.validTo)
            .set(ARTICLES_ARCHIVE.AUTHOR_ID, text.info.authorId)
            .set(ARTICLES_ARCHIVE.REPLACED_BY, text.info.replacedBy)
            .execute()
        check(insertedCount == 1) { "Article text not archived" }
    }

    /** Returns versions of the article from the newest one, without their texts. */
    fun findByArticleId(articleId: String, pagination: Pagination): ResultPage<ArchivedArticleTextInfo> = findByCriteria(
        INFO_FIELDS,
        ARTICLES_ARCHIVE.ARTICLE_ID.eq(articleId),
        ARTICLES_ARCHIVE.VALID_TO.desc(),
        pagination
    ) { record: Record -> mapInfo(record) }

    fun existsForArticle(articleId: String): Boolean =
        dsl.fetchExists(ARTICLES_ARCHIVE, ARTICLES_ARCHIVE.ARTICLE_ID.eq(articleId))

    fun findVersion(articleId: String, versionId: String): ArchivedArticleText? = dsl
        .select(INFO_FIELDS + ARTICLES_ARCHIVE.BODY_EDITED)
        .from(ARTICLES_ARCHIVE)
        .where(ARTICLES_ARCHIVE.ID.eq(versionId))
        .and(ARTICLES_ARCHIVE.ARTICLE_ID.eq(articleId))
        .fetchOne { record -> ArchivedArticleText(mapInfo(record), requireNotNull(record[ARTICLES_ARCHIVE.BODY_EDITED])) }

    private fun mapInfo(record: Record) = ArchivedArticleTextInfo(
        id = requireNotNull(record[ARTICLES_ARCHIVE.ID]),
        articleId = requireNotNull(record[ARTICLES_ARCHIVE.ARTICLE_ID]),
        editor = record[ARTICLES_ARCHIVE.EDITOR],
        validFrom = record[ARTICLES_ARCHIVE.VALID_FROM],
        validTo = requireNotNull(record[ARTICLES_ARCHIVE.VALID_TO]),
        authorId = record[ARTICLES_ARCHIVE.AUTHOR_ID],
        replacedBy = requireNotNull(record[ARTICLES_ARCHIVE.REPLACED_BY]),
        size = requireNotNull(record[SIZE])
    )

    companion object {
        private val SIZE = DSL.length(ARTICLES_ARCHIVE.BODY_EDITED).`as`("size")
        private val INFO_FIELDS = listOf(
            ARTICLES_ARCHIVE.ID,
            ARTICLES_ARCHIVE.ARTICLE_ID,
            ARTICLES_ARCHIVE.EDITOR,
            ARTICLES_ARCHIVE.VALID_FROM,
            ARTICLES_ARCHIVE.VALID_TO,
            ARTICLES_ARCHIVE.AUTHOR_ID,
            ARTICLES_ARCHIVE.REPLACED_BY,
            SIZE
        )
    }
}
