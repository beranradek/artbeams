-- Read-only check of production before the first deploy with Flyway. See docs/database/migrations.md
-- heroku pg:psql -a <app-name> -f docs/database/production-check.sql
-- PROBLEM = do not deploy, OK = as expected, info = what the first deploy will do.
WITH expected_tables AS (
    SELECT unnest(ARRAY[
        'roles', 'users', 'user_role', 'categories', 'articles', 'article_category', 'media', 'products', 'courses',
        'product_course', 'course_modules', 'user_access', 'entity_access_count', 'orders', 'refund_requests', 'order_items',
        'comments', 'config', 'localisation', 'antispam_quiz', 'queue', 'auth_code', 'user_product', 'sequences',
        'news_subscription', 'consents', 'user_activity_log', 'search_index', 'faq_entries', 'system_event_log'
    ]) AS name
), expected_columns AS (
    -- Columns added by the newest manual scripts of the assumed schema.
    SELECT unnest(ARRAY['articles.body_edited', 'articles.draft', 'articles.course_id', 'articles.module_id', 'media.id',
        'products.simple_shop_product_id', 'products.slug', 'orders.paid_time', 'orders.payment_method', 'comments.state']) AS name
), new_tables AS (
    SELECT unnest(ARRAY['email_templates', 'email_workflows', 'email_workflow_steps', 'email_workflow_runs',
        'email_workflow_deliveries']) AS name
), checks (sort, item, result, note) AS (
    SELECT 1, 'PostgreSQL version', CASE WHEN current_setting('server_version_num')::int >= 130000 THEN 'OK' ELSE 'PROBLEM' END,
        current_setting('server_version') || ', needed is 13 or newer'
    UNION ALL
    SELECT 2, 'Flyway history', 'info', CASE WHEN to_regclass('public.flyway_schema_history') IS NULL
        THEN 'none, the first deploy marks the baseline' ELSE 'exists, Flyway has already run' END
    UNION ALL
    SELECT 3, 'tables of the assumed schema', CASE WHEN count(*) = 0 THEN 'OK' ELSE 'PROBLEM' END,
        coalesce('missing: ' || string_agg(name, ', '), 'all exist')
    FROM expected_tables WHERE to_regclass('public.' || name) IS NULL
    UNION ALL
    SELECT 4, 'columns of the assumed schema', CASE WHEN count(*) = 0 THEN 'OK' ELSE 'PROBLEM' END,
        coalesce('missing: ' || string_agg(name, ', '), 'all exist')
    FROM expected_columns WHERE NOT EXISTS (
        SELECT 1 FROM information_schema.columns c WHERE c.table_schema = 'public' AND c.table_name || '.' || c.column_name = name)
    UNION ALL
    SELECT 5, 'extension ' || name, CASE WHEN installed_version IS NULL THEN 'info' ELSE 'OK' END,
        CASE WHEN installed_version IS NULL THEN 'will be created' ELSE 'installed' END
    FROM pg_available_extensions WHERE name IN ('pg_trgm', 'unaccent')
    UNION ALL
    SELECT 6, 'column search_index.search_vector', CASE WHEN data_type = 'tsvector' THEN 'OK' ELSE 'info' END,
        data_type || CASE WHEN data_type = 'tsvector' THEN '' ELSE ', will be changed to tsvector' END
    FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name = 'search_index' AND column_name = 'search_vector'
    UNION ALL
    SELECT 7, 'table ' || name, 'info', CASE WHEN to_regclass('public.' || name) IS NULL
        THEN 'does not exist, will be created' ELSE 'exists, missing columns will be added' END
    FROM new_tables
    UNION ALL
    SELECT 8, 'config key products.available.slugs', 'info', coalesce(
        (SELECT 'filled in: ' || entry_value FROM config WHERE entry_key = 'products.available.slugs' AND entry_value <> ''),
        'not filled in, ' || (SELECT count(*) FROM products WHERE price_regular > 0)
            || ' paid products will not be for sale until switched on in /admin/products')
)
SELECT result, item, note FROM checks ORDER BY sort, item;
