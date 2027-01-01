[CmdletBinding()]
param(
    [string]$CorpusRoot,
    [string]$Image = 'vb6rosetta:latest',
    [string]$OutputRoot,
    [string[]]$Id,
    [string]$Targets = 'html-xp,wpf-xaml,logic-md',
    [switch]$IncludeSource,
    [switch]$ExportSource,
    [switch]$ExportAssets,
    [switch]$FormsOnly
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
if (!$CorpusRoot) {
    $CorpusRoot = Join-Path $PSScriptRoot '../testdata/repos'
}
if (!$OutputRoot) {
    $OutputRoot = Join-Path $PSScriptRoot '../target/public-samples'
}

$allowedTargets = 'html-xp', 'wpf-xaml', 'logic-md'
$targetList = @($Targets.Split(',') | ForEach-Object { $_.Trim() } | Where-Object { $_ })
if ($targetList.Count -eq 0) {
    throw 'Targets must contain at least one value: html-xp, wpf-xaml, logic-md.'
}
foreach ($target in $targetList) {
    if ($target -notin $allowedTargets) {
        throw "Unknown target '$target'. Allowed values: $($allowedTargets -join ', ')."
    }
}
$normalizedTargets = ($targetList | Select-Object -Unique) -join ','
$hasHtml = 'html-xp' -in $targetList
$hasXaml = 'wpf-xaml' -in $targetList
$hasLogic = 'logic-md' -in $targetList

function Copy-ProjectInputs($Sample, $Checkout, $Destination) {
    $commit = & git -C $Checkout rev-parse HEAD
    if ($LASTEXITCODE -ne 0 -or $commit -cne $Sample.commit) {
        throw "$Checkout must be checked out at $($Sample.commit)."
    }
    if ($Sample.project) {
        $scope = (Split-Path -Parent $Sample.project).Replace('\', '/')
        $paths = @(if ($scope) { $scope } else { '.' })
    } else {
        $paths = @(foreach ($form in $Sample.forms) {
            $form.path
            $form.path -replace '\.frm$', '.frx'
            $form.path -replace '\.frm$', '.FRX'
        })
    }
    & git -C $Checkout diff --quiet HEAD -- @paths
    if ($LASTEXITCODE -ne 0) {
        throw "The tracked inputs in $Checkout must match $($Sample.commit)."
    }

    $entries = & git -C $Checkout -c core.quotePath=false ls-tree -r HEAD -- @paths
    if ($LASTEXITCODE -ne 0) {
        throw "Could not read the tracked files in $Checkout."
    }
    $allowed = '.vbp', '.frm', '.bas', '.cls', '.frx', '.ctl', '.ctx'
    foreach ($entry in $entries) {
        if ($entry -match '^100(644|755) blob [\da-f]+\t(.+)$') {
            $relativePath = $Matches[2]
            if ([IO.Path]::GetExtension($relativePath) -in $allowed) {
                $sourcePath = Join-Path $Checkout $relativePath
                if (!(Test-Path -LiteralPath $sourcePath) -and [IO.Path]::GetExtension($relativePath) -eq '.ctx') {
                    Write-Host "Skipping sparse-excluded resource: $relativePath"
                    continue
                }
                $source = Get-Item -LiteralPath $sourcePath
                if ($source.PSIsContainer -or ($source.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
                    throw "Expected a regular tracked file at $($source.FullName)."
                }
                $target = Join-Path $Destination $relativePath
                $null = New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target)
                Copy-Item -LiteralPath $source.FullName -Destination $target
            }
        }
    }
    if ($Sample.project -and !(Test-Path -LiteralPath (Join-Path $Destination $Sample.project) -PathType Leaf)) {
        throw "The staged project is missing $($Sample.project)."
    }
}

function Invoke-Vb6Rosetta($InputPath, $OutputPath, $TargetPath, $Encoding) {
    $arguments = @(
        'run', '--rm', '--pull', 'never', '--network', 'none',
        '--volume', "${InputPath}:/input:ro", '--volume', "${OutputPath}:/output",
        $Image, '--input', "/input/$TargetPath", '--output', '/output',
        '--encoding', $Encoding, '--targets', $normalizedTargets
    )
    if ($IncludeSource) {
        $arguments += '--include-source'
    }
    if ($ExportSource) {
        $arguments += '--export-source'
    }
    if ($ExportAssets) {
        $arguments += '--export-assets'
    }
    & docker @arguments | Out-Host
    return $LASTEXITCODE
}

function Assert-XmlFile($Path) {
    $settings = [System.Xml.XmlReaderSettings]::new()
    $settings.DtdProcessing = [System.Xml.DtdProcessing]::Prohibit
    $settings.XmlResolver = $null
    $reader = [System.Xml.XmlReader]::Create($Path, $settings)
    try {
        while ($reader.Read()) {}
    } finally {
        $reader.Dispose()
    }
}

function Assert-ArtifactsExist($OutputDir, $Report, $Manifest) {
    $paths = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    if ($null -ne $Report -and $null -ne $Report.files) {
        foreach ($file in $Report.files) {
            if ($null -ne $file.artifacts) {
                foreach ($prop in $file.artifacts.PSObject.Properties) {
                    if ($prop.Value) {
                        $null = $paths.Add([string]$prop.Value)
                    }
                }
            }
        }
    }
    if ($null -ne $Manifest) {
        if ($null -ne $Manifest.files) {
            foreach ($file in $Manifest.files) {
                if ($null -ne $file.artifacts) {
                    foreach ($prop in $file.artifacts.PSObject.Properties) {
                        if ($prop.Value) {
                            $null = $paths.Add([string]$prop.Value)
                        }
                    }
                }
            }
        }
        if ($null -ne $Manifest.migrationArtifacts) {
            foreach ($prop in $Manifest.migrationArtifacts.PSObject.Properties) {
                if ($prop.Value) {
                    $null = $paths.Add([string]$prop.Value)
                }
            }
        }
        if ($null -ne $Manifest.PSObject.Properties['crossReferences'] -and $Manifest.crossReferences) {
            $null = $paths.Add([string]$Manifest.crossReferences)
        }
    }
    foreach ($relative in $paths) {
        $fullPath = Join-Path $OutputDir $relative
        if (!(Test-Path -LiteralPath $fullPath -PathType Leaf)) {
            throw "Expected artifact is missing: $fullPath"
        }
    }
    if ($hasXaml -and $null -ne $Report -and $null -ne $Report.files) {
        foreach ($file in $Report.files) {
            if ($null -ne $file.artifacts -and $null -ne $file.artifacts.PSObject.Properties['xaml'] -and $file.artifacts.xaml) {
                $xamlPath = Join-Path $OutputDir ([string]$file.artifacts.xaml)
                Assert-XmlFile $xamlPath
            }
        }
    }
}

function Assert-FormArtifacts($OutputDir, $Form, $FileEntry, $CheckHtml, $CheckXaml, $CheckLogic) {
    $name = [IO.Path]::GetFileName($Form.path)
    $stem = [IO.Path]::GetFileNameWithoutExtension($name)
    $irRel = if ($null -ne $FileEntry -and $null -ne $FileEntry.artifacts -and $null -ne $FileEntry.artifacts.PSObject.Properties['ir'] -and $FileEntry.artifacts.ir) {
        [string]$FileEntry.artifacts.ir
    } else {
        "ir/$stem.ir.json"
    }
    $ir = Get-Content -LiteralPath (Join-Path $OutputDir $irRel) -Raw -Encoding UTF8 | ConvertFrom-Json
    if ([IO.Path]::GetFileName([string]$ir.meta.sourceFile) -cne $name -or $ir.form.caption -cne $Form.caption) {
        throw "The IR source filename or caption differed for $($Form.path)."
    }
    if ($CheckHtml) {
        $htmlRel = if ($null -ne $FileEntry -and $null -ne $FileEntry.artifacts -and $null -ne $FileEntry.artifacts.PSObject.Properties['html'] -and $FileEntry.artifacts.html) {
            [string]$FileEntry.artifacts.html
        } else {
            "html/$stem.html"
        }
        $htmlPath = Join-Path $OutputDir $htmlRel
        if (!(Test-Path -LiteralPath $htmlPath -PathType Leaf)) {
            throw "The HTML output is missing for $($Form.path): $htmlPath"
        }
        $html = Get-Content -LiteralPath $htmlPath -Raw -Encoding UTF8
        if ($null -ne $Form.PSObject.Properties['previewContains'] -and !$html.Contains($Form.previewContains)) {
            throw "The HTML preview is missing its expected text for $($Form.path)."
        }
        foreach ($asset in 'xp.css', 'screen.css', 'tabs.js', 'preview.js') {
            if (!$html.Contains("../assets/$asset") -or !(Test-Path -LiteralPath (Join-Path $OutputDir "assets/$asset") -PathType Leaf)) {
                throw "The local HTML resource $asset is missing for $($Form.path)."
            }
        }
    }
    if ($CheckLogic) {
        $logicRel = if ($null -ne $FileEntry -and $null -ne $FileEntry.artifacts -and $null -ne $FileEntry.artifacts.PSObject.Properties['logic'] -and $FileEntry.artifacts.logic) {
            [string]$FileEntry.artifacts.logic
        } else {
            "logic/${stem}_logic.md"
        }
        if (!(Test-Path -LiteralPath (Join-Path $OutputDir $logicRel) -PathType Leaf)) {
            throw "The logic Markdown output is missing for $($Form.path): $logicRel"
        }
        if ($CheckHtml) {
            $logicHtmlRel = if ($null -ne $FileEntry -and $null -ne $FileEntry.artifacts -and $null -ne $FileEntry.artifacts.PSObject.Properties['logicHtml'] -and $FileEntry.artifacts.logicHtml) {
                [string]$FileEntry.artifacts.logicHtml
            } else {
                "logic/${stem}_logic.html"
            }
            if (!(Test-Path -LiteralPath (Join-Path $OutputDir $logicHtmlRel) -PathType Leaf)) {
                throw "The logic HTML output is missing for $($Form.path): $logicHtmlRel"
            }
        }
    }
    if ($CheckXaml) {
        $xamlRel = if ($null -ne $FileEntry -and $null -ne $FileEntry.artifacts -and $null -ne $FileEntry.artifacts.PSObject.Properties['xaml'] -and $FileEntry.artifacts.xaml) {
            [string]$FileEntry.artifacts.xaml
        } else {
            "xaml/$stem.xaml"
        }
        $xamlPath = Join-Path $OutputDir $xamlRel
        if (!(Test-Path -LiteralPath $xamlPath -PathType Leaf)) {
            throw "The XAML output is missing for $($Form.path): $xamlRel"
        }
        Assert-XmlFile $xamlPath
        if ($CheckHtml) {
            $xamlHtmlRel = if ($null -ne $FileEntry -and $null -ne $FileEntry.artifacts -and $null -ne $FileEntry.artifacts.PSObject.Properties['xamlHtml'] -and $FileEntry.artifacts.xamlHtml) {
                [string]$FileEntry.artifacts.xamlHtml
            } else {
                "xaml/$stem.xaml.html"
            }
            if (!(Test-Path -LiteralPath (Join-Path $OutputDir $xamlHtmlRel) -PathType Leaf)) {
                throw "The XAML HTML output is missing for $($Form.path): $xamlHtmlRel"
            }
        }
    }
}

function Assert-ProjectOutput($OutputDir, $Sample, $CheckHtml, $CheckXaml, $CheckLogic) {
    $reportPath = Join-Path $OutputDir 'report.json'
    if (!(Test-Path -LiteralPath $reportPath -PathType Leaf)) {
        throw "report.json is missing for $($Sample.id)."
    }
    $report = Get-Content -LiteralPath $reportPath -Raw -Encoding UTF8 | ConvertFrom-Json
    if ([int]$report.summary.failedFiles -ne 0) {
        throw "Project $($Sample.id) reported $($report.summary.failedFiles) failed files."
    }
    if ([int]$report.summary.forms -lt 1) {
        throw "Project $($Sample.id) generated no forms."
    }
    foreach ($required in 'manifest.json', 'LLM_INDEX.md', 'cross_references.json', 'cross_references.md') {
        if (!(Test-Path -LiteralPath (Join-Path $OutputDir $required) -PathType Leaf)) {
            throw "$required is missing for $($Sample.id)."
        }
    }
    $manifest = Get-Content -LiteralPath (Join-Path $OutputDir 'manifest.json') -Raw -Encoding UTF8 | ConvertFrom-Json
    Assert-ArtifactsExist $OutputDir $report $manifest

    if ($CheckHtml) {
        $indexPath = Join-Path $OutputDir 'index.html'
        if (!(Test-Path -LiteralPath $indexPath -PathType Leaf)) {
            throw "index.html is missing for $($Sample.id)."
        }
        $indexHtml = Get-Content -LiteralPath $indexPath -Raw -Encoding UTF8
        foreach ($asset in 'xp.css', 'screen.css') {
            if (!$indexHtml.Contains("assets/$asset") -or !(Test-Path -LiteralPath (Join-Path $OutputDir "assets/$asset") -PathType Leaf)) {
                throw "The project HTML resource $asset is missing for $($Sample.id)."
            }
        }
        if ($indexHtml.Contains('assets/diagram.js')) {
            foreach ($asset in 'diagram.js', 'mermaid.min.js') {
                if (!(Test-Path -LiteralPath (Join-Path $OutputDir "assets/$asset") -PathType Leaf)) {
                    throw "The project diagram resource $asset is missing for $($Sample.id)."
                }
            }
        }
    }
    if ($CheckHtml -or $CheckLogic) {
        if (!(Test-Path -LiteralPath (Join-Path $OutputDir 'transitions.md') -PathType Leaf)) {
            throw "transitions.md is missing for $($Sample.id)."
        }
    }
    if ($CheckXaml) {
        if (!(Test-Path -LiteralPath (Join-Path $OutputDir 'xaml/xaml_migration_report.md') -PathType Leaf)) {
            throw "xaml/xaml_migration_report.md is missing for $($Sample.id)."
        }
        if ($CheckHtml -and !(Test-Path -LiteralPath (Join-Path $OutputDir 'xaml/xaml_migration_report.html') -PathType Leaf)) {
            throw "xaml/xaml_migration_report.html is missing for $($Sample.id)."
        }
    }

    foreach ($form in $Sample.forms) {
        $name = [IO.Path]::GetFileName($form.path)
        $matches = @($report.files | Where-Object { [IO.Path]::GetFileName([string]$_.sourceFile) -ceq $name })
        if ($matches.Count -ne 1) {
            throw "Expected exactly one report entry for $($Sample.id)/$($form.path), found $($matches.Count)."
        }
        Assert-FormArtifacts $OutputDir $form $matches[0] $CheckHtml $CheckXaml $CheckLogic
    }
}

$previousOutputEncoding = [Console]::OutputEncoding
try {
    [Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
    $manifest = Join-Path $PSScriptRoot 'public-samples.json'
    $samples = Get-Content -LiteralPath $manifest -Raw -Encoding UTF8 | ConvertFrom-Json
    foreach ($requestedId in $Id) {
        if ($requestedId -notin $samples.id) {
            throw "Unknown sample ID '$requestedId'. See $manifest."
        }
    }
    if ($Id) {
        $samples = @($samples | Where-Object { $_.id -in $Id })
    }
    $runName = [Guid]::NewGuid().ToString('N')
    $runRoot = (New-Item -ItemType Directory -Force -Path (Join-Path $OutputRoot $runName)).FullName
    Write-Host "Run directory: $runRoot"

    $passedProjects = 0
    $passedForms = 0
    foreach ($sample in $samples) {
        $original = Join-Path $runRoot "inputs/$($sample.id)"
        $sampleOutput = Join-Path $runRoot "outputs/$($sample.id)"
        $checkout = (Resolve-Path -LiteralPath (Join-Path $CorpusRoot $sample.id)).Path
        Copy-ProjectInputs $sample $checkout $original

        $encoding = $sample.encoding
        if (!$FormsOnly -and $sample.project) {
            $output = (New-Item -ItemType Directory -Path (Join-Path $sampleOutput 'project')).FullName
            Write-Host "$($sample.id)/$($sample.project) ($encoding) [project]"
            $exitCode = Invoke-Vb6Rosetta $original $output $sample.project $encoding
            if ($exitCode -ne 0) {
                throw "Project conversion exited with $exitCode for $($sample.id)/$($sample.project)."
            }
            Assert-ProjectOutput $output $sample $hasHtml $hasXaml $hasLogic
            $passedProjects++
            $passedForms += @($sample.forms).Count
            continue
        }

        $normalized = Join-Path $runRoot "utf8/$($sample.id)"
        $formNumber = 0
        foreach ($form in $sample.forms) {
            $formNumber++
            $name = [IO.Path]::GetFileName($form.path)
            $stem = [IO.Path]::GetFileNameWithoutExtension($name)
            $source = Join-Path $original $form.path
            if (!(Test-Path -LiteralPath $source -PathType Leaf) -or [IO.Path]::GetExtension($name) -ne '.frm') {
                throw "The staged form is missing $($form.path)."
            }
            $output = (New-Item -ItemType Directory -Path (Join-Path $sampleOutput "$formNumber-$stem")).FullName
            Write-Host "$($sample.id)/$($form.path) ($encoding)"

            $exitCode = Invoke-Vb6Rosetta $original $output $form.path $encoding
            if ($exitCode -eq 2 -and $encoding -notin 'cp932', 'utf-8') {
                if (Get-ChildItem -LiteralPath $output) {
                    throw "The rejected invocation created artifacts for $($form.path)."
                }
                if (!(Test-Path -LiteralPath $normalized -PathType Container)) {
                    $null = New-Item -ItemType Directory -Force -Path (Split-Path -Parent $normalized)
                    Copy-Item -LiteralPath $original -Destination $normalized -Recurse
                }
                $decoder = [Text.Encoding]::GetEncoding($encoding, [Text.EncoderFallback]::ExceptionFallback,
                    [Text.DecoderFallback]::ExceptionFallback)
                $decoded = $decoder.GetString([IO.File]::ReadAllBytes($source))
                [IO.File]::WriteAllText((Join-Path $normalized $form.path), $decoded, [Text.UTF8Encoding]::new($false))
                Write-Host "Exit $exitCode. Retrying with a UTF-8 copy of the form."
                $exitCode = Invoke-Vb6Rosetta $normalized $output $form.path 'utf-8'
            }
            if ($exitCode -ne 0) {
                throw "Form conversion exited with $exitCode."
            }
            $report = Get-Content -LiteralPath (Join-Path $output 'report.json') -Raw -Encoding UTF8 | ConvertFrom-Json
            $manifestPath = Join-Path $output 'manifest.json'
            $outputManifest = if (Test-Path -LiteralPath $manifestPath -PathType Leaf) {
                Get-Content -LiteralPath $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
            } else {
                $null
            }
            Assert-ArtifactsExist $output $report $outputManifest
            $fileEntry = @($report.files | Where-Object { [IO.Path]::GetFileName([string]$_.sourceFile) -ceq $name }) | Select-Object -First 1
            Assert-FormArtifacts $output $form $fileEntry $hasHtml $hasXaml $hasLogic
            $passedForms++
        }
    }
    if ($passedProjects -gt 0) {
        Write-Host "$passedProjects public sample projects and $passedForms representative forms passed."
    } else {
        Write-Host "$passedForms public sample forms passed."
    }
} finally {
    [Console]::OutputEncoding = $previousOutputEncoding
}
