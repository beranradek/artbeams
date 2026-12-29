package org.xbery.artbeams.common.access.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import io.mockk.verify
import org.springframework.mock.web.MockHttpServletRequest
import org.xbery.artbeams.common.access.domain.EntityKey
import org.xbery.artbeams.common.access.domain.UserAccessReport
import org.xbery.artbeams.common.access.repository.UserAccessRepository

/**
 * @author Radek Beran
 */
class UserAccessServiceTest :
    StringSpec({
        val repository = mockk<UserAccessRepository>(relaxed = true)
        val service = UserAccessServiceImpl(repository, mockk())
        val entity = EntityKey("Article", "a1")

        fun request(userAgent: String?) = MockHttpServletRequest().apply { userAgent?.let { addHeader("User-Agent", it) } }

        "access of a browser is saved" {
            service.saveUserAccess(entity, request(PHONE)) shouldBe UserAccessReport(crawler = false, mobileDevice = true)

            verify(timeout = 5000, exactly = 1) { repository.create(match { it.userAgent == PHONE && it.entityKey == entity }) }
        }

        "client without the User-Agent header is not a visitor and does not cause an error" {
            listOf(null, "", " ").forEach {
                service.saveUserAccess(entity, request(it)) shouldBe UserAccessReport(crawler = true, mobileDevice = false)
                service.getUserAccessReport(request(it)) shouldBe UserAccessReport(crawler = true, mobileDevice = false)
            }

            verify(exactly = 0) { repository.create(match { it.userAgent != PHONE }) }
        }
    }) {
    companion object {
        private const val PHONE =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
