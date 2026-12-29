<#import "/adminLayout.ftl" as layout>
<#import "/adminComponents.ftl" as c>
<#import "/admin/articles/articleHistoryComponents.ftl" as h>
<@layout.page>

<@c.pageHeader title="Text history: ${article.title}" count=resultPage.pagination.totalCount?string countLabel="Number of versions">
  <a class="btn btn-outline-secondary btn-sm" href="/admin/articles/${article.id}/edit?saveWithinEditor=1"><@c.icon "pencil"/> Back to editor</a>
</@c.pageHeader>

<@c.table>
  <thead>
    <tr>
      <th scope="col">Replaced</th>
      <th scope="col">Replaced by</th>
      <th scope="col">Written</th>
      <th scope="col">Author</th>
      <th scope="col">Size</th>
      <th scope="col" class="admin-col-actions">Actions</th>
    </tr>
  </thead>
  <tbody>
  <#list resultPage.records as version>
    <#assign versionUrl = "/admin/articles/${article.id}/history/${version.id}">
    <tr>
      <td class="text-nowrap"><a href="${versionUrl}"><@h.time version.validTo /></a></td>
      <td><@h.user version.replacedBy logins /></td>
      <td class="text-nowrap"><@h.time version.validFrom!"" /></td>
      <td><@h.user (version.authorId!"") logins /></td>
      <td class="text-nowrap">${version.size} characters</td>
      <td class="admin-col-actions">
        <@c.rowActions>
          <a href="${versionUrl}" class="admin-icon-btn" title="Compare with the current text" aria-label="Compare with the current text"><@c.icon "search"/></a>
          <@h.restoreForm version article />
        </@c.rowActions>
      </td>
    </tr>
  <#else>
    <@c.emptyRow colspan=6 message="No older versions of the text." />
  </#list>
  </tbody>
</@c.table>

<@c.pagination resultPage.pagination />
</@layout.page>
