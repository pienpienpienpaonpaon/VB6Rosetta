<!doctype html>
<html lang="ja">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${title}</title>
<link rel="stylesheet" href="../assets/screen.css">
<link rel="stylesheet" href="../assets/github.min.css">
<link rel="stylesheet" href="../assets/viewer.css">
<#if mode == "markdown">
<script src="../assets/markdown-it.min.js" defer></script>
<script src="../assets/highlight.min.js" defer></script>
<script src="../assets/hljs-vbnet.min.js" defer></script>
<#if hasMermaid>
<script src="../assets/mermaid.min.js" defer></script>
</#if>
<#else>
<script src="../assets/highlight.min.js" defer></script>
</#if>
<script src="../assets/viewer.js" defer></script>
<noscript><style>#doc-source[hidden]{display:block;width:100%;min-height:75vh;font-family:monospace;padding:1rem;box-sizing:border-box;}</style></noscript>
</head>
<body data-viewer="${mode}">
<#if breadcrumbs?has_content || navLinks?has_content>
<div class="breadcrumb-bar breadcrumb-bar-wide">
<div class="breadcrumb-inner">
<#if breadcrumbs?has_content>
<nav class="breadcrumb" aria-label="パンくずリスト">
<ol>
<#list breadcrumbs as crumb>
<li><#if crumb.href??><a href="${crumb.href}">${crumb.label}</a><#else><span aria-current="page">${crumb.label}</span></#if></li>
</#list>
</ol>
</nav>
<#else>
<span></span>
</#if>
<#if navLinks?has_content>
<nav class="doc-nav" aria-label="関連ページ">
<#list navLinks as link>
<a href="${link.href}">${link.label}</a>
</#list>
</nav>
</#if>
</div>
</div>
</#if>
<div class="doc-shell">
<header class="doc-header">
<div class="doc-header-top">
<span></span>
<div class="doc-actions">
<button type="button" id="copy-doc-btn" class="doc-btn">コピー</button>
<#if mode == "markdown">
<button type="button" id="toggle-raw-btn" class="doc-btn">原文表示</button>
</#if>
<a class="doc-btn" href="${rawHref}">元のファイルを開く</a>
</div>
</div>
<h1>${title}</h1>
<p class="source">${subtitle}</p>
</header>
<div id="doc-layout" class="doc-layout no-sidebar">
<aside class="doc-sidebar" aria-label="サイドバー">
<nav id="doc-toc" class="doc-toc"></nav>
</aside>
<main class="doc-card<#if mode == "xaml"> xaml-card</#if>">
<div id="doc-content"></div>
<textarea id="doc-source" hidden readonly>${source}</textarea>
</main>
</div>
</div>
</body>
</html>
