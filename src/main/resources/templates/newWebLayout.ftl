<#if subscriptionFormMapping??>
<#import "/mailing/subscriptionForm.ftl" as subscriptionForm>
</#if>
<#import "/components/modernNavbar.ftl" as navbar>
<#import "/components/heroSection.ftl" as hero>
<#import "/components/modernSidebar.ftl" as sidebar>
<#import "/components/modernFooter.ftl" as footer>

<#macro page pageStyles="" pageStyles2="">
<!DOCTYPE html>
<html lang="cs">
 <head nonce="${_cspNonce}">
  <meta charset="UTF-8" />
  <meta http-equiv="X-UA-Compatible" content="IE=edge" />
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta name="author" content="${xlat['author.name']?no_esc}" />

  <#-- Verification of the owner in Seznam Webmaster, only on the homepage -->
  <#if seznamVerificationCode??>
  <meta name="seznam-wmt" content="${seznamVerificationCode}">
  </#if>

  <#-- Preconnect to external domains for faster resource loading -->
  <link rel="preconnect" href="https://fonts.googleapis.com">
  <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
  <link rel="preconnect" href="https://cdnjs.cloudflare.com" crossorigin>
  <link rel="preconnect" href="https://cdn.jsdelivr.net" crossorigin>
  <link rel="preconnect" href="https://www.google.com" crossorigin>
  <link href="https://fonts.googleapis.com/css2?family=Inter:wght@300;400;500;600;700&family=Playfair+Display:ital,wght@0,400;0,600;0,700;1,400&display=swap" rel="stylesheet">
	  <#assign description = "${xlat['website.description']}">
	  <#-- Product pages can also provide an article for body content; prefer product metadata for SEO -->
	  <#if product??>
	    <#assign title = "${(product.title)[0..*200]}">
	    <#if product.subtitle?? && product.subtitle?trim != "">
	      <#assign description = "${(product.subtitle)[0..*350]}">
	    <#elseif article?? && article.perex??>
	      <#assign description = "${(article.perex)[0..*350]}">
	    </#if>
	  <#elseif article??>
	    <#assign title = "${(article.title)[0..*200]}">
	    <#if article.perex??>
	      <#assign description = "${(article.perex)[0..*350]}">
	    </#if>
		  <#elseif category??>
	    <#assign title = "${(category.title)[0..*200]}">
	    <#if category.description??>
	      <#assign description = "${(category.description)[0..*350]}">
	    </#if>
	  </#if>
	  <#-- Ensure we never output an empty meta description -->
	  <#if !description?has_content || description?trim == "">
	    <#assign description = "${xlat['website.description']}">
	  </#if>
	  <meta name="description" content="${description!}" />
  <#-- Note: keywords meta tag is outdated for SEO, but kept for legacy compatibility -->
  <#if article?? && article.keywords??>
    <meta name="keywords" content="${article.keywords!}"/>
  <#else>
    <meta name="keywords" content="${xlat['website.keywords']?no_esc}"/>
  </#if>

  <#-- Pages excluded from search engines have no canonical URL, it would be a contradictory signal -->
  <#if _robots??>
    <meta name="robots" content="${_robots}" />
  <#elseif product??>
    <link rel="canonical" href="${_urlBase}/produkt/${product.slug}" />
  <#elseif article??>
    <link rel="canonical" href="${_urlBase}/${article.slug}" />
  <#elseif category??>
    <link rel="canonical" href="${_urlBase}/kategorie/${category.slug}" />
  <#elseif _canonicalUrl??>
    <link rel="canonical" href="${_canonicalUrl}" />
  </#if>

	  <#-- Content discovery helpers (SEO/GEO) -->
	  <link rel="alternate" type="application/rss+xml" title="${xlat['website.name']?no_esc}" href="${_urlBase}/feed.xml" />
	  <link rel="alternate" type="text/plain" title="LLMs" href="${_urlBase}/llms.txt" />

	  <#-- Author link for articles -->
	  <#if article??>
	    <link rel="author" href="${_urlBase}/muj-pribeh" />
	  </#if>

  <link rel="shortcut icon" href="${xlat['favicon.img.src']?no_esc}" />
  <#-- Preload of Largest Contentful Paint (LCP) image with a high fetch priority so it starts loading with the stylesheet. -->
  <#if showHeadline??>
  <link rel="preload" fetchpriority="high" as="image" href="/static/images/header.jpg" type="image/jpeg">
  </#if>

		  <!-- Open Graph data (Facebook, LinkedIn) -->
			  <#if product??>
			    <meta property="og:title" content="${product.title!}" />
			    <meta property="og:type" content="product" />
			    <meta property="og:site_name" content="${xlat['website.name']?no_esc}" />
			    <#assign productShareImage = "">
			    <#if product.image??>
			      <#assign productShareImage = product.image!>
			    <#elseif product.listingImage??>
			      <#assign productShareImage = product.listingImage!>
			    </#if>
			    <#if productShareImage?has_content>
			      <#if productShareImage?starts_with("http")>
			        <meta property="og:image" content="${productShareImage}" />
			      <#elseif productShareImage?starts_with("/")>
			        <meta property="og:image" content="${_urlBase}${productShareImage}" />
			      <#else>
			        <meta property="og:image" content="${_urlBase}/${productShareImage}" />
			      </#if>
			    <#elseif article?? && article.image??>
			      <meta property="og:image" content="${_urlBase}/media/${article.image}?size=${xlat['article.img.tablet.width']?no_esc}" />
			    <#else>
			      <meta property="og:image" content="${_urlBase}/static/images/header.jpg" />
			    </#if>
		  <#elseif article??>
	    <meta property="og:title" content="${article.title!}" />
	    <meta property="og:type" content="article" />
	    <meta property="og:site_name" content="${xlat['website.name']?no_esc}" />
	    <#if article.image??>
	      <meta property="og:image" content="${_urlBase}/media/${article.image}?size=${xlat['article.img.tablet.width']?no_esc}" />
	      <meta property="og:image:width" content="${xlat['article.img.tablet.width']?no_esc}" />
	      <meta property="og:image:height" content="${(xlat['article.img.tablet.height']!xlat['article.img.tablet.width'])?no_esc}" />
	    <#else>
	      <meta property="og:image" content="${_urlBase}/static/images/header.jpg" />
	    </#if>
    <#-- Complete Article OpenGraph metadata -->
    <meta property="article:published_time" content="${article.validFrom?datetime?iso_utc}" />
    <meta property="article:modified_time" content="${article.modified?datetime?iso_utc}" />
    <meta property="article:author" content="${_urlBase}/muj-pribeh" />
    <#if articleCategories?? && articleCategories?size gt 0>
      <meta property="article:section" content="${articleCategories[0].title}" />
    </#if>
    <#if article.keywords??>
      <#list article.keywords?split(",") as keyword>
        <#if keyword?trim != "">
    <meta property="article:tag" content="${keyword?trim}" />
        </#if>
      </#list>
    </#if>
  <#elseif category??>
    <meta property="og:title" content="${category.title!}" />
    <meta property="og:type" content="article:section" />
    <meta property="og:site_name" content="${xlat['website.name']?no_esc}" />
    <meta property="og:image" content="${_urlBase}/static/images/header.jpg" />
  <#else>
    <meta property="og:title" content="<#if title??>${title}<#else>${xlat['website.title']?no_esc}</#if>" />
    <meta property="og:type" content="website" />
    <meta property="og:site_name" content="${xlat['website.name']?no_esc}" />
    <meta property="og:image" content="${_urlBase}/static/images/header.jpg" />
  </#if>
  <meta property="og:url" content="${_url}" />
  <meta property="og:locale" content="${xlat['website.locale']?no_esc}" />
  <meta property="og:description" content="${description!}" />

		  <!-- Twitter Card data -->
		  <meta name="twitter:card" content="summary_large_image" />
		  <meta name="twitter:title" content="<#if title??>${title}<#else>${xlat['website.title']?no_esc}</#if>" />
		  <meta name="twitter:description" content="${description?truncate(200)!}" />
		  <#if product?? && (product.image?? || product.listingImage??)>
		    <#assign productShareImage = "">
		    <#if product.image??>
		      <#assign productShareImage = product.image!>
		    <#elseif product.listingImage??>
		      <#assign productShareImage = product.listingImage!>
		    </#if>
		    <#if productShareImage?starts_with("http")>
		      <meta name="twitter:image" content="${productShareImage}" />
		    <#elseif productShareImage?starts_with("/")>
		      <meta name="twitter:image" content="${_urlBase}${productShareImage}" />
		    <#else>
		      <meta name="twitter:image" content="${_urlBase}/${productShareImage}" />
		    </#if>
		    <meta name="twitter:image:alt" content="${product.title!}" />
		  <#elseif article?? && article.image??>
		    <meta name="twitter:image" content="${_urlBase}/media/${article.image}?size=${xlat['article.img.tablet.width']?no_esc}" />
		    <meta name="twitter:image:alt" content="${article.title!}" />
		  <#else>
	    <#-- Use default social image for non-article pages -->
	    <meta name="twitter:image" content="${_urlBase}/static/images/header.jpg" />
  </#if>
  <#-- Add your Twitter handle if you have one
  <meta name="twitter:site" content="@YourTwitterHandle" />
  <meta name="twitter:creator" content="@YourTwitterHandle" />
  -->

  <title><#if title??>${title} | ${xlat['website.name']?no_esc}<#else>${xlat['website.title']?no_esc}</#if></title>

	  <#-- JSON-LD Structured Data for GEO/SEO -->
	  <#if productJsonLd??>
	  <script type="application/ld+json" nonce="${_cspNonce}">
