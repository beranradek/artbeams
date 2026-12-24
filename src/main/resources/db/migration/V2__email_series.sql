-- E-mail templates, e-mail workflows and e-mail series of products, search index.
-- Brings production from the time before Flyway to the current schema. Databases where more of the former manual scripts
-- (docs/database/legacy-migrations) were already run must pass too, so every statement is repeatable.
-- The previous application version keeps working with the migrated schema: new columns have defaults.

-- 1. Search index. create_tables.sql of that time had only the table with a text column, the rest was in a manual script.
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS unaccent;

CREATE OR REPLACE FUNCTION search_index_update_vector() RETURNS trigger AS $$
BEGIN
    NEW.search_vector := to_tsvector('simple',
        COALESCE(NEW.title, '') || ' ' ||
        COALESCE(NEW.description, '') || ' ' ||
        COALESCE(NEW.keywords, '')
    );
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_trigger WHERE tgname = 'search_index_vector_trigger' AND tgrelid = 'search_index'::regclass
    ) THEN
        CREATE TRIGGER search_index_vector_trigger
            BEFORE INSERT OR UPDATE ON search_index
            FOR EACH ROW EXECUTE FUNCTION search_index_update_vector();
    END IF;
    IF (SELECT atttypid FROM pg_attribute WHERE attrelid = 'search_index'::regclass AND attname = 'search_vector') = 'text'::regtype THEN
        ALTER TABLE search_index ALTER COLUMN search_vector TYPE tsvector USING NULL;
        -- The trigger computes the value.
        UPDATE search_index SET title = title;
    END IF;
    IF (SELECT atttypid FROM pg_attribute WHERE attrelid = 'search_index'::regclass AND attname = 'metadata') = 'jsonb'::regtype THEN
        ALTER TABLE search_index ALTER COLUMN metadata TYPE TEXT;
    END IF;
    IF to_regclass('idx_search_trigram_title') IS NULL THEN
        -- The extension can be installed in a schema outside of search_path (Heroku uses heroku_ext).
        EXECUTE format('CREATE INDEX idx_search_trigram_title ON search_index USING GIN(title %I.gin_trgm_ops)',
            (SELECT nspname FROM pg_extension JOIN pg_namespace n ON n.oid = extnamespace WHERE extname = 'pg_trgm'));
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_search_fts ON search_index USING GIN(search_vector);

-- 2. Older changes which were never applied on production.
-- Assignment of courses to products: the member section reads it for each user who owns a product.
CREATE TABLE IF NOT EXISTS product_course (
    product_id VARCHAR(40) NOT NULL,
    course_id VARCHAR(40) NOT NULL,
    PRIMARY KEY (product_id, course_id)
);
CREATE INDEX IF NOT EXISTS idx_product_course_product_id ON product_course (product_id);
CREATE INDEX IF NOT EXISTS idx_product_course_course_id ON product_course (course_id);

-- Entries of asynchronous processing with retries (package common.queue).
CREATE TABLE IF NOT EXISTS queue (
    id VARCHAR(60) NOT NULL PRIMARY KEY,
    entered_time timestamp NOT NULL,
    entered_origin VARCHAR(60) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    next_action_time timestamp,
    processed_time timestamp,
    processed_origin VARCHAR(60),
    last_attempt_time timestamp,
    last_attempt_origin VARCHAR(60),
    last_result TEXT,
    expiration_time timestamp
);
CREATE INDEX IF NOT EXISTS idx_queue_next_action_time ON queue (next_action_time);
CREATE INDEX IF NOT EXISTS idx_queue_expiration ON queue (expiration_time);

