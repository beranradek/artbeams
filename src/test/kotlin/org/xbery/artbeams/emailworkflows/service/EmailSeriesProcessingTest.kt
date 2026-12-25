package org.xbery.artbeams.emailworkflows.service

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.jooq.impl.DSL
import org.springframework.context.ApplicationEventPublisher
import org.xbery.artbeams.admin.notification.AdminNotificationService
import org.xbery.artbeams.common.mailer.service.MailgunMailSender
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.persistence.MutableClock
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.jooq.instantField
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskLink
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskOwner
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskStatus
import org.xbery.artbeams.common.tasks.repository.BackgroundTaskRepository
import org.xbery.artbeams.common.tasks.service.BackgroundTaskAdminService
import org.xbery.artbeams.common.tasks.service.BackgroundTaskProcessor
import org.xbery.artbeams.common.tasks.service.BackgroundTaskService
import org.xbery.artbeams.consents.service.ConsentService
import org.xbery.artbeams.emailtemplates.repository.EmailTemplateRepository
import org.xbery.artbeams.emailtemplates.service.EmailTemplateMailer
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesStart
import org.xbery.artbeams.emailworkflows.domain.EmailSeriesTasks
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowConsentBasis
import org.xbery.artbeams.emailworkflows.domain.EmailWorkflowTrigger
import org.xbery.artbeams.emailworkflows.domain.FailedEmailSeriesDeliveries
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowDeliveryRepository
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRepository
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowRunRepository
import org.xbery.artbeams.emailworkflows.repository.OldEmailWorkflowDeliveryRepository
import org.xbery.artbeams.jooq.schema.tables.references.BACKGROUND_TASKS
import org.xbery.artbeams.systemevents.service.SystemEventLogService
import org.xbery.artbeams.userproducts.repository.UserProductRepository
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

