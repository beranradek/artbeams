# Manual migrations from the time before Flyway

Archive only. All these scripts are already applied on production and their result is in
`src/main/resources/db/migration/V1__baseline.sql`. Do not run them on databases managed by Flyway and do not add new files here.
Exceptions are two optional scripts: `article_editing_agent_config.sql` (default prompt) and `czech_fts_setup.sql` (Czech dictionary).

New schema changes: [../migrations.md](../migrations.md).
