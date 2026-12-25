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
import org.jooq.DSLContext
import org.jooq.SQLDialect
import org.jooq.impl.DataSourceConnectionProvider
import org.jooq.impl.DefaultDSLContext
import org.springframework.aop.framework.ProxyFactory
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource
import org.springframework.transaction.interceptor.TransactionInterceptor
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.postgresql.PostgreSQLContainer
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.service.UserActivityLogService
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.orders.domain.PaymentConfirmationResult
import org.xbery.artbeams.orders.domain.PaymentMethod
import org.xbery.artbeams.orders.repository.OrderItemRepository
import org.xbery.artbeams.orders.repository.OrderRepository
import org.xbery.artbeams.orders.repository.mapper.OrderItemMapper
import org.xbery.artbeams.orders.repository.mapper.OrderItemUnmapper
import org.xbery.artbeams.orders.repository.mapper.OrderMapper
import org.xbery.artbeams.orders.repository.mapper.OrderUnmapper
import org.xbery.artbeams.orders.service.OrderServiceImpl
import org.xbery.artbeams.postpayment.domain.PermanentTaskFailureException
import org.xbery.artbeams.postpayment.domain.PostPaymentTask
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskStatus
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskType
import org.xbery.artbeams.postpayment.job.PostPaymentTaskJob
import org.xbery.artbeams.postpayment.repository.PostPaymentTaskRepository
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

/**
 * Payment and the following steps with the real repositories against a throwaway PostgreSQL in Docker.
 * Only the external services (attempts of tasks) are simulated.
 */
