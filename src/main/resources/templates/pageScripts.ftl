<#-- Scripts at the end of public pages, included by newWebLayout.ftl -->
  <!-- Bootstrap core JavaScript -->
  <script nonce="${_cspNonce}" src="/static/js/bootstrap.min.js"></script>
  <!-- Responsive Images JavaScript -->
  <script nonce="${_cspNonce}" src="/static/js/responsive-images.js"></script>
  <!-- Search Autocomplete JavaScript -->
  <script nonce="${_cspNonce}" src="/static/js/search-autocomplete.js"></script>
  <!-- reCaptcha -->
  <script async defer nonce="${_cspNonce}" data-type="lazy" data-src="https://www.google.com/recaptcha/api.js?render=${xlat['recaptcha.siteKey']?url('UTF-8')}"></script>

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
                      top: targetElement.getBoundingClientRect().top + window.scrollY - 80, // Offset for fixed header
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
