<#macro page title assetsPath tabs=false preview=false mermaid=false diagram=false>
<!doctype html>
<html lang="ja">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${title}</title>
<link rel="stylesheet" href="${assetsPath}xp.css">
<link rel="stylesheet" href="${assetsPath}screen.css">
<#if tabs>
<script src="${assetsPath}tabs.js" defer></script>
</#if>
<#if preview>
<script src="${assetsPath}preview.js" defer></script>
</#if>
<#if mermaid>
<script src="${assetsPath}mermaid.min.js" defer></script>
</#if>
<#if diagram>
<script src="${assetsPath}diagram.js" defer></script>
</#if>
</head>
<body>
<#nested>
</body>
</html>
</#macro>
