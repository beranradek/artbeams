-- Shared queue of background tasks with retries, for all features (package common.tasks).
-- The new application version moves rows of post_payment_tasks here by itself, because the old version writes to that table
-- until it is stopped. See docs/database/migrations.md for the way back.
CREATE TABLE IF NOT EXISTS background_tasks (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    kind VARCHAR(60) NOT NULL,
    task_key VARCHAR(120) NOT NULL,
    owner_type VARCHAR(20) DEFAULT NULL,
    owner_id VARCHAR(40) DEFAULT NULL,
    priority integer NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    created timestamp NOT NULL,
    next_attempt_at timestamp DEFAULT NULL,
    claimed_until timestamp DEFAULT NULL,
    finished_at timestamp DEFAULT NULL,
    last_error VARCHAR(500) DEFAULT NULL,
    UNIQUE (kind, task_key)
);
CREATE INDEX IF NOT EXISTS idx_background_tasks_owner ON background_tasks (owner_type, owner_id);
CREATE INDEX IF NOT EXISTS idx_background_tasks_due ON background_tasks (priority DESC, next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX IF NOT EXISTS idx_background_tasks_failed ON background_tasks (finished_at) WHERE status = 'FAILED';
