package org.xbery.artbeams.articles.repository

import org.jooq.*
import org.springframework.stereotype.Repository
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.domain.ArticleText
import org.xbery.artbeams.articles.repository.mapper.ArticleMapper
import org.xbery.artbeams.articles.repository.mapper.ArticleUnmapper
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.assets.domain.Validity
import org.xbery.artbeams.common.assets.repository.AssetRepository
import org.xbery.artbeams.common.error.requireFound
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage
import org.xbery.artbeams.jooq.schema.tables.records.ArticlesRecord
import org.xbery.artbeams.jooq.schema.tables.references.ARTICLES
import org.xbery.artbeams.jooq.schema.tables.references.ARTICLE_CATEGORY
import java.time.Instant

/**
 * Article repository.
 * @author Radek Beran
 */
@Repository
class ArticleRepository(
    override val dsl: DSLContext,
    override val mapper: ArticleMapper,
    override val unmapper: ArticleUnmapper
) : AssetRepository<Article, ArticlesRecord>(
        dsl,
        mapper,
        unmapper
    ) {
    override val table: Table<ArticlesRecord> = ARTICLES
    override val idField: Field<String?> = ARTICLES.ID

    fun findArticles(pagination: Pagination): ResultPage<Article> =
        findByCriteria(
            INFO_ATTRIBUTES,
            null,
            ARTICLES.MODIFIED.desc(),
            pagination,
            articleInfoMapper()
        )

    fun findDraftArticles(pagination: Pagination): ResultPage<Article> =
        findByCriteria(
            INFO_ATTRIBUTES,
            ARTICLES.DRAFT.isTrue,
            ARTICLES.MODIFIED.desc(),
            pagination,
            articleInfoMapper()
        )

    fun findLatest(limit: Int): List<Article> {
        val validityDate = Instant.now()
        val whereCondition =
            validityCondition(validityDate)
                .and(ARTICLES.SHOW_ON_BLOG.isTrue)
                .and(ARTICLES.DRAFT.isFalse)
                .and(ARTICLES.COURSE_ID.isNull)
        return findByCriteriaWithLimit(
            INFO_ATTRIBUTES,
            whereCondition,
            defaultOrdering(),
            limit,
            articleInfoMapper()
        )
    }

    fun findByCategoryId(categoryId: String, limit: Int): List<Article> {
        val validityDate = Instant.now()
        val whereCondition =
            ARTICLES.ID
                .`in`(
                    dsl
                        .select(ARTICLE_CATEGORY.ARTICLE_ID)
                        .from(ARTICLE_CATEGORY)
                        .where(ARTICLE_CATEGORY.CATEGORY_ID.eq(categoryId))
                ).and(validityCondition(validityDate))
                .and(ARTICLES.SHOW_ON_BLOG.isTrue)
                .and(ARTICLES.DRAFT.isFalse)
                .and(ARTICLES.COURSE_ID.isNull)
        return findByCriteriaWithLimit(
            INFO_ATTRIBUTES,
            whereCondition,
            defaultOrdering(),
            limit,
            articleInfoMapper()
        )
    }

    fun findBySlug(slug: String): Article? =
        dsl
            .selectFrom(table)
            .where(
                ARTICLES.SLUG
                    .eq(slug)
                    .and(validityCondition(Instant.now()))
                    .and(ARTICLES.COURSE_ID.isNull)
            ).fetchOne(mapper)

    fun findBySlugPublic(slug: String): Article? =
        dsl
            .selectFrom(table)
            .where(
                ARTICLES.SLUG
                    .eq(slug)
                    .and(validityCondition(Instant.now()))
                    .and(ARTICLES.DRAFT.isFalse)
                    .and(ARTICLES.COURSE_ID.isNull)
            ).fetchOne(mapper)

    /** Whether an article with the slug is public now, or will be from its start of the publication. */
    fun existsPublicOrScheduled(slug: String): Boolean =
        dsl.fetchExists(
            table,
            ARTICLES.SLUG
                .eq(slug)
                .and(ARTICLES.DRAFT.isFalse)
                .and(ARTICLES.COURSE_ID.isNull)
                .and(ARTICLES.VALID_TO.isNull.or(ARTICLES.VALID_TO.greaterOrEqual(Instant.now())))
        )

    fun findByQuery(query: String, limit: Int): List<Article> {
        if (query.trim().isEmpty()) {
            return emptyList()
        }
        val validityDate = Instant.now()
        val whereCondition: Condition =
            validityCondition(validityDate)
                .and(
                    ARTICLES.TITLE
                        .containsIgnoreCase(query)
                        .or(ARTICLES.PEREX.containsIgnoreCase(query))
                        .or(ARTICLES.BODY.containsIgnoreCase(query))
                ).and(ARTICLES.COURSE_ID.isNull)
        return findByCriteriaWithLimit(
            INFO_ATTRIBUTES,
            whereCondition,
            defaultOrdering(),
            limit,
            articleInfoMapper()
        )
    }

    /**
     * Searches articles within a specific course. Unlike findByQuery this method
     * targets articles that belong to the given course (ARTICLES.COURSE_ID = courseId).
     *
     * API Docs / Notes:
     * - Mirrors findByQuery but replaces the ARTICLES.COURSE_ID.isNull condition
     *   with ARTICLES.COURSE_ID.eq(courseId) so course-bound articles are
     *   included in the results.
     * - Drafts are not included, the results are shown to members.
     */
    fun findByQueryForCourse(courseId: String, query: String, limit: Int): List<Article> {
        if (query.trim().isEmpty()) {
            return emptyList()
        }
        val validityDate = Instant.now()
        val whereCondition: Condition =
            validityCondition(validityDate)
                .and(
                    ARTICLES.TITLE
                        .containsIgnoreCase(query)
                        .or(ARTICLES.PEREX.containsIgnoreCase(query))
                        .or(ARTICLES.BODY.containsIgnoreCase(query))
                ).and(ARTICLES.COURSE_ID.eq(courseId))
                .and(ARTICLES.DRAFT.isFalse)
        return findByCriteriaWithLimit(
            INFO_ATTRIBUTES,
            whereCondition,
            defaultOrdering(),
            limit,
            articleInfoMapper()
        )
    }

    /**
     * Returns the current text of the article and locks the article until the end of the transaction.
     * Reason: a parallel update could otherwise replace the text by another one that would not be archived.
     */
    fun requireTextForUpdate(id: String): ArticleText = requireFound(
        dsl
            .select(ARTICLES.BODY_EDITED, ARTICLES.EDITOR, ARTICLES.BODY_EDITED_TIME, ARTICLES.BODY_EDITED_BY)
            .from(table)
            .where(ARTICLES.ID.eq(id))
            .forUpdate()
            .fetchOne { record ->
                ArticleText(
                    bodyEdited = record[ARTICLES.BODY_EDITED].orEmpty(),
                    editor = record[ARTICLES.EDITOR],
                    changed = record[ARTICLES.BODY_EDITED_TIME],
                    changedBy = record[ARTICLES.BODY_EDITED_BY]
                )
            }
    ) { "Article $id was not found" }

    /** Stores the time and author of the last change of the text (bodyEdited). */
    fun updateTextChange(id: String, changed: Instant, changedBy: String) {
        dsl
            .update(table)
            .set(ARTICLES.BODY_EDITED_TIME, changed)
            .set(ARTICLES.BODY_EDITED_BY, changedBy)
            .where(ARTICLES.ID.eq(id))
            .execute()
    }

    fun findArticlesWithExternalIds(): List<Article> =
        dsl
            .selectFrom(table)
            .where(ARTICLES.EXTERNAL_ID.isNotNull)
            .fetch(mapper)

    private fun articleInfoMapper() = { record: Record ->
        Article(
            common = AssetAttributes(
                id = requireNotNull(record[ARTICLES.ID]),
                created = requireNotNull(record[ARTICLES.CREATED]),
                createdBy = requireNotNull(record[ARTICLES.CREATED_BY]),
                modified = requireNotNull(record[ARTICLES.MODIFIED]),
                modifiedBy = requireNotNull(record[ARTICLES.MODIFIED_BY])
            ),
            validity = Validity(
                validFrom = requireNotNull(record[ARTICLES.VALID_FROM]),
                validTo = record[ARTICLES.VALID_TO]
            ),
            slug = requireNotNull(record[ARTICLES.SLUG]),
            title = requireNotNull(record[ARTICLES.TITLE]),
            image = record[ARTICLES.IMAGE],
            perex = requireNotNull(record[ARTICLES.PEREX]),
            externalId = null,
            bodyEdited = "",
            body = "",
            keywords = record[ARTICLES.KEYWORDS].orEmpty(),
            showOnBlog = record[ARTICLES.SHOW_ON_BLOG] == true,
            draft = record[ARTICLES.DRAFT] == true,
            editor = "",
            courseId = record[ARTICLES.COURSE_ID],
            moduleId = record[ARTICLES.MODULE_ID]
        )
    }

    protected fun validityCondition(validityDate: Instant) =
        ARTICLES.VALID_FROM
            .lessOrEqual(validityDate)
            .and(
                ARTICLES.VALID_TO.isNull
                    .or(ARTICLES.VALID_TO.greaterOrEqual(validityDate))
            )

    protected fun defaultOrdering() = ARTICLES.VALID_FROM.desc()

    companion object {
        val INFO_ATTRIBUTES = listOf(
            ARTICLES.ID,
            ARTICLES.VALID_FROM,
            ARTICLES.VALID_TO,
            ARTICLES.CREATED,
            ARTICLES.CREATED_BY,
            ARTICLES.MODIFIED,
            ARTICLES.MODIFIED_BY,
            ARTICLES.SLUG,
            ARTICLES.TITLE,
            ARTICLES.IMAGE,
            ARTICLES.PEREX,
            ARTICLES.KEYWORDS,
            ARTICLES.SHOW_ON_BLOG,
            ARTICLES.DRAFT,
            ARTICLES.COURSE_ID,
            ARTICLES.MODULE_ID
        )
    }
}
