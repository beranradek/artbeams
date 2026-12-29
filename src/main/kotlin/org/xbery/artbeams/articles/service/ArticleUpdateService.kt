package org.xbery.artbeams.articles.service

import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.articles.domain.ArchivedArticleText
import org.xbery.artbeams.articles.domain.ArchivedArticleTextInfo
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.domain.ArticleText
import org.xbery.artbeams.articles.repository.ArticleArchiveRepository
import org.xbery.artbeams.articles.repository.ArticleRepository
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.config.repository.AppConfig
import java.time.Clock
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.toJavaDuration

/**
 * The only place that writes articles to the database. It archives the text of the article (bodyEdited) before a new one replaces it.
 *
 * The replaced text is archived when it is older than the configured interval, so several edits on the same day do not create
 * several versions. The age is the time from the last change of the text itself, stored in articles.body_edited_time. The time of
 * modification of the article is not used: it changes also when only other attributes are saved, and it does not change by imports.
 *
 * @author Radek Beran
 */
@Service
class ArticleUpdateService(
    private val articleRepository: ArticleRepository,
    private val articleArchiveRepository: ArticleArchiveRepository,
    private val appConfig: AppConfig,
    private val clock: Clock
) {
    private val logger: Logger = LoggerFactory.getLogger(this::class.java)

    @Transactional
    fun create(article: Article, userId: String): Article {
        val created = articleRepository.create(article)
        articleRepository.updateTextChange(created.id, clock.instant(), userId)
        return created
    }

    /**
     * @param userId user who makes the change
     * @param alwaysArchive true to archive the replaced text also when it is newer than the configured interval
     */
    @Transactional
    fun update(article: Article, userId: String, alwaysArchive: Boolean = false): Article =
        replaceText(article.id, article.bodyEdited, userId, alwaysArchive) { articleRepository.update(article) }

    /**
     * Archives the current text of the article if needed and runs the given update, all in one transaction.
     *
     * @param newText text stored by the update
     */
    @Transactional
    fun <T> replaceText(articleId: String, newText: String, userId: String, alwaysArchive: Boolean = false, update: () -> T): T {
        val current = articleRepository.requireTextForUpdate(articleId)
        if (current.isSameAs(newText)) {
            return update()
        }
        val now = clock.instant()
        if (current.bodyEdited.isNotBlank() && (alwaysArchive || isOld(current, now))) {
            articleArchiveRepository.add(current.toArchived(articleId, now, userId))
            logger.info("Text of article $articleId was archived before its change")
        }
        val result = update()
        articleRepository.updateTextChange(articleId, now, userId)
        return result
    }

    /** A text of unknown age is taken as old, it is better to have one version more than to lose a text. */
    private fun isOld(text: ArticleText, now: Instant): Boolean =
        text.changed == null || !text.changed.plus(findMinTextAge().toJavaDuration()).isAfter(now)

    private fun findMinTextAge(): Duration {
        val configured = appConfig.findConfig(MIN_TEXT_AGE_CONFIG_KEY)?.trim()?.takeIf { it.isNotEmpty() } ?: return DEFAULT_MIN_TEXT_AGE
        val parsed = Duration.parseOrNull(configured)?.takeIf { it.isFinite() && !it.isNegative() }
        if (parsed == null) {
            // Reason: a typo in the configuration must not block saving of articles.
            logger.warn("Invalid value of $MIN_TEXT_AGE_CONFIG_KEY, using the default $DEFAULT_MIN_TEXT_AGE")
        }
        return parsed ?: DEFAULT_MIN_TEXT_AGE
    }

    private fun ArticleText.toArchived(articleId: String, archived: Instant, replacedBy: String) = ArchivedArticleText(
        ArchivedArticleTextInfo(
            id = AssetAttributes.newId(),
            articleId = articleId,
            editor = editor,
            validFrom = changed,
            validTo = archived,
            authorId = changedBy,
            replacedBy = replacedBy,
            size = bodyEdited.length
        ),
        bodyEdited
    )

    companion object {
        /** Minimal age of a text to be archived, e.g. "1d", "12h", "0s" (each change is archived). */
        const val MIN_TEXT_AGE_CONFIG_KEY = "article.archive.minTextAge"
        val DEFAULT_MIN_TEXT_AGE: Duration = 1.days
    }
}
