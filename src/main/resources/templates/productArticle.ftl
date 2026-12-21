<#assign pageStyles = "/static/css/articles.css">
<#assign pageStyles2 = "/static/css/sales-styles.css">
<#import "/newWebLayout.ftl" as layout>
<#import "/payments/checkoutForm.ftl" as checkoutForm>
<@layout.page pageStyles=pageStyles pageStyles2=pageStyles2>

<h1 class="blog-post-title">${article.title!}</h1>

<#if checkoutOptions?? && checkoutOptions?filter(o -> o.provider??)?has_content>
  <#if !checkoutOptions?filter(o -> o.code == "SIMPLESHOP")?has_content>
    <div>${article.body!}</div>
  </#if>
  <@checkoutForm.checkout />
<#else>
  <div>${article.body!}</div>
</#if>

</@layout.page>
