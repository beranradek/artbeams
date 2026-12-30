package org.xbery.artbeams.articles.service

import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.domain.EditedArticle
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage

/**
 * Service operations with articles.
 *
 * @author Radek Beran
 */
interface ArticleService {
    fun findArticles(pagination: Pagination): ResultPage<Article>

    fun findDraftArticles(pagination: Pagination): ResultPage<Article>

    /** @param alwaysArchiveText true to archive the replaced text also when it is new, see [ArticleUpdateService.update] */
    fun saveArticle(edited: EditedArticle, ctx: OperationCtx, alwaysArchiveText: Boolean = false): Article?

    /**
     * Replaces the text of the article by its archived version, as a normal save of the article does.
     * The current text is always archived, also when it is new.
     */
    fun restoreArticleText(articleId: String, versionId: String, ctx: OperationCtx): Article?

    /**
     * Loads edited article.
     *
     * @param id article id
     * @param updateWithExternalData true if article with possible external identifier should be updated with external data during the loading
     * @param ctx context with the user who becomes the author of a text updated with external data
     * @throws UnauthorizedException if user is not authorized to access Google documents or authorization has expired
     */
    fun findEditedArticle(id: String, updateWithExternalData: Boolean, ctx: OperationCtx): EditedArticle

    /** Whether the paired external document has another text than the article. The article is not changed. */
    fun hasOtherExternalText(article: Article): Boolean

    fun findBySlug(slug: String): Article?

    /** Public-facing lookup. Must never return draft articles. */
    fun findBySlugPublic(slug: String): Article?

    fun findLatest(limit: Int): List<Article>

    fun findByCategoryId(categoryId: String, limit: Int): List<Article>

    fun findByQuery(query: String, limit: Int): List<Article>

    fun deleteArticle(id: String, ctx: OperationCtx): Boolean
}
