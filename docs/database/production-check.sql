-- Read-only check before the first deploy with Flyway. See docs/database/migrations.md
-- heroku pg:psql -a <app-name> -f docs/database/production-check.sql
-- Every row must have ok = t.
SELECT 'PostgreSQL is 13 or newer' AS check, current_setting('server_version_num')::int >= 130000 AS ok
UNION ALL
SELECT 'Flyway has not run yet', to_regclass('public.flyway_schema_history') IS NULL
UNION ALL
SELECT 'table ' || t || ' exists', to_regclass('public.' || t) IS NOT NULL
FROM unnest(ARRAY['email_templates', 'email_workflows', 'email_workflow_steps', 'email_workflow_runs', 'email_workflow_deliveries',
    'refund_requests', 'product_course', 'courses', 'course_modules', 'system_event_log', 'faq_entries', 'search_index', 'consents',
    'user_activity_log']) AS t
UNION ALL
SELECT 'column ' || c || ' exists', EXISTS (
    SELECT 1 FROM information_schema.columns WHERE table_schema = 'public' AND table_name || '.' || column_name = c)
FROM unnest(ARRAY['articles.draft', 'articles.course_id', 'articles.module_id', 'products.simple_shop_product_id', 'orders.paid_time',
    'media.id']) AS c
UNION ALL
SELECT 'unique index on email_templates.template_key exists', EXISTS (
    SELECT 1 FROM pg_indexes WHERE schemaname = 'public'
    AND indexdef LIKE 'CREATE UNIQUE INDEX % ON public.email_templates % (template_key)');
