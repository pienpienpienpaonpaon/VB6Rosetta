(function () {
  "use strict";

  var sourceEl = document.getElementById("doc-source");
  var metaEl = document.getElementById("doc-meta");
  var contentEl = document.getElementById("doc-content");
  var tocEl = document.getElementById("doc-toc");
  var layoutEl = document.getElementById("doc-layout");
  var copyDocBtn = document.getElementById("copy-doc-btn");
  var toggleRawBtn = document.getElementById("toggle-raw-btn");

  if (!sourceEl || !contentEl) {
    return;
  }

  var source = sourceEl.value;
  var viewerMode = document.body.getAttribute("data-viewer") || "markdown";
  var sourceHref = document.body.getAttribute("data-source-href") || "";

  function escapeHtml(text) {
    return String(text)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function flashButtonLabel(button, label) {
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

  function normalizeLanguage(lang) {
    var value = (lang || "").trim().toLowerCase();
    if (value === "vb" || value === "vb6" || value === "vba") {
      return "vbnet";
    }
    if (value === "xaml") {
      return "xml";
    }
    return value;
  }

  function highlightCode(text, lang) {
    var normalized = normalizeLanguage(lang);
    if (
      window.hljs &&
      normalized &&
      typeof window.hljs.getLanguage === "function" &&
      window.hljs.getLanguage(normalized)
    ) {
      try {
        return {
          html: window.hljs.highlight(text, {
            language: normalized,
            ignoreIllegals: true
          }).value,
          language: normalized
        };
      } catch (_error) {
        return { html: escapeHtml(text), language: "" };
      }
    }
    return { html: escapeHtml(text), language: "" };
  }

  function showSidebar(show) {
    if (!layoutEl) {
      return;
    }
    if (show) {
      layoutEl.classList.remove("no-sidebar");
    } else {
      layoutEl.classList.add("no-sidebar");
    }
  }

  function buildTocFromHeadings(container) {
    if (!tocEl) {
      return;
    }
    tocEl.textContent = "";
    var headings = container.querySelectorAll("h2, h3");
    if (headings.length < 2) {
      showSidebar(false);
      return;
    }
    var title = document.createElement("p");
    title.className = "doc-toc-title";
    title.textContent = "目次";
    tocEl.appendChild(title);

    var list = document.createElement("ul");
    for (var i = 0; i < headings.length; i++) {
      var heading = headings[i];
      var id = "sec-" + i;
      heading.id = id;

      var item = document.createElement("li");
      item.className = heading.tagName === "H3" ? "toc-level-3" : "toc-level-2";

      var link = document.createElement("a");
      link.href = "#" + id;
      link.textContent = heading.textContent || "";
      item.appendChild(link);
      list.appendChild(item);
    }
    tocEl.appendChild(list);
    showSidebar(true);
  }

  function renderMermaidDiagrams(container, mermaidSources) {
    if (!mermaidSources.length || !window.mermaid) {
      return;
    }
    try {
      window.mermaid.initialize({
        startOnLoad: false,
        securityLevel: "strict",
        theme: "neutral"
      });
    } catch (_error) {
      return;
    }

    var blocks = container.querySelectorAll(".mermaid-diagram[data-mermaid-index]");
    Array.prototype.forEach.call(blocks, function (block) {
      var index = parseInt(block.getAttribute("data-mermaid-index"), 10);
      var diagramSource = mermaidSources[index];
      if (typeof diagramSource !== "string") {
        return;
      }
      var body = block.querySelector(".mermaid-body");
      if (!body) {
        return;
      }
      Promise.resolve()
        .then(function () {
          return window.mermaid.render("mermaid-svg-" + index, diagramSource);
        })
        .then(function (result) {
          if (result && typeof result.svg === "string") {
            body.innerHTML = result.svg;
          }
        })
        .catch(function (error) {
          var note = document.createElement("p");
          note.className = "mermaid-note";
          note.textContent =
            "Mermaid 図を描画できなかったため、原文を表示しています。" +
            (error && error.message ? " (" + error.message + ")" : "");
          block.appendChild(note);
        });
    });
  }

  function attachMermaidCopyHandlers(container, mermaidSources) {
    var buttons = container.querySelectorAll(".mermaid-copy-btn[data-mermaid-copy-index]");
    Array.prototype.forEach.call(buttons, function (button) {
      button.addEventListener("click", function () {
        var index = parseInt(button.getAttribute("data-mermaid-copy-index"), 10);
        var text = mermaidSources[index];
        if (typeof text === "string") {
          copyText(text, button);
        }
      });
    });
  }

  function attachCodeCopyHandlers(container, codeBlocks) {
    var buttons = container.querySelectorAll(".code-copy-btn[data-copy-index]");
    Array.prototype.forEach.call(buttons, function (button) {
      button.addEventListener("click", function () {
        var index = parseInt(button.getAttribute("data-copy-index"), 10);
        var text = codeBlocks[index];
        if (typeof text === "string") {
          copyText(text, button);
        }
      });
    });
  }

  function renderMarkdown() {
    if (typeof window.markdownit !== "function") {
      var fallback = document.createElement("pre");
      fallback.className = "raw-source";
      fallback.textContent = source;
      contentEl.textContent = "";
      contentEl.appendChild(fallback);
      showSidebar(false);
      return;
    }

    var mermaidSources = [];
    var codeBlocks = [];

    var md = window.markdownit({
      html: false,
      linkify: false,
      typographer: false
    });

    md.renderer.rules.table_open = function () {
      return '<div class="table-wrap"><table>';
    };
    md.renderer.rules.table_close = function () {
      return "</table></div>";
    };

    md.renderer.rules.fence = function (tokens, idx) {
      var token = tokens[idx];
      var info = (token.info || "").trim();
      var langToken = info ? info.split(/\s+/)[0] : "";
      var content = token.content || "";

      if (langToken.toLowerCase() === "mermaid") {
        var mermaidIndex = mermaidSources.length;
        mermaidSources.push(content);
        return (
          '<div class="mermaid-diagram" data-mermaid-index="' +
          mermaidIndex +
          '">' +
          '<div class="mermaid-caption">' +
          '<span>呼び出し・画面遷移図</span>' +
          '<button type="button" class="code-copy-btn mermaid-copy-btn" data-mermaid-copy-index="' +
          mermaidIndex +
          '">Mermaid コピー</button>' +
          "</div>" +
          '<div class="mermaid-body">' +
          '<pre class="mermaid-fallback"><code>' +
          escapeHtml(content) +
          "</code></pre>" +
          "</div></div>\n"
        );
      }

      var copyIndex = codeBlocks.length;
      codeBlocks.push(content);
      var highlighted = highlightCode(content, langToken);
      var label = langToken || "text";
      var cls = highlighted.language ? ' class="hljs language-' + escapeHtml(highlighted.language) + '"' : ' class="hljs"';

      return (
        '<div class="code-block">' +
        '<div class="code-block-header">' +
        '<span class="code-lang">' +
        escapeHtml(label) +
        "</span>" +
        '<button type="button" class="code-copy-btn" data-copy-index="' +
        copyIndex +
        '">コピー</button>' +
        "</div>" +
        "<pre><code" +
        cls +
        ">" +
        highlighted.html +
        "</code></pre></div>\n"
      );
    };

    var renderedEl = document.createElement("div");
    renderedEl.className = "markdown-body";
    renderedEl.innerHTML = md.render(source);

    var rawEl = document.createElement("pre");
    rawEl.className = "raw-source";
    rawEl.hidden = true;
    rawEl.textContent = source;

    contentEl.textContent = "";
    contentEl.appendChild(renderedEl);
    contentEl.appendChild(rawEl);

    attachCodeCopyHandlers(renderedEl, codeBlocks);
    attachMermaidCopyHandlers(renderedEl, mermaidSources);
    if (sourceHref) {
      linkSourceLinesInElement(renderedEl, sourceHref);
    }
    buildTocFromHeadings(renderedEl);
    renderMermaidDiagrams(renderedEl, mermaidSources);

    if (toggleRawBtn) {
      var showingRaw = false;
      toggleRawBtn.addEventListener("click", function () {
        showingRaw = !showingRaw;
        renderedEl.hidden = showingRaw;
        rawEl.hidden = !showingRaw;
        toggleRawBtn.textContent = showingRaw ? "整形表示" : "原文表示";
      });
    }
  }

  function isExcludedFromAutoLink(node, stopRoot) {
    var current = node.parentNode;
    while (current && current !== stopRoot) {
      if (current.nodeType === 1) {
        var tag = current.tagName;
        if (
          tag === "A" ||
          tag === "CODE" ||
          tag === "PRE" ||
          tag === "SCRIPT" ||
          tag === "STYLE"
        ) {
          return true;
        }
        if (current.classList && current.classList.contains("mermaid-diagram")) {
          return true;
        }
      }
      current = current.parentNode;
    }
    return false;
  }

  function replacePatternWithLinks(container, pattern, buildLink, shouldSkip) {
    if (!document.createTreeWalker) {
      return;
    }
    var walker = document.createTreeWalker(container, 4, null);
    var textNodes = [];
    var current;
    while ((current = walker.nextNode()) !== null) {
      if (!current.nodeValue || (shouldSkip && shouldSkip(current))) {
        continue;
      }
      pattern.lastIndex = 0;
      if (pattern.test(current.nodeValue)) {
        textNodes.push(current);
      }
    }

    for (var i = 0; i < textNodes.length; i++) {
      var textNode = textNodes[i];
      var text = textNode.nodeValue;
      var fragment = document.createDocumentFragment();
      var lastIndex = 0;
      var match;
      pattern.lastIndex = 0;
      while ((match = pattern.exec(text)) !== null) {
        if (match.index > lastIndex) {
          fragment.appendChild(document.createTextNode(text.slice(lastIndex, match.index)));
        }
        var built = buildLink(match);
        if (built) {
          fragment.appendChild(built);
        } else {
          fragment.appendChild(document.createTextNode(match[0]));
        }
        lastIndex = match.index + match[0].length;
      }
      if (lastIndex < text.length) {
        fragment.appendChild(document.createTextNode(text.slice(lastIndex)));
      }
      if (textNode.parentNode) {
        textNode.parentNode.replaceChild(fragment, textNode);
      }
    }
  }

  function linkSourceLinesInElement(root, href) {
    replacePatternWithLinks(
      root,
      /\bL(\d+)(?:[–-]L(\d+))?\b/g,
      function (match) {
        var link = document.createElement("a");
        link.className = "source-line-link";
        link.href = match[2] ? href + "#L" + match[1] + "-L" + match[2] : href + "#L" + match[1];
        link.textContent = match[0];
        link.title = "元ソース " + match[0] + " を開く";
        return link;
      },
      function (node) {
        return isExcludedFromAutoLink(node, root);
      }
    );
  }

  function linkTodoSourceLine(codeEl, href) {
    replacePatternWithLinks(
      codeEl,
      /(—\s*)(L(\d+))\b/g,
      function (match) {
        var frag = document.createDocumentFragment();
        frag.appendChild(document.createTextNode(match[1]));
        var link = document.createElement("a");
        link.className = "source-line-link";
        link.href = href + "#L" + match[3];
        link.textContent = match[2];
        link.title = "元ソース " + match[2] + " を開く";
        frag.appendChild(link);
        return frag;
      },
      null
    );
  }

  function parseLineHash(hash, maxLine) {
    if (!hash || maxLine < 1) {
      return null;
    }
    var match = /^#L(\d+)(?:-L(\d+))?$/.exec(hash);
    if (!match) {
      return null;
    }
    var start = Math.max(1, Math.min(parseInt(match[1], 10), maxLine));
    var end = match[2] ? Math.max(1, Math.min(parseInt(match[2], 10), maxLine)) : start;
    if (start > end) {
      var temp = start;
      start = end;
      end = temp;
    }
    return { start: start, end: end };
  }

  function setupCodeLineSelection(table, maxLine) {
    var activeStart = null;
    var selectedRows = [];

    function applySelection(range, shouldScroll) {
      for (var i = 0; i < selectedRows.length; i++) {
        selectedRows[i].classList.remove("is-selected", "is-selected-start", "is-selected-end");
      }
      selectedRows = [];
      if (!range) {
        return;
      }
      for (var line = range.start; line <= range.end; line++) {
        var row = document.getElementById("L" + line);
        if (row) {
          row.classList.add("is-selected");
          if (line === range.start) {
            row.classList.add("is-selected-start");
          }
          if (line === range.end) {
            row.classList.add("is-selected-end");
          }
          selectedRows.push(row);
        }
      }
      activeStart = range.start;
      if (shouldScroll) {
        var targetRow = document.getElementById("L" + range.start);
        if (targetRow && typeof targetRow.scrollIntoView === "function") {
          try {
            targetRow.scrollIntoView({ block: "center" });
          } catch (_error) {
            targetRow.scrollIntoView();
          }
        }
      }
    }

    applySelection(parseLineHash(window.location.hash, maxLine), true);

    window.addEventListener("hashchange", function () {
      applySelection(parseLineHash(window.location.hash, maxLine), true);
    });

    table.addEventListener("click", function (event) {
      var target = event.target;
      if (!target || target.tagName !== "A" || !target.parentNode || !target.parentNode.classList.contains("line-no")) {
        return;
      }
      if (!event.shiftKey || activeStart === null) {
        return;
      }
      var match = /^#L(\d+)$/.exec(target.getAttribute("href") || "");
      if (!match) {
        return;
      }
      event.preventDefault();
      var clickedLine = Math.max(1, Math.min(parseInt(match[1], 10), maxLine));
      var start = Math.min(activeStart, clickedLine);
      var end = Math.max(activeStart, clickedLine);
      var newHash = start === end ? "#L" + start : "#L" + start + "-L" + end;
      if (window.history && typeof window.history.replaceState === "function") {
        window.history.replaceState(null, "", newHash);
        applySelection({ start: start, end: end }, false);
      } else {
        window.location.hash = newHash;
      }
    });
  }

  function highlightHeaderValue(text) {
    var out = "";
    var plain = "";
    var i = 0;

    function flush() {
      if (plain !== "") {
        out += escapeHtml(plain);
        plain = "";
      }
    }

    while (i < text.length) {
      var ch = text.charAt(i);
      if (ch === "'") {
        flush();
        out += '<span class="hljs-comment">' + escapeHtml(text.slice(i)) + "</span>";
        break;
      }
      if (ch === '"') {
        flush();
        var end = i + 1;
        while (end < text.length) {
          if (text.charAt(end) === '"') {
            if (end + 1 < text.length && text.charAt(end + 1) === '"') {
              end += 2;
              continue;
            }
            end++;
            break;
          }
          end++;
        }
        out += '<span class="hljs-string">' + escapeHtml(text.slice(i, end)) + "</span>";
        i = end;
        var offsetMatch = /^:(?:&?H)?[0-9A-Fa-f]+&?/i.exec(text.slice(i));
        if (offsetMatch) {
          out += '<span class="hljs-symbol">' + escapeHtml(offsetMatch[0]) + "</span>";
          i += offsetMatch[0].length;
        }
        continue;
      }
      if (ch === "{") {
        var guidMatch = /^\{[0-9A-Fa-f-]{36}\}(?:#[^\s;]+)?/.exec(text.slice(i));
        if (guidMatch) {
          flush();
          out += '<span class="hljs-meta">' + escapeHtml(guidMatch[0]) + "</span>";
          i += guidMatch[0].length;
          continue;
        }
      }
      if (ch === "&" && i + 1 < text.length && (text.charAt(i + 1) === "H" || text.charAt(i + 1) === "h")) {
        var hexMatch = /^&H[0-9A-Fa-f]+&?/i.exec(text.slice(i));
        if (hexMatch) {
          flush();
          out += '<span class="hljs-number">' + escapeHtml(hexMatch[0]) + "</span>";
          i += hexMatch[0].length;
          continue;
        }
      }
      var prev = i === 0 ? "" : text.charAt(i - 1);
      if (
        (ch === "-" || (ch >= "0" && ch <= "9")) &&
        (prev === "" || /[\s=,;(]/.test(prev))
      ) {
        var numMatch = /^-?\d+(?:\.\d+)?/.exec(text.slice(i));
        if (numMatch) {
          var afterIdx = i + numMatch[0].length;
          var after = afterIdx < text.length ? text.charAt(afterIdx) : "";
          if (after === "" || /[\s,;)']/.test(after)) {
            flush();
            out += '<span class="hljs-number">' + escapeHtml(numMatch[0]) + "</span>";
            i = afterIdx;
            continue;
          }
        }
      }
      plain += ch;
      i++;
    }
    flush();
    return out;
  }

  function highlightFormHeaderLine(line) {
    var leading = line.match(/^\s*/)[0];
    var rest = line.slice(leading.length);
    if (rest === "") {
      return escapeHtml(line);
    }
    var leadHtml = escapeHtml(leading);
    if (rest.charAt(0) === "'") {
      return leadHtml + '<span class="hljs-comment">' + escapeHtml(rest) + "</span>";
    }
    var versionMatch = /^(VERSION)(\s+)(.*)$/i.exec(rest);
    if (versionMatch) {
      return (
        leadHtml +
        '<span class="hljs-keyword">' +
        escapeHtml(versionMatch[1]) +
        "</span>" +
        escapeHtml(versionMatch[2]) +
        highlightHeaderValue(versionMatch[3])
      );
    }
    var objectMatch = /^(Object)(\s*=\s*)(.*)$/i.exec(rest);
    if (objectMatch) {
      return (
        leadHtml +
        '<span class="hljs-keyword">' +
        escapeHtml(objectMatch[1]) +
        "</span>" +
        escapeHtml(objectMatch[2]) +
        highlightHeaderValue(objectMatch[3])
      );
    }
    var beginPropMatch = /^(BeginProperty)(\s+)([^\s]+)(.*)$/i.exec(rest);
    if (beginPropMatch) {
      return (
        leadHtml +
        '<span class="hljs-keyword">' +
        escapeHtml(beginPropMatch[1]) +
        "</span>" +
        escapeHtml(beginPropMatch[2]) +
        '<span class="hljs-title class_">' +
        escapeHtml(beginPropMatch[3]) +
        "</span>" +
        highlightHeaderValue(beginPropMatch[4])
      );
    }
    var beginMatch = /^(Begin)(\s+)([^\s=]+)(\s+)([^\s=]+)(.*)$/i.exec(rest);
    if (beginMatch) {
      return (
        leadHtml +
        '<span class="hljs-keyword">' +
        escapeHtml(beginMatch[1]) +
        "</span>" +
        escapeHtml(beginMatch[2]) +
        '<span class="hljs-type">' +
        escapeHtml(beginMatch[3]) +
        "</span>" +
        escapeHtml(beginMatch[4]) +
        '<span class="hljs-title class_">' +
        escapeHtml(beginMatch[5]) +
        "</span>" +
        highlightHeaderValue(beginMatch[6])
      );
    }
    var endMatch = /^(Begin|EndProperty|End)(\s*)('.*)?$/i.exec(rest);
    if (endMatch) {
      return (
        leadHtml +
        '<span class="hljs-keyword">' +
        escapeHtml(endMatch[1]) +
        "</span>" +
        escapeHtml(endMatch[2]) +
        (endMatch[3] ? '<span class="hljs-comment">' + escapeHtml(endMatch[3]) + "</span>" : "")
      );
    }
    var attrMatch = /^(Attribute)(\s+)([^\s=]+)(\s*=\s*)(.*)$/i.exec(rest);
    if (attrMatch) {
      return (
        leadHtml +
        '<span class="hljs-keyword">' +
        escapeHtml(attrMatch[1]) +
        "</span>" +
        escapeHtml(attrMatch[2]) +
        '<span class="hljs-attr">' +
        escapeHtml(attrMatch[3]) +
        "</span>" +
        escapeHtml(attrMatch[4]) +
        highlightHeaderValue(attrMatch[5])
      );
    }
    var propMatch = /^([^\s=]+)(\s*=\s*)(.*)$/.exec(rest);
    if (propMatch) {
      return (
        leadHtml +
        '<span class="hljs-attr">' +
        escapeHtml(propMatch[1]) +
        "</span>" +
        escapeHtml(propMatch[2]) +
        highlightHeaderValue(propMatch[3])
      );
    }
    return leadHtml + highlightHeaderValue(rest);
  }

  function renderSource() {
    var meta = { codeStartLine: 1, kind: "", outline: [] };
    if (metaEl && metaEl.value) {
      try {
        var parsed = JSON.parse(metaEl.value);
        if (parsed && typeof parsed === "object") {
          meta = {
            codeStartLine: parsed.codeStartLine || 1,
            kind: parsed.kind || "",
            outline: Array.isArray(parsed.outline) ? parsed.outline : []
          };
        }
      } catch (_error) {
        meta = { codeStartLine: 1, kind: "", outline: [] };
      }
    }

    var rawLines = source.split(/\r\n|\r|\n/);
    if (rawLines.length > 1 && rawLines[rawLines.length - 1] === "") {
      rawLines.pop();
    }

    var effectiveCodeStart = Math.max(1, Math.min(meta.codeStartLine, rawLines.length + 1));
    var htmlLines = new Array(rawLines.length);

    for (var h = 0; h < effectiveCodeStart - 1 && h < rawLines.length; h++) {
      htmlLines[h] = highlightFormHeaderLine(rawLines[h]);
    }

    if (effectiveCodeStart <= rawLines.length) {
      var codeText = rawLines.slice(effectiveCodeStart - 1).join("\n");
      var highlighted = highlightCode(codeText, "vbnet");
      var codeHtmlLines = splitHighlightedLines(highlighted.html);
      var inClassHeader =
        meta.kind === "CLASS" &&
        /^\s*(VERSION|BEGIN)\b/i.test(rawLines[effectiveCodeStart - 1]);

      for (var c = 0; c < rawLines.length - (effectiveCodeStart - 1); c++) {
        var rawIdx = effectiveCodeStart - 1 + c;
        var rawLine = rawLines[rawIdx];
        if (inClassHeader) {
          htmlLines[rawIdx] = highlightFormHeaderLine(rawLine);
          if (/^\s*END\s*$/i.test(rawLine)) {
            inClassHeader = false;
          }
        } else if (/^\s*Attribute\s+[^\s=]+\s*=/i.test(rawLine)) {
          htmlLines[rawIdx] = highlightFormHeaderLine(rawLine);
        } else {
          htmlLines[rawIdx] = c < codeHtmlLines.length ? codeHtmlLines[c] : escapeHtml(rawLine);
        }
      }
    }

    var table = document.createElement("table");
    table.className = "xaml-code source-code";
    var tbody = document.createElement("tbody");

    for (var i = 0; i < rawLines.length; i++) {
      var lineNumber = i + 1;
      var row = document.createElement("tr");
      row.id = "L" + lineNumber;
      if (effectiveCodeStart > 1 && lineNumber === effectiveCodeStart) {
        row.className = "source-code-start";
      }

      var noCell = document.createElement("td");
      noCell.className = "line-no";
      var anchor = document.createElement("a");
      anchor.href = "#L" + lineNumber;
      anchor.textContent = String(lineNumber);
      noCell.appendChild(anchor);

      var codeCell = document.createElement("td");
      codeCell.className = "line-code";
      var codeEl = document.createElement("code");
      codeEl.className = "hljs language-vbnet";
      codeEl.innerHTML = htmlLines[i] !== "" ? htmlLines[i] : " ";
      codeCell.appendChild(codeEl);

      row.appendChild(noCell);
      row.appendChild(codeCell);
      tbody.appendChild(row);
    }

    table.appendChild(tbody);
    var wrapper = document.createElement("div");
    wrapper.className = "xaml-viewer";
    wrapper.appendChild(table);
    contentEl.textContent = "";
    contentEl.appendChild(wrapper);

    if (tocEl) {
      tocEl.textContent = "";
      var controls = [];
      var procedures = [];
      for (var o = 0; o < meta.outline.length; o++) {
        var entry = meta.outline[o];
        if (entry.group === "controls") {
          controls.push(entry);
        } else if (entry.group === "procedures") {
          procedures.push(entry);
        }
      }

      var hasSections = effectiveCodeStart > 1 && effectiveCodeStart <= rawLines.length;
      if (hasSections || controls.length > 0 || procedures.length > 0) {
        if (hasSections) {
          var secTitle = document.createElement("p");
          secTitle.className = "doc-toc-title";
          secTitle.textContent = "セクション";
          tocEl.appendChild(secTitle);

          var secList = document.createElement("ul");
          secList.className = "toc-group";
          var sectionDefs = [
            { label: "UI 定義", line: 1 },
            { label: "コード部", line: effectiveCodeStart }
          ];
          for (var s = 0; s < sectionDefs.length; s++) {
            var sItem = document.createElement("li");
            var sLink = document.createElement("a");
            sLink.href = "#L" + sectionDefs[s].line;
            var sBadge = document.createElement("span");
            sBadge.className = "toc-line-badge";
            sBadge.textContent = "L" + sectionDefs[s].line;
            sLink.appendChild(sBadge);
            sLink.appendChild(document.createTextNode(sectionDefs[s].label));
            sItem.appendChild(sLink);
            secList.appendChild(sItem);
          }
          tocEl.appendChild(secList);
        }

        if (controls.length > 0) {
          appendSourceOutlineGroup(tocEl, "コントロール定義（" + controls.length + " 件）", controls, false);
        }
        if (procedures.length > 0) {
          appendSourceOutlineGroup(tocEl, "プロシージャ（" + procedures.length + " 件）", procedures, true);
        }
        showSidebar(true);
      } else {
        showSidebar(false);
      }
    }

    setupCodeLineSelection(table, rawLines.length);
  }

  function appendSourceOutlineGroup(container, heading, items, showDetailBadge) {
    var title = document.createElement("p");
    title.className = "doc-toc-title toc-section-title";
    title.textContent = heading;
    container.appendChild(title);

    var list = document.createElement("ul");
    list.className = "toc-group";
    for (var i = 0; i < items.length; i++) {
      var item = items[i];
      var li = document.createElement("li");
      var depth = Math.max(0, Math.min(item.depth || 0, 3));
      if (depth > 0) {
        li.className = "toc-depth-" + depth;
      }
      var link = document.createElement("a");
      var hasRange = item.endLine && item.endLine > item.line;
      link.href = hasRange ? "#L" + item.line + "-L" + item.endLine : "#L" + item.line;
      var rangeLabel = hasRange ? "L" + item.line + "–L" + item.endLine : "L" + item.line;
      link.title = (item.detail ? item.detail + " · " : "") + rangeLabel;

      var badge = document.createElement("span");
      badge.className = "toc-line-badge";
      badge.textContent = "L" + item.line;
      link.appendChild(badge);

      link.appendChild(document.createTextNode(item.label || ""));
      if (showDetailBadge && item.detail) {
        var detail = document.createElement("span");
        detail.className = "toc-item-detail";
        detail.textContent = item.detail;
        link.appendChild(detail);
      }
      li.appendChild(link);
      list.appendChild(li);
    }
    container.appendChild(list);
  }

  function splitHighlightedLines(html) {
    var lines = [""];
    var stack = [];
    var tokenRegex = /(<\/?span[^>]*>|\r\n|\r|\n|[^<\r\n]+|<)/g;
    var match;

    while ((match = tokenRegex.exec(html)) !== null) {
      var token = match[0];
      if (token === "\r\n" || token === "\r" || token === "\n") {
        for (var c = stack.length - 1; c >= 0; c--) {
          lines[lines.length - 1] += "</span>";
        }
        lines.push(stack.join(""));
      } else if (token.indexOf("<span") === 0) {
        stack.push(token);
        lines[lines.length - 1] += token;
      } else if (token.indexOf("</span") === 0) {
        if (stack.length > 0) {
          stack.pop();
        }
        lines[lines.length - 1] += token;
      } else {
        lines[lines.length - 1] += token;
      }
    }
    return lines;
  }

  function extractTodoSummary(lineText) {
    var start = lineText.indexOf("<!-- TODO:");
    if (start === -1) {
      return null;
    }
    var body = lineText.slice(start + "<!-- TODO:".length);
    var end = body.indexOf("-->");
    if (end !== -1) {
      body = body.slice(0, end);
    }
    return body.trim();
  }

  function renderXaml() {
    var rawLines = source.split(/\r\n|\r|\n/);
    if (rawLines.length > 1 && rawLines[rawLines.length - 1] === "") {
      rawLines.pop();
    }

    var highlighted = highlightCode(source, "xml");
    var htmlLines = splitHighlightedLines(highlighted.html);
    if (htmlLines.length > rawLines.length) {
      htmlLines = htmlLines.slice(0, rawLines.length);
    }

    var table = document.createElement("table");
    table.className = "xaml-code";
    var tbody = document.createElement("tbody");
    var todos = [];

    for (var i = 0; i < rawLines.length; i++) {
      var lineNumber = i + 1;
      var todoText = extractTodoSummary(rawLines[i]);

      var row = document.createElement("tr");
      row.id = "L" + lineNumber;
      if (todoText !== null) {
        row.className = "xaml-todo-line";
        todos.push({ line: lineNumber, text: todoText });
      }

      var noCell = document.createElement("td");
      noCell.className = "line-no";
      var anchor = document.createElement("a");
      anchor.href = "#L" + lineNumber;
      anchor.textContent = String(lineNumber);
      noCell.appendChild(anchor);

      var codeCell = document.createElement("td");
      codeCell.className = "line-code";
      var codeEl = document.createElement("code");
      codeEl.className = "hljs language-xml";
      codeEl.innerHTML = i < htmlLines.length && htmlLines[i] !== "" ? htmlLines[i] : " ";
      if (sourceHref && todoText !== null) {
        linkTodoSourceLine(codeEl, sourceHref);
      }
      codeCell.appendChild(codeEl);

      row.appendChild(noCell);
      row.appendChild(codeCell);
      tbody.appendChild(row);
    }

    table.appendChild(tbody);
    var wrapper = document.createElement("div");
    wrapper.className = "xaml-viewer";
    wrapper.appendChild(table);
    contentEl.textContent = "";
    contentEl.appendChild(wrapper);

    if (tocEl) {
      tocEl.textContent = "";
      if (todos.length > 0) {
        var title = document.createElement("p");
        title.className = "doc-toc-title";
        title.textContent = "TODO 項目（" + todos.length + " 件）";
        tocEl.appendChild(title);

        var list = document.createElement("ul");
        for (var t = 0; t < todos.length; t++) {
          var todo = todos[t];
          var item = document.createElement("li");
          var link = document.createElement("a");
          link.href = "#L" + todo.line;

          var badge = document.createElement("span");
          badge.className = "toc-todo-line";
          badge.textContent = "L" + todo.line;

          link.appendChild(badge);
          link.appendChild(document.createTextNode(todo.text || "TODO"));
          item.appendChild(link);
          list.appendChild(item);
        }
        tocEl.appendChild(list);
        showSidebar(true);
      } else {
        showSidebar(false);
      }
    }

    setupCodeLineSelection(table, rawLines.length);
  }

  if (copyDocBtn) {
    copyDocBtn.addEventListener("click", function () {
      copyText(source, copyDocBtn);
    });
  }

  if (viewerMode === "xaml") {
    renderXaml();
  } else if (viewerMode === "source") {
    renderSource();
  } else {
    renderMarkdown();
  }
})();
