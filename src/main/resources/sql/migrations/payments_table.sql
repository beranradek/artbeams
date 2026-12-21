-- Migration: payment gateway abstraction (Comgate, later Stripe)
-- Date: 2026-12-21
-- Spec: docs/payments/payment-gateway-spec.md

ALTER TABLE orders ADD COLUMN IF NOT EXISTS payment_provider VARCHAR(16) DEFAULT NULL;
ALTER TABLE orders ADD COLUMN IF NOT EXISTS payment_reference VARCHAR(64) DEFAULT NULL;

CREATE TABLE IF NOT EXISTS payments (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    created timestamp NOT NULL,
    created_by VARCHAR(40) NOT NULL,
    modified timestamp NOT NULL,
    modified_by VARCHAR(40) NOT NULL,
    order_id VARCHAR(40) NOT NULL,
    provider VARCHAR(16) NOT NULL,
    method VARCHAR(32) NOT NULL,
    provider_reference VARCHAR(64) DEFAULT NULL,
    status VARCHAR(16) NOT NULL,
    amount_minor BIGINT NOT NULL,
    currency VARCHAR(3) NOT NULL,
    test BOOLEAN NOT NULL,
    redirect_url TEXT DEFAULT NULL,
    provider_status VARCHAR(32) DEFAULT NULL,
    error_reason VARCHAR(64) DEFAULT NULL,
    status_checked_time timestamp DEFAULT NULL,
    CONSTRAINT payment_order_fk FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_payments_provider_reference ON payments (provider, provider_reference);
CREATE INDEX IF NOT EXISTS idx_payments_order_id ON payments (order_id, created DESC);
CREATE INDEX IF NOT EXISTS idx_payments_status ON payments (status);

-- Non-secret payment settings (credentials are only in env vars COMGATE_MERCHANT_ID, COMGATE_SECRET).
INSERT INTO config (entry_key, entry_value) VALUES ('payments.comgate.enabled', 'false') ON CONFLICT DO NOTHING;
INSERT INTO config (entry_key, entry_value) VALUES ('payments.comgate.test', 'true') ON CONFLICT DO NOTHING;
INSERT INTO config (entry_key, entry_value) VALUES ('payments.comgate.methods', 'ONLINE_CARD,ONLINE_BANK') ON CONFLICT DO NOTHING;
INSERT INTO config (entry_key, entry_value) VALUES ('payments.simpleshop.enabled', 'true') ON CONFLICT DO NOTHING;
INSERT INTO config (entry_key, entry_value) VALUES ('payments.trustedProxyHops', '1') ON CONFLICT DO NOTHING;
