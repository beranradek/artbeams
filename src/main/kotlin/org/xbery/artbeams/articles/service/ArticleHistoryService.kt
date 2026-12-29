package org.xbery.artbeams.articles.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.articles.domain.ArchivedArticleText
import org.xbery.artbeams.articles.domain.ArchivedArticleTextInfo
import org.xbery.artbeams.articles.repository.ArticleArchiveRepository
import org.xbery.artbeams.common.error.requireFound
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.overview.ResultPage
import org.xbery.artbeams.users.repository.UserRepository

/**
 * Reads archived texts of articles. They are written by [ArticleUpdateService].
 * @author Radek Beran
 */
@Service
class ArticleHistoryService(
    private val articleArchiveRepository: ArticleArchiveRepository,
    private val userRepository: UserRepository
) {
    fun hasHistory(articleId: String): Boolean = articleArchiveRepository.existsForArticle(articleId)

    fun findVersions(articleId: String, pagination: Pagination): ResultPage<ArchivedArticleTextInfo> =
        articleArchiveRepository.findByArticleId(articleId, pagination)

    fun requireVersion(articleId: String, versionId: String): ArchivedArticleText =
        requireFound(articleArchiveRepository.findVersion(articleId, versionId)) {
            "Version $versionId of article $articleId was not found"
        }

    /** Returns logins of authors of the given versions by user id. Deleted users are missing. */
    fun findUserLogins(versions: List<ArchivedArticleTextInfo>): Map<String, String> =
        userRepository.findLoginsByIds(versions.flatMap { listOfNotNull(it.authorId, it.replacedBy) }.toSet())
}
