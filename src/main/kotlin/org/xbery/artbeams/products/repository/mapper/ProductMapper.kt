package org.xbery.artbeams.products.repository.mapper

import org.jooq.RecordMapper
import org.springframework.stereotype.Component
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.jooq.schema.tables.records.ProductsRecord
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product

/**
 * @author Radek Beran
 */
@Component
class ProductMapper : RecordMapper<ProductsRecord, Product> {

    override fun map(record: ProductsRecord): Product = Product(
        common = AssetAttributes(
            id = requireNotNull(record.id),
            created = requireNotNull(record.created),
            createdBy = requireNotNull(record.createdBy),
            modified = requireNotNull(record.modified),
            modifiedBy = requireNotNull(record.modifiedBy)
        ),
        slug = requireNotNull(record.slug),
        title = requireNotNull(record.title),
        subtitle = record.subtitle,
        fileName = record.filename,
        listingImage = record.listingImage,
        image = record.image,
        confirmationMailingGroupId = record.confirmationMailingGroupId,
        mailingGroupId = record.mailingGroupId,
        priceRegular = Price(
            price = requireNotNull(record.priceRegular),
            currency = Price.DEFAULT_CURRENCY
        ),
        priceDiscounted = record.priceDiscounted?.let {
            Price(
                price = requireNotNull(it),
                currency = Price.DEFAULT_CURRENCY
            )
        },
        simpleShopProductId = record.simpleShopProductId,
        availableForSale = requireNotNull(record.availableForSale),
        returnPeriodDays = record.returnPeriodDays,
        waitlistMailingGroupId = record.waitlistMailingGroupId
    )
}
