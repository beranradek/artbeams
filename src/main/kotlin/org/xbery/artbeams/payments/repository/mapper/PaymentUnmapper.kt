package org.xbery.artbeams.payments.repository.mapper

import org.jooq.RecordUnmapper
import org.springframework.stereotype.Component
import org.xbery.artbeams.jooq.schema.tables.records.PaymentsRecord
import org.xbery.artbeams.jooq.schema.tables.references.PAYMENTS
import org.xbery.artbeams.payments.domain.Payment

/**
 * Maps [Payment] to payments record.
 *
 * @author Radek Beran
 */
@Component
class PaymentUnmapper : RecordUnmapper<Payment, PaymentsRecord> {

    override fun unmap(payment: Payment): PaymentsRecord {
        val record = PAYMENTS.newRecord()
        record.id = payment.common.id
        record.created = payment.common.created
        record.createdBy = payment.common.createdBy
        record.modified = payment.common.modified
        record.modifiedBy = payment.common.modifiedBy
        record.orderId = payment.orderId
        record.provider = payment.provider.name
        record.method = payment.method.name
        record.providerReference = payment.providerReference
        record.status = payment.status.name
        record.amountMinor = payment.amount.value
        record.currency = payment.amount.currency
        record.test = payment.test
        record.redirectUrl = payment.redirectUrl
        record.providerStatus = payment.providerStatus
        record.errorReason = payment.errorReason
        record.statusCheckedTime = payment.statusChecked
        return record
    }
}
