<#import "/adminLayout.ftl" as layout><#import "/adminComponents.ftl" as c>
<#macro stepRow step>
  <div class="row g-2 align-items-end mb-2" data-workflow-step>
    <div class="col-md-4">
      <label class="form-label">E-mail template</label>
      <select class="form-select" name="templateId" required>
        <option value="">Choose a template</option>
        <#list templates as template>
          <option value="${template.id}" <#if step?is_hash && step.emailTemplateId == template.id>selected</#if>>${template.templateKey} — ${template.subject}</option>
        </#list>
      </select>
    </div>
    <div class="col-md-2">
      <label class="form-label">Days after trigger</label>
      <input class="form-control" type="number" name="delayDays" min="0" max="3650" required value="<#if step?is_hash>${step.delayDays?c}<#else>0</#if>"/>
    </div>
    <div class="col-md-2">
      <label class="form-label">Send at (local time)</label>
      <input class="form-control" type="time" name="sendTime" value="<#if step?is_hash><#if step.sendTime??>${step.sendTime?string?substring(0, 5)}</#if><#else>09:00</#if>" data-step-send-time/>
    </div>
    <div class="col-md-2">
      <label class="form-label">+ Minutes <span class="text-muted small">(no send time)</span></label>
      <input class="form-control" type="number" name="delayMinutes" min="0" max="525600" required value="<#if step?is_hash>${step.delayMinutes?c}<#else>0</#if>" data-step-delay-minutes/>
    </div>
    <div class="col-md-2 d-flex gap-1">
      <button class="btn btn-outline-secondary flex-fill" type="button" data-preview-workflow-step title="Preview the e-mail in a new tab">Preview</button>
      <button class="btn btn-outline-danger flex-fill" type="button" data-remove-workflow-step>Remove</button>
    </div>
  </div>
</#macro>
<#macro workflowForm workflow action submitLabel>
  <form action="${action}" method="post" class="card mb-4" data-workflow-form>
    <div class="card-body">
      <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
      <div class="row g-2">
        <div class="col-md-4"><label class="form-label">Name</label><input class="form-control" name="name" maxlength="160" required value="<#if workflow?is_hash>${workflow.name}</#if>"/></div>
        <div class="col-md-4"><label class="form-label">Product</label><select class="form-select" name="productId" required><option value="">Choose a product</option><#list products as product><option value="${product.id}" <#if workflow?is_hash && workflow.productId == product.id>selected</#if>>${product.title}</option></#list></select></div>
        <div class="col-md-2 d-flex align-items-end"><div class="form-check mb-2"><input class="form-check-input" type="checkbox" name="active" value="true" id="active-${workflow?is_hash?then(workflow.id, 'new')}" <#if !workflow?is_hash || workflow.active>checked</#if>/><label class="form-check-label" for="active-${workflow?is_hash?then(workflow.id, 'new')}">Active</label></div></div>
      </div>
      <div class="row g-2 mt-1">
        <div class="col-md-4">
          <label class="form-label">Start</label>
          <select class="form-select" name="trigger" required>
            <#assign selectedTrigger = workflow?is_hash?then(workflow.trigger.name(), 'DOWNLOAD')>
            <option value="DOWNLOAD" <#if selectedTrigger == 'DOWNLOAD'>selected</#if>>On product download (once per purchase, free product once per user)</option>
            <option value="ACQUISITION" <#if selectedTrigger == 'ACQUISITION'>selected</#if>>On product acquisition (once per order item)</option>
          </select>
        </div>
        <div class="col-md-4">
          <label class="form-label">Time zone of send times</label>
          <input class="form-control" name="timeZone" maxlength="64" required value="<#if workflow?is_hash>${workflow.timeZone.id}<#else>${defaultTimeZone}</#if>"/>
        </div>
      </div>
      <h3 class="h5 mt-3">Steps</h3>
      <div data-workflow-step-list>
        <#if workflow?is_hash><#list workflow.steps as step><@stepRow step=step/></#list><#else><@stepRow step=""/></#if>
      </div>
      <button class="btn btn-outline-secondary btn-sm" type="button" data-add-workflow-step>Add step</button>
      <button class="btn btn-primary" type="submit">${submitLabel}</button>
    </div>
  </form>
</#macro>
<@layout.page>
  <@c.pageHeader title="E-mail workflows"/>
  <p class="text-muted">A workflow (e-mail series) starts when the product is downloaded (once per purchase; once per user for a free product, which also needs NEWS consent), or once per order item when
    it is acquired. A step with a send time is sent on the given day after the start at this local time (if the time already passed
    on day 0, the next day); a late e-mail is sent at most 3 hours after its send time, otherwise the next day. A step without a send
    time is sent the given days and minutes after the start. Changes apply only to workflows started later. Every e-mail
    gets an unsubscribe link (a footer is added if the template does not contain <code>{{unsubscribeUrl}}</code>).
    Available variables: <code>{{firstName}}</code>, <code>{{lastName}}</code>, <code>{{fullName}}</code>, <code>{{email}}</code>,
    <code>{{productTitle}}</code>, <code>{{unsubscribeUrl}}</code>.</p>
  <#if error?has_content><div class="alert alert-danger" role="alert">${error}</div></#if>
  <#if templates?size == 0><div class="alert alert-warning">Create a non-system e-mail template before creating a workflow.</div></#if>
  <#list workflows as workflow>
    <h2 class="h4" id="workflow-${workflow.id}">${workflow.name}</h2>
    <@workflowForm workflow=workflow action="/admin/email-workflows/${workflow.id}/update" submitLabel="Save workflow"/>
    <form class="mb-4" action="/admin/email-workflows/${workflow.id}/delete" method="post" data-confirm="Delete this workflow? Workflows that have already started can only be deactivated."><input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/><button class="btn btn-outline-danger btn-sm">Delete workflow</button></form>
  <#else><p>No e-mail workflows yet.</p></#list>
  <h2 class="h4 mt-4">Add workflow</h2>
  <@workflowForm workflow="" action="/admin/email-workflows/add" submitLabel="Add workflow"/>
  <template id="workflow-step-template"><@stepRow step=""/></template>
  <script nonce="${_cspNonce}" src="/static/js/email-workflows.js" defer></script>
</@layout.page>
