-- Authoritative full schema of the database: the state after all Flyway migrations in src/main/resources/db/migration.
-- It is the source of jOOQ code generation and documentation. Databases are created and changed ONLY by the migrations.
-- Each schema change = new migration + the same change here. DatabaseMigrationTest fails when the two differ.
-- PostgreSQL features which jOOQ cannot parse are between the "[jooq ignore start]" and "[jooq ignore stop]" comments.
-- See docs/database/migrations.md

-- [jooq ignore start]
-- Trigram matching for autocomplete and removing of diacritics in search.
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS unaccent;
-- [jooq ignore stop]

CREATE TABLE roles (
	id VARCHAR(40) NOT NULL PRIMARY KEY,
	created timestamp NOT NULL,
    created_by VARCHAR(40) NOT NULL,
    modified timestamp NOT NULL,
    modified_by VARCHAR(40) NOT NULL,
	name VARCHAR(32) DEFAULT NULL
);

CREATE TABLE users (
	id VARCHAR(40) NOT NULL PRIMARY KEY,
	created timestamp NOT NULL,
	created_by VARCHAR(40) DEFAULT NULL,
	modified timestamp NOT NULL,
	modified_by VARCHAR(40) DEFAULT NULL,
	login VARCHAR(32) NOT NULL,
	password VARCHAR(500) NOT NULL,
	first_name VARCHAR(64) DEFAULT NULL,
	last_name VARCHAR(64) DEFAULT NULL,
	email VARCHAR(64) DEFAULT NULL
);

CREATE UNIQUE INDEX idx_users_login ON users (login);
CREATE INDEX idx_users_email ON users (email);
CREATE INDEX idx_users_created_by ON users (created_by);

CREATE TABLE user_role (
	user_id VARCHAR(40) NOT NULL,
	role_id VARCHAR(40) NOT NULL
);

ALTER TABLE user_role ADD CONSTRAINT FK_role_id FOREIGN KEY (role_id) REFERENCES roles(id);
ALTER TABLE user_role ADD CONSTRAINT FK_user_id FOREIGN KEY (user_id) REFERENCES users(id);
CREATE INDEX idx_user_role_user_id ON user_role (user_id);
CREATE INDEX idx_user_role_role_id ON user_role (role_id);

CREATE TABLE categories (
	id VARCHAR(40) NOT NULL PRIMARY KEY,
	valid_from timestamp DEFAULT NULL,
	valid_to timestamp DEFAULT NULL,
	created timestamp DEFAULT NULL,
	created_by VARCHAR(40) DEFAULT NULL,
	modified timestamp DEFAULT NULL,
	modified_by VARCHAR(40) DEFAULT NULL,
	slug VARCHAR(128) DEFAULT NULL,
	title VARCHAR(128) DEFAULT NULL,
	description VARCHAR(1000) DEFAULT NULL
);

CREATE INDEX idx_categories_slug ON categories (slug);

CREATE TABLE articles (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    external_id VARCHAR(64) DEFAULT NULL,
    valid_from timestamp DEFAULT NULL,
    valid_to timestamp DEFAULT NULL,
    created timestamp DEFAULT NULL,
    created_by VARCHAR(40) DEFAULT NULL,
    modified timestamp DEFAULT NULL,
    modified_by VARCHAR(40) DEFAULT NULL,
    slug VARCHAR(128) DEFAULT NULL,
    title VARCHAR(128) DEFAULT NULL,
    image VARCHAR(128) DEFAULT NULL,
    perex VARCHAR(4000) DEFAULT NULL,
    body TEXT,
    body_edited TEXT,
    editor VARCHAR(16) DEFAULT 'markdown',
    keywords VARCHAR(256) DEFAULT NULL,
    show_on_blog boolean DEFAULT TRUE,
    draft boolean NOT NULL DEFAULT FALSE,
    course_id VARCHAR(40) DEFAULT NULL,
    module_id VARCHAR(40) DEFAULT NULL,
    -- Last change of body_edited, NULL = not known. Unlike "modified" it does not change when only other attributes are saved.
    body_edited_time timestamp DEFAULT NULL,
    body_edited_by VARCHAR(40) DEFAULT NULL
);

