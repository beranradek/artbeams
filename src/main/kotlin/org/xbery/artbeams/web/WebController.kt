package org.xbery.artbeams.web

import net.formio.FormData
import net.formio.FormMapping
import net.formio.validation.ValidationResult
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.view.RedirectView
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.categories.service.CategoryService
import org.xbery.artbeams.comments.controller.CommentController
import org.xbery.artbeams.comments.controller.CommentForm
import org.xbery.artbeams.comments.domain.Comment
import org.xbery.artbeams.comments.domain.EditedComment
import org.xbery.artbeams.comments.service.CommentService
import org.xbery.artbeams.common.access.domain.EntityKey
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.seo.SeznamWebmaster
import org.xbery.artbeams.common.seo.SiteIdentity
import org.xbery.artbeams.common.seo.StructuredDataGenerator
import org.xbery.artbeams.faq.domain.FaqEntityType
import org.xbery.artbeams.faq.domain.FaqEntry
import org.xbery.artbeams.faq.service.FaqService
import org.xbery.artbeams.mailing.controller.SubscriptionForm
import org.xbery.artbeams.mailing.controller.SubscriptionFormData
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.search.service.SearchService
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Semaphore
import jakarta.servlet.http.HttpServletRequest

/**
 * Common web routes.
 * @author Radek Beran
 */
