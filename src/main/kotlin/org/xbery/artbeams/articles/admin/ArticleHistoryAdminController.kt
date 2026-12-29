package org.xbery.artbeams.articles.admin

import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.mvc.support.RedirectAttributes
import org.xbery.artbeams.articles.service.ArticleHistoryService
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.articles.service.ArticleTextComparator
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.error.NotFoundException
import org.xbery.artbeams.common.overview.Pagination
import jakarta.servlet.http.HttpServletRequest

/**
 * History of article texts: list of versions, comparison with the current text and restore.
 * Only for administrators, see SecurityConfig (redactors have access only to listed URLs of articles).
 * @author Radek Beran
 */
@Controller
@RequestMapping("/admin/articles/{articleId}/history")
class ArticleHistoryAdminController(
    private val articleService: ArticleService,
    private val articleHistoryService: ArticleHistoryService,
    common: ControllerComponents
) : BaseController(common) {
    @GetMapping
    fun list(
        @PathVariable articleId: String,
        @RequestParam("offset", defaultValue = "0") offset: Int,
        @RequestParam("limit", defaultValue = "20") limit: Int,
        request: HttpServletRequest
    ): Any = tryOrErrorResponse(request) {
        val article = articleService.findEditedArticle(articleId, false, requestToOperationCtx(request))
        val resultPage = articleHistoryService.findVersions(articleId, Pagination(offset, limit))
        val model = createModel(
            request,
            "article" to article,
            "resultPage" to resultPage,
            "logins" to articleHistoryService.findUserLogins(resultPage.records)
        )
        ModelAndView("$TPL_BASE_PATH/articleHistory", model)
    }

    @GetMapping("/{versionId}")
    fun detail(@PathVariable articleId: String, @PathVariable versionId: String, request: HttpServletRequest): Any =
        tryOrErrorResponse(request) {
            val article = articleService.findEditedArticle(articleId, false, requestToOperationCtx(request))
            val version = articleHistoryService.requireVersion(articleId, versionId)
            val model = createModel(
                request,
                "article" to article,
                "version" to version,
                "comparison" to ArticleTextComparator.compare(version.bodyEdited, article.bodyEdited),
                "logins" to articleHistoryService.findUserLogins(listOf(version.info))
            )
            ModelAndView("$TPL_BASE_PATH/articleHistoryVersion", model)
        }

    @PostMapping("/{versionId}/restore")
    fun restore(
        @PathVariable articleId: String,
        @PathVariable versionId: String,
        request: HttpServletRequest,
        attributes: RedirectAttributes
    ): Any = tryOrErrorResponse(request) {
        try {
            articleService.restoreArticleText(articleId, versionId, requestToOperationCtx(request))
            attributes.addFlashAttribute("infoMessage", "The version was restored.")
            // Reason: the parameter prevents an update of the restored text with external data (Google Docs, Evernote).
            redirect("/admin/articles/$articleId/edit?${ArticleAdminController.PARAM_SAVE_WITHIN_EDITOR}=1")
        } catch (ex: NotFoundException) {
            throw ex
        } catch (ex: Exception) {
            // Reason: the text is stored before the external document is updated, so the comparison shows what is really stored.
            logger.error("Restore of version $versionId of article $articleId finished with error", ex)
            attributes.addFlashAttribute(
                "errorMessage",
                "Restore finished with an error. Check the current text below and repeat the restore, otherwise the text of the paired " +
                    "external document can replace the restored one. ${ex.message}"
            )
            redirect("/admin/articles/$articleId/history/$versionId")
        }
    }

    companion object {
        private const val TPL_BASE_PATH = "admin/articles"
    }
}
