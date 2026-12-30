package org.xbery.artbeams.mcp.tools

import org.springframework.stereotype.Component
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.articles.domain.ArchivedArticleTextInfo
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.domain.EditedArticle
import org.xbery.artbeams.articles.service.ArticleBlocksService
import org.xbery.artbeams.articles.service.ArticleEditorService
import org.xbery.artbeams.articles.service.ArticleHistoryService
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.blocks.domain.BLOCKS_EDITOR
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.blocks.service.BlockSamples
import org.xbery.artbeams.categories.repository.CategoryRepository
import org.xbery.artbeams.common.markdown.MarkdownConverter
import org.xbery.artbeams.courses.repository.CourseRepository
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.server.ActiveContentGuard
import org.xbery.artbeams.mcp.server.AdminRequests
import org.xbery.artbeams.mcp.server.ChangeResult
import org.xbery.artbeams.mcp.server.ChangeTool
import org.xbery.artbeams.mcp.server.ChangedObject
import org.xbery.artbeams.mcp.server.McpTool
import org.xbery.artbeams.mcp.server.McpToolGroup
import org.xbery.artbeams.mcp.server.ReadTool
import org.xbery.artbeams.mcp.server.ToolCall
import org.xbery.artbeams.mcp.server.ToolInput
import org.xbery.artbeams.mcp.server.ToolInputException
import org.xbery.artbeams.mcp.server.toResult
import org.xbery.artbeams.users.domain.CommonRoles
import java.time.temporal.ChronoUnit
import java.util.Date

