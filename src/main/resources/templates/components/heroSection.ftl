<#macro heroSection>
<!-- Hero Section with enhanced Author -->
<header class="hero-section">
  <div class="container py-5">
    <div class="row align-items-center">
      <div class="col-lg-7 mb-5 mb-lg-0">
        <h1 class="display-4 fw-bold mb-4"><span data-i18n-key="website.title">${xlat['website.title']?no_esc}</span></h1>
        <p class="lead mb-4">
          <span data-i18n-key="website.description">${xlat['website.description']?no_esc}</span>
        </p>
        <div class="hero-cta-buttons d-grid gap-3 d-md-flex">
          <#if xlat['headline.offer.url']??>
            <a href="${xlat['headline.offer.url']?no_esc}" class="btn btn-primary-custom btn-lg px-4"><span data-i18n-key="headline.offer.action">${(xlat['headline.offer.action']!'Více informací')?no_esc}</span></a>
          </#if>
          <#if xlat['contact.url']??>
            <a href="${xlat['contact.url']?no_esc}" class="btn btn-outline-light btn-lg px-4"><span data-i18n-key="hero.contact.button">Kontaktujte mě</span></a>
          </#if>
        </div>
      </div>
      <div class="col-lg-5">
        <div class="card author-card shadow-lg border-0">
          <div class="card-body text-center">
            <img src="/static/images/author.webp"
                 class="author-profile-image mb-3"
                 alt="Autor ${xlat['author.name']?no_esc}"
                 width="200"
                 height="200" />
            <div class="card-title author-name text-secondary-custom mb-2"><span data-i18n-key="author.name">${xlat['author.name']?no_esc}</span></div>
            <p class="card-text text-light"><span data-i18n-key="author.description">${(xlat['author.description']!'Pomohu Vám...')?no_esc}</span></p>
          </div>
        </div>
      </div>
    </div>
  </div>
</header>
</#macro>
