<#import "/adminLayout.ftl" as layout>
<#import "/adminComponents.ftl" as c>
<@layout.page>

<@c.pageHeader title="Background Tasks" count=resultPage.pagination.totalCount?string countLabel="Number of tasks" />

<#if infoMessage??><div class="alert alert-info" role="status">${infoMessage}</div></#if>

<@c.filterBar action="/admin/background-tasks" clearUrl="/admin/background-tasks">
  <@c.filterField label="Kind" forId="kind" grow=true>
    <select name="kind" id="kind" class="form-select">
      <option value="">(any)</option>
      <#list kinds as k>
        <option value="${k}" <#if selectedKind == k>selected</#if>>${k}</option>
      </#list>
    </select>
  </@c.filterField>
  <@c.filterField label="Status" forId="status">
    <select name="status" id="status" class="form-select">
      <option value="">(any)</option>
      <#list statuses as s>
        <option value="${s}" <#if selectedStatus == s>selected</#if>>${s}</option>
      </#list>
    </select>
  </@c.filterField>
</@c.filterBar>

<#assign filterParams = "kind=${selectedKind?url}&status=${selectedStatus?url}">
<@c.table>
  <thead>
    <tr>
      <th scope="col">Kind</th>
      <th scope="col">Belongs to</th>
      <th scope="col">Status</th>
      <th scope="col">Attempts</th>
      <th scope="col">Created</th>
      <th scope="col">Next attempt</th>
      <th scope="col">Finished</th>
      <th scope="col">Last error</th>
      <th scope="col" class="admin-col-actions">Actions</th>
    </tr>
  </thead>
  <tbody>
  <#list resultPage.records as item>
    <#assign task = item.task>
    <tr>
      <td class="text-nowrap">${task.kind}</td>
      <td>
        <#list item.links as link>
          <div><a href="${link.url}">${link.label}</a></div>
        <#else>
          <span class="text-muted small">${task.key}</span>
        </#list>
      </td>
      <td><@taskState item /></td>
      <td class="text-nowrap">${task.attempts?c}<#if item.maxAttempts??> / ${item.maxAttempts?c}</#if></td>
      <td class="text-nowrap"><@time task.created! /></td>
      <td class="text-nowrap"><#if item.inProgress>-<#else><@time task.nextAttemptAt! /></#if></td>
      <td class="text-nowrap"><@time task.finishedAt! /></td>
      <td class="admin-col-text text-break">${task.lastError!"-"}</td>
      <td class="admin-col-actions">
        <@c.rowActions>
          <#if item.canBeRestarted>
            <@c.iconForm url="/admin/background-tasks/${task.id}/restart?${filterParams}" iconName="refresh" title="Start again" confirm="Start this task again with all attempts?" />
          </#if>
          <#if item.canBeCancelled>
            <@c.iconForm url="/admin/background-tasks/${task.id}/cancel?${filterParams}" iconName="x" title="Cancel" confirm="Cancel this task? It will be done only if the same action is requested again." danger=true />
          </#if>
        </@c.rowActions>
      </td>
    </tr>
  <#else>
    <@c.emptyRow colspan=9 message="No tasks found." />
  </#list>
  </tbody>
</@c.table>

<@c.pagination resultPage.pagination "&${filterParams}" />
</@layout.page>

<#macro time value><#if value?has_content>${value?string["d.M.yyyy, HH:mm"]}<#else>-</#if></#macro>

<#macro taskState item>
<#switch item.task.status.name()>
  <#case "DONE"><span class="badge text-bg-success">Done</span><#break>
  <#case "FAILED"><span class="badge text-bg-danger">Failed</span><#break>
  <#case "CANCELLED"><span class="badge text-bg-secondary">Cancelled</span><#break>
  <#default>
    <#if item.inProgress>
      <span class="badge text-bg-info">In progress</span>
    <#elseif item.task.lastError??>
      <span class="badge text-bg-warning">Failed, will be repeated</span>
    <#else>
      <span class="badge text-bg-light border">Waiting</span>
    </#if>
</#switch>
</#macro>
