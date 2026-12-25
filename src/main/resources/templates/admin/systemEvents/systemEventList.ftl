<#import "/adminLayout.ftl" as layout>
<#import "/adminComponents.ftl" as c>
<@layout.page>

<@c.pageHeader title="System Events" />

<@c.filterBar action="/admin/system-events" clearUrl="/admin/system-events">
  <@c.filterField label="Severity" forId="severity">
    <select name="severity" id="severity" class="form-select">
      <option value="">(any)</option>
      <#list severities as s>
        <option value="${s}" <#if selectedSeverity == s>selected</#if>>${s}</option>
      </#list>
    </select>
  </@c.filterField>
  <@c.filterField label="Event type" forId="eventType" grow=true>
    <select name="eventType" id="eventType" class="form-select">
      <option value="">(any)</option>
      <#list eventTypes as t>
        <option value="${t}" <#if selectedEventType == t>selected</#if>>${t}</option>
      </#list>
    </select>
  </@c.filterField>
  <@c.filterField label="From" forId="startDate">
    <input type="date" class="form-control" id="startDate" name="startDate" value="${selectedStartDate}"/>
  </@c.filterField>
  <@c.filterField label="To" forId="endDate">
    <input type="date" class="form-control" id="endDate" name="endDate" value="${selectedEndDate}"/>
  </@c.filterField>
</@c.filterBar>

<@c.table>
  <thead>
    <tr>
      <th scope="col">Time</th>
      <th scope="col">Severity</th>
      <th scope="col">Type</th>
      <th scope="col">Message</th>
      <th scope="col">User</th>
      <th scope="col">Entity</th>
    </tr>
  </thead>
  <tbody>
  <#list resultPage.records as e>
    <tr>
      <td class="text-nowrap">${e.eventTime?string["yyyy-MM-dd HH:mm:ss"]}</td>
      <td>${e.severity}</td>
      <td>${e.eventType}</td>
      <td>
        <div><strong>${e.message}</strong></div>
        <#if e.origin??><div class="text-muted small">Origin: ${e.origin}</div></#if>
        <#if e.ipAddress??><div class="text-muted small">IP: ${e.ipAddress}</div></#if>
        <#if e.details??><details class="mt-1"><summary>details</summary><pre class="mt-2">${e.details}</pre></details></#if>
        <#if e.stackTrace??><details class="mt-1"><summary>stack trace</summary><pre class="mt-2">${e.stackTrace}</pre></details></#if>
      </td>
      <td>${e.userId!""}</td>
      <td><#if e.entityType??>${e.entityType}:${e.entityId!""}</#if></td>
    </tr>
  <#else>
    <@c.emptyRow colspan=6 message="No events found." />
  </#list>
  </tbody>
</@c.table>

<#-- Preserve filters in pagination -->
<@c.pagination resultPage.pagination "&severity=${selectedSeverity?url}&eventType=${selectedEventType?url}&startDate=${selectedStartDate?url}&endDate=${selectedEndDate?url}" />
</@layout.page>
