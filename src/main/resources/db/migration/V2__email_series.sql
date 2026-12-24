-- E-mail series of products: triggers, fixed send times, unsubscribe links, template of the refund e-mail.
-- All columns have defaults, so the previous application version keeps working with the migrated schema.
-- IF NOT EXISTS: databases where the former add_email_series.sql was run by hand (local development) must pass too.
ALTER TABLE email_workflows ADD COLUMN IF NOT EXISTS trigger_event VARCHAR(20) NOT NULL DEFAULT 'ACQUISITION'
    CHECK (trigger_event IN ('ACQUISITION', 'DOWNLOAD'));
ALTER TABLE email_workflows ADD COLUMN IF NOT EXISTS time_zone VARCHAR(64) NOT NULL DEFAULT 'Europe/Prague';

ALTER TABLE email_workflow_steps ADD COLUMN IF NOT EXISTS delay_days integer NOT NULL DEFAULT 0
    CHECK (delay_days BETWEEN 0 AND 3650);
ALTER TABLE email_workflow_steps ADD COLUMN IF NOT EXISTS send_time time DEFAULT NULL;

ALTER TABLE email_workflow_runs ADD COLUMN IF NOT EXISTS cancel_reason VARCHAR(200) DEFAULT NULL;
-- Each existing row gets its own random token. gen_random_uuid() uses a cryptographically strong generator (PostgreSQL 13+).
ALTER TABLE email_workflow_runs ADD COLUMN IF NOT EXISTS unsubscribe_token VARCHAR(64) NOT NULL
    DEFAULT replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '');
-- Reason: the former manual script created the column without the default, the previous application version could not insert.
ALTER TABLE email_workflow_runs ALTER COLUMN unsubscribe_token
    SET DEFAULT replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '');
ALTER TABLE email_workflow_runs ADD COLUMN IF NOT EXISTS consent_basis VARCHAR(16) NOT NULL DEFAULT 'NEWS'
    CHECK (consent_basis IN ('NEWS', 'PURCHASE'));
CREATE UNIQUE INDEX IF NOT EXISTS idx_email_workflow_runs_unsubscribe_token ON email_workflow_runs (unsubscribe_token);

ALTER TABLE email_workflow_deliveries ADD COLUMN IF NOT EXISTS send_time time DEFAULT NULL;
ALTER TABLE email_workflow_deliveries ADD COLUMN IF NOT EXISTS time_zone VARCHAR(64) DEFAULT NULL;

INSERT INTO email_templates (id, created, created_by, modified, modified_by, template_key, subject, body_html, system_template) VALUES
('email-order-refunded', now(), 'SYSTEM', now(), 'SYSTEM', 'order-refunded', 'Vrácení peněz za objednávku {{orderNumber}}', '<p>Dobrý den,</p><p>potvrzujeme vrácení peněz za objednávku {{orderNumber}} na webu {{webName}}. Přístup k produktům z této objednávky byl ukončen a další e-maily k nim už nedostanete.</p><p>{{senderName}}</p>', true)
ON CONFLICT (template_key) DO NOTHING;
