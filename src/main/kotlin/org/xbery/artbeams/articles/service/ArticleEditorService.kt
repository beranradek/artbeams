package org.xbery.artbeams.articles.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.domain.EditedArticle
import org.xbery.artbeams.articles.repository.ArticleRepository
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.common.error.ForbiddenException
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage

/**
 * What an editor can do with articles, common for the web administration and for AI agents.
 * An administrator can edit all articles. A redactor can only write drafts and cannot publish or pair them with external documents.
 * @author Radek Beran
 */
@Service
class ArticleEditorService(
    private val articleService: ArticleService,
    private val articleRepository: ArticleRepository
) {
    fun findArticles(pagination: Pagination, isAdmin: Boolean): ResultPage<Article> =
        if (isAdmin) articleService.findArticles(pagination) else articleService.findDraftArticles(pagination)

    fun findEdited(id: String, updateWithExternalData: Boolean, isAdmin: Boolean, ctx: OperationCtx): EditedArticle {
        // Reason: the permission is checked before the text is updated with external data.
        val edited = articleService.findEditedArticle(id, false, ctx)
        requireCanEdit(edited.draft, isAdmin)
        return if (updateWithExternalData && isAdmin) articleService.findEditedArticle(id, true, ctx) else edited
    }

    /** Finds an article that the editor can edit, with its technical attributes. */
    fun requireArticle(id: String, isAdmin: Boolean): Article = articleRepository.requireById(id).also { requireCanEdit(it.draft, isAdmin) }

    /** The article as it is in the database now, a new one is found by its slug. */
    fun findStored(edited: EditedArticle): Article? =
        if (edited.id == AssetAttributes.EMPTY_ID) articleRepository.findBySlug(edited.slug) else articleRepository.requireById(edited.id)

    fun requireCanEdit(id: String, isAdmin: Boolean, ctx: OperationCtx) {
        if (!isAdmin) requireCanEdit(articleService.findEditedArticle(id, false, ctx).draft, isAdmin)
    }

    /** Returns the article as the editor can save it, or refuses it. */
    fun restrictToPermissions(edited: EditedArticle, isAdmin: Boolean, ctx: OperationCtx): EditedArticle {
        if (isAdmin) return edited
        if (edited.id != AssetAttributes.EMPTY_ID) requireCanEdit(edited.id, isAdmin, ctx)
        return edited.copy(draft = true, externalId = null)
    }

    private fun requireCanEdit(isDraft: Boolean, isAdmin: Boolean) {
        if (!isAdmin && !isDraft) throw ForbiddenException("Redactor can work only with drafts of articles")
    }
}
