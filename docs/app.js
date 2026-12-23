/* Gestionnaire showcase — lightweight interactions, no dependencies. */
(function () {
  "use strict";

  var header = document.querySelector(".site-header");
  var navToggle = document.getElementById("nav-toggle");
  var nav = document.getElementById("primary-nav");

  /* Sticky header state */
  function updateHeader() {
    if (!header) return;
    header.classList.toggle("scrolled", window.scrollY > 12);
  }
  updateHeader();
  window.addEventListener("scroll", updateHeader, { passive: true });

  /* Mobile navigation */
  function setNav(open) {
    if (!header || !navToggle) return;
    header.classList.toggle("nav-open", open);
    navToggle.setAttribute("aria-expanded", open ? "true" : "false");
    var openLabel = navToggle.getAttribute("data-label-open") || "Open navigation";
    var closeLabel = navToggle.getAttribute("data-label-close") || "Close navigation";
    navToggle.setAttribute("aria-label", open ? closeLabel : openLabel);
  }

  if (navToggle && header) {
    navToggle.addEventListener("click", function () {
      setNav(!header.classList.contains("nav-open"));
    });

    if (nav) {
      nav.querySelectorAll("a").forEach(function (link) {
        link.addEventListener("click", function () {
          setNav(false);
        });
      });
    }

    document.addEventListener("click", function (event) {
      if (!header.classList.contains("nav-open")) return;
      if (header.contains(event.target)) return;
      setNav(false);
    });

    document.addEventListener("keydown", function (event) {
      if (event.key === "Escape" && header.classList.contains("nav-open")) {
        setNav(false);
        navToggle.focus();
      }
    });
  }

  /* Toast + copy to clipboard */
  var toastTimer = null;
  function toast(message) {
    var el = document.querySelector(".toast");
    if (!el) {
      el = document.createElement("div");
      el.className = "toast";
      el.setAttribute("role", "status");
      el.setAttribute("aria-live", "polite");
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
    button.addEventListener("click", function () {
      var text = button.getAttribute("data-copy") || "";
      var label = button.getAttribute("data-label") || "Copied to clipboard";
      var failMessage = button.getAttribute("data-fail") || "Copy failed — select the text manually";
      var span = button.querySelector("span");
      var original = span ? span.textContent : "";
      copyText(text, function (ok) {
        toast(ok ? label + (text.length > 22 ? " — " + text.slice(0, 22) + "…" : "") : failMessage);
        if (!ok) return;
        button.classList.add("copied");
        if (span) span.textContent = "Copied";
        window.setTimeout(function () {
          button.classList.remove("copied");
          if (span) span.textContent = original;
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

  if (cards.length && lightbox && lightboxImg && typeof lightbox.showModal === "function") {
    function show(index) {
      current = (index + cards.length) % cards.length;
      var card = cards[current];
      var thumb = card.querySelector("img");
      lightboxImg.src = card.getAttribute("data-shot") || "";
      lightboxImg.alt = thumb ? thumb.alt : "";
      lightboxTitle.textContent = card.getAttribute("data-title") || "";
      lightboxCaption.textContent = card.getAttribute("data-caption") || "";
      lightboxCount.textContent = (current + 1) + " / " + cards.length;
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

    closeBtn.addEventListener("click", closeLightbox);
    prevBtn.addEventListener("click", function () { show(current - 1); });
    nextBtn.addEventListener("click", function () { show(current + 1); });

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

    lightbox.addEventListener("close", function () {
      document.documentElement.classList.remove("lightbox-open");
      if (cards[current]) cards[current].focus({ preventScroll: true });
    });
  }
})();
