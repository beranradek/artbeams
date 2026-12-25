package org.xbery.artbeams.userproducts.repository

import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.xbery.artbeams.jooq.schema.tables.references.ORDERS
import org.xbery.artbeams.jooq.schema.tables.references.ORDER_ITEMS
import org.xbery.artbeams.jooq.schema.tables.references.PRODUCTS
import org.xbery.artbeams.jooq.schema.tables.references.USER_PRODUCT
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.userproducts.domain.UserProductDetail
import org.xbery.artbeams.userproducts.domain.UserProductInfo
import java.math.BigDecimal
import java.time.Instant
import java.util.*

/**
 * @author Radek Beran
 */
@Repository
class UserProductRepository(
    private val dsl: DSLContext
) {

    fun findProductByUserIdAndProductId(userId: String, productId: String): UserProductInfo? = dsl
        .select(
            USER_PRODUCT.ID,
            PRODUCTS.TITLE,
            PRODUCTS.SUBTITLE,
            PRODUCTS.SLUG,
            PRODUCTS.LISTING_IMAGE
        ).from(USER_PRODUCT)
        .innerJoin(PRODUCTS)
        .on(USER_PRODUCT.PRODUCT_ID.eq(PRODUCTS.ID))
        .where(
            USER_PRODUCT.USER_ID.eq(userId),
            USER_PRODUCT.PRODUCT_ID.eq(productId)
        ).fetchOne { record ->
            UserProductInfo(
                id = requireNotNull(record[USER_PRODUCT.ID]),
                title = requireNotNull(record[PRODUCTS.TITLE]),
                subtitle = record[PRODUCTS.SUBTITLE],
                slug = requireNotNull(record[PRODUCTS.SLUG]),
                listingImage = record[PRODUCTS.LISTING_IMAGE]
            )
        }

    /**
     * Adds a product to user's library.
     * @return true if the product was added, false if it was already present in the library
     */
    fun addProductToUserLibrary(userId: String, productId: String): Boolean {
        val product = findProductByUserIdAndProductId(userId, productId)
        if (product != null) {
            return false
        }
        return dsl
            .insertInto(USER_PRODUCT)
            .set(USER_PRODUCT.ID, UUID.randomUUID().toString())
            .set(USER_PRODUCT.USER_ID, userId)
            .set(USER_PRODUCT.PRODUCT_ID, productId)
            .set(USER_PRODUCT.CREATED, Instant.now())
            .execute() == 1
    }

    /**
     * Removes a library entry only when no other paid order still grants the user
     * access to the product. A user_product row is not linked to one specific
     * order, so deleting it unconditionally could revoke a later purchase.
     */
    fun removeProductFromUserLibraryWhenNoEligibleOrder(userId: String, productId: String): Boolean {
        if (hasEligibleOrder(userId, productId)) return false

        return dsl
            .deleteFrom(USER_PRODUCT)
            .where(USER_PRODUCT.USER_ID.eq(userId).and(USER_PRODUCT.PRODUCT_ID.eq(productId)))
            .execute() > 0
    }

    /** True when a paid (not refunded) order of the user still contains the product. */
    fun hasEligibleOrder(userId: String, productId: String): Boolean = dsl.fetchExists(
        dsl
            .selectOne()
            .from(ORDER_ITEMS)
            .innerJoin(ORDERS)
            .on(ORDER_ITEMS.ORDER_ID.eq(ORDERS.ID))
            .where(
                ORDERS.CREATED_BY
                    .eq(userId)
                    .and(ORDER_ITEMS.PRODUCT_ID.eq(productId))
                    .and(ORDERS.STATE.`in`(OrderState.AFTER_PAYMENT_STATES))
            )
    )

    /** The oldest paid (not refunded) order item of the user and product, or null. */
    fun findFirstEligibleOrderItemId(userId: String, productId: String): String? = dsl
        .select(ORDER_ITEMS.ID)
        .from(ORDER_ITEMS)
        .innerJoin(ORDERS)
        .on(ORDER_ITEMS.ORDER_ID.eq(ORDERS.ID))
        .where(
            ORDERS.CREATED_BY
                .eq(userId)
                .and(ORDER_ITEMS.PRODUCT_ID.eq(productId))
                .and(ORDERS.STATE.`in`(OrderState.AFTER_PAYMENT_STATES))
        ).orderBy(ORDER_ITEMS.CREATED.asc(), ORDER_ITEMS.ID.asc())
        .limit(1)
        .fetchOne(ORDER_ITEMS.ID)

    /** As [findFirstEligibleOrderItemId], but the orders cannot be changed until the end of the transaction of the caller. */
    fun lockFirstEligibleOrderItemId(userId: String, productId: String): String? = dsl
        .select(ORDER_ITEMS.ID)
        .from(ORDER_ITEMS)
        .innerJoin(ORDERS)
        .on(ORDER_ITEMS.ORDER_ID.eq(ORDERS.ID))
        .where(
            ORDERS.CREATED_BY
                .eq(userId)
                .and(ORDER_ITEMS.PRODUCT_ID.eq(productId))
                .and(ORDERS.STATE.`in`(OrderState.AFTER_PAYMENT_STATES))
        ).orderBy(ORDER_ITEMS.CREATED.asc(), ORDER_ITEMS.ID.asc())
        .forShare()
        .of(ORDERS)
        // Reason: no limit, a row that was refunded during the wait for its lock is left out and the next one is used.
        .fetch(ORDER_ITEMS.ID)
        .firstOrNull()

    /**
     * Returns true when the order of the item is paid and not refunded. Then the order cannot be changed until the end of the transaction
     * of the caller.
     */
    fun lockPaidOrderOfItem(orderItemId: String): Boolean = dsl
        .select(ORDERS.ID)
        .from(ORDER_ITEMS)
        .innerJoin(ORDERS)
        .on(ORDER_ITEMS.ORDER_ID.eq(ORDERS.ID))
        .where(ORDER_ITEMS.ID.eq(orderItemId).and(ORDERS.STATE.`in`(OrderState.AFTER_PAYMENT_STATES)))
        .forShare()
        .of(ORDERS)
        .fetch()
        .isNotEmpty

    fun findUserProducts(userId: String): List<UserProductInfo> = dsl
        .select(
            USER_PRODUCT.ID,
            PRODUCTS.TITLE,
            PRODUCTS.SUBTITLE,
            PRODUCTS.SLUG,
            PRODUCTS.LISTING_IMAGE
        ).from(USER_PRODUCT)
        .innerJoin(PRODUCTS)
        .on(USER_PRODUCT.PRODUCT_ID.eq(PRODUCTS.ID))
        .innerJoin(ORDER_ITEMS)
        .on(ORDER_ITEMS.PRODUCT_ID.eq(PRODUCTS.ID))
        .innerJoin(ORDERS)
        .on(ORDER_ITEMS.ORDER_ID.eq(ORDERS.ID))
        .where(
            USER_PRODUCT.USER_ID
                .eq(userId)
                .and(ORDERS.CREATED_BY.eq(userId))
                .and(
                    ORDERS.STATE.`in`(OrderState.AFTER_PAYMENT_STATES).or(PRODUCTS.PRICE_REGULAR.le(BigDecimal.ZERO))
                )
        ).orderBy(USER_PRODUCT.CREATED.desc())
        .fetch { record ->
            UserProductInfo(
                id = requireNotNull(record[USER_PRODUCT.ID]),
                title = requireNotNull(record[PRODUCTS.TITLE]),
                subtitle = record[PRODUCTS.SUBTITLE],
                slug = requireNotNull(record[PRODUCTS.SLUG]),
                listingImage = record[PRODUCTS.LISTING_IMAGE]
            )
        }.distinctBy { it.id }

    /**
     * Returns product ids purchased/available for the given user. The query mirrors
     * logic in findUserProducts that filters by orders and free products.
     */
    fun findProductIdsForUser(userId: String): List<String> = dsl
        .selectDistinct(USER_PRODUCT.PRODUCT_ID)
        .from(USER_PRODUCT)
        .innerJoin(PRODUCTS)
        .on(USER_PRODUCT.PRODUCT_ID.eq(PRODUCTS.ID))
        .innerJoin(ORDER_ITEMS)
        .on(ORDER_ITEMS.PRODUCT_ID.eq(PRODUCTS.ID))
        .innerJoin(ORDERS)
        .on(ORDER_ITEMS.ORDER_ID.eq(ORDERS.ID))
        .where(
            USER_PRODUCT.USER_ID
                .eq(userId)
                .and(ORDERS.CREATED_BY.eq(userId))
                .and(
                    ORDERS.STATE
                        .`in`(
                            org.xbery.artbeams.orders.domain.OrderState.AFTER_PAYMENT_STATES
                        ).or(PRODUCTS.PRICE_REGULAR.le(java.math.BigDecimal.ZERO))
                )
        ).fetch { record -> requireNotNull(record[USER_PRODUCT.PRODUCT_ID]) }

    fun findUserProduct(userId: String, productSlug: String): UserProductDetail? = dsl
        .select(
            USER_PRODUCT.ID,
            PRODUCTS.TITLE,
            PRODUCTS.SUBTITLE,
            PRODUCTS.SLUG,
            PRODUCTS.IMAGE
        ).from(USER_PRODUCT)
        .innerJoin(PRODUCTS)
        .on(USER_PRODUCT.PRODUCT_ID.eq(PRODUCTS.ID))
        .where(
            USER_PRODUCT.USER_ID.eq(userId),
            PRODUCTS.SLUG.eq(productSlug)
        ).fetchOne { record ->
            UserProductDetail(
                id = requireNotNull(record[USER_PRODUCT.ID]),
                title = requireNotNull(record[PRODUCTS.TITLE]),
                subtitle = record[PRODUCTS.SUBTITLE],
                slug = requireNotNull(record[PRODUCTS.SLUG]),
                image = record[PRODUCTS.IMAGE]
            )
        }
}
