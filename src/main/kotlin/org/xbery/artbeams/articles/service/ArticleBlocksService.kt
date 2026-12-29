package org.xbery.artbeams.articles.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.articles.domain.EditedArticle
import org.xbery.artbeams.blocks.domain.BLOCKS_EDITOR
import org.xbery.artbeams.blocks.domain.BlockDocument
import org.xbery.artbeams.blocks.domain.BlockPlacement
import org.xbery.artbeams.blocks.domain.BlockProblem
import org.xbery.artbeams.blocks.service.BlockArticleRenderer
import org.xbery.artbeams.blocks.service.BlockImageChecker
import org.xbery.artbeams.blocks.service.BlockParser
import org.xbery.artbeams.blocks.service.BlockValidator
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.salespages.service.SalesPageService
import org.xbery.artbeams.salespages.service.SalesPageValidator

/**
 * Texts of articles in the format "Markdown with blocks". An article with the slug of a product is the page of this product.
 * @author Radek Beran
 */
@Service
class ArticleBlocksService(
    private val blockParser: BlockParser,
    private val blockValidator: BlockValidator,
    private val blockImageChecker: BlockImageChecker,
    private val blockArticleRenderer: BlockArticleRenderer,
    private val salesPageValidator: SalesPageValidator,
    private val salesPageService: SalesPageService,
    private val productService: ProductService
) {
    fun findProduct(slug: String): Product? = slug.trim().takeIf { it.isNotEmpty() }?.let(productService::findBySlug)

    /** Returns HTML that is stored with the article. */
    fun toHtml(text: String, slug: String): String =
        if (findProduct(slug) == null) blockArticleRenderer.toHtml(text) else salesPageService.toSimpleHtml(text)

    /** Returns mistakes because of which the article must not be saved. Articles in other formats have none. */
    fun findErrors(edited: EditedArticle): List<BlockProblem> {
        if (edited.editor != BLOCKS_EDITOR) return emptyList()
        if (isTooLong(edited.bodyEdited)) {
            return listOf(BlockProblem.error(1, "The text is too long, it can have $MAX_TEXT_LENGTH characters."))
        }
        val externalId = if (edited.externalId.isNullOrBlank()) {
            emptyList()
        } else {
            listOf(BlockProblem.error(1, "External ID must be empty. An external document has no blocks and it would replace this text."))
        }
        val problems = validateSyntax(blockParser.parse(edited.bodyEdited), findProduct(edited.slug))
        return externalId + problems.filter { it.severity == BlockProblem.Severity.ERROR }
    }

    /**
     * Returns all mistakes and also warnings about data that do not exist.
     * @param product product of the page, null for an ordinary article
     */
    fun validate(text: String, product: Product?): List<BlockProblem> {
        val document = blockParser.parse(text)
        val missingData = if (product == null) emptyList() else salesPageService.findMissingData(product, document)
        return (validateSyntax(document, product) + blockImageChecker.findMissing(document) + missingData).sortedBy { it.line }
    }

    private fun validateSyntax(document: BlockDocument, product: Product?): List<BlockProblem> =
        if (product == null) blockValidator.validate(document, BlockPlacement.EVERYWHERE) else salesPageValidator.validate(document)

    companion object {
        // Reason: the time of rendering grows faster than the length of the text. The sleep page has about 8,000 characters.
        const val MAX_TEXT_LENGTH = 100_000

        /** A form sends line ends as two characters, they are counted as one. */
        fun isTooLong(text: String): Boolean = text.length - text.count { it == '\r' } > MAX_TEXT_LENGTH
    }
}
