package org.xbery.artbeams.postpayment.service

import org.slf4j.LoggerFactory
import org.springframework.core.task.TaskRejectedException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.repository.OrderItemRepository
import org.xbery.artbeams.orders.repository.OrderRepository
import org.xbery.artbeams.postpayment.domain.PostPaymentTask
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskStatus
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskType
import org.xbery.artbeams.postpayment.job.PostPaymentTaskJob
import org.xbery.artbeams.postpayment.repository.PostPaymentTaskRepository
import java.time.Clock
import java.time.Duration

/** Schedules the steps that follow a payment and lets the administrator see and repeat them. */
@Service
class PostPaymentTaskService(
    private val taskRepository: PostPaymentTaskRepository,
    private val orderRepository: OrderRepository,
    private val orderItemRepository: OrderItemRepository,
    private val activityLogService: UserActivityLogService,
    private val job: PostPaymentTaskJob,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /**
     * Schedules all steps of an order that was just paid. Call it in the transaction that marks the order as paid:
     * then a paid order always has its tasks, also when the application stops right after the payment.
     */
    @Transactional
    fun scheduleForPaidOrder(orderId: String) {
        val now = clock.instant()
        taskRepository.addOrReopen(orderId, PostPaymentTaskType.ACCESS_EMAIL, orderId, now)
        orderItemRepository.findByOrderId(orderId).forEach { item ->
            taskRepository.addOrReopen(orderId, PostPaymentTaskType.EMAIL_WORKFLOW, item.id, now)
            taskRepository.addOrReopen(orderId, PostPaymentTaskType.MAILING_GROUP, item.id, now)
        }
        processAfterCommit()
    }

    /**
     * Sends the access e-mail of a paid order again (administration), also when it was already sent.
     * @return false when nothing was scheduled, because the e-mail is being sent now or was sent a moment ago
     */
    @Transactional
    fun resendAccessEmail(orderId: String, adminUserId: String): Boolean {
        val order = requirePaidOrder(orderId)
        val now = clock.instant()
        val scheduled = taskRepository.restart(orderId, PostPaymentTaskType.ACCESS_EMAIL, orderId, now, now.minus(MIN_RESEND_INTERVAL))
        if (scheduled) {
            logRepeated(order, adminUserId, PostPaymentTaskType.ACCESS_EMAIL)
            processAfterCommit()
        }
        return scheduled
    }

    /** Repeats failed steps of a paid order other than the access e-mail (administration). Returns the number of repeated steps. */
    @Transactional
    fun repeatFailedSteps(orderId: String, adminUserId: String): Int {
        val order = requirePaidOrder(orderId)
        val now = clock.instant()
        val failed = findByOrderId(orderId).filter { it.status == PostPaymentTaskStatus.FAILED && it.type != PostPaymentTaskType.ACCESS_EMAIL }
        failed.forEach { task ->
            taskRepository.addOrReopen(orderId, task.type, task.subjectId, now)
            logRepeated(order, adminUserId, task.type)
        }
        if (failed.isNotEmpty()) processAfterCommit()
        return failed.size
    }

    fun findByOrderId(orderId: String): List<PostPaymentTask> = taskRepository.findByOrderIds(listOf(orderId))

    /** Tasks of the orders by order ID. Orders paid before the tasks were introduced have none. */
    fun findByOrderIds(orderIds: Collection<String>): Map<String, List<PostPaymentTask>> =
        taskRepository.findByOrderIds(orderIds).groupBy { it.orderId }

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

    private fun processAfterCommit() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            processNow()
            return
        }
        TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
            override fun afterCommit() = processNow()
        })
    }

    private fun processNow() {
        try {
            job.processNow()
        } catch (e: TaskRejectedException) {
            logger.warn("Post-payment tasks will be processed by the next scheduled run: {}", e.message)
        }
    }

    companion object {
        /** Protects the customer from two e-mails after a double click. */
        private val MIN_RESEND_INTERVAL = Duration.ofMinutes(1)
        private const val MAX_LISTED_ORDERS = 20
    }
}
