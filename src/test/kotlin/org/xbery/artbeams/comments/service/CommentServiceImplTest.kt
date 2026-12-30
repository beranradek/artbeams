package org.xbery.artbeams.comments.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.xbery.artbeams.admin.notification.AdminNotificationService
import org.xbery.artbeams.articles.domain.Article
import org.xbery.artbeams.articles.repository.ArticleRepository
import org.xbery.artbeams.comments.domain.Comment
import org.xbery.artbeams.comments.domain.CommentState
import org.xbery.artbeams.comments.domain.EditedComment
import org.xbery.artbeams.comments.repository.CommentRepository
import org.xbery.artbeams.common.access.domain.EntityKey
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.common.mailer.service.MailgunMailSender
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.repository.UserRepository

class CommentServiceImplTest :
    StringSpec({
        class Fixture(
            articleTitle: String = "Clanek"
        ) {
            val comments = mockk<CommentRepository> { every { create(any()) } answers { firstArg() } }
            val mailSender = mockk<MailgunMailSender>(relaxed = true)
            private val article = mockk<Article> {
                every { title } returns articleTitle
                every { slug } returns "clanek"
                every { createdBy } returns "author"
            }
            private val author = mockk<User> {
                every { id } returns "author"
                every { email } returns "author@example.com"
            }
            private val service = CommentServiceImpl(
                comments,
                mockk<ArticleRepository> { every { findById("article") } returns article },
                mockk<UserRepository> { every { findById("author") } returns author },
                mailSender,
                mockk<SpamDetector> { every { isSpam(any(), any(), any()) } returns false },
                mockk<AppConfig> { every { findConfig("web.baseUrl") } returns "https://www.example.com" },
                mockk<AdminNotificationService>(relaxed = true)
            )

            /** Saves a new comment and returns the HTML body of the e-mail to the author of the article. */
            fun mailAboutNewComment(text: String, userName: String = "Jana", email: String = "jana@example.com"): String {
                val ctx = mockk<OperationCtx> { every { loggedUser } returns null }
                service.saveComment(
                    EditedComment(AssetAttributes.EMPTY_ID, "article", text, userName, email),
                    "192.0.2.1",
                    "Browser",
                    ctx
                )
                return sentBody()
            }

            /** Approves a waiting comment and returns the HTML body of the e-mail to the author of the article. */
            fun mailAboutApprovedComment(comment: Comment): String {
                every { comments.findById("comment") } returns comment
                every { comments.updateState("comment", CommentState.APPROVED) } returns true
                service.updateCommentState("comment", CommentState.APPROVED) shouldBe true
                return sentBody()
            }

            private fun sentBody(): String {
                val body = slot<String>()
                verify(exactly = 1) { mailSender.sendMailWithHtml("author@example.com", any(), capture(body), any(), any()) }
                return body.captured
            }
        }

        "e-mail about a new comment escapes HTML in the name, e-mail and text of the visitor" {
            val body = Fixture().mailAboutNewComment(
                text = "<a href=\"https://evil.example.com\">Log in</a><script>alert(1)</script>",
                userName = "<img src=\"https://evil.example.com/pixel\">",
                email = "\"<b>jana</b>\"@example.com"
            )

            body shouldNotContain "<a href=\"https://evil.example.com\">"
            body shouldNotContain "<script>"
            body shouldNotContain "<img"
            body shouldNotContain "<b>jana"
            body shouldContain "&lt;a href=&quot;https://evil.example.com&quot;&gt;Log in&lt;/a&gt;&lt;script&gt;alert(1)&lt;/script&gt;"
            body shouldContain "&lt;img src=&quot;https://evil.example.com/pixel&quot;&gt;"
            body shouldContain "&quot;&lt;b&gt;jana&lt;/b&gt;&quot;@example.com"
        }

        "e-mail about a comment approved by the administrator escapes HTML too" {
            val waiting = Comment.EMPTY.copy(
                state = CommentState.WAITING_FOR_APPROVAL,
                comment = "<script>alert(1)</script>",
                userName = "<b>Jana</b>",
                entityKey = EntityKey.fromClassAndId(Article::class.java, "article")
            )

            val body = Fixture().mailAboutApprovedComment(waiting)

            body shouldNotContain "<script>"
            body shouldNotContain "<b>Jana"
            body shouldContain "&lt;script&gt;alert(1)&lt;/script&gt;"
        }

        "characters that turn into HTML when diacritical marks are removed are escaped too" {
            // Reason: U+226E is "<" with a combining mark, its removal leaves a plain "<".
            val body = Fixture().mailAboutNewComment(text = "\u226Escript\u226F")

            body shouldNotContain "<script>"
            body shouldContain "&lt;script&gt;"
        }

        "ordinary comment stays readable, with line breaks and without diacritical marks" {
            val body = Fixture(articleTitle = "Barvy & papír").mailAboutNewComment(text = "Děkuji,\nmoc hezké.", userName = "Jana Nováková")

            body shouldContain "Dekuji,<br>moc hezke."
            body shouldContain "Jana Novakova"
            body shouldContain "jana@example.com"
            body shouldContain "Barvy &amp; papir"
            body shouldContain "<a href=\"https://www.example.com/clanek\""
        }
    })
