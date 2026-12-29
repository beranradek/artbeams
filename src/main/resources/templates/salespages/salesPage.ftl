<#-- Page of a product whose article has the format "Markdown with blocks". -->
<#import "/newWebLayout.ftl" as layout>
<#import "/blocks/blocks.ftl" as blocks>
<#import "/salespages/salesBlocks.ftl" as salesBlocks>
<@layout.page pageStyles="/static/css/blocks.css?v1" fullWidth=true>
<div class="blocks sales-page">
  <#list salesPage.sections as block>
    <@blocks.show block=block authorName=xlat['author.name']!"">
      <@salesBlocks.show block block?index == salesPage.formSection!-1/>
    </@blocks.show>
  </#list>
</div>
</@layout.page>
