<#import "/loginLikePageLayout.ftl" as layout>
<@layout.page>
<div class="centered-box password-recovery-form">
  <h2 class="logo">${xlat['passwordRecovery.header']?no_esc}</h2>

  <p>${xlat['passwordRecovery.sent']?no_esc}</p>
</div>
</@layout.page>
