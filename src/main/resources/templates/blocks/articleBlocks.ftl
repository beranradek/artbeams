<#-- Text of an ordinary article, stored in articles.body. It must not use data of the request. -->
<#import "/blocks/blocks.ftl" as blocks>
<div class="blocks blocks--article">
<#list sections as block>
<@blocks.show block=block authorName=authorName/>
</#list>
</div>
