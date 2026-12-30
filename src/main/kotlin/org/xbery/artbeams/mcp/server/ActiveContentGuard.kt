package org.xbery.artbeams.mcp.server

import org.jsoup.Jsoup
import org.jsoup.nodes.Comment
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.springframework.stereotype.Component
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import java.util.UUID

/**
 * Refuses HTML from an agent that would add a script or other active content to a page.
 *
 * Reason: administrators can write any HTML in the web editor. An agent can be misled by instructions hidden in a text that it reads,
 * and a script saved by it would run in the browser of the administrator with all the permissions, also those that agents do not have.
 * What is already in the current text stays allowed, so old texts can be edited.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class ActiveContentGuard {
    /**
     * Mark after the checked text, it is not found when the text has something that is not closed.
     * Reason: the name is random, an agent that knows it could write the mark itself and hide an unclosed tag.
     */
    private val endName = "agent-text-end-" + UUID.randomUUID()
    private val endMark = "<$endName></$endName>"

    /** Content of a page. */
    fun requireNoNewActiveContent(currentHtml: String, newHtml: String) =
        requireNothingAdded(findInPage(currentHtml), findInPage(newHtml))

    /**
     * Source of an e-mail. It can be a whole document with styles.
     * Placeholders are personal data and links of the customer, so they must not become a part of an address of another website.
     */
    fun requireSafeEmail(currentHtml: String, newHtml: String) =
        requireNothingAdded(findInEmailAndItsParts(currentHtml), findInEmailAndItsParts(newHtml))

    /** Subject of an e-mail. Optional parts must not join texts around them into another placeholder. */
    fun requireSafeSubject(subject: String) {
        if (hasBrokenPart(subject)) throw ToolInputException("The subject has a placeholder that is not complete")
    }

    private fun requireNothingAdded(current: List<String>, new: List<String>) {
        val currentCounts = current.groupingBy { it }.eachCount()
        val added = new
            .groupingBy { it }
            .eachCount()
            .filter { (found, count) -> count > currentCounts.getOrDefault(found, 0) }
            .keys
        if (added.isNotEmpty()) {
            throw ToolInputException(
                "The text adds active content that agents cannot save: ${added.map(::describe).distinct().take(MAX_SHOWN).joinToString(", ")}. " +
                    "Remove it. A user can add it in the administration."
            )
        }
    }

    private fun findInPage(html: String): List<String> {
        val nodes = parse(html) { Jsoup.parseBodyFragment(it) }
        // Reason: the parser of a fragment leaves these tags out, but a browser adds their attributes to the page.
        return ROOT_TAG.findAll(html).map { it.value }.toList() +
            nodes.filterIsInstance<Element>().flatMap { findInElement(it, FORBIDDEN_ELEMENTS) } +
            findUnclosed(nodes)
    }

    /**
     * Reason: marks of optional parts and empty placeholders disappear when the e-mail is rendered, and the texts around them join.
     * So they must not be inside a tag, and the e-mail is checked also without the parts.
     */
    private fun findInEmailAndItsParts(html: String): List<String> {
        // Reason: the time of the search for pairs of marks grows with the square of their number.
        if (html.split(PLACEHOLDER_MARK).size - 1 > MAX_PLACEHOLDERS) {
            throw ToolInputException("The e-mail has more than $MAX_PLACEHOLDERS placeholders, agents cannot save it")
        }
        val hasParts = PART_MARK.containsMatchIn(html)
        val joined = hasBrokenPart(html) || TAG_WITH_PLACEHOLDER_NAME.containsMatchIn(html)
        return findInEmail(html) +
            (if (hasParts) findInEmail(OPTIONAL_PART.replace(html, "")) else emptyList()) +
            (if (joined) listOf("<a placeholder or an optional part inside a tag>") else emptyList())
    }

    private fun hasBrokenPart(source: String): Boolean = PART_MARK.containsMatchIn(source) && source.split(PART_MARK).any { piece ->
        val text = WHOLE_PLACEHOLDER.replace(WHOLE_TAG.replace(piece, ""), "")
        text.any { it == '<' || it == '>' } || PLACEHOLDER_MARK in text || "}}" in text
    }

    private fun findInEmail(html: String): List<String> {
        val nodes = parse(html) { Jsoup.parse(it) }
        return nodes.flatMap { node ->
            when (node) {
                // Reason: some mail clients read HTML in comments.
                is Comment -> listOf("<!--${node.data}").filter { PLACEHOLDER_MARK in it }

                is Element -> findInElement(node, FORBIDDEN_IN_EMAIL) + findPlaceholders(node)

                else -> emptyList()
            }
        } + findUnclosed(nodes)
    }

    private fun findPlaceholders(element: Element): List<String> {
        val attributes = element.attributes().filter { attribute ->
            val isLink = element.normalName() == "a" && attribute.key == "href" && WHOLE_PLACEHOLDER.matches(attribute.value)
            PLACEHOLDER_MARK in attribute.key || (PLACEHOLDER_MARK in attribute.value.removePrefix(WEBSITE_ADDRESS) && !isLink)
        }
        val styles = listOf(
            element.data() + element.ownText()
        ).filter { element.normalName() in setOf("style", "title") && PLACEHOLDER_MARK in it }.map { "<style or title with a placeholder>$it" }
        return styles + attributes.map { "${it.key} with a placeholder=${it.value}" }
    }

    /** Reason: the rest of a page or an e-mail would become a part of a tag, an attribute or a comment that is not closed. */
    private fun findUnclosed(nodes: List<Node>): List<String> =
        if (nodes.any { it is Element && it.normalName() == endName }) emptyList() else listOf("<a tag, attribute or comment that is not closed>")

    /** Reason: a short text can make a large tree, so the number of tags is limited and trees are made one at a time. */
    @Synchronized
    private fun parse(html: String, parser: (String) -> Document): List<Node> {
        if (html.count { it == '<' } > MAX_TAGS) throw ToolInputException("The HTML has more than $MAX_TAGS tags, agents cannot save it")
        return nodesOf(parser(html + endMark))
    }

    private fun nodesOf(document: Document): List<Node> {
        val nodes = mutableListOf<Node>()
        val waiting = ArrayDeque<Pair<Node, Int>>().apply { add(document to 0) }
        while (waiting.isNotEmpty()) {
            val (node, depth) = waiting.removeLast()
            if (depth > MAX_DEPTH) throw ToolInputException("The HTML has too many elements inside one another")
            nodes.add(node)
            node.childNodes().forEach { waiting.add(it to depth + 1) }
        }
        return nodes
    }

    private fun findInElement(element: Element, forbidden: Set<String>): List<String> {
        val name = element.normalName()
        // Reason: only the own text, copies of nested elements would need too much memory.
        val elements = if (name in forbidden) listOf("<$name>${element.attributes().html()}${element.data()}${element.ownText()}") else emptyList()
        // Reason: the parser leaves out the attributes over its limit, a browser does not.
        val tooMany = if (element.attributesSize() > MAX_ATTRIBUTES) listOf("<$name with too many attributes>") else emptyList()
        return elements + tooMany + element.attributes().filter { isActive(it.key.lowercase(), it.value) }.map { "${it.key.lowercase()}=${it.value}" }
    }

    private fun isActive(name: String, value: String): Boolean =
        name.startsWith("on") || name in ACTIVE_ATTRIBUTES || isScriptAddress(value)

    private fun describe(found: String): String = if (found.startsWith("<")) found.substringBefore('>') + ">" else found.substringBefore('=') + "=..."

    companion object {
        private const val MAX_SHOWN = 10
        private const val MAX_DEPTH = 200
        private const val MAX_TAGS = 5000
        private const val MAX_ATTRIBUTES = 100
        private const val MAX_PLACEHOLDERS = 200
        private const val PLACEHOLDER_MARK = "{{"
        private const val WEBSITE_ADDRESS = "{{webUrl}}/"
        private val WHOLE_PLACEHOLDER = Regex("\\{\\{[A-Za-z][A-Za-z0-9]*}}")
        private val PART_MARK = Regex("\\{\\{[#/][^{}]*}}")
        private val OPTIONAL_PART = Regex("\\{\\{#([A-Za-z][A-Za-z0-9]*)}}.*?\\{\\{/\\1}}", RegexOption.DOT_MATCHES_ALL)
        private val WHOLE_TAG = Regex("<[^<>]*>")
        private val TAG_WITH_PLACEHOLDER_NAME = Regex("<[^\\s<>\"']*\\{\\{")
        private val ROOT_TAG = Regex("<(html|head|body|frameset)\\b[^<>]*", RegexOption.IGNORE_CASE)

        // Reason of data-i18n-key: the website offers an administrator to edit such an element and saves it as a text of the website.
        private val ACTIVE_ATTRIBUTES = setOf("srcdoc", "formaction", "data-i18n-key")

        /** Browsers ignore white space and control characters in the scheme of a URL. */
        private val IGNORED_IN_URL = Regex("[\\p{Cntrl}\\s]+")
        private val SCRIPT_URL = Regex("(javascript|vbscript|livescript):|data:(text/html|image/svg|application|text/xml)", RegexOption.IGNORE_CASE)

        // Reason of the elements without a script: they change how the rest of the page is read or where data are sent
        // (base, meta, link, form, noscript, template, textarea, title...), or a browser reads their content in another way than the parser here.
        private val FORBIDDEN_ELEMENTS = setOf(
            "script",
            "iframe",
            "frame",
            "frameset",
            "object",
            "embed",
            "applet",
            "base",
            "meta",
            "link",
            "style",
            "form",
            "input",
            "button",
            "textarea",
            "select",
            "portal",
            "svg",
            "math",
            "noscript",
            "noembed",
            "noframes",
            "template",
            "xmp",
            "plaintext",
            "title",
            "slot"
        )
        private val FORBIDDEN_IN_EMAIL = FORBIDDEN_ELEMENTS - setOf("style", "title")

        /** Whether an address would run a script. */
        fun isScriptAddress(value: String): Boolean = SCRIPT_URL.containsMatchIn(value.replace(IGNORED_IN_URL, ""))
    }
}