-- Indexes of older tables. They should exist, but nobody could verify it when this migration was written.
CREATE INDEX IF NOT EXISTS idx_users_email ON users (email);
CREATE INDEX IF NOT EXISTS idx_users_created_by ON users (created_by);
CREATE INDEX IF NOT EXISTS idx_user_role_user_id ON user_role (user_id);
CREATE INDEX IF NOT EXISTS idx_user_role_role_id ON user_role (role_id);
CREATE INDEX IF NOT EXISTS idx_categories_slug ON categories (slug);
CREATE INDEX IF NOT EXISTS idx_articles_slug ON articles (slug);
CREATE INDEX IF NOT EXISTS idx_articles_created_by ON articles (created_by);
CREATE INDEX IF NOT EXISTS idx_articles_show_on_blog ON articles (show_on_blog);
CREATE INDEX IF NOT EXISTS idx_articles_draft ON articles (draft);
CREATE INDEX IF NOT EXISTS idx_articles_created ON articles (created DESC);
CREATE INDEX IF NOT EXISTS idx_article_category_article_id ON article_category (article_id);
CREATE INDEX IF NOT EXISTS idx_article_category_category_id ON article_category (category_id);
CREATE INDEX IF NOT EXISTS idx_media_filename ON media (filename);
CREATE INDEX IF NOT EXISTS idx_products_slug ON products (slug);
CREATE INDEX IF NOT EXISTS idx_course_modules_course_id ON course_modules (course_id);
CREATE INDEX IF NOT EXISTS idx_orders_paid_time ON orders (paid_time);
CREATE INDEX IF NOT EXISTS idx_orders_payment_method ON orders (payment_method);
CREATE INDEX IF NOT EXISTS idx_orders_created_by ON orders (created_by);
CREATE INDEX IF NOT EXISTS idx_orders_state ON orders (state);
CREATE INDEX IF NOT EXISTS idx_orders_created ON orders (created DESC);
CREATE INDEX IF NOT EXISTS idx_refund_requests_status_requested ON refund_requests (status, requested_at DESC);
CREATE INDEX IF NOT EXISTS idx_refund_requests_user_requested ON refund_requests (user_id, requested_at DESC);
CREATE INDEX IF NOT EXISTS idx_order_items_order_id ON order_items (order_id);
CREATE INDEX IF NOT EXISTS idx_order_items_product_id ON order_items (product_id);
CREATE INDEX IF NOT EXISTS idx_comments_entity_id ON comments (entity_id);
CREATE INDEX IF NOT EXISTS idx_comments_state ON comments (state);
CREATE INDEX IF NOT EXISTS idx_comments_created ON comments (created DESC);
CREATE INDEX IF NOT EXISTS idx_comments_created_by ON comments (created_by);
CREATE INDEX IF NOT EXISTS idx_comments_email ON comments (email);
CREATE INDEX IF NOT EXISTS idx_auth_code_user_id ON auth_code (user_id);
CREATE INDEX IF NOT EXISTS idx_user_product_user_id ON user_product (user_id);
CREATE INDEX IF NOT EXISTS idx_user_product_product_id ON user_product (product_id);
CREATE INDEX IF NOT EXISTS idx_user_product_composite ON user_product (user_id, product_id);
CREATE INDEX IF NOT EXISTS idx_news_subscription_email ON news_subscription (email);
CREATE INDEX IF NOT EXISTS idx_consents_login ON consents (login);
CREATE INDEX IF NOT EXISTS idx_consents_validity ON consents (valid_from, valid_to);
CREATE INDEX IF NOT EXISTS idx_consents_login_type_validity ON consents (login, consent_type, valid_from, valid_to);
CREATE INDEX IF NOT EXISTS idx_user_activity_log_user_id ON user_activity_log (user_id);
CREATE INDEX IF NOT EXISTS idx_user_activity_log_action_time ON user_activity_log (action_time);
CREATE INDEX IF NOT EXISTS idx_user_activity_log_action_type ON user_activity_log (action_type);
CREATE INDEX IF NOT EXISTS idx_user_activity_log_entity ON user_activity_log (entity_type, entity_id);
CREATE INDEX IF NOT EXISTS idx_user_activity_log_user_time ON user_activity_log (user_id, action_time DESC);
CREATE INDEX IF NOT EXISTS idx_search_entity ON search_index(entity_type, entity_id);
CREATE INDEX IF NOT EXISTS idx_search_slug ON search_index(slug);
CREATE INDEX IF NOT EXISTS idx_search_validity ON search_index(valid_from, valid_to);
CREATE INDEX IF NOT EXISTS idx_search_modified ON search_index(modified DESC);
CREATE INDEX IF NOT EXISTS idx_faq_entries_entity_sort ON faq_entries(entity_type, entity_id, sort_order);
CREATE INDEX IF NOT EXISTS idx_faq_entries_entity ON faq_entries(entity_type, entity_id);
CREATE INDEX IF NOT EXISTS idx_system_event_log_time ON system_event_log (event_time DESC);
CREATE INDEX IF NOT EXISTS idx_system_event_log_type_time ON system_event_log (event_type, event_time DESC);
CREATE INDEX IF NOT EXISTS idx_system_event_log_severity_time ON system_event_log (severity, event_time DESC);
CREATE INDEX IF NOT EXISTS idx_system_event_log_entity ON system_event_log (entity_type, entity_id, event_time DESC);
CREATE INDEX IF NOT EXISTS idx_system_event_log_user_time ON system_event_log (user_id, event_time DESC);

-- 3. Domains whose e-mail addresses must not result in a contact-form message.
INSERT INTO config (entry_key, entry_value) SELECT 'contact.blacklistedEmailDomains', 'ultraleadgeneration.com'
WHERE NOT EXISTS (SELECT 1 FROM config WHERE entry_key = 'contact.blacklistedEmailDomains');