CREATE INDEX idx_articles_slug ON articles (slug);
CREATE INDEX idx_articles_created_by ON articles (created_by);
CREATE INDEX idx_articles_show_on_blog ON articles (show_on_blog);
CREATE INDEX idx_articles_draft ON articles (draft);
CREATE INDEX idx_articles_created ON articles (created DESC);

-- History of article texts. Rows are only inserted. No foreign key, versions stay also when the article is deleted.
CREATE TABLE articles_archive (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    article_id VARCHAR(40) NOT NULL,
    body_edited TEXT NOT NULL,
    editor VARCHAR(16) DEFAULT NULL,
    valid_from timestamp DEFAULT NULL,
    valid_to timestamp NOT NULL,
    author_id VARCHAR(40) DEFAULT NULL,
    replaced_by VARCHAR(40) NOT NULL
);

CREATE INDEX idx_articles_archive_article ON articles_archive (article_id, valid_to DESC);

CREATE TABLE article_category (
	article_id VARCHAR(40) NOT NULL,
	category_id VARCHAR(40) NOT NULL
);

CREATE INDEX idx_article_category_article_id ON article_category (article_id);
CREATE INDEX idx_article_category_category_id ON article_category (category_id);

CREATE TABLE media (
    id VARCHAR(128) NOT NULL PRIMARY KEY,
    filename VARCHAR(128) NOT NULL,
    content_type VARCHAR(255) DEFAULT NULL,
    size integer DEFAULT NULL,
    data bytea,
    private_access boolean DEFAULT FALSE,
    width integer DEFAULT NULL,
    height integer DEFAULT NULL
);
CREATE INDEX idx_media_filename ON media (filename);

CREATE TABLE products (
	id VARCHAR(40) NOT NULL PRIMARY KEY,
	created timestamp DEFAULT NULL,
	created_by VARCHAR(40) DEFAULT NULL,
	modified timestamp DEFAULT NULL,
	modified_by VARCHAR(40) DEFAULT NULL,
	slug VARCHAR(128) DEFAULT NULL,
	title VARCHAR(128) DEFAULT NULL,
	subtitle VARCHAR(256) DEFAULT NULL,
	filename VARCHAR(128) DEFAULT NULL,
	listing_image VARCHAR(128) DEFAULT NULL,
	image VARCHAR(128) DEFAULT NULL,
	confirmation_mailing_group_id VARCHAR(128) DEFAULT NULL,
	mailing_group_id VARCHAR(128) DEFAULT NULL,
	price_regular DECIMAL(19, 4) NOT NULL,
	price_discounted DECIMAL(19, 4),
	simple_shop_product_id VARCHAR(64) DEFAULT NULL,
	available_for_sale boolean NOT NULL DEFAULT FALSE,
	return_period_days integer DEFAULT 30,
	waitlist_mailing_group_id VARCHAR(128) DEFAULT NULL
);

CREATE INDEX idx_products_slug ON products (slug);

