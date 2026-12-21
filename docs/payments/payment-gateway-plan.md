# Payment gateway abstraction and Comgate - implementation plan

> **Parked (2026-12-21):** possible future option if artbeams leaves SimpleShop. Not planned to merge now.
> Card payments go through Comgate inside SimpleShop instead. Steps 1-10 are done; step 11 (local browser E2E) and
> step 12 (review, ready) were stopped.

Spec: [payment-gateway-spec.md](payment-gateway-spec.md). Each step is small, compiles, and has its own tests.
Run only targeted tests per step (low-RAM machine). Check that no Gradle/Java process is left after each run.
Mark a step `[x]` when its code and tests are done. If a step shows the spec is wrong, update the spec first.

## Step 0 - Base branch

- [x] Rebase onto the "payment gaps" PR branch (or `master` after its merge). Confirm `PaymentMethod`,
      `PaymentConfirmationResult`, `OrderService.confirmPayment` exist.
- Verification: `./gradlew compileKotlin`.

## Step 1 - Domain types

- [x] `orders/domain/PaymentMethod.kt`: add `ONLINE_CARD`, `ONLINE_BANK`, `APPLE_PAY`, `GOOGLE_PAY` with Czech labels.
- [x] `payments/domain/PaymentProvider.kt`, `PaymentStatus.kt` (with `canTransitionTo` and `allowedPredecessors`),
      `MinorUnitAmount.kt` (from `Price`, validation), `Payment.kt`.
- [x] `payments/gateway/` value types: `CreatePaymentRequest`, `ReturnUrls`, `CreatedPayment`, `ProviderPaymentState`,
      `IncomingNotification`, `NotificationReference`, `RefundPaymentRequest`, `RefundResult`, `CancelResult`,
      `PaymentGatewayException` (+ `...AuthenticationException`, `...TimeoutException`).
- Tests: `PaymentStatusTest` (every allowed and forbidden transition), `MinorUnitAmountTest` (199.00 CZK -> 19900,
  199.5 -> 19950, 0.001 -> error, unsupported currency -> error).

## Step 2 - Gateway interface and registry

- [x] `payments/gateway/PaymentGateway.kt`, `PaymentGatewayRegistry.kt`, `CheckoutOption.kt`.
- [x] `payments/config/PaymentsConfig.kt` (AppConfig keys `payments.simpleshop.enabled`, `payments.methodProviders`).
- Tests: `PaymentGatewayRegistryTest` (only enabled gateways; method order; SimpleShop option on/off; `require` of a disabled
  provider fails; duplicate method -> provider priority).

## Step 3 - Persistence

- [x] `create_tables.sql`: table `payments`, columns `orders.payment_provider`, `orders.payment_reference`.
- [x] Migration `sql/migrations/payments_table.sql` (`IF NOT EXISTS`).
- [x] `./gradlew jooqCodegen`.
- [x] `payments/repository/PaymentRepository.kt` + `PaymentMapper`, `PaymentUnmapper`: `create`, `findByProviderReference`,
      `findByOrderId`, `setProviderReference`, `compareAndSetStatus(id, newStatus, allowedFrom)`, `recordCheck(...)`.
- [x] `PaymentRepository.updateOrderPaymentReference(orderId, provider, reference)` (payments feature owns these order
      columns; `Order`/`OrderInfo` stay unchanged to avoid churn in the order domain; admin reads attempts from `payments`).
- Tests: `PaymentMapperTest` (round trip). Compare-and-set is covered by service tests with mocks; SQL is reviewed.

## Step 4 - Comgate API data types and client

- [x] `payments/comgate/config/ComgateConfig.kt`: AppConfig keys + `ComgateCredentials` from Spring properties
      `artbeams.payments.comgate.merchant-id|secret` (env `COMGATE_MERCHANT_ID`, `COMGATE_SECRET`); masked `toString`.
