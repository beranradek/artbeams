package org.xbery.artbeams.refunds.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.xbery.artbeams.common.tasks.service.BackgroundTaskErrors
import org.xbery.artbeams.config.repository.AppConfig
import org.xbery.artbeams.emailtemplates.service.EmailTemplateMailer
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.users.service.UserService

/** Informs the customer that the money for the order was refunded. */
@Service
class RefundMailer(
    private val userService: UserService,
    private val emailTemplateMailer: EmailTemplateMailer,
    private val appConfig: AppConfig
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /** A failure is logged only: the refund itself is already recorded and must stay recorded. */
    fun sendOrderRefundedMail(order: Order) {
        try {
            val user = requireNotNull(userService.findById(order.common.createdBy)) { "Customer of order ${order.id} not found" }
            val recipient = user.email?.trim()?.takeIf { it.isNotEmpty() } ?: user.login
            emailTemplateMailer.send(
                TEMPLATE_KEY,
                recipient,
                mapOf(
                    "orderNumber" to order.orderNumber,
                    "webName" to (appConfig.findConfig("web.name") ?: ""),
                    "senderName" to (appConfig.findConfig("mailer.sender.name") ?: "")
                )
            )
            logger.info("Sent refund e-mail for order {}", order.id)
        } catch (ex: Exception) {
            // Reason: the message and stack trace can contain a response of the mail service with personal data.
            logger.error("Failed to send refund e-mail for order ${order.id}: ${BackgroundTaskErrors.describe(ex)}")
        }
    }

    companion object {
        const val TEMPLATE_KEY = "order-refunded"
    }
}
