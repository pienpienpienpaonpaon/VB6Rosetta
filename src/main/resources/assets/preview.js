(function () {
  "use strict";

  var viewportEl = document.getElementById("preview-viewport");
  var stageEl = document.getElementById("preview-stage");
  var windowEl = stageEl ? stageEl.querySelector(".vb-window") : null;
  var fitWidthBtn = document.getElementById("preview-fit-width");
  var fitScreenBtn = document.getElementById("preview-fit-screen");
  var actualBtn = document.getElementById("preview-actual-size");
  var zoomOutBtn = document.getElementById("preview-zoom-out");
  var zoomInBtn = document.getElementById("preview-zoom-in");
  var zoomLabelEl = document.getElementById("preview-zoom-label");
  var scaleNoteEl = document.getElementById("preview-scale-note");
  var toolbarEl = document.querySelector(".preview-toolbar");
  var breadcrumbBarEl = document.querySelector(".breadcrumb-bar");

  if (!viewportEl || !stageEl || !windowEl) {
    return;
  }

  var MIN_SCALE = 0.25;
  var MAX_SCALE = 2.0;
  var mode = "fit-width";
  var manualScale = 1;
  var currentScale = 1;
  var lastViewportWidth = -1;
  var lastInnerHeight = -1;
  var pendingRaf = 0;

  function clamp(value, min, max) {
    return Math.min(max, Math.max(min, value));
  }

  function parsePixels(value) {
    var parsed = parseFloat(value);
    return Number.isFinite(parsed) ? parsed : 0;
  }

  function computeScale() {
    var naturalWidth = windowEl.offsetWidth;
    var naturalHeight = windowEl.offsetHeight;
    if (naturalWidth <= 0 || naturalHeight <= 0) {
      return 1;
    }

    var viewportStyle = window.getComputedStyle(viewportEl);
    var padX =
      parsePixels(viewportStyle.paddingLeft) +
      parsePixels(viewportStyle.paddingRight);
    var padY =
      parsePixels(viewportStyle.paddingTop) +
      parsePixels(viewportStyle.paddingBottom);

    var availableWidth = Math.max(120, viewportEl.clientWidth - padX - 2);
    var headerHeight =
      (breadcrumbBarEl ? breadcrumbBarEl.offsetHeight : 0) +
      (toolbarEl ? toolbarEl.offsetHeight : 0);
    var availableHeight = Math.max(
      200,
      window.innerHeight - headerHeight - padY - 32
    );

    if (mode === "fit-width") {
      return clamp(Math.min(1, availableWidth / naturalWidth), MIN_SCALE, 1);
    }
    if (mode === "fit-screen") {
      return clamp(
        Math.min(
          1,
          availableWidth / naturalWidth,
          availableHeight / naturalHeight
        ),
        MIN_SCALE,
        1
      );
    }
    if (mode === "manual") {
      return clamp(manualScale, MIN_SCALE, MAX_SCALE);
    }
    return 1;
  }

  function updateControls(scale) {
    if (fitWidthBtn) {
      fitWidthBtn.setAttribute("aria-pressed", String(mode === "fit-width"));
    }
    if (fitScreenBtn) {
      fitScreenBtn.setAttribute("aria-pressed", String(mode === "fit-screen"));
    }
    if (actualBtn) {
      actualBtn.setAttribute("aria-pressed", String(mode === "actual"));
    }
    if (zoomLabelEl) {
      zoomLabelEl.textContent = Math.round(scale * 100) + "%";
    }
    if (zoomOutBtn) {
      zoomOutBtn.disabled = scale <= MIN_SCALE + 0.0005;
    }
    if (zoomInBtn) {
      zoomInBtn.disabled = scale >= MAX_SCALE - 0.0005;
    }
    if (scaleNoteEl) {
      if (
        (mode === "fit-width" || mode === "fit-screen") &&
        scale < 0.9995
      ) {
        scaleNoteEl.textContent =
          mode === "fit-screen"
            ? "画面内に合わせて縮小中"
            : "枠幅に合わせて縮小中";
        scaleNoteEl.hidden = false;
      } else {
        scaleNoteEl.textContent = "";
        scaleNoteEl.hidden = true;
      }
    }
  }

  function applyScale() {
    var naturalWidth = windowEl.offsetWidth;
    var naturalHeight = windowEl.offsetHeight;
    if (naturalWidth <= 0 || naturalHeight <= 0) {
      return;
    }

    lastViewportWidth = viewportEl.clientWidth;
    lastInnerHeight = window.innerHeight;

    var scale = computeScale();
    currentScale = scale;

    if (Math.abs(scale - 1) < 0.0005) {
      windowEl.style.transform = "";
      windowEl.style.transformOrigin = "";
      stageEl.style.width = "";
      stageEl.style.height = "";
      stageEl.classList.remove("is-scaled");
    } else {
      windowEl.style.transformOrigin = "top left";
      windowEl.style.transform = "scale(" + scale.toFixed(4) + ")";
      stageEl.style.width = Math.ceil(naturalWidth * scale) + "px";
      stageEl.style.height = Math.ceil(naturalHeight * scale) + "px";
      stageEl.classList.add("is-scaled");
    }

    updateControls(scale);
  }

  function scheduleResizeApply() {
    if (mode !== "fit-width" && mode !== "fit-screen") {
      return;
    }
    if (
      viewportEl.clientWidth === lastViewportWidth &&
      window.innerHeight === lastInnerHeight
    ) {
      return;
    }
    if (pendingRaf) {
      return;
    }
    pendingRaf = window.requestAnimationFrame(function () {
      pendingRaf = 0;
      applyScale();
    });
  }

  if (fitWidthBtn) {
    fitWidthBtn.addEventListener("click", function () {
      mode = "fit-width";
      applyScale();
    });
  }
  if (fitScreenBtn) {
    fitScreenBtn.addEventListener("click", function () {
      mode = "fit-screen";
      applyScale();
    });
  }
  if (actualBtn) {
    actualBtn.addEventListener("click", function () {
      mode = "actual";
      manualScale = 1;
      applyScale();
    });
  }
  if (zoomOutBtn) {
    zoomOutBtn.addEventListener("click", function () {
      manualScale = clamp(
        Math.floor(currentScale * 10 - 0.001) / 10,
        MIN_SCALE,
        MAX_SCALE
      );
      mode = "manual";
      applyScale();
    });
  }
  if (zoomInBtn) {
    zoomInBtn.addEventListener("click", function () {
      manualScale = clamp(
        Math.ceil(currentScale * 10 + 0.001) / 10,
        MIN_SCALE,
        MAX_SCALE
      );
      mode = "manual";
      applyScale();
    });
  }

  if (typeof ResizeObserver === "function") {
    var observer = new ResizeObserver(scheduleResizeApply);
    observer.observe(viewportEl);
  }
  window.addEventListener("resize", scheduleResizeApply);
  window.addEventListener("load", applyScale);

  applyScale();
})();
