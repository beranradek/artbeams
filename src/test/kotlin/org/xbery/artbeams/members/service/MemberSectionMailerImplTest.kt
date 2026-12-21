package org.xbery.artbeams.members.service

import io.kotest.core.spec.style.StringSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.common.mailer.service.TemplateMailer
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.emailtemplates.service.EmailTemplateMailer

class MemberSectionMailerImplTest :
    StringSpec({
        "sends member section access e-mail with login and password links" {
            val templateMailer = mockk<TemplateMailer>()
            val mailer = mockk<EmailTemplateMailer>(relaxed = true)
            val appConfig = mockk<AppConfig>()
            every { templateMailer.buildWebLink("/password-recovery", emptyMap()) } returns "https://web.test/password-recovery"
            every { templateMailer.buildWebLink("/clenska-sekce", emptyMap()) } returns "https://web.test/clenska-sekce"
            every { appConfig.findConfig("member.section.path") } returns null
            every { appConfig.findConfig("web.name") } returns "Web"
            every { appConfig.findConfig("mailer.sender.name") } returns null

            MemberSectionMailerImpl(templateMailer, mailer, appConfig).sendMemberSectionLoginMail("jana@example.com")

            verify(exactly = 1) {
                mailer.send(
                    "member-section-access",
                    "jana@example.com",
                    mapOf(
                        "memberLoginUrl" to "https://web.test/clenska-sekce",
                        "forgottenPasswordUrl" to "https://web.test/password-recovery",
                        "webName" to "Web",
                        "senderName" to ""
                    )
                )
            }
        }
    })
