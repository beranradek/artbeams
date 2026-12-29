<#import "/adminLayout.ftl" as layout>
<#import "/adminComponents.ftl" as c>
<@layout.page>
<#assign baseUrl = "/admin/products/${product.id}/testimonials">

<@c.pageHeader title="Testimonials: ${product.title}" count="${testimonials?size}" countLabel="Total testimonials">
  <a class="btn btn-outline-secondary btn-sm" href="/admin/products/${product.id}/edit"><@c.icon "chevron-left"/> Product</a>
  <@c.newButton url="${baseUrl}/${emptyId}/edit" label="New Testimonial" />
</@c.pageHeader>

<@c.table>
  <thead>
    <tr>
      <th scope="col">#</th>
      <th scope="col">Author</th>
      <th scope="col" class="d-none d-md-table-cell">Text</th>
      <th scope="col">State</th>
      <th scope="col">Last modified</th>
      <th scope="col" class="admin-col-actions">Actions</th>
    </tr>
  </thead>
  <tbody>
<#list testimonials as testimonial>
    <tr>
      <td>${testimonial.sortOrder}</td>
      <td>
        <div class="d-flex align-items-center gap-2">
          <#if testimonial.photo??>
            <img src="${testimonial.photo}" alt="" width="40" height="40" class="rounded-circle object-fit-cover d-none d-md-block"/>
          </#if>
          <span>${testimonial.authorName}</span>
        </div>
      </td>
      <td class="d-none d-md-table-cell admin-col-text">${testimonial.text?truncate(120, "...")}</td>
      <td>
        <#if testimonial.published>
          <span class="badge text-bg-success">Published</span>
        <#else>
          <span class="badge text-bg-secondary">Hidden</span>
        </#if>
      </td>
      <td class="text-nowrap">${testimonial.common.modified?string["d.M.yyyy, HH:mm"]}</td>
      <td class="admin-col-actions">
        <@c.rowActions>
          <@c.editLink url="${baseUrl}/${testimonial.id}/edit" />
          <#if testimonial.published>
            <@c.iconForm url="${baseUrl}/${testimonial.id}/published?value=false" iconName="eye-off" title="Hide on the website" />
          <#else>
            <@c.iconForm url="${baseUrl}/${testimonial.id}/published?value=true" iconName="eye" title="Publish on the website" />
          </#if>
          <@c.deleteForm url="${baseUrl}/${testimonial.id}/delete"
            confirm="Delete the testimonial of ${testimonial.authorName}? It cannot be restored. You can hide it instead." />
        </@c.rowActions>
      </td>
    </tr>
<#else>
    <@c.emptyRow colspan=6 message="No testimonials yet." />
</#list>
  </tbody>
</@c.table>
</@layout.page>
