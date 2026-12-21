# Comgate online payments - setup and operation

Design and decisions: [payment-gateway-spec.md](payment-gateway-spec.md). Implementation steps: [payment-gateway-plan.md](payment-gateway-plan.md).

## 1. How it works

1. On the product order page (`/produkt/{slug}/objednavka`) the customer selects a payment method: card, bank button,
   Apple Pay, Google Pay (each only when enabled) or "bank transfer with invoice" (existing SimpleShop form).
2. For an online method the application creates the order (state `CREATED`) and a Comgate payment
   (`POST /v2.0/payment.json`), then redirects the customer to the hosted Comgate payment page.
   No card data goes through our server.
3. Comgate sends a push notification to `/api/payments/comgate/notification`. The application accepts it only from
   Comgate IP addresses and with the correct merchant id and secret, then asks Comgate for the real status
   (`GET /v2.0/payment/transId/{transId}.json`). Only a verified `PAID` with matching amount, currency, order number and
   test flag marks the order `PAID` and starts the existing paid flow (e-mail, member section access, MailerLite, workflows).
   A repeated notification changes nothing and sends no e-mail.
4. The customer returns to `/platba/vysledek`. The page shows the status verified on the server (never from the URL).
5. In administration (order detail) the admin sees all payment attempts, can check the status and refund the full amount.

## 2. Setup in the Comgate Client Portal (https://portal.comgate.cz/)

