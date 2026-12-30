package org.xbery.artbeams.salespages.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.xbery.artbeams.common.authcode.domain.AuthorizationCode
import org.xbery.artbeams.common.authcode.domain.InvalidAuthorizationCodeException
import org.xbery.artbeams.common.authcode.domain.TokenPayload
import org.xbery.artbeams.common.authcode.repository.AuthorizationCodeRepository
import org.xbery.artbeams.common.authcode.service.AuthorizationCodeGenerator
import org.xbery.artbeams.common.authcode.service.AuthorizationCodeValidator
import org.xbery.artbeams.common.mailer.service.TemplateMailer
import org.xbery.artbeams.common.security.RequestLimiter
import org.xbery.artbeams.common.security.SecureTokens
import org.xbery.artbeams.consents.domain.Consent
import org.xbery.artbeams.consents.domain.ConsentType
import org.xbery.artbeams.consents.service.ConsentService
import org.xbery.artbeams.emailtemplates.service.EmailTemplateMailer
import org.xbery.artbeams.mailing.api.ConfirmedSubscriptionResult
import org.xbery.artbeams.mailing.api.MailingApi
import org.xbery.artbeams.products.domain.Product
import java.time.Clock
import java.time.Duration

/**
 * Requests for a message about the release of a product. The visitor confirms the address by a link in our e-mail,
 * the mailing service gets the address only after that.
 * @author Radek Beran
 */
@Service
class ReleaseNotificationService(
    private val codeGenerator: AuthorizationCodeGenerator,
    private val codeValidator: AuthorizationCodeValidator,
    private val codeRepository: AuthorizationCodeRepository,
    private val emailTemplateMailer: EmailTemplateMailer,
    private val templateMailer: TemplateMailer,
    private val mailingApi: MailingApi,
    private val consentService: ConsentService,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)
    private val ipAddressLimiter = RequestLimiter(MAX_REQUESTS_FROM_IP_ADDRESS, Duration.ofHours(1))

    /**
     * Sends an e-mail with the confirmation link.
     * @return false when there were too many requests from the IP address
     */
    fun request(product: Product, email: String, ipAddress: String): Boolean {
        if (!ipAddressLimiter.tryAcquire(ipAddress)) {
            logger.warn("Too many requests for release notification of product ${product.slug} from one IP address")
            return false
        }
        val login = email.trim().lowercase()
        val purpose = purposeOf(product)
        if (codeRepository.countCreatedSince(purpose, login, clock.instant().minus(EMAIL_LIMIT_PERIOD)) >= MAX_EMAILS_TO_ADDRESS) {
            // Reason: the visitor sees the same message, so nobody can find out whether somebody else used the address.
            logger.warn("Confirmation of release notification of product ${product.slug} was not sent, the address got too many of them")
            return true
        }
        val token = codeGenerator.generateEncryptedAuthorizationCode(purpose, login)
        try {
            sendEmail(product, login, token)
        } catch (ex: Exception) {
            // Reason: e-mails that were not sent must not use up the limit of the address.
            val code = codeValidator.decryptPayloadFromCode(token, TokenPayload::class)
            codeRepository.deleteCode(code.code, code.purpose, code.userId)
            throw ex
        }
        logger.info("Confirmation of release notification of product ${product.slug} was sent")
        return true
    }

    fun isValid(product: Product, token: String): Boolean = findCode(product, token) != null

    /**
     * Adds the confirmed address to the mailing group and records the consent with news. A repeated confirmation does no harm.
     * Somebody who unsubscribed before the request is subscribed again, but not by a link that was already used.
     */
    fun confirm(product: Product, token: String, mailingGroupId: String, ipAddress: String): ReleaseNotificationResult {
        val code = findCode(product, token) ?: return ReleaseNotificationResult.INVALID
        val email = code.userId
        findConsentGivenBy(code, product)?.let {
            return if (it.isValid()) ReleaseNotificationResult.DONE else ReleaseNotificationResult.INVALID
        }
        when (mailingApi.subscribeWithConfirmedConsent(email, mailingGroupId, ipAddress)) {
            ConfirmedSubscriptionResult.REFUSED -> return ReleaseNotificationResult.REFUSED

            // Reason: earlier consents ended when the person unsubscribed, the application may not know about it.
            ConfirmedSubscriptionResult.RESUBSCRIBED -> consentService.revokeConsent(email, ConsentType.NEWS)

            ConfirmedSubscriptionResult.SUBSCRIBED -> Unit
        }
        consentService.giveConsentOnce(email, ConsentType.NEWS, product.id, code.created)
        logger.info("Visitor was added to the release notification of product ${product.slug}")
        return ReleaseNotificationResult.DONE
    }

    /** Addresses that nobody confirmed do not stay in the application. */
    fun deleteExpiredRequests(): Int = codeRepository.deleteExpired(PURPOSE_PREFIX, clock.instant())

    private fun sendEmail(product: Product, email: String, token: String) = emailTemplateMailer.send(
        EMAIL_TEMPLATE_KEY,
        email,
        mapOf(
            "confirmationUrl" to templateMailer.buildWebLink(confirmationPath(product), mapOf(SecureTokens.TOKEN_PARAM_NAME to token)),
            "productTitle" to product.title
        )
    )

    private fun findCode(product: Product, token: String): AuthorizationCode? = try {
        codeValidator.validateEncryptedAuthorizationCode(token, purposeOf(product))
    } catch (_: InvalidAuthorizationCodeException) {
        null
    }

    private fun findConsentGivenBy(code: AuthorizationCode, product: Product): Consent? = consentService
        .findAllConsents(code.userId, ConsentType.NEWS)
        .firstOrNull { it.originProductId == product.id && it.validFrom >= code.created }

    companion object {
        const val EMAIL_TEMPLATE_KEY = "release-notification-confirmation"
        const val MAX_REQUESTS_FROM_IP_ADDRESS = 20
        const val MAX_EMAILS_TO_ADDRESS = 3
        val EMAIL_LIMIT_PERIOD: Duration = Duration.ofDays(1)
        private const val PURPOSE_PREFIX = "release-notify:"

        fun confirmationPath(product: Product): String = "/produkt/${product.slug}/upozornit/potvrdit"

        /** A link for one product must not work for another one. */
        internal fun purposeOf(product: Product): String = PURPOSE_PREFIX + product.id
    }
}
