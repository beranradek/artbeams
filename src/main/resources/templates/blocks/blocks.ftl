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
    <section class="b-type-band b-band b-band--${block.parameters.height!"m"}"<#if block.parameters.id??> id="${block.parameters.id}"</#if>>
      <#if block.parameters.image??>
        <@image src=block.parameters.image class="b-cover b-focus--" + (block.parameters.focus!"center")/>
      </#if>
      <@content block.html "b-band__text"/>
    </section>
    <#break>
  <#case "images">
    <@section block "b-images--" + (block.parameters.layout!"row")>
      <div class="b-wide b-images__list b-images__list--${block.images?size}">
        <#list block.images as photo>
          <figure>
            <#local sizes = "(min-width: 768px) ${(1080 / block.images?size)?floor?c}px, 100vw">
            <#if (block.parameters.layout!"") == "pages">
              <#-- A page of a document has a small text, a click opens it in the full size. -->
              <a href="${photo.source?keep_before("#")}" target="_blank" rel="noopener"<#if !photo.alt?has_content> aria-label="Otevřít v plné velikosti"</#if>><@image src=photo.source alt=photo.alt sizes=sizes/></a>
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
    <@items block "b-facts--${block.items?size}"/>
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
