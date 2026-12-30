package org.xbery.artbeams.mcp.server

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.springframework.stereotype.Component
import org.xbery.artbeams.mcp.config.ConditionalOnMcp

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
    /** Content of a page or an e-mail. */
    fun requireNoNewActiveContent(currentHtml: String, newHtml: String, allowStyles: Boolean = false) =
        requireNothingAdded(findInHtml(currentHtml, allowStyles), findInHtml(newHtml, allowStyles))

    /** Text that templates write into HTML, and also into attributes such as `href`, without escaping. */
    fun requireNoNewActiveContentInText(currentText: String, newText: String) =
        requireNothingAdded(findInText(currentText), findInText(newText))

    private fun requireNothingAdded(current: List<String>, new: List<String>) {
        val added = new.toMutableList()
        current.forEach(added::remove)
        if (added.isNotEmpty()) {
            throw ToolInputException(
                "The text adds active content that agents cannot save: ${added.map(::describe).distinct().joinToString(", ")}. " +
                    "Remove it. A user can add it in the administration."
            )
        }
    }

    private fun findInText(text: String): List<String> =
        // Reason: a quote in the text can end the attribute, so the same text is also read as a value of an attribute.
        findInHtml(text, false) + findInHtml("<a href=\"$text\">x</a>", false) + findInHtml("<a href='$text'>x</a>", false)

    private fun findInHtml(html: String, allowStyles: Boolean): List<String> {
        val document: Document = Jsoup.parseBodyFragment(html)
        // Reason: elements such as meta or title can be moved to the head by the parser.
        return document.allElements.flatMap { element -> findInElement(element, allowStyles) }
    }

    private fun findInElement(element: Element, allowStyles: Boolean): List<String> {
        val name = element.normalName()
        val isForbidden = name in FORBIDDEN_ELEMENTS && !(allowStyles && name == "style")
        val found = if (isForbidden && !isWrapper(element)) listOf("<$name>${element.outerHtml()}") else emptyList()
        return found + element.attributes().filter { isActive(it.key.lowercase(), it.value) }.map { "${it.key.lowercase()}=${it.value}" }
    }

    private fun isWrapper(element: Element): Boolean = element.normalName() == "head"

    private fun isActive(name: String, value: String): Boolean =
        name.startsWith("on") || name == "srcdoc" || name == "formaction" || SCRIPT_URL.containsMatchIn(value.replace(IGNORED_IN_URL, ""))

    private fun describe(found: String): String = if (found.startsWith("<")) found.substringBefore('>') + ">" else found.substringBefore('=') + "=..."

    private companion object {
        /** Browsers ignore white space and control characters in the scheme of a URL. */
        val IGNORED_IN_URL = Regex("[\\p{Cntrl}\\s]+")
        val SCRIPT_URL = Regex("(javascript|vbscript|livescript):|data:(text/html|image/svg|application|text/xml)", RegexOption.IGNORE_CASE)

        // Reason of the elements without a script: they change how the rest of the page is read or where data are sent
        // (base, meta, link, form, noscript, template, textarea, title...), or a browser reads their content in another way than the parser here.
        val FORBIDDEN_ELEMENTS = setOf(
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
    }
}
