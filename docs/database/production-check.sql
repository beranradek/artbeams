-- Read-only check of production before a deploy, mainly before the first one with Flyway. See docs/database/migrations.md
-- heroku pg:psql -a <app-name> -f docs/database/production-check.sql
-- PROBLEM = do not deploy, a migration or the application would fail. WARNING = deploy is possible, fix it later by a migration.
-- info = harmless difference, or what the first deploy will do. OK = as expected.
-- The lists of expected objects were generated from V1__baseline.sql.
WITH expected_columns AS (
    SELECT split_part(spec, '.', 1) AS tab, split_part(split_part(spec, ' ', 1), '.', 2) AS col,
        regexp_replace(substr(spec, strpos(spec, ' ') + 1), '( NOT NULL| DEFAULT)', '', 'g') AS type,
        spec LIKE '% NOT NULL%' AS required, spec LIKE '% DEFAULT' AS has_default
    FROM unnest(ARRAY[
        'antispam_quiz.question character varying(128) NOT NULL', 'antispam_quiz.answer character varying(64) NOT NULL',
        'article_category.article_id character varying(40) NOT NULL', 'article_category.category_id character varying(40) NOT NULL',
        'articles.id character varying(40) NOT NULL', 'articles.external_id character varying(64)',
        'articles.valid_from timestamp without time zone', 'articles.valid_to timestamp without time zone',
        'articles.created timestamp without time zone', 'articles.created_by character varying(40)',
        'articles.modified timestamp without time zone', 'articles.modified_by character varying(40)',
        'articles.slug character varying(128)', 'articles.title character varying(128)', 'articles.image character varying(128)',
        'articles.perex character varying(4000)', 'articles.body text', 'articles.body_edited text',
        'articles.editor character varying(16) DEFAULT', 'articles.keywords character varying(256)',
        'articles.show_on_blog boolean DEFAULT', 'articles.draft boolean NOT NULL DEFAULT', 'articles.course_id character varying(40)',
        'articles.module_id character varying(40)', 'auth_code.code character varying(255) NOT NULL',
        'auth_code.purpose character varying(60) NOT NULL', 'auth_code.user_id character varying(60) NOT NULL',
        'auth_code.created timestamp without time zone NOT NULL', 'auth_code.valid_to timestamp without time zone NOT NULL',
        'auth_code.used timestamp without time zone', 'categories.id character varying(40) NOT NULL',
        'categories.valid_from timestamp without time zone', 'categories.valid_to timestamp without time zone',
        'categories.created timestamp without time zone', 'categories.created_by character varying(40)',
        'categories.modified timestamp without time zone', 'categories.modified_by character varying(40)',
        'categories.slug character varying(128)', 'categories.title character varying(128)',
        'categories.description character varying(1000)', 'comments.id character varying(40) NOT NULL',
        'comments.parent_id character varying(40)', 'comments.created timestamp without time zone NOT NULL',
        'comments.created_by character varying(40)', 'comments.modified timestamp without time zone NOT NULL',
        'comments.modified_by character varying(40)', 'comments.state character varying(20) NOT NULL DEFAULT',
        'comments.comment character varying(20000) NOT NULL', 'comments.username character varying(64) NOT NULL',
        'comments.email character varying(64) NOT NULL', 'comments.entity_type character varying(20) NOT NULL',
        'comments.entity_id character varying(40) NOT NULL', 'comments.ip character varying(60) NOT NULL',
        'comments.user_agent character varying(200) NOT NULL', 'config.entry_key character varying(120) NOT NULL',
        'config.entry_value character varying(1024) NOT NULL', 'consents.id character varying(40) NOT NULL',
        'consents.valid_from timestamp without time zone NOT NULL', 'consents.valid_to timestamp without time zone NOT NULL',
        'consents.login character varying(64) NOT NULL', 'consents.consent_type character varying(20) NOT NULL',
        'consents.origin_product_id character varying(40)', 'course_modules.id character varying(40) NOT NULL',
        'course_modules.course_id character varying(40) NOT NULL', 'course_modules.title character varying(128)',
        'course_modules.image character varying(128)', 'course_modules.short_description character varying(1000)',
        'course_modules.perex text', 'course_modules.sort_order integer NOT NULL DEFAULT', 'courses.id character varying(40) NOT NULL',
        'courses.created timestamp without time zone', 'courses.created_by character varying(40)',
        'courses.modified timestamp without time zone', 'courses.modified_by character varying(40)',
        'courses.slug character varying(128)', 'courses.title character varying(128)', 'courses.subtitle character varying(256)',
        'courses.listing_image character varying(128)', 'courses.image character varying(128)', 'courses.perex character varying(4000)',
        'entity_access_count.entity_type character varying(20) NOT NULL',
        'entity_access_count.entity_id character varying(40) NOT NULL', 'entity_access_count.access_count integer',
        'faq_entries.id character varying(40) NOT NULL', 'faq_entries.created timestamp without time zone NOT NULL',
        'faq_entries.created_by character varying(40) NOT NULL', 'faq_entries.modified timestamp without time zone NOT NULL',
        'faq_entries.modified_by character varying(40) NOT NULL', 'faq_entries.entity_type character varying(20) NOT NULL',
        'faq_entries.entity_id character varying(40) NOT NULL', 'faq_entries.question character varying(500) NOT NULL',
        'faq_entries.answer text NOT NULL', 'faq_entries.sort_order integer NOT NULL DEFAULT',
        'localisation.entry_key character varying(120) NOT NULL', 'localisation.entry_value character varying(1000) NOT NULL',
        'media.id character varying(128) NOT NULL', 'media.filename character varying(128) NOT NULL',
        'media.content_type character varying(40)', 'media.size integer', 'media.data bytea', 'media.private_access boolean DEFAULT',
        'media.width integer', 'media.height integer', 'news_subscription.id character varying(40) NOT NULL',
        'news_subscription.email character varying(64) NOT NULL', 'news_subscription.created timestamp without time zone NOT NULL',
        'news_subscription.confirmed timestamp without time zone', 'order_items.id character varying(40) NOT NULL',
        'order_items.created timestamp without time zone NOT NULL', 'order_items.created_by character varying(40) NOT NULL',
        'order_items.modified timestamp without time zone NOT NULL', 'order_items.modified_by character varying(40) NOT NULL',
        'order_items.order_id character varying(40) NOT NULL', 'order_items.product_id character varying(40) NOT NULL',
        'order_items.quantity integer NOT NULL', 'order_items.price numeric(19,4) NOT NULL',
        'order_items.downloaded timestamp without time zone', 'orders.id character varying(40) NOT NULL',
        'orders.created timestamp without time zone NOT NULL', 'orders.created_by character varying(40) NOT NULL',
        'orders.modified timestamp without time zone NOT NULL', 'orders.modified_by character varying(40) NOT NULL',
        'orders.order_number character varying(20) NOT NULL', 'orders.state character varying(16) NOT NULL',
        'orders.paid_time timestamp without time zone', 'orders.payment_method character varying(32)', 'orders.notes text',
        'products.id character varying(40) NOT NULL', 'products.created timestamp without time zone',
        'products.created_by character varying(40)', 'products.modified timestamp without time zone',
        'products.modified_by character varying(40)', 'products.slug character varying(128)', 'products.title character varying(128)',
        'products.subtitle character varying(256)', 'products.filename character varying(128)',
        'products.listing_image character varying(128)', 'products.image character varying(128)',
        'products.confirmation_mailing_group_id character varying(128)', 'products.mailing_group_id character varying(128)',
        'products.price_regular numeric(19,4) NOT NULL', 'products.price_discounted numeric(19,4)',
        'products.simple_shop_product_id character varying(64)', 'refund_requests.id character varying(40) NOT NULL',
        'refund_requests.created timestamp without time zone NOT NULL', 'refund_requests.created_by character varying(40) NOT NULL',
        'refund_requests.modified timestamp without time zone NOT NULL', 'refund_requests.modified_by character varying(40) NOT NULL',
        'refund_requests.order_id character varying(40) NOT NULL', 'refund_requests.user_id character varying(40) NOT NULL',
        'refund_requests.reason character varying(2000)', 'refund_requests.status character varying(16) NOT NULL',
        'refund_requests.requested_at timestamp without time zone NOT NULL', 'refund_requests.resolved_at timestamp without time zone',
        'roles.id character varying(40) NOT NULL', 'roles.created timestamp without time zone NOT NULL',
        'roles.created_by character varying(40) NOT NULL', 'roles.modified timestamp without time zone NOT NULL',
        'roles.modified_by character varying(40) NOT NULL', 'roles.name character varying(32)',
        'search_index.id character varying(40) NOT NULL', 'search_index.entity_type character varying(20) NOT NULL',
        'search_index.entity_id character varying(40) NOT NULL', 'search_index.title character varying(500) NOT NULL',
        'search_index.description text', 'search_index.keywords character varying(1000)', 'search_index.slug character varying(128)',
        'search_index.search_vector tsvector', 'search_index.metadata text', 'search_index.valid_from timestamp without time zone',
        'search_index.valid_to timestamp without time zone', 'search_index.created timestamp without time zone NOT NULL',
        'search_index.modified timestamp without time zone NOT NULL', 'sequences.sequence_name character varying(20) NOT NULL',
        'sequences.next_value bigint NOT NULL', 'system_event_log.id character varying(40) NOT NULL',
        'system_event_log.event_time timestamp without time zone NOT NULL', 'system_event_log.severity character varying(16) NOT NULL',
        'system_event_log.event_type character varying(80) NOT NULL', 'system_event_log.origin character varying(60)',
        'system_event_log.message character varying(2000) NOT NULL', 'system_event_log.details text',
        'system_event_log.stack_trace text', 'system_event_log.entity_type character varying(20)',
        'system_event_log.entity_id character varying(40)', 'system_event_log.user_id character varying(40)',
        'system_event_log.ip_address character varying(60)', 'system_event_log.user_agent character varying(200)',
        'system_event_log.correlation_id character varying(64)', 'user_access.id character varying(40) NOT NULL',
        'user_access.access_time timestamp without time zone NOT NULL', 'user_access.access_date date NOT NULL',
        'user_access.ip character varying(60) NOT NULL', 'user_access.user_agent character varying(200) NOT NULL',
        'user_access.entity_type character varying(20) NOT NULL', 'user_access.entity_id character varying(40) NOT NULL',
        'user_activity_log.id character varying(40) NOT NULL', 'user_activity_log.user_id character varying(40) NOT NULL',
        'user_activity_log.action_type character varying(32) NOT NULL',
        'user_activity_log.action_time timestamp without time zone NOT NULL', 'user_activity_log.entity_type character varying(20)',
        'user_activity_log.entity_id character varying(40)', 'user_activity_log.ip_address character varying(60)',
        'user_activity_log.user_agent character varying(200)', 'user_activity_log.details text',
        'user_product.id character varying(40) NOT NULL', 'user_product.user_id character varying(40) NOT NULL',
        'user_product.product_id character varying(40) NOT NULL', 'user_product.created timestamp without time zone NOT NULL',
        'user_role.user_id character varying(40) NOT NULL', 'user_role.role_id character varying(40) NOT NULL',
        'users.id character varying(40) NOT NULL', 'users.created timestamp without time zone NOT NULL',
        'users.created_by character varying(40)', 'users.modified timestamp without time zone NOT NULL',
        'users.modified_by character varying(40)', 'users.login character varying(32) NOT NULL',
        'users.password character varying(500) NOT NULL', 'users.first_name character varying(64)',
        'users.last_name character varying(64)', 'users.email character varying(64)'
    ]) AS spec
), expected_indexes AS (
    SELECT split_part(spec, ' ', 1) AS tab, spec, kind FROM (
        SELECT unnest(ARRAY[
        'antispam_quiz btree (question)', 'articles btree (id)', 'auth_code btree (code, purpose, user_id)', 'categories btree (id)',
        'comments btree (id)', 'config btree (entry_key)', 'consents btree (id)', 'course_modules btree (id)', 'courses btree (id)',
        'entity_access_count btree (entity_type, entity_id)', 'faq_entries btree (id)', 'localisation btree (entry_key)',
        'media btree (id)', 'news_subscription btree (id)', 'order_items btree (id)', 'orders btree (id)',
        'orders btree (order_number)', 'products btree (id)', 'refund_requests btree (id)',
        'refund_requests btree (order_id) WHERE ((status)::text = ''REQUESTED''::text)', 'roles btree (id)', 'search_index btree (id)',
        'sequences btree (sequence_name)', 'system_event_log btree (id)',
        'user_access btree (access_date, ip, user_agent, entity_type, entity_id)', 'user_access btree (id)',
        'user_activity_log btree (id)', 'user_product btree (id)', 'users btree (id)', 'users btree (login)'
        ]) AS spec, 'unique' AS kind
        UNION ALL
        SELECT unnest(ARRAY[
        'article_category btree (article_id)', 'article_category btree (category_id)', 'articles btree (created DESC)',
        'articles btree (created_by)', 'articles btree (draft)', 'articles btree (show_on_blog)', 'articles btree (slug)',
        'auth_code btree (user_id)', 'categories btree (slug)', 'comments btree (created DESC)', 'comments btree (created_by)',
        'comments btree (email)', 'comments btree (entity_id)', 'comments btree (state)', 'consents btree (login)',
        'consents btree (login, consent_type, valid_from, valid_to)', 'consents btree (valid_from, valid_to)',
        'course_modules btree (course_id)', 'faq_entries btree (entity_type, entity_id)',
        'faq_entries btree (entity_type, entity_id, sort_order)', 'media btree (filename)', 'news_subscription btree (email)',
        'order_items btree (order_id)', 'order_items btree (product_id)', 'orders btree (created DESC)', 'orders btree (created_by)',
        'orders btree (paid_time)', 'orders btree (payment_method)', 'orders btree (state)', 'products btree (slug)',
        'refund_requests btree (status, requested_at DESC)', 'refund_requests btree (user_id, requested_at DESC)',
        'search_index btree (entity_type, entity_id)', 'search_index btree (modified DESC)', 'search_index btree (slug)',
        'search_index btree (valid_from, valid_to)', 'system_event_log btree (entity_type, entity_id, event_time DESC)',
        'system_event_log btree (event_time DESC)', 'system_event_log btree (event_type, event_time DESC)',
        'system_event_log btree (severity, event_time DESC)', 'system_event_log btree (user_id, event_time DESC)',
        'user_activity_log btree (action_time)', 'user_activity_log btree (action_type)',
        'user_activity_log btree (entity_type, entity_id)', 'user_activity_log btree (user_id)',
        'user_activity_log btree (user_id, action_time DESC)', 'user_product btree (product_id)', 'user_product btree (user_id)',
        'user_product btree (user_id, product_id)', 'user_role btree (role_id)', 'user_role btree (user_id)',
        'users btree (created_by)', 'users btree (email)'
        ]), 'plain'
    ) AS specs
), expected_foreign_keys AS (
    SELECT split_part(spec, ' ', 1) AS tab, spec FROM unnest(ARRAY[
        'comments FOREIGN KEY (parent_id) REFERENCES comments(id)', 'course_modules FOREIGN KEY (course_id) REFERENCES courses(id)',
        'order_items FOREIGN KEY (order_id) REFERENCES orders(id)', 'order_items FOREIGN KEY (product_id) REFERENCES products(id)',
        'refund_requests FOREIGN KEY (order_id) REFERENCES orders(id)', 'refund_requests FOREIGN KEY (user_id) REFERENCES users(id)',
        'user_activity_log FOREIGN KEY (user_id) REFERENCES users(id)', 'user_product FOREIGN KEY (product_id) REFERENCES products(id)',
        'user_product FOREIGN KEY (user_id) REFERENCES users(id)', 'user_role FOREIGN KEY (role_id) REFERENCES roles(id)',
        'user_role FOREIGN KEY (user_id) REFERENCES users(id)'
    ]) AS spec
), created_by_migration (tab) AS (
    VALUES ('product_course'), ('email_templates'), ('email_workflows'), ('email_workflow_steps'),
        ('email_workflow_runs'), ('email_workflow_deliveries'), ('articles_archive')
), actual_tables AS (
    SELECT oid, relname AS tab, relowner FROM pg_class WHERE relnamespace = 'public'::regnamespace AND relkind IN ('r', 'p')
), actual_columns AS (
    SELECT t.tab, a.attname AS col, format_type(a.atttypid, a.atttypmod) AS type, a.attnotnull AS required,
        coalesce(pg_get_expr(d.adbin, d.adrelid) NOT LIKE 'NULL::%', FALSE) OR a.attidentity <> '' AS has_default
    FROM actual_tables t JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum > 0 AND NOT a.attisdropped
    LEFT JOIN pg_attrdef d ON d.adrelid = t.oid AND d.adnum = a.attnum
), actual_indexes AS (
    SELECT t.tab || ' ' || substring(pg_get_indexdef(i.indexrelid) from ' USING (.*)$') AS spec, i.indisunique
    FROM actual_tables t JOIN pg_index i ON i.indrelid = t.oid WHERE i.indisvalid
), actual_foreign_keys AS (
    SELECT t.tab || ' ' || replace(pg_get_constraintdef(c.oid), 'REFERENCES public.', 'REFERENCES ') AS spec
    FROM actual_tables t JOIN pg_constraint c ON c.conrelid = t.oid AND c.contype = 'f'
), columns AS (
    SELECT e.tab || '.' || e.col AS name, e.type AS expected_type, a.type, e.required AS expected_required, a.required,
        e.has_default AS expected_default, a.has_default, a.col IS NULL AS missing,
        split_part(e.type, '(', 1) IS DISTINCT FROM split_part(a.type, '(', 1) AS other_type,
        substring(e.type from '\((\d+)')::int AS expected_length, substring(a.type from '\((\d+)')::int AS length,
        e.tab = 'search_index' AND e.col IN ('search_vector', 'metadata') AS changed_by_migration
    FROM expected_columns e JOIN actual_tables USING (tab) LEFT JOIN actual_columns a ON a.tab = e.tab AND a.col = e.col
), findings (sort, item, severity, finding) AS (
    SELECT 1, 'PostgreSQL is 13 or newer', 'PROBLEM', current_setting('server_version')
    WHERE current_setting('server_version_num')::int < 130000
    UNION ALL
    SELECT 2, 'rights to change the schema', 'PROBLEM', 'default schema is ' || coalesce(current_schema(), 'none')
    WHERE current_schema() IS DISTINCT FROM 'public'
    UNION ALL
    SELECT 2, 'rights to change the schema', 'PROBLEM', 'no right to create tables' WHERE NOT has_schema_privilege('public', 'CREATE')
    UNION ALL
    SELECT 2, 'rights to change the schema', 'PROBLEM', 'not the owner of ' || tab
    FROM actual_tables WHERE tab IN (SELECT tab FROM expected_columns) AND NOT pg_has_role(relowner, 'USAGE')
    UNION ALL
    SELECT 2, 'rights to change the schema', 'PROBLEM', 'not the owner of function ' || proname
    FROM pg_proc
    WHERE proname = 'search_index_update_vector' AND pronamespace = 'public'::regnamespace AND NOT pg_has_role(proowner, 'USAGE')
    UNION ALL
    SELECT 3, 'extensions', CASE WHEN a.name IS NULL THEN 'PROBLEM' ELSE 'info' END,
        n.name || CASE WHEN a.name IS NULL THEN ' is not available' ELSE ' will be created' END
    FROM (VALUES ('pg_trgm'), ('unaccent')) AS n (name)
    LEFT JOIN pg_available_extensions a USING (name) WHERE a.installed_version IS NULL
    UNION ALL
    SELECT DISTINCT 4, 'missing tables', 'PROBLEM', tab FROM expected_columns
    WHERE tab NOT IN (SELECT tab FROM actual_tables) AND tab NOT IN (SELECT tab FROM created_by_migration)
    UNION ALL
    SELECT 5, 'missing tables created by the migration', 'info', tab
    FROM created_by_migration WHERE tab NOT IN (SELECT tab FROM actual_tables)
    UNION ALL
    SELECT 6, 'missing columns', 'PROBLEM', name FROM columns WHERE missing
    UNION ALL
    SELECT 7, 'column types', CASE WHEN changed_by_migration THEN 'info' ELSE 'PROBLEM' END,
        name || ' is ' || type || ', expected ' || expected_type || CASE WHEN changed_by_migration THEN ', will be changed' ELSE '' END
    FROM columns WHERE NOT missing AND other_type
    UNION ALL
    SELECT 8, 'column lengths', CASE WHEN length < expected_length THEN 'WARNING' ELSE 'info' END,
        name || ' is ' || type || ', expected ' || expected_type
    FROM columns WHERE NOT missing AND NOT other_type AND type <> expected_type
    UNION ALL
    SELECT 9, 'NOT NULL', CASE WHEN required AND NOT has_default THEN 'WARNING' ELSE 'info' END,
        name || CASE WHEN required THEN ' is NOT NULL, expected nullable' ELSE ' is nullable, expected NOT NULL' END
    FROM columns WHERE NOT missing AND required <> expected_required
    UNION ALL
    SELECT 9, 'NOT NULL', 'WARNING', a.tab || '.' || a.col || ' is an unknown mandatory column without default, inserts fail'
    FROM actual_columns a WHERE a.required AND NOT a.has_default AND a.tab IN (SELECT tab FROM expected_columns)
        AND NOT EXISTS (SELECT 1 FROM expected_columns e WHERE e.tab = a.tab AND e.col = a.col)
    UNION ALL
    SELECT 10, 'defaults', 'info', name || CASE WHEN has_default THEN ' has a default' ELSE ' has no default' END
    FROM columns WHERE NOT missing AND has_default <> expected_default
    UNION ALL
    SELECT 11, 'primary keys and unique indexes', 'WARNING', 'missing ' || spec FROM expected_indexes
    WHERE kind = 'unique' AND tab IN (SELECT tab FROM actual_tables) AND spec NOT IN (SELECT spec FROM actual_indexes WHERE indisunique)
    UNION ALL
    SELECT 12, 'foreign keys', 'info', 'missing ' || spec FROM expected_foreign_keys
    WHERE tab IN (SELECT tab FROM actual_tables) AND spec NOT IN (SELECT spec FROM actual_foreign_keys)
    UNION ALL
    SELECT 13, 'other indexes', 'info', 'missing, will be created: ' || spec FROM expected_indexes
    WHERE kind = 'plain' AND tab IN (SELECT tab FROM actual_tables) AND spec NOT IN (SELECT spec FROM actual_indexes)
    UNION ALL
    SELECT 14, 'search trigger', 'info', 'missing, will be created'
    WHERE NOT EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'search_index_vector_trigger')
    UNION ALL
    SELECT 15, 'unknown triggers', 'info', t.tab || ': ' || tgname FROM actual_tables t JOIN pg_trigger ON tgrelid = t.oid
    WHERE NOT tgisinternal AND tgname <> 'search_index_vector_trigger'
    UNION ALL
    SELECT 16, 'number sequence of orders', 'WARNING', 'row orderNumber is missing in table sequences, orders cannot be created'
    WHERE NOT EXISTS (SELECT 1 FROM sequences WHERE sequence_name = 'orderNumber')
    UNION ALL
    SELECT 17, 'Flyway history', 'info', CASE WHEN to_regclass('public.flyway_schema_history') IS NULL
        THEN 'none, the first deploy marks the baseline' ELSE 'exists, Flyway has already run' END
    UNION ALL
    -- Reason: query_to_xml reads the table only when it exists, a usual subquery would fail without it.
    SELECT 18, 'data in tables and columns to be dropped', 'PROBLEM', 'post_payment_tasks is not empty, V8 would fail'
    WHERE CASE WHEN to_regclass('public.post_payment_tasks') IS NULL THEN FALSE
        ELSE query_to_xml('SELECT 1 FROM public.post_payment_tasks LIMIT 1', FALSE, TRUE, '')::text LIKE '%<row%' END
    UNION ALL
    SELECT 18, 'data in tables and columns to be dropped', 'PROBLEM',
        'email_workflow_deliveries has e-mails planned the old way, V9 would fail'
    WHERE CASE WHEN NOT EXISTS (SELECT 1 FROM actual_columns WHERE tab = 'email_workflow_deliveries' AND col = 'next_attempt_at')
        THEN FALSE
        ELSE query_to_xml('SELECT 1 FROM public.email_workflow_deliveries WHERE next_attempt_at IS NOT NULL AND sent_at IS NULL
            AND cancelled_at IS NULL LIMIT 1', FALSE, TRUE, '')::text LIKE '%<row%' END
), items (sort, item) AS (
    VALUES (1, 'PostgreSQL is 13 or newer'), (2, 'rights to change the schema'), (3, 'extensions'), (4, 'missing tables'),
        (6, 'missing columns'), (7, 'column types'), (8, 'column lengths'), (9, 'NOT NULL'), (10, 'defaults'),
        (11, 'primary keys and unique indexes'), (12, 'foreign keys'), (13, 'other indexes'), (14, 'search trigger'),
        (16, 'number sequence of orders'), (18, 'data in tables and columns to be dropped')
)
SELECT result, item, note FROM (
    SELECT sort, severity AS result, item, string_agg(finding, '; ' ORDER BY finding) AS note FROM findings GROUP BY sort, severity, item
    UNION ALL
    SELECT sort, 'OK', item, '' FROM items WHERE sort NOT IN (SELECT sort FROM findings)
) AS results
ORDER BY sort, item, result;
