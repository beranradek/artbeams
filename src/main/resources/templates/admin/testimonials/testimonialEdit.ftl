<#import "/adminLayout.ftl" as layout>
<#import "/adminComponents.ftl" as c>
<#import "/forms.ftl" as forms>
<@layout.page>
<#assign fields = editForm.fields>
<#assign baseUrl = "/admin/products/${product.id}/testimonials">

<#if problems?has_content>
  <div class="alert alert-danger" role="alert">
    <#list problems as problem><div>${problem}</div></#list>
  </div>
</#if>

<@c.pageHeader title="Testimonial: ${product.title}">
  <a class="btn btn-outline-secondary btn-sm" href="${baseUrl}"><@c.icon "chevron-left"/> Testimonials</a>
</@c.pageHeader>

<form action="${baseUrl}/save" method="post" class="form-horizontal">
  <input type="hidden" name="${fields.id.name}" value="${fields.id.value!}"/>
  <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
  <div class="form-group row">
    <label for="${fields.authorName.elementId}" class="col-sm-2 col-form-label">Author *</label>
    <div class="col-sm-6">
      <input type="text" name="${fields.authorName.name}" value="${fields.authorName.value!}" id="${fields.authorName.elementId}"
        maxlength="128" required class="form-control"/>
    </div>
  </div>
  <div class="form-group row">
    <label for="${fields.text.elementId}" class="col-sm-2 col-form-label">Text *</label>
    <div class="col-sm-8">
      <textarea name="${fields.text.name}" id="${fields.text.elementId}" rows="10" required class="form-control">
${fields.text.value!}</textarea>
      <small class="form-text text-muted">Plain text. Keep the words of the author, the page shows them as they are.</small>
    </div>
  </div>
  <div class="form-group row">
    <label for="${fields.photo.elementId}" class="col-sm-2 col-form-label">Photo</label>
    <div class="col-sm-6">
      <input type="text" name="${fields.photo.name}" value="${fields.photo.value!}" id="${fields.photo.elementId}" maxlength="255"
        placeholder="/media/name.jpg" class="form-control"/>
      <small class="form-text text-muted">Path of a photo from media or from /static/images/. Empty: no photo.
        Use a photo only when the author agreed.</small>
    </div>
  </div>
  <div class="form-group row">
    <label for="${fields.sortOrder.elementId}" class="col-sm-2 col-form-label">Order</label>
    <div class="col-sm-2">
      <input type="number" name="${fields.sortOrder.name}" value="${fields.sortOrder.value!}" id="${fields.sortOrder.elementId}"
        class="form-control"/>
    </div>
  </div>
  <@forms.inputCheckbox field=fields.published label="Published" labelFix=false inputDivClass="col-sm-6"
    help="When it is off, the testimonial stays here but the website does not show it." />
  <div class="form-group row">
    <div class="col-sm-2 col-form-label"></div>
    <div class="col-sm-6"><button type="submit" class="btn btn-primary">Save</button></div>
  </div>
</form>
</@layout.page>
