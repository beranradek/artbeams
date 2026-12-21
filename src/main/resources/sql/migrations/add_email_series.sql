-- Execute after add_email_workflows.sql, before deploying the e-mail series feature:
-- psql -U artbeams_user -d artbeams -f src/main/resources/sql/migrations/add_email_series.sql
-- New columns have defaults, so the previous application version keeps working with the migrated schema.
ALTER TABLE email_workflows ADD COLUMN trigger_event VARCHAR(20) NOT NULL DEFAULT 'ACQUISITION' CHECK (trigger_event IN ('ACQUISITION', 'DOWNLOAD'));
ALTER TABLE email_workflows ADD COLUMN time_zone VARCHAR(64) NOT NULL DEFAULT 'Europe/Prague';
ALTER TABLE email_workflow_steps ADD COLUMN delay_days integer NOT NULL DEFAULT 0 CHECK (delay_days BETWEEN 0 AND 3650);
ALTER TABLE email_workflow_steps ADD COLUMN send_time time DEFAULT NULL;
ALTER TABLE email_workflow_runs ADD COLUMN cancel_reason VARCHAR(200) DEFAULT NULL;
ALTER TABLE email_workflow_runs ADD COLUMN unsubscribe_token VARCHAR(64);
ALTER TABLE email_workflow_runs ADD COLUMN consent_basis VARCHAR(16) NOT NULL DEFAULT 'NEWS' CHECK (consent_basis IN ('NEWS', 'PURCHASE'));
-- gen_random_uuid() uses a cryptographically strong random generator (PostgreSQL 13+).
UPDATE email_workflow_runs SET unsubscribe_token = replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '') WHERE unsubscribe_token IS NULL;
ALTER TABLE email_workflow_runs ALTER COLUMN unsubscribe_token SET NOT NULL;
CREATE UNIQUE INDEX idx_email_workflow_runs_unsubscribe_token ON email_workflow_runs (unsubscribe_token);
ALTER TABLE email_workflow_deliveries ADD COLUMN send_time time DEFAULT NULL;
ALTER TABLE email_workflow_deliveries ADD COLUMN time_zone VARCHAR(64) DEFAULT NULL;

INSERT INTO email_templates (id, created, created_by, modified, modified_by, template_key, subject, body_html, system_template) VALUES
('email-order-refunded', now(), 'SYSTEM', now(), 'SYSTEM', 'order-refunded', 'Vrácení peněz za objednávku {{orderNumber}}', '<p>Dobrý den,</p><p>potvrzujeme vrácení peněz za objednávku {{orderNumber}} na webu {{webName}}. Přístup k produktům z této objednávky byl ukončen a další e-maily k nim už nedostanete.</p><p>{{senderName}}</p>', true)
ON CONFLICT (template_key) DO NOTHING;
