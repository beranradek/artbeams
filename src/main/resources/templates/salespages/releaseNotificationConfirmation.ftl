<#-- Confirmation of an e-mail address for the message about the release. Texts are in localisations. -->
<#import "/loginLikePageLayout.ftl" as layout>
<#assign prefix = "release-notification.confirmation.">
<#assign pageTitle = xlat[prefix + "title"]!"Potvrzení e-mailu">
<@layout.page>
<div class="centered-box password-recovery-form">
  <h2 class="logo">${pageTitle}</h2>
  <#if state == "DONE">
    <p>${xlat[prefix + "done"]!"Děkuji."}</p>
  <#elseif state == "INVALID">
    <p>${xlat[prefix + "invalid"]!"Odkaz už neplatí."}</p>
  <#elseif state == "REFUSED">
    <p>${xlat[prefix + "refused"]!"Na tento e-mail vám bohužel nemohu psát. Zadejte prosím jiný."}</p>
  <#else>
    <#if state == "FAILED"><p class="text-danger" role="alert">${(xlat["form-processing.error"]!"Akce se nezdařila. Zkuste to prosím znovu.")?no_esc}</p></#if>
    <p>${xlat[prefix + "question"]!product.title}</p>
    <form action="${actionPath}" method="post">
      <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
      <input type="hidden" name="token" value="${token}"/>
      <button type="submit" class="btn btn-primary w-100">${xlat[prefix + "button"]!"Potvrdit souhlas"}</button>
    </form>
  </#if>
  <#if ["DONE", "INVALID", "REFUSED"]?seq_contains(state)><p><a href="/produkt/${product.slug}">${product.title}</a></p></#if>
</div>
</@layout.page>
