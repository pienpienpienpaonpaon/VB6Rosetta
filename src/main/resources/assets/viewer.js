(function () {
  "use strict";

  var sourceEl = document.getElementById("doc-source");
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

    if (window.location.hash && /^#L\d+$/.test(window.location.hash)) {
      var targetRow = document.getElementById(window.location.hash.slice(1));
      if (targetRow && typeof targetRow.scrollIntoView === "function") {
        targetRow.scrollIntoView();
      }
    }
  }

  if (copyDocBtn) {
    copyDocBtn.addEventListener("click", function () {
      copyText(source, copyDocBtn);
    });
  }

  if (viewerMode === "xaml") {
    renderXaml();
  } else {
    renderMarkdown();
  }
})();
