<#import "layout.ftlh" as layout>
<#macro link item><#if item.href??><a href="${item.href}">${item.label}</a><#else>${item.label}</#if></#macro>
<@layout.page title=name assetsPath="assets/">
<main>
<h1>${name}</h1>
<p class="source">${input} · ${mode} · ${encoding}</p>
<p>生成 ${summary.forms} 画面 · AST 成功 ${summary.astSuccesses} ファイル · フォールバック ${summary.regexFallbackFiles} ファイル · エラー ${summary.failedFiles} 件</p>
<p><a href="report.json">解析レポート</a></p>
<h2>画面とモジュール</h2>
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
<h2>画面遷移</h2>
<#if transitions?has_content>
<ul>
<#list transitions as transition>
<li><@link item=transition.source/> → <@link item=transition.target/><#if !transition.resolved>（未解決）</#if> · ${transition.action} · L${transition.line}</li>
</#list>
</ul>
<#else>
<p>抽出された遷移はありません。</p>
</#if>
</main>
</@layout.page>
