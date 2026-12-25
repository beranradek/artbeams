# Product e-mail series - specification

Status: implemented in PR #136, decisions in section 15. Author: Radek Beran (Etnetera). Date: 2026-12-21.

## 1. Goals

1. When a customer downloads a product, start a series of planned info e-mails for this user and product,
   only if the product has an active e-mail series with the download trigger.
2. Each step of a series has an e-mail template (subject and HTML body with graphics), an offset in days
   after the trigger and a fixed time of day in a time zone (e.g. 09:00 Europe/Prague). No e-mails at night.
3. The same series starts only once for the same user (repeated downloads do nothing).
4. Every e-mail has an unsubscribe link. Unsubscribe stops all remaining steps of the series.
5. Refund: send a customer e-mail and cancel the remaining series steps of the refunded products.
6. Tests for paid-path e-mails (`OrderServiceImpl.confirmPayment`, `PaidProductController.updateOrderPaid`).
7. Decide about a customer e-mail with bank transfer instructions after an order (see 11).

Non-goals: A/B tests, open/click tracking, conditional branches, a WYSIWYG editor (templates already exist).

## 2. Existing code (verified on master 2ed9c3b)

- Package `emailworkflows`: `EmailWorkflow` (product, name, active, steps), `EmailWorkflowStep` (template, order,
  `delayMinutes`), `EmailWorkflowAcquisitionService.startForAcquisition(userId, productId, acquisitionId)`
  creates a run (unique per workflow and acquisition) and one delivery (outbox row) per step.
- Trigger today: product acquisition - free product confirmation (`FreeProductController`) and paid order
  (`OrderServiceImpl.processPaidOrder`). Key = order item id.
- `EmailWorkflowDeliveryJob` runs every minute; `EmailWorkflowDeliveryService` leases due rows
  (`FOR UPDATE SKIP LOCKED`), checks NEWS consent at send time, sends by `EmailTemplateMailer` (Mailgun),
  retries with exponential backoff (max 10 attempts).
- `email_templates` is editable in admin (`/admin/email-templates`), variables `{{name}}` are HTML-escaped.
- Admin page `/admin/email-workflows` creates, edits, deactivates and deletes workflows.
- Gaps: no unsubscribe link, no fixed time of day, no download trigger, refund does not stop the series
  and does not inform the customer.
- Downloads: `/produkt/{slug}/download` (free products, `FreeProductController.serveProductData`) and
  `/clenska-sekce/{slug}/download` (member section, `UserProductController.serveProductData`).
  Both require a valid NEWS consent before the download.

Section 2 describes the state before the series. Since then the deliveries moved to the shared queue, see section 16.

## 3. Decision: extend `emailworkflows`, do not add a new module

An "e-mail series" is an `EmailWorkflow` with the trigger `DOWNLOAD`. Existing workflows keep the trigger
`ACQUISITION` and their minute delays, so the current behaviour does not change. Reason: one outbox, one job,
one admin page, one set of retry and consent rules.

## 4. Data model (migration `V2__email_series.sql`)

| Table | Change |
|-------|--------|
| `email_workflows` | `trigger_event VARCHAR(20) NOT NULL DEFAULT 'ACQUISITION'` (`ACQUISITION`, `DOWNLOAD`) |
| `email_workflows` | `time_zone VARCHAR(64) NOT NULL DEFAULT 'Europe/Prague'` (IANA zone id, validated) |
| `email_workflow_steps` | `delay_days integer NOT NULL DEFAULT 0` (0..3650) |
| `email_workflow_steps` | `send_time time DEFAULT NULL` (local time of day in the workflow time zone) |
| `email_workflow_runs` | `unsubscribe_token VARCHAR(64) NOT NULL UNIQUE` (backfilled for existing runs) |
| `email_workflow_runs` | `cancel_reason VARCHAR(200) DEFAULT NULL` (`cancelled_at` exists already) |
| `email_workflow_deliveries` | `send_time time DEFAULT NULL`, `time_zone VARCHAR(64) DEFAULT NULL` (copied from step) |
| `email_templates` | new system template `order-refunded` |

The column `email_workflow_runs.acquisition_id` keeps its name (no rename, safe deploy). In code it is the
"trigger key": order item id for `ACQUISITION`, user id for `DOWNLOAD`.

Delivery rows copy `template_id`, `send_time` and `time_zone`, so later edits of a workflow change only new runs.

## 5. Trigger

- `ProductDownloadService.recordDownload` is called by both download endpoints after a successful authorization, before the response is
  returned. In one transaction it records the download and requests the series
  (`EmailWorkflowTriggerService.scheduleForDownload`, `paidProduct` = regular price is not zero).
- It loads active workflows of the product with trigger `DOWNLOAD`. No workflow: nothing happens.
- The series itself starts in the background after the commit (task `EMAIL_SERIES_START`). Its failure never breaks the download and is
  repeated.
- Trigger time = time when the background task runs, normally at once after the download.

## 6. Idempotency

All runs use the unique index `(workflow_id, acquisition_id)` ("trigger key") with `INSERT ... ON CONFLICT DO NOTHING`;
steps are queued only when a new run was inserted, in the same transaction.

