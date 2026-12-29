package org.xbery.artbeams.evernote.service

import com.evernote.edam.notestore.NoteStore
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.cache.annotation.CacheEvict
import org.springframework.stereotype.Service
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.repository.ArticleRepository
import org.xbery.artbeams.articles.service.ArticleUpdateService
import org.xbery.artbeams.blocks.domain.BLOCKS_EDITOR
import org.xbery.artbeams.common.markdown.MarkdownConverter
import org.xbery.artbeams.common.text.NormalizationHelper
import org.xbery.artbeams.evernote.domain.Note

/**
 * Process import of notes from Evernote.
 *
 * @author Radek Beran
 */
@Service
open class EvernoteImporter(
    private val evernoteApi: EvernoteApi,
    private val articleRepository: ArticleRepository,
    private val articleUpdateService: ArticleUpdateService,
    private val markdownConverter: MarkdownConverter
) {
    private val logger: Logger = LoggerFactory.getLogger(this::class.java)
    private val normalizationHelper: NormalizationHelper = NormalizationHelper()

    @CacheEvict(value = [Article.CACHE_NAME], allEntries = true)
    open fun importArticles(userId: String): List<Article> {
        val operationMsg = "Import of Evernote notes"
        logger.info("$operationMsg: started")
        return try {
            // Force Evernote sync with network storage
            // log.info("Start Evernote sync");
            // List<String> outputLines = processExecutor.execute(evernoteScriptPath, "syncDatabase", "/p", evernoteUserPassword);
            // log.info("Evernote sync output:\n" + Vector.of(outputLines).mkString("\n"));
            // EvernoteSource evernote = new EvernoteSource(evernoteDbFilename, evernoteNotebookName);
            // Seq<Note> notes = evernote.loadNotes();

            // Newer sync logic with pairing articles using their externalIds - ids of Evernote notes
            // Articles that have externalId set will be updated from the notes.
            // This allows to use notes from various notebooks.
            val articles = articleRepository.findArticlesWithExternalIds()
            val noteStoreClient = evernoteApi.getEvernoteStoreClient()
            val updatedArticles = mutableListOf<Article>()
            for (article in articles) {
                val updatedArticle = updateArticleWithNote(article, userId, noteStoreClient)
                updatedArticle?.let { updatedArticles.add(it) }
            }

            // Older sync logic with pairing article's slug with note's normalized title
            // val updatedOptArticles: Seq[Option[Article]] = for {
            //   note <- this.evernoteApi.loadNotes(this.evernoteConfig.notebookName)
            //   updatedArticleOpt = this.updateArticleWithNoteBySlug(note)
            // } yield updatedArticleOpt

            logger.info("$operationMsg: finished successfully")
            updatedArticles
        } catch (ex: Exception) {
            logger.error("$operationMsg: finished with error $ex", ex)
            throw ex
        }
    }

    /**
     * Updates article with the content of corresponding Evernote note. Returns updated article,
     * or null if it was not updated (note not found, or article has not an externalId - id of note).
     *
     * @param userId user who started the update
     */
    @CacheEvict(value = [Article.CACHE_NAME], allEntries = true)
    open fun updateArticleWithNote(
        article: Article,
        userId: String,
        noteStoreClient: NoteStore.Client? = null
    ): Article? {
        if (article.externalId == null || !isEvernoteIdentifier(article.externalId)) {
            // Article without pairing to note id, or with different identifier than for Evernote
            return null
        }
        if (article.editor == BLOCKS_EDITOR) {
            // Reason: a note has no blocks, it would replace the text with an ordinary one.
            return null
        }
        val noteOpt =
            evernoteApi.findNoteWithCleanedContentByGuid(
                article.externalId,
                noteStoreClient ?: evernoteApi.getEvernoteStoreClient()
            )
        if (noteOpt != null) {
            return updateArticleWithNoteData(article, noteOpt, userId)
        }
        return null
    }

    fun isEvernoteIdentifier(noteId: String): Boolean = noteId.count { it == '-' } >= 4

    private fun updateArticleWithNoteBySlug(note: Note, userId: String): Article? {
        val slug = this.normalizationHelper.toSlug(note.title)
        var article = this.articleRepository.findBySlug(slug)
        if (article != null) {
            article = updateArticleWithNoteData(article, note, userId)
        }
        if (article == null) {
            logger.info("Not Found: Article with slug $slug")
        }
        return article
    }

    private fun updateArticleWithNoteData(article: Article, note: Note, userId: String): Article {
        if (note.body.trim().isEmpty()) {
            logger.info("Nothing to update from Evernote. Note is empty. Article with slug ${article.slug}, externalId ${article.externalId ?: ""}")
            return article
        }
        val htmlBody = markdownConverter.markdownToHtml(note.body)
        if (article.bodyEdited == note.body && article.body == htmlBody && article.title == note.title) {
            logger.info(
                "Nothing to update from Evernote (already up to date): Article with slug ${article.slug}, externalId ${article.externalId ?: ""}"
            )
            return article
        }
        val updatedArticle =
            articleUpdateService.update(
                article.copy(
                    title = note.title,
                    bodyEdited = note.body,
                    body = htmlBody
                ),
                userId
            )
        logger.info("Updated from Evernote: Article with slug ${updatedArticle.slug}, externalId ${updatedArticle.externalId ?: ""}")
        return updatedArticle
    }
}
