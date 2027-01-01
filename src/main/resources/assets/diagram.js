(function () {
  "use strict";

  var dataEl = document.getElementById("diagram-data");
  var stageEl = document.getElementById("diagram-stage");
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
  var defaultKey = payload.defaultKey || "0-0-0";
  var defaultParts = defaultKey.split("-");
  var projectName = payload.projectName || "vb6-project";

  var zoomPercent = 100;
  var renderSeq = 0;
  var currentSource = variants[defaultKey] || "";
  var currentSvgText = "";
  var showingRaw = false;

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

  function attachNodeLinks(svgEl) {
    var nodes = svgEl.querySelectorAll(".node");
    Array.prototype.forEach.call(nodes, function (nodeEl) {
      var nodeId = extractNodeId(nodeEl);
      if (!nodeId) {
        return;
      }
      var href = nodeLinks[nodeId];
      if (!isSafeRelativeHref(href)) {
        return;
      }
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
      return;
    }
    var fitWidth = Math.min(baseWidth, Math.max(320, stageEl.clientWidth - 32));
    svgEl.style.width = Math.round((fitWidth * zoomPercent) / 100) + "px";
    svgEl.style.maxWidth = "none";
    svgEl.style.height = "auto";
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

  renderCurrent();
})();
