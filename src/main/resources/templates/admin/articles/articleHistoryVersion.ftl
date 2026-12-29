<#import "/adminLayout.ftl" as layout>
<#import "/adminComponents.ftl" as c>
<#import "/admin/articles/articleHistoryComponents.ftl" as h>
<@layout.page>
<#assign info = version.info>

<@c.pageHeader title="Compare versions: ${article.title}">
  <a class="btn btn-outline-secondary btn-sm" href="/admin/articles/${article.id}/history"><@c.icon "chevron-left"/> All versions</a>
  <#-- After an error the text can be restored here, but not in the external document. -->
  <#if !comparison.identical || errorMessage??><@h.restoreForm version=info article=article label="Restore this version" /></#if>
</@c.pageHeader>

<#if errorMessage??><div class="alert alert-danger" role="alert">${errorMessage}</div></#if>

<p class="text-muted">
  <#if info.validFrom??>Written <@h.time info.validFrom /> by <@h.user (info.authorId!"") logins />.<#else>Time and author of the text are not known.</#if>
  Replaced <@h.time info.validTo /> by <@h.user info.replacedBy logins />.
  Size: ${info.size} characters<#if info.editor??>, format: ${info.editor}</#if>.
</p>

<#if comparison.identical>
  <div class="alert alert-info" role="status">This version is the same as the current text.</div>
<#else>
  <p class="admin-diff-legend">
    <span class="admin-diff-removed">&minus; only in this version (${comparison.removedCount})</span>
    <span class="admin-diff-added">+ only in the current text (${comparison.addedCount})</span>
  </p>
  <div class="admin-diff">
  <#list comparison.lines as line>
    <#switch line.type.name()>
      <#case "SKIPPED"><div class="admin-diff-line admin-diff-skipped"><span></span><span>${line.skippedCount} unchanged lines</span></div><#break>
      <#case "REMOVED"><div class="admin-diff-line admin-diff-removed"><span>&minus;</span><del><@parts line /></del></div><#break>
      <#case "ADDED"><div class="admin-diff-line admin-diff-added"><span>+</span><ins><@parts line /></ins></div><#break>
      <#default><div class="admin-diff-line"><span></span><span><@parts line /></span></div>
    </#switch>
  </#list>
  </div>
</#if>

<details class="admin-source">
  <summary>Whole text of this version</summary>
  <#-- Reason: HTML parser ignores the first line end in a pre element, it would be missing in a text that starts with it. -->
  <pre>
${version.bodyEdited}</pre>
</details>
</@layout.page>

<#macro parts line><#list line.parts as part><#if part.changed><mark>${part.text}</mark><#else>${part.text}</#if></#list></#macro>
