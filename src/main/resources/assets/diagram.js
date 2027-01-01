(function () {
  "use strict";

  var dataEl = document.getElementById("diagram-data");
  var stageEl = document.getElementById("diagram-stage");
  var popoverEl = document.getElementById("diagram-popover");
  var rawEl = document.getElementById("diagram-raw");
  var noteEl = document.getElementById("diagram-note");
  var closeSelfEl = document.getElementById("filter-close-self");
  var groupMdiEl = document.getElementById("filter-group-mdi");
  var modulesEl = document.getElementById("filter-modules");
  var copyBtn = document.getElementById("diagram-copy-btn");
  var toggleRawBtn = document.getElementById("diagram-toggle-raw-btn");
  var downloadSvgBtn = document.getElementById("diagram-download-svg-btn");
  var zoomOutBtn = document.getElementById("diagram-zoom-out");
  var zoomInBtn = document.getElementById("diagram-zoom-in");
  var zoomResetBtn = document.getElementById("diagram-zoom-reset");
  var zoomLabelEl = document.getElementById("diagram-zoom-label");

  if (!dataEl || !stageEl) {
    return;
  }

  var payload;
  try {
    payload = JSON.parse(dataEl.value);
  } catch (_error) {
    showNote("遷移図データの読み込みに失敗しました。");
    return;
  }

  var variants = payload.variants || {};
  var nodeLinks = payload.nodeLinks || {};
  var nodeLabels = payload.nodeLabels || {};
  var unresolvedNodes = payload.unresolvedNodes || {};
  var defaultKey = payload.defaultKey || "0-0-0";
  var defaultParts = defaultKey.split("-");
  var projectName = payload.projectName || "vb6-project";

  var MAX_POPOVER_REFS = 6;
  var POPOVER_MARGIN = 12;
  var POPOVER_GAP = 8;

  var zoomPercent = 100;
  var renderSeq = 0;
  var currentSource = variants[defaultKey] || "";
  var currentSvgText = "";
  var showingRaw = false;
  var activePopoverNodeId = null;
  var activePopoverAnchor = null;

  function showNote(message) {
    if (!noteEl) {
      return;
    }
    if (!message) {
      noteEl.hidden = true;
      noteEl.textContent = "";
      return;
    }
    noteEl.textContent = message;
    noteEl.hidden = false;
  }

  function flashButtonLabel(button, label) {
    if (!button) {
      return;
    }
    var original = button.getAttribute("data-original-label") || button.textContent;
    button.setAttribute("data-original-label", original);
    button.textContent = label;
    window.setTimeout(function () {
      button.textContent = original;
    }, 1500);
  }

  function fallbackCopy(text) {
    var area = document.createElement("textarea");
    area.value = text;
    area.setAttribute("readonly", "");
    area.style.position = "fixed";
    area.style.left = "-9999px";
    document.body.appendChild(area);
    area.select();
    var ok = false;
    try {
      ok = document.execCommand("copy");
    } catch (_error) {
      ok = false;
    }
    document.body.removeChild(area);
    return ok;
  }

  function copyText(text, button) {
    if (navigator.clipboard && typeof navigator.clipboard.writeText === "function") {
      navigator.clipboard.writeText(text).then(
        function () {
          flashButtonLabel(button, "コピーしました");
        },
        function () {
          flashButtonLabel(
            button,
            fallbackCopy(text) ? "コピーしました" : "コピーに失敗しました"
          );
        }
      );
      return;
    }
    flashButtonLabel(
      button,
      fallbackCopy(text) ? "コピーしました" : "コピーに失敗しました"
    );
  }

  function isSafeRelativeHref(href) {
    return typeof href === "string" && /^(html|logic|xaml)\/[^:]+$/.test(href);
  }

  function currentVariantKey() {
    var closeSelf = closeSelfEl ? (closeSelfEl.checked ? "1" : "0") : (defaultParts[0] || "0");
    var groupMdi = groupMdiEl ? (groupMdiEl.checked ? "1" : "0") : (defaultParts[1] || "0");
    var modules = modulesEl ? (modulesEl.checked ? "1" : "0") : (defaultParts[2] || "0");
    return closeSelf + "-" + groupMdi + "-" + modules;
  }

  function extractNodeId(nodeEl) {
    var dataId = nodeEl.getAttribute("data-id");
    if (dataId && /^n\d+$/.test(dataId)) {
      return dataId;
    }
    var id = nodeEl.getAttribute("id") || "";
    var match = /(?:^|-)flowchart-(n\d+)-/.exec(id);
    if (match) {
      return match[1];
    }
    return /^n\d+$/.test(id) ? id : null;
  }

  function closePopover(restoreFocus) {
    if (!popoverEl) {
      return;
    }
    var prevAnchor = activePopoverAnchor;
    if (prevAnchor) {
      prevAnchor.setAttribute("aria-expanded", "false");
    }
    popoverEl.hidden = true;
    popoverEl.textContent = "";
    activePopoverNodeId = null;
    activePopoverAnchor = null;
    if (restoreFocus && prevAnchor && typeof prevAnchor.focus === "function") {
      prevAnchor.focus();
    }
  }

  function positionPopover() {
    if (!popoverEl || popoverEl.hidden || !activePopoverAnchor) {
      return;
    }
    var anchorRect = activePopoverAnchor.getBoundingClientRect();
    var viewportWidth = window.innerWidth || document.documentElement.clientWidth || 1024;
    var viewportHeight = window.innerHeight || document.documentElement.clientHeight || 768;
    if (
      anchorRect.bottom < 0 ||
      anchorRect.top > viewportHeight ||
      anchorRect.right < 0 ||
      anchorRect.left > viewportWidth
    ) {
      closePopover(false);
      return;
    }
    var popRect = popoverEl.getBoundingClientRect();
    var popWidth = popRect.width || 320;
    var popHeight = popRect.height || 140;

    var left = anchorRect.left + anchorRect.width / 2 - popWidth / 2;
    left = Math.max(POPOVER_MARGIN, Math.min(left, viewportWidth - popWidth - POPOVER_MARGIN));

    var top = anchorRect.bottom + POPOVER_GAP;
    if (top + popHeight > viewportHeight - POPOVER_MARGIN) {
      var above = anchorRect.top - popHeight - POPOVER_GAP;
      if (above >= POPOVER_MARGIN) {
        top = above;
      } else {
        top = Math.max(POPOVER_MARGIN, viewportHeight - popHeight - POPOVER_MARGIN);
      }
    }

    popoverEl.style.left = Math.round(left) + "px";
    popoverEl.style.top = Math.round(top) + "px";
  }

  function openUnresolvedPopover(nodeId, nodeEl) {
    if (!popoverEl) {
      return;
    }
    if (activePopoverNodeId === nodeId && !popoverEl.hidden) {
      closePopover(false);
      return;
    }
    var info = unresolvedNodes[nodeId];
    if (!info) {
      return;
    }
    if (activePopoverAnchor && activePopoverAnchor !== nodeEl) {
      activePopoverAnchor.setAttribute("aria-expanded", "false");
    }

    popoverEl.textContent = "";

    var header = document.createElement("div");
    header.className = "diagram-popover-header";

    var heading = document.createElement("div");
    heading.className = "diagram-popover-heading";

    var badge = document.createElement("span");
    badge.className = "diagram-popover-badge";
    badge.textContent = "未解決先";

    var title = document.createElement("strong");
    title.id = "diagram-popover-title";
    title.className = "diagram-popover-title";
    title.textContent = info.target || nodeLabels[nodeId] || nodeId;

    heading.appendChild(badge);
    heading.appendChild(title);

    var closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "diagram-popover-close";
    closeBtn.setAttribute("aria-label", "閉じる");
    closeBtn.textContent = "×";
    closeBtn.addEventListener("click", function (event) {
      event.stopPropagation();
      closePopover(true);
    });

    header.appendChild(heading);
    header.appendChild(closeBtn);
    popoverEl.appendChild(header);

    if (info.summary) {
      var summary = document.createElement("p");
      summary.className = "diagram-popover-summary";
      summary.textContent = info.summary;
      popoverEl.appendChild(summary);
    }

    if (info.detail) {
      var detail = document.createElement("p");
      detail.className = "diagram-popover-detail";
      detail.textContent = info.detail;
      popoverEl.appendChild(detail);
    }

    var refs = Array.isArray(info.references) ? info.references : [];
    if (refs.length > 0) {
      var refsTitle = document.createElement("p");
      refsTitle.className = "diagram-popover-refs-title";
      refsTitle.textContent = "参照元（" + refs.length + " 件）";
      popoverEl.appendChild(refsTitle);

      var list = document.createElement("ul");
      list.className = "diagram-popover-refs";
      var limit = Math.min(refs.length, MAX_POPOVER_REFS);
      for (var i = 0; i < limit; i++) {
        var ref = refs[i];
        var item = document.createElement("li");
        var sourceName = ref && ref.source ? ref.source : "?";
        if (ref && isSafeRelativeHref(ref.href)) {
          var link = document.createElement("a");
          link.href = ref.href;
          link.textContent = sourceName;
          item.appendChild(link);
        } else {
          var sourceSpan = document.createElement("span");
          sourceSpan.textContent = sourceName;
          item.appendChild(sourceSpan);
        }
        if (ref && ref.detail) {
          item.appendChild(document.createTextNode(" — " + ref.detail));
        }
        list.appendChild(item);
      }
      popoverEl.appendChild(list);

      if (refs.length > limit) {
        var more = document.createElement("p");
        more.className = "diagram-popover-more";
        more.textContent = "ほか " + (refs.length - limit) + " 件（下の「画面遷移」一覧を参照）";
        popoverEl.appendChild(more);
      }
    }

    activePopoverNodeId = nodeId;
    activePopoverAnchor = nodeEl;
    nodeEl.setAttribute("aria-expanded", "true");
    popoverEl.hidden = false;
    positionPopover();
  }

  function attachNodeLinks(svgEl) {
    var nodes = svgEl.querySelectorAll(".node");
    Array.prototype.forEach.call(nodes, function (nodeEl) {
      var nodeId = extractNodeId(nodeEl);
      if (!nodeId) {
        return;
      }
      var href = nodeLinks[nodeId];
      if (isSafeRelativeHref(href)) {
        var label = nodeLabels[nodeId] || nodeId;
        nodeEl.classList.add("diagram-node-link");
        nodeEl.setAttribute("role", "link");
        nodeEl.setAttribute("tabindex", "0");
        nodeEl.setAttribute("aria-label", label + " を開く");
        var titleEl = document.createElementNS("http://www.w3.org/2000/svg", "title");
        titleEl.textContent = label + " を開く";
        nodeEl.insertBefore(titleEl, nodeEl.firstChild);

        nodeEl.addEventListener("click", function () {
          window.location.href = href;
        });
        nodeEl.addEventListener("keydown", function (event) {
          if (event.key === "Enter" || event.key === " ") {
            event.preventDefault();
            window.location.href = href;
          }
        });
        return;
      }

      var unresolved = unresolvedNodes[nodeId];
      if (unresolved) {
        var unresolvedLabel = unresolved.target || nodeLabels[nodeId] || nodeId;
        nodeEl.classList.add("diagram-node-unresolved");
        nodeEl.setAttribute("role", "button");
        nodeEl.setAttribute("tabindex", "0");
        nodeEl.setAttribute("aria-haspopup", "dialog");
        nodeEl.setAttribute("aria-expanded", "false");
        nodeEl.setAttribute("aria-label", unresolvedLabel + "（未解決先・クリックして理由を表示）");
        var unresolvedTitle = document.createElementNS("http://www.w3.org/2000/svg", "title");
        unresolvedTitle.textContent = unresolvedLabel + " — 未解決先（クリックして理由を表示）";
        nodeEl.insertBefore(unresolvedTitle, nodeEl.firstChild);

        nodeEl.addEventListener("click", function (event) {
          event.stopPropagation();
          openUnresolvedPopover(nodeId, nodeEl);
        });
        nodeEl.addEventListener("keydown", function (event) {
          if (event.key === "Enter" || event.key === " ") {
            event.preventDefault();
            event.stopPropagation();
            openUnresolvedPopover(nodeId, nodeEl);
          }
        });
      }
    });
  }

  function applyZoom() {
    if (zoomLabelEl) {
      zoomLabelEl.textContent = zoomPercent + "%";
    }
    var svgEl = stageEl.querySelector("svg");
    if (!svgEl) {
      return;
    }
    var baseWidth = parseFloat(svgEl.getAttribute("data-base-width") || "0");
    if (!(baseWidth > 0)) {
      return;
    }
    if (zoomPercent === 100) {
      svgEl.style.width = "100%";
      svgEl.style.maxWidth = Math.round(baseWidth) + "px";
      svgEl.style.height = "auto";
      positionPopover();
      return;
    }
    var fitWidth = Math.min(baseWidth, Math.max(320, stageEl.clientWidth - 32));
    svgEl.style.width = Math.round((fitWidth * zoomPercent) / 100) + "px";
    svgEl.style.maxWidth = "none";
    svgEl.style.height = "auto";
    positionPopover();
  }

  function showFallback(source, message) {
    currentSvgText = "";
    stageEl.textContent = "";
    var pre = document.createElement("pre");
    pre.className = "diagram-fallback";
    var code = document.createElement("code");
    code.textContent = source || "表示対象の遷移はありません。";
    pre.appendChild(code);
    stageEl.appendChild(pre);
    if (downloadSvgBtn) {
      downloadSvgBtn.disabled = true;
    }
    showNote(message);
  }

  function renderCurrent() {
    closePopover(false);
    var key = currentVariantKey();
    var source = Object.prototype.hasOwnProperty.call(variants, key)
      ? variants[key]
      : variants[defaultKey] || "";
    currentSource = source || "";

    if (rawEl) {
      rawEl.textContent = currentSource;
    }

    if (!currentSource) {
      currentSvgText = "";
      stageEl.textContent = "";
      var empty = document.createElement("p");
      empty.className = "diagram-empty";
      empty.textContent = "現在のフィルタ条件に一致する画面遷移・MDI 関係はありません。";
      stageEl.appendChild(empty);
      if (downloadSvgBtn) {
        downloadSvgBtn.disabled = true;
      }
      showNote("");
      return;
    }

    if (!window.mermaid) {
      showFallback(
        currentSource,
        "Mermaid ライブラリが読み込めなかったため、原文を表示しています。"
      );
      return;
    }

    var mySeq = ++renderSeq;
    var svgId = "project-relation-svg-" + mySeq;

    try {
      window.mermaid.initialize({
        startOnLoad: false,
        securityLevel: "strict",
        theme: "neutral"
      });
    } catch (_error) {
      showFallback(currentSource, "Mermaid の初期化に失敗したため、原文を表示しています。");
      return;
    }

    Promise.resolve()
      .then(function () {
        return window.mermaid.render(svgId, currentSource);
      })
      .then(function (result) {
        if (mySeq !== renderSeq) {
          return;
        }
        if (!result || typeof result.svg !== "string") {
          showFallback(
            currentSource,
            "Mermaid 図を描画できなかったため、原文を表示しています。"
          );
          return;
        }
        stageEl.innerHTML = result.svg;
        var svgEl = stageEl.querySelector("svg");
        if (svgEl) {
          var rectWidth = 0;
          var viewBox = svgEl.getAttribute("viewBox");
          if (viewBox) {
            var parts = viewBox.trim().split(/[\s,]+/);
            if (parts.length === 4) {
              rectWidth = parseFloat(parts[2]);
            }
          }
          if (!(rectWidth > 0)) {
            rectWidth = svgEl.getBoundingClientRect().width;
          }
          if (rectWidth > 0) {
            svgEl.setAttribute("data-base-width", String(rectWidth));
          }
          attachNodeLinks(svgEl);
          applyZoom();
          currentSvgText = new XMLSerializer().serializeToString(svgEl);
          if (downloadSvgBtn) {
            downloadSvgBtn.disabled = false;
          }
        }
        showNote("");
      })
      .catch(function (error) {
        if (mySeq !== renderSeq) {
          return;
        }
        showFallback(
          currentSource,
          "Mermaid 図を描画できなかったため、原文を表示しています。" +
            (error && error.message ? " (" + error.message + ")" : "")
        );
      });
  }

  function downloadSvg() {
    if (!currentSvgText) {
      return;
    }
    var safeName = String(projectName).replace(/[\\/:*?"<>|\s]+/g, "_") || "vb6-project";
    var blob = new Blob([currentSvgText], { type: "image/svg+xml;charset=utf-8" });
    var url = URL.createObjectURL(blob);
    var link = document.createElement("a");
    link.href = url;
    link.download = safeName + "-transitions.svg";
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    window.setTimeout(function () {
      URL.revokeObjectURL(url);
    }, 1000);
  }

  [closeSelfEl, groupMdiEl, modulesEl].forEach(function (el) {
    if (el) {
      el.addEventListener("change", renderCurrent);
    }
  });

  if (copyBtn) {
    copyBtn.addEventListener("click", function () {
      copyText(currentSource, copyBtn);
    });
  }

  if (toggleRawBtn && rawEl) {
    toggleRawBtn.addEventListener("click", function () {
      showingRaw = !showingRaw;
      rawEl.hidden = !showingRaw;
      toggleRawBtn.textContent = showingRaw ? "原文を隠す" : "Mermaid 原文";
    });
  }

  if (downloadSvgBtn) {
    downloadSvgBtn.addEventListener("click", downloadSvg);
  }

  if (zoomOutBtn) {
    zoomOutBtn.addEventListener("click", function () {
      zoomPercent = Math.max(50, zoomPercent - 25);
      applyZoom();
    });
  }

  if (zoomInBtn) {
    zoomInBtn.addEventListener("click", function () {
      zoomPercent = Math.min(400, zoomPercent + 25);
      applyZoom();
    });
  }

  if (zoomResetBtn) {
    zoomResetBtn.addEventListener("click", function () {
      zoomPercent = 100;
      applyZoom();
    });
  }

  if (popoverEl) {
    popoverEl.addEventListener("click", function (event) {
      event.stopPropagation();
    });
  }

  document.addEventListener("click", function (event) {
    if (!popoverEl || popoverEl.hidden) {
      return;
    }
    if (!popoverEl.contains(event.target)) {
      closePopover(false);
    }
  });

  document.addEventListener("keydown", function (event) {
    if (event.key === "Escape" && popoverEl && !popoverEl.hidden) {
      closePopover(true);
    }
  });

  window.addEventListener("resize", positionPopover);
  window.addEventListener("scroll", positionPopover, { passive: true });
  stageEl.addEventListener("scroll", positionPopover, { passive: true });

  renderCurrent();
})();
