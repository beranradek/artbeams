<#-- Blocks of the page of a product. They use the model of the page: product, salesPage, faqs. -->
<#import "/blocks/blocks.ftl" as b>
<#import "/mailing/subscriptionForm.ftl" as subscription>

<#-- Button, notice or form. The price is not in the button when it is directly above it.
      Must match availability in the structured data of the product. -->
<#macro purchase isForm=false withPrice=true>
<#local offer = salesPage.offer>
<#switch offer.state.name()>
  <#case "FOR_SALE">
    <a href="/produkt/${product.slug}/objednavka" class="b-button">
      <#if offer.priceInButton && withPrice><span class="b-button__price">${offer.price}</span></#if>
      <span>${offer.button!"Koupit"}</span>
    </a>
    <#break>
  <#case "FREE">
    <#if isForm>
      <div id="formular" class="b-form">
        <@subscription.subscriptionForm productSlug=product.slug subscriptionFormMapping=subscriptionFormMapping
          formClass="sales-page-subscription-form" textColor="black"></@subscription.subscriptionForm>
      </div>
    <#elseif salesPage.formSection??>
      <a href="#formular" class="b-button"><span>${offer.button!"Získat zdarma"}</span></a>
    </#if>
    <#break>
  <#default>
    <#if !offer.notification??>
      <@b.content offer.notice "b-notice"/>
    <#elseif isForm>
      <@releaseNotification offer/>
    <#else>
      <a href="#formular" class="b-button"><span>${offer.notification.button}</span></a>
    </#if>
</#switch>
</#macro>

<#macro releaseNotification offer>
<form id="formular" class="b-form b-form--panel release-notification-form" action="/produkt/${product.slug}/upozornit" method="post">
  <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
  <div class="release-notification-form-ajax-content" aria-live="polite"><#include "/salespages/releaseNotificationContent.ftl"></div>
</form>
<script nonce="${_cspNonce}">ready(ajaxHandleFormWithClass("release-notification-form", true));</script>
</#macro>

<#macro hero block isForm>
<#local layout = block.parameters.layout!"side">
<#local image = block.parameters.image!(product.image!"")>
<#local focus = block.parameters.focus!"center">
<@b.section block "b-hero--${layout}">
  <#if layout == "background" && image?has_content>
    <@b.image src=image class="b-cover b-focus--${focus}" lazy=false/>
  </#if>
  <div class="b-wide b-hero__inner">
    <div class="b-hero__text">
      <p class="b-eyebrow">${block.parameters.eyebrow!product.title}</p>
      <@b.content block.html/>
      <#if salesPage.offer.state.name() == "FOR_SALE">
        <#list block.items as box>
          <div class="b-price-box">
            <h2>${box.title?no_esc}</h2>
            <p class="b-price">${salesPage.offer.price}</p>
            <@b.content box.html/>
          </div>
        </#list>
      </#if>
      <@purchase isForm=isForm withPrice=!block.items?has_content/>
      <#if salesPage.heroFacts??><@b.smallFacts salesPage.heroFacts/></#if>
    </div>
    <#if layout == "side" && image?has_content>
      <div class="b-hero__image"><@b.image src=image alt=product.title class="b-focus--${focus}" sizes="(min-width: 992px) 460px, 90vw" lazy=false/></div>
    </#if>
  </div>
</@b.section>
</#macro>

<#macro testimonials block>
<#local limit = (block.parameters.limit!"100")?number>
<#local shown = salesPage.testimonials>
<#if shown?size gt limit><#local shown = shown[0..<limit]></#if>
<#local isCarousel = (block.parameters.layout!"carousel") == "carousel" && shown?size gt 1>
<@b.section block>
  <div class="b-wide">
    <@b.content block.html "b-intro"/>
    <#if isCarousel>
      <#-- All testimonials are in a row that can be scrolled also without the script blocks.js. -->
      <div class="b-carousel" data-carousel="${block.parameters.interval!"15"}">
        <div class="b-carousel__track" tabindex="0" role="group" aria-label="Hodnocení čtenářů">
          <#list shown as testimonial><@testimonialCard testimonial/></#list>
        </div>
        <div class="b-carousel__dots">
          <#list shown as testimonial>
            <button type="button" aria-label="Přejít na hodnocení ${testimonial?counter} z ${shown?size}"></button>
          </#list>
        </div>
      </div>
    <#else>
      <div class="b-testimonials__list">
        <#list shown as testimonial><@testimonialCard testimonial/></#list>
      </div>
    </#if>
  </div>
</@b.section>
</#macro>

<#macro testimonialCard testimonial>
<figure class="b-testimonial">
  <figcaption>
    <#if testimonial.photo??><@b.image src=testimonial.photo sizes="64px"/></#if>
    <span>${testimonial.authorName}</span>
  </figcaption>
  <blockquote><p>"${testimonial.text}"</p></blockquote>
</figure>
</#macro>

<#macro faq block>
<@b.section block>
  <div class="b-text">
    <@b.content block.html "b-intro"/>
    <#list faqs as entry>
      <details class="b-faq__entry">
        <summary><span>"${entry.question}"</span><@b.icon "chevron-down"/></summary>
        <p>${entry.answer}</p>
      </details>
    </#list>
  </div>
</@b.section>
</#macro>

<#macro show block isForm>
<#switch block.type>
  <#case "hero"><@hero block isForm/><#break>
  <#case "audience"><@b.items block "b-audience--2"/><#break>
  <#case "contents"><@b.section block><@b.content block.html "b-text"/></@b.section><#break>
  <#case "guarantee"><@b.section block><@b.content block.html "b-text b-panel"/></@b.section><#break>
  <#case "testimonials"><@testimonials block/><#break>
  <#case "faq"><@faq block/><#break>
  <#case "price">
    <@b.section block>
      <div class="b-text b-panel b-centered">
        <@b.content block.html/>
        <#if salesPage.offer.state.name() == "FOR_SALE"><p class="b-price">${salesPage.offer.price}</p></#if>
        <@purchase isForm=isForm withPrice=false/>
        <#if block.parameters.note??><p class="b-note">${block.parameters.note}</p></#if>
      </div>
    </@b.section>
    <#break>
  <#case "cta">
    <@b.section block><div class="b-text b-centered"><@b.content block.html/><@purchase isForm=isForm/></div></@b.section>
    <#break>
</#switch>
</#macro>
