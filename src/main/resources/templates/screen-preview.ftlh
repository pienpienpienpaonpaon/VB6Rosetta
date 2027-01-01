<#macro controls items>
<#list items as item>
<div class="vb-control<#if !item.visible> vb-invisible</#if>" data-control="${item.name}" style="${item.style}">
<@widget item=item/><#if item.resource??><@resourceNote resource=item.resource label="FRX リソース"/></#if><@controls items=item.children/></div>
</#list>
</#macro>

<#macro widget item>
<#switch item.type>
<#case "vb.label">
<span<@accessKey caption=item.caption/>><@captionText caption=item.caption/></span><#t>
<#break>
<#case "vb.commandbutton">
<button type="button"<@disabled enabled=item.enabled/><@accessKey caption=item.caption/>><@captionText caption=item.caption/></button><#t>
<#break>
<#case "vb.textbox">
<@textBox item=item/>
<#break>
<#case "vb.checkbox">
<#case "vb.optionbutton">
<@choice item=item/>
<#break>
<#case "vb.combobox">
<select aria-label="${item.name}"<@disabled enabled=item.enabled/>><option>${item.text}</option></select><#t>
<#break>
<#case "vb.frame">
<#if item.caption??><span class="frame-title"><@captionText caption=item.caption/></span></#if><div class="frame-border"></div><#t>
<#break>
<#case "tabdlg.sstab">
<@tabs label=item.tabLabel pages=item.tabPages/>
<#break>
<#case "msflexgridlib.msflexgrid">
<@grid model=item.grid/>
<#break>
<#case "mscomctl2.dtpicker">
<input type="date" aria-label="${item.name}" value="${item.date}" readonly<@disabled enabled=item.enabled/>><#t>
<#break>
<#case "mscomctllib.statusbar">
<div class="status-bar vb-status-bar"><#list item.panels as text><span class="status-bar-field">${text}</span></#list></div><#t>
<#break>
<#case "mscomctllib.toolbar">
<@toolbar item=item/>
<#break>
<#case "msadodclib.adodc">
<@ado item=item/>
<#break>
<#default>
<div class="placeholder">${item.originalType}</div><#t>
</#switch>
</#macro>

<#macro menuList menus>
<ul>
<#list menus as menu>
<li><#if menu.separator><hr><#elseif menu.children?has_content>
<details><summary<@accessKey caption=menu.caption/>><@captionText caption=menu.caption/></summary>
<@menuList menus=menu.children/>
</details><#t>
<#else>
<button type="button"<@accessKey caption=menu.caption/><@disabled enabled=menu.enabled/>><#if menu.checked>✓ </#if><@captionText caption=menu.caption/></button><#t>
</#if></li>
</#list>
</ul>
</#macro>

<#macro resourceNote resource label>
<span class="resource-note" title="${resource.details}">${label}<#if resource.missing>（欠落あり）</#if></span><#t>
</#macro>

<#macro accessKey caption><#if caption.accessKey??> accesskey="${caption.accessKey}"</#if></#macro>
<#macro captionText caption>${caption.text}<#if caption.accessKey??><u>${caption.accessKey}</u>${caption.after}</#if></#macro>
<#macro disabled enabled><#if !enabled> disabled</#if></#macro>

<#macro textBox item>
<#if item.multiline>
<textarea aria-label="${item.name}" readonly<@disabled enabled=item.enabled/>>${item.text}</textarea><#t>
<#else>
<input type="${item.inputType}" aria-label="${item.name}" value="${item.text}" readonly<@disabled enabled=item.enabled/>><#t>
</#if>
</#macro>

<#macro choice item>
<input type="<#if item.radioGroup??>radio<#else>checkbox</#if>" id="${item.id}"<#if item.radioGroup??> name="${item.radioGroup}"</#if><#if item.checked> checked</#if><@accessKey caption=item.caption/><@disabled enabled=item.enabled/>><label for="${item.id}"><@captionText caption=item.caption/></label><#t>
</#macro>

<#macro tabs label pages>
<div class="tab-strip" role="tablist" aria-label="${label}">
<#list pages as page>
<button type="button" role="tab" id="${page.tabId}" aria-controls="${page.panelId}" aria-selected="${page.active?c}" tabindex="${page.tabIndex}"<@disabled enabled=page.enabled/><@accessKey caption=page.caption/>><@captionText caption=page.caption/></button>
</#list>
</div>
<#list pages as page>
<div class="tab-panel" role="tabpanel" id="${page.panelId}" aria-labelledby="${page.tabId}"<#if !page.active> hidden</#if>>
<@controls items=page.controls/>
</div>
</#list>
</#macro>

<#macro grid model>
<div class="grid-preview"><table><caption>${model.rows} 行 × ${model.cols} 列</caption><tbody><#t>
<#list 0..<model.visibleRows as row>
<tr><#list 0..<model.visibleCols as column><#if row < model.fixedRows><th scope="col">&nbsp;</th><#elseif column < model.fixedCols><th scope="row">&nbsp;</th><#else><td>&nbsp;</td></#if></#list></tr><#t>
</#list>
</tbody></table></div><#t>
</#macro>

<#macro toolbar item>
<div class="vb-toolbar" role="toolbar" aria-label="${item.name}"><#t>
<#list item.buttons as button>
<#if button.separator>
<span class="vb-toolbar-separator" role="separator"></span><#t>
<#else>
<button type="button"<@accessKey caption=button.caption/><@disabled enabled=button.enabled/>><@captionText caption=button.caption/></button><#t>
</#if>
</#list>
</div><#t>
</#macro>

<#macro ado item>
<div class="vb-ado" aria-label="${item.name}"><#t>
<button type="button" disabled aria-label="先頭">|◀</button><#t>
<button type="button" disabled aria-label="前">◀</button><span>${item.text}</span><#t>
<button type="button" disabled aria-label="次">▶</button><#t>
<button type="button" disabled aria-label="末尾">▶|</button></div><#t>
</#macro>
