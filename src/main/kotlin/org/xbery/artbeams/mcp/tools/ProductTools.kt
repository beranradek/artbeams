package org.xbery.artbeams.mcp.tools

import org.springframework.stereotype.Component
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.server.AdminRequests
import org.xbery.artbeams.mcp.server.ChangeResult
import org.xbery.artbeams.mcp.server.ChangeTool
import org.xbery.artbeams.mcp.server.ChangedObject
import org.xbery.artbeams.mcp.server.McpTool
import org.xbery.artbeams.mcp.server.McpToolGroup
import org.xbery.artbeams.mcp.server.ReadTool
import org.xbery.artbeams.mcp.server.ToolCall
import org.xbery.artbeams.mcp.server.ToolInput
import org.xbery.artbeams.mcp.server.ToolInputException
import org.xbery.artbeams.mcp.server.toResult
import org.xbery.artbeams.products.domain.EditedProduct
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.repository.ProductRepository
import org.xbery.artbeams.products.service.ProductService

/**
 * Products.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class ProductTools(
    private val productService: ProductService,
    private val productRepository: ProductRepository
) : McpToolGroup {
    override val tools: List<McpTool> = listOf(
        ReadTool(
            "product_list",
            "List products",
            "Lists products with all their attributes. The text of the product page is the article with the same slug.",
            McpScope.PRODUCTS_READ,
            AdminRequests.PRODUCTS,
            ToolInput {
                string("search", "Part of the title or the slug.", MAX_TITLE_LENGTH)
                page()
            }
        ) { call -> productRepository.searchProducts(call.arguments.string("search"), call.pagination).toResult(::toDetail) },
        ChangeTool(
            "product_create",
            "Create a product",
            "Creates a product. It is public at once. A paid product cannot be bought until available_for_sale is true.",
            McpScope.PRODUCTS_WRITE,
            AdminRequests.PRODUCT_SAVE,
            ToolInput { attributes(isNew = true) }
        ) { call -> save(Product.Empty.toEdited(), call, ActionType.CONTENT_CREATED) },
        ChangeTool(
            "product_update",
            "Change a product",
            "Changes the given attributes, others stay. The change, also of a price, is public at once and there is no history.",
            McpScope.PRODUCTS_WRITE,
            AdminRequests.PRODUCT_SAVE,
            ToolInput {
                id("id", "Id of the product.")
                attributes(isNew = false)
            }
        ) { call -> save(productRepository.requireById(call.arguments.requireString("id")).toEdited(), call, ActionType.CONTENT_UPDATED) }
    )

    private fun ToolInput.attributes(isNew: Boolean) {
        string("slug", "Last part of the URL. A change breaks existing links.", MAX_TITLE_LENGTH, required = isNew, pattern = SLUG_PATTERN)
        string("title", "Title.", MAX_TITLE_LENGTH, required = isNew)
        string("subtitle", "Subtitle.", MAX_SUBTITLE_LENGTH, nullable = true)
        string(
            "file_name",
            "File for download, name from the media gallery. For a paid product the file must be private.",
            MAX_TITLE_LENGTH,
            nullable = true
        )
        string("listing_image", "File name of the image for lists.", MAX_TITLE_LENGTH, nullable = true)
        string("image", "File name of the image for the product page.", MAX_TITLE_LENGTH, nullable = true)
        price("price_regular", "Regular price in CZK, 0 for a free product.", required = isNew)
        price("price_discounted", "Price after a discount in CZK.", nullable = true)
        boolean("available_for_sale", "Whether a paid product can be bought now. Default false.")
        integer("return_period_days", "Days in which a paid product can be returned.", 0, MAX_RETURN_DAYS, nullable = true)
        string("simple_shop_product_id", "Id of the product in SimpleShop.", MAX_SIMPLE_SHOP_LENGTH, nullable = true)
        string("confirmation_mailing_group_id", "Mailing group of subscriptions waiting for a confirmation.", MAX_TITLE_LENGTH, nullable = true)
        string("mailing_group_id", "Mailing group of subscribers.", MAX_TITLE_LENGTH, nullable = true)
        string("waitlist_mailing_group_id", "Mailing group of people who wait for the release.", MAX_TITLE_LENGTH, nullable = true)
    }

    private fun save(current: EditedProduct, call: ToolCall, action: ActionType): ChangeResult {
        val edited = withArguments(current, call)
        if (edited.slug != current.slug && productService.findBySlug(edited.slug) != null) {
            throw ToolInputException("Another product has the slug ${edited.slug}")
        }
        val saved = requireNotNull(productService.saveProduct(edited, call.ctx)) { "The product was not saved" }
        val previous = if (current.id == AssetAttributes.EMPTY_ID) emptyMap() else mapOf("previous" to toDetail(current))
        return ChangeResult(ChangedObject(action, EntityType.PRODUCT, saved.id), toDetail(saved) + previous)
    }

    private fun withArguments(current: EditedProduct, call: ToolCall): EditedProduct = with(call.arguments) {
        current.copy(
            slug = string("slug", current.slug),
            title = string("title", current.title),
            subtitle = optional("subtitle", current.subtitle),
            fileName = optional("file_name", current.fileName),
            listingImage = optional("listing_image", current.listingImage),
            image = optional("image", current.image),
            confirmationMailingGroupId = optional("confirmation_mailing_group_id", current.confirmationMailingGroupId),
            mailingGroupId = optional("mailing_group_id", current.mailingGroupId),
            priceRegularAmount = optionalPrice("price_regular", current.priceRegularAmount),
            priceDiscountedAmount = optionalPrice("price_discounted", current.priceDiscountedAmount),
            simpleShopProductId = optional("simple_shop_product_id", current.simpleShopProductId),
            availableForSale = boolean("available_for_sale", current.availableForSale),
            returnPeriodDays = optionalInt("return_period_days", current.returnPeriodDays),
            waitlistMailingGroupId = optional("waitlist_mailing_group_id", current.waitlistMailingGroupId)
        )
    }

    private fun toDetail(product: Product): Map<String, Any?> = toDetail(product.toEdited())

    private fun toDetail(product: EditedProduct): Map<String, Any?> = mapOf(
        "id" to product.id,
        "slug" to product.slug,
        "title" to product.title,
        "subtitle" to product.subtitle,
        "file_name" to product.fileName,
        "listing_image" to product.listingImage,
        "image" to product.image,
        "price_regular" to product.priceRegularAmount,
        "price_discounted" to product.priceDiscountedAmount,
        "available_for_sale" to product.availableForSale,
        "return_period_days" to product.returnPeriodDays,
        "simple_shop_product_id" to product.simpleShopProductId,
        "confirmation_mailing_group_id" to product.confirmationMailingGroupId,
        "mailing_group_id" to product.mailingGroupId,
        "waitlist_mailing_group_id" to product.waitlistMailingGroupId
    )

    private companion object {
        const val MAX_TITLE_LENGTH = 128
        const val MAX_SUBTITLE_LENGTH = 256
        const val MAX_SIMPLE_SHOP_LENGTH = 64
        const val MAX_RETURN_DAYS = 3650
    }
}
