# SimpleShop.cz Integration

This document describes the SimpleShop.cz integration for product synchronization.

## Overview

The integration allows you to synchronize product information (name and price) from SimpleShop.cz to your ArtBeams product catalog. This is a **one-way synchronization** from SimpleShop to ArtBeams.

## Features

- Link products to SimpleShop products via SimpleShop Product ID
- Sync individual products from SimpleShop
- Bulk sync all linked products
- Updates product title and price from SimpleShop
- Admin UI for managing synchronization

## Configuration

### 1. Get SimpleShop API Credentials

1. Log in to your SimpleShop.cz account
2. Navigate to Settings → Integrations → API
3. Note your email and API key

### 2. Configure in Database

Add the following configuration entries to the `config` table in your database:

```sql
INSERT INTO config (entry_key, entry_value) VALUES ('simpleshop.api.baseUrl', 'https://api.simpleshop.cz/v2');
INSERT INTO config (entry_key, entry_value) VALUES ('simpleshop.api.email', 'your-email@example.com');
INSERT INTO config (entry_key, entry_value) VALUES ('simpleshop.api.key', 'your-api-key-here');
```

Or update the values if they already exist:

```sql
UPDATE config SET entry_value = 'your-email@example.com' WHERE entry_key = 'simpleshop.api.email';
UPDATE config SET entry_value = 'your-api-key-here' WHERE entry_key = 'simpleshop.api.key';
```

### 3. Database Schema Update

Add the `simple_shop_product_id` column to the products table:

```sql
ALTER TABLE products ADD COLUMN simple_shop_product_id VARCHAR(64) DEFAULT NULL;
```

### 4. Regenerate JOOQ Classes

After updating the database schema, regenerate JOOQ classes:

```bash
./gradlew generateJooq
```

## Usage

### Linking Products

1. Go to the product edit page in the admin interface (`/admin/products/{id}/edit`)
2. Enter the SimpleShop Product ID in the "SimpleShop Product ID" field
3. Save the product

### Syncing a Single Product

1. Edit a product that has a SimpleShop Product ID set
2. Scroll to the "SimpleShop Synchronization" section
3. Click the "Sync from SimpleShop" button

The system will:
- Fetch the product data from SimpleShop API
- Update the product title if it differs and is non-empty in SimpleShop
- Update the regular price if it differs and is set in SimpleShop
- Display a success or error message

### Bulk Sync All Products

1. Go to the product list page (`/admin/products`)
2. Click the "Sync All from SimpleShop" button
3. Confirm the action

The system will sync all products that have a SimpleShop Product ID set.

## Order and Payment Callbacks

SimpleShop calls ArtBeams when a product is ordered and paid, and redirects the customer to the thank-you
and delivery pages. Controller: `org.xbery.artbeams.web.PaidProductController`.

| URL | Called by | Purpose |
|-----|-----------|---------|
| `/produkt/{slug}/ordered` | SimpleShop server ("Webhook po objednání") | Creates the order (idempotent) |
| `/produkt/{slug}/paid` | SimpleShop server ("Webhook po uhrazení") | Marks the order as paid (idempotent) |
| `/produkt/{slug}/podekovani` | Customer browser (page after order) | Thank-you page; bank transfer QR code only for unpaid `BANK_TRANSFER` orders |
| `/produkt/{slug}/doruceni` | Customer browser (page after payment) | Delivery instructions |

### What SimpleShop supports

