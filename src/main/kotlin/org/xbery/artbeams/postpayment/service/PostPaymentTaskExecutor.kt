package org.xbery.artbeams.postpayment.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.xbery.artbeams.admin.notification.AdminNotificationService
import org.xbery.artbeams.emailworkflows.service.EmailWorkflowTriggerService
import org.xbery.artbeams.mailing.api.MailingApi
import org.xbery.artbeams.members.service.MemberSectionMailer
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderItem
import org.xbery.artbeams.orders.repository.OrderItemRepository
import org.xbery.artbeams.postpayment.domain.PermanentTaskFailureException
import org.xbery.artbeams.postpayment.domain.PostPaymentTask
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskStatus
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskType
import org.xbery.artbeams.postpayment.repository.PostPaymentTaskRepository
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.users.domain.CommonRoles
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.password.setup.service.PasswordSetupMailer
import org.xbery.artbeams.users.repository.UserRepository

/** Performs one attempt of a post-payment task. Throws an exception when the attempt fails. */
@Service
class PostPaymentTaskExecutor(
    private val taskRepository: PostPaymentTaskRepository,
    private val orderItemRepository: OrderItemRepository,
    private val userRepository: UserRepository,
    private val productService: ProductService,
    private val passwordSetupMailer: PasswordSetupMailer,
    private val memberSectionMailer: MemberSectionMailer,
    private val emailWorkflowTriggerService: EmailWorkflowTriggerService,
    private val mailingApi: MailingApi,
    private val adminNotificationService: AdminNotificationService
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    fun execute(task: PostPaymentTask, order: Order) {
        when (task.type) {
            PostPaymentTaskType.ACCESS_EMAIL -> sendAccessEmail(order)
            PostPaymentTaskType.EMAIL_WORKFLOW -> startEmailWorkflow(order, requireItem(task))
            PostPaymentTaskType.MAILING_GROUP -> subscribeToMailingGroup(order, requireItem(task))
            PostPaymentTaskType.ADMIN_ALERT -> sendAdminAlert(order)
        }
    }

    private fun sendAccessEmail(order: Order) {
        val user = requireUser(order)
        if (!user.login.contains('@')) {
            throw PermanentTaskFailureException("Login of the customer is not an e-mail address")
        }
        // Reason: the state of the user is read at each attempt. A customer who set the password in the meantime (e.g. by the password
        // recovery) gets the login information, others get a link with a new token that is valid from the time of this attempt.
        if (user.roles.any { it.name == CommonRoles.MEMBER.roleName } && user.password.isNotEmpty()) {
            memberSectionMailer.sendMemberSectionLoginMail(user.login)
            logger.info("Sent member section login e-mail to user {} for order {}", user.id, order.id)
        } else {
            passwordSetupMailer.sendPasswordSetupMail(user.login)
            logger.info("Sent password setup e-mail to user {} for order {}", user.id, order.id)
        }
    }

    private fun startEmailWorkflow(order: Order, item: OrderItem) {
        emailWorkflowTriggerService.startForAcquisition(order.common.createdBy, item.productId, item.id, purchased = true)
    }

    private fun subscribeToMailingGroup(order: Order, item: OrderItem) {
        val mailingGroupId = productService
            .findProducts()
            .find { it.id == item.productId }
            ?.mailingGroupId
            ?.takeIf { it.isNotBlank() } ?: return
        val user = requireUser(order)
        val userName = "${user.firstName} ${user.lastName}".trim().ifEmpty { user.login }
        // Reason: IP address of the customer is not known here, the payment is confirmed by the payment provider.
        mailingApi.subscribeToGroup(user.login, userName, mailingGroupId, null)
        logger.info("Subscribed user {} to mailing group {} for order {}", user.id, mailingGroupId, order.id)
    }

    private fun sendAdminAlert(order: Order) {
        val failedSteps = taskRepository
            .findByOrderIds(listOf(order.id))
            .filter { it.status == PostPaymentTaskStatus.FAILED && it.type != PostPaymentTaskType.ADMIN_ALERT }
            .map { "${it.type.label}: ${it.lastError.orEmpty()}" }
        // Reason: the administrator may have solved everything before the alert could be sent.
        if (failedSteps.isNotEmpty()) {
            adminNotificationService.sendPostPaymentFailureAlert(order, failedSteps)
        }
    }

    private fun requireItem(task: PostPaymentTask): OrderItem =
        orderItemRepository.findByOrderId(task.orderId).find { it.id == task.subjectId }
            ?: throw PermanentTaskFailureException("Order item ${task.subjectId} does not exist")

    private fun requireUser(order: Order): User = userRepository.findByIdWithRoles(order.common.createdBy)
        ?: throw PermanentTaskFailureException("Customer of the order does not exist")
}
