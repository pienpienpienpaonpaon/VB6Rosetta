<#import "layout.ftlh" as layout>
<#macro link item><#if item.href??><a href="${item.href}">${item.label}</a><#else>${item.label}</#if></#macro>
<@layout.page title=name assetsPath="assets/" mermaid=hasDiagram diagram=hasDiagram>
<div class="breadcrumb-bar">
<div class="breadcrumb-inner">
<nav class="breadcrumb" aria-label="パンくずリスト">
<ol>
<#list breadcrumbs as crumb>
<li><#if crumb.href??><a href="${crumb.href}">${crumb.label}</a><#else><span aria-current="page">${crumb.label}</span></#if></li>
</#list>
</ol>
</nav>
<nav class="doc-nav" aria-label="ページ内リンク">
<#list sectionLinks as link>
<a href="${link.href}">${link.label}</a>
</#list>
</nav>
</div>
</div>
<main>
<h1>${name}</h1>
<p class="source">${input} · ${mode} · ${encoding}<#if startup??> · 起動: ${startup}</#if></p>
<p>生成 ${summary.forms} 画面 · AST 成功 ${summary.astSuccesses} ファイル · フォールバック ${summary.regexFallbackFiles} ファイル · エラー ${summary.failedFiles} 件</p>
<p><a href="report.json">解析レポート</a><#if hasTransitionsMd> · <a href="transitions.md">画面遷移 Markdown</a></#if><#if hasXamlMigrationHtml> · <a href="xaml/xaml_migration_report.html">WPF XAML 移植課題</a></#if> · <a href="manifest.json">LLM マニフェスト</a> · <a href="LLM_INDEX.md">LLM 移植ガイド</a></p>
<h2 id="files">画面とモジュール</h2>
<div class="table-wrap"><table>
<thead><tr><th>名称</th><th>元ファイル</th><th>状態</th><th>生成物</th></tr></thead>
<tbody>
<#list files as file>
<tr><td>${file.name}</td><td>${file.sourceFile}</td><td>${file.status}</td><td><#list file.artifacts as artifact><@link item=artifact/><#sep> / </#sep></#list></td></tr>
</#list>
</tbody></table></div>
<#if mdiRelationships?has_content>
<h2>MDI の親子関係</h2><ul>
<#list mdiRelationships as relation>
<li>${relation.parent} → ${relation.children?join("、")}</li>
</#list>
</ul>
</#if>
<h2 id="diagram">画面遷移・関係図</h2>
<#if hasDiagram>
<section class="relation-diagram" aria-label="画面遷移・関係図">
<div class="diagram-toolbar">
<div class="diagram-filters">
<#if diagramControls.hasCloseOrSelf>
<label class="diagram-check"><input type="checkbox" id="filter-close-self"<#if diagramControls.defaultCloseSelf> checked</#if>> Hide / Unload・自己遷移を表示</label>
</#if>
<#if diagramControls.hasMdi>
<label class="diagram-check"><input type="checkbox" id="filter-group-mdi"<#if diagramControls.defaultMdi> checked</#if>> MDI 枠でグループ化</label>
</#if>
<#if diagramControls.hasModules>
<label class="diagram-check"><input type="checkbox" id="filter-modules"<#if diagramControls.defaultModules> checked</#if>> モジュール起点を含める</label>
</#if>
</div>
<div class="diagram-actions">
<div class="diagram-zoom" role="group" aria-label="図の拡大縮小">
<button type="button" id="diagram-zoom-out" class="diagram-btn" aria-label="縮小">−</button>
<span id="diagram-zoom-label" class="diagram-zoom-label">100%</span>
<button type="button" id="diagram-zoom-in" class="diagram-btn" aria-label="拡大">＋</button>
<button type="button" id="diagram-zoom-reset" class="diagram-btn">リセット</button>
</div>
<button type="button" id="diagram-copy-btn" class="diagram-btn">Mermaid コピー</button>
<button type="button" id="diagram-toggle-raw-btn" class="diagram-btn">Mermaid 原文</button>
<button type="button" id="diagram-download-svg-btn" class="diagram-btn">SVG 保存</button>
</div>
</div>
<p class="diagram-hint">青: 起動起点 / 白枠: フォーム / 太枠青: MDI 親 / 灰二重枠: モジュール / 破線橙: 未解決先（実線ノードで設計書へ移動、破線橙ノードをクリックすると未解決の理由を表示します）</p>
<div id="diagram-stage" class="diagram-stage"><pre class="diagram-fallback"><code>${defaultMermaid}</code></pre></div>
<div id="diagram-popover" class="diagram-popover" role="dialog" aria-modal="false" aria-labelledby="diagram-popover-title" hidden></div>
<pre id="diagram-raw" class="diagram-raw" hidden>${defaultMermaid}</pre>
<p id="diagram-note" class="diagram-note" hidden></p>
<textarea id="diagram-data" hidden readonly>${diagramJson}</textarea>
</section>
<#else>
<p>図示できる画面遷移・MDI 関係はありません。</p>
</#if>
<h2 id="transitions">画面遷移</h2>
<#if transitions?has_content>
<ul>
<#list transitions as transition>
<li><@link item=transition.source/> → <@link item=transition.target/><#if !transition.resolved>（未解決）</#if> · ${transition.action} · <#if transition.lineHref??><a class="source-line-link" href="${transition.lineHref}">L${transition.line}</a><#else>L${transition.line}</#if></li>
</#list>
</ul>
<#else>
<p>抽出された遷移はありません。</p>
</#if>
</main>
</@layout.page>
