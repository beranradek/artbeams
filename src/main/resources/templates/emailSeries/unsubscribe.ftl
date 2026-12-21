<#import "/loginLikePageLayout.ftl" as layout>
<@layout.page>
<div class="centered-box password-recovery-form">
  <h2 class="logo">Odhlášení ze série e-mailů</h2>
  <#if !found>
    <p>Odkaz pro odhlášení je neplatný. Zkontrolujte prosím, že jste zkopírovali celý odkaz z&nbsp;e&#8209;mailu.</p>
  <#elseif cancelled>
    <p><#if submitted>Hotovo, další<#else>Další</#if> e&#8209;maily ze série k produktu <strong>${productTitle?html}</strong> už vám nepošleme.</p>
  <#else>
    <p>Opravdu už nechcete dostávat další e&#8209;maily ze série k produktu <strong>${productTitle?html}</strong>?</p>
    <form action="${actionPath?html}" method="post">
      <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
      <button type="submit" class="btn btn-primary w-100">Odhlásit se ze série</button>
    </form>
  </#if>
</div>
</@layout.page>
