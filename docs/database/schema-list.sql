-- Read-only list of columns and indexes, for a diff of two databases. See docs/database/migrations.md
SELECT table_name || '.' || column_name || ' ' || data_type || ' ' || coalesce(character_maximum_length::text, '') || ' ' || is_nullable
FROM information_schema.columns WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'
UNION ALL
SELECT indexdef FROM pg_indexes WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'
ORDER BY 1;
