/**
 * Behaviour of blocks on public pages: carousel (data-carousel = seconds) and large view of photos (data-gallery).
 * Without this script the carousel is a row that can be scrolled and a photo opens as an ordinary link.
 */
(function () {
    'use strict';

    var reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)');

    function initCarousel(carousel) {
        var track = carousel.querySelector('.b-carousel__track');
        var dotList = carousel.querySelector('.b-carousel__dots');
        var slides = Array.from(track.children), dots = [];
        var perPage = 0, current = 0, target = 0, timer = null, isHovered = false, isStopped = false;

        // The last page is full: with an odd number it shows the last two testimonials.
        function firstSlide(page) {
            return Math.min(page * perPage, slides.length - perPage);
        }

        function position(page) {
            return slides[firstSlide(page)].offsetLeft - slides[0].offsetLeft;
        }

        function mark(page) {
            current = page;
            dots.forEach(function (dot, i) {
                if (i === page) {
                    dot.setAttribute('aria-current', 'true');
                } else {
                    dot.removeAttribute('aria-current');
                }
            });
        }

        function show(page) {
            target = (page + dots.length) % dots.length;
            var isSmooth = !reducedMotion.matches && Math.abs(target - current) === 1;
            track.scrollTo({left: position(target), behavior: isSmooth ? 'smooth' : 'auto'});
            restart();
        }

        function isPaused() {
            return isHovered || document.hidden || carousel.querySelector(':focus-visible') !== null;
        }

        // Reason: the visitor chose a testimonial to read, and a phone has no other way to stop the movement.
        function stop() {
            isStopped = true;
            window.clearInterval(timer);
        }

        function restart() {
            window.clearInterval(timer);
            timer = isStopped || reducedMotion.matches || dots.length < 2 ? null : window.setInterval(function () {
                if (!isPaused()) show(current + 1);
            }, Number(carousel.dataset.carousel) * 1000);
        }

        function dot(page, count) {
            var label = perPage === 1 ? 'Přejít na hodnocení ' : 'Přejít na stránku hodnocení ';
            return button('', label + (page + 1) + ' z ' + count, '', function () {
                stop();
                show(page);
            });
        }

        // The width of the window decides how many testimonials are on one page (blocks.css).
        function layout() {
            var fitting = Math.min(slides.length, Math.max(1, Math.round(track.clientWidth / slides[0].offsetWidth)));
            if (fitting === perPage) return;
            var shown = perPage ? firstSlide(current) : 0;
            var hadFocus = dotList.contains(document.activeElement);
            perPage = fitting;
            var count = Math.ceil(slides.length / perPage);
            dots = count < 2 ? [] : Array.from({length: count}, function (_, page) { return dot(page, count); });
            dotList.replaceChildren.apply(dotList, dots);
            dotList.hidden = !dots.length;
            track.tabIndex = dots.length ? 0 : -1;
            target = Math.floor(shown / perPage);
            track.scrollTo({left: position(target), behavior: 'auto'});
            mark(target);
            if (hadFocus) (dots[target] || track).focus({preventScroll: true});
            restart();
        }

        carousel.addEventListener('keydown', function (event) {
            var step = {ArrowLeft: -1, ArrowRight: 1}[event.key];
            if (step && dots.length && !event.altKey && !event.ctrlKey && !event.metaKey) {
                event.preventDefault();
                stop();
                show(target + step);
            }
        });
        track.addEventListener('touchstart', stop, {passive: true});
        track.addEventListener('scrollend', function () { target = current; });
        track.addEventListener('scroll', function () {
            var nearest = dots.reduce(function (best, _, page) {
                return Math.abs(position(page) - track.scrollLeft) < Math.abs(position(best) - track.scrollLeft) ? page : best;
            }, 0);
            if (nearest !== current) {
                mark(nearest);
                restart();
            }
        }, {passive: true});
        // Reason: a touch has no end of hover, it would stop the carousel for ever.
        carousel.addEventListener('pointerenter', function (event) { isHovered = event.pointerType === 'mouse'; });
        carousel.addEventListener('pointerleave', function () {
            isHovered = false;
            restart();
        });
        carousel.addEventListener('focusout', restart);
        reducedMotion.addEventListener('change', restart);

        carousel.classList.add('b-carousel--ready');
        layout();
        new ResizeObserver(layout).observe(track);
    }

    function button(className, label, text, onClick) {
        var element = document.createElement('button');
        element.type = 'button';
        element.className = className;
        element.setAttribute('aria-label', label);
        element.textContent = text;
        element.addEventListener('click', onClick);
        return element;
    }

    function openGallery(links, first, isPages) {
        var dialog = document.createElement('dialog'), view = document.createElement('div'), counter = document.createElement('p');
        var current = first, touch = null;

        function show(index) {
            current = (index + links.length) % links.length;
            var link = links[current], image = document.createElement('img');
            image.src = link.href;
            image.alt = link.querySelector('img').alt;
            view.replaceChildren(image);
            view.scrollTo(0, 0);
            counter.textContent = (current + 1) + ' / ' + links.length;
            // The next photo is ready before it is needed.
            new Image().src = links[(current + 1) % links.length].href;
        }

        function move(step) {
            if (links.length > 1) show(current + step);
        }

        dialog.className = 'b-gallery' + (isPages ? ' b-gallery--pages' : '');
        dialog.setAttribute('aria-label', 'Galerie');
        view.className = 'b-gallery__view';
        view.tabIndex = -1;
        counter.className = 'b-gallery__counter';
        counter.setAttribute('aria-live', 'polite');
        dialog.append(view);
        if (links.length > 1) {
            dialog.append(
                counter,
                button('b-gallery__previous', 'Předchozí', '\u2039', function () { move(-1); }),
                button('b-gallery__next', 'Další', '\u203a', function () { move(1); })
            );
        }
        dialog.append(button('b-gallery__close', 'Zavřít', '\u00d7', function () { dialog.close(); }));

        dialog.addEventListener('keydown', function (event) {
            var step = {ArrowLeft: -1, ArrowRight: 1}[event.key];
            if (step && !event.altKey && !event.ctrlKey && !event.metaKey) {
                event.preventDefault();
                move(step);
            }
        });
        view.addEventListener('click', function (event) {
            if (event.target === view) dialog.close();
        });
        // Two fingers or an enlarged page mean that the visitor looks at a detail, not that they want another photo.
        view.addEventListener('touchstart', function (event) {
            var isEnlarged = window.visualViewport && window.visualViewport.scale > 1.05;
            touch = event.touches.length === 1 && !isEnlarged ? {x: event.touches[0].clientX, y: event.touches[0].clientY} : null;
        }, {passive: true});
        view.addEventListener('touchend', function (event) {
            if (!touch) return;
            var x = event.changedTouches[0].clientX - touch.x, y = event.changedTouches[0].clientY - touch.y;
            touch = null;
            if (Math.abs(x) > 50 && Math.abs(x) > 2 * Math.abs(y)) move(x < 0 ? 1 : -1);
        });
        dialog.addEventListener('close', function () {
            document.documentElement.style.overflow = '';
            dialog.remove();
            links[current].focus({preventScroll: true});
        });

        document.body.append(dialog);
        document.documentElement.style.overflow = 'hidden';
        show(first);
        dialog.showModal();
        view.focus();
    }

    function initGallery(gallery) {
        var links = Array.from(gallery.querySelectorAll('a'));
        links.forEach(function (link, index) {
            link.addEventListener('click', function (event) {
                if (event.ctrlKey || event.metaKey || event.shiftKey) return;
                event.preventDefault();
                openGallery(links, index, gallery.dataset.gallery === 'pages');
            });
        });
    }

    document.querySelectorAll('[data-carousel]').forEach(initCarousel);
    document.querySelectorAll('[data-gallery]').forEach(initGallery);
})();
