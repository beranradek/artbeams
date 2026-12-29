package org.xbery.artbeams.products.domain

import org.xbery.artbeams.common.assets.domain.Asset
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.prices.domain.Price

/**
 * Product entity.
 * @author Radek Beran
 */
data class Product(
    override val common: AssetAttributes,
    val slug: String,
    val title: String,
    val subtitle: String?,
    /** File name within {@link FileData} in media module. Filled if this is digital product that can be downloaded. */
    val fileName: String?,
    /** Image for listing view. */
    val listingImage: String?,
    /** Image for detail view. */
    val image: String?,
    /** Intermediate mailing group id for subscription confirmation related to this product. */
    val confirmationMailingGroupId: String?,
    /** Mailing group id for subscription related to this product. */
    val mailingGroupId: String?,
    /** Regular price of product. */
    val priceRegular: Price,
    /** Discounted price of product. */
    val priceDiscounted: Price?,
    /** SimpleShop.cz product ID for synchronization. */
    val simpleShopProductId: String?,
    /** Whether a paid product can be bought now. Not used for free products. */
    val availableForSale: Boolean = false,
    /** Number of days in which a paid product can be returned. Null or zero: it cannot be returned. */
    val returnPeriodDays: Int? = DEFAULT_RETURN_PERIOD_DAYS,
    /** Mailing group of visitors who want a message when the product is released. Null or blank: the page has no such form. */
    val waitlistMailingGroupId: String? = null
) : Asset() {
    /** Price of product. */
    val price: Price
        get() = priceDiscounted ?: priceRegular

    /** Whether customers can get the product now. Free products are always available. */
    val available: Boolean
        get() = price.isZero() || availableForSale

    fun updatedWith(edited: EditedProduct, userId: String): Product {
        // Create updated priceRegular from the edited amount or keep the current one if null
        val updatedPriceRegular = edited.priceRegularAmount?.let {
            Price(it, Price.DEFAULT_CURRENCY)
        } ?: this.priceRegular

        // Create updated priceDiscounted from the edited amount or set to null if amount is null
        val updatedPriceDiscounted = edited.priceDiscountedAmount?.let {
            Price(it, Price.DEFAULT_CURRENCY)
        }

        return this.copy(
            common = this.common.updatedWith(userId),
            slug = edited.slug,
            title = edited.title,
            subtitle = edited.subtitle,
            fileName = edited.fileName,
            listingImage = edited.listingImage,
            image = edited.image,
            confirmationMailingGroupId = edited.confirmationMailingGroupId,
            mailingGroupId = edited.mailingGroupId,
            priceRegular = updatedPriceRegular,
            priceDiscounted = updatedPriceDiscounted,
            simpleShopProductId = edited.simpleShopProductId,
            availableForSale = edited.availableForSale,
            returnPeriodDays = edited.returnPeriodDays,
            waitlistMailingGroupId = edited.waitlistMailingGroupId?.trim()?.ifEmpty { null }
        )
    }

    fun toEdited(): EditedProduct = EditedProduct(
        this.id,
        this.slug,
        this.title,
        this.subtitle,
        this.fileName,
        this.listingImage,
        this.image,
        this.confirmationMailingGroupId,
        this.mailingGroupId,
        this.priceRegular.price,
        this.priceDiscounted?.price,
        this.simpleShopProductId,
        this.availableForSale,
        this.returnPeriodDays,
        this.waitlistMailingGroupId
    )

    companion object {
        const val DEFAULT_RETURN_PERIOD_DAYS = 30

        val Empty = Product(
            AssetAttributes.EMPTY,
            "",
            "New product",
            null,
            null,
            null,
            null,
            null,
            null,
            Price.ZERO,
            null,
            null
        )
    }
}
