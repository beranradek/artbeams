package org.xbery.artbeams.postpayment.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.jooq.impl.DSL
import org.springframework.context.ApplicationEventPublisher
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.common.persistence.MutableClock
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.common.tasks.domain.PermanentTaskFailureException
import org.xbery.artbeams.common.tasks.repository.BackgroundTaskRepository
import org.xbery.artbeams.common.tasks.service.BackgroundTaskAddedEvent
import org.xbery.artbeams.common.tasks.service.BackgroundTaskProcessor
import org.xbery.artbeams.common.tasks.service.BackgroundTaskService
import org.xbery.artbeams.jooq.schema.tables.references.POST_PAYMENT_TASKS
import org.xbery.artbeams.orders.domain.PaymentConfirmationResult
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.orders.repository.OrderItemRepository
import org.xbery.artbeams.orders.repository.OrderRepository
import org.xbery.artbeams.orders.repository.mapper.OrderItemMapper
import org.xbery.artbeams.orders.repository.mapper.OrderItemUnmapper
import org.xbery.artbeams.orders.repository.mapper.OrderMapper
import org.xbery.artbeams.orders.repository.mapper.OrderUnmapper
import org.xbery.artbeams.orders.service.OrderServiceImpl
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskType
import org.xbery.artbeams.postpayment.repository.OldPostPaymentTaskRepository
import org.xbery.artbeams.postpayment.repository.PostPaymentTaskRepository
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import org.xbery.artbeams.users.domain.User
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

/**
 * Payment and the following steps with the real repositories against a throwaway PostgreSQL in Docker.
 * Only the external services (attempts of tasks) are simulated.
 */