Names of the portal sections are taken from the Comgate docs (https://apidoc.comgate.cz/en/zabezpeceni and
https://apidoc.comgate.cz/en/push-notifikace).

1. **Shop connection credentials.** Services -> Checkouts -> your checkout -> tab "Shop connection" -> connection detail.
   Copy "Merchant ID" and "Secret". The connection must allow payment creation by API (REST/POST).
   Never put the values into the repository, the DB `config` table, e-mails or tickets.
2. **Allowed IP addresses** (shop connection edit form, button "Add IP address"): add `0.0.0.0/0` with the note
   "Heroku - dynamic outbound IPs".
   - Decision (2026-12-21): no paid static IP add-on. Comgate docs call `0.0.0.0/0` risky: whoever steals the merchant
     id and secret can call the API from anywhere. Compensating controls: secret only in Heroku config vars,
     constant-time checks, every payment verified by the status API, refunds only from the admin UI.
   - When the hosting gets static outbound IPs, replace `0.0.0.0/0` with them.
3. **Redirect URLs** (shop connection edit form, section "Redirect URLs"):
   - Result URL (push notifications): `https://www.vysnenezdravi.cz/api/payments/comgate/notification`
   - Paid / Cancelled / Pending URL: `https://www.vysnenezdravi.cz/platba/vysledek?id=${id}&refId=${refId}`
     (the application also sends these URLs with every payment; the portal values are a fallback).
4. **E-mail for e-shop connection errors** (checkout detail, tab "Detail"): Radek's e-mail. Comgate sends there an alert
   when notifications fail repeatedly (it retries up to 1,000 times).
5. **Payment methods**: enable card payments (`CARD_CZ_COMGATE` or `CARD_CZ_CSOB_2`; Apple Pay / Google Pay need one of
   them) and the bank buttons. Apple Pay / Google Pay work only after Comgate puts the shop into production.

## 3. Application configuration

### 3.1 Secrets (environment variables)

Heroku (one command each):

```bash
heroku config:set COMGATE_MERCHANT_ID=<merchant id> -a <heroku app>
heroku config:set COMGATE_SECRET=<secret> -a <heroku app>
```

Locally: export the same variables in the shell, or set `artbeams.payments.comgate.merchant-id` / `.secret` in the
git-ignored `application-local.yml`. Use a test shop connection only.

### 3.2 Database

Apply the migration once: `src/main/resources/sql/migrations/payments_table.sql` (table `payments`, columns
`orders.payment_provider`, `orders.payment_reference`, default config entries).

### 3.3 Config entries (`config` table, editable in administration)

| Key                                     | Default                              | Meaning                                                  |
|-----------------------------------------|--------------------------------------|----------------------------------------------------------|
| `payments.comgate.enabled`              | `false`                              | Offer Comgate at checkout                                |
| `payments.comgate.test`                 | `true`                               | Create test payments (no money moves)                    |
| `payments.comgate.methods`              | `ONLINE_CARD,ONLINE_BANK`            | Offered methods in display order; also `APPLE_PAY`, `GOOGLE_PAY` |
| `payments.comgate.expirationTime`       | (empty = portal setting)             | Payment expiration, `30m` to `7d`, e.g. `2d`             |
| `payments.comgate.apiBaseUrl`           | `https://payments.comgate.cz`        | API base URL (only for a local mock server)              |
| `payments.comgate.notificationIpCheck`  | `true`                               | Accept notifications only from Comgate IPs               |
| `payments.comgate.notificationIpRanges` | (empty)                              | Extra allowed notification sources (local mock only)     |
| `payments.comgate.ipListUrl`            | `https://payments.comgate.cz/ips-v4` | List of Comgate notification IP ranges                   |
| `payments.simpleshop.enabled`           | `true`                               | Offer "bank transfer with invoice" (SimpleShop)          |
| `web.baseUrl`                           | (existing)                           | Must be `https://www.vysnenezdravi.cz` (return URLs)     |

After a change of the `config` table reload the configuration in administration (or restart the application).

`application-prod.yml` sets `server.forward-headers-strategy: native`, so the notification source IP is taken from the
Heroku router correctly. If all notifications are rejected with 403, see "Troubleshooting".

## 4. Rollout

1. Deploy with `payments.comgate.enabled=false` (no visible change). Apply the migration.
2. Set the env vars (3.1) and the portal (section 2).
3. Set `payments.comgate.test=true` and `payments.comgate.enabled=true`. Do the test procedure (section 5) on production.
4. When Comgate confirms the production launch of the shop, set `payments.comgate.test=false`. Watch "System events" in
   administration for `PAYMENT_*` events during the first week.

## 5. Test procedure (no real money)

Use only test mode (`payments.comgate.test=true`). Test payments are created with `"test": true`; on the test payment page
Comgate lets you choose the result. Never pay a production payment for testing.

1. Open a paid product order page, select "Platební karta online", fill e-mail, name, terms, submit.
2. On the Comgate test page choose a successful payment. You return to `/platba/vysledek` with "Děkujeme, platba proběhla".
3. Check: order is `PAID` with payment method "Platební karta online", the access e-mail came exactly once, the product is
   in the member section. In admin order detail the payment shows `PAID` with the `TEST` badge.
4. Repeat with a cancelled payment: the result page shows "Platba neproběhla" with "Zaplatit znovu"; the order stays `CREATED`.
5. Refund: admin order detail -> "Refund full amount". Test payments are refunded with a test refund (`"test": true`), no
   money moves. Order becomes `REFUNDED`.
6. Admin "Check status" re-verifies a payment on demand.

Automated tests use a mock Comgate server (OkHttp MockWebServer) and never call Comgate:
`./gradlew test --tests "org.xbery.artbeams.payments.*"`.

## 6. Security notes

- Rotate the secret in the portal after any suspicion (leak, unknown refunds, `PAYMENT_NOTIFICATION_REJECTED` events with
  a valid Comgate IP), then update `COMGATE_SECRET` on Heroku.
- Logs never contain the secret, the Authorization header, the notification body or payer account data.
- The application never marks an order paid from a notification or a return URL alone.

## 7. Troubleshooting

| Symptom                                                    | Check                                                                     |
|------------------------------------------------------------|---------------------------------------------------------------------------|
| No payment options on the order page                       | `payments.comgate.enabled`, env vars set (error in log at first request)  |
| "Platbu se teď nepodařilo založit"                          | System event `PAYMENT_CREATE_FAILED` with the Comgate code (e.g. 1301 unknown e-shop, 1308 method not allowed, 1309 incorrect amount) |
| Notifications rejected with 403                            | System event `PAYMENT_NOTIFICATION_REJECTED` shows the source IP; check `server.forward-headers-strategy` and the Comgate IP list |
| Notifications answered 503                                 | Comgate IP list not reachable or status API timeout; Comgate repeats the notification |
| `PAYMENT_VERIFICATION_MISMATCH`                            | Amount / order number / test flag differs - possible tampering, do not deliver manually without checking the portal |
| `PAYMENT_DUPLICATE`                                        | Order was already paid by another payment - refund the duplicate in admin |

## 8. Adding Stripe later

See spec section 12. In short: add `payments.stripe.StripeGateway : PaymentGateway` (Checkout Session = hosted page),
a `StripeStatusMapper`, a notification controller at `/api/payments/stripe/notification` (verify `Stripe-Signature`)
calling `PaymentVerificationService`, config keys `payments.stripe.*` and env secrets `STRIPE_SECRET_KEY`,
`STRIPE_WEBHOOK_SECRET`. Checkout, return page, admin and tables stay the same.

## 9. Comgate documentation used

- REST API v2.0 (create, status, refund, cancel, methods): https://apidoc.comgate.cz/en/api/rest/ ,
  OpenAPI: https://apidoc.comgate.cz/en_v2.yaml
- Push notifications: https://apidoc.comgate.cz/en/push-notifikace
- Payment statuses: https://apidoc.comgate.cz/en/stavy-plateb
- Security, IP whitelist, Comgate IP ranges: https://apidoc.comgate.cz/en/zabezpeceni
- Payment process and return URLs: https://apidoc.comgate.cz/en/prubeh-platby
- Payment methods and method groups: https://apidoc.comgate.cz/en/metody-platebni-brany
- Apple Pay and Google Pay: https://apidoc.comgate.cz/en/applepay-a-googlepay
