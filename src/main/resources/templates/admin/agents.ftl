<#import "/adminLayout.ftl" as layout>
<#import "/adminComponents.ftl" as c>
<@layout.page>

<@c.pageHeader title="Connected AI agents" count="${agents?size}" countLabel="Agents with access" />

<#if serverProblem?has_content>
<div class="alert alert-warning" role="alert">Agents cannot connect. ${serverProblem}</div>
<#else>
<p>These applications can work in the administration in the name of the user. Address of the server for a new connection: <code>${serverUrl}</code></p>
</#if>

<@c.table>
  <thead>
    <tr>
      <th scope="col">Application</th>
      <th scope="col">User</th>
      <th scope="col">Allowed</th>
      <th scope="col">Connected</th>
      <th scope="col">Last renewed</th>
      <th scope="col">Ends without use</th>
      <th scope="col"></th>
    </tr>
  </thead>
  <tbody>
<#list agents as agent>
    <tr>
      <td>${agent.clientName}</td>
      <td>${logins[agent.userId]!agent.userId}</td>
      <td><#list agent.scopes as scope>${scope}<#sep>, </#list></td>
      <td>${agent.created?string["d.M.yyyy, HH:mm"]}</td>
      <td>${agent.modified?string["d.M.yyyy, HH:mm"]}</td>
      <td>${agent.expires?string["d.M.yyyy, HH:mm"]}</td>
      <td>
        <form action="/admin/agents/${agent.id}/revoke" method="post">
          <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
          <button type="submit" class="btn btn-sm btn-outline-danger text-nowrap">End access</button>
        </form>
      </td>
    </tr>
<#else>
    <@c.emptyRow colspan=7 message="No application has access." />
</#list>
  </tbody>
</@c.table>

</@layout.page>
