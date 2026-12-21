# Payment gateway abstraction and Comgate integration - specification

> **Parked (2026-12-21):** possible future option if artbeams leaves SimpleShop. Not planned to merge now.
> Card payments go through Comgate inside SimpleShop instead. Steps 1-10 are done; step 11 (local browser E2E) and
> step 12 (review, ready) were stopped.

Status: parked (see note above). Author: Radek Beran (prepared with Claude Code). Date: 2026-12-21.

Related: implementation plan [payment-gateway-plan.md](payment-gateway-plan.md), operator guide [COMGATE.md](COMGATE.md).

## 1. Goals

1. A provider-neutral payment gateway abstraction. Comgate is the first implementation. Stripe can be added later
   without changes to the checkout, order or notification logic.
2. At checkout of a paid product, the customer selects the payment method. Only enabled methods are shown.
3. A Comgate implementation that is valid against the official REST API v2.0 docs (https://apidoc.comgate.cz/en/api/rest/).
4. An order becomes PAID only after a server-side verified payment status. The existing paid flow is reused
   (`OrderService` payment confirmation: e-mails, library access, mailing groups, e-mail workflows).
5. Tests cost no real money: unit tests, integration tests against a mock Comgate server, Comgate test mode for manual checks.

## 2. Scope

In scope:

- Domain model: payment method, payment status, payment provider, payment (attempt) with provider transaction reference.
- `PaymentGateway` interface and `PaymentGatewayRegistry`.
- Comgate: create payment, get payment status, push notification, full refund, cancel of a pending payment.
- Public checkout form with payment method selection on the product order page.
- Return page after the payment gateway (shows the server-verified status).
- Admin: payment attempts on the order detail, full refund through the gateway, manual "check status".
- Docs: `docs/payments/COMGATE.md` (setup in the Comgate client portal, config keys, test vs production, how to add Stripe).

Out of scope (possible later work):

- Partial refunds, pre-authorization capture (`capturePreauth`), recurring payments, iframe / Checkout SDK, native
  Apple Pay / Google Pay buttons (we use the documented `APPLEPAY_REDIRECT` / `GOOGLEPAY_REDIRECT` redirect methods).
- Stripe implementation (only the extension path is described, section 12).
- Shopping cart with more products. One order = one product (as today).
- Invoices. SimpleShop stays the invoicing system for its own flow. Extension point for invoicing of gateway payments:
  section 6.7.

## 3. Dependency on the "payment gaps" PR

Another PR (branch `beranradek/fix-simpleshop-payment-gaps`) adds:

- `orders.domain.PaymentMethod` enum (`SIMPLESHOP`, `BANK_TRANSFER`, `ADMIN_MANUAL`, `FREE`) stored in `orders.payment_method`.
- `OrderService.confirmPayment(orderId, paymentMethod): PaymentConfirmationResult` - idempotent compare-and-set
  (`CREATED|CONFIRMED|CANCELLED -> PAID` once; repeated call returns `ALREADY_PAID` and sends no e-mails).
- `OrderState.isPayable()`, `OrderRepository.findByOrderNumber`.

This feature is built on top of that PR (rebase onto it, or onto `master` after its merge). It reuses these types and adds
values to `PaymentMethod`. It does not change the SimpleShop callback code.

## 4. Domain model

New feature package `org.xbery.artbeams.payments` (`domain`, `gateway`, `repository`, `service`, `controller`, `admin`)
and provider sub-package `org.xbery.artbeams.payments.comgate`.

### 4.1 PaymentMethod (extended, `orders.domain.PaymentMethod`)

What the customer selected / what was used. Provider-neutral. New values:

| Value              | Meaning                                                  |
|--------------------|----------------------------------------------------------|
| `ONLINE_CARD`      | Online card payment on a hosted gateway page             |
| `ONLINE_BANK`      | Online bank button (fast bank transfer via the gateway)  |
| `APPLE_PAY`        | Apple Pay on a hosted gateway page                       |
| `GOOGLE_PAY`       | Google Pay on a hosted gateway page                      |

Existing values stay (`SIMPLESHOP`, `BANK_TRANSFER`, `ADMIN_MANUAL`, `FREE`). `payment_method` is `VARCHAR(32)`: all fit.

### 4.2 PaymentProvider (`payments.domain.PaymentProvider`)

`COMGATE` (now), `STRIPE` (later). Stored as text.

### 4.3 PaymentStatus (`payments.domain.PaymentStatus`)

Status of one payment attempt in our system:

| Status       | Terminal | Meaning                                                                        |
|--------------|----------|--------------------------------------------------------------------------------|
| `CREATED`    | no       | Local record exists, provider call not finished yet                            |
| `PENDING`    | no       | Provider created the payment; the result is not known                           |
| `AUTHORIZED` | no       | Funds are reserved (pre-authorization). Not used by our checkout now            |
| `PAID`       | yes*     | Provider confirmed the payment (verified server-side)                           |
| `CANCELLED`  | yes      | Payment was not completed (payer cancel, expiry, rejection, merchant cancel)   |
| `REFUNDED`   | yes      | Full refund accepted by the provider                                            |
| `FAILED`     | yes      | Provider call to create the payment failed; the payer was never redirected     |

\* `PAID` can only go to `REFUNDED`.

Allowed transitions (all others are ignored and logged):

```
CREATED -> PENDING | FAILED
PENDING -> AUTHORIZED | PAID | CANCELLED
AUTHORIZED -> PAID | CANCELLED
PAID -> REFUNDED
```

### 4.4 Payment (`payments.domain.Payment`, table `payments`)

One payment attempt of one order. An order can have more attempts (e.g. the first was cancelled and the customer tries again).

| Field                   | Type             | Notes                                                              |
|-------------------------|------------------|--------------------------------------------------------------------|
| `id`                    | VARCHAR(40)      | Asset id (common asset attributes: created, modified, ...)         |
| `order_id`              | VARCHAR(40)      | FK to `orders.id`, indexed                                         |
| `provider`              | VARCHAR(16)      | `PaymentProvider`                                                  |
| `method`                | VARCHAR(32)      | `PaymentMethod` selected by the customer; refined from the provider |
| `provider_reference`    | VARCHAR(64)      | Provider transaction id (Comgate `transId`), unique per provider   |
| `status`                | VARCHAR(16)      | `PaymentStatus`                                                    |
| `amount_minor`          | BIGINT           | Amount in minor units (haléře / cents)                             |
| `currency`              | VARCHAR(3)       | ISO 4217                                                           |
| `test`                  | BOOLEAN          | Created in provider test mode                                      |
| `redirect_url`          | TEXT             | Hosted payment page URL returned by the provider (kept unchanged)  |
| `provider_status`       | VARCHAR(32)      | Last raw provider status (diagnostics)                             |
| `error_reason`          | VARCHAR(64)      | Last provider error / rejection reason (e.g. `paymentErrorReason`) |
| `status_checked_time`   | TIMESTAMP        | Last server-side status verification                               |

Unique index `(provider, provider_reference)`. Index `order_id`, `status`.

The provider transaction reference is also stored on the order: new nullable columns `orders.payment_provider` (VARCHAR(16))
and `orders.payment_reference` (VARCHAR(64)), set to the reference of the latest attempt (written by `PaymentRepository`).
Admin order detail shows all attempts from `payments`, which keeps the full history. FK `payments.order_id` uses
`ON DELETE CASCADE`, so deleting an order in admin (existing behavior) keeps working.

### 4.5 Money

`MinorUnitAmount(value: Long, currency: String)`. Conversion from `Price` (BigDecimal): `price.movePointRight(2)` must be an
exact integer (`longValueExact()` after `stripTrailingZeros`), else the checkout fails with a validation error. Currency
exponent 2 is valid for all currencies we sell in (CZK, EUR). Other currencies are rejected at checkout (fail fast).

## 5. PaymentGateway contract

```kotlin
interface PaymentGateway {
    val provider: PaymentProvider
    fun isEnabled(): Boolean
    /** Methods offered at checkout (only when enabled). Order of the list = order on the page. */
    fun supportedMethods(): List<PaymentMethod>
    fun createPayment(request: CreatePaymentRequest): CreatedPayment
    fun getPaymentStatus(providerReference: String): ProviderPaymentState
    /** Parses and authenticates a notification. Returns the reference to verify; never the final status. */
    fun parseNotification(notification: IncomingNotification): NotificationReference
    fun refund(request: RefundPaymentRequest)
    fun cancelPayment(providerReference: String)
}
```

- `CreatePaymentRequest`: `orderId`, `orderNumber` (reference for the provider), `amount: MinorUnitAmount`, `label`
  (short product description), `productCode` (product slug), `method: PaymentMethod`, `customerEmail`, `customerFullName`,
  `returnUrls: ReturnUrls(paid, cancelled, pending)`, `language`, `country`.
- `CreatedPayment`: `providerReference`, `redirectUrl`, `test`.
- `ProviderPaymentState`: `providerReference`, `status: PaymentStatus` (already mapped), `rawStatus`, `amount`,
  `orderNumber` (provider `refId`), `test`, `usedMethod: PaymentMethod?`, `errorReason: String?`.
- `IncomingNotification`: `contentType`, `body` (raw bytes), `remoteAddress`.
- `NotificationReference`: `providerReference`.
- `RefundPaymentRequest`: `providerReference`, `amount`, `orderNumber`, `test` (test payments need a test refund).
- `refund` / `cancelPayment` return normally when the provider accepted the operation, otherwise they throw.
- Errors: `PaymentGatewayException(provider, code: String?, message, retryable: Boolean)`. Subtypes
  `PaymentGatewayAuthenticationException` (bad notification credentials) and `PaymentGatewayTimeoutException`.
  Messages never contain credentials.

`PaymentGatewayRegistry` (Spring component, collects all `PaymentGateway` beans):

- `enabledGateways()`, `require(provider)` (throws if missing or disabled),
- `checkoutOptions()`: list of `(provider, method)` from enabled gateways, plus `SIMPLESHOP` when the SimpleShop checkout is
  enabled. If two gateways offer the same method, the first configured provider wins (`payments.methodProviders` order).

## 6. Checkout and payment flow

### 6.1 Order page with payment method selection

`GET /produkt/{slug}/objednavka` renders the order article as today. When at least one gateway is enabled, the page also shows
a checkout form (macro `payments/checkoutForm.ftl` in `productArticle.ftl`):

- e-mail (prefilled for a logged-in user), full name (required by Comgate `fullName`), consent with terms (required),
  reCAPTCHA (existing `RecaptchaService`), CSRF token (existing Spring Security),
- radio list of enabled options: card, bank button, Apple Pay, Google Pay (each only when enabled), and
  "bank transfer with invoice (SimpleShop)" when `payments.simpleshop.enabled=true`,
- for the SimpleShop option the existing article body with the SimpleShop form is shown (no change of that flow).

When no gateway is enabled the page is unchanged (current behavior).

### 6.2 Start of an online payment

`POST /produkt/{slug}/objednavka/platba` (`PaymentCheckoutController` -> `CheckoutService`):

1. Validate input (e-mail format, name length, consent, reCAPTCHA, method is an enabled online option).
2. Create or update the user and create the order in state `CREATED` with the selected `PaymentMethod` (reuses
   `UserSubscriptionService.createOrUpdateUserWithOrderAndConsent`). Amount = server-side product price, never from the form.
3. Insert a `payments` row with status `CREATED`.
4. Call `gateway.createPayment`. On success: store `provider_reference`, `redirect_url`, status `PENDING`; set
   `orders.payment_provider` / `payment_reference`. Redirect the browser (HTTP 302/303) to `redirect_url` unchanged.
5. On a gateway error: status `FAILED` with the error code; show the order page with an error message and offer the other
   methods. No order e-mails are sent. The order stays `CREATED`.

Retry: `POST /platba/{orderNumber}/znovu` creates a new attempt for an unpaid order of the logged-in owner, or of the
browser that created it (order number kept in the HTTP session). Other requests get 404.

Return URLs are built from config `web.baseUrl` (never from the request `Host` header, which a client can forge).
The order page has no CSP header (SimpleShop embed); other pages allow `form-action https://*.comgate.cz`, because browsers
apply `form-action` also to the redirect after the retry form.

### 6.3 Return from the gateway (never trusted)

`GET /platba/vysledek?id={transId}&refId={orderNumber}` (`url_paid`, `url_cancelled`, `url_pending` use Comgate's
`${id}` and `${refId}` placeholders). The page:

1. Finds the payment by `(COMGATE, transId)`; unknown id -> neutral "payment not found" page (HTTP 404).
2. Verifies the status server-side with `getPaymentStatus` and applies it with the same idempotent logic as notifications
   (6.4). Query parameters are used only to find the record; their values never change state.
3. Shows: PAID -> thank-you text (e-mail with access is on the way), PENDING/AUTHORIZED -> "waiting for confirmation"
   with a refresh link, CANCELLED -> "payment did not succeed" with "try again" and other methods.

The page shows no product access and no personal data except the order number.

### 6.4 Notification (push) and status verification

`POST /api/payments/comgate/notification` (`/api/**` is already excluded from CSRF; no login).

1. Read the body (JSON for REST v2; `application/x-www-form-urlencoded` is also accepted, Comgate sends it for v1.0 payments).
2. Check the source IP: only Comgate IP ranges are accepted (8.1). Other source -> HTTP 403, warning log.
3. Authenticate: `merchant` equals the configured merchant id and `secret` equals the configured secret. Compare with
   `MessageDigest.isEqual` on UTF-8 bytes (constant time). Failure -> HTTP 403, warning log without the values.
4. Find the local payment by `transId`. Unknown -> HTTP 200 (stop Comgate retries) and an error system event
   `PAYMENT_NOTIFICATION_UNKNOWN_TRANSACTION`. Reason: we store `transId` before the payer is redirected, so a race is
   not possible; an unknown id means a foreign or forged transaction.
5. Ignore the `status` in the notification. Call the status API (`GET /v2.0/payment/transId/{transId}.json`) as the docs
   require (https://apidoc.comgate.cz/en/push-notifikace, "Secure Verification of Payment Status").
6. Cross-check the verified status against the local record: `transId`, `refId` = order number, `price` = `amount_minor`,
   `curr` = `currency`, `test` = configured test mode. A mismatch -> no state change, error system event, HTTP 200.
7. Apply the transition (`PaymentService.applyVerifiedState`):
   - payment row: compare-and-set `UPDATE payments SET status = :new WHERE id = :id AND status IN (:allowedPredecessors)`;
   - when the verified status is `PAID`: call `orderService.confirmPayment(orderId, method)` every time. It is idempotent
     (order compare-and-set), so a repeated push or a parallel return page do not resend e-mails. Reason: if an earlier
     run updated the payment but failed before the order update, the next push repairs the order.
   - `CANCELLED`: the order stays `CREATED` (the customer can retry or pay otherwise). No e-mail.
8. Respond HTTP 200 with an empty body after successful processing. A technical error (status API timeout, DB error)
   -> HTTP 503, so Comgate repeats the notification (docs: up to 1,000 attempts).

### 6.5 Order state machine (summary)

```
            checkout (online)             verified PAID             admin refund (gateway OK)
CREATED  ---------------------> CREATED  ---------------> PAID  -------------------------> REFUNDED
            payment PENDING                (confirmPayment)            (markOrderRefunded)
```

- Payment `CANCELLED` keeps the order `CREATED`; a new attempt or another method can follow.
- An order already `PAID` by another method: a later verified Comgate `PAID` returns `ALREADY_PAID`; it is logged as an
  error system event `PAYMENT_DUPLICATE` so the admin can refund the second payment manually.
- An order `REFUNDED`/`RETURNED`: `confirmPayment` returns `NOT_PAYABLE`; logged as an error system event.

### 6.6 Refund and cancel (admin)

Admin order detail lists payment attempts. For a `PAID` Comgate attempt of a `PAID` order: button "Refund through Comgate"
(full amount, confirmation dialog). `PaymentService.refund`:

1. Call `gateway.refund(transId, amount_minor, orderNumber)`.
2. On success: payment `PAID -> REFUNDED`, `orderService.markOrderRefunded(orderId)`. Activity log entry.
3. On an error: show the mapped error (e.g. 1402 "refund amount higher than allowed"). Nothing changes.

The existing refund request workflow (`refunds` package) is not changed. The admin can use the button while resolving a request.

When the admin sets an order to `CANCELLED`, `PENDING` attempts are cancelled best-effort through `gateway.cancelPayment`
(Comgate allows cancel only in PENDING; code 1400 is logged, not shown as an error).

### 6.7 Extension point for invoicing

After a verified gateway payment confirms an order (`confirmPayment` returns `CONFIRMED`), `PaymentService` publishes the
Spring application event `GatewayPaymentConfirmedEvent(orderId, orderNumber, paymentId, provider, providerReference,
method, amount, test)`. No listener exists in this PR. A future invoicing module (SimpleShop API or another system)
adds an `@EventListener` (preferably `@TransactionalEventListener` / async with its own retry) without changes in the
payment code. The event is published only once per order (not for `ALREADY_PAID`).

## 7. Comgate mapping

API base URL: `https://payments.comgate.cz` (configurable for the mock server). Protocol: REST v2.0, JSON
(https://apidoc.comgate.cz/en/api/rest/; machine-readable spec https://apidoc.comgate.cz/en_v2.yaml).
Authentication: header `Authorization: Basic base64(merchant:secret)` (https://apidoc.comgate.cz/en/zabezpeceni,
"Authentication to the API"). Every request uses HTTPS.

### 7.1 Used API methods

| Use                 | Method and path                                  | Doc link                                                              |
|---------------------|--------------------------------------------------|-----------------------------------------------------------------------|
| Create payment      | `POST /v2.0/payment.json`                        | https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-create          |
| Payment status      | `GET /v2.0/payment/transId/{transId}.json`       | https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-status          |
| Refund              | `POST /v2.0/refund.json`                         | https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-refund          |
| Cancel payment      | `DELETE /v2.0/payment/transId/{transId}.json`    | https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-cancel          |
| Push notification   | Comgate -> our `POST` endpoint, JSON             | https://apidoc.comgate.cz/en/push-notifikace                          |

Not used now: `GET /v2.0/method.json` (https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-methods). We use fixed method
groups; dynamic method lists can be added later.

### 7.2 Data types (Kotlin classes in `payments.comgate.api`)

`ComgateCreatePaymentRequest` (JSON body of create). Fields we send:

| Field                | Type    | Value / rule from the docs                                                                          |
|----------------------|---------|-----------------------------------------------------------------------------------------------------|
| `test`               | boolean | `payments.comgate.test`                                                                              |
| `country`            | string  | `CZ` (default of Comgate, sent explicitly)                                                           |
| `price`              | int32   | Minor units. Min 1 CZK (100) / 0.1 EUR (10); max 1,000,000 CZK / 40,000 EUR. Checked before the call |
| `curr`               | string  | `CZK` or `EUR` (ISO 4217)                                                                            |
| `label`              | string  | 1-16 characters: product title shortened to 16 code points (fallback: order number)                 |
| `refId`              | string  | Order number                                                                                         |
| `method`             | string  | From the selected method, see 7.3                                                                    |
| `email`              | string  | Customer e-mail (one of email/phone is required; we always send email)                               |
| `fullName`           | string  | Customer full name (required)                                                                        |
| `name`               | string  | Product slug (product identifier in Comgate statistics)                                              |
| `lang`               | string  | `cs`                                                                                                 |
| `category`           | string  | `OTHER` (digital goods / services)                                                                    |
| `delivery`           | string  | `ELECTRONIC_DELIVERY`                                                                                |
| `url_paid`, `url_cancelled`, `url_pending` | string | `{baseUrl}/platba/vysledek?id=${id}&refId=${refId}`                                  |
| `expirationTime`     | string  | Optional config, e.g. `2d`; allowed 30m to 7d (validated at startup)                                 |

`ComgateCreatePaymentResponse`: `code` (int), `message`, `transId`, `redirect`. HTTP 201 (and 200) with `code = 0` = success.

`ComgatePaymentStatusResponse`: `code`, `message`, and for `code = 0`: `test` (string "true"/"false"), `price` (string,
minor units), `curr`, `label`, `refId`, `method`, `email`, `transId`, `status`, `payerName`, `payerAcc`, `fee`, `vs`,
`paymentErrorReason`, `subPaymentStatus`. Unknown fields are ignored (the docs say extra fields can be returned).
`payerName`, `payerAcc`, `email` are never logged.

`ComgateRefundRequest`: `transId`, `amount` (int32, minor units), `test`, `refId`. Response `ComgateResultResponse`
(`code`, `message`).

Cancel response: `ComgateResultResponse`.

`ComgatePushNotification`: `transId`, `merchant`, `test`, `price`, `curr`, `label`, `refId`, `method`, `email`, `secret`,
`status`, `fullName` / `full_name` and the other optional fields of https://apidoc.comgate.cz/en/push-notifikace
("Push Notification Parameters"). Only `merchant`, `secret`, `transId` are used.

### 7.3 Payment method mapping (our -> Comgate `method`)

From https://apidoc.comgate.cz/en/metody-platebni-brany ("Groups of methods") and https://apidoc.comgate.cz/en/applepay-a-googlepay:

| PaymentMethod | Comgate `method`      |
|---------------|-----------------------|
| `ONLINE_CARD` | `CARD_ALL`            |
| `ONLINE_BANK` | `BANK_ONLY`           |
| `APPLE_PAY`   | `APPLEPAY_REDIRECT`   |
| `GOOGLE_PAY`  | `GOOGLEPAY_REDIRECT`  |

Used method from the status response (`method`) refines the stored method: prefix `CARD_` -> `ONLINE_CARD`, `BANK_` ->
`ONLINE_BANK`, `APPLEPAY` -> `APPLE_PAY`, `GOOGLEPAY` -> `GOOGLE_PAY`, other -> keep the selected method.
Apple Pay / Google Pay need the card method `CARD_CZ_COMGATE` or `CARD_CZ_CSOB_2` active on the shop. When the device does
not support them, Comgate shows the card form (docs). The option labels say this.

### 7.4 Status mapping (Comgate -> PaymentStatus)

From https://apidoc.comgate.cz/en/stavy-plateb and the `status` field of the status method:

| Comgate `status` | PaymentStatus | Note                                               |
|------------------|---------------|----------------------------------------------------|
| `PENDING`        | `PENDING`     | Not final                                          |
| `AUTHORIZED`     | `AUTHORIZED`  | Not final; we do not use preauth, logged as warning |
| `PAID`           | `PAID`        | Final; the only state that releases the product   |
| `CANCELLED`      | `CANCELLED`   | Final                                              |
| other / missing  | error         | `PaymentGatewayException` (no state change)        |

`REFUNDED` is set only by our refund call (Comgate status has no refund value).

### 7.5 Error codes

Return codes are documented per method (create: 0, 1100, 1102, 1103, 1104, 1107, 1200, 1301, 1303-1306, 1308-1311, 1316,
1317, 1319, 1399, 1400, 1500; status: 0, 1100, 1200, 1400, 1500; refund: 0, 1100, 1200, 1400, 1401, 1402, 1500;
cancel: 0, 1400). `ComgateResultCode` enum holds all of them with the doc text. Rules:

- `code != 0` -> `ComgateApiException(code, message)`; `retryable = code in {1100, 1200, 1399, 1500}`.
- HTTP 400/403/405 -> non-retryable; HTTP 5xx -> retryable; HTTP 204 -> error "no content".
- Connect / read timeout -> `PaymentGatewayTimeoutException` (retryable). Timeouts: connect 5 s, request 15 s (config).
- No automatic retry of `create` or `refund` (risk of a duplicate payment or refund). The user / admin can try again.
  Status calls are repeated by Comgate's notification retries.
- Customer sees a generic Czech message; the admin sees the code and the doc text.

## 8. Security

- Hosted Comgate payment page; no card data touches our server (no PCI scope beyond SAQ A).
- Order is PAID only after `getPaymentStatus` returns `PAID` and the amount, currency, order number and test flag match.
- Return URL parameters and notification `status` never change state by themselves.
- Constant-time compare of `merchant` and `secret` in notifications.
- Idempotent transitions: payment compare-and-set + idempotent `confirmPayment`. Repeated push sends no e-mails.
- Credentials (`COMGATE_MERCHANT_ID`, `COMGATE_SECRET`) only from environment variables (Heroku config vars, local
  `application-local.yml` which is git-ignored). Not in the DB config table, not in the repo, not in logs.
  `ComgateCredentials.toString()` masks values; the `Authorization` header is never logged; request/response logging
  logs only `transId`, `refId`, `code`, `status`.
- The secret is also in the notification body: the raw body is never logged.
- Checkout form: CSRF token, reCAPTCHA, server-side price, input length limits. The return page is read-only.
- Comgate API IP whitelist (portal, "Allowed IP addresses"): Heroku outbound IPs are dynamic and Radek decided not to buy a
  static IP add-on. The whitelist is set to `0.0.0.0/0`; the docs call this risky
  (https://apidoc.comgate.cz/en/zabezpeceni, "Whitelist"). Accepted risk: anybody who steals the merchant id and secret can
  call the API (create payments, refunds) from any IP. Compensating controls:
  - the secret is only in env config (Heroku config vars), never in the repo, DB, logs or error messages;
  - constant-time comparison of merchant and secret in notifications;
  - an order is never paid from a notification or return URL alone - always verified by the status API + cross-checks;
  - refunds are only possible from the admin UI (ADMIN role, CSRF) and are logged in the activity log;
  - Comgate e-mails about connection errors go to Radek; Radek rotates the secret in the portal after any suspicion
    (procedure in COMGATE.md);
  - when the hosting gets static outbound IPs, the whitelist is narrowed (COMGATE.md).

### 8.1 Notification source IP allow-list

Push notifications are accepted only from Comgate IP ranges (https://apidoc.comgate.cz/en/zabezpeceni, "Comgate IP
ranges": the list at `payments.comgate.cz/ips-v4` is only used for push notifications; loading it once a day is enough).

- `ComgateIpAllowList` loads `https://payments.comgate.cz/ips-v4` (HTTPS; the plain HTTP URL returns 403) at first use and
  then once per 24 hours. Format: one IPv4 address or CIDR range per line. Invalid lines are ignored and logged.
- If a refresh fails, the last loaded list stays. If no list was ever loaded, notifications are rejected with HTTP 503
  (fail closed; Comgate repeats the notification) and the load is tried again at most once per minute.
- Optional config `payments.comgate.notificationIpRanges` (comma-separated) adds static ranges (e.g. for a local mock).
  `payments.comgate.notificationIpCheck=false` turns the check off (only for local development).
- Client IP: `request.remoteAddr`, as everywhere else in the application. In production the Spring Boot
  `server.forward-headers-strategy: native` (set explicitly in `application-prod.yml`; also the Heroku default) makes Tomcat
  `RemoteIpValve` resolve the client from `X-Forwarded-For`: it walks the header from the right and trusts only internal
  proxy addresses (10/8, 172.16/12, 192.168/16, 127/8, ...). The right-most entry is appended by the Heroku router, so a
  forged header from the client cannot pass. Reason for not parsing `X-Forwarded-For` in our code: the valve removes the
  entries it consumed, so own parsing would read client-controlled entries.
- A rejected notification logs the source address and creates a `PAYMENT_NOTIFICATION_REJECTED` system event, so a wrong
  proxy setup is visible. The return page verification still completes payments in that case.

## 9. Configuration

Non-secret settings in the existing DB `config` table (`AppConfig`, editable in admin):

| Key                                  | Default                        | Meaning                                                |
|--------------------------------------|--------------------------------|--------------------------------------------------------|
| `payments.comgate.enabled`           | `false`                        | Show Comgate options at checkout, accept notifications |
| `payments.comgate.test`              | `true`                         | Create payments in test mode (`test: true`)            |
| `payments.comgate.methods`           | `ONLINE_CARD,ONLINE_BANK`      | Offered methods, in display order                      |
| `payments.comgate.apiBaseUrl`        | `https://payments.comgate.cz`  | API base URL (mock server in tests)                    |
| `payments.comgate.expirationTime`    | (empty = portal setting)       | Payment expiration, e.g. `2d`                          |
| `payments.simpleshop.enabled`        | `true`                         | Offer SimpleShop (bank transfer with invoice) option   |
| `payments.methodProviders`           | `COMGATE`                      | Provider priority when more gateways offer one method  |
| `payments.comgate.notificationIpCheck` | `true`                       | Accept push notifications only from Comgate IPs        |
| `payments.comgate.notificationIpRanges` | (empty)                     | Extra allowed notification source ranges              |
| `payments.comgate.ipListUrl`         | `https://payments.comgate.cz/ips-v4` | Source of Comgate notification IP ranges       |

Secrets from Spring properties bound to environment variables:

```yaml
artbeams.payments.comgate.merchant-id: ${COMGATE_MERCHANT_ID:}
artbeams.payments.comgate.secret: ${COMGATE_SECRET:}
```

If `payments.comgate.enabled=true` but credentials are missing, the gateway reports itself disabled and logs one error at
startup (fail safe: no Comgate options at checkout).

## 10. Error handling and observability

- `SystemEventLogService` events: `PAYMENT_CREATE_FAILED`, `PAYMENT_NOTIFICATION_REJECTED`,
  `PAYMENT_NOTIFICATION_UNKNOWN_TRANSACTION`, `PAYMENT_VERIFICATION_MISMATCH`, `PAYMENT_DUPLICATE`, `PAYMENT_REFUND_FAILED`.
- Activity log: `PAYMENT_CONFIRMED` (existing, by `confirmPayment`), new `PAYMENT_REFUNDED`.
- Logs contain order number, payment id, `transId`, status, Comgate code; never credentials, e-mails, payer account data.

## 11. Testing strategy (no real money)

- Unit tests (Kotest + MockK): status mapping for every documented state, method mapping, minor unit conversion,
  label shortening, result code mapping, constant-time credential check, transition rules, `PaymentService` flows
  (paid once, repeated, mismatch, unknown, cancelled, refund success / error).
- Integration tests of `ComgateApiClient` and the notification endpoint against a mock Comgate server
  (OkHttp `MockWebServer`, test dependency only): request path, method, `Authorization` header, JSON body fields; responses
  for code 0 and every documented error code group; HTTP 400/403/500/204; read timeout.
- Controller tests (MockMvc, standalone): notification valid / invalid secret / unknown transaction / repeated push
  (e-mail sent once), return page never changes state from query parameters.
- Manual end-to-end check: local app with `payments.comgate.apiBaseUrl` pointing to a small mock server, browser checkout
  flow. With real test credentials: `payments.comgate.test=true`, Comgate test payments only (the test gateway lets the
  tester choose the result). Never a production payment.

## 12. Adding Stripe later

1. Add `STRIPE` in `PaymentProvider` (already present) and a `payments.stripe` package with `StripeGateway :
   PaymentGateway` (Stripe Checkout Session = hosted page; `createPayment` -> Checkout Session URL, `getPaymentStatus` ->
   retrieve Session / PaymentIntent, `parseNotification` -> verify `Stripe-Signature` with the webhook secret, `refund` ->
   Refunds API, `cancelPayment` -> expire Session).
2. Map Stripe states to `PaymentStatus` in a `StripeStatusMapper` (e.g. `payment_status=paid` -> `PAID`,
   session `expired` -> `CANCELLED`).
3. Add a notification endpoint `/api/payments/stripe/notification` that calls the same `PaymentService` methods.
4. Add config keys `payments.stripe.*` and env secrets `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`.
No change in checkout, return page, order logic or tables.

## 13. Open questions

Decided by Radek (2026-12-21):

- Q1: No static IP add-on. Comgate API whitelist `0.0.0.0/0` with the compensating controls of section 8.
- Q2: Credentials in env vars (`COMGATE_MERCHANT_ID`, `COMGATE_SECRET`).
- Q3: Launch with card + bank buttons; Apple Pay / Google Pay after Comgate production activation.
- Q5: Notifications only from Comgate IPs (section 8.1).

Open:

- Q4: Invoices for gateway payments (SimpleShop or another system). Out of this PR; extension point in section 6.7.
