package org.xbery.artbeams.common.tasks.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import io.mockk.verify
import org.springframework.context.ApplicationEventPublisher
import org.xbery.artbeams.common.persistence.MutableClock
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.common.tasks.domain.BackgroundTask
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskKind
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskOwner
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskResult
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.common.tasks.domain.PermanentTaskFailureException
import org.xbery.artbeams.common.tasks.job.BackgroundTaskJob
import org.xbery.artbeams.common.tasks.repository.BackgroundTaskRepository
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

/** Shared queue against a throwaway PostgreSQL in Docker. */
@EnabledIf(DockerCondition::class)
class BackgroundTaskProcessingTest :
    StringSpec({
        lateinit var db: TestDatabase
        beforeSpec { db = TestDatabase() }
        afterSpec { db.close() }

        val normal = BackgroundTaskKind("NORMAL", BackgroundTaskKind.PRIORITY_DEFAULT)
        val important = BackgroundTaskKind("IMPORTANT", BackgroundTaskKind.PRIORITY_PAYMENT)
        val owner = BackgroundTaskOwner("RUN", "r1")

        class Fixture {
            val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
            val start = clock.now
            val attempts = ConcurrentLinkedQueue<Pair<String, Instant>>()
            val givenUp = ConcurrentLinkedQueue<String>()
            val failures = ConcurrentLinkedQueue<BackgroundTaskFailure>()
            var action: (BackgroundTask) -> BackgroundTaskResult = { BackgroundTaskResult.Done }
            val handler = object : BackgroundTaskHandler {
                override val kinds = setOf(normal, important)

                override fun execute(task: BackgroundTask): BackgroundTaskResult {
                    attempts.add(task.key to clock.now)
                    return action(task)
                }

                override fun onGivenUp(task: BackgroundTask) {
                    givenUp.add(task.lastError.orEmpty())
                }

                override fun onFailedAttempt(failure: BackgroundTaskFailure) {
                    failures.add(failure)
                }
            }
            val events = mockk<ApplicationEventPublisher>(relaxed = true)
            val repository = db.transactional(BackgroundTaskRepository(db.dsl))
            val service = BackgroundTaskService(repository, events, clock)
            val processor = processor()

            init {
                db.dsl.execute("DELETE FROM background_tasks")
            }

            /** New processor = restarted application or another instance. */
            fun processor() = BackgroundTaskProcessor(repository, listOf(handler), db.transactions, clock)

            fun task() = service.findByOwners("RUN", listOf("r1")).single()

            fun claim() = repository.claimNext(listOf("NORMAL"), clock.now, clock.now.plus(BackgroundTaskProcessor.LEASE_DURATION))

            fun processedKeys() = attempts.map { it.first }
        }

        "two workers never run the same task" {
            repeat(5) {
                val f = Fixture()
                repeat(20) { f.service.addOrReopen(normal, "k$it") }
                f.action = {
                    Thread.sleep(2)
                    BackgroundTaskResult.Done
                }

                (1..4).map { thread { f.processor().processDue() } }.forEach { it.join() }
                f.processor.processDue()

                f.processedKeys().sorted() shouldBe List(20) { "k$it" }.sorted()
            }
        }

        "retries with growing delays and gives up after 10 attempts" {
            val f = Fixture()
            f.action = { throw IllegalStateException("Refused jana@example.com") }
            f.service.addOrReopen(normal, "k", owner)

            repeat(20) {
                f.processor.processDue()
                f.clock.now = f.task().nextAttemptAt ?: f.clock.now.plusSeconds(3600)
            }

            f.attempts.map { Duration.between(f.start, it.second).toMinutes() } shouldBe listOf(0L, 1, 6, 21, 51, 111, 231, 471, 831, 1431)
            f.task().status shouldBe BackgroundTaskStatus.FAILED
            f.task().lastError shouldBe "IllegalStateException: Refused j***@example.com"
            f.givenUp.toList() shouldContainExactly listOf("IllegalStateException: Refused j***@example.com")
            f.failures.map { it.nextAttemptAt == null } shouldBe List(9) { false } + true
        }

        "permanent failure is given up at once and the task can be started again" {
            val f = Fixture()
            f.action = { throw PermanentTaskFailureException("No address") }
            f.service.addOrReopen(normal, "k", owner)
            f.processor.processDue()
            f.task().status shouldBe BackgroundTaskStatus.FAILED

            f.action = { BackgroundTaskResult.Done }
            f.service.addOrReopen(normal, "k", owner) shouldBe true
            f.processor.processDue()

            f.task().status shouldBe BackgroundTaskStatus.DONE
            f.task().lastError shouldBe null
            f.service.addOrReopen(normal, "k", owner) shouldBe false
        }

        "late result of an expired claim is ignored" {
            val f = Fixture()
            f.service.addOrReopen(normal, "k", owner)
            val late = f.claim().shouldNotBeNull()
            f.claim() shouldBe null
            f.clock.now = f.clock.now.plus(BackgroundTaskProcessor.LEASE_DURATION)
            val current = f.claim().shouldNotBeNull()

            f.repository.retryAt(late, f.clock.now, "late") shouldBe false
            f.repository.postpone(late, f.clock.now) shouldBe false
            f.repository.finish(late, BackgroundTaskStatus.FAILED, f.clock.now) shouldBe false
            f.claim() shouldBe null
            f.repository.finish(current, BackgroundTaskStatus.DONE, f.clock.now) shouldBe true
        }

        "late failure does not give the task up for the worker that took it over" {
            val f = Fixture()
            f.service.addOrReopen(normal, "k", owner)
            f.action = {
                f.clock.now = f.clock.now.plus(BackgroundTaskProcessor.LEASE_DURATION)
                f.claim().shouldNotBeNull()
                throw PermanentTaskFailureException("late")
            }

            f.processor.processDue()

            f.task().status shouldBe BackgroundTaskStatus.PENDING
            f.givenUp.shouldBeEmpty()
            f.failures.shouldBeEmpty()
        }

        "task that kills the application each time is given up too" {
            val f = Fixture()
            f.service.addOrReopen(normal, "k", owner)
            repeat(10) {
                f.claim().shouldNotBeNull()
                f.clock.now = f.clock.now.plus(BackgroundTaskProcessor.LEASE_DURATION)
            }

            f.processor.processDue()

            f.attempts.shouldBeEmpty()
            f.task().status shouldBe BackgroundTaskStatus.FAILED
        }

        "handler can say that it is not the right time, or that the task is not needed" {
            val f = Fixture()
            val later = f.clock.now.plus(Duration.ofHours(8))
            f.action = { BackgroundTaskResult.NotNow(later) }
            f.service.addOrReopen(normal, "k", owner)
            f.processor.processDue()
            f.task().attempts shouldBe 0
            f.task().nextAttemptAt shouldBe later

            f.clock.now = later
            f.action = { BackgroundTaskResult.Cancelled("Refunded") }
            f.processor.processDue()
            f.task().status shouldBe BackgroundTaskStatus.CANCELLED
            f.task().lastError shouldBe "Refunded"
        }

        "payment tasks go first, then the longest waiting ones, planned tasks wait" {
            val f = Fixture()
            f.service.addOrReopen(normal, "newer", firstAttemptAt = f.clock.now.minusSeconds(5))
            f.service.addOrReopen(normal, "older", firstAttemptAt = f.clock.now.minusSeconds(10))
            f.service.addOrReopen(important, "payment")
            f.service.addOrReopen(normal, "planned", firstAttemptAt = f.clock.now.plusSeconds(60))
            verify(exactly = 3) { f.events.publishEvent(any<BackgroundTaskAddedEvent>()) }

            f.processor.processDue()

            f.processedKeys() shouldBe listOf("payment", "older", "newer")
        }

        "task of an unknown kind waits for the version that knows it" {
            val f = Fixture()
            f.service.addOrReopen(BackgroundTaskKind("FUTURE", 1000), "k", owner)
            f.service.addOrReopen(normal, "k")

            f.processor.processDue()

            f.attempts.size shouldBe 1
            f.task().attempts shouldBe 0
        }

        "task is stored only with the transaction of the caller" {
            val f = Fixture()
            shouldThrow<IllegalStateException> {
                db.transactions.execute<Unit> {
                    f.service.addOrReopen(normal, "k", owner)
                    error("Business change failed")
                }
            }

            f.service.findByOwners("RUN", listOf("r1")).shouldBeEmpty()
        }

        "done and cancelled tasks are deleted after 90 days, failed and waiting ones stay" {
            val f = Fixture()
            listOf("DONE", "CANCELLED", "FAILED").forEach { status ->
                listOf(89, 91).forEach { days ->
                    db.dsl.execute(
                        "INSERT INTO background_tasks (id, kind, task_key, owner_type, owner_id, status, created, finished_at) " +
                            "VALUES ('$status$days', 'NORMAL', '$status$days', 'RUN', 'r1', '$status', now(), " +
                            "timestamp '2026-12-01 10:00' - interval '$days days')"
                    )
                }
            }
            f.service.addOrReopen(normal, "waiting", owner)

            BackgroundTaskJob(f.processor, f.repository, f.clock).deleteOldTasks()

            f.service
                .findByOwners("RUN", listOf("r1"))
                .map { it.key }
                .toSet() shouldBe
                setOf("DONE89", "CANCELLED89", "FAILED89", "FAILED91", "waiting")
        }
    })
