# ArtBeams

**Open source CMS** for blogs with admin interface. Simple, functional.

Built with Spring Boot framework, Kotlin language, JOOQ (and PostgreSQL) for persistence layer, 
Spring Security (also as the OAuth 2.1 server for AI agents), Spring MVC for handling requests, Apache FreeMarker and Bootstrap templates, Formio form definition, binding and validation library (https://github.com/beranradek/formio), 
Google APIs for integration with Google Docs, Browscap for browser detection,
HttpClient and Jackson for integration with JSON APIs, 
zxcvbn library for password strength estimation, 
mailgun-java for sending transactional Mailgun emails, 
Apache PDFBox for manipulation of PDF files, 
Scrimage image library for manipulation of images, 
jsoup for checks of HTML from AI agents, 
Kotest and MockK for unit tests, Flexmark for markdown editor, CKEditor WYSIWYG editor, 
Evernote API for Evernote integration, Google reCaptcha and more.

## Implemented features

* SEO and GEO optimized: supports SEO-friendly URLs, meta tags, sitemap generation and basic geo-targeting considerations.
* Public blog with articles, categories, comments, search, products to purchase, integration of social networks, terms and conditions, data privacy and cookies policy, contact form.
* Administration of article categories, articles, roles, users, comments, products and orders. Markdown editor (with formatting toolbar for headings, lists, tables, text boxes, images with alignment and captions) and WYSIWYG editor.
* Simple client zone for customers to view their purchased products.
* History of article texts: the previous text is archived before a change, administrators can compare it with the current text and
  restore it. See [docs/ARTICLE_TEXT_HISTORY.md](docs/ARTICLE_TEXT_HISTORY.md).
* Articles and pages of products made of blocks, written in Markdown with a preview. See [docs/BLOCKS.md](docs/BLOCKS.md).
* Google Doc integration - syncing article content with Google Doc content.
  Application is authorized to access content editor's Google documents via Google OAuth2.
* Evernote integration using simple developer token 
  (real applications authenticate with Evernote using OAuth, but for the purpose of exploring the API, you can get a developer token that allows you to access your own Evernote account. To get a developer token, visit https://www.evernote.com/api/DeveloperToken.action).
* Mailer for Mailgun transactional emails.
* Product e-mail workflows: administrators can compose delayed sequences from non-system templates; deliveries are consent-aware and use the [shared queue](docs/BACKGROUND_TASKS.md) (retries for a day, at-least-once delivery); the administrator gets a daily summary of failed ones.
* Product e-mail series: a workflow can start on product download (once per purchase of a paid product, once per user
  for a free one; paying customers get it on the purchase basis, free products need NEWS consent). Steps are sent on a
  day offset at a fixed local time (e.g. 09:00 Europe/Prague, DST-safe, never at night), every e-mail has an unsubscribe
  link and one-click `List-Unsubscribe` headers, and a refund stops the series and sends a refund e-mail to the customer.
  See [docs/email-series/email-series-spec.md](docs/email-series/email-series-spec.md).
* Reliable steps after payment: the access e-mail, start of e-mail series and subscription to a mailing group are retried in the
  background (10 attempts in 24 hours) and can be repeated in the order detail.
  See [docs/payments/POST_PAYMENT_STEPS.md](docs/payments/POST_PAYMENT_STEPS.md).
* MCP server for AI agents of editors (Claude Code and others): articles, media, products, courses, e-mails and texts of the website, in the name
  of a logged-in user and with the same permissions. On in production, `MCP_ENABLED=false` switches it off. See [docs/MCP.md](docs/MCP.md).
* Administration of background tasks (`/admin/background-tasks`): list with filters, restart of failed and cancellation of waiting tasks.
  See [docs/BACKGROUND_TASKS.md](docs/BACKGROUND_TASKS.md#administration).
* MailerLite webhook integration for real-time subscriber status synchronization.
* SimpleShop.cz order and payment callbacks (secret-protected, idempotent, optional payment verification via SimpleShop API),
  payment method recorded for every order and bank transfer QR code (QR Platba) built from real order data.
  See [docs/SIMPLESHOP_INTEGRATION.md](docs/SIMPLESHOP_INTEGRATION.md#order-and-payment-callbacks).
  Card payments through Comgate in SimpleShop: [docs/payments/SIMPLESHOP_COMGATE_SETUP.md](docs/payments/SIMPLESHOP_COMGATE_SETUP.md).

## MailerLite Webhook Configuration

To enable automatic synchronization of subscriber unsubscribe events with your ArtBeams database:

1. **Configure webhook secret**: Add `mailerlite.webhook.secret` to your application configuration
2. **Register webhook in MailerLite**:
   - Go to MailerLite dashboard → Integrations → Webhooks
   - Create new webhook with URL: `https://yourdomain.com/api/webhook/mailerlite/events`
   - Select events: `subscriber.unsubscribed`, `subscriber.removed_from_group`
   - Use your configured secret for authentication
3. The webhook will automatically update user consent status in your database when users unsubscribe

## Contact form domain blacklist

Set `contact.blacklistedEmailDomains` in the `config` table to a comma-separated list of e-mail domains whose contact-form submissions must be ignored. The default domains are `ultraleadgeneration.com` and `boostleadgen.com`.

## Availability and returns of paid products

These are set at the product in `/admin/products`:

- "Available for sale" (`products.available_for_sale`) - when it is off, the product page shows "Už brzy" instead of the buy button,
  the order page redirects to the product page and JSON-LD says `OutOfStock`. Free products are always available.
- "Return period (days)" (`products.return_period_days`) - return policy in JSON-LD, empty or 0 means no returns.
- "Waitlist mailing group id" (`products.waitlist_mailing_group_id`) - MailerLite group for the form "let me know when it is released" on a page
  made of blocks (see `docs/BLOCKS.md`). It gets only addresses confirmed by the link in our e-mail. Empty means no form.

## Name and title of the website

Texts are edited in `/admin/localisations`:

- `website.title` - full title of the homepage (`<title>`, `og:title`), e.g. "Brand - better sleep and regeneration",
- `website.name` - short name used everywhere else: suffix of page titles, header, footer, `og:site_name`, JSON-LD, RSS, `llms.txt`.
  When it is missing, the part of `website.title` before the first ` - ` or ` | ` is used,
- `author.name`, `author.bio`, `author.jobTitle`, `author.knowsAbout`, `author.profiles` (last two separated by commas) - the author
  in structured data (JSON-LD). `logo.img.src`, `fb.page.url`, `instagram.url`, `twitter.url`, `youtube.url` describe the organization.
  Keys without a value are left out.

E-mails use `web.name` from `/admin/config`.

## Search engines and AI crawlers

- `/robots.txt` (`src/main/resources/robots.txt`), `/sitemap.xml`, `/feed.xml`, `/llms.txt` and `/llms-full.txt` are served by
  `CrawlerFilesController` and generated from published content.
- Pages which must not be indexed (search, login, password setup, order steps, thank-you pages) are listed in `NoIndexPages`.
  They get the `X-Robots-Tag` header and the robots meta tag.
- An article with the slug of a product is the text of the product page, its own URL redirects (301) to `/produkt/{slug}`.
- IndexNow: saved public articles and products are announced to search engines (Seznam, Bing) in background. Set the environment
  variable `INDEXNOW_KEY` (8 to 128 characters a-z, A-Z, 0-9, dash) to switch it on, e.g. `openssl rand -hex 16`.
  The key file is served as `/{key}.txt`. The key is public by design, `web.baseUrl` must be the public URL.
- Seznam Webmaster: set `seznam.webmaster.verification` in `/admin/config` to the code generated at https://reporter.seznam.cz/wm
  (or to the whole meta tag). The homepage then has `<meta name="seznam-wmt" content="<code>">`, without a restart.
  Only the last generated code is valid. Keep it there, Seznam repeats the check. Without the key there is no tag.

## Health check

`GET /health` is public and made for monitoring, e.g. one request per minute:

- 200 `{"status":"UP","commit":"<deployed commit>"}` - the application runs and the database answers,
- 503 `{"status":"DOWN",...}` - the database does not answer in 3 seconds. The reason is only in the application log.

The response is not cached, has `noindex`, creates no session and is not counted in visits. The result of the database check is reused
for 5 seconds, so many requests do not load the database. The commit is there only when the environment variable `SOURCE_VERSION` was set
during the build (Heroku sets it).

## Search

Search and autocomplete ignore diacritics and match other forms of Czech words ("migréna" finds "migréně"), see `CzechWordForms`.
Titles, perexes and keywords are searched, not texts of articles. Details: [docs/SEARCH_IMPLEMENTATION_GUIDE.md](docs/SEARCH_IMPLEMENTATION_GUIDE.md)

## Development

### Conventions

Packages are organized by feature, not by layer.
A feature usually consists of an `admin` subpackage for admin controllers, services and forms; 
of `controller` subpackage for public web controllers, `service` subpackage for services,
`repository` subpackage for repositories and `domain` subpackage for domain data classes. 

### Common package

Package `common` contains common cross-cutting functionalities, patterns and utilities.

For example: `OperationCtx` - operation context; counting of user accesses; `AbstractJsonApi`; 
`Asset` data model with common `AssetAttributes` and `AssetRepository`; 
`AuthorizationCodeGenerator` and `AuthorizationCodeValidator`; 
`BaseController` as base class for public controllers; email validator for advanced email format and domain validation;
`OperationException` as base class of application-specific exception hierarchy and related `Preconditions`,
`ErrorCode` and `StatusCode`, file management utils; 
Formio form library validators and library extensions for Kotlin and Spring file uploads; 
FreeMarker configuration (all `${...}` outputs are HTML-escaped, use `?no_esc` only for trusted HTML); JSON ObjectMapper; `MailgunMailSender`;
`MarkdownConverter` for conversion of markup to HTML; 
data overview pagination utilities; JOOQ converters;
`AbstractRecordFetcher`, `AbstractRecordStorage` and `AbstractMappingRepository` as abstract repository classes
and interfaces; shared queue of background tasks with retries ([docs](docs/BACKGROUND_TASKS.md)); 
encryption, encoding and hashing security utilities; date and text utilities.

### GIT branches

* Remote "origin" branch for GitHub and remote "master" branch for Heroku can be used.
* Pushing from local master to both remotes: "origin" (for GitHub git) and "master" (for Heroku deployment).

### Gradle build

Build using `./gradlew clean build`

Tests with a PostgreSQL database in Docker are heavy, so they are skipped by default. Run them after a change of the database, repositories
or queries: `ARTBEAMS_DB_TESTS=true ./gradlew test` (needs Docker). GitHub always runs them before a merge and before a deploy.
Keep them few: only for flows that can lose money, data or access rights, or that depend on transactions and locks. Mock the repository
in other tests.

Security constraints in `build.gradle` keep Commons Lang on the build classpath and Okio/OkHttp in
application configurations at fixed-safe minimum versions; review them when upgrading their parent libraries.

Updating gradle wrapper: Update gradle version in build.gradle or springBootVersion of spring-boot-gradle-plugin 
and run: `gradle wrapper`

### Automatic application restarts using Spring Developer Tools

In IDE is usually not compiling immediately the changed sources, manual rebuild is required so the application
is automatically restarted (like Ctrl + F9 in IntelliJ IDEA). 
This involves also changes in templates (but change in a template does not invoke application restart because it is not necessary - templates are not cached in development mode).
(see https://docs.spring.io/spring-boot/docs/current/reference/html/using-boot-devtools.html).

## Quick start guide

* Configure database in application.properties.
* Create an empty PostgreSQL database and its tables: `./gradlew bootRun --args='--migrate-db --spring.profiles.active=local'`.
  DB migrations (Flyway) also run at each application start and on deploy, see [docs/database/migrations.md](docs/database/migrations.md).
* Fill in DB tables using sql/insert*.sql scripts, fill in your own configuration and translations.
* Run application with local config: `./gradlew :bootRun --args='--spring.profiles.active=local'`, or:
* Run Application main class with VM options: `-DJDBC_DATABASE_URL=jdbc:postgresql://localhost:5432/<db-name> -DJDBC_DATABASE_USERNAME=... -DJDBC_DATABASE_PASSWORD=...`

* **Default Admin User**: A default admin user is created on the first application run. Change the password of admin user!
  * **Login**: `admin`
  * **Password**: `adminadmin`

### Troubleshooting

* **Localization Encoding**: If you encounter missing localization keys (e.g., `InvalidReferenceException: ... xlat['news.form.intro']`), it might be due to encoding issues when running `insert_localisation.sql`. On Windows, ensure you run the script with UTF-8 encoding:
  ```powershell
  $env:PGCLIENTENCODING='UTF8'; psql -U postgres -d artbeams -f src/main/resources/sql/insert_localisation.sql
  ```

### Running on Heroku

* Add Heroku Procfile (provided). Its `release` process applies DB migrations before the new version starts,
  see [docs/database/migrations.md](docs/database/migrations.md).
* In Heroku CLI run command: `heroku ps:scale web=1` (so the application has associated one dyno required for application run and application can start)
* See Heroku documentation for more details

#### JVM memory settings on Heroku

Basic dyno has 512 MB RAM and 1 shared vCPU. Without tuning, the process used about 670 MB and Heroku logged R14
"Memory quota exceeded". The buildpack sets only `-Xmx300m`, but the JVM uses much more memory than the heap.
`Procfile` passes `$JAVA_OPTS` to the JVM, so the limits are set as a Heroku config variable (no code change):

`heroku config:set -a <app-name> JAVA_OPTS="-XX:+UseSerialGC -Xmx256m -XX:MaxMetaspaceSize=144m -XX:ReservedCodeCacheSize=64m -XX:NativeMemoryTracking=summary"`

Memory budget (approximate, the sum must stay under 512 MB):

| Area | Limit | Why |
| --- | --- | --- |
| Java heap | `-Xmx256m` (buildpack default 300m) | Objects of the app. Lower than 300m to leave room for the areas below. |
| Metaspace | `-XX:MaxMetaspaceSize=144m` | Loaded classes (Spring, JOOQ, Kotlin, libraries). Unlimited by default. The app with the MCP server needs up to 125 MB, OutOfMemoryError means raise it. |
| JIT code cache | `-XX:ReservedCodeCacheSize=64m` | Compiled native code. Default is 240m. 64m is enough for this app size. |
| Thread stacks | `-Xss512k` (buildpack) | About 0.5 MB per thread (Tomcat, DB pool, schedulers). |
| GC structures | `-XX:+UseSerialGC` | See below. |

Details:

* `-XX:+UseSerialGC` - single-threaded GC with the smallest memory footprint. Default G1 needs extra memory (tens of MB)
  and parallel threads, which give no speedup on a 256 MB heap and one shared vCPU. Pauses are short on a small heap.
* `-Xmx256m` - heap is only part of the process memory, so it must be clearly below the dyno quota.
* `-XX:MaxMetaspaceSize`, `-XX:ReservedCodeCacheSize` - hard limits against uncontrolled growth of non-heap areas.
* `-XX:NativeMemoryTracking=summary` - small overhead, allows a breakdown: `jcmd <pid> VM.native_memory summary`.

Check memory with `heroku logs -a <app-name> | grep -e R14 -e "Process running mem"`. Heroku logs these lines only when
the dyno is over quota, so no lines means the settings work. If R14 stays, lower `-Xmx` or use a bigger dyno.

#### GitHub Actions deploy

This repo contains a GitHub Actions workflow that builds the application and deploys it to an existing Heroku app via Heroku Git.

Required GitHub configuration for repository `beranradek/artbeams`:

1) Add repository secret:
   - `HEROKU_API_KEY`
2) Add repository variable:
   - `HEROKU_APP_NAME`
3) Ensure the Heroku app already exists and the API key has access to it.

How to run the workflow:

- Automatically on push to `master` when the commit message contains `[deploy]`
- Manually from GitHub Actions via the `Run workflow` button
- Manually from CLI:
  - `gh workflow run deploy-heroku.yml --ref master`

What the workflow does:

- checks out the full Git history (`fetch-depth: 0`) because Heroku rejects pushes from shallow clones
- runs `./gradlew build` with `ARTBEAMS_DB_TESTS=true`, so also tests with a database
- verifies access to the target Heroku app with `heroku apps:info`
- deploys with `git push heroku HEAD:main`
- waits until the release succeeds and the website is healthy with the deployed commit, otherwise the workflow fails.
  The URL is in the optional repository variable `HEALTH_CHECK_URL` (for example `https://www.mypage.com/health`)
