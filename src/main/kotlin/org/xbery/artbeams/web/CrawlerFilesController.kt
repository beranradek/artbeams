package org.xbery.artbeams.web

import org.apache.commons.io.IOUtils
import org.springframework.core.io.ResourceLoader
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.service.ArticleService
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.nio.charset.StandardCharsets
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse

/**
 * Files for search engines, feed readers and AI agents: robots.txt, sitemap.xml, feed.xml, llms.txt.
 * @author Radek Beran
 */
@Controller
class CrawlerFilesController(
    private val articleService: ArticleService,
    private val sitemapWriter: SitemapWriter,
    private val llmsTxtGenerator: LlmsTxtGenerator,
    private val controllerComponents: ControllerComponents,
    private val resourceLoader: ResourceLoader
) : BaseController(controllerComponents) {

    @GetMapping(value = ["/robots", "/robots.txt", "/robot.txt"])
    fun robots(request: HttpServletRequest, response: HttpServletResponse) {
        resourceLoader.getResource("classpath:robots.txt").inputStream.use { fileStream ->
            val cacheControl: CacheControl = CacheControl.maxAge(6, TimeUnit.HOURS).cachePublic()
            response.addHeader(HttpHeaders.CACHE_CONTROL, cacheControl.headerValue)
            response.addHeader(HttpHeaders.CONTENT_DISPOSITION, "filename=robots.txt")
            response.contentType = "text/plain"
            val base = getUrlBase(request).trimEnd('/')
            val raw = IOUtils.toString(fileStream, StandardCharsets.UTF_8)
            val sitemapLine = "Sitemap: $base/sitemap.xml"
            val body = if (raw.contains("Sitemap:", ignoreCase = true)) raw else raw.trimEnd() + "\n" + sitemapLine + "\n"
            response.outputStream.write(body.toByteArray(StandardCharsets.UTF_8))
            response.flushBuffer()
        }
    }

    @GetMapping("/sitemap.xml")
    fun sitemap(request: HttpServletRequest, response: HttpServletResponse) {
        val cacheControl: CacheControl = CacheControl.maxAge(6, TimeUnit.HOURS).cachePublic()
        response.addHeader(HttpHeaders.CACHE_CONTROL, cacheControl.headerValue)
        response.addHeader(HttpHeaders.CONTENT_DISPOSITION, "filename=sitemap.xml")
        response.characterEncoding = StandardCharsets.UTF_8.name()
        response.contentType = "application/xml;charset=UTF-8"
        PrintWriter(OutputStreamWriter(response.outputStream, StandardCharsets.UTF_8)).use { writer ->
            sitemapWriter.writeSitemap(this.getUrlBase(request), writer)
        }
        response.flushBuffer()
    }

    @GetMapping(value = ["/feed.xml", "/rss.xml"])
    fun feed(request: HttpServletRequest, response: HttpServletResponse) {
        val cacheControl: CacheControl = CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic()
        response.addHeader(HttpHeaders.CACHE_CONTROL, cacheControl.headerValue)
        response.addHeader(HttpHeaders.CONTENT_DISPOSITION, "filename=feed.xml")
        response.contentType = "application/rss+xml;charset=UTF-8"

        val siteUrl = getUrlBase(request).trimEnd('/')
        val xlat = controllerComponents.localisationRepository.getEntries()
        val siteName = xlat["website.name"] ?: "ArtBeams"
        val siteDescription = xlat["website.description"] ?: ""

        // `ArticleRepository.findLatest` already filters `showOnBlog=true` and `draft=false` at DB level.
        // Do not re-filter here because `findLatest` uses `INFO_ATTRIBUTES` (a subset), and filtering on
        // missing fields can accidentally drop all items.
        val articles = articleService.findLatest(50)

        val rss = buildRssXml(siteUrl, siteName, siteDescription, articles)
        response.outputStream.write(rss.toByteArray(StandardCharsets.UTF_8))
        response.flushBuffer()
    }

    /**
     * Guide to the website for AI agents, see https://llmstxt.org. The full variant contains also texts of articles.
     */
    @GetMapping(value = ["/llms.txt", "/llms-full.txt"])
    fun llmsTxt(request: HttpServletRequest, response: HttpServletResponse) {
        val cacheControl: CacheControl = CacheControl.maxAge(6, TimeUnit.HOURS).cachePublic()
        response.addHeader(HttpHeaders.CACHE_CONTROL, cacheControl.headerValue)
        response.addHeader(HttpHeaders.CONTENT_DISPOSITION, "filename=llms.txt")
        response.contentType = "text/plain;charset=UTF-8"

        val body = llmsTxtGenerator.generate(getUrlBase(request).trimEnd('/'), request.requestURI.endsWith("llms-full.txt"))
        response.outputStream.write(body.toByteArray(StandardCharsets.UTF_8))
        response.flushBuffer()
    }

    private fun buildRssXml(siteUrl: String, siteName: String, siteDescription: String, articles: List<Article>): String {
        val rfc1123 = DateTimeFormatter.RFC_1123_DATE_TIME
        val now = java.time.Instant
            .now()
            .atOffset(ZoneOffset.UTC)
        val lastBuild = rfc1123.format(now)

        fun esc(s: String): String =
            s
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;")

        val items = articles.joinToString("\n") { a ->
            val link = "$siteUrl/${a.slug}"
            val pub = rfc1123.format(a.validity.validFrom.atOffset(ZoneOffset.UTC))
            val description = a.perex.trim()
            // `findLatest(..)` loads `INFO_ATTRIBUTES`, which may not include full article body.
            // Avoid emitting an empty <content:encoded> block in RSS.
            // Reason: readers show the content as HTML, but the description is a plain text.
            val content = a.body.trim().ifEmpty { esc(description) }
            val contentEncoded =
                if (content.isNotBlank()) "<content:encoded><![CDATA[${content.replace("]]>", "]]]]><![CDATA[>")}]]></content:encoded>" else ""
            """
              <item>
                <title>${esc(a.title)}</title>
                <link>${esc(link)}</link>
                <guid isPermaLink="true">${esc(link)}</guid>
                <pubDate>$pub</pubDate>
                <description>${esc(description)}</description>
                $contentEncoded
              </item>
            """.trimIndent()
        }

        return """
<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0"
     xmlns:atom="http://www.w3.org/2005/Atom"
     xmlns:content="http://purl.org/rss/1.0/modules/content/">
<channel>
  <title>${esc(siteName)}</title>
  <link>${esc(siteUrl)}/</link>
  <description>${esc(siteDescription)}</description>
  <language>cs-CZ</language>
  <lastBuildDate>$lastBuild</lastBuildDate>
  <atom:link href="${esc(siteUrl)}/feed.xml" rel="self" type="application/rss+xml" />
$items
</channel>
</rss>
            """.trimIndent() + "\n"
    }
}