${productJsonLd?no_esc}
	  </script>
	  </#if>
	  <#if articleJsonLd??>
	  <script type="application/ld+json" nonce="${_cspNonce}">
${articleJsonLd?no_esc}
	  </script>
	  </#if>
	  <#if identityJsonLd??>
	  <script type="application/ld+json" nonce="${_cspNonce}">
${identityJsonLd?no_esc}
	  </script>
	  </#if>
	  <#if faqJsonLd??>
	  <script type="application/ld+json" nonce="${_cspNonce}">
${faqJsonLd?no_esc}
	  </script>
	  </#if>
  <#if breadcrumbJsonLd??>
  <script type="application/ld+json" nonce="${_cspNonce}">
${breadcrumbJsonLd?no_esc}
  </script>
  </#if>
  <#if websiteJsonLd??>
  <script type="application/ld+json" nonce="${_cspNonce}">
${websiteJsonLd?no_esc}
  </script>
  </#if>

  <#-- CSS files merged and minified into styles.css
  <link href="/static/css/bootstrap.min.css?v1" type="text/css" rel="stylesheet">
  <link href="/static/css/new-design-styles.css?v1" type="text/css" rel="stylesheet">
  <link href="/static/css/new-hero-styles.css?v1" type="text/css" rel="stylesheet">
  <link href="/static/css/new-components.css?v1" type="text/css" rel="stylesheet">
  <link href="/static/css/footer.css?v1" type="text/css" rel="stylesheet">
  <link href="/static/css/responsive-images.css?v1" type="text/css" rel="stylesheet">
  -->
  <#-- Critical CSS loaded synchronously -->
  <link href="/static/css/styles.css?v1" type="text/css" rel="stylesheet">

  <#-- Custom icon system CSS (deferred for better performance) -->
  <link id="custom-icons-css" href="/static/css/custom-icons.css?v2" type="text/css" rel="stylesheet" media="print" />

  <#-- Fallback for browsers without JavaScript -->
  <noscript>
    <link href="/static/css/custom-icons.css?v2" type="text/css" rel="stylesheet" />
  </noscript>

  <#if pageStyles?has_content>
    <link href="${pageStyles}" type="text/css" rel="stylesheet">
  </#if>

  <#if pageStyles2?has_content>
    <link href="${pageStyles2}?v=2" type="text/css" rel="stylesheet">
  </#if>

  <#-- In-site editing for admin users -->
  <#if _loggedUser?? && _loggedUser.roleNames?seq_contains("admin")>
    <link href="/static/css/insite-editing.css?v1" type="text/css" rel="stylesheet">
    <#-- CSRF token for in-site editing AJAX requests -->
    <meta name="_csrf" content="${_csrf.token}"/>
    <meta name="_csrf_header" content="${_csrf.headerName}"/>
  </#if>

  <#include "/commonScripts.ftl">

  <#-- Google Analytics tracking - only for public pages (not admin) -->
  <#if _gaTrackingId?? && !(_loggedUser?? && _loggedUser.roleNames?seq_contains("admin"))>
  <!-- Google Analytics -->
  <script async src="https://www.googletagmanager.com/gtag/js?id=${_gaTrackingId}" nonce="${_cspNonce}"></script>
  <script nonce="${_cspNonce}">
    window.dataLayer = window.dataLayer || [];
    function gtag(){dataLayer.push(arguments);}
    gtag('js', new Date());
    gtag('config', '${_gaTrackingId}', {
      'anonymize_ip': true,
      'cookie_flags': 'SameSite=None;Secure'
    });
  </script>
  <!-- End Google Analytics -->
  </#if>

  </head>
  <body class="d-flex flex-column min-vh-100" id="body-element">
    
    <@navbar.modernNavbar />

    <#-- Show hero section only on homepage -->
    <#if showHeadline??>
      <@hero.heroSection />
    </#if>

    <#-- Modal for subscription form from header -->
    <#if subscriptionFormMapping??>
        <#if xlat['mailer-lite.form.title']??>
          <div id="headline-offer1-modal" class="modal fade" tabindex="-1" aria-hidden="true">
             <div class="modal-dialog">
                 <div class="modal-content">
                     <div class="modal-header no-title">
                         <button type="button" class="btn-close" data-bs-dismiss="modal" aria-label="Zavřít"></button>
                     </div>
                     <div class="modal-body">
                        <@subscriptionForm.subscriptionForm productSlug=xlat['offer1.productSlug'] subscriptionFormMapping=subscriptionFormMapping formClass='offer1-header-subscription-form' textColor='black'></@subscriptionForm.subscriptionForm>
                     </div>
                 </div>
             </div>
          </div>
        </#if>
    </#if>

  <#if errorMessage??>
    <div class="alert alert-danger" role="alert">${errorMessage}</div>
  </#if>

  <#if category??>
    <div class="row category-header">
      <div class="col-md-12">
        <h1>${category.title}</h1>
      </div>
    </div>
  </#if>

  <!-- Page content -->
  <#-- Custom icon sprite (inline for immediate availability, 
  hidden via CSS class). Bellow the initial hero section to avoid unnecessary layout shifts. -->
  <#include "/icons/iconSprite.ftl">

  <#if !showSidebar??>
  <#assign showSidebar = !article?? || article.showOnBlog>
  </#if>
  <main role="main" class="page-content flex-shrink-0 container">

    <#if showSidebar>
    <div class="row">
      <div class="col-lg-8 blog-main">
        <#-- Content replaced by the content fragment of the page displayed -->
        <#nested/>
      </div>

      <@sidebar.modernSidebar />

    </div>
    <#else>
      <#-- No sidebar -->
      <div class="blog-main">
        <#-- Content replaced by the content fragment of the page displayed -->
        <#nested/>
      </div>
    </#if>
  </main>
  
  <@footer.modernFooter />

  <!-- Cookie disclaimer -->
  <div id="cookie-disclaimer" class="cookie-disclaimer">
    <div class="container">
      <p><span data-i18n-key="cookies.info">${xlat['cookies.info']?no_esc}</span> <a class="cookie_info_more" target="_blank" href="${xlat['cookies.url']?no_esc}"><span data-i18n-key="cookies.info.more">${xlat['cookies.info.more']?no_esc}</span></a>.

      <#if xlat['cookies.acceptAll']??>&nbsp;<button type="button" id="accept-cookie" class="btn btn-success"><span data-i18n-key="cookies.acceptAll">${xlat['cookies.acceptAll']?no_esc}</span></button></#if>
      <button type="button" id="close-cookie" class="btn btn-secondary">X</button></p>
    </div>
  </div>

  <!-- Bootstrap core JavaScript -->
  <script nonce="${_cspNonce}" src="/static/js/bootstrap.min.js"></script>
  <!-- Responsive Images JavaScript -->
  <script nonce="${_cspNonce}" src="/static/js/responsive-images.js"></script>
  <!-- Search Autocomplete JavaScript -->
  <script nonce="${_cspNonce}" src="/static/js/search-autocomplete.js"></script>
  <!-- reCaptcha -->
  <script async defer nonce="${_cspNonce}" data-type="lazy" data-src="https://www.google.com/recaptcha/api.js?render=${xlat['recaptcha.siteKey']?no_esc}"></script>

  <#-- In-site editing for admin users -->
  <#if _loggedUser?? && _loggedUser.roleNames?seq_contains("admin")>
  <script nonce="${_cspNonce}" src="/static/js/insite-editing.js?v1"></script>
  </#if>

  <script nonce="${_cspNonce}">
      <#-- Lazy loading of data-type='lazy' scripts and iframes -->
      const loadScriptsTimer = setTimeout(loadScripts, 5000);
      const userInteractionEvents = ["mouseover","keydown","touchmove","touchstart","wheel"];
      userInteractionEvents.forEach(function (event) {
          window.addEventListener(event, triggerScriptLoader, {
              passive: true
          });
      });
      function triggerScriptLoader() {
          loadScripts();
          clearTimeout(loadScriptsTimer);
          userInteractionEvents.forEach(function (event) {
              window.removeEventListener(event, triggerScriptLoader, {
                  passive: true
              });
          });
      }
      function loadScripts() {
          document.querySelectorAll("script[data-type='lazy']").forEach(function (elem) {
              elem.setAttribute("src", elem.getAttribute("data-src"));
          });
          document.querySelectorAll("iframe[data-type='lazy']").forEach(function (elem) {
              elem.setAttribute("src", elem.getAttribute("data-src"));
          });
      }
      <#-- /Lazy loading of data-type='lazy' scripts and iframes -->

      <#-- Create stars/light particles for the hero section -->
      <#if showHeadline??>
      const heroSection = document.querySelector(".hero-section");
      if (heroSection) {
        for (let i = 0; i < 50; i++) {
          const star = document.createElement("div");
          star.classList.add("star");
          star.style.left = Math.random() * 100 + "%";
          star.style.top = Math.random() * 100 + "%";
          star.style.animationDelay = Math.random() * 3 + "s";
          heroSection.appendChild(star);
        }
      }
      </#if>

      <!-- Function registered on document ready -->
      ready(function() {
            <#-- Enable deferred CSS -->
            var deferredCssIds = ['custom-icons-css'];
            deferredCssIds.forEach(function(id) {
                var link = document.getElementById(id);
                if (link) link.media = 'all';
            });

            <!-- Initialize Bootstrap tooltips -->
            const tooltipTriggerList = document.querySelectorAll('[data-bs-toggle="tooltip"]');
            tooltipTriggerList.forEach(tooltipTriggerEl => {
              new bootstrap.Tooltip(tooltipTriggerEl);
            });

            <!-- Smooth scroll for anchor links -->
            document.querySelectorAll('a[href^="#"]').forEach((anchor) => {
              anchor.addEventListener("click", function (e) {
                e.preventDefault();
                const targetId = this.getAttribute("href");
                if (targetId !== "#") {
                  const targetElement = document.querySelector(targetId);
                  if (targetElement) {
                    window.scrollTo({
                      top: targetElement.offsetTop - 80, // Offset for fixed header
                      behavior: "smooth",
                    });
                  }
                }
              });
            });

            <!-- Cookies confirmation -->
            var cookie = false;
            var cookieContent = document.getElementById('cookie-disclaimer');
            var cookieName = 'cookies_confirmed';

            checkCookie();

            if (cookie === true && cookieContent) {
                cookieContent.style.display = "none";
            }

            function setCookie(cname, cvalue, exdays) {
              var d = new Date();
              d.setTime(d.getTime() + (exdays * 24 * 60 * 60 * 1000));
              var expires = "expires=" + d.toGMTString();
              document.cookie = cname + "=" + cvalue + "; " + expires;
            }

            function getCookie(cname) {
              var name = cname + "=";
              var ca = document.cookie.split(';');
              for (var i = 0; i < ca.length; i++) {
                var c = ca[i].trim();
                if (c.indexOf(name) === 0) return c.substring(name.length, c.length);
              }
              return "";
            }

            function checkCookie() {
              var check = getCookie(cookieName);
              if (check !== "") {
                return cookie = true;
              } else {
                  return cookie = false;
              }
            }

            function acceptCookieHandler() {
                setCookie(cookieName, "accepted", 365);
                if (cookieContent) cookieContent.style.display = "none";
            }

            function unsetCookiesHandler() {
                var Cookies = document.cookie.split(';');
                for (var i = 0; i < Cookies.length; i++) {
                    document.cookie = Cookies[i] + "=;expires=" + new Date(0).toUTCString();
                }
                location.reload();
                return false;
            }

            function closeCookieHandler() {
                if (cookieContent) cookieContent.style.display = "none";
            }

            registerOnClickHandler('accept-cookie', acceptCookieHandler);
            registerOnClickHandler('close-cookie', closeCookieHandler);
            registerOnClickHandler('unset-cookies', unsetCookiesHandler);
            
            <!-- Initialize news subscription form AJAX handling -->
            ajaxHandleFormWithClass("news-subscription-form", true);
      });
  </script>
 </body>
</html>
</#macro>
