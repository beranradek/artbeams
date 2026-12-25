package org.xbery.artbeams.postpayment.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.common.tasks.service.BackgroundTaskService
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.repository.OrderItemRepository
import org.xbery.artbeams.orders.repository.OrderRepository
import org.xbery.artbeams.postpayment.domain.PostPaymentTask
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskType
import org.xbery.artbeams.postpayment.repository.PostPaymentTaskRepository
import java.time.Clock
import java.time.Duration

/** Schedules the steps that follow a payment and lets the administrator see and repeat them. */
@Service
class PostPaymentTaskService(
    private val taskService: BackgroundTaskService,
    private val taskRepository: PostPaymentTaskRepository,
    private val orderRepository: OrderRepository,
    private val orderItemRepository: OrderItemRepository,
    private val activityLogService: UserActivityLogService,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /**
     * Schedules all steps of an order that was just paid. Call it in the transaction that marks the order as paid:
     * then a paid order always has its tasks, also when the application stops right after the payment.
     */
    @Transactional
    fun scheduleForPaidOrder(orderId: String) {
        val owner = PostPaymentTask.ownerOf(orderId)
        taskService.addOrReopen(PostPaymentTaskType.ACCESS_EMAIL.kind, orderId, owner)
        orderItemRepository.findByOrderId(orderId).forEach { item ->
            taskService.addOrReopen(PostPaymentTaskType.EMAIL_WORKFLOW.kind, item.id, owner)
            taskService.addOrReopen(PostPaymentTaskType.MAILING_GROUP.kind, item.id, owner)
        }
    }

    /**
     * Sends the access e-mail of a paid order again (administration), also when it was already sent.
     * @return false when nothing was scheduled, because the e-mail is being sent now or was sent a moment ago
     */
    @Transactional
    fun resendAccessEmail(orderId: String, adminUserId: String): Boolean {
        val order = requirePaidOrder(orderId)
        val scheduled = taskService.restart(
            PostPaymentTaskType.ACCESS_EMAIL.kind,
            orderId,
            PostPaymentTask.ownerOf(orderId),
            notDoneAfter = clock.instant().minus(MIN_RESEND_INTERVAL)
        )
        if (scheduled) {
            logRepeated(order, adminUserId, PostPaymentTaskType.ACCESS_EMAIL)
        }
        return scheduled
    }

    /** Repeats failed steps of a paid order other than the access e-mail (administration). Returns the number of repeated steps. */
    @Transactional
    fun repeatFailedSteps(orderId: String, adminUserId: String): Int {
        val order = requirePaidOrder(orderId)
        val failed = findByOrderId(orderId).filter { it.status == BackgroundTaskStatus.FAILED && it.type != PostPaymentTaskType.ACCESS_EMAIL }
        failed.forEach { task ->
            taskService.addOrReopen(task.type.kind, task.subjectId, PostPaymentTask.ownerOf(orderId))
            logRepeated(order, adminUserId, task.type)
        }
        return failed.size
    }

    fun findByOrderId(orderId: String): List<PostPaymentTask> = findByOrderIds(listOf(orderId))[orderId].orEmpty()

    /** Tasks of the orders by order ID. Orders paid before the tasks were introduced have none. */
    fun findByOrderIds(orderIds: Collection<String>): Map<String, List<PostPaymentTask>> =
        taskService.findByOwners(PostPaymentTask.OWNER_TYPE, orderIds).mapNotNull(PostPaymentTask::of).groupBy { it.orderId }

    /** Call it in the transaction that deletes the order. */
    fun deleteByOrderId(orderId: String) {
        taskService.deleteByOwner(PostPaymentTask.ownerOf(orderId))
    }

    /** IDs and numbers of paid orders with a step that failed for good, the newest failure first. */
    fun findOrdersWithFailedStep(): Map<String, String> = taskRepository.findPaidOrdersWithFailedTask(MAX_LISTED_ORDERS)

    private fun requirePaidOrder(orderId: String): Order {
        val order = orderRepository.requireById(orderId)
        require(order.state.isAfterPayment()) { "Order ${order.orderNumber} is not paid (state ${order.state})" }
        return order
    }

    private fun logRepeated(order: Order, adminUserId: String, type: PostPaymentTaskType) {
        logger.info("Administrator {} repeated post-payment step {} of order {}", adminUserId, type, order.id)
        activityLogService.logActivity(
            userId = adminUserId,
            actionType = ActionType.POST_PAYMENT_STEP_REPEATED,
            entityType = EntityType.ORDER,
            entityId = order.id,
            details = "${type.label}, order number: ${order.orderNumber}"
        )
    }

    companion object {
        /** Protects the customer from two e-mails after a double click. */
        private val MIN_RESEND_INTERVAL = Duration.ofMinutes(1)
        private const val MAX_LISTED_ORDERS = 20
    }
}
