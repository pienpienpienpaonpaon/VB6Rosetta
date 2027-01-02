<#import "layout.ftlh" as layout>
<#import "screen-preview.ftlh" as preview>
<@layout.page title=caption + " — 画面設計書" assetsPath="../assets/" tabs=true preview=true>
<#if breadcrumbs?has_content || navLinks?has_content>
<div class="breadcrumb-bar">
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
<main>
<h1>${caption}</h1>
<p class="source">${sourceFile}</p>
<section aria-label="画面レイアウト" class="preview-shell" id="screen-preview">
<div class="preview-toolbar">
<div class="preview-meta">
<span class="preview-size" title="フォームのクライアント領域サイズ">${previewWidthPx} × ${previewHeightPx} px</span>
<span id="preview-scale-note" class="preview-scale-note" hidden></span>
</div>
<div class="preview-actions">
<div class="preview-modes" role="group" aria-label="表示モード">
<button type="button" id="preview-fit-width" class="diagram-btn" aria-pressed="true">幅に合わせる</button>
<button type="button" id="preview-fit-screen" class="diagram-btn" aria-pressed="false">全体に合わせる</button>
<button type="button" id="preview-actual-size" class="diagram-btn" aria-pressed="false">100%</button>
</div>
<div class="diagram-zoom" role="group" aria-label="画面プレビューの拡大縮小">
<button type="button" id="preview-zoom-out" class="diagram-btn" aria-label="縮小">−</button>
<span id="preview-zoom-label" class="diagram-zoom-label">100%</span>
<button type="button" id="preview-zoom-in" class="diagram-btn" aria-label="拡大">＋</button>
</div>
</div>
</div>
<div class="preview" id="preview-viewport">
<div class="preview-stage" id="preview-stage">
<div class="window vb-window" style="width:${width}px">
<div class="title-bar"><div class="title-bar-text">${caption}</div></div>
<#if hasMenus>
<nav class="vb-menu" aria-label="メニュー">
<@preview.menuList menus=menus/>
</nav>
</#if>
<#if resource??>
<div class="placeholder"><@preview.resourceNote resource=resource label="フォームの FRX リソース"/></div>
</#if>
<div class="window-body vb-canvas" style="${canvasStyle}">
<@preview.controls items=controls/>
</div></div></div></div></section>
<section class="print-tabs"><h2>タブ詳細</h2>
<#list printedTabs as tab>
<section class="printed-tab"><h3>${tab.name} / ${tab.caption}</h3><div class="vb-canvas" style="${tab.style}">
<@preview.controls items=tab.controls/>
</div></section>
</#list>
</section>
<h2>画面項目一覧</h2>
<div class="table-wrap"><table><thead><tr><th>名前</th><th>種類</th><th>所属</th><th>位置・サイズ</th><th>TabIndex</th><th>元の行</th><th>データバインド</th></tr></thead><tbody>
<#list items as item>
<tr><th scope="row">${item.name}</th><td>${item.type}</td><td>${item.parent}</td><td>${item.bounds}</td><td>${item.tabIndex}</td><td><#if sourceViewerHref??><a class="source-line-link" href="${sourceViewerHref}#L${item.line}<#if item.endLine?? && item.endLine gt item.line>-L${item.endLine}</#if>" title="元ソース L${item.line}<#if item.endLine?? && item.endLine gt item.line>–L${item.endLine}</#if> を開く">L${item.line}</a><#else>L${item.line}</#if></td><td><#if item.binding??><@dataBinding binding=item.binding/></#if></td></tr>
</#list>
</tbody></table></div>
<h2>解析警告</h2>
<#if warnings?has_content>
<ul>
<#list warnings as warning>
<li><#if sourceViewerHref?? && warning.line gt 0><a class="source-line-link" href="${sourceViewerHref}#L${warning.line}">L${warning.line}</a><#else>L${warning.line}</#if> ${warning.target} — ${warning.message}</li>
</#list>
</ul>
<#else>
<p>警告なし</p>
</#if>
</main>
</@layout.page>

<#macro dataBinding binding>
${binding.source}<#if binding.field??> / ${binding.field}</#if><#if binding.resolved><#if binding.line?? && sourceViewerHref??> (<a class="source-line-link" href="${sourceViewerHref}#L${binding.line}">L${binding.line}</a>)<#else> (L${binding.line!"null"})</#if><#else>（未解決）</#if><#t>
</#macro>