@EnabledIf(DockerCondition::class)
class PostPaymentTaskProcessingTest :
    StringSpec({
        lateinit var db: TestDatabase

        beforeSpec {
            db = TestDatabase()
            db.dsl.execute(
                "INSERT INTO users (id, created, created_by, modified, modified_by, login, password) " +
                    "VALUES ('u1', now(), 'u1', now(), 'u1', 'jana@example.com', 'x')"
            )
            db.dsl.execute(
                "INSERT INTO products (id, created, created_by, modified, modified_by, slug, title, price_regular) " +
                    "VALUES ('p1', now(), 'u1', now(), 'u1', 'kniha', 'Kniha', 490)"
            )
        }
        afterSpec { db.close() }

        /** Application with one confirmed order. New [processor] = restarted application or another instance. */
        class Fixture {
            val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
            val attempts = ConcurrentLinkedQueue<PostPaymentTaskType>()
            var failing: Map<PostPaymentTaskType, Exception> = emptyMap()
            var duringAttempt: () -> Unit = {}
            val events = mockk<SystemEventLogService>(relaxed = true)
            val activityLog = mockk<UserActivityLogService>(relaxed = true)
            val publisher = mockk<ApplicationEventPublisher>(relaxed = true)
            val queue = db.transactional(BackgroundTaskRepository(db.dsl))
            val tasks = BackgroundTaskService(queue, publisher, clock)
            val oldTasks = db.transactional(OldPostPaymentTaskRepository(db.dsl))
            val orders = OrderRepository(db.dsl, OrderMapper(), OrderUnmapper())
            val orderItems = OrderItemRepository(db.dsl, OrderItemMapper(), OrderItemUnmapper())
            val service = PostPaymentTaskService(tasks, PostPaymentTaskRepository(db.dsl), orders, orderItems, activityLog, clock)
            val orderService = OrderServiceImpl(orders, orderItems, mockk(), activityLog, mockk(), service, db.transactions)
            val handler = PostPaymentTaskHandler(
                tasks,
                orders,
                orderItems,
                mockk { every { findByIdWithRoles("u1") } returns User(AssetAttributes.EMPTY, "jana@example.com", "", "", "", null, emptyList()) },
                mockk {
                    every { findProducts() } returns listOf(
                        mockk {
                            every { id } returns "p1"
                            every { mailingGroupId } returns "g1"
                        }
                    )
                },
                mockk { every { sendPasswordSetupMail(any()) } answers { attempt(PostPaymentTaskType.ACCESS_EMAIL) } },
                mockk(),
                mockk {
                    every { startForAcquisition(any(), any(), any()) } answers {
                        attempt(PostPaymentTaskType.EMAIL_WORKFLOW)
                        true
                    }
                },
                mockk {
                    every { subscribeToGroup(any(), any(), any(), any()) } answers {
                        attempt(PostPaymentTaskType.MAILING_GROUP)
                        mockk()
                    }
                },
                mockk { every { sendPostPaymentFailureAlert(any(), any()) } answers { attempt(PostPaymentTaskType.ADMIN_ALERT) } },
                events,
                clock
            )
            val processor = processor()

            init {
                db.dsl.execute("DELETE FROM background_tasks; DELETE FROM post_payment_tasks; DELETE FROM order_items; DELETE FROM orders;")
                db.dsl.execute(
                    "INSERT INTO orders (id, created, created_by, modified, modified_by, order_number, state) " +
                        "VALUES ('o1', now(), 'u1', now(), 'u1', '2612010001', 'CONFIRMED')"
                )
                db.dsl.execute(
                    "INSERT INTO order_items (id, created, created_by, modified, modified_by, order_id, product_id, quantity, price) " +
                        "VALUES ('i1', now(), 'u1', now(), 'u1', 'o1', 'p1', 1, 490)"
                )
            }

            fun processor() = BackgroundTaskProcessor(queue, listOf(handler), db.transactions, clock)

            private fun attempt(type: PostPaymentTaskType) {
                attempts.add(type)
                duringAttempt()
                failing[type]?.let { throw it }
            }

            fun pay() = orderService.confirmPayment("o1", PaymentMethod.SIMPLESHOP)

            fun task(type: PostPaymentTaskType = PostPaymentTaskType.ACCESS_EMAIL) = service.findByOrderId("o1").find { it.type == type }

            fun count(type: PostPaymentTaskType) = attempts.count { it == type }

            fun resend() = service.resendAccessEmail("o1", "admin-1")

            /** Runs the processor each minute of the given time, as the scheduled job does. */
            fun runFor(duration: Duration) {
                val end = clock.now.plus(duration)
                while (clock.now < end) {
                    // Reason: jump to the next due task, minutes without any work would only slow down the test.
                    val next = service.findByOrderId("o1").mapNotNull { it.nextAttemptAt }.minOrNull() ?: end
                    clock.now = minOf(maxOf(next, clock.now.plusSeconds(60)), end)
                    processor.processDue()
                }
            }
        }

        val mailDown = IllegalStateException("mail down for jana@example.com")

        "payment schedules each step once, repeated callback and repeated run do nothing" {
            val f = Fixture()

            f.pay() shouldBe PaymentConfirmationResult.CONFIRMED
            f.pay() shouldBe PaymentConfirmationResult.ALREADY_PAID
            verify { f.publisher.publishEvent(any<BackgroundTaskAddedEvent>()) }
            f.attempts.shouldBeEmpty()

            repeat(3) { f.processor.processDue() }

            f.attempts.toList().shouldContainExactlyInAnyOrder(
                PostPaymentTaskType.ACCESS_EMAIL,
                PostPaymentTaskType.EMAIL_WORKFLOW,
                PostPaymentTaskType.MAILING_GROUP
            )
            f.service
                .findByOrderId("o1")
                .map { it.status }
                .distinct() shouldBe listOf(BackgroundTaskStatus.DONE)
            f.pay() shouldBe PaymentConfirmationResult.ALREADY_PAID
            f.processor.processDue()
            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 1
        }

        "order is not paid when its steps cannot be stored" {
            val f = Fixture()
            val broken = mockk<PostPaymentTaskService> { every { scheduleForPaidOrder(any()) } throws IllegalStateException("DB error") }
            val orderService = OrderServiceImpl(f.orders, f.orderItems, mockk(), f.activityLog, mockk(), broken, db.transactions)

            shouldThrow<IllegalStateException> { orderService.confirmPayment("o1", PaymentMethod.SIMPLESHOP) }

            f.orders
                .requireById("o1")
                .state.name shouldBe "CONFIRMED"
        }

        "failed e-mail is sent by a later attempt after a restart, other steps are not affected or repeated" {
            val f = Fixture()
            f.failing = mapOf(PostPaymentTaskType.ACCESS_EMAIL to mailDown)
            f.pay()
            f.processor.processDue()
            val failed = f.task().shouldNotBeNull()
            failed.status shouldBe BackgroundTaskStatus.PENDING
            failed.nextAttemptAt shouldBe f.clock.now.plusSeconds(60)
            failed.lastError.shouldNotBeNull() shouldNotContain "jana@"

            f.failing = emptyMap()
            val restarted = f.processor()
            restarted.processDue()
            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 1

            f.clock.now = f.clock.now.plusSeconds(61)
            repeat(2) { restarted.processDue() }

            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 2
            f.count(PostPaymentTaskType.MAILING_GROUP) shouldBe 1
            f.task()?.status shouldBe BackgroundTaskStatus.DONE
            f.task()?.lastError shouldBe null
        }

        "gives up after 10 attempts in about 24 hours and alerts the administrator" {
            val f = Fixture()
            f.failing = mapOf(PostPaymentTaskType.ACCESS_EMAIL to mailDown)
            f.pay()
            f.processor.processDue()

            f.runFor(Duration.ofHours(23))
            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 9
            f.count(PostPaymentTaskType.ADMIN_ALERT) shouldBe 0
            f.runFor(Duration.ofHours(48))

            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 10
            f.task()?.status shouldBe BackgroundTaskStatus.FAILED
            f.count(PostPaymentTaskType.ADMIN_ALERT) shouldBe 1
            f.task(PostPaymentTaskType.ADMIN_ALERT)?.status shouldBe BackgroundTaskStatus.DONE
            f.service.findOrdersWithFailedStep() shouldBe mapOf("o1" to "2612010001")
            // The first failure and giving up
            verify(exactly = 2) { f.events.logError(any(), any(), any(), any(), any(), "ORDER", "o1", any(), any()) }
        }

        "undeliverable alert is repeated with the same limit and does not start another alert" {
            val f = Fixture()
            f.failing = mapOf(
                PostPaymentTaskType.ACCESS_EMAIL to PermanentTaskFailureException("No address"),
                PostPaymentTaskType.ADMIN_ALERT to mailDown
            )
            f.pay()
            f.processor.processDue()
            f.runFor(Duration.ofHours(72))

            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 1
            f.count(PostPaymentTaskType.ADMIN_ALERT) shouldBe 10
            f.task(PostPaymentTaskType.ADMIN_ALERT)?.status shouldBe BackgroundTaskStatus.FAILED
        }

        "refund stops the attempts, a new payment of the order starts them again" {
            val f = Fixture()
            f.failing = mapOf(PostPaymentTaskType.ACCESS_EMAIL to mailDown)
            f.pay()
            f.processor.processDue()
            db.dsl.execute("UPDATE orders SET state = 'CANCELLED' WHERE id = 'o1'")
            f.runFor(Duration.ofHours(1))
            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 1
            f.task()?.status shouldBe BackgroundTaskStatus.CANCELLED

            f.failing = emptyMap()
            f.pay() shouldBe PaymentConfirmationResult.CONFIRMED
            f.processor.processDue()

            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 2
            f.count(PostPaymentTaskType.MAILING_GROUP) shouldBe 1
        }

        "task claimed by one instance is not processed by another one until the lease ends" {
            val f = Fixture()
            f.pay()
            val other = f.processor()
            f.duringAttempt = {
                f.duringAttempt = {}
                other.processDue()
            }
            f.processor.processDue()
            f.attempts.size shouldBe 3

            // The instance stopped in the middle of an attempt
            val crashed = Fixture()
            crashed.pay()
            val claimed = crashed.queue
                .claimNext(
                    PostPaymentTaskType.entries.map { it.kind.name },
                    crashed.clock.now,
                    crashed.clock.now.plus(BackgroundTaskProcessor.LEASE_DURATION)
                ).shouldNotBeNull()
            crashed.processor.processDue()
            crashed.attempts.size shouldBe 2
            crashed.clock.now = crashed.clock.now
                .plus(BackgroundTaskProcessor.LEASE_DURATION)
                .plusSeconds(1)
            crashed.processor.processDue()
            crashed.attempts.size shouldBe 3

            // The late result of the first instance is ignored
            crashed.queue.retryAt(claimed, crashed.clock.now, "late") shouldBe false
            crashed.queue.finish(claimed, BackgroundTaskStatus.FAILED, crashed.clock.now) shouldBe false
        }

        "parallel instances and parallel payment callbacks send the e-mail only once" {
            repeat(5) {
                val f = Fixture()
                val confirmed = ConcurrentLinkedQueue<PaymentConfirmationResult>()
                (1..4).map { thread { confirmed.add(f.pay()) } }.forEach { it.join() }
                confirmed.count { it == PaymentConfirmationResult.CONFIRMED } shouldBe 1

                f.duringAttempt = { Thread.sleep(5) }
                (1..4).map { thread { f.processor().processDue() } }.forEach { it.join() }
                f.processor.processDue()
                f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 1
                f.attempts.size shouldBe 3
            }
        }

        "administrator sends the e-mail again, a double click sends it once" {
            val f = Fixture()
            f.pay()
            f.processor.processDue()
            f.resend() shouldBe false

            f.clock.now = f.clock.now.plusSeconds(61)
            f.resend() shouldBe true
            f.duringAttempt = { f.resend() shouldBe false }
            f.processor.processDue()
            f.duringAttempt = {}
            f.resend() shouldBe false
            f.processor.processDue()

            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 2
            verify(exactly = 1) {
                f.activityLog.logActivity("admin-1", ActionType.POST_PAYMENT_STEP_REPEATED, any(), "o1", any(), any(), any())
            }
        }

        "administrator starts a failed e-mail again with all attempts, also for an order without stored steps" {
            val f = Fixture()
            f.failing = mapOf(PostPaymentTaskType.ACCESS_EMAIL to PermanentTaskFailureException("No address"))
            f.pay()
            f.processor.processDue()
            f.task()?.status shouldBe BackgroundTaskStatus.FAILED
            f.resend() shouldBe true
            f.task()?.attempts shouldBe 0

            db.dsl.execute("DELETE FROM background_tasks")
            f.failing = emptyMap()
            f.resend() shouldBe true
            f.processor.processDue()
            f.task()?.status shouldBe BackgroundTaskStatus.DONE
        }

        "e-mail of an unpaid order cannot be sent by the administrator" {
            val f = Fixture()

            shouldThrow<IllegalArgumentException> { f.resend() }

            f.task() shouldBe null
        }

        "administrator repeats only the failed steps" {
            val f = Fixture()
            f.failing = mapOf(PostPaymentTaskType.MAILING_GROUP to PermanentTaskFailureException("Order item i1 does not exist"))
            f.pay()
            f.processor.processDue()
            f.failing = emptyMap()

            f.service.repeatFailedSteps("o1", "admin-1") shouldBe 1
            f.processor.processDue()

            f.count(PostPaymentTaskType.MAILING_GROUP) shouldBe 2
            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 1
            f.service.repeatFailedSteps("o1", "admin-1") shouldBe 0
        }

        "tasks are deleted together with the order" {
            val f = Fixture()
            f.pay()

            f.orderService.deleteOrder("o1") shouldBe true

            f.service.findByOrderId("o1").shouldBeEmpty()
        }

        val old = POST_PAYMENT_TASKS
        val earlier = Instant.parse("2026-12-01T09:00:00Z")

        /** Task written by the application version before the shared queue. */
        fun addOldTask(
            type: PostPaymentTaskType,
            subjectId: String,
            status: BackgroundTaskStatus,
            nextAttemptAt: Instant? = earlier.takeIf { status == BackgroundTaskStatus.PENDING },
            claimedUntil: Instant? = null,
            created: Instant = earlier,
            finishedAt: Instant? = earlier.takeIf { status != BackgroundTaskStatus.PENDING }
        ) {
            db.dsl
                .insertInto(old)
                .set(old.ID, "old-$type")
                .set(old.ORDER_ID, "o1")
                .set(old.TASK_TYPE, type.name)
                .set(old.SUBJECT_ID, subjectId)
                .set(old.STATUS, status.name)
                .set(old.ATTEMPTS, 3)
                .set(old.CREATED, created)
                .set(old.NEXT_ATTEMPT_AT, nextAttemptAt)
                .set(old.CLAIMED_UNTIL, claimedUntil)
                .set(old.FINISHED_AT, finishedAt)
                .set(old.LAST_ERROR, "HTTP 500")
                .execute()
        }

        fun count(table: String) = db.dsl.fetchCount(DSL.table(table))

        "tasks of the previous version are moved and processed once" {
            val f = Fixture()
            db.dsl.execute("UPDATE orders SET state = 'PAID'")
            addOldTask(PostPaymentTaskType.ACCESS_EMAIL, "o1", BackgroundTaskStatus.PENDING)
            addOldTask(PostPaymentTaskType.EMAIL_WORKFLOW, "i1", BackgroundTaskStatus.DONE)
            addOldTask(PostPaymentTaskType.MAILING_GROUP, "i1", BackgroundTaskStatus.FAILED)

            (1..4).map { thread { f.oldTasks.moveToBackgroundTasks(f.clock.now) } }.forEach { it.join() }

            count("post_payment_tasks") shouldBe 0
            f.service.findOrdersWithFailedStep() shouldBe mapOf("o1" to "2612010001")
            f.task().shouldNotBeNull().attempts shouldBe 3
            repeat(2) { f.processor.processDue() }
            f.attempts.toList() shouldBe listOf(PostPaymentTaskType.ACCESS_EMAIL)
            f.task()?.status shouldBe BackgroundTaskStatus.DONE
            f.task(PostPaymentTaskType.MAILING_GROUP)?.lastError shouldBe "HTTP 500"
        }

        "task that the previous version is working on is moved after its lease ends" {
            val f = Fixture()
            db.dsl.execute("UPDATE orders SET state = 'PAID'")
            val leaseEnd = f.clock.now.plus(Duration.ofMinutes(5))
            addOldTask(PostPaymentTaskType.ACCESS_EMAIL, "o1", BackgroundTaskStatus.PENDING, leaseEnd, leaseEnd)

            f.oldTasks.moveToBackgroundTasks(f.clock.now) shouldBe 0
            f.clock.now = f.clock.now.plus(Duration.ofMinutes(6))
            f.oldTasks.moveToBackgroundTasks(f.clock.now) shouldBe 1

            f.processor.processDue()
            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 1
        }

        "older task of the previous version does not start a newer finished one again" {
            val f = Fixture()
            f.pay()
            f.processor.processDue()
            // Claimed by the previous version when it was stopped, the administrator sent the e-mail again by the new version.
            addOldTask(PostPaymentTaskType.ACCESS_EMAIL, "o1", BackgroundTaskStatus.PENDING, earlier, earlier)

            f.oldTasks.moveToBackgroundTasks(f.clock.now) shouldBe 1
            f.processor.processDue()

            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 1
        }

        "task that the previous version added after the move is processed" {
            val f = Fixture()
            f.pay()
            f.processor.processDue()
            addOldTask(PostPaymentTaskType.ACCESS_EMAIL, "o1", BackgroundTaskStatus.PENDING, created = f.clock.now.plusSeconds(1))

            f.oldTasks.moveToBackgroundTasks(f.clock.now)
            f.processor.processDue()

            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 2
        }

        "task that the previous version did later is not repeated, an older result is ignored" {
            val f = Fixture()
            f.failing = mapOf(PostPaymentTaskType.ACCESS_EMAIL to PermanentTaskFailureException("No address"))
            f.pay()
            f.processor.processDue()

            addOldTask(PostPaymentTaskType.ACCESS_EMAIL, "o1", BackgroundTaskStatus.DONE)
            f.oldTasks.moveToBackgroundTasks(f.clock.now)
            f.task()?.status shouldBe BackgroundTaskStatus.FAILED

            addOldTask(PostPaymentTaskType.ACCESS_EMAIL, "o1", BackgroundTaskStatus.DONE, finishedAt = f.clock.now.plusSeconds(1))
            f.oldTasks.moveToBackgroundTasks(f.clock.now)
            f.task()?.status shouldBe BackgroundTaskStatus.DONE
            f.service.findOrdersWithFailedStep() shouldBe emptyMap()
        }

        "rollback script returns all tasks to the previous version, the next deploy moves them again" {
            val f = Fixture()
            f.failing = mapOf(PostPaymentTaskType.ACCESS_EMAIL to mailDown)
            f.pay()
            f.processor.processDue()
            db.dsl.execute("INSERT INTO background_tasks (id, kind, task_key, status, created) VALUES ('x', 'OTHER', 'x', 'PENDING', now())")
            val before = f.service.findByOrderId("o1").toSet()

            repeat(2) { db.runScript("docs/database/rollback/V7_post_payment_tasks_back.sql") }

            count("post_payment_tasks") shouldBe 3
            count("background_tasks") shouldBe 1
            f.oldTasks.moveToBackgroundTasks(f.clock.now) shouldBe 3
            f.service.findByOrderId("o1").toSet() shouldBe before
        }
    })
