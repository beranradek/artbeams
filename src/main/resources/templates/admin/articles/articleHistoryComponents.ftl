<#-- Shared parts of pages with history of article texts. -->
<#import "/adminComponents.ftl" as c>

<#macro time value><#if value?has_content>${value?string["d.M.yyyy, HH:mm"]}<#else>unknown</#if></#macro>

<#-- Login of the user; the user can be deleted or unknown. -->
<#macro user id logins><#if id?has_content && id != "0">${logins[id]!"deleted user"}<#else>unknown</#if></#macro>

<#-- version = ArchivedArticleTextInfo; without a label only an icon is shown. -->
<#macro restoreForm version article label="">
<#local url = "/admin/articles/${version.articleId}/history/${version.id}/restore">
<#local confirm = "Restore the text replaced on ${version.validTo?string['d.M.yyyy, HH:mm']}? The current text will be saved to the history."
  + article.externalId?has_content?then(" The paired external document will be overwritten, its changes that were not opened in the editor will be lost.", "")>
<#if label?has_content>
<form action="${url}" method="POST" class="admin-icon-form" data-confirm="${confirm}">
  <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
  <button type="submit" class="btn btn-primary btn-sm"><@c.icon "history"/> ${label}</button>
</form>
<#else>
<@c.iconForm url=url iconName="history" title="Restore this version" confirm=confirm />
</#if>
</#macro>
