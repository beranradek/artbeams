package org.xbery.artbeams.emailworkflows.service

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.common.security.SecureTokens
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflow
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowRun
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowTrigger
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowDeliveryRepository
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRepository
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRunRepository
import java.time.Clock
import java.time.Instant
import java.util.UUID

/** Starts e-mail workflow runs and queues their deliveries when a trigger event happens. */
@Service
class EmailWorkflowTriggerService(
    private val workflows: EmailWorkflowRepository,
    private val runs: EmailWorkflowRunRepository,
    private val deliveries: EmailWorkflowDeliveryRepository,
    private val clock: Clock
) {
    /** Starts acquisition workflows of the product once per acquired order item. */
    @Transactional
    fun startForAcquisition(userId: String, productId: String, acquisitionId: String) {
        start(EmailWorkflowTrigger.ACQUISITION, userId, productId, acquisitionId)
    }

    /** Starts download workflows (e-mail series) of the product once per user, repeated downloads do nothing. */
    @Transactional
    fun startForDownload(userId: String, productId: String) {
        start(EmailWorkflowTrigger.DOWNLOAD, userId, productId, userId)
    }

    private fun start(trigger: EmailWorkflowTrigger, userId: String, productId: String, triggerKey: String) {
        val triggeredAt = clock.instant()
        workflows.findActiveWorkflowsForProduct(productId, trigger).forEach { workflow ->
            val run = EmailWorkflowRun(
                id = UUID.randomUUID().toString(),
                workflowId = workflow.id,
                userId = userId,
                productId = productId,
                triggerKey = triggerKey,
                unsubscribeToken = SecureTokens.generate(UNSUBSCRIBE_TOKEN_LENGTH)
            )
            // Reason: the unique run key is the idempotency guard also for concurrent triggers.
            if (runs.createIfAbsent(run, triggeredAt)) {
                queueDeliveries(run, workflow, triggeredAt)
            }
        }
    }

    private fun queueDeliveries(run: EmailWorkflowRun, workflow: EmailWorkflow, triggeredAt: Instant) {
        workflow.steps.forEach { step ->
            val dueAt = EmailWorkflowSchedule.dueAt(triggeredAt, step, workflow.timeZone)
            deliveries.append(run.id, step.id, step.emailTemplateId, dueAt, step.sendTime, workflow.timeZone)
        }
    }

    companion object {
        /** 43 alphanumeric characters carry more than 256 bits of entropy. */
        const val UNSUBSCRIBE_TOKEN_LENGTH = 43
    }
}
