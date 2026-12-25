-- Run it only after a rollback to an application version that does not know the table background_tasks (deployed before V7).
-- It moves the steps after payment back to post_payment_tasks, where that version processes them. See docs/database/migrations.md
-- heroku pg:psql -a <app-name> -f docs/database/rollback/V7_post_payment_tasks_back.sql
-- It can be run repeatedly.
WITH moved AS (
    DELETE FROM background_tasks WHERE kind LIKE 'POST\_PAYMENT\_%' RETURNING *
)
INSERT INTO post_payment_tasks (id, order_id, task_type, subject_id, status, attempts, created, next_attempt_at, claimed_until,
    finished_at, last_error)
SELECT m.id, m.owner_id, substr(m.kind, length('POST_PAYMENT_') + 1), m.task_key, m.status, m.attempts, m.created, m.next_attempt_at,
    m.claimed_until, m.finished_at, m.last_error
FROM moved m
JOIN orders o ON o.id = m.owner_id
-- A task that the running version added in the meantime is newer.
ON CONFLICT (task_type, subject_id) DO NOTHING;
