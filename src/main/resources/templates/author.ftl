<#macro author>
<div class="card mb-3 author">
  <div class="row g-0">
    <div class="col-md-1">
      <img alt="${xlat['author.name']?no_esc}" src="${xlat['author.img.src']?no_esc}" loading="lazy" width="${xlat['author.img.width']?no_esc}" height="${xlat['author.img.height']?no_esc}" class="img-fluid rounded-start avatar" />
    </div>
    <div class="col-md-11">
      <div class="card-body">
        <strong class="card-title text-gray-dark"><span data-i18n-key="author.name">${xlat['author.name']?no_esc}</span></strong>
        <p class="card-text"><small class="text-body-secondary"><span data-i18n-key="author.about">${xlat['author.about']?no_esc}</span></small></p>
      </div>
    </div>
  </div>
</div>
</#macro>