| Trigger | Product | Trigger key | Effect |
|---------|---------|-------------|--------|
| `DOWNLOAD` | paid | oldest paid (not refunded) order item of the user and product | once per purchase |
| `DOWNLOAD` | free | user ID | once per user |
| `ACQUISITION` | any | order item ID | once per order item |

- Repeated downloads without a new purchase do nothing, also after unsubscribe (decision 15.2).
- A refund cancels the run (section 10) and changes the order to `REFUNDED`. A new purchase creates a new paid order
  item, so the next download starts the series again (decision 15.3). A paid product without a paid order starts nothing.
- Delivery rows are unique per `(run_id, step_id)`.
- Concurrent downloads: the unique index decides, the second insert does nothing.

## 7. Scheduling

Per step:

- `send_time` set (fixed time mode, the default for new steps):
  `local date = trigger date in workflow zone + delay_days`, `due = local date at send_time in zone`.
  If `due <= trigger`, the next day at `send_time` is used (example: day 0, 09:00, download at 15:00 -> next day 09:00).
- `send_time` empty (relative mode, existing behaviour): `due = trigger + delay_days calendar days + delay_minutes`.
  Use it for "immediately after download" (0 days, 0 minutes).
- In fixed time mode `delay_minutes` must be 0 (validation).

DST (via `java.time.ZonedDateTime.of`):

- Gap (spring, e.g. 02:30 does not exist): the time moves forward by the gap length (03:30).
- Overlap (autumn, 02:30 exists twice): the earlier offset is used.
- 09:00 Europe/Prague is 08:00 UTC in winter and 07:00 UTC in summer; the local time stays 09:00.

Send window (no e-mails at night): a fixed time delivery is sent only within
`[send_time, send_time + 3 h]` local time. When the job claims it outside of this window (application was down,
delay of a retry moved it), the delivery is moved to the next `send_time` occurrence; this does not count as an attempt. So 10 attempts of
such a delivery take several days instead of one.
Relative mode deliveries keep the current behaviour (immediately when due).

Recipient: the user e-mail column, or the login when the column is empty and the login is an e-mail address.
Users registered by a product subscription or order have the address only in their login (found in local E2E test;
before this change, such deliveries were cancelled with "Recipient has no e-mail address").

Steps of a run are sent in due order. Two steps with the same due time can come in the same minute.

## 8. Unsubscribe

- Each run has a random token (`SecureTokens`, 43 alphanumeric chars, more than 256 bits, `SecureRandom`).
- Template variable `{{unsubscribeUrl}}` = `{web.baseUrl}/email-serie/odhlaseni/{token}`.
- If a template body does not contain `{{unsubscribeUrl}}`, the mailer appends a small Czech footer with the link,
  so every series e-mail has it.
- Headers `List-Unsubscribe: <url>` and `List-Unsubscribe-Post: List-Unsubscribe=One-Click` (RFC 8058, Gmail/Yahoo).
- `GET /email-serie/odhlaseni/{token}` shows a confirmation page with a button (no state change, so link
  scanners in mail servers cannot unsubscribe the user).
- `POST /email-serie/odhlaseni/{token}` cancels the run and all its pending deliveries and shows a result page.
  CSRF is disabled for this path only (one-click POST from mail providers has no CSRF token; the token is the secret).
- Unknown token: the same neutral page ("odkaz je neplatný"), no information leak. Repeated unsubscribe is a no-op.
- Scope: one series (one run). NEWS consent and MailerLite are not changed.

## 9. Consent

Each run stores its legal basis in `email_workflow_runs.consent_basis` (decision 15.1):

- `PURCHASE` - paid product (download of a paid product, or `ACQUISITION` from a paid order). The purchase is the basis
  (customer soft opt-in, Czech act 480/2004 Sb., § 7 odst. 3). No NEWS consent is checked at send time.
  The customer can stop the series at any time by the unsubscribe link in every e-mail.
- `NEWS` - free product. A valid NEWS consent is required at download (already part of the free e-book request)
  and again when each e-mail is sent; without it the delivery is cancelled. MailerLite unsubscribe revokes NEWS consent.
- Runs created before the migration get `NEWS` (the safe default).

Notice to the customer (required by § 7 odst. 3 at the time the e-mail address is collected):

- ArtBeams: the thank-you page after the order (`products/productOrderConfirmed.ftl`, `/produkt/{slug}/podekovani`)
  shows: "Součástí nákupu jsou informační e-maily k zakoupenému produktu. Jejich zasílání můžete kdykoli zrušit
  odkazem pro odhlášení v každém z nich."
- SimpleShop (action for Radek): the order form, where the customer enters the e-mail, is a SimpleShop form, not an
  ArtBeams page (the buy button on the ArtBeams sales page is commented out). Add the same sentence to the order form of
  each paid product in SimpleShop administration, close to the e-mail field or the order button, as a plain text
  (not a checkbox, the purchase is the basis). Suggested text:
  "Součástí nákupu jsou informační e-maily k zakoupenému produktu (tipy, jak ho co nejlépe využít).
  Jejich zasílání můžete kdykoli zrušit odkazem pro odhlášení v každém z nich."
  Please also add it to the terms (obchodní podmínky / zásady zpracování osobních údajů), if they list e-mail purposes.

