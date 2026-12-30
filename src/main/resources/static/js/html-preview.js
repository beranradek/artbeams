/**
 * Preview of HTML from the article editor. It is in a sandboxed frame, so that nothing in the text can run a script, send a form or
 * read fields of the administration (for example the token against CSRF).
 * Usage: HtmlPreview.init(frame).show(html)
 */
(function () {
    'use strict';

    var CONTENT_ID = 'markdown-output';

    /** Reason: a link would open another page in the preview. Only links inside the page work. */
    function keepLinksInside(page) {
        page.addEventListener('click', function (ev) {
            var link = ev.target.closest('a, area');
            if (!link) {
                return;
            }
            ev.preventDefault();
            var address = link.getAttribute('href') || '';
            var target = address.charAt(0) === '#' && address.length > 1 && page.getElementById(address.substring(1));
            if (target) {
                target.scrollIntoView();
            }
        });
    }

    /** An empty page with the same styles as the administration has. */
    function emptyPage() {
        var styles = Array.prototype.map.call(document.head.querySelectorAll('link[rel="stylesheet"]'), function (link) {
            return link.outerHTML;
        });
        return '<!DOCTYPE html><html lang="cs"><head><meta charset="UTF-8">' + styles.join('') + '</head>' +
            '<body class="admin-ui html-preview-page"><div id="' + CONTENT_ID + '" class="blog-main"></div></body></html>';
    }

    /** @param frame iframe with sandbox="allow-same-origin", without allow-scripts */
    function init(frame) {
        var html = '', content = null;

        // The frame is as high as its content, so the preview has no scrollbar of its own.
        function resize() {
            frame.style.height = content.offsetTop + content.offsetHeight + 'px';
        }

        function print() {
            if (content) {
                content.innerHTML = html;
                resize();
            }
        }

        // The height changes also later, for example by loaded images or by the width of the window.
        var observer = new ResizeObserver(resize);

        frame.addEventListener('load', function () {
            var page = frame.contentDocument;
            content = page && page.getElementById(CONTENT_ID);
            observer.disconnect();
            if (!content) {
                return;
            }
            keepLinksInside(page);
            print();
            observer.observe(content);
        });
        frame.srcdoc = emptyPage();

        return {
            show: function (newHtml) {
                html = newHtml;
                print();
            }
        };
    }

    window.HtmlPreview = {init: init, keepLinksInside: keepLinksInside};
})();
