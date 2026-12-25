-- Outbox of steps that follow a confirmed payment (access e-mail, mailing group, e-mail workflows), retried in the background.
-- Orders paid before this migration have no tasks. The previous application version does not use the table; the cascade
-- lets it delete orders as before.
CREATE TABLE IF NOT EXISTS post_payment_tasks (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    order_id VARCHAR(40) NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    task_type VARCHAR(20) NOT NULL,
    subject_id VARCHAR(40) NOT NULL,
    status VARCHAR(16) NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    created timestamp NOT NULL,
    next_attempt_at timestamp DEFAULT NULL,
    claimed_until timestamp DEFAULT NULL,
    finished_at timestamp DEFAULT NULL,
    last_error VARCHAR(500) DEFAULT NULL,
    UNIQUE (task_type, subject_id)
);
CREATE INDEX IF NOT EXISTS idx_post_payment_tasks_order_id ON post_payment_tasks (order_id);
CREATE INDEX IF NOT EXISTS idx_post_payment_tasks_due ON post_payment_tasks (next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX IF NOT EXISTS idx_post_payment_tasks_failed ON post_payment_tasks (order_id) WHERE status = 'FAILED';