- [x] `payments/comgate/api/`: `ComgateCreatePaymentRequest`, `ComgateCreatePaymentResponse`,
      `ComgatePaymentStatusResponse`, `ComgateRefundRequest`, `ComgateResultResponse`, `ComgatePushNotification`,
      `ComgateResultCode`, `ComgateApiException`. KDoc on each class/field links the exact doc section.
- [x] `payments/comgate/api/ComgateApiClient.kt` (Java `HttpClient`, Jackson): `createPayment`, `getStatus`, `refund`,
      `cancel`. KDoc with the doc URL per method. No logging of headers or bodies.
- [x] Test dependency `com.squareup.okhttp3:mockwebserver:4.12.0` in `build.gradle`.
- Tests: `ComgateApiClientTest` with `MockWebServer`: path + method + Basic auth header + JSON fields for each call;
  success; every create error code group; status/refund/cancel error codes (1400, 1401, 1402); HTTP 400/403/500/204;
  read timeout -> `PaymentGatewayTimeoutException`; secret not present in exception messages.

## Step 5 - Comgate gateway

- [x] `payments/comgate/ComgateStatusMapper.kt` (status + used method mapping), `ComgateMethodMapper.kt`,
      `ComgateLabel.kt` (1-16 code points), price range check per currency.
- [x] `payments/comgate/ComgateGateway.kt : PaymentGateway` (enabled only with credentials), `parseNotification`
      (JSON and form body; constant-time `merchant`/`secret` check).
- Tests: `ComgateStatusMapperTest` (PENDING, AUTHORIZED, PAID, CANCELLED, unknown, null), `ComgateMethodMapperTest`,
  `ComgateGatewayTest` (request built from `CreatePaymentRequest`; notification valid / wrong secret / wrong merchant /
  missing fields / form-encoded body; disabled without credentials).

## Step 6 - Payment service

- [x] `payments/service/PaymentService.kt`: `startPayment(order, product, method, customer, returnUrls)`,
      `refund(paymentId, adminUserId)`, `cancelPendingPayments(orderId)`; activity log `PAYMENT_REFUNDED`.
- [x] `payments/service/PaymentVerificationService.kt`: `handleNotification(provider, notification)`,
      `verifyAndApply(payment)` with the cross-checks of spec 6.4; system events.
- [x] New `SystemEventType` values and `ActionType.PAYMENT_REFUNDED`.
- [x] `GatewayPaymentConfirmedEvent` published after `CONFIRMED` (extension point for invoicing, spec 6.7).
- Tests: `PaymentServiceTest` (MockK): create success / gateway error -> FAILED; verified PAID -> `confirmPayment` called;
  repeated PAID -> payment CAS false, `confirmPayment` returns ALREADY_PAID, no e-mail; CANCELLED; amount / refId / test
  mismatch -> no change + event; unknown transaction; ALREADY_PAID by another method -> `PAYMENT_DUPLICATE`; refund success
  and error 1402; cancel pending tolerates 1400.

## Step 7 - Notification endpoint

- [x] `payments/controller/ComgateNotificationController.kt`: `POST /api/payments/comgate/notification`; 200 / 403 / 503
      per spec 6.4. Check `SecurityConfig` permits it without login (anyRequest permitAll; CSRF ignored for `/api/**`).
- Tests: `ComgateNotificationIntegrationTest`: MockMvc standalone controller + real `PaymentService` with mocked repos +
  real `ComgateGateway`/`ComgateApiClient` against `MockWebServer`: valid push -> PAID once; repeated push -> e-mail once;
  invalid secret -> 403 and no status call; unknown transaction -> 200; status API timeout -> 503.

## Step 7b - Notification source IP allow-list (spec 8.1)

- [x] `payments/comgate/ComgateIpAllowList.kt`: load `https://payments.comgate.cz/ips-v4` (24 h cache, keep last list,
      retry at most once per minute when empty), parse IPv4 / CIDR, extra ranges from config.
- [x] Client IP = `request.remoteAddr`; `server.forward-headers-strategy: native` in `application-prod.yml` (spec 8.1).
- [x] Notification controller: 403 for other IPs, 503 when the list is not available.
- Tests: `ComgateIpAllowListTest` (MockWebServer list; CIDR match; invalid lines; refresh failure keeps the old list; never
  loaded -> not available).

