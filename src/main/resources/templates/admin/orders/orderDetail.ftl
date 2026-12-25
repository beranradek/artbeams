<#import "/adminLayout.ftl" as layout>
<#import "/adminComponents.ftl" as c>
<@layout.page>

<h1>Order ${order.orderNumber}</h1>

<#if infoMessage??><div class="alert alert-info" role="status">${infoMessage}</div></#if>

<div class="row mb-4">
  <div class="col-md-6">
    <h3>Order Information</h3>
    <table class="table">
      <tr>
        <th>Order Number:</th>
        <td>${order.orderNumber}</td>
      </tr>
      <tr>
        <th>Order Time:</th>
        <td>${order.orderTime?string["d.M.yyyy, HH:mm"]}</td>
      </tr>
      <tr>
        <th>User:</th>
        <td>
          <#if order.createdBy??>
            ${order.createdBy.login}
            <#if order.createdBy.name??>
              <br/>${order.createdBy.name}
            </#if>
          </#if>
        </td>
      </tr>
      <tr>
        <th>State:</th>
        <td>
          <#if order.state.name() == "REFUNDED">
            <span class="badge text-bg-warning">REFUNDED</span>
          <#else>
            <form action="/admin/orders/${order.id}/state" method="POST">
              <select name="state" class="form-select form-select-sm admin-state-select">
                <#list orderStates as state>
                  <option value="${state}"<#if state == order.state.name()> selected</#if>>${state}</option>
                </#list>
              </select>
              <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
            </form>
          </#if>
        </td>
      </tr>
      <tr>
        <th>Price:</th>
        <td>${order.price}</td>
      </tr>
      <tr>
        <th>Paid Time:</th>
        <td>
          <#if order.paidTime??>
            ${order.paidTime?string["d.M.yyyy, HH:mm:ss"]}
          <#else>
            <em>Not paid yet</em>
          </#if>
        </td>
      </tr>
      <tr>
        <th>Payment Method:</th>
        <td>
          <#if order.paymentMethod??>
            ${order.paymentMethod.label} (${order.paymentMethod.name()})
          <#else>
            <em>Not specified</em>
          </#if>
        </td>
      </tr>
    </table>
  </div>

  <div class="col-md-6">
    <h3>Order Items</h3>
    <table class="table">
      <thead>
        <tr>
          <th>Product</th>
          <th>Quantity</th>
          <th>Downloaded</th>
        </tr>
      </thead>
      <tbody>
        <#list order.items as item>
          <tr>
            <td>${item.productName}</td>
            <td>${item.quantity}</td>
            <td>
              <#if item.downloaded??>
                ${item.downloaded?string["d.M.yyyy, HH:mm"]}
              <#else>
                -
              </#if>
            </td>
          </tr>
        </#list>
      </tbody>
    </table>
  </div>
</div>

<#if order.state.isAfterPayment() || postPaymentTasks?has_content>
<div class="row mb-4">
  <div class="col-md-12">
    <h3>Steps After Payment</h3>
    <#assign hasOtherFailedStep = false>
    <@c.table>
      <thead>
        <tr>
          <th scope="col">Step</th>
          <th scope="col">State</th>
          <th scope="col">Attempts</th>
          <th scope="col">Finished</th>
          <th scope="col">Next attempt</th>
          <th scope="col">Last error</th>
        </tr>
      </thead>
      <tbody>
      <#list postPaymentTasks as task>
        <#if task.status.name() == "FAILED" && task.type.name() != "ACCESS_EMAIL"><#assign hasOtherFailedStep = true></#if>
        <tr>
          <td>${task.type.label}</td>
          <td><@c.postPaymentState task maxAttempts /></td>
          <td>${task.attempts}</td>
          <td class="text-nowrap"><#if task.finishedAt??>${task.finishedAt?string["d.M.yyyy, HH:mm"]}<#else>-</#if></td>
          <td class="text-nowrap"><#if task.nextAttemptAt??>${task.nextAttemptAt?string["d.M.yyyy, HH:mm"]}<#else>-</#if></td>
          <td>${task.lastError!"-"}</td>
        </tr>
      <#else>
        <@c.emptyRow colspan=6 message="No records. The order was paid before these steps were recorded." />
      </#list>
      </tbody>
    </@c.table>
    <#if order.state.isAfterPayment()>
    <div class="d-flex flex-wrap gap-2 mt-2">
      <form action="/admin/orders/${order.id}/access-email" method="POST" data-confirm="Send the access e-mail to the customer again?">
        <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
        <button type="submit" class="btn btn-primary">Send access e-mail again</button>
      </form>
      <#if hasOtherFailedStep>
      <form action="/admin/orders/${order.id}/failed-steps" method="POST">
        <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
        <button type="submit" class="btn btn-outline-primary">Repeat other failed steps</button>
      </form>
      </#if>
    </div>
    </#if>
  </div>
</div>
</#if>

<div class="row">
  <div class="col-md-12">
    <h3>Admin Notes</h3>
    <form action="/admin/orders/${order.id}/notes" method="POST">
      <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
      <div class="form-group">
        <textarea name="notes" class="form-control" rows="5" placeholder="Add admin notes here...">${order.notes!}</textarea>
      </div>
      <button type="submit" class="btn btn-primary">Save Notes</button>
      <a href="/admin/orders" class="btn btn-outline-secondary">Back to List</a>
    </form>
  </div>
</div>

</@layout.page>
