package org.xbery.artbeams.google.docs

import com.google.api.services.docs.v1.Docs
import com.google.api.services.docs.v1.DocsScopes
import com.google.api.services.docs.v1.model.*
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.cache.annotation.CacheEvict
import org.springframework.stereotype.Service
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleUpdateService
import org.xbery.artbeams.common.error.StatusCode
import org.xbery.artbeams.common.markdown.MarkdownConverter
import org.xbery.artbeams.error.OperationException
import org.xbery.artbeams.google.auth.GoogleApiAuth
import org.xbery.artbeams.google.error.GoogleErrorCode

/**
 * Google Document manipulation service.
 *
 * @author Radek Beran
 */
@Service
open class GoogleDocsService(
    private val googleAuth: GoogleApiAuth,
    private val markdownConverter: MarkdownConverter,
    private val articleUpdateService: ArticleUpdateService
) {

    private val logger: Logger = LoggerFactory.getLogger(this::class.java)

    /**
     * Global instance of the scopes required by this application.
     * If modifying these scopes, delete your previously saved tokens/folder.
     */
    // NOTE: Without open keyword, initialization of val after injection to another component does not work
    // withing created Spring proxy
    open val scopes: List<String> = listOf(DocsScopes.DOCUMENTS)

    private var docs: Docs? = null

    /**
     * Replaces all content of given Google Document with given text content.
     */
    open fun writeGoogleDoc(documentId: String, content: String) {
        val opName = "Updating Google Document $documentId"
        if (content.trim().isEmpty()) {
            logger.info("$opName: Document will not be updated with empty content due to potential data loss.")
            return
        }

        logger.info(opName)

        val docs = getDocsService()
        val document = docs.documents().get(documentId).execute()

        val requests = mutableListOf<Request>()

        // Clear existing content
        if (!document.body.content.isNullOrEmpty()) {
            requests.add(
                Request().setDeleteContentRange(
                    DeleteContentRangeRequest().setRange(
                        Range().setStartIndex(1).setEndIndex(
                            document.body.content
                                .last()
                                .endIndex - 1
                        )
                    )
                )
            )
        }

        // Insert new text content
        requests.add(Request().setInsertText(InsertTextRequest().setText(content).setLocation(Location().setIndex(1))))

        docs.documents().batchUpdate(documentId, BatchUpdateDocumentRequest().setRequests(requests)).execute()

        logger.info("$opName - finished")
    }

    /**
     * Returns text content from paragraphs of given Google Document.
     */
    open fun readGoogleDoc(documentId: String): String {
        val docs = getDocsService()
        val document = docs.documents().get(documentId).execute()
        return extractTextContent(document)
    }

    /**
     * Updates article with the content of corresponding Google Document. Returns updated article,
     * or null if it was not updated (document not found, or article has not an externalId - id of document).
     *
     * @param userId user who started the update
     * @throws UnauthorizedException if user is not authorized to access Google documents or authorization has expired
     */
    @CacheEvict(value = [Article.CACHE_NAME], allEntries = true)
    fun updateArticleWithGoogleDoc(article: Article, userId: String): Article? {
        if (article.externalId == null) {
            // Article without pairing to Google Doc id
            return null
        }
        val docContent = readGoogleDoc(article.externalId)
        if (docContent.trim().isEmpty()) {
            logger.info("Nothing to update from Google Doc. Doc is empty. Article with slug ${article.slug}, externalId ${article.externalId}")
            return article
        }
        val htmlBody = markdownConverter.markdownToHtml(docContent)
        if (article.bodyEdited == docContent && article.body == htmlBody) {
            logger.info("Nothing to update from Google Doc (already up to date): Article with slug ${article.slug}, externalId ${article.externalId}")
            return article
        }
        val updatedArticle = articleUpdateService.update(
            article.copy(
                bodyEdited = docContent,
                body = htmlBody
            ),
            userId
        )
        logger.info("Updated from Google Doc: Article with slug ${updatedArticle.slug}, externalId ${updatedArticle.externalId ?: ""}")
        return updatedArticle
    }

    private fun extractTextContent(document: Document): String {
        val content = StringBuilder()
        document.body.content.forEach { structuralElement ->
            if (structuralElement.paragraph != null) {
                structuralElement.paragraph.elements.forEach { paragraphElement ->
                    content.append(paragraphElement.textRun.content)
                }
            }
        }
        return content.toString()
    }

    /**
     * Returns authorized Google Docs API client service. This Docs service is (due to need of authorization
     * tokens and non-exact documentation) probably not thread-safe.
     * See also Google Docs API: https://developers.google.com/docs/api/how-tos/overview,
     * https://developers.google.com/docs/api/quickstart/java
     *
     * @throws OperationException if user is not authorized or authorization has expired
     */
    private fun getDocsService(): Docs {
        if (!googleAuth.isUserAuthorized(scopes)) {
            docs = null
            throw OperationException(
                GoogleErrorCode.UNAUTHORIZED,
                "Unauthorized access to Google documents",
                StatusCode.UNAUTHORIZED
            )
        }
        if (docs == null) {
            docs = Docs
                .Builder(googleAuth.httpTransport, googleAuth.jsonFactory, googleAuth.getCredentials(scopes))
                .setApplicationName(googleAuth.getApplicationName())
                .build()
        }
        return requireNotNull(docs)
    }
}
