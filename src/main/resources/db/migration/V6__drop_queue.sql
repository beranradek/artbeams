-- The table was only a template for the removed package common.queue, no application version has ever used it.
-- An unexpected row stops the deploy instead of being lost, the previous application version keeps running.
LOCK TABLE queue IN ACCESS EXCLUSIVE MODE;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM queue) THEN
        RAISE EXCEPTION 'Table queue is not empty, see docs/database/migrations.md';
    END IF;
END $$;
DROP TABLE queue;
