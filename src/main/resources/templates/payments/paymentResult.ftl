<#--
  Return page from the payment gateway. The status is verified server-side (never taken from the URL).
  Model: product, orderNumber, paymentStatus, orderPaid, canRetry, retryOptions, orderPagePath.
-->
<#assign pageStyles = "/static/css/articles.css">
<#assign pageStyles2 = "/static/css/sales-styles.css">
<#import "/newWebLayout.ftl" as layout>
<@layout.page pageStyles=pageStyles pageStyles2=pageStyles2>

<section class="checkout-box checkout-result shadow-peaceful" aria-live="polite">
  <#if orderPaid || paymentStatus == "PAID">
    <div class="checkout-result-icon is-success" aria-hidden="true">&#10003;</div>
    <h1 class="checkout-title">Děkujeme, platba proběhla</h1>
    <p>Objednávka <strong>${orderNumber?html}</strong> produktu <strong>${product.title?html}</strong> je zaplacená.</p>
    <p>Na váš e-mail jsme poslali informace, jak se k produktu dostanete. Pokud e-mail nevidíte, podívejte se i do složky
      s hromadnou poštou nebo spamem.</p>
  <#elseif paymentStatus == "PENDING" || paymentStatus == "AUTHORIZED" || paymentStatus == "CREATED">
    <div class="checkout-result-icon is-pending" aria-hidden="true">&#8987;</div>
    <h1 class="checkout-title">Čekáme na potvrzení platby</h1>
    <p>Objednávka <strong>${orderNumber?html}</strong> produktu <strong>${product.title?html}</strong> je založená.
      Výsledek platby zatím neznáme. Banka ho obvykle potvrdí během několika minut.</p>
    <p>Jakmile platbu obdržíme, pošleme vám e-mail s přístupem k produktu. Tuto stránku můžete zavřít.</p>
    <p><a class="btn btn-outline-primary" href="">Zkontrolovat stav platby</a></p>
  <#else>
    <div class="checkout-result-icon is-failed" aria-hidden="true">&#10005;</div>
    <h1 class="checkout-title">Platba neproběhla</h1>
    <p>Platba objednávky <strong>${orderNumber?html}</strong> produktu <strong>${product.title?html}</strong> nebyla dokončena.
      Peníze vám nebyly strženy.</p>
    <#if canRetry && retryOptions?has_content>
      <form action="/platba/${orderNumber?url}/znovu" method="post" class="checkout-retry">
        <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
        <fieldset class="checkout-methods">
          <legend class="checkout-retry-legend">Zkusit zaplatit znovu</legend>
          <#list retryOptions as option>
            <label class="checkout-method" for="retry-${option.code}">
              <input class="form-check-input" type="radio" name="method" id="retry-${option.code}" value="${option.code}"
                     <#if option?is_first>checked</#if>>
              <span class="checkout-method-text"><span class="checkout-method-label">${option.label?html}</span></span>
            </label>
          </#list>
        </fieldset>
        <button type="submit" class="btn btn-primary btn-lg w-100">Zaplatit znovu</button>
      </form>
    </#if>
    <p class="mt-3"><a href="${orderPagePath?html}">Zpět na objednávku a výběr jiného způsobu platby</a></p>
  </#if>
</section>

</@layout.page>