## 10. Refund

In `RefundRequestService.markRefunded` (same transaction):

- For each product of the refunded order with no other eligible (paid) order of the user: cancel all active runs of
  the user and product (`cancel_reason = 'Order refunded'`) and their pending deliveries.
- After commit: send the customer e-mail by system template `order-refunded`
  (variables `orderNumber`, `webName`, `senderName`). A send failure is logged and recorded as a system event,
  it does not roll back the refund.

## 11. Bank transfer instructions e-mail

SimpleShop creates the order and the proforma invoice and sends its own order e-mail to the customer; ArtBeams shows
the QR code on `/produkt/{slug}/podekovani` (see `docs/SIMPLESHOP_INTEGRATION.md`). Decision: do not build an own
e-mail. Open check for Radek: confirm in SimpleShop administration (or with a test order) that the order e-mail contains
the bank account, amount and variable symbol. If not, add a system template `order-bank-transfer` sent from `/ordered`.

## 12. Admin UI (`/admin/email-workflows`)

- Workflow: name, product, trigger (`On download` default for new, `On acquisition`), time zone (default Europe/Prague),
  active.
- Step: template, days after trigger, send time (`<input type="time">`, default 09:00), delay minutes (only for empty
  send time).
- Short help text with the variables, including `{{unsubscribeUrl}}`.
- Preview link per template: `/admin/email-workflows/preview/{templateId}` renders subject and body with sample values
  and the unsubscribe footer.

## 13. Security

- Unsubscribe token: 256-bit random, unique index, constant response for unknown tokens.
- No personal data on the unsubscribe page (only the product title).
- Admin endpoints stay under `/admin` (ADMIN role).
- Template values stay HTML-escaped.

## 14. Tests

- `EmailWorkflowScheduleTest`: offset days, fixed time, winter and summer time, DST gap and overlap, past time today,
  relative mode, send window (inside, late, before, crossing midnight).
- `EmailWorkflowTriggerServiceTest`: start once, repeated download no-op, no workflow no-op, only `DOWNLOAD`
  workflows, deliveries queued with copied time.
- `EmailWorkflowServiceTest`: validation of time zone, days, send time with minutes.
- `EmailSeriesDeliveryHandlerTest`: unsubscribe URL and headers, footer added, outside window postponed,
  consent missing, failure.
- `EmailSeriesProcessingTest` (PostgreSQL in Docker): two workers, late result, retries, daily summary, refund, move of old deliveries,
  rollback script.
- `EmailWorkflowUnsubscribeServiceTest` and controller test: GET does not change state, POST cancels, unknown token.
- `RefundRequestServiceTest`: series cancelled, refund e-mail sent, e-mail failure does not fail refund.
- `OrderServiceImplPaymentTest`: member branch e-mail (member section access), mailing group subscription,
  no e-mail for `NOT_PAYABLE`, mailing failure does not stop the access e-mail.
- `MemberSectionMailerImplTest`, `PasswordSetupMailerImplTest`: template key, recipient and variables.
- `PaidProductControllerCallbackTest` already covers `/paid` -> `confirmPayment` (verified, no change needed).
- Manual: admin UI and e-mail preview in a local browser.

## 15. Decisions (Radek, 2026-12-21)

1. Consent: paying customers get the series on the purchase basis (soft opt-in) without NEWS consent, with a notice in
   the order flow (section 9); free products keep the NEWS consent gate.
2. Unsubscribe stops only that one series.
3. A new purchase after a refund starts the series again (also for `DOWNLOAD`); repeated downloads without a new
   purchase do not (section 6).
4. Bank transfer e-mail: not built; open check for Radek in SimpleShop (section 11).

Open actions for Radek: add the notice to the SimpleShop order forms (section 9); check the SimpleShop order e-mail
(section 11).

## 16. Deliveries in the shared queue

Queue, retries and cleanup: [BACKGROUND_TASKS.md](../BACKGROUND_TASKS.md).

| Task | Key | What it does |
|------|-----|--------------|
| `EMAIL_SERIES_START` | trigger, basis, product, trigger key | creates the runs, their deliveries and delivery tasks in one transaction |
| `EMAIL_SERIES_DELIVERY` | delivery ID | checks the run, consent and send window, sends the e-mail |
| `EMAIL_SERIES_FAILURE_SUMMARY` | day | sends the summary of finally failed deliveries at 7:00 of the next day |

- `email_workflow_deliveries` says what to send and whether it was sent or cancelled. When and how many times to try is in the task.
- `next_attempt_at` and `attempts` in `email_workflow_deliveries` are not used any more, a later migration drops them.
- Unsubscribe and refund cancel also the tasks, including the failed ones.
- The summary contains the product, series, template, reason and count, no customer data. It is not sent when somebody solved all failures
  of the day before 7:00.