SimpleShop webhooks are plain GET requests to a URL template with variables (e.g. `{mail}`, `{VS}`, `{id}`,
`{id_payment_method}`), see [Webhooky ve Vyfakturuj.cz a SimpleShopu](https://podpora.redbit.cz/navod/webhooky/).
SimpleShop does **not** send POST bodies, signatures, custom headers or a published list of source IP addresses.
So the strongest available protection is:

1. A long random secret in the webhook URL (parameter `state`), compared in constant time.
2. A **separate** secret for server-to-server webhooks (`invoicingSystem.webhookSecret`), because the delivery
   page secret (`invoicingSystem.secret`) is visible to every customer in the browser address bar.
3. Optional verification of each payment against the SimpleShop API (`GET /invoice/{id}/`): the document must be
   paid (flag 2), not cancelled (flag 8), and its number, variable symbol or order number must equal the order number.
   With this enabled, a leaked secret alone is not enough to mark an order as paid.

Secrets are masked in application logs (`logging.pattern.console` replaces `state=` and `secret=` values).
Note: the Heroku router log contains full request URLs and cannot be masked by the application;
this is the reason for the separate webhook secret and the API verification.

### Callback parameters

| Parameter | Required | SimpleShop variable | Notes |
|-----------|----------|---------------------|-------|
| `mail` | yes | `{mail}` | Customer e-mail |
| `cislo_objednavky` | yes | e.g. `{VS}` | Order number, max. 20 chars `[A-Za-z0-9._/-]`. Used as variable symbol in QR code |
| `state` | yes | (literal secret) | Webhook or delivery page secret |
| `id` | only for API verification | `{id}` | SimpleShop document ID (`/paid` only) |
| `id_payment_method` | no | `{id_payment_method}` | `BANK_TRANSFER` / `PAYMENT_GATEWAY` if listed in `simpleshop.bankTransferPaymentMethodIds` / `simpleshop.gatewayPaymentMethodIds`, otherwise `SIMPLESHOP` (`/ordered` and `/paid`) |

Responses: `200` (done, or repeated call ignored), `400` (invalid input), `403` (bad secret or payment not verified),
`404` (unknown product/order/user), `409` (order cannot be paid, e.g. refunded), `503` (SimpleShop API unavailable).

### Configuration (`config` table)

| Key | Example | Notes |
|-----|---------|-------|
| `invoicingSystem.webhookSecret` | 32+ random chars | Secret for `/ordered` and `/paid`. If missing, `invoicingSystem.secret` is used (logged as warning) |
| `invoicingSystem.secret` | 32+ random chars | Secret for `/doruceni` (customer browser) |
| `simpleshop.callback.verifyPaymentViaApi` | `true` | Requires `simpleshop.api.email`, `simpleshop.api.key` and `id={id}` in the `/paid` URL |
| `simpleshop.bankTransferPaymentMethodIds` | `12, 15` | Comma separated SimpleShop payment method IDs of bank transfer |
| `simpleshop.gatewayPaymentMethodIds` | `21` | Comma separated SimpleShop payment method IDs of online gateway payments (e.g. Comgate) |
| `bankTransfer.accountNumber` | `19-2000145399` | Czech account `[prefix-]number`, validated by modulo 11 checksum |
| `bankTransfer.bankCode` | `0800` | 4 digits |

The thank-you page shows the QR code only for an unpaid order recorded as `BANK_TRANSFER` (chosen method is sent
by `/ordered` with `id_payment_method`). For online gateway payments or an unknown method it shows a message, never
a request to transfer money: SimpleShop redirects online payers to "URL po objednání" only after the payment,
possibly before the `/paid` webhook. If `/paid` does not send a known method, the method recorded by `/ordered` is kept.
If bank account, order or order price is missing or invalid, the thank-you page shows a message instead of the
QR code and logs an error. The QR code (QR Platba / SPD) uses IBAN, order total price and order number as `X-VS`.

### Migration steps (SimpleShop admin)

1. Generate a new random secret (e.g. `openssl rand -hex 32`) and insert it as `invoicingSystem.webhookSecret`.
2. In each product, tab "Ostatní", change "Webhook po objednání" and "Webhook po uhrazení" to use the new secret:
   `https://www.vysnenezdravi.cz/produkt/<slug>/paid?mail={mail}&cislo_objednavky={VS}&state=<webhookSecret>&id={id}&id_payment_method={id_payment_method}`
   (keep the variable used now for `cislo_objednavky`). Use the same parameters in the `/ordered` URL.
3. Optionally rotate `invoicingSystem.secret` and update the "page after payment" (`/doruceni`) URLs.
4. After a test order, enable `simpleshop.callback.verifyPaymentViaApi=true`.

### Card payments (Comgate in SimpleShop)

Step-by-step setup, test and production switch: [payments/SIMPLESHOP_COMGATE_SETUP.md](payments/SIMPLESHOP_COMGATE_SETUP.md).

## API Limitations

According to the SimpleShop.cz API documentation, the API:
- **Does not support** creating, updating, or deleting products
- **Only supports** reading product information via GET /product/{id}/

This is why the integration is one-way (from SimpleShop to ArtBeams) only.

## Architecture

### Components

1. **SimpleShopConfig** (`org.xbery.artbeams.simpleshop.config.SimpleShopConfig`)
   - Configuration service for API credentials

2. **SimpleShopApiClient** (`org.xbery.artbeams.simpleshop.service.SimpleShopApiClient`)
   - HTTP client for SimpleShop API
   - Handles authentication and API requests
   - Parses product responses

3. **SimpleShopSyncService** (`org.xbery.artbeams.simpleshop.service.SimpleShopSyncService`)
   - Business logic for synchronization
   - Compares local and remote products
   - Updates products when necessary

4. **ProductAdminController** (updated)
   - Added endpoints:
     - `POST /admin/products/{id}/sync-from-simpleshop` - Sync single product
     - `POST /admin/products/sync-all-from-simpleshop` - Bulk sync

### Data Model

- **Product** domain model extended with `simpleShopProductId` field
- **SimpleShopProduct** DTO for API responses

## Error Handling

The integration handles various error scenarios:
- Missing API configuration
- Network errors
- Invalid product IDs
- Missing products in SimpleShop
- API errors

All errors are logged and displayed to the user in the admin interface.

## Logging

The integration logs to the application log with the following information:
- Sync operations start and completion
- Individual product updates
- Errors and warnings
- Success/failure counts for bulk operations

## Security

- API credentials stored in database config table
- Basic HTTP authentication used for API requests
- Admin-only access to sync endpoints (protected by Spring Security)
- CSRF protection on all POST endpoints

## Future Enhancements

Possible future improvements:
- Scheduled automatic synchronization
- Sync history/audit log
- Support for syncing additional fields (subtitle, images, etc.)
- Webhook support if SimpleShop adds it
- Two-way sync if SimpleShop API adds write support