-- Editable transactional e-mail definitions. System templates may be updated but must not be deleted.
CREATE TABLE email_templates (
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
CREATE UNIQUE INDEX idx_email_templates_key ON email_templates (template_key);

-- Product follow-up e-mail workflows. A workflow contains ordered steps that use only
-- administrator-created (non-system) e-mail templates. Runs and deliveries make
-- scheduling idempotent, background_tasks say when to send. Delivery itself has at-least-once semantics because Mailgun is external.
CREATE TABLE email_workflows (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    created timestamp NOT NULL,
    created_by VARCHAR(40) NOT NULL,
    modified timestamp NOT NULL,
    modified_by VARCHAR(40) NOT NULL,
    product_id VARCHAR(40) NOT NULL,
    name VARCHAR(160) NOT NULL,
    active boolean NOT NULL DEFAULT TRUE,
    -- ACQUISITION (order item acquired) or DOWNLOAD (product downloaded, "e-mail series").
    trigger_event VARCHAR(20) NOT NULL DEFAULT 'ACQUISITION' CHECK (trigger_event IN ('ACQUISITION', 'DOWNLOAD')),
    -- IANA time zone of fixed send times of steps.
    time_zone VARCHAR(64) NOT NULL DEFAULT 'Europe/Prague'
);
CREATE INDEX idx_email_workflows_product_active ON email_workflows (product_id, active);

CREATE TABLE email_workflow_steps (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    workflow_id VARCHAR(40) NOT NULL REFERENCES email_workflows (id) ON DELETE CASCADE,
    email_template_id VARCHAR(40) NOT NULL REFERENCES email_templates (id),
    step_order integer NOT NULL,
    delay_minutes integer NOT NULL CHECK (delay_minutes >= 0),
    delay_days integer NOT NULL DEFAULT 0 CHECK (delay_days BETWEEN 0 AND 3650),
    -- Local time of day in the workflow time zone; NULL means relative delay (days + minutes after the trigger).
    send_time time DEFAULT NULL,
    UNIQUE (workflow_id, step_order)
);

CREATE TABLE email_workflow_runs (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    workflow_id VARCHAR(40) NOT NULL REFERENCES email_workflows (id),
    user_id VARCHAR(40) NOT NULL,
    product_id VARCHAR(40) NOT NULL,
    -- Trigger key: order item ID for ACQUISITION; for DOWNLOAD the paid order item ID (a new purchase after a refund
    -- starts a new run) or the user ID for a free product (one run per user and workflow).
    acquisition_id VARCHAR(40) NOT NULL,
    started_at timestamp NOT NULL,
    completed_at timestamp DEFAULT NULL,
    cancelled_at timestamp DEFAULT NULL,
    cancel_reason VARCHAR(200) DEFAULT NULL,
    unsubscribe_token VARCHAR(64) NOT NULL
    -- [jooq ignore start]
    DEFAULT replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '')
    -- [jooq ignore stop]
    ,
    -- NEWS (NEWS consent required at send time) or PURCHASE (paid order, soft opt-in, unsubscribe link only).
    consent_basis VARCHAR(16) NOT NULL DEFAULT 'NEWS' CHECK (consent_basis IN ('NEWS', 'PURCHASE')),
    UNIQUE (workflow_id, acquisition_id)
);
CREATE UNIQUE INDEX idx_email_workflow_runs_unsubscribe_token ON email_workflow_runs (unsubscribe_token);
CREATE INDEX idx_email_workflow_runs_user_product ON email_workflow_runs (user_id, product_id);

CREATE TABLE email_workflow_deliveries (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    run_id VARCHAR(40) NOT NULL REFERENCES email_workflow_runs (id) ON DELETE CASCADE,
    step_id VARCHAR(40) REFERENCES email_workflow_steps (id) ON DELETE SET NULL,
    -- Keep the selected template even when an administrator later changes workflow steps.
    template_id VARCHAR(40) NOT NULL REFERENCES email_templates (id),
    scheduled_at timestamp NOT NULL,
    sent_at timestamp DEFAULT NULL,
    cancelled_at timestamp DEFAULT NULL,
    last_error VARCHAR(1000) DEFAULT NULL,
    -- Copied from the step and workflow: a fixed time delivery is sent only within its daily send window.
    send_time time DEFAULT NULL,
    time_zone VARCHAR(64) DEFAULT NULL,
    UNIQUE (run_id, step_id)
);

