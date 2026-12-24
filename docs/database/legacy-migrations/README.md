# Manual migrations from the time before Flyway

Archive only. Their result is in the Flyway migrations: scripts up to commit `bc16e1f` (2026-10-23) in `V1__baseline.sql`, newer ones
(`add_email_templates.sql`, `add_email_workflows.sql`, `add_contact_form_domain_blacklist.sql`) in `V2__email_series.sql`.
Do not run them on databases managed by Flyway and do not add new files here.
Exceptions are two optional scripts: `article_editing_agent_config.sql` (default prompt) and `czech_fts_setup.sql` (Czech dictionary).

New schema changes: [../migrations.md](../migrations.md).
