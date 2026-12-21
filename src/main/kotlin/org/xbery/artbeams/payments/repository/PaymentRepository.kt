package org.xbery.artbeams.payments.repository

import org.jooq.DSLContext
import org.jooq.Field
import org.jooq.Table
import org.springframework.stereotype.Repository
import org.xbery.artbeams.common.assets.repository.AssetRepository
import org.xbery.artbeams.jooq.schema.tables.records.PaymentsRecord
import org.xbery.artbeams.jooq.schema.tables.references.ORDERS
import org.xbery.artbeams.jooq.schema.tables.references.PAYMENTS
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.payments.domain.Payment
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.domain.PaymentStatus
import org.xbery.artbeams.payments.repository.mapper.PaymentMapper
import org.xbery.artbeams.payments.repository.mapper.PaymentUnmapper
import java.time.Instant

/**
 * Repository of payment attempts. Status changes are atomic compare-and-set updates, so concurrent or repeated
 * notifications change a payment only once.
 *
 * @author Radek Beran
 */
@Repository
class PaymentRepository(
    override val dsl: DSLContext,
    override val mapper: PaymentMapper,
    override val unmapper: PaymentUnmapper
) : AssetRepository<Payment, PaymentsRecord>(dsl, mapper, unmapper) {
    override val table: Table<PaymentsRecord> = PAYMENTS
    override val idField: Field<String?> = PAYMENTS.ID

    fun findByProviderReference(provider: PaymentProvider, providerReference: String): Payment? = dsl
        .selectFrom(PAYMENTS)
        .where(PAYMENTS.PROVIDER.eq(provider.name))
        .and(PAYMENTS.PROVIDER_REFERENCE.eq(providerReference))
        .fetchOne(mapper)

    /** Payment attempts of the order, the newest first. */
    fun findByOrderId(orderId: String): List<Payment> = dsl
        .selectFrom(PAYMENTS)
        .where(PAYMENTS.ORDER_ID.eq(orderId))
        .orderBy(PAYMENTS.CREATED.desc())
        .fetch(mapper)

    /**
     * Stores the result of a successful create call: CREATED -> PENDING.
     * @return true if the payment was updated
     */
    fun markCreatedAtProvider(
        paymentId: String,
        providerReference: String,
        redirectUrl: String,
        test: Boolean,
        userId: String
    ): Boolean = dsl
        .update(PAYMENTS)
        .set(PAYMENTS.PROVIDER_REFERENCE, providerReference)
        .set(PAYMENTS.REDIRECT_URL, redirectUrl)
        .set(PAYMENTS.TEST, test)
        .set(PAYMENTS.STATUS, PaymentStatus.PENDING.name)
        .set(PAYMENTS.MODIFIED, Instant.now())
        .set(PAYMENTS.MODIFIED_BY, userId)
        .where(PAYMENTS.ID.eq(paymentId))
        .and(PAYMENTS.STATUS.eq(PaymentStatus.CREATED.name))
        .execute() == 1

    /**
     * Atomically changes the status when the current status is one of allowed predecessors of [newStatus].
     * @return true if this call changed the status
     */
    fun compareAndSetStatus(
        paymentId: String,
        newStatus: PaymentStatus,
        userId: String,
        providerStatus: String? = null,
        errorReason: String? = null,
        method: PaymentMethod? = null,
        checkedTime: Instant? = null
    ): Boolean {
        val predecessors = newStatus.allowedPredecessors().map { it.name }
        if (predecessors.isEmpty()) return false
        var update = dsl
            .update(PAYMENTS)
            .set(PAYMENTS.STATUS, newStatus.name)
            .set(PAYMENTS.MODIFIED, Instant.now())
            .set(PAYMENTS.MODIFIED_BY, userId)
        if (providerStatus != null) update = update.set(PAYMENTS.PROVIDER_STATUS, providerStatus.take(PROVIDER_STATUS_MAX))
        if (errorReason != null) update = update.set(PAYMENTS.ERROR_REASON, errorReason.take(ERROR_REASON_MAX))
        if (method != null) update = update.set(PAYMENTS.METHOD, method.name)
        if (checkedTime != null) update = update.set(PAYMENTS.STATUS_CHECKED_TIME, checkedTime)
        return update
            .where(PAYMENTS.ID.eq(paymentId))
            .and(PAYMENTS.STATUS.`in`(predecessors))
            .execute() == 1
    }

    /** Records a status verification which did not change the status (diagnostics only). */
    fun recordStatusCheck(
        paymentId: String,
        providerStatus: String,
        errorReason: String?,
        checkedTime: Instant
    ): Boolean = dsl
        .update(PAYMENTS)
        .set(PAYMENTS.PROVIDER_STATUS, providerStatus.take(PROVIDER_STATUS_MAX))
        .set(PAYMENTS.ERROR_REASON, errorReason?.take(ERROR_REASON_MAX))
        .set(PAYMENTS.STATUS_CHECKED_TIME, checkedTime)
        .where(PAYMENTS.ID.eq(paymentId))
        .execute() == 1

    /**
     * Stores the provider and transaction reference of the latest payment attempt on the order.
     * Reason: the columns orders.payment_provider/payment_reference are owned by the payments feature, so they are
     * written here (not in OrderRepository) to keep the order domain independent of payment gateways.
     */
    fun updateOrderPaymentReference(orderId: String, provider: PaymentProvider, providerReference: String): Boolean = dsl
        .update(ORDERS)
        .set(ORDERS.PAYMENT_PROVIDER, provider.name)
        .set(ORDERS.PAYMENT_REFERENCE, providerReference)
        .set(ORDERS.MODIFIED, Instant.now())
        .where(ORDERS.ID.eq(orderId))
        .execute() == 1

    companion object {
        private const val PROVIDER_STATUS_MAX = 32
        private const val ERROR_REASON_MAX = 64
    }
}
