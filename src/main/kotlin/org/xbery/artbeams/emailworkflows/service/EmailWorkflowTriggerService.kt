package org.xbery.artbeams.emailworkflows.service

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.xbery.artbeams.common.security.SecureTokens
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

/** Starts e-mail workflow runs and queues their deliveries when a trigger event happens. */
@Service
class EmailWorkflowTriggerService(
    private val workflows: EmailWorkflowRepository,
    private val runs: EmailWorkflowRunRepository,
    private val deliveries: EmailWorkflowDeliveryRepository,
    private val userProducts: UserProductRepository,
    private val clock: Clock
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    /**
     * Starts acquisition workflows of the product once per acquired order item.
     * @param purchased true for a paid order (purchase is the consent basis), false for a free product
     */
    @Transactional
    fun startForAcquisition(userId: String, productId: String, acquisitionId: String, purchased: Boolean) {
        start(EmailWorkflowTrigger.ACQUISITION, userId, productId, acquisitionId, basis(purchased))
    }

    /**
     * Starts download workflows (e-mail series) of the product. Repeated downloads do nothing.
     * A paid product starts a series once per paid order item, so a new purchase after a refund starts it again.
     * A free product starts a series once per user and requires the NEWS consent of the recipient.
     */
    @Transactional
    fun startForDownload(userId: String, productId: String, paidProduct: Boolean) {
        if (!paidProduct) {
            start(EmailWorkflowTrigger.DOWNLOAD, userId, productId, userId, EmailWorkflowConsentBasis.NEWS)
            return
        }
        val orderItemId = userProducts.findFirstEligibleOrderItemId(userId, productId)
        if (orderItemId == null) {
            logger.warn("No paid order of product {} for user {}, e-mail series not started", productId, userId)
            return
        }
        start(EmailWorkflowTrigger.DOWNLOAD, userId, productId, orderItemId, EmailWorkflowConsentBasis.PURCHASE)
    }

    private fun basis(purchased: Boolean): EmailWorkflowConsentBasis =
        if (purchased) EmailWorkflowConsentBasis.PURCHASE else EmailWorkflowConsentBasis.NEWS

    private fun start(
        trigger: EmailWorkflowTrigger,
        userId: String,
        productId: String,
        triggerKey: String,
        consentBasis: EmailWorkflowConsentBasis
    ) {
        val triggeredAt = clock.instant()
        workflows.findActiveWorkflowsForProduct(productId, trigger).forEach { workflow ->
            val run = EmailWorkflowRun(
                id = UUID.randomUUID().toString(),
                workflowId = workflow.id,
                userId = userId,
                productId = productId,
                triggerKey = triggerKey,
                unsubscribeToken = SecureTokens.generate(UNSUBSCRIBE_TOKEN_LENGTH),
                consentBasis = consentBasis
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