## Step 8 - Checkout form and return page

- [x] `payments/service/CheckoutService.kt` (validation, user + order creation, payment start).
- [x] `payments/controller/PaymentCheckoutController.kt`: `POST /produkt/{slug}/objednavka/platba`,
      `POST /platba/{orderNumber}/znovu`, `GET /platba/vysledek`.
- [x] `PaidProductController.showProductOrder`: add checkout options to the model (no change when no gateway is enabled).
- [x] Templates: `payments/checkoutForm.ftl` (macro used by `productArticle.ftl`: form, radio list, SimpleShop section),
      `payments/paymentResult.ftl`; styles in `sales-styles.css`; Czech texts directly in templates (project convention).
- [x] CSP `form-action` allows `https://*.comgate.cz` (retry form on the result page redirects to the gateway).
- [x] Return URLs from config `web.baseUrl`, never from the request Host header.
- Tests: `CheckoutServiceTest` (validation errors, server price used, disabled method rejected),
  `PaymentCheckoutControllerTest` (redirect to `redirect_url`; return page calls verification and ignores query status).

## Step 9 - Admin

- [x] Order detail: list of payment attempts (provider, reference, method, status, amount, test, checked time),
      "Check status" and "Refund full amount" buttons (POST + CSRF, confirm dialog) in `payments/admin/PaymentAdminController`.
- [x] Admin cancel of an order calls `cancelPendingPayments`.
- Tests: `PaymentAdminControllerTest` (refund calls service; Comgate error shown; payment of another order 404;
  status check). Non-admin access is denied by the existing `/admin/**` security rule.

## Step 10 - Config and docs

- [x] `insert_config.sql` + migration: non-secret `payments.*` defaults (Comgate disabled, test mode on).
- [x] `application.yml`: `artbeams.payments.comgate.*` env placeholders; `application-local-template.yml` comment.
- [x] `docs/payments/COMGATE.md`: portal setup (shop connection, allowed IPs, Result URL =
      `https://www.vysnenezdravi.cz/api/payments/comgate/notification`, redirect URLs, test vs production, methods), config
      keys, env vars, manual test procedure, how to add Stripe. `README.md` and `CHANGELOG.md` entries.

## Step 11 - Verification

- [x] Targeted tests of all new test classes; `./gradlew ktlintCheck`. (One full `./gradlew build` at the end: not run, parked.)
- [ ] Local E2E in a browser: app with local profile, a mock Comgate (MockWebServer-based dev script or WireMock jar under
      `scripts/`), checkout -> redirect -> mock "pay" -> push -> return page shows PAID -> order PAID, e-mail flow once.
      Screenshot check of checkout form and result pages (desktop + mobile width).
- [x] No leftover Gradle/Java processes.

## Step 12 - PR

- [x] Draft PR with spec + plan first (done before Step 0 code), then code commits per step.
- [ ] Green CI, review comments fixed, mark ready. Do not merge.

## Rollout

1. Merge with `payments.comgate.enabled=false` (no visible change).
2. Radek sets up Comgate portal (COMGATE.md), env vars, `payments.comgate.test=true`, enables Comgate.
3. Test payments on production URL in test mode (gateway test results PAID / CANCELLED), verify e-mails and library access.
4. Switch `payments.comgate.test=false` after Comgate puts the shop into production. Watch system events for a week.

## Risks

- Comgate API whitelist `0.0.0.0/0` (decided, spec Q1): stolen credentials work from any IP; compensating controls in spec 8.
- Wrong proxy setup on the hosting rejects all pushes (403); visible as system events, mitigated by the return page
  verification and Comgate retries / error e-mails.
- Merge conflicts with the "payment gaps" PR in `OrderRepository`, `Order`, mappers - mitigated by rebasing on it.
- Accounting: Comgate payments have no SimpleShop invoice (spec Q4).
- Apple Pay / Google Pay availability depends on Comgate production activation and the payer device.
