<#-- Content of the form "let me know when it is released", replaced by AJAX. Model: product, offer, releaseNotificationForm (null after it was sent). -->
<#import "/forms.ftl" as forms>
<#if releaseNotificationForm??>
  <#if offer.notice?has_content><div class="block-content">${offer.notice?no_esc}</div></#if>
  <@forms.globalMessages messages=releaseNotificationForm.validationResult.globalMessages rowClass="b-form__messages"/>
  <@forms.inputText type="email" field=releaseNotificationForm.fields.email label="Email" labelAsPlaceholder=true vertical=true rowClass="b-form__field"/>
  <button type="submit" class="b-button">${offer.notification.button}</button>
  <#-- This form asks only for an e-mail address, so it can have its own text (HTML). -->
  <div class="b-form__consent"><#if xlat["release-notification.consent"]?has_content>${xlat["release-notification.consent"]?no_esc}<#else><#include "/mailing/subscriptionConsent.ftl"></#if></div>
<#else>
  <p class="b-form__done">${offer.notification.done}</p>
</#if>
