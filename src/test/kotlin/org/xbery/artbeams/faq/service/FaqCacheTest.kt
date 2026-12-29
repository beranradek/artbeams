package org.xbery.artbeams.faq.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.context.OperationCtx
import org.xbery.artbeams.config.CachingConfig
import org.xbery.artbeams.faq.domain.FaqEntityType
import org.xbery.artbeams.faq.domain.FaqEntry
import org.xbery.artbeams.faq.repository.FaqEntryRepository
import java.util.function.Supplier

/**
 * Visitors must see a change of FAQs at once, not after a restart.
 * @author Radek Beran
 */
class FaqCacheTest :
    StringSpec({
        val entry = FaqEntry(AssetAttributes.EMPTY.copy(id = "faq-1"), FaqEntityType.PRODUCT, "p1", "Otázka", "Odpověď")

        fun shouldReadAgainAfter(expectedReads: Int, change: FaqService.() -> Unit) {
            val repository = mockk<FaqEntryRepository> {
                every { findByEntity(any(), any()) } returns listOf(entry)
                every { requireById("faq-1") } returns entry
                every { create(any()) } answers { firstArg() }
                every { update(any()) } answers { firstArg() }
                every { deleteById("faq-1") } returns true
            }
            AnnotationConfigApplicationContext().use { context ->
                context.register(CachingConfig::class.java, FaqServiceImpl::class.java)
                context.registerBean(FaqEntryRepository::class.java, Supplier { repository })
                context.refresh()
                val service = context.getBean(FaqService::class.java)
                service.findByEntity(FaqEntityType.PRODUCT, "p1") shouldBe listOf(entry)

                service.change()
                repeat(2) { service.findByEntity(FaqEntityType.PRODUCT, "p1") }

                verify(exactly = expectedReads) { repository.findByEntity(FaqEntityType.PRODUCT, "p1") }
            }
        }
        val ctx = mockk<OperationCtx>(relaxed = true)

        "entries are cached until a change" { shouldReadAgainAfter(expectedReads = 1) { } }

        "new entry" { shouldReadAgainAfter(expectedReads = 2) { create(ctx, FaqEntityType.PRODUCT, "p1", "Nová", "Odpověď", 1) } }

        "changed entry" { shouldReadAgainAfter(expectedReads = 2) { update(ctx, "faq-1", "Jiná otázka", "Jiná odpověď", 0) } }

        "deleted entry" { shouldReadAgainAfter(expectedReads = 2) { delete(ctx, "faq-1") shouldBe true } }
    })