-- Courses and course_modules tables
-- These tables back the Courses/Modules feature.
CREATE TABLE courses (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  created timestamp DEFAULT NULL,
  created_by VARCHAR(40) DEFAULT NULL,
  modified timestamp DEFAULT NULL,
  modified_by VARCHAR(40) DEFAULT NULL,
  slug VARCHAR(128) DEFAULT NULL,
  title VARCHAR(128) DEFAULT NULL,
  subtitle VARCHAR(256) DEFAULT NULL,
  listing_image VARCHAR(128) DEFAULT NULL,
  image VARCHAR(128) DEFAULT NULL,
  perex VARCHAR(4000) DEFAULT NULL
);

CREATE TABLE product_course (
    product_id VARCHAR(40) NOT NULL,
    course_id VARCHAR(40) NOT NULL,
    PRIMARY KEY (product_id, course_id)
);

CREATE INDEX idx_product_course_product_id ON product_course (product_id);
CREATE INDEX idx_product_course_course_id ON product_course (course_id);

CREATE TABLE course_modules (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  course_id VARCHAR(40) NOT NULL,
  title VARCHAR(128) DEFAULT NULL,
  image VARCHAR(128) DEFAULT NULL,
  short_description VARCHAR(1000) DEFAULT NULL,
  perex TEXT DEFAULT NULL,
  sort_order integer NOT NULL DEFAULT 0
);

ALTER TABLE course_modules ADD CONSTRAINT fk_course_modules_course_id FOREIGN KEY (course_id) REFERENCES courses (id);
CREATE INDEX idx_course_modules_course_id ON course_modules (course_id);

CREATE TABLE user_access (
  id VARCHAR(40) NOT NULL PRIMARY KEY,
  access_time timestamp NOT NULL,
  access_date DATE NOT NULL,
  ip VARCHAR(60) NOT NULL,
  user_agent VARCHAR(200) NOT NULL,
  entity_type VARCHAR(20) NOT NULL,
  entity_id VARCHAR(40) NOT NULL
);
-- Index ensuring only unique accesses will be stored. This is important to count visits reasonably correctly.
CREATE UNIQUE INDEX idx_user_access_unique ON user_access (access_date, ip, user_agent, entity_type, entity_id);

-- Aggregated access counts per entities
CREATE TABLE entity_access_count (
	entity_type VARCHAR(20) NOT NULL,
	entity_id VARCHAR(40) NOT NULL,
	access_count integer DEFAULT NULL,
	PRIMARY KEY (entity_type, entity_id)
);

CREATE TABLE orders (
	id VARCHAR(40) NOT NULL PRIMARY KEY,
	created timestamp NOT NULL,
	created_by VARCHAR(40) NOT NULL,
	modified timestamp NOT NULL,
	modified_by VARCHAR(40) NOT NULL,
	order_number VARCHAR(20) NOT NULL,
	state VARCHAR(16) NOT NULL,
	paid_time timestamp DEFAULT NULL,
	payment_method VARCHAR(32) DEFAULT NULL,
	notes TEXT DEFAULT NULL
);
CREATE UNIQUE INDEX idx_orders_order_number ON orders (order_number);
CREATE INDEX idx_orders_paid_time ON orders (paid_time);
CREATE INDEX idx_orders_payment_method ON orders (payment_method);
CREATE INDEX idx_orders_created_by ON orders (created_by);
CREATE INDEX idx_orders_state ON orders (state);
CREATE INDEX idx_orders_created ON orders (created DESC);

-- Customer-initiated requests for a manual refund. A request is not a payment operation;
-- an administrator verifies the refund outside the application before marking it refunded.
CREATE TABLE refund_requests (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    created timestamp NOT NULL,
    created_by VARCHAR(40) NOT NULL,
    modified timestamp NOT NULL,
    modified_by VARCHAR(40) NOT NULL,
    order_id VARCHAR(40) NOT NULL,
    user_id VARCHAR(40) NOT NULL,
    reason VARCHAR(2000) DEFAULT NULL,
    status VARCHAR(16) NOT NULL,
    requested_at timestamp NOT NULL,
    resolved_at timestamp DEFAULT NULL
);
ALTER TABLE refund_requests ADD CONSTRAINT refund_request_order_fk FOREIGN KEY (order_id) REFERENCES orders (id);
ALTER TABLE refund_requests ADD CONSTRAINT refund_request_user_fk FOREIGN KEY (user_id) REFERENCES users (id);
CREATE INDEX idx_refund_requests_status_requested ON refund_requests (status, requested_at DESC);
CREATE INDEX idx_refund_requests_user_requested ON refund_requests (user_id, requested_at DESC);
CREATE UNIQUE INDEX idx_refund_requests_open_order ON refund_requests (order_id) WHERE status = 'REQUESTED';

