package org.xbery.artbeams.articles.admin

import com.fasterxml.jackson.annotation.JsonProperty
import net.formio.FormData
import net.formio.validation.ValidationResult
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleBlocksService
import org.xbery.artbeams.blocks.domain.BLOCKS_EDITOR
import org.xbery.artbeams.blocks.domain.BlockItem
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.blocks.service.BlockSamples
import org.xbery.artbeams.comments.domain.Comment
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.json.ObjectMappers
import org.xbery.artbeams.mailing.controller.SubscriptionForm
import org.xbery.artbeams.mailing.controller.SubscriptionFormData
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.salespages.controller.ReleaseNotificationForm
import org.xbery.artbeams.salespages.domain.OfferState
import org.xbery.artbeams.salespages.service.SalesPageService
import org.xbery.artbeams.salespages.service.SalesPlaceholders
import org.xbery.artbeams.web.filter.ContentSecurityPolicyHeaderWriter
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse

/**
 * Preview of a text with blocks that is not saved yet, made by templates of public pages. Nothing is stored.
 * @author Radek Beran
 */
@Controller
@RequestMapping("/admin/articles")
class ArticlePreviewController(
    private val articleBlocksService: ArticleBlocksService,
    private val salesPageService: SalesPageService,
    private val blockSamples: BlockSamples,
    common: ControllerComponents
) : BaseController(common) {

    /** Returns the page and problems of the text for the editor. */
    @PostMapping("/preview", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun preview(
        request: HttpServletRequest,
        @RequestParam slug: String,
        @RequestParam title: String,
        @RequestParam text: String,
        @RequestParam(required = false) state: OfferState?,
        @RequestParam(defaultValue = "false") showOnBlog: Boolean
    ): ResponseEntity<String> {
        if (ArticleBlocksService.isTooLong(text)) return json(PreviewError(TOO_LONG_MESSAGE), ResponseEntity.badRequest())
        val product = articleBlocksService.findProduct(slug)
        return json(
            Preview(
                html = renderToString(createPage(request, product, title, text, state, showOnBlog)),
                problems = articleBlocksService.validate(text, product),
                isProductPage = product != null,
                state = product?.let { shownState(it, state) }
            ),
            ResponseEntity.ok()
        )
    }

    /** Shows the same page alone, with the same security policy as a public page. */
    @PostMapping("/preview/page", produces = [MediaType.TEXT_HTML_VALUE])
    fun previewPage(
        request: HttpServletRequest,
        response: HttpServletResponse,
        @RequestParam slug: String,
        @RequestParam title: String,
        @RequestParam text: String,
        @RequestParam(required = false) state: OfferState?,
        @RequestParam(defaultValue = "false") showOnBlog: Boolean
    ): Any = tryOrErrorResponse(request) {
        require(!ArticleBlocksService.isTooLong(text)) { TOO_LONG_MESSAGE }
        val page = createPage(request, articleBlocksService.findProduct(slug), title, text, state, showOnBlog)
        response.setHeader(ContentSecurityPolicyHeaderWriter.CSP_HEADER_NAME, ContentSecurityPolicyHeaderWriter.publicPolicy(page.model["_cspNonce"]))
        page
    }

    @GetMapping("/blocks-help", produces = [MediaType.TEXT_HTML_VALUE])
    fun help(request: HttpServletRequest): Any = ModelAndView(
        "admin/articles/blocksHelp",
        createModel(
            request,
            "samples" to blockSamples.samples,
            "icons" to BlockItem.ICONS.toList(),
            "placeholders" to SalesPlaceholders.NAMES.toList()
        )
    )

    private fun createPage(
        request: HttpServletRequest,
        product: Product?,
        title: String,
        text: String,
        state: OfferState?,
        showOnBlog: Boolean
    ): ModelAndView {
        val article = Article.Empty.copy(slug = product?.slug.orEmpty(), title = title, editor = BLOCKS_EDITOR, showOnBlog = showOnBlog)
        val page = if (product == null) {
            ModelAndView(
                "article",
                createModel(
                    request,
                    "article" to article.copy(body = articleBlocksService.toHtml(text, "")),
                    "comments" to emptyList<Comment>()
                )
            )
        } else {
            val faqs = salesPageService.findFaqs(product)
            ModelAndView(
                "salespages/salesPage",
                createModel(
                    request,
                    "article" to article,
                    "product" to product,
                    "faqs" to faqs,
                    "salesPage" to salesPageService.createPage(product, text, faqs.isNotEmpty(), shownState(product, state)),
                    ReleaseNotificationForm.MODEL_NAME to ReleaseNotificationForm.empty(),
                    "subscriptionFormMapping" to SubscriptionForm.definition.fill(FormData(SubscriptionFormData.Empty, ValidationResult.empty))
                )
            )
        }
        // Reason: a preview is not a visit.
        page.model.remove("_gaTrackingId")
        // Reason: templates of forms need the token also when the page is rendered to a text, without the servlet view.
        page.model["_csrf"] = request.getAttribute("_csrf")
        return page
    }

    /** A free product has only one state. */
    private fun shownState(product: Product, chosen: OfferState?): OfferState =
        OfferState.of(product).let { if (it == OfferState.FREE) it else chosen ?: it }

    private fun json(body: Any, response: ResponseEntity.BodyBuilder): ResponseEntity<String> =
        response.contentType(MediaType.APPLICATION_JSON).body(ObjectMappers.DEFAULT_MAPPER.writeValueAsString(body))

    private class Preview(
        val html: String,
        val problems: List<BlockProblem>,
        @get:JsonProperty("isProductPage") val isProductPage: Boolean,
        val state: OfferState?
    )

    private class PreviewError(
        val error: String
    )

    private companion object {
        const val TOO_LONG_MESSAGE = "The text is too long for the preview, it can have ${ArticleBlocksService.MAX_TEXT_LENGTH} characters."
    }
}
