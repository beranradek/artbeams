package org.xbery.artbeams.blocks.service

import freemarker.template.Configuration
import org.springframework.stereotype.Component
import org.springframework.ui.freemarker.FreeMarkerTemplateUtils
import org.xbery.artbeams.localisation.repository.LocalisationRepository

/**
 * Makes HTML of an ordinary article from a text with blocks. The result is stored, so it uses no data of a request.
 * @author Radek Beran
 */
@Component
class BlockArticleRenderer(
    private val blockParser: BlockParser,
    private val blockRenderer: BlockRenderer,
    private val localisationRepository: LocalisationRepository,
    private val freemarkerConfig: Configuration
) {
    fun toHtml(text: String): String {
        val document = blockParser.parse(text)
        val model = mapOf(
            "sections" to blockRenderer.render(document.blocks, document.linkDefinitions, isToneAlternating = false),
            "authorName" to localisationRepository.getEntries()["author.name"].orEmpty()
        )
        return FreeMarkerTemplateUtils.processTemplateIntoString(freemarkerConfig.getTemplate("blocks/articleBlocks.ftl"), model).trim()
    }
}
