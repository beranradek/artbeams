package org.xbery.artbeams.users.password.setup.service

import io.kotest.core.spec.style.StringSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.common.authcode.service.AuthorizationCodeGenerator
import org.xbery.artbeams.common.mailer.service.TemplateMailer
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.emailtemplates.service.EmailTemplateMailer
import org.xbery.artbeams.users.password.domain.PasswordSetupData

class PasswordSetupMailerImplTest :
    StringSpec({
        "sends password setup e-mail with a token link to the customer" {
            val codeGenerator = mockk<AuthorizationCodeGenerator>()
            val templateMailer = mockk<TemplateMailer>()
            val mailer = mockk<EmailTemplateMailer>(relaxed = true)
            val appConfig = mockk<AppConfig>()
            every { codeGenerator.generateEncryptedAuthorizationCode(PasswordSetupData.TOKEN_PURPOSE, "jana@example.com") } returns "enc"
            every { templateMailer.buildWebLink("/password-setup", mapOf("token" to "enc")) } returns "https://web.test/password-setup?token=enc"
            every { appConfig.findConfig("web.name") } returns "Web"
            every { appConfig.findConfig("mailer.sender.name") } returns "Radek"

            PasswordSetupMailerImpl(codeGenerator, templateMailer, mailer, appConfig).sendPasswordSetupMail("jana@example.com")

            verify(exactly = 1) {
                mailer.send(
                    "password-setup",
                    "jana@example.com",
                    mapOf("tokenUrl" to "https://web.test/password-setup?token=enc", "webName" to "Web", "senderName" to "Radek")
                )
            }
        }
    })
