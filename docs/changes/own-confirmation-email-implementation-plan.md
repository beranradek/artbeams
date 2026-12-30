# Own confirmation e-mail for the free e-book and newsletter forms - implementation plan

Status: plan only, nothing is implemented. State of the code: master after PR 166.

## Goal

The free e-book form and the newsletter form confirm an address in the same way as the form "let me know when it is released" (notify-me):
our own e-mail with a secret link, and the address goes to MailerLite only after the confirmation.

## Present state

Both forms work in the same way.

| Step | Free e-book (`FreeProductController`) | Newsletter (`NewsSubscriptionController`, `NewsSubscriptionService`) |
| --- | --- | --- |
| 1. Form | `POST /produkt/{slug}/subscribe` | `POST /news/subscribe`, the address is saved in `news_subscription` |
| 2. MailerLite, first group | `products.confirmation_mailing_group_id` | config `news.subscription.confirmation.groupId` |
| 3. Confirmation e-mail | Sent by an automation in MailerLite | Sent by an automation in MailerLite |
| 4. Link in the e-mail | `GET /produkt/{slug}/odeslano?email=...&name=...` | `GET /news/confirm?email=...` |
| 5. Saved in our database | User, order, news consent, product in the library | Subscription confirmed |
| 6. MailerLite, final group | `products.mailing_group_id`, its automation sends the e-book | config `news.subscription.groupId` |
| 7. Saved after step 6 | Order is `SHIPPED`, e-mail series is planned | News consent |

### Problems

- The address is in MailerLite before the owner confirms it.
- The link has only the e-mail address and no secret token. Anybody who knows an address can confirm it without access to the mailbox.
- The link confirms at once by `GET`. Mail scanners that open links can confirm an address too.
- The only protection of the forms is reCAPTCHA. There is no limit of requests.
- An address that unsubscribed before cannot use the forms. MailerLite answers 422 in steps 2 and 6 (documented for `POST /api/subscribers`
  without `resubscribe`). The visitor sees a general form error in step 1 and no e-mail comes.
- We cannot send `resubscribe` in these forms now. No step proves the owner, so anybody could subscribe a foreign address again.
- After a failure in step 6 the data from step 5 stay saved: for the e-book also a valid consent, although the person gets nothing.
- The error page 500 shows the text of the exception, for example the address of the MailerLite API and its answer. The reason is
  `BaseController.tryOrErrorResponse`, so it is a problem of all pages that use it, not only of these forms.
- Columns for addresses are short: `users.login` has 32 characters, `users.email` and `news_subscription.email` 64. A longer valid address fails
  in step 5. The free e-book has this problem from 33 characters. Paid orders use the same `users.login`, so they have it too.

The problems were found in the code and in the SQL schema. The behaviour with an address that unsubscribed and the error page were also seen
in a run with a local replacement of MailerLite that follows its documentation.
The automations themselves are in MailerLite and were not checked.

## Target state

1. The visitor sends the form. After the validation and reCAPTCHA we send our e-mail by Mailgun. Nothing goes to MailerLite.
2. The answer is the same page as today (`/produkt/{slug}/potvrzeni`, `/news/confirmation`). It does not tell if the address is known.
3. The link has an encrypted secret token. It is valid 2 days and only for one form (and one product).
4. The link opens a page with a button. Only the button (`POST` with CSRF token) confirms, so mail scanners do no harm.
5. After the click the address goes to the final MailerLite group. The first (confirmation) groups are not used any more.
6. An address that unsubscribed before is subscribed again (`MailingApi.subscribeWithConfirmedConsent`). A bounced or junk address is never
   forced: the visitor sees a clear message and nothing is saved.
7. Only when MailerLite accepts the address, our data are saved in one transaction. The consent has the time of the confirmation.
8. The visitor sees the same final page as today (`/produkt/{slug}/odeslano`, `/news/confirmed`).
9. Limits: 3 e-mails a day to one address for one form, 20 requests an hour from one IP address.
10. A night job deletes addresses from requests that nobody confirmed.

The e-mail with the e-book stays in MailerLite (automation of the final group). This plan does not move it.

## What is reused and what is new

### Reused from the notify-me flow (PR 162, 163 and 166)

| Part | Use |
| --- | --- |
| `AuthorizationCodeGenerator`, `AuthorizationCodeValidator`, table `auth_code` | Token, its validity and its owner. `purpose` separates the forms |
| `RequestLimiter`, `AuthorizationCodeRepository.countCreatedSince` | Limits for an IP address and for an e-mail address |
| `EmailTemplateMailer`, table `email_templates` | E-mail that can be edited in `/admin/email-templates` |
| `MailingApi.subscribeWithConfirmedConsent` | Subscription with a confirmed consent, statuses unsubscribed, bounced and junk |
| `ConsentService.giveConsentOnce` | One consent for one request, also after a double click |
| `releaseNotificationConfirmation.ftl` | Page with the button and its states: question, done, invalid, refused, failed |
| `ReleaseNotificationCleanupJob` | Deleting of old requests |

