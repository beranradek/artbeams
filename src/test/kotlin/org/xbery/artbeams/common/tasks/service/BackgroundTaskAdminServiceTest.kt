package org.xbery.artbeams.common.tasks.service

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import io.mockk.verify
import org.springframework.context.ApplicationEventPublisher
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.persistence.MutableClock
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskKind
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskLink
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskResult
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.common.tasks.domain.PermanentTaskFailureException
import org.xbery.artbeams.common.tasks.repository.BackgroundTaskRepository
import java.time.Duration
import java.time.Instant

/** Administration of the queue against a throwaway PostgreSQL in Docker. */
@EnabledIf(DockerCondition::class)
class BackgroundTaskAdminServiceTest :
    StringSpec({
        lateinit var db: TestDatabase
        beforeSpec { db = TestDatabase() }
        afterSpec { db.close() }

        val kindA = BackgroundTaskKind("A", 0)
        val kindB = BackgroundTaskKind("B", 0)

        class Fixture {
            val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
            var action: () -> BackgroundTaskResult = { BackgroundTaskResult.Done }
            val cancelled = mutableListOf<BackgroundTask>()
            var linkCalls = 0
            val handler = object : BackgroundTaskHandler {
                override val kinds = setOf(kindA, kindB)

                override fun execute(task: BackgroundTask) = action()

                override fun onCancelledByAdmin(task: BackgroundTask) {
                    cancelled.add(task)
                }

                override fun adminLinks(tasks: List<BackgroundTask>): Map<String, List<BackgroundTaskLink>> {
                    linkCalls++
                    return tasks.associate { it.id to listOf(BackgroundTaskLink("Entity ${it.key}", "/admin/${it.key}")) }
                }
            }
            val events = mockk<ApplicationEventPublisher>(relaxed = true)
            val repository = db.transactional(BackgroundTaskRepository(db.dsl))
            val queue = BackgroundTaskService(repository, mockk(relaxed = true), clock)
            val processor = BackgroundTaskProcessor(repository, listOf(handler), db.transactions, clock)
            val service = db.transactional(BackgroundTaskAdminService(repository, listOf(handler), events, clock))

            init {
                db.dsl.execute("DELETE FROM background_tasks")
            }

            fun list(kind: String? = null, status: BackgroundTaskStatus? = null, offset: Int = 0, limit: Int = 50) =
                service.findTasks(Pagination(offset, limit), kind, status)

            fun item(key: String) = list().resultPage.records.single { it.task.key == key }

            fun keys(kind: String? = null, status: BackgroundTaskStatus? = null, offset: Int = 0, limit: Int = 50) =
                list(kind, status, offset, limit).resultPage.records.map { it.task.key }

            fun addFailed(key: String) {
                action = { throw PermanentTaskFailureException("No address") }
                queue.addOrReopen(kindA, key)
                processor.processDue()
            }
        }

        "lists the newest tasks first with filters, pages, links and kinds of other versions" {
            val f = Fixture()
            f.addFailed("a1")
            f.clock.now = f.clock.now.plusSeconds(1)
            f.queue.addOrReopen(kindB, "b1", firstAttemptAt = f.clock.now.plusSeconds(60))
            f.clock.now = f.clock.now.plusSeconds(1)
            f.queue.addOrReopen(BackgroundTaskKind("OTHER", 0), "o1")

            f.keys() shouldBe listOf("o1", "b1", "a1")
            f.keys(kind = "B") shouldBe listOf("b1")
            f.keys(status = BackgroundTaskStatus.FAILED) shouldBe listOf("a1")
            f.keys(kind = "B", status = BackgroundTaskStatus.FAILED).shouldBeEmpty()
            f.keys(offset = 1, limit = 1) shouldBe listOf("b1")
            f
                .list(limit = 1)
                .resultPage.pagination.totalCount shouldBe 3
            f.list().kinds shouldBe listOf("A", "B", "OTHER")

            f.linkCalls = 0
            f.item("a1").links shouldBe listOf(BackgroundTaskLink("Entity a1", "/admin/a1"))
            f.linkCalls shouldBe 1
            f.item("a1").maxAttempts shouldBe 10
            f.item("o1").links.shouldBeEmpty()
            f.item("o1").maxAttempts shouldBe null
        }

        "error that was stored without masking is shown masked" {
            val f = Fixture()
            f.addFailed("a1")
            db.dsl.execute("UPDATE background_tasks SET last_error = 'Refused jana@example.com'")

            f.item("a1").task.lastError shouldBe "Refused j***@example.com"
        }

        "only a failed task is started again, with all attempts" {
            val f = Fixture()
            f.addFailed("a1")
            val id = f.item("a1").task.id
            f.item("a1").canBeRestarted shouldBe true

            f.service.restartFailed(id, "admin-1") shouldBe true
            verify(exactly = 1) { f.events.publishEvent(any<BackgroundTaskAddedEvent>()) }
            f.item("a1").task.let {
                it.status shouldBe BackgroundTaskStatus.PENDING
                it.attempts shouldBe 0
                it.lastError shouldBe null
            }
            f.service.restartFailed(id, "admin-1") shouldBe false

            f.action = { BackgroundTaskResult.Done }
            f.processor.processDue()
            f.item("a1").task.status shouldBe BackgroundTaskStatus.DONE
            f.item("a1").canBeRestarted shouldBe false
            f.service.restartFailed(id, "admin-1") shouldBe false
            f.service.restartFailed("unknown", "admin-1") shouldBe false
            verify(exactly = 1) { f.events.publishEvent(any<BackgroundTaskAddedEvent>()) }
        }

        "waiting task is cancelled and never runs" {
            val f = Fixture()
            f.queue.addOrReopen(kindA, "a1")

            f.service.cancel(f.item("a1").task.id, "admin-1") shouldBe true
            f.action = { error("must not run") }
            f.processor.processDue()

            f.item("a1").task.status shouldBe BackgroundTaskStatus.CANCELLED
            f.item("a1").task.lastError shouldBe "Cancelled by administrator"
            f.cancelled.map { it.key } shouldBe listOf("a1")
            f.service.cancel(f.item("a1").task.id, "admin-1") shouldBe false
        }

        "failed task can be given up, the cause stays" {
            val f = Fixture()
            f.addFailed("a1")
            db.dsl.execute("UPDATE background_tasks SET last_error = repeat('x', 500)")

            f.service.cancel(f.item("a1").task.id, "admin-1") shouldBe true

            f.item("a1").task.lastError shouldBe "Cancelled by administrator. Last error: ".padEnd(500, 'x')
        }

        "task in progress is not cancelled, only after its lease ends" {
            val f = Fixture()
            f.queue.addOrReopen(kindA, "a1")
            f.repository.claimNext(listOf("A"), f.clock.now, f.clock.now.plus(BackgroundTaskProcessor.LEASE_DURATION))
            val id = f.item("a1").task.id

            f.item("a1").inProgress shouldBe true
            f.item("a1").canBeCancelled shouldBe false
            f.service.cancel(id, "admin-1") shouldBe false
            f.cancelled.shouldBeEmpty()

            f.clock.now = f.clock.now.plus(Duration.ofMinutes(11))
            f.item("a1").canBeCancelled shouldBe true
            f.service.cancel(id, "admin-1") shouldBe true
        }
    })
