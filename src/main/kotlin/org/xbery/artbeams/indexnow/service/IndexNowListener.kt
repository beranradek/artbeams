package org.xbery.artbeams.indexnow.service

import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.xbery.artbeams.articles.domain.ArticleSavedEvent
import org.xbery.artbeams.products.domain.ProductSavedEvent

/**
 * Passes saved articles and products to [IndexNowService].
 * @author Radek Beran
 */
@Component
class IndexNowListener(
    private val indexNowService: IndexNowService
) {
    private val logger: Logger = LoggerFactory.getLogger(this::class.java)

    @EventListener
    fun onArticleSaved(event: ArticleSavedEvent) = schedule { indexNowService.articleSaved(event.article) }

    @EventListener
    fun onProductSaved(event: ProductSavedEvent) = schedule { indexNowService.productSaved(event.product) }

    /** Reason: Listeners run inside of saving. A full queue of background tasks must not break it. */
    private fun schedule(action: () -> Unit) {
        try {
            action()
        } catch (ex: Exception) {
            logger.warn("IndexNow notification was not scheduled: ${ex.message}")
        }
    }
}