### New

- A general service for confirmed requests, for example `EmailConfirmationService` in `common.emailconfirmation`. It takes over from
  `ReleaseNotificationService` the limits, the token, the sending of the e-mail, the check of the link and the cleanup. The three forms use it,
  each one only adds its own purpose, template and the action after the confirmation. There must not be three copies of the same logic.
- A general confirmation page with a prefix of localisations as a parameter.
- Two e-mail templates and the localisations of the two confirmation pages.
- The name from the e-book form must get to the confirmation. Proposal: an optional field in the encrypted `TokenPayload`. Then the name is not in
  the database before the confirmation and no new column is needed. Tokens already sent must still be readable.
- A start of the automation of the final group also for a person who is already in the group. Today `resubscribeToGroup` removes the person
  from the group and adds them again. `subscribeWithConfirmedConsent` does not do it, so it needs an option for these two forms.
  Without it a person who asks for the same e-book again gets no e-mail.
- `giveConsentOnce` must also accept a consent without a product (newsletter).

## Steps

Two pull requests. Each one can be deployed alone and has its own automation in MailerLite to switch off. The newsletter is first, because it is
simpler: no user, no order, no product.

### Pull request 1: Shared part and newsletter

1. Move the general logic from `ReleaseNotificationService` to the shared service. The notify-me form must work as before, its tests stay.
   The purpose `release-notify:` must not change, because links already sent must stay valid.
2. Add the option "start the automation again" to `MailingApi.subscribeWithConfirmedConsent`.
3. Change `NewsSubscriptionService`:
   - `subscribeToNewsletter` sends our e-mail and does not call MailerLite. It does not write to `news_subscription`.
   - `confirmSubscription` takes the token. First MailerLite, then `news_subscription` and the consent in one transaction.
4. Change `NewsSubscriptionController`: `GET /news/confirm?token=...` shows the button, `POST /news/confirm` confirms.
   `GET /news/confirm?email=...` is an old link, see below.
5. Error page 500: show a general message instead of the text of the exception. Messages of our own `OperationException` stay.
6. Migration `V16__newsletter_confirmation.sql` (use the next free number):
   - e-mail template `newsletter-confirmation`,
   - localisations `news.confirmation.*`,
   - `news_subscription.email` to `VARCHAR(254)`.

   The same changes go to `create_tables.sql`, `insert_config.sql` (e-mail templates are there) and `insert_localisation.sql`.
   Then `./gradlew jooqCodegen`.
7. Stop using the config `news.subscription.confirmation.groupId`. Do not delete the row yet, a return to the old version needs it.

Files: `salespages/service/ReleaseNotificationService.kt`, `salespages/controller/ReleaseNotificationController.kt`,
`salespages/job/ReleaseNotificationCleanupJob.kt`, `mailing/api/MailingApi.kt`, `mailing/api/MailerLiteMailingApi.kt`,
`consents/service/ConsentService.kt`, `news/service/NewsSubscriptionService.kt`, `news/controller/NewsSubscriptionController.kt`,
`common/controller/BaseController.kt`, `templates/salespages/releaseNotificationConfirmation.ftl`, the SQL files above, `docs/BLOCKS.md`,
`README.md`.

### Pull request 2: Free e-book

1. Add the optional name to `TokenPayload`.
2. Move the logic of `FreeProductController.subscribe` and `confirmSubscriptionAndSendProduct` to a new service, for example
   `FreeProductSubscriptionService`. The controller only reads the request and shows the page.
3. New order of steps after the click: check of the link, MailerLite, then in one transaction user, order, consent, library, `SHIPPED` and the
   e-mail series. A repeated click on the same link changes nothing and sends nothing.
4. New address of the confirmation: `/produkt/{slug}/potvrdit` (`GET` shows the button, `POST` confirms). `/produkt/{slug}/odeslano` without
   parameters stays the final page, with `email` it is an old link.
5. `UserSubscriptionService.createOrUpdateUserWithOrderAndConsent` is also used by `PaidProductController`. Paid orders must not change. Today it
   renews the consent and so ends consents from other places. The free e-book must use `giveConsentOnce`.
6. Migration with the next free number: e-mail template `free-product-confirmation` and localisations `free-product.confirmation.*`, the same rows in
   `insert_config.sql` and `insert_localisation.sql`. Also `users.login` and `users.email` to `VARCHAR(254)` and `./gradlew jooqCodegen`.
7. Stop using `products.confirmation_mailing_group_id` and remove the field from the product form. Drop the column only in a later release
   (rules in `docs/database/migrations.md`).

Files: `web/FreeProductController.kt`, a new service, `common/authcode/*`, `users/service/UserSubscriptionService*.kt`, `products/admin/ProductForm.kt`
and its template, the SQL files above, `README.md`.

### Tests

