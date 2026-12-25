<#--
  The common footer for layouts that do not load styles and scripts of newWebLayout.ftl: error pages, login pages, member section.
-->
<#import "/components/modernFooter.ftl" as footer>

<#-- Styles for the head of the page. Not needed for footer.css when the layout uses styles.css. -->
<#macro styles>
    <link rel="preconnect" href="https://fonts.googleapis.com">
    <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
    <link href="https://fonts.googleapis.com/css2?family=Inter:wght@300;400;500;600;700&family=Playfair+Display:ital,wght@0,400;0,600;0,700;1,400&display=swap" rel="stylesheet">
    <link href="/static/css/footer.css" type="text/css" rel="stylesheet">
    <link href="/static/css/custom-icons.css?v2" type="text/css" rel="stylesheet">
</#macro>

<#-- Needs commonScripts.ftl in the head of the page. -->
<#macro standaloneFooter>
  <#include "/icons/iconSprite.ftl">
  <@footer.modernFooter />
  <script nonce="${_cspNonce!}">
    ready(function() {
      ajaxHandleFormWithClass("news-subscription-form", true);
      const newsForm = document.querySelector(".news-subscription-form");
      if (newsForm && !document.querySelector("script[src*='recaptcha/api.js']")) {
        <#-- Third-party script is loaded only for visitors who use the form. -->
        newsForm.addEventListener("focusin", function() {
          const script = document.createElement("script");
          script.src = "https://www.google.com/recaptcha/api.js?render=${xlat['recaptcha.siteKey']?no_esc}";
          document.head.appendChild(script);
        }, { once: true });
      }
    });
  </script>
</#macro>
