-- The previous application version moved all rows to background_tasks, see V7.
-- An unexpected row stops the deploy instead of being lost, the previous application version keeps running.
LOCK TABLE post_payment_tasks IN ACCESS EXCLUSIVE MODE;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM post_payment_tasks) THEN
        RAISE EXCEPTION 'Table post_payment_tasks is not empty, see docs/database/migrations.md';
    END IF;
END $$;
DROP TABLE post_payment_tasks;
