package org.xbery.artbeams.products.service

import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.products.domain.EditedProduct
import org.xbery.artbeams.products.domain.Product

/**
 * @author Radek Beran
 */
interface ProductService {
    fun findProducts(): List<Product>

    /**
     * Whether customers can get the product now. Free products are always available, paid products only if they are
     * listed in configuration [ProductServiceImpl.CONFIG_AVAILABLE_PRODUCTS].
     */
    fun isAvailable(product: Product): Boolean

    fun saveProduct(edited: EditedProduct, ctx: OperationCtx): Product?

    fun findBySlug(slug: String): Product?

    fun requireBySlug(slug: String): Product
}
