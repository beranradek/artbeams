# Product e-mail series - implementation plan

Spec: [email-series-spec.md](email-series-spec.md). Each step is small, has its own tests and keeps the build green.
Run only targeted tests (low-RAM machine), e.g. `./gradlew test --tests "org.xbery.artbeams.emailworkflows.*"`.

## Steps

- [ ] 1. Schema: migration `sql/migrations/add_email_series.sql` and `create_tables.sql` (trigger, time zone, delay days,
      send time, unsubscribe token with backfill, cancel reason, delivery send time and zone, `order-refunded` template;
      also in `insert_config.sql`). Apply locally with `psql`.
- [ ] 2. Domain: `EmailWorkflowTrigger` enum, `EmailWorkflow.trigger`, `timeZone`; `EmailWorkflowStep.delayDays`, `sendTime`
      with `init` validation. Tests: step validation.
- [ ] 3. Scheduling: `EmailWorkflowSchedule.dueAt(triggeredAt, step, zone)` and `nextSendWindowStart(now, sendTime, zone)`.
      Tests: offset days, fixed time, winter/summer time, DST gap and overlap, past time today, relative mode, window.
- [ ] 4. Repositories: read/write new columns, `findActiveWorkflowIdsForProduct(productId, trigger)`, run token,
      `cancelActiveRuns(userId, productId)`, `cancelRun(token)`, `reschedule`, run state in claim query, delivery copy of
      time and zone, `findRunByToken`.
- [ ] 5. Trigger service: rename `EmailWorkflowAcquisitionService` to `EmailWorkflowTriggerService` with
      `startForAcquisition` (unchanged) and `startForDownload`. Tests: start once, repeated no-op, no workflow,
      trigger filter, copied time.
- [ ] 6. Call `startForDownload` from `FreeProductController` and `UserProductController` downloads (failure logged,
      download continues). Tests: controller calls trigger once; trigger failure does not fail download.
- [ ] 7. Unsubscribe: `EmailWorkflowUnsubscribeService`, `EmailSeriesUnsubscribeController`
      (`GET`/`POST /email-serie/odhlaseni/{token}`), template `emailSeries/unsubscribe.ftl`, CSRF ignore for the path.
      Tests: GET no state change, POST cancels, unknown token, repeated.
- [ ] 8. Delivery: `{{unsubscribeUrl}}`, footer when missing, `List-Unsubscribe` headers (`MailgunMailSender` and
      `EmailTemplateMailer` accept headers), send window reschedule. Tests in `EmailWorkflowDeliveryServiceTest`.
- [ ] 9. Admin: service validation (zone, days, send time vs minutes), controller params, `emailWorkflows.ftl`,
      `email-workflows.js`, preview endpoint. Tests: `EmailWorkflowServiceTest`.
- [ ] 10. Refund: cancel runs of products without other eligible order, `RefundMailer` with template
      `order-refunded` after commit. Tests: `RefundRequestServiceTest`, `RefundMailerTest`.
- [ ] 11. Paid-path e-mail tests: `OrderServiceImplPaymentTest` (member branch, mailing group, not payable,
      mailing failure), `MemberSectionMailerImplTest`, `PasswordSetupMailerImplTest`.
- [ ] 12. Docs: README feature list, spec status. `ktlintCheck`, targeted tests, full `./gradlew test` once at the end.
- [ ] 13. Local verification in a browser: admin page (create series, edit steps), e-mail preview, unsubscribe page.
- [ ] 14. PR ready: checks green, review comments fixed.

## Deployment notes

1. Run `add_email_series.sql` on the production database before the deploy (new columns have defaults, old code
   keeps working with them).
2. After deploy, create a series in `/admin/email-workflows` with trigger "On download".
