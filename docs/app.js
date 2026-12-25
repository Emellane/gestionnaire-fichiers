/* Gestionnaire showcase — lightweight interactions, no dependencies. */
(function () {
  "use strict";

  var isFrench = (document.documentElement.lang || "en").toLowerCase().indexOf("fr") === 0;
  var header = document.querySelector(".site-header");
  var navToggle = document.getElementById("nav-toggle");
  var nav = document.getElementById("primary-nav");
  /* Keep in sync with the nav breakpoint in styles.css. */
  var narrowNav = window.matchMedia ? window.matchMedia("(max-width: 1100px)") : null;

  /* Sticky header state */
  function updateHeader() {
    if (!header) return;
    header.classList.toggle("scrolled", window.scrollY > 12);
  }
  updateHeader();
  window.addEventListener("scroll", updateHeader, { passive: true });

  /* Mobile navigation */
  function navIsOpen() {
    return !!header && header.classList.contains("nav-open");
  }

  function setNav(open, options) {
    if (!header || !navToggle) return;
    var opts = options || {};
    var wasOpen = navIsOpen();
    header.classList.toggle("nav-open", open);
    navToggle.setAttribute("aria-expanded", open ? "true" : "false");
    var openLabel = navToggle.getAttribute("data-label-open") || (isFrench ? "Ouvrir la navigation" : "Open navigation");
    var closeLabel = navToggle.getAttribute("data-label-close") || (isFrench ? "Fermer la navigation" : "Close navigation");
    navToggle.setAttribute("aria-label", open ? closeLabel : openLabel);
    /* When the menu opens, the toggle is after the menu in the DOM: move focus
       to the first link so Tab walks through the menu, not the page content. */
    if (open && !wasOpen && opts.focusFirst && nav) {
      var firstLink = nav.querySelector("a");
      if (firstLink) firstLink.focus();
    }
  }

  if (navToggle && header) {
    navToggle.addEventListener("click", function () {
      setNav(!navIsOpen(), { focusFirst: true });
    });

    if (nav) {
      nav.querySelectorAll("a").forEach(function (link) {
        link.addEventListener("click", function () {
          setNav(false);
        });
      });
    }

    document.addEventListener("click", function (event) {
      if (!navIsOpen()) return;
      if (header.contains(event.target)) return;
      setNav(false);
    });

    document.addEventListener("keydown", function (event) {
      if (event.key === "Escape" && navIsOpen()) {
        setNav(false);
        navToggle.focus();
      }
    });

    /* Close the menu when the viewport becomes wide enough for the inline nav. */
    if (narrowNav) {
      var onNavBreakpoint = function (event) {
        if (!event.matches) setNav(false);
      };
      if (narrowNav.addEventListener) narrowNav.addEventListener("change", onNavBreakpoint);
      else if (narrowNav.addListener) narrowNav.addListener(onNavBreakpoint);
    }
  }

  /* Keep the current section when switching language */
  document.querySelectorAll(".lang-switch a").forEach(function (link) {
    link.addEventListener("click", function () {
      var hash = window.location.hash;
      if (!hash) return;
      var base = (link.getAttribute("href") || "").split("#")[0];
      link.setAttribute("href", base + hash);
    });
  });

  /* Toast + copy to clipboard */
  var toastTimer = null;
  function toast(message) {
    var el = document.querySelector(".toast");
    if (!el) {
      el = document.createElement("div");
      el.className = "toast";
      el.setAttribute("role", "status");
      el.setAttribute("aria-live", "polite");
      el.setAttribute("aria-atomic", "true");
      document.body.appendChild(el);
    }
    el.textContent = message;
    el.classList.add("show");
    window.clearTimeout(toastTimer);
    toastTimer = window.setTimeout(function () {
      el.classList.remove("show");
    }, 2000);
  }

  function legacyCopy(text) {
    var area = document.createElement("textarea");
    area.value = text;
    area.setAttribute("readonly", "");
    area.style.position = "fixed";
    area.style.opacity = "0";
    document.body.appendChild(area);
    area.select();
    var ok = false;
    try {
      ok = document.execCommand("copy");
    } catch (err) {
      ok = false;
    }
    document.body.removeChild(area);
    return ok;
  }

  function copyText(text, done) {
    if (navigator.clipboard && window.isSecureContext) {
      navigator.clipboard.writeText(text).then(
        function () { done(true); },
        function () { done(legacyCopy(text)); }
      );
    } else {
      done(legacyCopy(text));
    }
  }

  document.querySelectorAll("[data-copy]").forEach(function (button) {
    var resetTimer = null;
    button.addEventListener("click", function () {
      var text = button.getAttribute("data-copy") || "";
      var label = button.getAttribute("data-label") || (isFrench ? "Copié dans le presse-papiers" : "Copied to clipboard");
      var failMessage = button.getAttribute("data-fail") || (isFrench ? "Échec de la copie — sélectionnez le texte manuellement" : "Copy failed — select the text manually");
      copyText(text, function (ok) {
        toast(ok ? label + (text.length > 22 ? " — " + text.slice(0, 22) + "…" : "") : failMessage);
        if (!ok) return;
        button.classList.add("copied");
        window.clearTimeout(resetTimer);
        resetTimer = window.setTimeout(function () {
          button.classList.remove("copied");
        }, 1800);
      });
    });
  });

  /* Scroll reveal */
  var reveals = document.querySelectorAll(".reveal");
  if (reveals.length) {
    if ("IntersectionObserver" in window) {
      var observer = new IntersectionObserver(
        function (entries) {
          entries.forEach(function (entry) {
            if (!entry.isIntersecting) return;
            entry.target.classList.add("in");
            observer.unobserve(entry.target);
          });
        },
        { rootMargin: "0px 0px -8% 0px", threshold: 0.08 }
      );
      reveals.forEach(function (el, index) {
        el.style.transitionDelay = (index % 3) * 60 + "ms";
        observer.observe(el);
      });
    } else {
      reveals.forEach(function (el) {
        el.classList.add("in");
      });
    }
  }

  /* Screenshot lightbox */
  var cards = Array.prototype.slice.call(document.querySelectorAll(".shot-card"));
  var lightbox = document.getElementById("lightbox");
  var lightboxImg = document.getElementById("lightbox-img");
  var lightboxTitle = document.getElementById("lightbox-title");
  var lightboxCaption = document.getElementById("lightbox-caption");
  var lightboxCount = document.getElementById("lightbox-count");
  var closeBtn = document.getElementById("lightbox-close");
  var prevBtn = document.getElementById("lightbox-prev");
  var nextBtn = document.getElementById("lightbox-next");
  var current = 0;
  var lightboxReady =
    !!lightbox && !!lightboxImg &&
    typeof lightbox.showModal === "function" && typeof lightbox.close === "function";

  if (cards.length && lightboxReady) {
    function show(index) {
      current = (index + cards.length) % cards.length;
      var card = cards[current];
      var thumb = card.querySelector("img");
      lightboxImg.src = card.getAttribute("data-shot") || "";
      lightboxImg.alt = thumb ? thumb.alt : "";
      if (lightboxTitle) lightboxTitle.textContent = card.getAttribute("data-title") || "";
      if (lightboxCaption) lightboxCaption.textContent = card.getAttribute("data-caption") || "";
      if (lightboxCount) lightboxCount.textContent = (current + 1) + " / " + cards.length;
    }

    function openLightbox(index) {
      show(index);
      lightbox.showModal();
      document.documentElement.classList.add("lightbox-open");
    }

    function closeLightbox() {
      lightbox.close();
    }

    cards.forEach(function (card, index) {
      card.addEventListener("click", function () {
        openLightbox(index);
      });
    });

    if (closeBtn) closeBtn.addEventListener("click", closeLightbox);
    if (prevBtn) prevBtn.addEventListener("click", function () { show(current - 1); });
    if (nextBtn) nextBtn.addEventListener("click", function () { show(current + 1); });

    lightbox.addEventListener("click", function (event) {
      var target = event.target;
      if (
        target === lightbox ||
        (target && target.classList && (target.classList.contains("lightbox-inner") || target.classList.contains("lightbox-figure")))
      ) {
        closeLightbox();
      }
    });

    lightbox.addEventListener("keydown", function (event) {
      if (event.key === "ArrowLeft") {
        event.preventDefault();
        show(current - 1);
      } else if (event.key === "ArrowRight") {
        event.preventDefault();
        show(current + 1);
      }
    });

    /* Horizontal swipe on touch screens */
    var touchStartX = null;
    lightbox.addEventListener("touchstart", function (event) {
      if (event.touches.length !== 1) return;
      touchStartX = event.touches[0].clientX;
    }, { passive: true });
    lightbox.addEventListener("touchend", function (event) {
      if (touchStartX === null || !event.changedTouches.length) return;
      var dx = event.changedTouches[0].clientX - touchStartX;
      touchStartX = null;
      if (Math.abs(dx) < 50) return;
      show(dx < 0 ? current + 1 : current - 1);
    }, { passive: true });

    lightbox.addEventListener("close", function () {
      document.documentElement.classList.remove("lightbox-open");
      if (cards[current]) cards[current].focus({ preventScroll: true });
    });
  } else if (cards.length) {
    /* No <dialog> support: open the full-size screenshot in a new tab instead. */
    cards.forEach(function (card) {
      card.addEventListener("click", function () {
        var shot = card.getAttribute("data-shot");
        if (shot) window.open(shot, "_blank", "noopener");
      });
    });
  }
})();
