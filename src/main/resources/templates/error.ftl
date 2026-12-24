<#import "/errorLayout.ftl" as webLayout>
<@webLayout.page>
    <#if errorCode?? && errorCode == "consent-required">
        <h2><#if xlat["error.consent-required.title"]??>${xlat["error.consent-required.title"]?no_esc}<#else>${errorCode}</#if></h2>
        <p><#if xlat["error.consent-required.message"]??>${xlat["error.consent-required.message"]?no_esc}<#else>${errorMessage!}</#if></p>
        <p><a href="/clenska-sekce/muj-profil" class="btn btn-primary">Přejít na profil</a></p>
    <#else>
        <h2>
          <#if status == 400>Neplatná vstupní data
          <#elseif status == 401>
            <#if errorCode?? && errorCode == "consent-required">
              ${(xlat["error.consent-required.title"]!"Vyžadován souhlas")?no_esc}
            <#else>
              Tato akce vyžaduje přihlášení
            </#if>
          <#elseif status == 403>Přístup nebyl povolen
          <#elseif status == 500>Interní chyba serveru
          <#else>Nastala neočekávaná chyba
          </#if>
        </h2>
        <#if errorCode?? && errorCode == "consent-required">
          <p><#if xlat["error.consent-required.message"]??>${xlat["error.consent-required.message"]?no_esc}<#else>${errorMessage!}</#if></p>
          <p><a href="/clenska-sekce/muj-profil" class="btn btn-primary">Přejít na profil</a></p>
        </#if>
    </#if>
</@webLayout.page>