-- 4. Editable transactional e-mail templates.
CREATE TABLE IF NOT EXISTS email_templates (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    created timestamp NOT NULL,
    created_by VARCHAR(40) NOT NULL,
    modified timestamp NOT NULL,
    modified_by VARCHAR(40) NOT NULL,
    template_key VARCHAR(80) NOT NULL,
    subject VARCHAR(500) NOT NULL,
    body_html TEXT NOT NULL,
    system_template boolean NOT NULL DEFAULT FALSE
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_email_templates_key ON email_templates (template_key);

INSERT INTO email_templates (id, created, created_by, modified, modified_by, template_key, subject, body_html, system_template) VALUES
('email-password-recovery', now(), 'SYSTEM', now(), 'SYSTEM', 'password-recovery', 'Obnova hesla', '<p>Dobrý den,</p><p>pro obnovu hesla na webu {{webName}} klikněte na tento odkaz:</p><p><a href="{{tokenUrl}}">Obnovit heslo</a></p><p>{{senderName}}</p>', true),
('email-password-setup', now(), 'SYSTEM', now(), 'SYSTEM', 'password-setup', 'Nastavení hesla', '<p>Dobrý den,</p><p>pro nastavení hesla na webu {{webName}} klikněte na tento odkaz:</p><p><a href="{{tokenUrl}}">Nastavit heslo</a></p><p>{{senderName}}</p>', true),
('email-member-section-access', now(), 'SYSTEM', now(), 'SYSTEM', 'member-section-access', 'Potvrzení platby a přístup do členské sekce', '<p>Děkujeme za platbu.</p><p>Do členské sekce se přihlásíte zde: <a href="{{memberLoginUrl}}">Přihlásit se</a>.</p><p>Pokud heslo neznáte, nastavte jej zde: <a href="{{forgottenPasswordUrl}}">Nastavit heslo</a>.</p><p>{{senderName}}</p>', true)
ON CONFLICT (template_key) DO NOTHING;

-- 5. Product e-mail workflows.
CREATE TABLE IF NOT EXISTS email_workflows (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    created timestamp NOT NULL,
    created_by VARCHAR(40) NOT NULL,
    modified timestamp NOT NULL,
    modified_by VARCHAR(40) NOT NULL,
    product_id VARCHAR(40) NOT NULL,
    name VARCHAR(160) NOT NULL,
    active boolean NOT NULL DEFAULT TRUE
);
CREATE INDEX IF NOT EXISTS idx_email_workflows_product_active ON email_workflows (product_id, active);

CREATE TABLE IF NOT EXISTS email_workflow_steps (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    workflow_id VARCHAR(40) NOT NULL REFERENCES email_workflows (id) ON DELETE CASCADE,
    email_template_id VARCHAR(40) NOT NULL REFERENCES email_templates (id),
    step_order integer NOT NULL,
    delay_minutes integer NOT NULL CHECK (delay_minutes >= 0),
    UNIQUE (workflow_id, step_order)
);

CREATE TABLE IF NOT EXISTS email_workflow_runs (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    workflow_id VARCHAR(40) NOT NULL REFERENCES email_workflows (id),
    user_id VARCHAR(40) NOT NULL,
    product_id VARCHAR(40) NOT NULL,
    acquisition_id VARCHAR(40) NOT NULL,
    started_at timestamp NOT NULL,
    completed_at timestamp DEFAULT NULL,
    cancelled_at timestamp DEFAULT NULL,
    UNIQUE (workflow_id, acquisition_id)
);
CREATE INDEX IF NOT EXISTS idx_email_workflow_runs_user_product ON email_workflow_runs (user_id, product_id);

CREATE TABLE IF NOT EXISTS email_workflow_deliveries (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    run_id VARCHAR(40) NOT NULL REFERENCES email_workflow_runs (id) ON DELETE CASCADE,
    step_id VARCHAR(40) REFERENCES email_workflow_steps (id) ON DELETE SET NULL,
    template_id VARCHAR(40) NOT NULL REFERENCES email_templates (id),
    scheduled_at timestamp NOT NULL,
    sent_at timestamp DEFAULT NULL,
    cancelled_at timestamp DEFAULT NULL,
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamp DEFAULT NULL,
    last_error VARCHAR(1000) DEFAULT NULL,
    UNIQUE (run_id, step_id)
);
CREATE INDEX IF NOT EXISTS idx_email_workflow_deliveries_due ON email_workflow_deliveries (next_attempt_at) WHERE sent_at IS NULL;

-- 6. E-mail series: triggers, fixed send times, unsubscribe links, template of the refund e-mail.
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
