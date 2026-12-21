<#--
  Checkout with the choice of payment method (docs/payments/payment-gateway-spec.md, section 6.1).
  Model: product, article, checkoutOptions; optional flash attributes checkoutErrors, checkoutEmail, checkoutFullName,
  checkoutMethod. Online methods post to the payment gateway checkout; SIMPLESHOP shows the article body with SimpleShop form.
-->
<#macro checkout>
<#assign onlineOptions = checkoutOptions?filter(o -> o.provider??)>
<#assign simpleShopEnabled = checkoutOptions?filter(o -> o.code == "SIMPLESHOP")?has_content>
<#assign selectedMethod = checkoutMethod!(onlineOptions?first.code)>
<#assign errorTexts = {
  "checkout.error.email": "Zadejte platnou e-mailovou adresu.",
  "checkout.error.name": "Zadejte jméno a příjmení (2 až 100 znaků).",
  "checkout.error.terms": "Pro dokončení objednávky je nutné souhlasit s obchodními podmínkami.",
  "checkout.error.method": "Vyberte způsob platby.",
  "checkout.error.captcha": "Ověření proti robotům se nezdařilo. Zkuste to prosím znovu.",
  "checkout.error.payment": "Platbu se teď nepodařilo založit. Zkuste to prosím za chvíli znovu nebo zvolte jiný způsob platby."
}>
<#assign methodHints = {
  "ONLINE_CARD": "Visa, Mastercard, Maestro. Platbu zpracuje platební brána Comgate.",
  "ONLINE_BANK": "Rychlý převod přes internetové bankovnictví vaší banky.",
  "APPLE_PAY": "Na zařízeních Apple. Jinde se nabídne platba kartou.",
  "GOOGLE_PAY": "V prohlížečích s Google Pay. Jinde se nabídne platba kartou.",
  "SIMPLESHOP": "Fakturu a platební údaje (QR kód) dostanete po objednání."
}>
<section id="platba" class="checkout-box shadow-peaceful">
  <h2 class="checkout-title">Způsob platby</h2>
  <p class="checkout-price">Cena: <strong>${product.price.toString()?html}</strong></p>

  <#if checkoutErrors?? && checkoutErrors?has_content>
    <div class="alert alert-danger" role="alert">
      <ul class="mb-0">
        <#list checkoutErrors as error><li>${(errorTexts[error]!error)?html}</li></#list>
      </ul>
    </div>
  </#if>

  <form action="/produkt/${product.slug?url}/objednavka/platba" method="post" class="checkoutForm" novalidate>
    <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
    <input type="hidden" id="g-recaptcha-response" name="g-recaptcha-response">

    <fieldset class="checkout-methods">
      <legend class="visually-hidden">Způsob platby</legend>
      <#list checkoutOptions as option>
        <label class="checkout-method<#if option.code == selectedMethod> is-selected</#if>" for="method-${option.code}">
          <input class="form-check-input" type="radio" name="method" id="method-${option.code}" value="${option.code}"
                 data-online="${option.provider???c}"<#if option.code == selectedMethod> checked</#if>>
          <span class="checkout-method-text">
            <span class="checkout-method-label">
              <#if option.code == "SIMPLESHOP">Bankovní převod s fakturou<#else>${option.label?html}</#if>
            </span>
            <span class="checkout-method-hint">${(methodHints[option.code]!"")?html}</span>
          </span>
        </label>
      </#list>
    </fieldset>

    <div class="checkout-online-fields">
      <div class="mb-3">
        <label for="checkout-email" class="form-label">E-mail</label>
        <input type="email" class="form-control" id="checkout-email" name="email" maxlength="254" autocomplete="email" required
               value="${(checkoutEmail!(_loggedUser.login)!"")?html}">
        <div class="form-text">Na tento e-mail pošleme přístup k produktu.</div>
      </div>
      <div class="mb-3">
        <label for="checkout-name" class="form-label">Jméno a příjmení</label>
        <input type="text" class="form-control" id="checkout-name" name="fullName" maxlength="100" autocomplete="name" required
               value="${(checkoutFullName!(_loggedUser.fullName)!"")?html}">
      </div>
      <div class="form-check mb-3">
        <input class="form-check-input" type="checkbox" id="checkout-terms" name="terms" value="1" required>
        <label class="form-check-label" for="checkout-terms">
          Souhlasím s <a href="${xlat['terms-and-conditions.url']!'/obchodni-podminky'}" target="_blank" rel="noopener">obchodními
          podmínkami</a> a beru na vědomí <a href="${xlat['personal-data.protection.url']!'/ochrana-osobnich-udaju'}" target="_blank"
          rel="noopener">zásady ochrany osobních údajů</a>.
        </label>
      </div>
      <button type="submit" class="btn btn-primary btn-lg w-100">Přejít k platbě</button>
      <p class="checkout-secure-note">Platba proběhne na zabezpečené stránce platební brány Comgate.
        Údaje o kartě nezadáváte na našem webu.</p>
    </div>
  </form>
</section>

<#if simpleShopEnabled>
  <div id="simpleshop-checkout" class="checkout-simpleshop">
    <h2 class="checkout-title">Bankovní převod s fakturou</h2>
    <div>${article.body!}</div>
  </div>
</#if>

<script nonce="${_cspNonce}">
  ready(function() {
    var form = document.querySelector('.checkoutForm');
    var onlineFields = form.querySelector('.checkout-online-fields');
    var simpleShop = document.getElementById('simpleshop-checkout');
    function update() {
      var checked = form.querySelector('input[name="method"]:checked');
      var online = !checked || checked.getAttribute('data-online') === 'true';
      onlineFields.hidden = !online;
      if (simpleShop) { simpleShop.hidden = online; }
      form.querySelectorAll('.checkout-method').forEach(function(label) {
        label.classList.toggle('is-selected', label.querySelector('input').checked);
      });
    }
    form.querySelectorAll('input[name="method"]').forEach(function(input) { input.addEventListener('change', update); });
    update();
    form.addEventListener('submit', function(event) {
      event.preventDefault();
      if (typeof grecaptcha === 'undefined') { form.submit(); return; }
      grecaptcha.ready(function() {
        grecaptcha.execute('${xlat['recaptcha.siteKey']}', {action: 'submit'}).then(function(token) {
          document.getElementById('g-recaptcha-response').value = token;
          form.submit();
        });
      });
    });
  });
</script>
</#macro>