@Controller
class WebController(
    val articleService: ArticleService,
    private val categoryService: CategoryService,
    val commentService: CommentService,
    private val courseService: org.xbery.artbeams.courses.service.CourseService,
    val controllerComponents: ControllerComponents,
    private val searchService: SearchService,
    private val faqService: FaqService,
    private val productService: ProductService
) : BaseController(controllerComponents) {

    private val articlesPerPageLimit: Int = 20
    private val searchLimit: Int = 50
    private val latestArticlesSidebarLimit: Int = 5
    private val searchSemaphore = Semaphore(3, true)

    @GetMapping("/")
    fun homepage(request: HttpServletRequest): Any {
        // val fArticles = CompletableFuture.supplyAsync {
        // articleService.findLatest(articlesPerPageLimit) }
        // val fUserAccessReport =
        //    CompletableFuture.supplyAsync {
        // controllerComponents.userAccessService.getUserAccessReport(request) }
        // Stream.of(fArticles, fUserAccessReport).map(CompletableFuture::join)
        // CompletableFuture.allOf(fArticles, fUserAccessReport).join()

        val articles = articleService.findLatest(articlesPerPageLimit)
        val userAccessReport = controllerComponents.userAccessService.getUserAccessReport(request)

        // Generate website structured data for homepage
        val siteUrl = getUrlBase(request)
        val xlat = controllerComponents.localisationRepository.getEntries()
        val identity = SiteIdentity(siteUrl, xlat)
        val siteDescription = xlat["website.description"] ?: ""

        val websiteJsonLd =
            StructuredDataGenerator.generateWebsiteJsonLd(
                siteName = identity.siteName,
                siteUrl = siteUrl,
                description = siteDescription,
                searchUrl = "/search?query={search_term_string}"
            )

        val faqs = faqService.findByEntity(FaqEntityType.HOMEPAGE, FaqEntry.HOMEPAGE_ENTITY_ID)
        val faqJsonLd =
            if (faqs.isNotEmpty()) {
                StructuredDataGenerator.generateFaqJsonLd(faqs.map { it.question to it.answer })
            } else {
                null
            }

        val seznamVerification = controllerComponents.configService.findByKey(SeznamWebmaster.VERIFICATION_CONFIG_KEY)

        val model =
            createBlogModel(
                request,
                FormData(SubscriptionFormData.Empty, ValidationResult.empty),
                "seznamVerificationCode" to SeznamWebmaster.verificationCode(seznamVerification?.entryValue),
                "articles" to articles,
                "showHeadline" to true,
                "userAccessReport" to userAccessReport,
                "websiteJsonLd" to websiteJsonLd,
                "identityJsonLd" to identity.toJsonLd(),
                "faqs" to faqs,
                "faqJsonLd" to faqJsonLd
            )
        return ModelAndView("homepage", model)
    }

    @GetMapping("/kategorie/{slug}")
    fun category(request: HttpServletRequest, @PathVariable slug: String?): Any = if (slug != null) {
        val category = categoryService.findBySlug(slug)
        if (category != null) {
            val articles = articleService.findByCategoryId(category.id, articlesPerPageLimit)
            val siteUrl = getUrlBase(request).trimEnd('/')
            val siteName = controllerComponents.localisationRepository.getEntries()["website.name"] ?: "ArtBeams"
            val breadcrumbJsonLd =
                StructuredDataGenerator.generateBreadcrumbJsonLd(
                    listOf(
                        Pair(siteName, siteUrl),
                        Pair(category.title, "$siteUrl/kategorie/${category.slug}")
                    )
                )
            val model =
                createBlogModel(
                    request,
                    FormData(SubscriptionFormData.Empty, ValidationResult.empty),
                    "category" to category,
                    "articles" to articles,
                    "breadcrumbJsonLd" to breadcrumbJsonLd
                )
            ModelAndView("category", model)
        } else {
            notFound(request)
        }
    } else {
        notFound(request)
    }

    /** GET article detail. */
    @GetMapping(value = ["/{slug}", "/a/{slug}"])
    fun article(request: HttpServletRequest, @PathVariable slug: String?): Any {
        if (slug == null) {
            return notFound(request)
        }
        val isAlias = request.requestURI.startsWith("/a/")
        val article = if (isAlias) articleService.findBySlug(slug) else articleService.findBySlugPublic(slug)
        if (article == null) {
            return notFound(request)
        }

        // If this is alias path, enforce that drafts are not exposed and course access is checked
        if (isAlias) {
            if (article.draft) {
                return notFound(request)
            }
            val loggedUser = controllerComponents.getLoggedUser(request)
            if (article.courseId != null) {
                // If user not logged or does not have access to the course, return 404
                if (loggedUser == null) {
                    return notFound(request)
                }
                val courses = courseService.findCoursesForUser(loggedUser.common.id)
                if (courses.none { it.id == article.courseId }) {
                    return notFound(request)
                }
            }
        }

        // Reason: Text of a product detail page is stored as an article with the slug of the product.
        // The redirect keeps all old links working and leaves only one URL with this text for search engines.
        if (article.courseId == null && productService.findBySlug(article.slug) != null) {
            return permanentRedirect(request, "/produkt/${article.slug}")
        }

        val entityKey = EntityKey.fromClassAndId(Article::class.java, article.id)
        val fUserAccessReport =
            CompletableFuture.supplyAsync {
                controllerComponents.userAccessService.saveUserAccess(
                    entityKey,
                    request
                )
            }
        val fCountOfVisits =
            CompletableFuture.supplyAsync {
                controllerComponents.userAccessService.findCountOfVisits(entityKey)
            }
        val fCommentsWithForm =
            CompletableFuture.supplyAsync {
                if (article.showOnBlog) {
                    val newComment =
                        Comment.EMPTY.toEdited().copy(entityId = article.id)
                    val comments = commentService.findApprovedByEntityId(article.id)
                    val commentForm =
                        commentFormDef.fill(
                            FormData(newComment, ValidationResult.empty)
                        )
                    Pair<List<Comment>, FormMapping<EditedComment>?>(
                        comments,
                        commentForm
                    )
                } else {
                    Pair<List<Comment>, FormMapping<EditedComment>?>(listOf(), null)
                }
            }
        val fArticleCategories =
            CompletableFuture.supplyAsync {
                // Cached method - categories per article are cached efficiently
                categoryService.findCategoriesByArticleId(article.id)
            }
        CompletableFuture
            .allOf(
                fUserAccessReport,
                fCountOfVisits,
                fCommentsWithForm,
                fArticleCategories
            ).join()
        val commentsWithForm = fCommentsWithForm.get()
        val articleCategories = fArticleCategories.get()

        // Generate structured data for GEO/SEO
        val siteUrl = getUrlBase(request)
        val identity = SiteIdentity(siteUrl, controllerComponents.localisationRepository.getEntries())
        val profilePage = "/${article.slug}" == SiteIdentity.AUTHOR_PAGE_URL
        val articleJsonLd =
            if (profilePage) {
                identity.profilePageJsonLd(article.title, article.common.created.toString(), article.common.modified.toString())
            } else {
                StructuredDataGenerator.generateArticleJsonLd(article, articleCategories, siteUrl, identity)
            }

        // Generate breadcrumb structured data
        val breadcrumbItems = mutableListOf<Pair<String, String>>()
        breadcrumbItems.add(Pair(identity.siteName, siteUrl))
        if (articleCategories.isNotEmpty()) {
            val primaryCategory = articleCategories.first()
            breadcrumbItems.add(
                Pair(
                    primaryCategory.title,
                    "$siteUrl/kategorie/${primaryCategory.slug}"
                )
            )
        }
        breadcrumbItems.add(Pair(article.title, "$siteUrl/${article.slug}"))
        val breadcrumbJsonLd =
            StructuredDataGenerator.generateBreadcrumbJsonLd(breadcrumbItems)

        val faqs = faqService.findByEntity(FaqEntityType.ARTICLE, article.id)
        val faqJsonLd =
            if (faqs.isNotEmpty()) {
                StructuredDataGenerator.generateFaqJsonLd(faqs.map { it.question to it.answer })
            } else {
                null
            }

        val model =
            createBlogModel(
                request,
                FormData(SubscriptionFormData.Empty, ValidationResult.empty),
                "article" to article,
                "articleCategories" to articleCategories,
                "comments" to commentsWithForm.first,
                CommentController.TPL_PARAM_COMMENT_FORM to commentsWithForm.second,
                "userAccessReport" to fUserAccessReport.get(),
                "countOfVisits" to fCountOfVisits.get(),
                "articleJsonLd" to articleJsonLd,
                "profilePage" to true.takeIf { profilePage },
                "breadcrumbJsonLd" to breadcrumbJsonLd,
                "faqs" to faqs,
                "faqJsonLd" to faqJsonLd
            )
        return ModelAndView("article", model)
    }

    @GetMapping("/search")
    fun search(request: HttpServletRequest): Any {
        val query = request.getParameter("query").orEmpty()
        val normalizedQuery = query.trim()
        if (normalizedQuery.length < 2) {
            val model =
                createBlogModel(
                    request,
                    FormData(SubscriptionFormData.Empty, ValidationResult.empty),
                    "title" to SEARCH_TITLE,
                    "query" to query,
                    "articles" to emptyList<Any>(),
                    "categories" to emptyList<Any>(),
                    "products" to emptyList<Any>(),
                    "totalResults" to 0
                )
            return ModelAndView("search", model)
        }

        if (!searchSemaphore.tryAcquire()) {
            return ModelAndView(
                "searchOverloaded",
                createBlogModel(
                    request,
                    FormData(SubscriptionFormData.Empty, ValidationResult.empty)
                )
            )
        }
        try {
            val results = searchService.search(normalizedQuery, searchLimit)

            val articles = results.filter { it.entityType == org.xbery.artbeams.search.domain.EntityType.ARTICLE }
            val categories = results.filter { it.entityType == org.xbery.artbeams.search.domain.EntityType.CATEGORY }
            val products = results.filter { it.entityType == org.xbery.artbeams.search.domain.EntityType.PRODUCT }

            val model =
                createBlogModel(
                    request,
                    FormData(SubscriptionFormData.Empty, ValidationResult.empty),
                    "title" to SEARCH_TITLE,
                    "query" to query,
                    "articles" to articles,
                    "categories" to categories,
                    "products" to products,
                    "totalResults" to results.size
                )
            return ModelAndView("search", model)
        } finally {
            searchSemaphore.release()
        }
    }

    private fun permanentRedirect(request: HttpServletRequest, path: String): RedirectView =
        RedirectView(path + request.queryString?.let { "?$it" }.orEmpty(), true).apply {
            setStatusCode(HttpStatus.MOVED_PERMANENTLY)
            setExpandUriTemplateVariables(false)
        }

    private fun createBlogModel(
        request: HttpServletRequest,
        subscriptionFormData: FormData<SubscriptionFormData>,
        vararg args: Pair<String, Any?>
    ): Map<String, Any?> {
        val model = createModel(request, *args)
        return appendSidebarData(subscriptionFormData, model)
    }

    private fun appendSidebarData(
        subscriptionFormData: FormData<SubscriptionFormData>,
        model: MutableMap<String, Any?>
    ): MutableMap<String, Any?> {
        val fLatestArticles =
            CompletableFuture.supplyAsync {
                articleService.findLatest(latestArticlesSidebarLimit)
            }
        val fSidebarCategories = CompletableFuture.supplyAsync { categoryService.findCategories() }
        CompletableFuture.allOf(fLatestArticles, fSidebarCategories).join()
        model["latestArticles"] = fLatestArticles.get()
        model["sidebarCategories"] = fSidebarCategories.get()

        val subscriptionForm = subscriptionFormDef.fill(subscriptionFormData)
        model["subscriptionFormMapping"] = subscriptionForm
        return model
    }

    companion object {
        private const val SEARCH_TITLE = "Vyhledávání"
        val commentFormDef: FormMapping<EditedComment> = CommentForm.definition
        val subscriptionFormDef: FormMapping<SubscriptionFormData> = SubscriptionForm.definition
    }
}
