package org.xbery.artbeams.postpayment.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.xbery.artbeams.admin.notification.AdminNotificationService
import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskKind
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskLink
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskResult
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.common.tasks.domain.PermanentTaskFailureException
import org.xbery.artbeams.common.tasks.domain.RetryPolicy
import org.xbery.artbeams.common.tasks.service.BackgroundTaskFailure
import org.xbery.artbeams.common.tasks.service.BackgroundTaskHandler
import org.xbery.artbeams.common.tasks.service.BackgroundTaskService
import org.xbery.artbeams.emailworkflows.service.EmailWorkflowTriggerService
import org.xbery.artbeams.mailing.api.MailingApi
import org.xbery.artbeams.members.service.MemberSectionMailer
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderItem
import org.xbery.artbeams.orders.repository.OrderItemRepository
import org.xbery.artbeams.orders.repository.OrderRepository
import org.xbery.artbeams.postpayment.domain.PostPaymentTask
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskType
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.systemevents.domain.SystemEventType
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import org.xbery.artbeams.users.domain.CommonRoles
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.password.setup.service.PasswordSetupMailer
import org.xbery.artbeams.users.repository.UserRepository
import java.time.Clock

/** Performs the steps that follow a payment. */
@Service
class PostPaymentTaskHandler(
    private val taskService: BackgroundTaskService,
    private val orderRepository: OrderRepository,
    private val orderItemRepository: OrderItemRepository,
    private val userRepository: UserRepository,
    private val productService: ProductService,
    private val passwordSetupMailer: PasswordSetupMailer,
    private val memberSectionMailer: MemberSectionMailer,
    private val emailWorkflowTriggerService: EmailWorkflowTriggerService,
    private val mailingApi: MailingApi,
    private val adminNotificationService: AdminNotificationService,
    private val systemEventLogService: SystemEventLogService,
    private val clock: Clock
) : BackgroundTaskHandler {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override val kinds: Set<BackgroundTaskKind> = PostPaymentTaskType.entries.map { it.kind }.toSet()

    override val retryPolicy: RetryPolicy = RETRY_POLICY

    override fun execute(task: BackgroundTask): BackgroundTaskResult {
        val order = findOrder(task) ?: return BackgroundTaskResult.Cancelled("Order does not exist")
        if (!order.state.isAfterPayment()) return BackgroundTaskResult.Cancelled("Order is in state ${order.state}")
        when (requireType(task)) {
            PostPaymentTaskType.ACCESS_EMAIL -> {
                sendAccessEmail(order)
            }

            PostPaymentTaskType.EMAIL_WORKFLOW -> {
                if (!startEmailWorkflow(order, requireItem(order, task.key))) return BackgroundTaskResult.Cancelled("Order was refunded")
            }

            PostPaymentTaskType.MAILING_GROUP -> {
                subscribeToMailingGroup(order, requireItem(order, task.key))
            }

            PostPaymentTaskType.ADMIN_ALERT -> {
                sendAdminAlert(order)
            }
        }
        return BackgroundTaskResult.Done
    }

    override fun onGivenUp(task: BackgroundTask) {
        val orderId = requireNotNull(task.owner).id
        // Reason: a failed alert must not start another alert.
        if (requireType(task) != PostPaymentTaskType.ADMIN_ALERT) {
            taskService.restart(PostPaymentTaskType.ADMIN_ALERT.kind, orderId, task.owner, notDoneAfter = clock.instant())
        }
    }

    override fun onFailedAttempt(failure: BackgroundTaskFailure) {
        val task = failure.task
        if (failure.nextAttemptAt != null && task.attempts > 1) return
        val order = findOrder(task) ?: return
        val step = "${requireType(task).label} of paid order ${order.orderNumber} failed"
        systemEventLogService.logError(
            ctx = null,
            eventType = SystemEventType.POST_PAYMENT_PROCESSING_FAILED,
            message = if (failure.nextAttemptAt == null) {
                "$step, no more automatic attempts (attempts: ${task.attempts}). Solve it in the order detail."
            } else {
                "$step, it will be repeated automatically"
            },
            throwable = failure.error,
            entityType = PostPaymentTask.OWNER_TYPE,
            entityId = order.id,
            details = failure.reason
        )
    }

    override fun adminLinks(tasks: List<BackgroundTask>): Map<String, List<BackgroundTaskLink>> {
        val orderNumbers = orderRepository.findOrderNumbers(tasks.mapNotNull { it.owner?.id }.distinct())
        return tasks.associate { task ->
            val orderId = task.owner?.id
            task.id to listOfNotNull(orderNumbers[orderId]?.let { BackgroundTaskLink("Order $it", "/admin/orders/$orderId") })
        }
    }

    private fun requireType(task: BackgroundTask): PostPaymentTaskType = requireNotNull(PostPaymentTaskType.ofKind(task.kind))

    private fun findOrder(task: BackgroundTask): Order? = orderRepository.findById(requireNotNull(task.owner).id)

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

    private fun startEmailWorkflow(order: Order, item: OrderItem): Boolean =
        emailWorkflowTriggerService.startForAcquisition(order.common.createdBy, item.productId, item.id)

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
        val failedSteps = taskService
            .findByOwners(PostPaymentTask.OWNER_TYPE, listOf(order.id))
            .mapNotNull(PostPaymentTask::of)
            .filter { it.status == BackgroundTaskStatus.FAILED && it.type != PostPaymentTaskType.ADMIN_ALERT }
            .map { "${it.type.label}: ${it.lastError.orEmpty()}" }
        // Reason: the administrator may have solved everything before the alert could be sent.
        if (failedSteps.isNotEmpty()) {
            adminNotificationService.sendPostPaymentFailureAlert(order, failedSteps)
        }
    }

    private fun requireItem(order: Order, itemId: String): OrderItem =
        orderItemRepository.findByOrderId(order.id).find { it.id == itemId }
            ?: throw PermanentTaskFailureException("Order item $itemId does not exist")

    private fun requireUser(order: Order): User = userRepository.findByIdWithRoles(order.common.createdBy)
        ?: throw PermanentTaskFailureException("Customer of the order does not exist")

    companion object {
        val RETRY_POLICY = RetryPolicy.ONE_DAY
    }
}
