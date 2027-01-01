[CmdletBinding()]
param(
    [string]$CorpusRoot,
    [string]$Image = 'vb6rosetta:latest',
    [string]$OutputRoot
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
if (!$CorpusRoot) {
    $CorpusRoot = Join-Path $PSScriptRoot '../testdata/repos'
}
if (!$OutputRoot) {
    $OutputRoot = Join-Path $PSScriptRoot '../target/public-samples'
}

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
    $allowed = '.vbp', '.frm', '.bas', '.cls', '.frx'
    foreach ($entry in $entries) {
        if ($entry -match '^100(644|755) blob [\da-f]+\t(.+)$') {
            $relativePath = $Matches[2]
            if ([IO.Path]::GetExtension($relativePath) -in $allowed) {
                $source = Get-Item -LiteralPath (Join-Path $Checkout $relativePath)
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

function Invoke-Vb6Rosetta($InputPath, $OutputPath, $FormPath, $Encoding) {
    $arguments = @(
        'run', '--rm', '--pull', 'never', '--network', 'none',
        '--volume', "${InputPath}:/input:ro", '--volume', "${OutputPath}:/output",
        $Image, '--input', "/input/$FormPath", '--output', '/output',
        '--encoding', $Encoding, '--targets', 'html-xp'
    )
    & docker @arguments | Out-Host
    return $LASTEXITCODE
}

$manifest = Join-Path $PSScriptRoot 'public-samples.json'
$samples = Get-Content -LiteralPath $manifest -Raw -Encoding UTF8 | ConvertFrom-Json
$runName = [Guid]::NewGuid().ToString('N')
$runRoot = (New-Item -ItemType Directory -Force -Path (Join-Path $OutputRoot $runName)).FullName
Write-Host "Run directory: $runRoot"

$passed = 0
foreach ($sample in $samples) {
    $original = Join-Path $runRoot "inputs/$($sample.id)"
    $sampleOutput = Join-Path $runRoot "outputs/$($sample.id)"
    $checkout = (Resolve-Path -LiteralPath (Join-Path $CorpusRoot $sample.id)).Path
    Copy-ProjectInputs $sample $checkout $original

    $normalized = Join-Path $runRoot "utf8/$($sample.id)"
    $encoding = $sample.encoding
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
        $ir = Get-Content -LiteralPath (Join-Path $output "ir/$stem.ir.json") -Raw -Encoding UTF8 | ConvertFrom-Json
        if ($ir.meta.sourceFile -cne $name -or $ir.form.caption -cne $form.caption) {
            throw "The IR source filename or caption differed for $($form.path)."
        }
        $html = Get-Content -LiteralPath (Join-Path $output "html/$stem.html") -Raw -Encoding UTF8
        if ($null -ne $form.PSObject.Properties['previewContains'] -and !$html.Contains($form.previewContains)) {
            throw "The HTML preview is missing its expected text."
        }
        foreach ($asset in 'xp.css', 'screen.css', 'tabs.js') {
            if (!$html.Contains("../assets/$asset") -or !(Test-Path -LiteralPath (Join-Path $output "assets/$asset"))) {
                throw "The local HTML resource $asset is missing."
            }
        }
        $passed++
    }
}
Write-Host "$passed public sample forms passed."
