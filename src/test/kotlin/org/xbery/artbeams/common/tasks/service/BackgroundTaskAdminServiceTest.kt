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

        class Fixture {
            val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
            var action: () -> BackgroundTaskResult = { BackgroundTaskResult.Done }
            val cancelled = mutableListOf<BackgroundTask>()
            val handler = object : BackgroundTaskHandler {
                override val kinds = setOf(kindA)

                override fun execute(task: BackgroundTask) = action()

                override fun onCancelledByAdmin(task: BackgroundTask) {
                    cancelled.add(task)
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

            fun item(key: String) = service
                .findTasks(Pagination(0, 50), null, null)
                .resultPage.records
                .single { it.task.key == key }

            fun addFailed(key: String) {
                action = { throw PermanentTaskFailureException("No address") }
                queue.addOrReopen(kindA, key)
                processor.processDue()
            }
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
