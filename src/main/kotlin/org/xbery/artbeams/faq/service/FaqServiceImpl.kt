package org.xbery.artbeams.faq.service

import org.jooq.exception.DataAccessException
import org.slf4j.LoggerFactory
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Service
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.faq.domain.FaqEntityType
import org.xbery.artbeams.faq.domain.FaqEntry
import org.xbery.artbeams.faq.repository.FaqEntryRepository
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * @author Radek Beran
 */
@Service
class FaqServiceImpl(
    private val faqEntryRepository: FaqEntryRepository
) : FaqService {
    private val logger = LoggerFactory.getLogger(this::class.java)
    private val dbTableAvailable = AtomicBoolean(true)
    private val disabledAt = AtomicReference<Instant?>(null)

    @Cacheable(
        value = [FaqEntry.CACHE_NAME],
        key = "#entityType.name() + ':' + #entityId",
        unless = "#result.isEmpty()"
    )
    override fun findByEntity(entityType: FaqEntityType, entityId: String): List<FaqEntry> =
        try {
            reEnableIfExpired()
            if (!dbTableAvailable.get()) {
                emptyList()
            } else {
                faqEntryRepository.findByEntity(entityType, entityId)
            }
        } catch (e: DataAccessException) {
            // Safe fallback for deployments where DB migration hasn't been applied yet.
            // If the table is missing, avoid hammering DB with failing queries on every request.
            val firstDisable = dbTableAvailable.getAndSet(false)
            if (firstDisable) {
                disabledAt.set(Instant.now())
                logger.warn(
                    "Unable to load FAQ entries (entityType={}, entityId={}); disabling FAQ DB reads for {}. Cause: {}",
                    entityType,
                    entityId,
                    RECHECK_INTERVAL,
                    e.message
                )
            }
            emptyList()
        }

    private fun reEnableIfExpired() {
        if (dbTableAvailable.get()) return
        val disabled = disabledAt.get() ?: return
        if (Instant.now().isAfter(disabled.plus(RECHECK_INTERVAL))) {
            dbTableAvailable.set(true)
            disabledAt.set(null)
        }
    }

    private companion object {
        val RECHECK_INTERVAL: Duration = Duration.ofMinutes(10)
    }

    @CacheEvict(value = [FaqEntry.CACHE_NAME], key = "#entityType.name() + ':' + #entityId")
    override fun create(
        ctx: OperationCtx,
        entityType: FaqEntityType,
        entityId: String,
        question: String,
        answer: String,
        sortOrder: Int
    ): FaqEntry {
        val userId = ctx.loggedUser?.id ?: "SYSTEM"
        val common = AssetAttributes.EMPTY.updatedWith(userId)
        return faqEntryRepository.create(
            FaqEntry(
                common = common,
                entityType = entityType,
                entityId = entityId,
                question = question.trim(),
                answer = answer.trim(),
                sortOrder = sortOrder
            )
        )
    }

    // Reason: the parameters do not contain the entity, and the cache is small and changes only in the administration.
    @CacheEvict(value = [FaqEntry.CACHE_NAME], allEntries = true)
    override fun update(ctx: OperationCtx, id: String, question: String, answer: String, sortOrder: Int): FaqEntry {
        val existing = faqEntryRepository.requireById(id)
        val userId = ctx.loggedUser?.id ?: "SYSTEM"
        val updatedCommon = existing.common.updatedWith(userId)
        val updated =
            existing.copy(
                common = updatedCommon,
                question = question.trim(),
                answer = answer.trim(),
                sortOrder = sortOrder
            )
        return faqEntryRepository.update(updated)
    }

    @CacheEvict(value = [FaqEntry.CACHE_NAME], allEntries = true)
    override fun delete(ctx: OperationCtx, id: String): Boolean = faqEntryRepository.deleteById(id)
}
