<#import "/components/standaloneFooter.ftl" as footer>
<#macro page>
<!DOCTYPE html>
<html lang="cs">
 <head>
  <meta charset="UTF-8" />
  <meta http-equiv="X-UA-Compatible" content="IE=edge" />
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta name="author" content="${xlat['author.name']?no_esc}" />
  <#assign description = "${xlat['website.description']}">
  <meta name="description" content="${description!}" />
  <link rel="shortcut icon" href="${xlat['favicon.img.src']?no_esc}" />

  <meta property="og:url" content="${_url}" />
  <meta property="og:locale" content="${xlat['website.locale']?no_esc}" />
  <meta property="og:description" content="${description!}" />

  <title><#if title??>${title} | </#if>${xlat['website.name']?no_esc}</title>

  <!-- Only one CSS file composed from Bootstrap and other common styles: -->
  <!-- Boostrap template is based on https://getbootstrap.com/docs/5.3/examples/navbar-static/ and some regular non-sticky footer -->
  <link rel="preconnect" href="https://fonts.googleapis.com">
  <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
  <link href="https://fonts.googleapis.com/css2?family=Inter:wght@300;400;500;600;700&family=Playfair+Display:ital,wght@0,400;0,600;0,700;1,400&display=swap" rel="stylesheet">
  <link href="/static/css/styles.css" type="text/css" rel="stylesheet">

  <link href="/static/css/custom-icons.css?v2" type="text/css" rel="stylesheet">

  <#include "/commonScripts.ftl">
 </head>
 <body class="d-flex flex-column min-vh-100" id="body-element">
    <header>
      <!-- Navbar, not fixed to the top (fixed-top), but static -->
      <nav class="navbar navbar-expand-md navbar-light bg-light">
        <div class="container-fluid">
          <a class="navbar-brand" href="/">${xlat['website.name']?no_esc}</a>
          <button class="navbar-toggler" type="button" data-bs-toggle="collapse" data-bs-target="#navbarCollapse" aria-controls="navbarCollapse" aria-expanded="false" aria-label="Zobrazit nebo skrýt menu">
            <span class="navbar-toggler-icon"></span>
          </button>
          <div class="collapse navbar-collapse" id="navbarCollapse">
              <ul class="navbar-nav me-auto mb-2 mb-md-0">
                <#if xlat['menu.item1.title']??>
                  <li class="nav-item">
                    <a class="nav-link" href="${xlat['menu.item1.url']?no_esc}">${xlat['menu.item1.title']?no_esc}</a>
                  </li>
                </#if>
                <#if xlat['menu.item2.title']??>
                  <li class="nav-item">
                    <a class="nav-link" href="${xlat['menu.item2.url']?no_esc}">${xlat['menu.item2.title']?no_esc}</a>
                  </li>
                </#if>
                <#if xlat['menu.item3.title']??>
                  <li class="nav-item">
                    <a class="nav-link" href="${xlat['menu.item3.url']?no_esc}">${xlat['menu.item3.title']?no_esc}</a>
                  </li>
                </#if>
                <#if xlat['menu.item4.title']??>
                  <li class="nav-item">
                    <a class="nav-link" href="${xlat['menu.item4.url']?no_esc}">${xlat['menu.item4.title']?no_esc}</a>
                  </li>
                </#if>
                <#if xlat['menu.item5.title']??>
                  <li class="nav-item">
                    <a class="nav-link" href="${xlat['menu.item5.url']?no_esc}">${xlat['menu.item5.title']?no_esc}</a>
                  </li>
                </#if>
                <#if xlat['menu.item6.title']??>
                  <li class="nav-item">
                    <a class="nav-link" href="${xlat['menu.item6.url']?no_esc}">${xlat['menu.item6.title']?no_esc}</a>
                  </li>
                </#if>
              </ul>
              <form method="get" action="/search" class="d-flex" role="search">
                <input type="search" name="query" class="form-control me-2" placeholder="Hledat" aria-label="${xlat['search']?no_esc}">
                <button class="btn btn-search btn-search-blue" type="submit">${xlat['search']?no_esc}</button>
              </form>
         </div>
       </div>
     </nav>

  </header>

  <#if errorMessage??>
    <div class="alert alert-danger" role="alert">${errorMessage}</div>
  </#if>

  <!-- Page content -->
  <main role="main" class="page-content flex-shrink-0 container">
      <div class="blog-main">
        <#-- Content replaced by the content fragment of the page displayed -->
        <#nested/>
      </div>
  </main>

  <@footer.standaloneFooter />

  <!-- Bootstrap core JavaScript -->
  <script nonce="${_cspNonce!}" src="/static/js/bootstrap.min.js"></script>
 </body>
</html>
</#macro>