/**
 * Articles and the history of their texts. Rules for redactors are in [ArticleEditorService], the history is written by the same
 * save as in the web editor.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class ArticleTools(
    private val articleService: ArticleService,
    private val articleEditorService: ArticleEditorService,
    private val articleHistoryService: ArticleHistoryService,
    private val articleBlocksService: ArticleBlocksService,
    private val blockSamples: BlockSamples,
    private val categoryRepository: CategoryRepository,
    private val courseRepository: CourseRepository,
    private val markdownConverter: MarkdownConverter,
    private val activeContentGuard: ActiveContentGuard
) : McpToolGroup {
    override val tools: List<McpTool> = listOf(
        ReadTool(
            "article_list",
            "List articles",
            "Lists articles without their texts, the last changed first. A redactor sees only drafts.",
            McpScope.ARTICLES_READ,
            AdminRequests.ARTICLES,
            ToolInput {
                page()
                boolean(
                    "include_form_options",
                    "Also returns values for article_create and article_update: categories, courses with modules, and all blocks with samples " +
                        "for the format \"blocks\". Default false."
                )
            },
            ::list
        ),
        ReadTool(
            "article_get",
            "Read an article",
            "Returns all attributes of the article and its text in the format in which it is edited.",
            McpScope.ARTICLES_READ,
            AdminRequests.ARTICLE_EDIT,
            ToolInput { id("id", "Id of the article.") }
        ) { call -> toDetail(articleEditorService.requireArticle(call.arguments.requireString("id"), isAdmin(call)), call) },
        ReadTool(
            "article_history_list",
            "List former texts of an article",
            "Lists archived former texts of the article, without the texts. A text is archived when it is replaced " +
                "and it is at least 1 day old. In a public article each text replaced by an agent is archived.",
            McpScope.ARTICLES_READ,
            AdminRequests.ARTICLE_HISTORY,
            ToolInput {
                id("article_id", "Id of the article.")
                page()
            }
        ) { call ->
            val article = articleEditorService.requireArticle(call.arguments.requireString("article_id"), isAdmin(call))
            articleHistoryService.findVersions(article.id, call.pagination).toResult(::toVersion)
        },
        ReadTool(
            "article_history_get",
            "Read a former text of an article",
            "Returns one archived text. To restore it, save it by article_update.",
            McpScope.ARTICLES_READ,
            AdminRequests.ARTICLE_HISTORY_VERSION,
            ToolInput {
                id("article_id", "Id of the article.")
                id("version_id", "Id of the version from article_history_list.")
            }
        ) { call ->
            val article = articleEditorService.requireArticle(call.arguments.requireString("article_id"), isAdmin(call))
            val version = articleHistoryService.requireVersion(article.id, call.arguments.requireString("version_id"))
            toVersion(version.info) + ("body" to version.bodyEdited)
        },
        ChangeTool(
            "article_create",
            "Create an article",
            "Creates an article. It is always a draft, a user publishes it in the administration.",
            McpScope.ARTICLES_WRITE,
            AdminRequests.ARTICLE_SAVE,
            ToolInput { attributes(isNew = true) }
        ) { call ->
            save(Article.EmptyEdited.copy(showOnBlog = true, draft = true, validFrom = Date()), currentHtml = "", call, ActionType.CONTENT_CREATED)
        },
        ChangeTool(
            "article_update",
            "Change an article",
            "Changes the given attributes of an article, others stay. Read the article by article_get first. body replaces the whole text. " +
                "When draft is false, the article is public and visitors see the change at once: change only what the user asked for. " +
                "In a public article you cannot change slug, valid_from, valid_to, show_on_blog, course_id and module_id, " +
                "and you cannot publish a draft, only a user can do it in the administration. " +
                "The former text (not other attributes) is kept in the history (article_history_list), in a draft only if it is at least 1 day old.",
            McpScope.ARTICLES_WRITE,
            AdminRequests.ARTICLE_SAVE,
            ToolInput {
                id("id", "Id of the article.")
                string(
                    "expected_modified",
                    "Value of modified from article_get. The change is refused when somebody changed the article after you read it.",
                    MAX_TIME_LENGTH,
                    required = true
                )
                attributes(isNew = false)
            },
            ::update
        )
    )

    private fun ToolInput.attributes(isNew: Boolean) {
        string("title", "Title.", MAX_TITLE_LENGTH, required = isNew)
        string(
            "slug",
            "Last part of the URL, lowercase letters without accents, digits and hyphens. An article with the slug of a product is the page " +
                "of this product. A change breaks existing links.",
            MAX_TITLE_LENGTH,
            required = isNew,
            pattern = SLUG_PATTERN
        )
        string("perex", "Short introduction, plain text.", MAX_PEREX_LENGTH)
        string("body", "Main text in the format given by editor.", MAX_BODY_LENGTH)
        string(
            "editor",
            "Format of body: markdown, html, or blocks (\"Markdown with blocks\", see include_form_options of article_list). Default markdown.",
            MAX_EDITOR_LENGTH,
            values = EDITORS
        )
        string("image", "File name of the main image from the media gallery.", MAX_TITLE_LENGTH, nullable = true)
        string("keywords", "Keywords separated by commas.", MAX_KEYWORDS_LENGTH)
        strings("category_ids", "Ids of all categories of the article.", ToolInput.MAX_ID_LENGTH)
        boolean("show_on_blog", "Whether the article is in the lists on the blog after it is published. Default true.")
        time("valid_from", "Start of the publication.")
        time("valid_to", "End of the publication.", nullable = true)
        string("course_id", "Id of the course to which the article belongs. It is then only for members.", ToolInput.MAX_ID_LENGTH, nullable = true)
        string("module_id", "Id of the module of the course.", ToolInput.MAX_ID_LENGTH, nullable = true)
        if (!isNew) {
            boolean(
                "disconnect_external_document",
                "true ends the pairing with a Google document or an Evernote note. A new pairing can be made only in the administration."
            )
        }
    }

    private fun list(call: ToolCall): Any {
        val articles = articleEditorService.findArticles(call.pagination, isAdmin(call)).toResult { article ->
            mapOf(
                "id" to article.id,
                "slug" to article.slug,
                "title" to article.title,
                "draft" to article.draft,
                "image" to article.image,
                "course_id" to article.courseId,
                "valid_from" to article.validFrom,
                "valid_to" to article.validTo,
                "modified" to article.common.modified
            )
        }
        return if (call.arguments.boolean("include_form_options", false)) articles + ("form_options" to formOptions()) else articles
    }

    private fun formOptions(): Map<String, Any?> = mapOf(
        "categories" to categoryRepository.findCategories().map { mapOf("id" to it.id, "title" to it.title) },
        "courses" to courseRepository.findAll().map { course ->
            mapOf("id" to course.id, "title" to course.title, "modules" to course.modules.map { mapOf("id" to it.id, "title" to it.title) })
        },
        "blocks" to blockSamples.samples.map {
            mapOf(
                "name" to it.name,
                "description" to it.description,
                "only_for_product" to it.isForProduct,
                "parameters" to it.parameters,
                "sample" to it.text
            )
        }
    )

    private fun update(call: ToolCall): ChangeResult {
        val current = articleEditorService.requireArticle(call.arguments.requireString("id"), isAdmin(call))
        val modified = current.common.modified.truncatedTo(ChronoUnit.MILLIS)
        if (call.arguments.optionalTime("expected_modified", null)?.truncatedTo(ChronoUnit.MILLIS) != modified) {
            throw ToolInputException("The article was changed after you read it. Read it again by article_get and repeat the change.")
        }
        if (!current.draft) requireSameExternalText(current, call)
        val edited = articleEditorService.findEdited(current.id, updateWithExternalData = current.draft, isAdmin(call), call.ctx)
        // Reason: the rules for a draft and for a public article differ, and a user could publish the article in the meantime.
        if (edited.draft != current.draft) throw ToolInputException("The article was just published or hidden. Read it again by article_get.")
        if (call.arguments.has("body") && edited.bodyEdited != current.bodyEdited) {
            // Reason: a save also writes the text to the paired document, so it would replace a newer text there.
            throw ToolInputException(
                "The paired external document has a newer text, it was just loaded. Read the article again by article_get.",
                changed = ChangedObject(ActionType.CONTENT_UPDATED, EntityType.ARTICLE, current.id)
            )
        }
        return save(edited, toHtml(edited), call, ActionType.CONTENT_UPDATED)
    }

    /** Reason: the text of the paired document would be public without the checks of texts from agents, or it would be lost. */
    private fun requireSameExternalText(article: Article, call: ToolCall) {
        if (!call.arguments.boolean("disconnect_external_document", false) && articleService.hasOtherExternalText(article)) {
            throw ToolInputException(
                "The article is public and its paired external document has another text. Ask the user to open the article " +
                    "in the administration, it loads the text of the document. Then read the article again by article_get."
            )
        }
    }

    /** Reason: agents can correct a public article, but only a user decides where, when and to whom it is shown. */
    private fun requireSamePublication(current: EditedArticle, edited: EditedArticle) {
        val changed = PUBLICATION_ATTRIBUTES.filterValues { it(current) != it(edited) }.keys
        if (changed.isNotEmpty()) {
            throw ToolInputException(
                "The article is public, agents cannot change: ${changed.joinToString(", ")}. A user can change it in the administration."
            )
        }
    }

    private fun save(current: EditedArticle, currentHtml: String, call: ToolCall, action: ActionType): ChangeResult {
        val edited = articleEditorService.restrictToPermissions(withArguments(current, call), isAdmin(call), call.ctx)
        if (!current.draft) requireSamePublication(current, edited)
        requireValidReferences(current, edited)
        activeContentGuard.requireNoNewActiveContent(currentHtml, toHtml(edited))
        val errors = articleBlocksService.findErrors(edited)
        if (errors.isNotEmpty()) {
            throw ToolInputException(
                "The article was not saved, the text has mistakes. Line 1 is the first line of body.",
                mapOf("problems" to toProblems(errors))
            )
        }
        val saved = saveArticle(edited, call)
        // Reason: the time is read again, because the database stores it less precisely than the saved object has it.
        val stored = articleEditorService.requireArticle(saved.id, isAdmin(call))
        val warnings = if (edited.editor == BLOCKS_EDITOR) {
            articleBlocksService.validate(edited.bodyEdited, articleBlocksService.findProduct(edited.slug))
        } else {
            emptyList()
        }
        return ChangeResult(
            ChangedObject(action, EntityType.ARTICLE, stored.id),
            mapOf(
                "id" to stored.id,
                "slug" to stored.slug,
                "draft" to stored.draft,
                "modified" to stored.common.modified,
                "problems" to toProblems(warnings)
            )
        )
    }

    private fun saveArticle(edited: EditedArticle, call: ToolCall): Article {
        val previous = articleEditorService.findStored(edited)
        return try {
            // Reason: visitors saw the text of a public article, so it must be possible to restore it whatever its age is.
            requireNotNull(articleService.saveArticle(edited, call.ctx, alwaysArchiveText = !edited.draft)) { "The article was not saved" }
        } catch (e: Exception) {
            // Reason: the article is stored before the search index and the paired external document, their failure does not take it back.
            val stored = articleEditorService.findStored(edited)
            if (stored == null || stored.common.modified == previous?.common?.modified) throw e
            val action = if (previous == null) ActionType.CONTENT_CREATED else ActionType.CONTENT_UPDATED
            throw ToolInputException(
                "The article was saved, but the search index or its paired external document was not updated. Do not repeat the change, tell the user.",
                changed = ChangedObject(action, EntityType.ARTICLE, stored.id)
            )
        }
    }

    private fun withArguments(current: EditedArticle, call: ToolCall): EditedArticle = with(call.arguments) {
        current.copy(
            externalId = if (boolean("disconnect_external_document", false)) null else current.externalId,
            slug = string("slug", current.slug),
            title = string("title", current.title),
            image = optional("image", current.image),
            perex = text("perex", current.perex),
            bodyEdited = text("body", current.bodyEdited),
            editor = string("editor", current.editor),
            validFrom = optionalTime("valid_from", current.validFrom.toInstant())?.let(Date::from) ?: current.validFrom,
            validTo = optionalTime("valid_to", current.validTo?.toInstant())?.let(Date::from),
            keywords = text("keywords", current.keywords),
            showOnBlog = boolean("show_on_blog", current.showOnBlog),
            courseId = optional("course_id", current.courseId),
            moduleId = optional("module_id", current.moduleId),
            categories = strings("category_ids", current.categories)
        )
    }

    // Reason: the web form offers only existing values, and the database accepts others for some of them.
    private fun requireValidReferences(current: EditedArticle, edited: EditedArticle) {
        if (edited.slug != current.slug && articleService.findBySlug(edited.slug) != null) {
            throw ToolInputException("Another article has the slug ${edited.slug}")
        }
        val unknownCategories = (edited.categories - current.categories.toSet()) - categoryRepository.findCategories().map { it.id }.toSet()
        if (unknownCategories.isNotEmpty()) throw ToolInputException("Unknown category_ids: ${unknownCategories.joinToString(", ")}")
        if (edited.courseId == current.courseId && edited.moduleId == current.moduleId) return
        val course = edited.courseId?.let { courseRepository.findById(it) ?: throw ToolInputException("Unknown course_id") }
        if (edited.moduleId != null && course?.modules.orEmpty().none { it.id == edited.moduleId }) {
            throw ToolInputException("module_id is not a module of the course")
        }
    }

    /** HTML that is stored for the article. Blocks print HTML in the text as ordinary characters, so there is nothing to check. */
    private fun toHtml(edited: EditedArticle): String = when (edited.editor) {
        BLOCKS_EDITOR -> ""
        HTML_EDITOR -> edited.bodyEdited
        else -> markdownConverter.markdownToHtml(edited.bodyEdited)
    }

    private fun toDetail(article: Article, call: ToolCall): Map<String, Any?> {
        val edited = articleService.findEditedArticle(article.id, false, call.ctx)
        return mapOf(
            "id" to article.id,
            "modified" to article.common.modified,
            "slug" to article.slug,
            "title" to article.title,
            "draft" to article.draft,
            "show_on_blog" to article.showOnBlog,
            "valid_from" to article.validFrom,
            "valid_to" to article.validTo,
            "image" to article.image,
            "keywords" to article.keywords,
            "category_ids" to edited.categories,
            "course_id" to article.courseId,
            "module_id" to article.moduleId,
            "paired_with_external_document" to !article.externalId.isNullOrBlank(),
            "perex" to article.perex,
            "editor" to article.editor,
            "body" to article.bodyEdited
        )
    }

    private fun toVersion(version: ArchivedArticleTextInfo): Map<String, Any?> = mapOf(
        "version_id" to version.id,
        "editor" to version.editor,
        "written" to version.validFrom,
        "replaced" to version.validTo,
        "author_id" to version.authorId,
        "replaced_by_id" to version.replacedBy,
        "characters" to version.size
    )

    private fun toProblems(problems: List<BlockProblem>): List<Map<String, Any>> =
        problems.map { mapOf("line" to it.line, "severity" to it.severity.name.lowercase(), "message" to it.message) }

    private fun isAdmin(call: ToolCall): Boolean = CommonRoles.ADMIN.roleName in call.user.roleNames

    private companion object {
        /** What decides about the publication of an article, besides its state of a draft that agents never change. */
        val PUBLICATION_ATTRIBUTES: Map<String, (EditedArticle) -> Any?> = mapOf(
            "slug" to { it.slug },
            "valid_from" to { it.validFrom },
            "valid_to" to { it.validTo },
            "show_on_blog" to { it.showOnBlog },
            "course_id" to { it.courseId.orEmpty() },
            "module_id" to { it.moduleId.orEmpty() }
        )
        const val HTML_EDITOR = "html"
        val EDITORS = listOf("markdown", HTML_EDITOR, BLOCKS_EDITOR)
        const val MAX_TITLE_LENGTH = 128
        const val MAX_PEREX_LENGTH = 4000
        const val MAX_KEYWORDS_LENGTH = 256
        const val MAX_EDITOR_LENGTH = 16
        const val MAX_TIME_LENGTH = 40

        /** Also line ends sent as two characters. */
        const val MAX_BODY_LENGTH = 2 * ArticleBlocksService.MAX_TEXT_LENGTH
    }
}

/** Form of the last part of a URL. */
internal const val SLUG_PATTERN = "^[a-z0-9]+(-[a-z0-9]+)*$"
