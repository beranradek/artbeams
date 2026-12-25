# Card payments through Comgate in SimpleShop - setup guide

This guide connects the Comgate payment gateway in SimpleShop.cz and configures ArtBeams for it.
ArtBeams has no own Comgate integration: Comgate talks only to SimpleShop, and SimpleShop calls ArtBeams
with the same callbacks as for other payments. See also [SIMPLESHOP_INTEGRATION.md](../SIMPLESHOP_INTEGRATION.md).

Sources (checked 2026-12-21):

- [S1] Redbit: [Propojení s platební bránou Comgate](https://podpora.redbit.cz/navod/propojeni-s-platebni-branou-comgate/)
- [S2] Redbit: [Platební brány](https://podpora.redbit.cz/navod/platebni-brany/)
- [S3] Redbit: [Webhooky](https://podpora.redbit.cz/navod/webhooky/)
- [S4] Redbit: [Stránka po objednání](https://podpora.redbit.cz/navod/stranka-po-objednani/)
- [S5] Redbit: [Stránka po uhrazení](https://podpora.redbit.cz/navod/stranka-po-uhrazeni/)
- [S6] Redbit: [Nastavení prodeje](https://podpora.redbit.cz/navod/vzhled-prodeje/)
- [S7] Redbit: [Testovací režim v SimpleShopu](https://podpora.redbit.cz/navod/testovaci-rezim-v-simpleshopu/)
- [S8] Redbit: [Neuhrazený doklad v systému](https://podpora.redbit.cz/navod/neuhrazeny-doklad-v-systemu/)
- [S9] Redbit: [Vyúčtování provize z prodeje](https://podpora.redbit.cz/navod/vyuctovani-provize-z-prodeje/)
- [S10] SimpleShop: [Ceník](https://www.simpleshop.cz/cenik/)
- [S11] Comgate: [Ceníky platební brány](https://www.comgate.eu/cs/ceniky-platebni-brany)
- [S12] Redbit: [API ve Vyfakturuj.cz a SimpleShopu](https://podpora.redbit.cz/navod/api-ve-vyfakturuj-cz-a-simpleshopu/)

## 1. How a card payment flows

1. The customer submits the SimpleShop order form and selects a Comgate payment method.
   SimpleShop creates the order document and calls **"Webhook po objednání"** -> ArtBeams `/produkt/{slug}/ordered`
   creates the order (state `CONFIRMED`) and records the payment method from `{id_payment_method}` [S3].
2. The customer goes to the Comgate gateway:
   - default: through the SimpleShop "page after order", which has a button to continue to the payment [S1];
   - with "Přeskočení stránky po objednání": directly, without the extra step [S6].
3. Comgate sends the result to SimpleShop (notify URL). SimpleShop marks the document as paid automatically [S8]
   and calls **"Webhook po uhrazení"** -> ArtBeams `/produkt/{slug}/paid` marks the order `PAID`
   (payment method `PAYMENT_GATEWAY`), sends the post-payment e-mails and grants library access [S3].
4. Comgate returns the customer to SimpleShop (return URL, the same for paid, cancelled and pending payments) [S1].
   SimpleShop then shows the page after payment, or redirects to the custom URL:
   - custom "URL po objednání" (ArtBeams `/podekovani`): for an online payment the customer is redirected there
     **after the payment** [S4];
   - custom "URL po uhrazení" (ArtBeams `/doruceni`): shown "directly after the online payment" [S5].

Both settings of "Přeskočení stránky po objednání" give the same callbacks to ArtBeams. Only the customer's path to the
gateway changes. ArtBeams works in both settings.

### What ArtBeams shows on the thank-you page (`/podekovani`)

The customer can see this page before the `/paid` webhook arrives, so the order may still be unpaid.
The bank transfer QR code is shown **only** when the order is unpaid and recorded as `BANK_TRANSFER`:

| Order state / payment method | Thank-you page shows |
|------------------------------|----------------------|
| paid (any method) | "Objednávka je již zaplacena" |
| unpaid, `BANK_TRANSFER` | QR code and bank account details |
| unpaid, `PAYMENT_GATEWAY` | "Platbu online zpracovává platební brána. Nic dalšího převádět nemusíte..." |
| unpaid, `SIMPLESHOP` (unknown ID) or empty | Neutral text: no transfer needed after online payment, bank details are in the e-mail |
| order not found yet | Neutral text, same meaning as above |

Important: if the `/ordered` webhook URL does not send `id_payment_method`, or the ID is not in the config,
ArtBeams does not know the method and does **not** show the QR code (it never guesses). Do steps 4 and 5 below.

## 2. Comgate registration

1. Requirement: a **Czech or Slovak IČO** [S1].
2. Comgate requires the sales form on **your own website**. Comgate does not accept the URL of a SimpleShop hosted form [S1].
   Use the product order page on www.vysnenezdravi.cz (`/produkt/{slug}/objednavka`) with the embedded SimpleShop form.
3. Register at Comgate through the link in [S1] (it tells Comgate that you sell through SimpleShop).
4. Wait until Comgate completes the approval process. Production use is possible only after that [S1].

## 3. Comgate portal: connect the shop

In the Comgate client portal [S1]:

1. Open **Služby -> Platební brány**, click the shop name, tab **Propojení obchodu**, click **+ Přidat propojení**.
2. Fill in:
   - **Povolené IP adresy**: `95.168.193.101`
   - **URL po zaplacení, po zrušení, při čekání** (all three the same):
     `https://public.simpleshop.cz/online-payment/comgate/return/${id}/`
   - **URL pro předání výsledku** (notify): `https://public.simpleshop.cz/online-payment/comgate/notify/`
3. Save. Copy **Merchant ID** (formerly "Identifikátor propojení obchodu") and **Secret** (formerly "Heslo").
   Do not put them into ArtBeams, Git or e-mail. They belong only to SimpleShop.

## 4. SimpleShop settings

1. **Nastavení -> Platby -> Platební brány**: add the Comgate connection, paste Merchant ID and Secret,
   select **Testovací prostředí** for the first setup [S1].
2. **Nastavení -> Platby -> Platební metody**: click **+**, select a Comgate method (e.g. "Platba kartou - Comgate"),
   name it and select the saved connection [S1]. Comgate offers cards, Apple Pay, Google Pay and quick bank transfer
   buttons (CZ, SK, PL) [S1]. Each SimpleShop payment method has its own ID (`{id_payment_method}`).
3. In each product, tab **Formulář**: select the Comgate method(s) [S1].
4. Optional: **Nastavení -> Prodej -> Nastavení prodeje -> Přeskočení stránky po objednání**: the customer goes
   directly to the gateway after the order [S6]. ArtBeams needs no change for this.
5. In each product, tab **Ostatní**, set the webhooks (replace `<slug>` and `<webhookSecret>`, keep the variable
   used now for `cislo_objednavky`, e.g. `{VS}`):

   ```text
   Webhook po objednání:
   https://www.vysnenezdravi.cz/produkt/<slug>/ordered?mail={mail}&cislo_objednavky={VS}&state=<webhookSecret>&id={id}&id_payment_method={id_payment_method}

   Webhook po uhrazení:
   https://www.vysnenezdravi.cz/produkt/<slug>/paid?mail={mail}&cislo_objednavky={VS}&state=<webhookSecret>&id={id}&id_payment_method={id_payment_method}
   ```

   `{mail}` works only in the product webhooks, not in the global webhook [S3].
   `/ordered` ignores `id`, it is there only to keep both URLs the same.

## 5. ArtBeams configuration (`config` table, admin `/admin/config`)

| Key | Value | Notes |
|-----|-------|-------|
| `invoicingSystem.webhookSecret` | 32+ random chars (`openssl rand -hex 32`) | Same value as `state=` in the webhook URLs |
| `simpleshop.gatewayPaymentMethodIds` | e.g. `21` or `21, 22` | IDs of the Comgate payment methods (new key) |
| `simpleshop.bankTransferPaymentMethodIds` | e.g. `12` | IDs of the bank transfer payment methods |
| `simpleshop.callback.verifyPaymentViaApi` | `false` first, then `true` | See step 7 |
| `simpleshop.api.email`, `simpleshop.api.key` | login e-mail, API key | Needed for API verification. API key: SimpleShop **Nastavení -> Propojení s dalšími systémy -> API a webhook** [S12] |

After a change in the `config` table, reload the config (admin menu item **Reload config**) or restart the app.

How to find the payment method IDs: the Redbit docs do not say where the admin shows them. Make one test order per
payment method (step 6). ArtBeams logs `SimpleShop payment method ID <id> is not configured` for every ID that is not
in the config. Put that ID into the correct key. An ID must not be in both keys (this is logged as an error and
the ID is then recorded as `SIMPLESHOP`).

## 6. Test order

1. In the product, tab **Obecné informace**, select **Testovací režim** [S7]. Optionally set a symbolic price.
   Test documents have their own number series, are watermarked and are not included in the SimpleShop fee [S7].
2. Order the product on www.vysnenezdravi.cz with your own e-mail, select the Comgate method and pay in the Comgate
   test interface (you select the result there; Apple Pay and Google Pay cannot be fully tested) [S1].
3. Check in ArtBeams:
   - Admin **Orders** (`/admin/orders`): the order exists, state `PAID`, payment method "Online platba (platební brána)"
     (`PAYMENT_GATEWAY`), paid time is set.
   - Your user has the product in the library (member section), and the post-payment e-mail arrived.
   - Thank-you page: no QR code, no request to transfer money.
   - Application log (Heroku): `/ordered` and `/paid` returned 200, no `Rejected SimpleShop` warnings,
     no `payment method ID ... is not configured` message.
   - Admin **System Events** (`/admin/system-events`): no `POST_PAYMENT_PROCESSING_FAILED` event.
   - Order detail, **Steps After Payment**: all steps are `Done` (see [POST_PAYMENT_STEPS.md](POST_PAYMENT_STEPS.md)).
4. Repeat with a bank transfer payment method: the thank-you page shows the QR code. Mark the test document as paid
   in SimpleShop (use the payment entry, not the "Zaplaceno" field [S8]); the order gets `PAID` with `BANK_TRANSFER`.
5. Optional: cancel a test payment in the Comgate test interface. The order stays `CONFIRMED`, no e-mail is sent.
6. Not confirmed by the docs: whether SimpleShop calls the webhooks in test mode. If `/ordered` or `/paid` does not
   arrive in the log, use a live product with a symbolic price for the test.
7. API verification: set `simpleshop.callback.verifyPaymentViaApi=true` and make one more test payment. If `/paid`
   returns 403 `does not belong to order`, the `{id}` document has another number / VS than `cislo_objednavky`
   (SimpleShop can create a new invoice after payment [S8]); set the value back to `false` and report it.
8. Switch off **Testovací režim** in the product. A test order cannot be changed to a standard one [S7].

## 7. Switch to production

1. Make sure Comgate has completed the approval [S1].
2. SimpleShop **Nastavení -> Platby -> Platební brány**, connection detail: change the test environment to production [S1].
3. Make one real payment with a small amount and do the checks of step 6.3. Refund it if necessary
   (Comgate refund fee applies [S11]).

## 8. Fees

- **Comgate**: fees depend on the tariff (e.g. Easy: cards 1 % + 0 Kč, first 3 months 0.6 %; Profi: 0.67 % + 1 Kč;
  refund 5 Kč; chargeback 990 Kč) [S11]. Fees are taken from each payment (Profi tariff can buy monthly invoicing
  "instead of the standard deduction of fees from each payment"), so payouts are net. Transfer of CZK to a Czech
  bank account is free, usually the next day [S1][S11]. Check the current price list before the contract.
- **SimpleShop** (price list for companies registered from 1 July 2026) [S10][S9]:
  "Na rozjezd" 3.9 % or "Na byznys" 0.9 % + 1 390 Kč per month, only from paid orders, minimum 2 Kč per order;
  SimpleShop selects the cheaper variant every month automatically. Documents issued manually in SimpleShop are
  also charged [S9]. Gateway fees are **not** included; you pay them to Comgate [S10].
  Companies registered before 30 June 2026 keep the old price list (5 %, min. 5 Kč, monthly cap) unless they
  switch (irreversible) [S9].

## 9. Open points (not confirmed by the docs)

- Whether redirect URLs ("URL po objednání", "URL po uhrazení") support variables such as `{VS}`; without them
  `/podekovani` finds the order only for a logged-in customer, and `/doruceni` needs `mail`, `cislo_objednavky`
  and `state`. Check the real redirect after the test order.
- Which document `{id}` refers to in "Webhook po uhrazení" (the order document or the invoice issued after payment).
- Whether webhooks are called in test mode.
