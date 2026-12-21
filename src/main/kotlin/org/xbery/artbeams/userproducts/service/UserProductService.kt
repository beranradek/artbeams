package org.xbery.artbeams.userproducts.service

import org.springframework.stereotype.Service
import org.xbery.artbeams.userproducts.domain.UserProductDetail
import org.xbery.artbeams.userproducts.domain.UserProductInfo
import org.xbery.artbeams.userproducts.repository.UserProductRepository
import org.xbery.artbeams.users.service.LoginService
import jakarta.servlet.http.HttpServletRequest

/**
 * Service providing operations with user products.
 *
 * @author Radek Beran
 */
@Service
class UserProductService(
    private val loginService: LoginService,
    private val userProductRepository: UserProductRepository
) {

    /**
     * Adds a product to user's library.
     * @return true if the product was added, false if it was already present in the library
     */
    fun addProductToUserLibrary(userId: String, productId: String): Boolean = userProductRepository.addProductToUserLibrary(userId, productId)

    fun removeProductFromUserLibraryWhenNoEligibleOrder(userId: String, productId: String): Boolean =
        userProductRepository.removeProductFromUserLibraryWhenNoEligibleOrder(userId, productId)

    /** True when a paid (not refunded) order of the user still contains the product. */
    fun hasEligibleOrder(userId: String, productId: String): Boolean = userProductRepository.hasEligibleOrder(userId, productId)

    /**
     * Finds user products for currently logged user.
     */
    fun findUserProducts(request: HttpServletRequest): List<UserProductInfo> {
        val loggedUser = loginService.requireLoggedUser(request)
        return userProductRepository.findUserProducts(loggedUser.id)
    }

    /**
     * Finds user product for currently logged user by product slug.
     */
    fun findUserProductBySlug(productSlug: String, request: HttpServletRequest): UserProductDetail? {
        val loggedUser = loginService.requireLoggedUser(request)
        return userProductRepository.findUserProduct(loggedUser.id, productSlug)
    }
}