/** E-mail series from the download to the last e-mail with the real repositories against PostgreSQL in Docker, only sending is simulated. */
@EnabledIf(DockerCondition::class)
class EmailSeriesProcessingTest :
    StringSpec({
        lateinit var db: TestDatabase
        val start = Instant.parse("2026-12-01T10:00:00Z") // 11:00 CET

        beforeSpec {
            db = TestDatabase()
            db.dsl.execute(
                """
                INSERT INTO users (id, created, created_by, modified, modified_by, login, password)
                VALUES ('u1', now(), 'u1', now(), 'u1', 'jana@example.com', 'x'), ('u2', now(), 'u2', now(), 'u2', 'petr@example.com', 'x');
                INSERT INTO products (id, created, created_by, modified, modified_by, slug, title, price_regular)
                VALUES ('p1', now(), 'u1', now(), 'u1', 'kniha', 'Kniha', 0);
                INSERT INTO email_templates (id, created, created_by, modified, modified_by, template_key, subject, body_html)
                VALUES ('t1', now(), 'u1', now(), 'u1', 'first', 'First', '<p>1</p>'), ('t2', now(), 'u1', now(), 'u1', 'second', 'Second', '<p>2</p>');
                INSERT INTO email_workflows (id, created, created_by, modified, modified_by, product_id, name, trigger_event)
                VALUES ('w1', now(), 'u1', now(), 'u1', 'p1', 'Tipy', 'DOWNLOAD');
                INSERT INTO email_workflow_steps (id, workflow_id, email_template_id, step_order, delay_minutes, delay_days, send_time)
                VALUES ('s1', 'w1', 't1', 0, 0, 0, NULL), ('s2', 'w1', 't2', 1, 0, 2, '09:00');
                """.trimIndent()
            )
        }
        afterSpec { db.close() }

        class Fixture {
            val clock = MutableClock(start)
            val sent = ConcurrentLinkedQueue<String>()
            var failing: Exception? = null
            var duringSend: () -> Unit = {}
            val summaries = mutableListOf<Pair<LocalDate, List<FailedEmailSeriesDeliveries>>>()
            var summaryAttempts = 0
            val events = mockk<SystemEventLogService>(relaxed = true)
            val queue = db.transactional(BackgroundTaskRepository(db.dsl))
            val tasks = BackgroundTaskService(queue, mockk<ApplicationEventPublisher>(relaxed = true), clock)
            val deliveries = EmailWorkflowDeliveryRepository(db.dsl)
            val runs = EmailWorkflowRunRepository(db.dsl)
            val old = db.transactional(OldEmailWorkflowDeliveryRepository(db.dsl, BackgroundTaskRepository(db.dsl)))
            val trigger = db.transactional(
                EmailWorkflowTriggerService(EmailWorkflowRepository(db.dsl), runs, deliveries, UserProductRepository(db.dsl), tasks, clock)
            )
            val runService = db.transactional(EmailWorkflowRunService(runs, deliveries, tasks, clock))
            val mailSender = mockk<MailgunMailSender> {
                every { sendMailWithHtml(any(), any(), any(), any(), any()) } answers {
                    duringSend()
                    failing?.let { throw it }
                    sent.add("${args[1]} ${args[0]}")
                    mockk(relaxed = true)
                }
            }
            val notifications = mockk<AdminNotificationService> {
                every { sendEmailSeriesFailureSummary(any(), any()) } answers {
                    summaryAttempts++
                    failing?.let { throw it }
                    summaries.add(firstArg<LocalDate>() to secondArg())
                }
            }
            val handlers = listOf(
                EmailSeriesStartHandler(trigger, EmailSeriesFailureSummaryScheduler(tasks), events),
                EmailSeriesDeliveryHandler(
                    deliveries,
                    EmailTemplateMailer(EmailTemplateRepository(db.dsl), mailSender),
                    mockk<ConsentService> { every { hasValidConsent(any(), any()) } returns true },
                    mockk { every { buildWebLink(any(), any()) } returns "https://example.com/u" },
                    EmailSeriesFailureSummaryScheduler(tasks),
                    events,
                    clock
                ),
                EmailSeriesFailureSummaryHandler(deliveries, notifications)
            )
            val processor = processor()

            init {
                db.dsl.execute(
                    "DELETE FROM background_tasks; DELETE FROM email_workflow_deliveries; DELETE FROM email_workflow_runs; " +
                        "DELETE FROM email_workflows WHERE id <> 'w1'; DELETE FROM order_items; DELETE FROM orders; " +
                        "UPDATE email_workflows SET time_zone = 'Europe/Prague', trigger_event = 'DOWNLOAD'"
                )
            }

            fun processor() = BackgroundTaskProcessor(queue, handlers, db.transactions, clock)

            fun download(user: String = "u1") = trigger.scheduleForDownload(user, "p1", paidProduct = false)

            /** Runs the processor at each planned time until the given time. */
            fun runUntil(end: Instant) {
                while (true) {
                    processor.processDue()
                    val next = db.dsl
                        .select(DSL.min(BACKGROUND_TASKS.NEXT_ATTEMPT_AT))
                        .from(BACKGROUND_TASKS)
                        .fetchOne()
                        ?.value1()
                    if (next == null || next > end) break
                    clock.now = maxOf(next, clock.now.plusSeconds(1))
                }
                clock.now = end
            }

            fun addPaidOrder() {
                db.dsl.execute(
                    """
                    INSERT INTO orders (id, created, created_by, modified, modified_by, order_number, state)
                    VALUES ('o1', now(), 'u1', now(), 'u1', '1', 'PAID');
                    INSERT INTO order_items (id, created, created_by, modified, modified_by, order_id, product_id, quantity, price)
                    VALUES ('i1', now(), 'u1', now(), 'u1', 'o1', 'p1', 1, 490);
                    """.trimIndent()
                )
            }

            /** Performs the action in a transaction, the order is refunded at the same time from another connection. */
            fun refundDuring(action: () -> Unit) {
                lateinit var refund: Thread
                db.transactions.execute {
                    action()
                    refund = thread {
                        db.transactions.execute {
                            db.dsl.execute("UPDATE orders SET state = 'REFUNDED' WHERE id = 'o1'")
                            runService.cancelForUserAndProduct("u1", "p1", "Order refunded")
                        }
                    }
                    Thread.sleep(500)
                }
                refund.join()
            }

            fun deliveryId(step: String, user: String = "u1"): String = db.dsl.fetchValue(
                "SELECT d.id FROM email_workflow_deliveries d JOIN email_workflow_runs r ON r.id = d.run_id " +
                    "WHERE d.step_id = '$step' AND r.user_id = '$user'"
            ) as String

            fun task(step: String, user: String = "u1") =
                queue.findByOwners("EMAIL_SERIES_RUN", runIds()).single { it.key == deliveryId(step, user) }

            fun runIds(): List<String> = db.dsl.fetch("SELECT id FROM email_workflow_runs").map { it[0] as String }

            fun count(sql: String) = (db.dsl.fetchValue("SELECT count(*) FROM $sql") as Number).toInt()

            /** Changes the delivery to the state in which the previous version stored planned deliveries. */
            fun makeOld(step: String, nextAttemptAt: Instant) {
                db.dsl
                    .deleteFrom(BACKGROUND_TASKS)
                    .where(BACKGROUND_TASKS.TASK_KEY.eq(deliveryId(step)))
                    .execute()
                db.dsl
                    .update(DSL.table("email_workflow_deliveries"))
                    .set(instantField(DSL.name("next_attempt_at")), nextAttemptAt)
                    .where(DSL.field("step_id").eq(step))
                    .execute()
            }
        }

        val mailDown = IllegalStateException("mail down for jana@example.com")

        "download starts the series once and each e-mail is sent at its time" {
            val f = Fixture()
            repeat(2) { f.download() }
            f.runIds().shouldBeEmpty()

            f.processor.processDue()
            f.sent.toList() shouldBe listOf("First jana@example.com")
            f.download()
            f.runUntil(Instant.parse("2026-12-03T07:59:59Z"))
            f.sent.size shouldBe 1
            f.runUntil(Instant.parse("2026-12-03T08:00:00Z"))
            f.sent.toList() shouldBe listOf("First jana@example.com", "Second jana@example.com")

            f.runIds().size shouldBe 1
            f.count("email_workflow_deliveries WHERE sent_at IS NULL") shouldBe 0
            f.count("background_tasks WHERE status <> 'DONE'") shouldBe 0
            f.summaries.shouldBeEmpty()
        }

        "request to start the series is lost together with the rolled back download" {
            val f = Fixture()
            db.transactions.execute {
                f.download()
                it.setRollbackOnly()
            }
            f.count("background_tasks") shouldBe 0
        }

        "two workers send an e-mail once" {
            val f = Fixture()
            f.download()
            // The series is started first, so that the workers compete for the e-mail.
            db.dsl.transaction { _ -> f.trigger.start(EmailSeriesStart.of(f.queue.findByOwners("USER", listOf("u1")).single())) }
            f.tasks.cancelByOwner(BackgroundTaskOwner("USER", "u1"), "started by the test")
            f.duringSend = { Thread.sleep(200) }

            List(4) { thread { f.processor().processDue() } }.forEach { it.join() }

            f.sent.toList() shouldBe listOf("First jana@example.com")
        }

        "late result of an expired claim is ignored and the e-mail is not planned again" {
            val f = Fixture()
            f.download()
            var first = true
            f.duringSend = {
                if (first) {
                    first = false
                    // The first worker is slow, another one takes the task over and sends the e-mail. Then the first one fails.
                    f.clock.now = f.clock.now.plus(Duration.ofMinutes(11))
                    f.processor().processDue()
                    throw mailDown
                }
            }

            f.processor.processDue()

            f.sent.size shouldBe 1
            f.task("s1").status shouldBe BackgroundTaskStatus.DONE
            f.runUntil(start.plus(Duration.ofDays(1)))
            f.sent.size shouldBe 1
        }

        "failed e-mails are repeated for a day, then one summary of the day is sent without customer data" {
            val f = Fixture()
            f.failing = mailDown
            f.download("u1")
            f.download("u2")

            f.runUntil(start.plus(Duration.ofHours(23)))
            f.task("s1", "u1").status shouldBe BackgroundTaskStatus.PENDING
            f.runUntil(start.plus(Duration.ofHours(25)))

            val failed = f.task("s1", "u1")
            failed.status shouldBe BackgroundTaskStatus.FAILED
            failed.attempts shouldBe 10
            failed.lastError!! shouldContain "mail down"
            failed.lastError!! shouldNotContain "jana"
            f.count("background_tasks WHERE kind = 'EMAIL_SERIES_FAILURE_SUMMARY'") shouldBe 1
            f.summaries.shouldBeEmpty()

            f.failing = null
            f.runUntil(Instant.parse("2026-12-03T05:59:59Z"))
            f.summaries.shouldBeEmpty()
            f.runUntil(Instant.parse("2026-12-10T12:00:00Z"))

            val (day, failures) = f.summaries.single()
            day shouldBe LocalDate.of(2026, 12, 2)
            failures shouldBe listOf(FailedEmailSeriesDeliveries("Kniha", "Tipy", "first", failed.lastError!!, 2))
            verify(exactly = 2) { f.events.logError(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        }

        "no summary is sent when somebody solved the failures" {
            val f = Fixture()
            f.failing = mailDown
            f.download()
            f.runUntil(start.plus(Duration.ofHours(25)))
            f.failing = null

            f.tasks.addOrReopen(EmailSeriesTasks.DELIVERY, f.deliveryId("s1"), EmailSeriesTasks.ownerOfRun(f.runIds().single())) shouldBe true
            f.runUntil(Instant.parse("2026-12-05T12:00:00Z"))

            f.sent.toList() shouldBe listOf("First jana@example.com", "Second jana@example.com")
            f.summaries.shouldBeEmpty()
        }

        "repeated download starts a series that was added later, the first one is not repeated" {
            val f = Fixture()
            f.download()
            f.processor.processDue()
            db.dsl.execute(
                """
                INSERT INTO email_workflows (id, created, created_by, modified, modified_by, product_id, name, trigger_event)
                VALUES ('w2', now(), 'u1', now(), 'u1', 'p1', 'Nová', 'DOWNLOAD');
                INSERT INTO email_workflow_steps (id, workflow_id, email_template_id, step_order, delay_minutes) VALUES ('s3', 'w2', 't2', 0, 0);
                """.trimIndent()
            )
            f.clock.now = f.clock.now.plusSeconds(60)

            f.download()
            f.processor.processDue()

            f.sent.toList() shouldBe listOf("First jana@example.com", "Second jana@example.com")
            f.runIds().size shouldBe 2
        }

        "summary is sent also after an outage of the mail service that lasts for two weeks" {
            val f = Fixture()
            f.failing = mailDown
            f.download()
            f.runUntil(start.plus(Duration.ofDays(14)))
            f.summaries.shouldBeEmpty()
            // One day as other tasks (10 attempts), then once a day.
            (f.summaryAttempts in 15..45) shouldBe true

            f.failing = null
            f.runUntil(start.plus(Duration.ofDays(16)))

            // The first e-mail failed on 2 December, the second one with a fixed time some days later.
            f.summaries.first().first shouldBe LocalDate.of(2026, 12, 2)
            f.summaries.flatMap { it.second }.map { it.templateKey } shouldBe listOf("first", "second")
            f.count("background_tasks WHERE kind = 'EMAIL_SERIES_FAILURE_SUMMARY' AND status <> 'DONE'") shouldBe 0
        }

        "e-mail with a fixed time is tried only in its send window and given up after 10 attempts" {
            val f = Fixture()
            f.download()
            f.processor.processDue()
            val hours = mutableListOf<Int>()
            f.duringSend = {
                hours.add(
                    f.clock.now
                        .atZone(ZoneId.of("Europe/Prague"))
                        .hour
                )
            }
            f.failing = mailDown

            f.runUntil(start.plus(Duration.ofDays(14)))

            f.task("s2").status shouldBe BackgroundTaskStatus.FAILED
            f.task("s2").attempts shouldBe 10
            hours.size shouldBe 10
            hours.all { it in 9..11 } shouldBe true
        }

        "administrator cancels one e-mail of a series, the others are sent" {
            val f = Fixture()
            val admin = db.transactional(BackgroundTaskAdminService(f.queue, f.handlers, mockk(relaxed = true), f.clock))

            fun items() = admin.findTasks(Pagination(0, 50), null, null).resultPage.records
            f.failing = mailDown
            f.download()
            f.processor.processDue()

            items().single { it.task.kind == "EMAIL_SERIES_START" }.links shouldBe
                listOf(BackgroundTaskLink("Product", "/admin/products/p1/edit"), BackgroundTaskLink("Customer", "/admin/users/u1/edit"))
            val first = items().single { it.task.key == f.deliveryId("s1") }
            first.links shouldBe
                listOf(
                    BackgroundTaskLink("Tipy: first", "/admin/email-workflows#workflow-w1"),
                    BackgroundTaskLink("Customer", "/admin/users/u1/edit")
                )
            admin.cancel(first.task.id, "admin-1") shouldBe true

            f.failing = null
            f.runUntil(Instant.parse("2026-12-04T08:00:00Z"))
            f.sent.toList() shouldBe listOf("Second jana@example.com")
            f.count(
                "email_workflow_deliveries WHERE step_id = 's1' AND cancelled_at IS NOT NULL AND last_error LIKE 'Cancelled by administrator%'"
            ) shouldBe
                1
        }

        "unsubscribe cancels waiting e-mails" {
            val f = Fixture()
            f.download()
            f.processor.processDue()
            val token = db.dsl.fetchValue("SELECT unsubscribe_token FROM email_workflow_runs") as String

            repeat(2) { f.runService.unsubscribe(token)!!.cancelled shouldBe true }

            f.task("s1").status shouldBe BackgroundTaskStatus.DONE
            f.task("s2").status shouldBe BackgroundTaskStatus.CANCELLED
            f.runUntil(Instant.parse("2026-12-10T12:00:00Z"))
            f.sent.size shouldBe 1
        }

        "wrong data of a series do not break the download, the failed start is in the summary" {
            val f = Fixture()
            db.dsl.execute("UPDATE email_workflows SET time_zone = 'Mars/Olympus'")
            f.download()

            f.runUntil(start.plus(Duration.ofHours(25)))
            f.count("background_tasks WHERE kind = 'EMAIL_SERIES_START' AND status = 'FAILED'") shouldBe 1
            f.runUntil(Instant.parse("2026-12-05T12:00:00Z"))

            val failure = f.summaries
                .single()
                .second
                .single()
            failure.copy(reason = "") shouldBe FailedEmailSeriesDeliveries("Kniha", null, null, "", 1)
            verify(exactly = 1) { f.events.logError(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        }

        "refund during the start of the series waits and then cancels it" {
            val f = Fixture()
            f.addPaidOrder()
            // The request names an item that is not paid any more, the current paid one is used.
            val request = EmailSeriesStart(EmailWorkflowTrigger.DOWNLOAD, EmailWorkflowConsentBasis.PURCHASE, "u1", "p1", "refunded-item")

            f.refundDuring { f.trigger.start(request) shouldBe true }

            f.count("email_workflow_runs WHERE acquisition_id = 'i1' AND cancelled_at IS NOT NULL") shouldBe 1
            f.count("background_tasks WHERE status = 'PENDING'") shouldBe 0
            f.trigger.start(request) shouldBe false
        }

        "refund during the start of the series after payment waits and then cancels it" {
            val f = Fixture()
            db.dsl.execute("UPDATE email_workflows SET trigger_event = 'ACQUISITION'")
            f.addPaidOrder()

            f.refundDuring { f.trigger.startForAcquisition("u1", "p1", "i1") shouldBe true }

            f.count("email_workflow_runs WHERE acquisition_id = 'i1' AND cancelled_at IS NOT NULL") shouldBe 1
            f.count("background_tasks WHERE status = 'PENDING'") shouldBe 0
            f.trigger.startForAcquisition("u1", "p1", "i1") shouldBe false
        }

        "raw errors of deliveries given up by the previous version are removed" {
            val f = Fixture()
            f.download()
            f.processor.processDue()
            db.dsl.execute(
                "UPDATE email_workflow_deliveries SET cancelled_at = now(), " +
                    "last_error = 'Delivery failed after 10 attempts: [400] rejected: jana@example.com' WHERE step_id = 's1'"
            )
            db.dsl.execute("UPDATE email_workflow_deliveries SET cancelled_at = now(), last_error = 'Order refunded' WHERE step_id = 's2'")

            f.old.removeRawErrors() shouldBe 1
            f.old.removeRawErrors() shouldBe 0

            db.dsl.fetch("SELECT last_error FROM email_workflow_deliveries ORDER BY step_id").map { it[0] } shouldBe
                listOf("Delivery failed after 10 attempts", "Order refunded")
        }

        "failure just after midnight in Prague belongs to the new day" {
            val f = Fixture()
            val scheduler = EmailSeriesFailureSummaryScheduler(f.tasks)

            scheduler.schedule(Instant.parse("2026-12-01T22:59:59Z"))
            scheduler.schedule(Instant.parse("2026-12-01T23:00:00Z"))

            db.dsl.fetch("SELECT task_key FROM background_tasks ORDER BY task_key").map { it[0] } shouldBe listOf("2026-12-01", "2026-12-02")
        }

        "late e-mail with a fixed time waits for the next morning and does not use an attempt" {
            val f = Fixture()
            f.download()
            f.processor.processDue()
            f.clock.now = Instant.parse("2026-12-03T22:00:00Z")

            f.processor.processDue()

            f.sent.size shouldBe 1
            f.task("s2").attempts shouldBe 0
            f.task("s2").nextAttemptAt shouldBe Instant.parse("2026-12-04T08:00:00Z")
            f.runUntil(Instant.parse("2026-12-04T08:00:00Z"))
            f.sent.size shouldBe 2
        }

        "refund cancels waiting and failed e-mails" {
            val f = Fixture()
            f.failing = mailDown
            f.download()
            f.runUntil(start.plus(Duration.ofHours(25)))
            f.task("s1").status shouldBe BackgroundTaskStatus.FAILED
            f.failing = null

            f.runService.cancelForUserAndProduct("u1", "p1", "Order refunded") shouldBe 1

            listOf("s1", "s2").map { f.task(it).status }.distinct() shouldBe listOf(BackgroundTaskStatus.CANCELLED)
            f.runUntil(Instant.parse("2026-12-10T12:00:00Z"))
            f.sent.shouldBeEmpty()
            f.summaries.shouldBeEmpty()
        }

        "deliveries planned by the previous version are moved once and sent once" {
            val f = Fixture()
            f.failing = mailDown
            f.download()
            f.processor.processDue()
            f.failing = null
            // The previous version was sending the first e-mail (lease of 10 minutes), the second one waits.
            f.makeOld("s1", start.plus(Duration.ofMinutes(10)))
            f.makeOld("s2", Instant.parse("2026-12-03T08:00:00Z"))

            f.old.moveToBackgroundTasks(f.clock.now, 1) shouldBe 1
            f.old.moveToBackgroundTasks(f.clock.now, 500) shouldBe 1
            f.old.moveToBackgroundTasks(f.clock.now, 500) shouldBe 0
            // The previous version failed after the move and planned the next attempt, the waiting task stays.
            db.dsl.execute("UPDATE email_workflow_deliveries SET next_attempt_at = now(), last_error = 'jana@example.com' WHERE step_id = 's1'")
            f.old.moveToBackgroundTasks(f.clock.now, 500) shouldBe 1
            f.count("email_workflow_deliveries WHERE last_error IS NOT NULL OR next_attempt_at IS NOT NULL") shouldBe 0
            f.task("s1").nextAttemptAt shouldBe start.plus(Duration.ofMinutes(10))

            f.processor.processDue()
            f.sent.shouldBeEmpty()
            f.task("s2").nextAttemptAt shouldBe Instant.parse("2026-12-03T08:00:00Z")
            // The previous version finished the first e-mail.
            f.deliveries.markSent(f.deliveryId("s1"), f.clock.now)
            f.runUntil(Instant.parse("2026-12-04T08:00:00Z"))
            f.sent.toList() shouldBe listOf("Second jana@example.com")
            f.task("s1").status shouldBe BackgroundTaskStatus.DONE
        }

        "rollback script gives waiting e-mails back to the previous version and the next deploy moves them again" {
            val f = Fixture()
            f.download()
            f.processor.processDue()

            repeat(2) { db.runScript("docs/database/rollback/email_series_deliveries_back.sql") }

            f.count("email_workflow_deliveries WHERE next_attempt_at IS NOT NULL AND sent_at IS NULL") shouldBe 1
            f.count("background_tasks WHERE kind = 'EMAIL_SERIES_DELIVERY' AND status = 'PENDING'") shouldBe 0
            f.old.moveToBackgroundTasks(f.clock.now, 500) shouldBe 1
            f.task("s2").nextAttemptAt shouldBe Instant.parse("2026-12-03T08:00:00Z")
        }
    })
