# Database migrations

The database schema is changed only by [Flyway](https://documentation.red-gate.com/flyway) migrations. They run automatically
on deploy. Do not run SQL by hand on production.

| What | Where |
| --- | --- |
| Migrations | `src/main/resources/db/migration/V<number>__<description>.sql` |
| Authoritative full schema (state after all migrations) | `src/main/resources/sql/create_tables.sql` |
| Test that both are the same | `DatabaseMigrationTest` (needs Docker) |
| Applied migrations | table `flyway_schema_history` in each database |
| Archive of manual scripts from the time before Flyway | `docs/database/legacy-migrations` |

`create_tables.sql` is for reading and for jOOQ code generation (`./gradlew jooqCodegen` parses the file, no database is needed).
It never creates a real database. The test migrates an empty PostgreSQL, loads `create_tables.sql` to another one and compares
`pg_dump` of both, so a forgotten change in either place fails the build.

## Add a migration

1. Create `src/main/resources/db/migration/V<next number>__<short_description>.sql`, e.g. `V12__order_invoice_number.sql`.
   Two underscores after the number. When another branch merged the same number first, take the next one.
2. Make the same change in `create_tables.sql`. Add new columns to the end of the table, as `ALTER TABLE` does.
   Put PostgreSQL features that jOOQ cannot parse between `-- [jooq ignore start]` and `-- [jooq ignore stop]`.
3. Run `./gradlew jooqCodegen` and commit the generated classes.
4. Run `./gradlew test --tests '*DatabaseMigrationTest'`.

## Rules

- Never edit, rename or delete a migration that is merged to `master`. Flyway compares checksums and stops the deploy.
  Fix a mistake with a new migration.
- Changes must be backward compatible. The old application version runs during the migration, and it stays when the release fails:
  - a new column is nullable or has a DEFAULT,
  - remove or rename in two deploys: first the application stops using the column, the next deploy drops it.
- No `BEGIN`/`COMMIT` in the file. Flyway runs each migration in its own transaction, a failed one leaves no changes.
- Use `IF NOT EXISTS` / `ON CONFLICT DO NOTHING` where it is cheap.
- Keep migrations short. A migration that waits more than 15 seconds for a table lock fails, so that the web is not blocked.
- No secrets and no personal data in migrations, the repository is public.

## What happens on deploy (Heroku)

1. GitHub Actions workflow `deploy-heroku.yml` builds the application, runs the tests and pushes the commit to Heroku.
2. Heroku builds the application and starts the release phase (`release:` in `Procfile`) in a separate dyno:
   `java -jar <application>.jar --migrate-db` applies new migrations and ends (`DatabaseMigrationApplication`).
3. Success: Heroku starts the new version. Failure: the new version is not started, the old one keeps running.
4. `scripts/heroku-deploy.sh` checks the state of the release, so a failed migration makes the workflow red.
5. The script then polls the public health check for up to 5 minutes (see [README](../../README.md#health-check)). The workflow is red
   when the website does not answer 200 with the deployed commit. The new version stays released in that case: read
   `heroku logs -a <app-name>` and fix the problem, or go back with `heroku rollback -a <app-name>`.

Connection: the same `JDBC_DATABASE_*` variables as the application (Heroku sets them from the Heroku Postgres add-on, including
`sslmode=require`). Migrations use at most 2 connections, because the old version still holds its pool (10) and the plan limit is low.

The same Flyway configuration also runs at each application start. After the release phase it has nothing to do.
Heroku runs the release phase also after a change of a config variable and after a rollback. This is safe, applied migrations are
skipped and an older application version ignores newer migrations. A rollback does not revert the database.

## A migration failed

The database has no changes from the failed migration (migrations before it stay applied) and the old version keeps running.

1. Read the error in the log of the GitHub Actions job (or `heroku releases:output -a <app-name>`).
2. Error in the SQL: fix the failed file (it is not applied anywhere yet, so it is the only allowed edit of a merged migration),
   test it and deploy a new commit. Developers who already applied it locally recreate the local database.
3. Temporary problem (lock timeout, database not available): run the workflow again for the same commit. It repeats only the release
   phase, also when a config variable was changed in the meantime.

"Checksum mismatch" means that somebody edited an applied migration. Restore the original file, do not use `flyway repair`.

## First deploy with Flyway

Production was created before Flyway. The first run finds tables but no `flyway_schema_history`, marks the database with
version 1 (`V1__baseline.sql` does not run there) and applies version 2 and newer.

Version 1 is the schema of commit `bc16e1f` (2026-10-23) without the tables `product_course` and `queue`, which production does not
have. `V2__email_series.sql` adds everything newer or missing (these two tables, e-mail templates, workflows and series, search index
parts, indexes, contact form blacklist) and skips what is already there. You do not have to run any of the manual scripts.
`V6__drop_queue.sql` drops the unused table `queue` again, `V8__drop_post_payment_tasks.sql` drops the table from V5.
`V4__roles_not_null_and_media_type_length.sql` removes the last known difference of production: nullable columns in `roles`.

**Before the deploy** run the read-only check. It prints the state of production:

`heroku pg:psql -a <app-name> -f docs/database/production-check.sql`

- `PROBLEM`: do not deploy. A migration or the application would fail, a migration has to fix the difference first.
- `WARNING`: deploy is possible, but add a migration that fixes the difference (e.g. a missing unique index).
- `OK` and `info`: deploy is possible. The `info` rows are harmless differences and things that the first deploy will create.

It compares tables, columns (type, length, NOT NULL, default), primary keys, indexes, foreign keys, triggers, extensions and rights.

**Paid products are not for sale after the first deploy**, until "Available for sale" is switched on at each product in
`/admin/products`. Free products stay available.

**After the deploy** check the texts in `/admin/email-templates`. E-mails for password setup, password recovery and access to the member
section now use these templates with default texts. The former subjects from config (`mailer.password.*`, `mailer.member.section.*`)
are not taken over.

Optional detailed comparison with the expected schema, on a throwaway local PostgreSQL in Docker:

```bash
docker run -d --rm --name schema-check -e POSTGRES_PASSWORD=check postgres:17 && sleep 5
docker exec -i schema-check psql -qU postgres < src/main/resources/db/migration/V1__baseline.sql
docker exec -i schema-check psql -AtU postgres < docs/database/schema-list.sql > /tmp/expected.txt
psql "$(heroku config:get DATABASE_URL -a <app-name>)" -At -f docs/database/schema-list.sql > /tmp/production.txt
diff /tmp/expected.txt /tmp/production.txt; docker stop schema-check
```

Extra objects on production (`>`) are harmless. A missing table or column (`<`) must be added by a migration, except the search
index parts, which V2 adds.

## Notes for deploys of single migrations

### V6 - drop of the table `queue`

No application version has ever used the table, so it is dropped in one deploy.

**Before the deploy** check that it is empty. The result must be 0:

`heroku pg:psql -a <app-name> -c 'SELECT count(*) FROM queue'`

When it is not 0, do not deploy and find out who wrote the rows. The migration checks it too: it fails on a table with rows, and the
old version keeps running.

### V7 - table `background_tasks`

V7 only creates the table. The versions deployed with V7 moved the rows of `post_payment_tasks` by themselves. V8 drops the old table.

### V8 - drop of the table `post_payment_tasks`

**Before the deploy** check that the table is empty. The result must be 0:

`heroku pg:psql -a <app-name> -c 'SELECT count(*) FROM post_payment_tasks'`

`docs/database/production-check.sql` checks it too. When it is not 0, do not deploy: the running version moves the rows each minute, a
step in progress at most after 10 minutes. The migration fails on a table with rows, and the old version keeps running.

**During the deploy** the old version runs for a short time after the drop. Its job that moves the rows logs an error
`relation "post_payment_tasks" does not exist` each minute until it is stopped. Nothing is lost.

**Rollback of the application** to the version before V8 (release v385) needs no change of the database. The same error is in the log each
minute, steps after payment and e-mail series work. A rollback to a version before V7 is not possible any more, because it needs the
dropped table.

### E-mail series in `background_tasks` (no migration)

The version that sends e-mail series by the shared queue needs V7, but has no migration of its own. It moves planned e-mails by itself:
each minute it adds a task for every delivery with `next_attempt_at` and clears this column. The old version sends only deliveries with
this column, so no e-mail is sent twice.

**After the deploy** check that nothing waits in the old way. The result must be 0 after about 5 minutes:

`heroku pg:psql -a <app-name> -c 'SELECT count(*) FROM email_workflow_deliveries WHERE next_attempt_at IS NOT NULL AND sent_at IS NULL AND cancelled_at IS NULL'`

**Rollback of the application** to a version before it. The old version does not know the tasks, so planned e-mails would not be sent:

1. `heroku rollback -a <app-name>` and wait until the old version runs (`heroku releases -a <app-name>`, `heroku ps -a <app-name>`).
   Do not run the script sooner, the new version would move the e-mails to the queue again.
2. `heroku pg:psql -a <app-name> -f docs/database/rollback/email_series_deliveries_back.sql`

Never go back to a version before V7, see V8.

Requests to start a series that were not processed before the rollback wait for the next deploy of the new version.

## Local development

Create an empty database, then:

1. `./gradlew bootRun --args='--migrate-db --spring.profiles.active=local'` creates the schema and ends.
2. Load `insert_config.sql`, `insert_localisation.sql` and `insert_antispam_quiz.sql` from `src/main/resources/sql` with `psql`
   and fill in your own values.
3. Start the application as usual. It applies new migrations at each start.

An existing local database is handled as production: baseline, then newer migrations. It must have at least the schema of
`V1__baseline.sql`, newer manual scripts from `docs/database/legacy-migrations` may be applied or not.
Do not set a production database as the local datasource, the application would migrate it.
