package org.xbery.artbeams.emailworkflows.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.common.security.SecureTokens
import org.xbery.artbeams.common.tasks.service.BackgroundTaskService
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesStart
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesTasks
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflow
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowConsentBasis
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowRun
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowTrigger
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowDeliveryRepository
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRepository
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRunRepository
import org.xbery.artbeams.userproducts.repository.UserProductRepository
import java.time.Clock
import java.time.Instant
import java.util.UUID

/** Starts e-mail workflow runs and plans their deliveries when a trigger event happens. */
@Service
class EmailWorkflowTriggerService(
    private val workflows: EmailWorkflowRepository,
    private val runs: EmailWorkflowRunRepository,
    private val deliveries: EmailWorkflowDeliveryRepository,
    private val userProducts: UserProductRepository,
    private val taskService: BackgroundTaskService,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /**
     * Requests the start of download workflows (e-mail series) of the product. Repeated downloads do nothing.
     * A paid product starts a series once per paid order item, so a new purchase after a refund starts it again.
     * A free product starts a series once per user and requires the NEWS consent of the recipient.
     *
     * Call it in the transaction that records the download, the series is started in the background after the commit.
     */
    fun scheduleForDownload(userId: String, productId: String, paidProduct: Boolean) {
        if (!paidProduct) {
            schedule(EmailSeriesStart(EmailWorkflowTrigger.DOWNLOAD, EmailWorkflowConsentBasis.NEWS, userId, productId, userId))
            return
        }
        val orderItemId = userProducts.findFirstEligibleOrderItemId(userId, productId)
        if (orderItemId == null) {
            logger.warn("No paid order of product {} for user {}, e-mail series not started", productId, userId)
            return
        }
        schedule(EmailSeriesStart(EmailWorkflowTrigger.DOWNLOAD, EmailWorkflowConsentBasis.PURCHASE, userId, productId, orderItemId))
    }

    /**
     * Requests the start of acquisition workflows of a free product. Call it in the transaction that records the acquisition.
     * A paid order starts them by [startForAcquisition] as one of the steps after payment.
     */
    fun scheduleForFreeAcquisition(userId: String, productId: String, orderItemId: String) {
        schedule(EmailSeriesStart(EmailWorkflowTrigger.ACQUISITION, EmailWorkflowConsentBasis.NEWS, userId, productId, orderItemId))
    }

    private fun schedule(start: EmailSeriesStart) {
        // Reason: workflows are loaded in the background, so an error in their data cannot break the download.
        if (!workflows.hasActiveWorkflow(start.productId, start.trigger)) return
        // Reason: a workflow could be added after the previous download, so a finished task is repeated. The unique key of the run ensures
        // that no series starts twice.
        taskService.restart(EmailSeriesTasks.START, start.taskKey, start.taskOwner, notDoneAfter = clock.instant())
    }

    /**
     * Starts acquisition workflows of the product once per paid order item.
     * @return false when the order was refunded in the meantime
     */
    @Transactional
    fun startForAcquisition(userId: String, productId: String, orderItemId: String): Boolean {
        // Reason: see start().
        if (!userProducts.lockPaidOrderOfItem(orderItemId)) return false
        createRuns(EmailSeriesStart(EmailWorkflowTrigger.ACQUISITION, EmailWorkflowConsentBasis.PURCHASE, userId, productId, orderItemId))
        return true
    }

    /**
     * Starts the requested workflows.
     * @return false when the purchase was refunded in the meantime
     */
    @Transactional
    fun start(start: EmailSeriesStart): Boolean {
        if (start.consentBasis != EmailWorkflowConsentBasis.PURCHASE) {
            createRuns(start)
            return true
        }
        // Reason: the paid orders can change after the request. The lock makes a refund wait, so that it finds the new run and cancels it.
        val orderItemId = userProducts.lockFirstEligibleOrderItemId(start.userId, start.productId) ?: return false
        createRuns(start.copy(triggerKey = orderItemId))
        return true
    }

    private fun createRuns(start: EmailSeriesStart) {
        val triggeredAt = clock.instant()
        workflows.findActiveWorkflowsForProduct(start.productId, start.trigger).forEach { workflow ->
            val run = EmailWorkflowRun(
                id = UUID.randomUUID().toString(),
                workflowId = workflow.id,
                userId = start.userId,
                productId = start.productId,
                triggerKey = start.triggerKey,
                unsubscribeToken = SecureTokens.generate(UNSUBSCRIBE_TOKEN_LENGTH),
                consentBasis = start.consentBasis
            )
            // Reason: the unique run key is the idempotency guard also for concurrent triggers.
            if (runs.createIfAbsent(run, triggeredAt)) {
                planDeliveries(run, workflow, triggeredAt)
            }
        }
    }

    private fun planDeliveries(run: EmailWorkflowRun, workflow: EmailWorkflow, triggeredAt: Instant) {
        workflow.steps.forEach { step ->
            val dueAt = EmailWorkflowSchedule.dueAt(triggeredAt, step, workflow.timeZone)
            val deliveryId = deliveries.append(run.id, step.id, step.emailTemplateId, dueAt, step.sendTime, workflow.timeZone)
            taskService.addOrReopen(EmailSeriesTasks.DELIVERY, deliveryId, EmailSeriesTasks.ownerOfRun(run.id), dueAt)
        }
    }

    companion object {
        /** 43 alphanumeric characters carry more than 256 bits of entropy. */
        const val UNSUBSCRIBE_TOKEN_LENGTH = 43
    }
}
