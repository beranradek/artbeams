<#import "/adminLayout.ftl" as layout>
<@layout.page>

<h1>Order ${order.orderNumber}</h1>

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

<#if paymentMessage??>
  <div class="alert alert-info" role="status">${paymentMessage?html}</div>
</#if>

<#if payments?? && payments?has_content>
<div class="row mb-4">
  <div class="col-md-12">
    <h3>Gateway Payments</h3>
    <div class="table-responsive">
      <table class="table table-sm align-middle">
        <thead>
          <tr>
            <th>Created</th>
            <th>Provider</th>
            <th>Reference</th>
            <th>Method</th>
            <th>Status</th>
            <th>Amount</th>
            <th>Mode</th>
            <th>Last check</th>
            <th></th>
          </tr>
        </thead>
        <tbody>
          <#list payments as payment>
            <tr>
              <td>${payment.created?string["d.M.yyyy, HH:mm:ss"]}</td>
              <td>${payment.provider.name()}</td>
              <td>${(payment.providerReference!"-")?html}</td>
              <td>${payment.method.label?html}</td>
              <td>
                <span class="badge <#if payment.status.name() == "PAID">text-bg-success<#elseif payment.status.name() == "PENDING">text-bg-info<#elseif payment.status.name() == "REFUNDED">text-bg-warning<#else>text-bg-secondary</#if>">${payment.status.name()}</span>
                <#if payment.errorReason??><br/><small class="text-muted">${payment.errorReason?html}</small></#if>
              </td>
              <td>${(payment.amount.value / 100)?string["0.00"]} ${payment.amount.currency}</td>
              <td><#if payment.test><span class="badge text-bg-warning">TEST</span><#else>production</#if></td>
              <td><#if payment.statusChecked??>${payment.statusChecked?string["d.M.yyyy, HH:mm:ss"]}<#else>-</#if></td>
              <td class="text-nowrap">
                <#if payment.providerReference??>
                  <form action="/admin/orders/${order.id}/payments/${payment.id}/check" method="POST" class="d-inline">
                    <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
                    <button type="submit" class="btn btn-sm btn-outline-secondary">Check status</button>
                  </form>
                </#if>
                <#if payment.status.name() == "PAID" && order.state.name() != "REFUNDED">
                  <form action="/admin/orders/${order.id}/payments/${payment.id}/refund" method="POST" class="d-inline admin-refund-form">
                    <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
                    <button type="submit" class="btn btn-sm btn-outline-danger">Refund full amount</button>
                  </form>
                </#if>
              </td>
            </tr>
          </#list>
        </tbody>
      </table>
    </div>
  </div>
</div>
<script nonce="${_cspNonce}">
  document.querySelectorAll('.admin-refund-form').forEach(function (form) {
    form.addEventListener('submit', function (event) {
      if (!confirm('Refund the full amount through the payment gateway? This cannot be undone.')) {
        event.preventDefault();
      }
    });
  });
</script>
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
