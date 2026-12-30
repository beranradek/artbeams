<#-- Blocks that can be used in any article. They get BlockView, its HTML is safe. They must not use data of the request. -->

<#macro section block class="">
<section class="b-section b-section--${block.tone!"none"} b-type-${block.type}<#if class?has_content> ${class}</#if>"<#if block.parameters.id??> id="${block.parameters.id}"</#if>>
  <#nested>
</section>
</#macro>

<#macro content html class="">
<#if html?has_content>
<div class="block-content<#if class?has_content> ${class}</#if>">
${html?no_esc}
</div>
</#if>
</#macro>

<#-- Photos from media are stored in more sizes, the browser takes the one that it needs. -->
<#macro image src alt="" class="" sizes="100vw" lazy=true>
<#local path = src?keep_before("#")>
<img src="${path}"<#if path?starts_with("/media/") && !path?contains("?")>
  srcset="${path}?size=400 400w, ${path}?size=800 800w, ${path}?size=1200 1200w" sizes="${sizes}"</#if> alt="${alt}"<#if class?has_content>
  class="${class}"</#if><#if lazy> loading="lazy"</#if>/>
</#macro>

<#-- Address of the largest stored size. -->
<#macro largeImage src><#local path = src?keep_before("#")><#if path?starts_with("/media/")>${path?keep_before("?")}?size=1200<#else>${path}</#if></#macro>

<#-- Facts in one small line. -->
<#macro smallFacts block>
<ul class="b-small-facts">
  <#list block.items as fact>
    <li<#if fact.icon??> class="b-small-facts__item--icon"</#if>><#if fact.icon??><@icon fact.icon/></#if><span>${fact.title?no_esc}</span></li>
  </#list>
</ul>
</#macro>

<#macro icon name>
<svg class="b-icon" aria-hidden="true"><use href="#icon-${name}"></use></svg>
</#macro>

<#macro item item class="">
<div class="b-item<#if class?has_content> ${class}</#if>">
  <#if item.icon??><span class="b-item__icon"><@icon item.icon/></span></#if>
  <div class="b-item__body">
    <h3>${item.title?no_esc}</h3>
    <@content item.html/>
  </div>
</div>
</#macro>

<#macro items block class>
<@section block class>
  <div class="b-wide">
    <@content block.html "b-intro"/>
    <div class="b-items">
      <#list block.items as blockItem><@item blockItem/></#list>
    </div>
  </div>
</@section>
</#macro>

<#macro person block name="">
<@section block "b-person">
  <div class="b-wide b-person__inner">
    <#if block.parameters.photo??>
      <div class="b-person__photo">
        <@image src=block.parameters.photo alt=name sizes="220px"/>
        <#if name?has_content><p class="b-person__name">${name}</p></#if>
      </div>
    </#if>
    <@content block.html/>
  </div>
</@section>
</#macro>

<#-- Prints a general block. Nested content is used for a block of another type. -->
<#macro show block authorName="">
<#switch block.type>
  <#case "text">
    <@section block><@content block.html "b-text" + ((block.parameters.lead!"") == "true")?then(" b-text--lead", "")/></@section>
    <#break>
  <#case "band">
    <#local isFixed = (block.parameters.effect!"") == "fixed">
    <section class="b-type-band b-band b-band--${block.parameters.height!"m"}<#if isFixed> b-band--fixed</#if>"<#if block.parameters.id??> id="${block.parameters.id}"</#if>>
      <#if block.parameters.image??>
        <#-- A fixed photo fills the whole window, the largest prepared size (1200) would be blurred. Condition as in blocks.css. -->
        <#if isFixed>
        <picture>
          <source media="(min-width: 1024px) and (hover: hover) and (pointer: fine) and (prefers-reduced-motion: no-preference)" srcset="${block.parameters.image?keep_before("#")}">
        </#if>
        <@image src=block.parameters.image class="b-cover b-focus--" + (block.parameters.focus!"center")/>
        <#if isFixed>
        </picture>
        </#if>
      </#if>
      <@content block.html "b-band__text"/>
    </section>
    <#break>
  <#case "images">
    <#local isPages = (block.parameters.layout!"") == "pages">
    <#local hasGallery = (block.parameters.gallery!isPages?c) == "true">
    <@section block "b-images--" + (block.parameters.layout!"row")>
      <@content block.imagesIntro "b-intro"/>
      <div class="b-wide b-images__list b-images__list--${block.images?size}"<#if hasGallery> data-gallery="${isPages?then("pages", "photos")}"</#if>>
        <#-- Reason: the numbers of columns are in blocks.css, one image or 2 columns for 2 and 4 images, else 3 columns. -->
        <#local columns = block.images?size?switch(1, 1, 2, 2, 4, 2, 3)>
        <#local phoneWidth = (isPages && block.images?size gt 4)?then("50vw", "100vw")>
        <#local sizes = "(min-width: 768px) ${(isPages?then(1200, 1080) / columns)?floor?c}px, ${phoneWidth}">
        <#list block.images as photo>
          <figure>
            <#if hasGallery>
              <#-- The script blocks.js opens the large view, without it the link opens the photo. -->
              <a href="<@largeImage photo.source/>" target="_blank" rel="noopener"<#if !photo.alt?has_content> aria-label="Otevřít v plné velikosti"</#if>><@image src=photo.source alt=photo.alt sizes=sizes/></a>
            <#else>
              <@image src=photo.source alt=photo.alt sizes=sizes/>
            </#if>
            <#if photo.title??><figcaption>${photo.title}</figcaption></#if>
          </figure>
        </#list>
      </div>
    </@section>
    <#break>
  <#case "cards">
    <@items block "b-cards--" + (block.parameters.layout!"grid")/>
    <#break>
  <#case "facts">
    <#if (block.parameters.layout!"strip") == "strip">
      <@items block "b-facts--${block.items?size}"/>
    <#else>
      <@section block "b-small-facts-section"><div class="b-wide"><@content block.html "b-intro"/><@smallFacts block/></div></@section>
    </#if>
    <#break>
  <#case "checklist">
    <@section block "b-checklist--" + (block.parameters.columns!"1")><@content block.html "b-text"/></@section>
    <#break>
  <#case "author">
    <@person block authorName/>
    <#break>
  <#case "promise">
    <@person block/>
    <#break>
  <#default>
    <#nested>
</#switch>
</#macro>