- Shared service with a real database: new, repeated, expired and foreign link, limits, parallel clicks, a failed e-mail does not use up the limit,
  cleanup. The notify-me tests stay green.
- Local replacement of MailerLite (`MailerLiteMailingApiTest`): new, active, already in the group, unsubscribed, bounced and junk address.
- Newsletter: nothing goes to MailerLite before the click, nothing is saved when MailerLite refuses the address or fails.
- Free e-book: the same, and one user, one order and one consent after two clicks. A failure of the database after MailerLite ends with
  the button again and the next click finishes everything.
- A valid address with more than 64 characters works in both forms.
- Link of one form or product does not work for another one.
- Old links write nothing and send nothing by themselves.
- Error page 500 shows no text of an exception.
- Same texts in the migration and in the SQL files for a new installation.
- Whole flow in a browser with local replacements of Mailgun and MailerLite, 1366 and 390 px.

## What is needed from Radek

### Texts

1. E-mail for the free e-book: subject and body. The available variables will be the title of the product, the link and the sender.
2. E-mail for the newsletter: subject and body.
3. Short texts of the two confirmation pages: title, question, button, link not valid. The message for a refused address from PR 166 speaks about
   the page of the e-book, so the newsletter needs its own version.
4. One short text for people who open an old link.

The present texts of both e-mails are in MailerLite, Radek can start from them. No text goes live without his approval.

### MailerLite

Two automations that send the confirmation e-mails (start: a person is added to the confirmation group of the free e-book, or of the newsletter).
If more free e-books exist, each one can have its own group and automation. The automations of the final groups must stay on.

### Order at deploy

The new version adds nobody to the confirmation groups, so the old automation gets no new people after the deploy. This gives a safe order:

1. Radek approves the texts. They are in the migration, so they are ready at the start of the new version.
2. Deploy. The old automation is still **on**.
3. Test with an own test address: exactly one e-mail comes, from Mailgun, and after the click the person is in the final group.
4. Leave the old automation on for a few days. It is needed for a return to the old version and for people who are still in it.
5. When nobody waits in the automation, Radek switches it off.

If the automation is switched off before the deploy, visitors get no e-mail. If it stays on after the deploy, visitors still get only one e-mail,
because each request is processed either by the old version or by the new one. Only a person who sends the form both before and after
the deploy gets two e-mails.

After a return to the old version, links with a token do not work. These people must send the form again.

Both steps are repeated for pull request 2 with the automation of the free e-book.

## Old links in e-mails already sent

Links with only an e-mail address (`/news/confirm?email=...`, `/produkt/{slug}/odeslano?email=...`) have no end of validity.

Proposal: they do not confirm anything after the change. The page shows the form with the address filled in and a short text. One click sends our
new e-mail with a secret link, through the same reCAPTCHA and limits. So:

- a person who opens an old e-mail loses nothing and needs one more step,
- nobody can confirm a foreign address,
- opening of the link sends nothing by itself, so scanners do no harm,
- no end date and no later cleanup of the code is necessary.

Another possibility is to accept old links for some days after the deploy. It keeps the present weakness for that time, so it is not recommended.

Links for download in e-mails with the e-book (`/produkt/{slug}/download?email=...`) do not change.

## Risks

- **Delivery of our e-mail.** The confirmation goes from Mailgun instead of MailerLite. More e-mails go from our domain, and an e-mail in spam means a
  lost subscriber. Compare the number of confirmed requests before and after the deploy.
- **E-book e-mail earlier than our data.** MailerLite is called before the database. The download needs the user, order and consent. The gap is
  very short, but a failure of the database leaves a person with a link that does not work until the next click on the button.
- **One more click.** The page with the button can lower the number of confirmed people a little.
- **Change of a working notify-me form.** The shared service touches it. Its tests must pass without changes of their meaning.
- **Limits in memory.** The limit for an IP address is in the memory of one instance and starts again after a restart. It is enough for one instance.
- **People in one network.** More than 20 requests an hour from one IP address are refused, for example at a lecture.

## Open questions

1. What status does MailerLite give after `resubscribe: true`, mainly with double opt-in on in the account? The documentation does not say it.
   Radek can test it with an own test address.
2. Does a repeated adding to the final group start its automation again? It depends on the settings of the automation.
3. After a resubscribe, does the person also get e-mails of older groups?
4. How many automations send confirmation e-mails, and do they do anything else, for example reminders? A reminder would be lost.
5. What to do with addresses that are in the confirmation groups and never confirmed? Proposal: Radek deletes them in MailerLite after the change.
6. Should a person who already has the free e-book get it again after a new confirmed request? Today yes, the plan keeps it. Each new request also
   creates a new order, as today.
7. The download link has only the e-mail address too. Whoever knows an address of a reader can download the free e-book. It is not in this plan.
8. `users.login` with 32 characters also stops paid orders. Should this one change go live earlier, as a separate small fix?
