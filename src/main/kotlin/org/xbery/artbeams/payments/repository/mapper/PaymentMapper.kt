package org.xbery.artbeams.payments.repository.mapper

import org.jooq.RecordMapper
import org.springframework.stereotype.Component
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.jooq.schema.tables.records.PaymentsRecord
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.payments.domain.MinorUnitAmount
import org.xbery.artbeams.payments.domain.Payment
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.domain.PaymentStatus

/**
 * Maps payments record to [Payment].
 *
 * @author Radek Beran
 */
@Component
class PaymentMapper : RecordMapper<PaymentsRecord, Payment> {

    override fun map(record: PaymentsRecord): Payment = Payment(
        common = AssetAttributes(
            id = requireNotNull(record.id),
            created = requireNotNull(record.created),
            createdBy = requireNotNull(record.createdBy),
            modified = requireNotNull(record.modified),
            modifiedBy = requireNotNull(record.modifiedBy)
        ),
        orderId = requireNotNull(record.orderId),
        provider = PaymentProvider.valueOf(requireNotNull(record.provider)),
        method = PaymentMethod.valueOf(requireNotNull(record.method)),
        providerReference = record.providerReference,
        status = PaymentStatus.valueOf(requireNotNull(record.status)),
        amount = MinorUnitAmount(requireNotNull(record.amountMinor), requireNotNull(record.currency)),
        test = requireNotNull(record.test),
        redirectUrl = record.redirectUrl,
        providerStatus = record.providerStatus,
        errorReason = record.errorReason,
        statusChecked = record.statusCheckedTime
    )
}
