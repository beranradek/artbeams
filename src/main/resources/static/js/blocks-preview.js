/**
 * Preview of a text with blocks in the article editor. The server makes the page from the unsaved text by the public templates.
 * Usage: BlocksPreview.init({container, textarea, slug, title, showOnBlog, csrf: {name, token}, onProductPage}).update(isShown)
 */
(function () {
    'use strict';

    var DELAY = 600;
    var URL = '/admin/articles/preview';

    function init(options) {
        var container = options.container, textarea = options.textarea;
        var frame = container.querySelector('iframe');
        var frameBox = container.querySelector('.blocks-preview__frame');
        var status = container.querySelector('.blocks-preview__status');
        var problemList = container.querySelector('.blocks-preview__problems');
        var stateButtons = container.querySelector('[data-preview-states]');
        var timer = null, isShown = false, width = 1280, state = null, lastRequest = 0, lastSent = null, scrollPosition = 0;

        function data() {
            var values = {slug: options.slug.value, title: options.title.value, text: textarea.value, showOnBlog: options.showOnBlog.checked};
            if (state) {
                values.state = state;
            }
            values[options.csrf.name] = options.csrf.token;
            return values;
        }

        // The page is made in its real width and then made smaller, so it has the same look as for a visitor.
        function resize() {
            var scale = Math.min(1, frameBox.clientWidth / width);
            frame.style.width = width + 'px';
            frame.style.height = frameBox.clientHeight / scale + 'px';
            frame.style.transform = 'scale(' + scale + ')';
            frame.style.left = Math.max(0, (frameBox.clientWidth - width * scale) / 2) + 'px';
        }

        function goToLine(line) {
            var lines = textarea.value.split('\n');
            var start = lines.slice(0, line - 1).join('\n').length + (line > 1 ? 1 : 0);
            // Reason: long lines are wrapped, so the position is measured by a copy of the text with the same width.
            var copy = document.createElement('div'), style = window.getComputedStyle(textarea);
            ['fontFamily', 'fontSize', 'lineHeight', 'letterSpacing', 'paddingLeft', 'paddingRight', 'overflowWrap', 'tabSize'].forEach(function (name) {
                copy.style[name] = style[name];
            });
            copy.style.cssText += ';position:absolute;visibility:hidden;white-space:pre-wrap;box-sizing:border-box;width:' + textarea.clientWidth + 'px';
            copy.textContent = textarea.value.substring(0, start) + '.';
            document.body.appendChild(copy);
            var top = copy.offsetHeight;
            copy.remove();
            textarea.focus();
            textarea.setSelectionRange(start, start + (lines[line - 1] || '').length);
            textarea.scrollTop = Math.max(0, top - textarea.clientHeight / 3);
        }

        function showProblems(problems) {
            problemList.textContent = '';
            problems.forEach(function (problem) {
                var item = document.createElement('li'), button = document.createElement('button');
                button.type = 'button';
                button.className = 'blocks-preview__problem blocks-preview__problem--' + problem.severity.toLowerCase();
                button.textContent = (problem.severity === 'ERROR' ? 'Error' : 'Warning') + ', line ' + problem.line + ': ' + problem.message;
                button.addEventListener('click', function () { goToLine(problem.line); });
                item.appendChild(button);
                problemList.appendChild(item);
            });
            var errors = problems.filter(function (problem) { return problem.severity === 'ERROR'; }).length;
            status.textContent = errors > 0 ? 'The text cannot be saved, errors: ' + errors + '.' : '';
        }

        function press(buttons, isPressed) {
            Array.prototype.forEach.call(buttons, function (button) {
                button.classList.toggle('active', isPressed(button));
                button.setAttribute('aria-pressed', String(isPressed(button)));
            });
        }

        function show(preview) {
            var hasStates = preview.isProductPage && preview.state !== 'FREE';
            stateButtons.hidden = !hasStates;
            press(stateButtons.children, function (button) { return button.getAttribute('data-preview-state') === preview.state; });
            options.onProductPage(preview.isProductPage);
            showProblems(preview.problems);
            if (frame.contentWindow) {
                scrollPosition = frame.contentWindow.scrollY;
            }
            frame.srcdoc = preview.html;
        }

        function load() {
            var body = new URLSearchParams(data()).toString();
            if (body === lastSent) {
                return;
            }
            lastSent = body;
            var request = ++lastRequest;
            fetch(URL, {method: 'POST', headers: {'Content-Type': 'application/x-www-form-urlencoded'}, body: body}).then(function (response) {
                return (response.headers.get('Content-Type') || '').indexOf('json') === -1 ? {error: 'HTTP ' + response.status} : response.json();
            }).then(function (preview) {
                if (request !== lastRequest) {
                    return; // a newer text is on its way
                }
                if (preview.error || !preview.problems) {
                    throw new Error(preview.error || 'unknown answer of the server');
                }
                show(preview);
            }).catch(function (error) {
                if (request === lastRequest) {
                    lastSent = null;
                    status.textContent = 'The preview is not available: ' + error.message;
                }
            });
        }

        function update(shown) {
            var wasShown = isShown;
            isShown = shown;
            container.hidden = !shown;
            window.clearTimeout(timer);
            if (shown) {
                resize();
                timer = window.setTimeout(load, wasShown ? DELAY : 0);
            }
        }

        frame.addEventListener('load', function () {
            var page = frame.contentDocument;
            if (!page) {
                return;
            }
            frame.contentWindow.scrollTo(0, scrollPosition);
            // Reason: a link would open another page in the preview.
            page.addEventListener('click', function (ev) {
                var link = ev.target.closest('a');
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
        });
        container.addEventListener('click', function (ev) {
            var button = ev.target.closest('button');
            if (!button) {
                return;
            }
            if (button.hasAttribute('data-preview-width')) {
                width = Number(button.getAttribute('data-preview-width'));
                press(button.parentNode.children, function (other) { return other === button; });
                resize();
            } else if (button.hasAttribute('data-preview-state')) {
                state = button.getAttribute('data-preview-state');
                load();
            } else if (button.hasAttribute('data-preview-open')) {
                openPage();
            }
        });

        function openPage() {
            var form = document.createElement('form'), values = data();
            form.method = 'POST';
            form.action = URL + '/page';
            form.target = '_blank';
            form.hidden = true;
            Object.keys(values).forEach(function (name) {
                var field = document.createElement('textarea');
                field.name = name;
                field.value = values[name];
                form.appendChild(field);
            });
            document.body.appendChild(form);
            form.submit();
            form.remove();
        }

        options.slug.addEventListener('input', function () {
            state = null; // it can be another product
            update(isShown);
        });
        options.showOnBlog.addEventListener('change', function () { update(isShown); });
        options.title.addEventListener('input', function () { update(isShown); });
        window.addEventListener('resize', function () {
            if (isShown) {
                resize();
            }
        });
        return {update: update};
    }

    window.BlocksPreview = {init: init};
})();
