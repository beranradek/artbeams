package org.xbery.artbeams.emailtemplates.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.emailtemplates.repository.EmailTemplateRepository

class EmailTemplateServiceTest :
    StringSpec({
        fun repository() = mockk<EmailTemplateRepository> {
            every { findByKey(any()) } returns null
            every { save(any()) } answers { firstArg() }
        }

        "a subject is stored without spaces around it" {
            EmailTemplateService(repository()).create("news", " Novinky \n", "<p>x</p>", "u1").subject shouldBe "Novinky"
        }

        "a subject cannot add another header of the e-mail" {
            listOf("News\r\nBcc: x@example.com", "News\nx", "News\u0000x").forEach { subject ->
                withClue(subject) {
                    val repository = repository()
                    shouldThrow<IllegalArgumentException> { EmailTemplateService(repository).create("news", subject, "<p>x</p>", "u1") }
                    verify(exactly = 0) { repository.save(any()) }
                }
            }
        }
    })
