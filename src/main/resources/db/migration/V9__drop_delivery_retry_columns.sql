-- When and how many times to send an e-mail of a series is in background_tasks, the previous application version moved all planned e-mails
-- there. An e-mail that still waits in the old way stops the deploy instead of being lost, the previous application version keeps running.
LOCK TABLE email_workflow_deliveries IN ACCESS EXCLUSIVE MODE;
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM email_workflow_deliveries WHERE next_attempt_at IS NOT NULL AND sent_at IS NULL AND cancelled_at IS NULL
    ) THEN
        RAISE EXCEPTION 'Table email_workflow_deliveries has e-mails planned by next_attempt_at, see docs/database/migrations.md';
    END IF;
END $$;
-- The index idx_email_workflow_deliveries_due is dropped together with its column.
ALTER TABLE email_workflow_deliveries DROP COLUMN next_attempt_at, DROP COLUMN attempts;
-- Older versions stored raw errors, which can contain the address of the customer. The removed job cleaned them too.
UPDATE email_workflow_deliveries SET last_error = split_part(last_error, ':', 1)
WHERE last_error LIKE 'Delivery failed after % attempts: %';
