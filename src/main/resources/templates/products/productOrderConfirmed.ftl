<#import "/newWebLayout.ftl" as layout>
<@layout.page>

<h1 class="blog-post-title">${article.title!}</h1>

<div>${article.body!}</div>

<div class="container mt-5 text-center">
  <#if bankTransfer??>
    <h1>QR kód pro provedení platby</h1>
    <div>
        <canvas id="qr-code" aria-label="QR kód pro platbu převodem"></canvas>
    </div>
    <table class="table table-sm w-auto mx-auto mt-3 text-start">
        <tbody>
        <tr><th scope="row" class="pe-2 text-nowrap">Číslo účtu</th><td>${bankTransfer.accountNumber?html}</td></tr>
        <tr><th scope="row" class="pe-2 text-nowrap">IBAN</th><td class="text-break">${bankTransfer.iban?html}</td></tr>
        <tr><th scope="row" class="pe-2 text-nowrap">Částka</th><td>${bankTransfer.amount.toString()?html}</td></tr>
        <tr><th scope="row" class="pe-2 text-nowrap">Variabilní symbol</th><td>${bankTransfer.variableSymbol?html}</td></tr>
        </tbody>
    </table>
  <#elseif paymentInfoMessage??>
    <div class="alert alert-info" role="status">${paymentInfoMessage?html}</div>
  </#if>
  <#-- Reason: soft opt-in (act 480/2004 Sb., section 7(3)) - product info e-mails are part of the purchase. -->
  <p class="text-muted small mt-4">
    Součástí nákupu jsou informační e-maily k zakoupenému produktu. Jejich zasílání můžete kdykoli zrušit
    odkazem pro odhlášení v každém z nich.
  </p>
</div>

<#if bankTransfer??>
<script nonce="${_cspNonce}" src="https://cdn.jsdelivr.net/npm/qrious@4.0.2/dist/qrious.min.js"
        integrity="sha384-Dr98ddmUw2QkdCarNQ+OL7xLty7cSxgR0T7v1tq4UErS/qLV0132sBYTolRAFuOV" crossorigin="anonymous"></script>

<script nonce="${_cspNonce}">
    // QR Platba payload is built on the server from real order data
    ready(function() {
        new QRious({
            element: document.getElementById('qr-code'),
            value: "${bankTransfer.spdPayload?js_string}",
            size: 250
        });
    });
</script>
</#if>

</@layout.page>
