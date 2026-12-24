<#macro modernFooter>
<#import "/forms.ftl" as forms />
<!-- Footer -->
<footer class="page-footer pt-5 pb-4">
  <div class="container">
    <div class="row">
      <div class="col-lg-3 col-md-6 mb-4 mb-md-0">
        <h5 class="footer-heading text-uppercase mb-4"><span data-i18n-key="website.title">${xlat['website.title']?no_esc}</span></h5>
        <p><span data-i18n-key="website.purpose">${xlat['website.purpose']?no_esc}</span></p>
        <div class="mt-4">
          <#if xlat['fb.page.url']??>
            <a href="${xlat['fb.page.url']?no_esc}" class="footer-social-icon"
               aria-label="Facebook ${xlat['website.title']?no_esc}"><svg class="icon" aria-hidden="true"><use href="#icon-facebook"></use></svg></a>
          </#if>
          <#if xlat['instagram.url']??>
            <a href="${xlat['instagram.url']?no_esc}" class="footer-social-icon"
               aria-label="Instagram ${xlat['website.title']?no_esc}"><svg class="icon" aria-hidden="true"><use href="#icon-instagram"></use></svg></a>
          </#if>
          <#if xlat['twitter.url']??>
            <a href="${xlat['twitter.url']?no_esc}" class="footer-social-icon"
               aria-label="Twitter ${xlat['website.title']?no_esc}"><svg class="icon" aria-hidden="true"><use href="#icon-twitter"></use></svg></a>
          </#if>
          <#if xlat['youtube.url']??>
            <a href="${xlat['youtube.url']?no_esc}" class="footer-social-icon"
               aria-label="YouTube ${xlat['website.title']?no_esc}"><svg class="icon" aria-hidden="true"><use href="#icon-youtube"></use></svg></a>
          </#if>
        </div>
      </div>

      <#-- TBD: Not useful with only blog link. Maybe create list of e-books?
      <div class="col-lg-3 col-md-6 mb-4 mb-md-0">
        <h5 class="footer-heading text-uppercase mb-4">Užitečné odkazy</h5>
        <ul class="list-unstyled">
          <li>
            <a href="/" class="footer-link">Blog</a>
          </li>
          <#if xlat['author.url']??>
          <li>
            <a href="${xlat['author.url']?no_esc}" class="footer-link">O mně</a>
          </li>
          </#if>
          <#if xlat['products.url']??>
          <li>
            <a href="${xlat['products.url']?no_esc}" class="footer-link">E-booky</a>
          </li>
          </#if>
          <#if xlat['contact.url']??>
          <li>
            <a href="${xlat['contact.url']?no_esc}" class="footer-link">Kontakt</a>
          </li>
          </#if>
        </ul>
      </div>
      -->

      <#if articleCategories??>
      <div class="col-lg-3 col-md-6 mb-4 mb-md-0">
        <h5 class="footer-heading text-uppercase mb-4"><span data-i18n-key="footer.categories.heading">Rubriky</span></h5>
        <ul class="list-unstyled">
          <#-- TBD: Fill in article categories for contact page and product pages. -->
          <#list articleCategories as category>
            <#if category?index < 5>
            <li>
              <a href="${xlat['categories.url.base']?no_esc}/${category.slug}" class="footer-link">${category.title}</a>
            </li>
            </#if>
          </#list>
        </ul>
      </div>
      </#if>

      <div class="col-lg-3 col-md-6 mb-4 mb-md-0">
        <h5 class="footer-heading text-uppercase mb-4"><span data-i18n-key="footer.contact.heading">Kontakt</span></h5>
        <ul class="list-unstyled">
          <li>
            <a href="/kontakt" class="footer-link"><span data-i18n-key="footer.contact.link">Kontakt</span></a>
          </li>
          <#if xlat['contact.address']??>
          <li class="mb-2">
            <svg class="icon me-2 text-secondary-custom"><use href="#icon-geo-alt"></use></svg>
            <span>${xlat['contact.address']?no_esc}</span>
          </li>
          </#if>
          <#if xlat['contact.email']??>
          <li class="mb-2">
            <svg class="icon me-2 text-secondary-custom"><use href="#icon-envelope"></use></svg>
            <a href="mailto:${xlat['contact.email']?no_esc}" class="footer-link">${xlat['contact.email']?no_esc}</a>
          </li>
          </#if>
          <#if xlat['contact.phone']??>
          <li>
            <svg class="icon me-2 text-secondary-custom"><use href="#icon-telephone"></use></svg>
            <a href="tel:${xlat['contact.phone']?no_esc}" class="footer-link">${xlat['contact.phone']?no_esc}</a>
          </li>
          </#if>
        </ul>
      </div>

      <#if newsSubscriptionFormMapping??>
      <div class="col-lg-3 col-md-6 mb-4 mb-md-0">
        <h5 class="footer-heading text-uppercase mb-4"><span data-i18n-key="news.form.title">${xlat['news.form.title']?no_esc}</span></h5>
        <p class="small mb-3"><span data-i18n-key="news.form.intro">${xlat['news.form.intro']?no_esc}</span></p>

        <form class="news-subscription-form" action="/news/subscribe" method="post">
          <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
          <div class="news-subscription-form-ajax-content">
            <#include "/news/newsSubscriptionFormContent.ftl">
          </div>
        </form>
      </div>
      </#if>
    </div>
    
    <hr class="my-4 footer-line" />
    
    <div class="row align-items-center">
      <div class="col-md-7 text-center text-md-start">
        <p class="small mb-0">
          &copy; ${.now?string('yyyy')} <span data-i18n-key="website.title">${xlat['website.title']?no_esc}</span>. <span data-i18n-key="website.disclaimer">${xlat['website.disclaimer']?no_esc}</span>
        </p>
      </div>
      <div class="col-md-5 text-center text-md-end">
        <ul class="list-inline mb-0">
          <#if xlat['terms-and-conditions.url']??>
          <li class="list-inline-item">
            <a href="${xlat['terms-and-conditions.url']?no_esc}" class="footer-link small"><span data-i18n-key="terms-and-conditions.title">${xlat['terms-and-conditions.title']?no_esc}</span></a>
          </li>
          <li class="list-inline-item">
            <span class="text-secondary-custom mx-2">•</span>
          </li>
          </#if>
          <#if xlat['personal-data.protection.url']??>
          <li class="list-inline-item">
            <a href="${xlat['personal-data.protection.url']?no_esc}" class="footer-link small"><span data-i18n-key="personal-data.protection.title">${xlat['personal-data.protection.title']?no_esc}</span></a>
          </li>
          <li class="list-inline-item">
            <span class="text-secondary-custom mx-2">•</span>
          </li>
          </#if>
          <#if xlat['cookies.url']??>
            <li class="list-inline-item">
              <a href="${xlat['cookies.url']?no_esc}" class="footer-link small"><span data-i18n-key="cookies.title">${xlat['cookies.title']?no_esc}</span></a>
            </li>
            <li class="list-inline-item">
              <span class="text-secondary-custom mx-2">•</span>
            </li>
          </#if>
          <li class="list-inline-item">
            <a href="#body-element" class="footer-link small"><svg class="icon"><use href="#icon-arrow-up"></use></svg> <span data-i18n-key="goto.up">${xlat['goto.up']?no_esc}</span></a>
          </li>
        </ul>
      </div>
    </div>
  </div>
</footer>
</#macro>
