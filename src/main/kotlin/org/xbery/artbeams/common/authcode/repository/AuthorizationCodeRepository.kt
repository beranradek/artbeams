package org.xbery.artbeams.common.authcode.repository

import org.xbery.artbeams.common.authcode.domain.AuthorizationCode
import java.time.Instant

/**
 * Storage for authorization codes.
 *
 * @author Radek Beran
 */
interface AuthorizationCodeRepository {

    fun createCode(code: AuthorizationCode)

    fun updateCode(code: AuthorizationCode)

    /**
     * Deletes all authorization codes of given user.
     */
    fun deleteByUserId(userId: String): Int

    /**
     * Returns number of codes generated for given user and purpose since given time.
     */
    fun countCreatedSince(purpose: String, userId: String, since: Instant): Int

    /**
     * Deletes one code.
     */
    fun deleteCode(code: String, purpose: String, userId: String): Int

    /**
     * Deletes codes with given beginning of the purpose that were valid only before given time.
     */
    fun deleteExpired(purposePrefix: String, time: Instant): Int

    fun findByCodePurposeAndUserId(code: String, purpose: String, userId: String): AuthorizationCode?
}