CREATE TABLE order_items (
	id VARCHAR(40) NOT NULL PRIMARY KEY,
	created timestamp NOT NULL,
	created_by VARCHAR(40) NOT NULL,
	modified timestamp NOT NULL,
	modified_by VARCHAR(40) NOT NULL,
	order_id VARCHAR(40) NOT NULL,
	product_id VARCHAR(40) NOT NULL,
	quantity integer NOT NULL,
	price DECIMAL(19, 4) NOT NULL,
	downloaded timestamp DEFAULT NULL
);

ALTER TABLE order_items ADD CONSTRAINT ordered_product_fk FOREIGN KEY (product_id) REFERENCES products (id);
ALTER TABLE order_items ADD CONSTRAINT order_fk FOREIGN KEY (order_id) REFERENCES orders (id);
CREATE INDEX idx_order_items_order_id ON order_items (order_id);
CREATE INDEX idx_order_items_product_id ON order_items (product_id);

-- Shared queue of background tasks with retries. It says only when and how many times to try, business data stay in tables of features.
CREATE TABLE background_tasks (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    -- Name of BackgroundTaskKind, it selects the handler.
    kind VARCHAR(60) NOT NULL,
    -- Unique within the kind, typically ID of the processed entity.
    task_key VARCHAR(120) NOT NULL,
    -- Entity that the task belongs to, e.g. ORDER. Without a foreign key: the feature deletes tasks together with the entity.
    owner_type VARCHAR(20) DEFAULT NULL,
    owner_id VARCHAR(40) DEFAULT NULL,
    -- Due tasks with a higher number go first.
    priority integer NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    created timestamp NOT NULL,
    next_attempt_at timestamp DEFAULT NULL,
    -- Set only while an application instance works on the task. Another one may take it over after this time.
    claimed_until timestamp DEFAULT NULL,
    finished_at timestamp DEFAULT NULL,
    -- Without personal data.
    last_error VARCHAR(500) DEFAULT NULL,
    UNIQUE (kind, task_key)
);
CREATE INDEX idx_background_tasks_owner ON background_tasks (owner_type, owner_id);
CREATE INDEX idx_background_tasks_due ON background_tasks (priority DESC, next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX idx_background_tasks_failed ON background_tasks (finished_at) WHERE status = 'FAILED';

CREATE TABLE comments (
	id VARCHAR(40) NOT NULL PRIMARY KEY,
	parent_id VARCHAR(40) DEFAULT NULL,
	created timestamp NOT NULL,
	created_by VARCHAR(40) DEFAULT NULL,
	modified timestamp NOT NULL,
	modified_by VARCHAR(40) DEFAULT NULL,
	state VARCHAR(20) NOT NULL DEFAULT 'WAITING_FOR_APPROVAL',
	comment VARCHAR(20000) NOT NULL,
	username VARCHAR(64) NOT NULL,
	email VARCHAR(64) NOT NULL,
	entity_type VARCHAR(20) NOT NULL,
    entity_id VARCHAR(40) NOT NULL,
	ip VARCHAR(60) NOT NULL,
    user_agent VARCHAR(200) NOT NULL
);

ALTER TABLE comments ADD CONSTRAINT parent_id_fk FOREIGN KEY (parent_id) REFERENCES comments (id);
CREATE INDEX idx_comments_entity_id ON comments (entity_id);
CREATE INDEX idx_comments_state ON comments (state);
CREATE INDEX idx_comments_created ON comments (created DESC);
CREATE INDEX idx_comments_created_by ON comments (created_by);
CREATE INDEX idx_comments_email ON comments (email);

CREATE TABLE config (
	entry_key VARCHAR(120) NOT NULL PRIMARY KEY,
	entry_value VARCHAR(1024) NOT NULL
);

CREATE TABLE localisation (
	entry_key VARCHAR(120) NOT NULL PRIMARY KEY,
	entry_value VARCHAR(1000) NOT NULL
);

CREATE TABLE antispam_quiz (
    question VARCHAR(128) NOT NULL PRIMARY KEY,
    answer VARCHAR(64) NOT NULL
);

CREATE TABLE auth_code (
    code VARCHAR(255) NOT NULL,
    purpose VARCHAR(60) NOT NULL,
    user_id VARCHAR(254) NOT NULL,
    created timestamp NOT NULL,
    valid_to timestamp NOT NULL,
    used timestamp
);

ALTER TABLE auth_code ADD CONSTRAINT auth_code_pkey PRIMARY KEY (code, purpose, user_id);
CREATE INDEX idx_auth_code_user_id ON auth_code (user_id);

CREATE TABLE user_product (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
	user_id VARCHAR(40) NOT NULL,
	product_id VARCHAR(40) NOT NULL,
	created timestamp NOT NULL
);

ALTER TABLE user_product ADD CONSTRAINT user_fk FOREIGN KEY (user_id) REFERENCES users (id);
ALTER TABLE user_product ADD CONSTRAINT product_fk FOREIGN KEY (product_id) REFERENCES products (id);
CREATE INDEX idx_user_product_user_id ON user_product (user_id);
CREATE INDEX idx_user_product_product_id ON user_product (product_id);
CREATE INDEX idx_user_product_composite ON user_product (user_id, product_id);

CREATE TABLE sequences (
    sequence_name VARCHAR(20) NOT NULL PRIMARY KEY,
    next_value BIGINT NOT NULL
);

CREATE TABLE news_subscription (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    email VARCHAR(64) NOT NULL,
    created timestamp NOT NULL,
    confirmed timestamp
);

CREATE INDEX idx_news_subscription_email ON news_subscription (email);

CREATE TABLE consents (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    valid_from timestamp NOT NULL,
    valid_to timestamp NOT NULL,
    login VARCHAR(254) NOT NULL,
    consent_type VARCHAR(20) NOT NULL,
    origin_product_id VARCHAR(40)
);

CREATE INDEX idx_consents_login ON consents (login);
CREATE INDEX idx_consents_validity ON consents (valid_from, valid_to);
CREATE INDEX idx_consents_login_type_validity ON consents (login, consent_type, valid_from, valid_to);

-- User activity log for tracking user actions (logins, orders, downloads, etc.)
CREATE TABLE user_activity_log (
	id VARCHAR(40) NOT NULL PRIMARY KEY,
	user_id VARCHAR(40) NOT NULL,
	action_type VARCHAR(32) NOT NULL,
	action_time timestamp NOT NULL,
	entity_type VARCHAR(20) DEFAULT NULL,
	entity_id VARCHAR(128) DEFAULT NULL,
	ip_address VARCHAR(60) DEFAULT NULL,
	user_agent VARCHAR(200) DEFAULT NULL,
	details TEXT DEFAULT NULL,
	impersonator VARCHAR(20) DEFAULT NULL
);

ALTER TABLE user_activity_log ADD CONSTRAINT user_activity_log_user_fk FOREIGN KEY (user_id) REFERENCES users (id);
CREATE INDEX idx_user_activity_log_user_id ON user_activity_log (user_id);
CREATE INDEX idx_user_activity_log_action_time ON user_activity_log (action_time);
CREATE INDEX idx_user_activity_log_action_type ON user_activity_log (action_type);
CREATE INDEX idx_user_activity_log_entity ON user_activity_log (entity_type, entity_id);
CREATE INDEX idx_user_activity_log_user_time ON user_activity_log (user_id, action_time DESC);

-- Access of AI agents (MCP server, see docs/MCP.md). Tokens are stored only as SHA-256 hashes.

-- Client applications that registered themselves (OAuth 2.0 Dynamic Client Registration).
CREATE TABLE agent_clients (
	id VARCHAR(40) NOT NULL PRIMARY KEY,
	client_name VARCHAR(100) NOT NULL,
	redirect_uris TEXT NOT NULL,
	created timestamp NOT NULL
);

-- Access that a user gave to an agent, from the page with the consent to the end of the validity of the refresh token.
CREATE TABLE agent_authorizations (
	id VARCHAR(40) NOT NULL PRIMARY KEY,
	version INTEGER NOT NULL,
	user_id VARCHAR(40) NOT NULL,
	principal_name VARCHAR(255) NOT NULL,
	client_id VARCHAR(255) NOT NULL,
	client_name VARCHAR(100) NOT NULL,
	resource VARCHAR(255) NOT NULL,
	scopes VARCHAR(1000) NOT NULL,
	authorization_request TEXT NOT NULL,
	state_hash VARCHAR(64) DEFAULT NULL,
	code_hash VARCHAR(64) DEFAULT NULL,
	code_expires timestamp DEFAULT NULL,
	code_used BOOLEAN NOT NULL DEFAULT FALSE,
	access_token_hash VARCHAR(64) DEFAULT NULL,
	access_token_expires timestamp DEFAULT NULL,
	refresh_token_hash VARCHAR(64) DEFAULT NULL,
	refresh_token_expires timestamp DEFAULT NULL,
	previous_refresh_token_hash VARCHAR(64) DEFAULT NULL,
	created timestamp NOT NULL,
	modified timestamp NOT NULL,
	expires timestamp NOT NULL
);

ALTER TABLE agent_authorizations ADD CONSTRAINT agent_authorizations_user_fk FOREIGN KEY (user_id) REFERENCES users (id);
CREATE INDEX idx_agent_authorizations_user_id ON agent_authorizations (user_id);
CREATE INDEX idx_agent_authorizations_client_id ON agent_authorizations (client_id);
CREATE INDEX idx_agent_authorizations_expires ON agent_authorizations (expires);
CREATE UNIQUE INDEX idx_agent_authorizations_state ON agent_authorizations (state_hash);
CREATE UNIQUE INDEX idx_agent_authorizations_code ON agent_authorizations (code_hash);
CREATE UNIQUE INDEX idx_agent_authorizations_access ON agent_authorizations (access_token_hash);
CREATE UNIQUE INDEX idx_agent_authorizations_refresh ON agent_authorizations (refresh_token_hash);
CREATE INDEX idx_agent_authorizations_previous_refresh ON agent_authorizations (previous_refresh_token_hash);

-- Search index table for full-text search across articles, categories, and products
CREATE TABLE search_index (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    entity_type VARCHAR(20) NOT NULL,  -- 'ARTICLE', 'CATEGORY', 'PRODUCT'
    entity_id VARCHAR(40) NOT NULL,
    title VARCHAR(500) NOT NULL,
    description TEXT,
    keywords VARCHAR(1000),
    slug VARCHAR(128),
    search_vector
    -- Reason: jOOQ cannot parse the tsvector type. PostgreSQL reads "tsvector", jOOQ skips it and reads "TEXT".
    -- [jooq ignore start]
    tsvector /*
    -- [jooq ignore stop]
    TEXT
    -- */
    ,
    metadata TEXT,                       -- Flexible metadata as JSON string
    valid_from timestamp,
    valid_to timestamp,
    created timestamp NOT NULL,
    modified timestamp NOT NULL
);

-- Indexes for search performance
CREATE INDEX idx_search_entity ON search_index(entity_type, entity_id);
-- [jooq ignore start]
CREATE INDEX idx_search_fts ON search_index USING GIN(search_vector);
CREATE INDEX idx_search_trigram_title ON search_index USING GIN(title gin_trgm_ops);
-- [jooq ignore stop]
CREATE INDEX idx_search_slug ON search_index(slug);
CREATE INDEX idx_search_validity ON search_index(valid_from, valid_to);
CREATE INDEX idx_search_modified ON search_index(modified DESC);

-- [jooq ignore start]
-- Generates search_vector on insert/update.
CREATE FUNCTION search_index_update_vector() RETURNS trigger AS $$
BEGIN
    NEW.search_vector := to_tsvector('simple',
        COALESCE(NEW.title, '') || ' ' ||
        COALESCE(NEW.description, '') || ' ' ||
        COALESCE(NEW.keywords, '')
    );
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER search_index_vector_trigger
    BEFORE INSERT OR UPDATE ON search_index
    FOR EACH ROW EXECUTE FUNCTION search_index_update_vector();
-- [jooq ignore stop]

-- FAQ entries for articles, products and homepage (entity_type + entity_id).
CREATE TABLE faq_entries (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    created timestamp NOT NULL,
    created_by VARCHAR(40) NOT NULL,
    modified timestamp NOT NULL,
    modified_by VARCHAR(40) NOT NULL,
    entity_type VARCHAR(20) NOT NULL,
    entity_id VARCHAR(40) NOT NULL,
    question VARCHAR(500) NOT NULL,
    answer TEXT NOT NULL,
    sort_order integer NOT NULL DEFAULT 0
);

CREATE INDEX idx_faq_entries_entity_sort ON faq_entries(entity_type, entity_id, sort_order);
CREATE INDEX idx_faq_entries_entity ON faq_entries(entity_type, entity_id);

-- Texts of readers about a product, shown on its page.
CREATE TABLE testimonials (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    created timestamp NOT NULL,
    created_by VARCHAR(40) NOT NULL,
    modified timestamp NOT NULL,
    modified_by VARCHAR(40) NOT NULL,
    product_id VARCHAR(40) NOT NULL,
    author_name VARCHAR(128) NOT NULL,
    text TEXT NOT NULL,
    photo VARCHAR(255) DEFAULT NULL,
    published boolean NOT NULL DEFAULT TRUE,
    sort_order integer NOT NULL DEFAULT 0
);
CREATE INDEX idx_testimonials_product_sort ON testimonials (product_id, sort_order);

-- System event log for tracking important failures (and optionally warnings) across key flows.
CREATE TABLE system_event_log (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    event_time timestamp NOT NULL,
    severity VARCHAR(16) NOT NULL,
    event_type VARCHAR(80) NOT NULL,
    origin VARCHAR(60) DEFAULT NULL,
    message VARCHAR(2000) NOT NULL,
    details TEXT DEFAULT NULL,
    stack_trace TEXT DEFAULT NULL,
    entity_type VARCHAR(20) DEFAULT NULL,
    entity_id VARCHAR(40) DEFAULT NULL,
    user_id VARCHAR(40) DEFAULT NULL,
    ip_address VARCHAR(60) DEFAULT NULL,
    user_agent VARCHAR(200) DEFAULT NULL,
    correlation_id VARCHAR(64) DEFAULT NULL
);

CREATE INDEX idx_system_event_log_time ON system_event_log (event_time DESC);
CREATE INDEX idx_system_event_log_type_time ON system_event_log (event_type, event_time DESC);
CREATE INDEX idx_system_event_log_severity_time ON system_event_log (severity, event_time DESC);
CREATE INDEX idx_system_event_log_entity ON system_event_log (entity_type, entity_id, event_time DESC);
CREATE INDEX idx_system_event_log_user_time ON system_event_log (user_id, event_time DESC);
