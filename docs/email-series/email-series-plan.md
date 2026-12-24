# Product e-mail series - implementation plan

Spec: [email-series-spec.md](email-series-spec.md). Each step is small, has its own tests and keeps the build green.
Run only targeted tests (low-RAM machine), e.g. `./gradlew test --tests "org.xbery.artbeams.emailworkflows.*"`.

## Steps

- [x] 1. Schema: migration `db/migration/V2__email_series.sql` and `create_tables.sql` (trigger, time zone, delay days,
      send time, unsubscribe token with backfill, cancel reason, delivery send time and zone, `order-refunded` template;
      also in `insert_config.sql`). Applied by Flyway.
- [x] 2. Domain: `EmailWorkflowTrigger` enum, `EmailWorkflow.trigger`, `timeZone`; `EmailWorkflowStep.delayDays`, `sendTime`
      with `init` validation. Tests: step validation.
- [x] 3. Scheduling: `EmailWorkflowSchedule.dueAt(triggeredAt, step, zone)` and `nextSendWindowStart(now, sendTime, zone)`.
      Tests: offset days, fixed time, winter/summer time, DST gap and overlap, past time today, relative mode, window.
- [x] 4. Repositories: read/write new columns, `findActiveWorkflowsForProduct(productId, trigger)`, run token,
      `findActiveRunIds(userId, productId)`, run `cancel`, `cancelPendingOfRun`, `reschedule`, run state in claim query,
      delivery copy of time and zone, `findByUnsubscribeToken`.
- [x] 5. Trigger service: rename `EmailWorkflowAcquisitionService` to `EmailWorkflowTriggerService` with
      `startForAcquisition` (unchanged) and `startForDownload`. Tests: start once, repeated no-op, no workflow,
      trigger filter, copied time.
- [x] 6. Call `startForDownload` from `FreeProductController` and `UserProductController` downloads (failure logged,
      download continues). Tests: controller calls trigger once; trigger failure does not fail download.
- [x] 7. Unsubscribe: `EmailWorkflowRunService` (replaces the unused `startOnce`), `EmailSeriesUnsubscribeController`
      (`GET`/`POST /email-serie/odhlaseni/{token}`), template `emailSeries/unsubscribe.ftl`, CSRF ignore for the path.
      Tests: GET no state change, POST cancels, unknown token, repeated.
- [x] 8. Delivery: `{{unsubscribeUrl}}`, footer when missing, `List-Unsubscribe` headers (`MailgunMailSender` and
      `EmailTemplateMailer` accept headers), send window reschedule. Tests in `EmailWorkflowDeliveryServiceTest`.
- [x] 9. Admin: service validation (zone, days, send time vs minutes), controller params, `emailWorkflows.ftl`,
      `email-workflows.js`, preview endpoint. Tests: `EmailWorkflowServiceTest`.
- [x] 10. Refund: cancel runs of products without other eligible order, `RefundMailer` with template
      `order-refunded` after commit. Tests: `RefundRequestServiceTest`, `RefundMailerTest`.
- [x] 11. Paid-path e-mail tests: `OrderServiceImplPaymentTest` (member branch, mailing group, not payable,
      mailing failure), `MemberSectionMailerImplTest`, `PasswordSetupMailerImplTest`.
- [x] 12. Docs: README feature list, spec status. `ktlintCheck`, targeted tests, full `./gradlew test` once at the end.
- [x] 13. Local verification in a browser: admin page (create series, edit steps), e-mail preview, unsubscribe page.
- [x] 14. PR ready: checks green, review comments fixed.

- [x] 15. Decisions of section 15: run `consent_basis` (PURCHASE skips NEWS check), paid download key = paid order item
      (new purchase after refund restarts), notice on the thank-you page, SimpleShop notice text for Radek.
      Tests: `EmailWorkflowTriggerServiceTest`, `EmailWorkflowDeliveryServiceTest`, `FreeProductControllerEmailSeriesTest`.

## Deployment notes

1. Nothing to run by hand: `V2__email_series.sql` is applied in the Heroku release phase (new columns have defaults,
   old code keeps working with them).
2. After deploy, create a series in `/admin/email-workflows` with trigger "On download".
