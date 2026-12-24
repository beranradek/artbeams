# Manual migrations from the time before Flyway

Archive only. Their result is in the Flyway migrations: `add_product_course.sql`, `add_email_templates.sql`,
`add_email_workflows.sql` and `add_contact_form_domain_blacklist.sql` in `V2__email_series.sql`, the others in `V1__baseline.sql`.
Do not run them on databases managed by Flyway and do not add new files here.
Exceptions are two optional scripts: `article_editing_agent_config.sql` (default prompt) and `czech_fts_setup.sql` (Czech dictionary).

New schema changes: [../migrations.md](../migrations.md).
