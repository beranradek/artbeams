package org.xbery.artbeams.emailworkflows.service

import io.kotest.core.annotation.EnabledIf
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.common.persistence.MutableClock
import org.xbery.artbeams.common.persistence.TestDatabase
import org.xbery.artbeams.common.persistence.migration.DockerCondition
import org.xbery.artbeams.common.tasks.domain.BackgroundTaskLink
import org.xbery.artbeams.common.tasks.repository.BackgroundTaskRepository
import org.xbery.artbeams.common.tasks.service.BackgroundTaskAdminService
import org.xbery.artbeams.emailworkflows.repository.EmailWorkflowDeliveryRepository
import java.time.Instant

/** E-mail series in the administration of background tasks, against a throwaway PostgreSQL in Docker. */
@EnabledIf(DockerCondition::class)
class EmailSeriesTaskAdministrationTest :
    StringSpec({
        "tasks of a series have links and cancellation of a task cancels its delivery" {
            TestDatabase().use { db ->
                db.dsl.execute(
                    """
                    INSERT INTO users (id, created, created_by, modified, modified_by, login, password)
                    VALUES ('u1', now(), 'u1', now(), 'u1', 'jana@example.com', 'x');
                    INSERT INTO products (id, created, created_by, modified, modified_by, slug, title, price_regular)
                    VALUES ('p1', now(), 'u1', now(), 'u1', 'kniha', 'Kniha', 0);
                    INSERT INTO email_templates (id, created, created_by, modified, modified_by, template_key, subject, body_html)
                    VALUES ('t1', now(), 'u1', now(), 'u1', 'first', 'First', '<p>1</p>');
                    INSERT INTO email_workflows (id, created, created_by, modified, modified_by, product_id, name, trigger_event)
                    VALUES ('w1', now(), 'u1', now(), 'u1', 'p1', 'Tipy', 'DOWNLOAD');
                    INSERT INTO email_workflow_steps (id, workflow_id, email_template_id, step_order, delay_minutes)
                    VALUES ('s1', 'w1', 't1', 0, 0), ('s2', 'w1', 't1', 1, 5);
                    INSERT INTO email_workflow_runs (id, workflow_id, user_id, product_id, acquisition_id, started_at)
                    VALUES ('r1', 'w1', 'u1', 'p1', 'a1', now());
                    INSERT INTO email_workflow_deliveries (id, run_id, step_id, template_id, scheduled_at)
                    VALUES ('d1', 'r1', 's1', 't1', now()), ('d2', 'r1', 's2', 't1', now());
                    INSERT INTO background_tasks (id, kind, task_key, owner_type, owner_id, status, created, next_attempt_at)
                    VALUES ('k1', 'EMAIL_SERIES_DELIVERY', 'd1', 'EMAIL_SERIES_RUN', 'r1', 'PENDING', now(), now()),
                        ('k2', 'EMAIL_SERIES_DELIVERY', 'd2', 'EMAIL_SERIES_RUN', 'r1', 'PENDING', now(), now()),
                        ('k3', 'EMAIL_SERIES_DELIVERY', 'deleted', 'EMAIL_SERIES_RUN', 'r0', 'PENDING', now(), now()),
                        ('k4', 'EMAIL_SERIES_START', 'DOWNLOAD:NEWS:p1:x', 'USER', 'u1', 'PENDING', now(), now());
                    """.trimIndent()
                )
                val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
                val handlers = listOf(
                    EmailSeriesStartHandler(mockk(), mockk(), mockk()),
                    EmailSeriesDeliveryHandler(EmailWorkflowDeliveryRepository(db.dsl), mockk(), mockk(), mockk(), mockk(), mockk(), clock)
                )
                val admin = db.transactional(BackgroundTaskAdminService(BackgroundTaskRepository(db.dsl), handlers, mockk(), clock))
                val customer = BackgroundTaskLink("Customer", "/admin/users/u1/edit")
                val series = listOf(BackgroundTaskLink("Tipy: first", "/admin/email-workflows#workflow-w1"), customer)

                admin
                    .findTasks(Pagination(0, 50), null, null)
                    .resultPage.records
                    .associate { it.task.id to it.links } shouldBe mapOf(
                    "k1" to series,
                    "k2" to series,
                    "k3" to emptyList(),
                    "k4" to listOf(BackgroundTaskLink("Product", "/admin/products/p1/edit"), customer)
                )

                admin.cancel("k1", "admin-1") shouldBe true

                db.dsl
                    .fetch("SELECT id FROM email_workflow_deliveries WHERE cancelled_at IS NOT NULL AND last_error = 'Cancelled by administrator'")
                    .map { it[0] } shouldBe listOf("d1")
            }
        }
    })
