-- Run it only after a rollback to an application version that sends e-mail series by the column next_attempt_at (before PR
-- "E-mail series use the shared queue"). It plans the waiting e-mails for that version. See docs/database/migrations.md
-- heroku pg:psql -a <app-name> -f docs/database/rollback/email_series_deliveries_back.sql
-- It can be run repeatedly.
WITH moved AS (
    DELETE FROM background_tasks WHERE kind = 'EMAIL_SERIES_DELIVERY' AND status = 'PENDING'
    RETURNING task_key, next_attempt_at, claimed_until
)
UPDATE email_workflow_deliveries d
-- An e-mail that was being sent during the rollback waits until the lease ends.
SET next_attempt_at = greatest(m.next_attempt_at, m.claimed_until), attempts = 0
FROM moved m
WHERE d.id = m.task_key AND d.sent_at IS NULL AND d.cancelled_at IS NULL;
