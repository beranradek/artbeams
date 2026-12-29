<#import "/adminLayout.ftl" as layout>
<@layout.page>
<h1>Blocks in texts</h1>

<p>Set the format of the article to <strong>Markdown with blocks</strong>. All ordinary Markdown works. A block starts with a line
  <code>::: name parameter="value"</code> and ends with a line <code>:::</code>. A block cannot be in another block.</p>
<ul>
  <li>An item of a block starts with a heading <code>### Title</code>. It can have an icon: <code>### Title {icon=moon}</code>.
    Icons: <#list icons as icon><code>${icon}</code><#sep>, </#list>.</li>
  <li>In a heading, <code>*text*</code> has another colour.</li>
  <li>At the end of a paragraph: <code>{.text-box}</code>, <code>{.text-box-bordered}</code>, <code>{.text-box-bordered-only}</code>,
    <code>{.centered}</code>. Other attributes and HTML are not allowed.</li>
  <li>On the page of a product, these marks show its current data:
    <#list placeholders as name><code>${"{{" + name + "}}"}</code><#sep>, </#list>.</li>
  <li>Text outside of blocks is the block <code>text</code>.</li>
</ul>

<#list samples as sample>
<section class="mb-4">
  <h2 class="h4">${sample.name}</h2>
  <p>${sample.description}.<#if sample.forProduct> Only for the page of a product.</#if></p>
  <pre class="border rounded p-3 bg-light">${sample.text}</pre>
  <ul>
    <#list sample.parameters as name, expected><li><code>${name}</code>: ${expected}</li></#list>
  </ul>
</section>
</#list>
</@layout.page>