@EnabledIf(DockerCondition::class)
class PostPaymentTaskProcessingTest :
    StringSpec({
        val postgres = PostgreSQLContainer("postgres:17")
        lateinit var dsl: DSLContext
        lateinit var transactions: TransactionTemplate

        beforeSpec {
            postgres.start()
            postgres.createConnection("").use { it.createStatement().execute(File("src/main/resources/sql/create_tables.sql").readText()) }
            val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
            dsl = DefaultDSLContext(DataSourceConnectionProvider(TransactionAwareDataSourceProxy(dataSource)), SQLDialect.POSTGRES)
            transactions = TransactionTemplate(DataSourceTransactionManager(dataSource))
            dsl.execute(
                "INSERT INTO users (id, created, created_by, modified, modified_by, login, password) " +
                    "VALUES ('u1', now(), 'u1', now(), 'u1', 'jana@example.com', 'x')"
            )
            dsl.execute(
                "INSERT INTO products (id, created, created_by, modified, modified_by, slug, title, price_regular) " +
                    "VALUES ('p1', now(), 'u1', now(), 'u1', 'kniha', 'Kniha', 490)"
            )
        }
        afterSpec { postgres.stop() }

        /** Applies @Transactional annotations as the application does. */
        @Suppress("UNCHECKED_CAST")
        fun <T : Any> transactional(target: T): T = ProxyFactory(target)
            .apply {
                isProxyTargetClass = true
                addAdvice(TransactionInterceptor(requireNotNull(transactions.transactionManager), AnnotationTransactionAttributeSource()))
            }.proxy as T

        class MutableClock(
            var now: Instant
        ) : Clock() {
            override fun instant(): Instant = now

            override fun getZone(): ZoneId = ZoneOffset.UTC

            override fun withZone(zone: ZoneId): Clock = this
        }

        /** Application with one confirmed order. New [processor] = restarted application or another instance. */
        class Fixture {
            val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
            val attempts = ConcurrentLinkedQueue<PostPaymentTaskType>()
            var failing: Map<PostPaymentTaskType, Exception> = emptyMap()
            var duringAttempt: (PostPaymentTask) -> Unit = {}
            val executor = mockk<PostPaymentTaskExecutor> {
                every { execute(any(), any()) } answers {
                    val task = firstArg<PostPaymentTask>()
                    attempts.add(task.type)
                    duringAttempt(task)
                    failing[task.type]?.let { throw it }
                }
            }
            val events = mockk<SystemEventLogService>(relaxed = true)
            val activityLog = mockk<UserActivityLogService>(relaxed = true)
            val job = mockk<PostPaymentTaskJob>(relaxed = true)
            val tasks = transactional(PostPaymentTaskRepository(dsl))
            val orders = OrderRepository(dsl, OrderMapper(), OrderUnmapper())
            val orderItems = OrderItemRepository(dsl, OrderItemMapper(), OrderItemUnmapper())
            val service = PostPaymentTaskService(tasks, orders, orderItems, activityLog, job, clock)
            val orderService = OrderServiceImpl(orders, orderItems, mockk(), activityLog, mockk(), service, transactions)
            val processor = processor()

            init {
                dsl.execute("DELETE FROM post_payment_tasks; DELETE FROM order_items; DELETE FROM orders;")
                dsl.execute(
                    "INSERT INTO orders (id, created, created_by, modified, modified_by, order_number, state) " +
                        "VALUES ('o1', now(), 'u1', now(), 'u1', '2612010001', 'CONFIRMED')"
                )
                dsl.execute(
                    "INSERT INTO order_items (id, created, created_by, modified, modified_by, order_id, product_id, quantity, price) " +
                        "VALUES ('i1', now(), 'u1', now(), 'u1', 'o1', 'p1', 1, 490)"
                )
            }

            fun processor() = PostPaymentTaskProcessor(tasks, orders, executor, events, transactions, clock)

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
            verify(exactly = 1) { f.job.processNow() }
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
                .distinct() shouldBe listOf(PostPaymentTaskStatus.DONE)
            f.pay() shouldBe PaymentConfirmationResult.ALREADY_PAID
            f.processor.processDue()
            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 1
        }

        "order is not paid when its steps cannot be stored" {
            val f = Fixture()
            val broken = mockk<PostPaymentTaskService> { every { scheduleForPaidOrder(any()) } throws IllegalStateException("DB error") }
            val orderService = OrderServiceImpl(f.orders, f.orderItems, mockk(), f.activityLog, mockk(), broken, transactions)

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
            failed.status shouldBe PostPaymentTaskStatus.PENDING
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
            f.task()?.status shouldBe PostPaymentTaskStatus.DONE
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
            f.task()?.status shouldBe PostPaymentTaskStatus.FAILED
            f.count(PostPaymentTaskType.ADMIN_ALERT) shouldBe 1
            f.task(PostPaymentTaskType.ADMIN_ALERT)?.status shouldBe PostPaymentTaskStatus.DONE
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
            f.task(PostPaymentTaskType.ADMIN_ALERT)?.status shouldBe PostPaymentTaskStatus.FAILED
        }

        "refund stops the attempts, a new payment of the order starts them again" {
            val f = Fixture()
            f.failing = mapOf(PostPaymentTaskType.ACCESS_EMAIL to mailDown)
            f.pay()
            f.processor.processDue()
            dsl.execute("UPDATE orders SET state = 'CANCELLED' WHERE id = 'o1'")
            f.runFor(Duration.ofHours(1))
            f.count(PostPaymentTaskType.ACCESS_EMAIL) shouldBe 1
            f.task()?.status shouldBe PostPaymentTaskStatus.CANCELLED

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
            val claimed = crashed.tasks
                .claimNext(
                    crashed.clock.now,
                    crashed.clock.now.plus(PostPaymentTaskProcessor.LEASE_DURATION)
                ).shouldNotBeNull()
            crashed.processor.processDue()
            crashed.attempts.size shouldBe 2
            crashed.clock.now = crashed.clock.now
                .plus(PostPaymentTaskProcessor.LEASE_DURATION)
                .plusSeconds(1)
            crashed.processor.processDue()
            crashed.attempts.size shouldBe 3

            // The late result of the first instance is ignored
            crashed.tasks.retryAt(claimed, crashed.clock.now, "late") shouldBe false
            crashed.tasks.finish(claimed, PostPaymentTaskStatus.FAILED, crashed.clock.now) shouldBe false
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
            f.task()?.status shouldBe PostPaymentTaskStatus.FAILED
            f.resend() shouldBe true
            f.task()?.attempts shouldBe 0

            dsl.execute("DELETE FROM post_payment_tasks")
            f.failing = emptyMap()
            f.resend() shouldBe true
            f.processor.processDue()
            f.task()?.status shouldBe PostPaymentTaskStatus.DONE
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
    })
