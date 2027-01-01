[CmdletBinding()]
param(
    [string[]]$Id,
    [string]$CorpusRoot = 'testdata/repos'
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

function Invoke-Git {
    $arguments = $args
    $input | & git @arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Git exited with code $LASTEXITCODE ($($arguments -join ' '))."
    }
}

function Assert-SampleCheckout($Sample, $Checkout) {
    $gitEntry = Get-Item -LiteralPath (Join-Path $Checkout '.git') -Force -ErrorAction Ignore
    if (!$gitEntry -or ($gitEntry.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw "Expected a Git checkout at $Checkout."
    }
    $head = Invoke-Git --no-lazy-fetch --no-optional-locks -C $Checkout rev-parse --verify HEAD
    if ($head -cne $Sample.commit) {
        throw "$Checkout is at $head. Expected $($Sample.commit)."
    }
    $status = Invoke-Git --no-lazy-fetch --no-optional-locks -C $Checkout -c core.fsmonitor=false `
        status --porcelain=v1 --untracked-files=all --ignore-submodules=none
    if ($status) {
        throw "$Checkout has local changes. Use a clean checkout at $($Sample.commit)."
    }

    $requiredInputs = @($Sample.forms.path)
    if ($Sample.project) {
        $requiredInputs += $Sample.project
    }
    foreach ($relativePath in $requiredInputs) {
        $file = Get-Item -LiteralPath (Join-Path $Checkout $relativePath) -Force -ErrorAction Ignore
        if (!$file -or $file.PSIsContainer -or ($file.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            throw "$Checkout is missing the regular input file $relativePath."
        }
    }
}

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
foreach ($sample in $samples) {
    if ($sample.id -cnotmatch '^[A-Za-z0-9][A-Za-z0-9_-]*$' -or $sample.commit -cnotmatch '^[0-9a-f]{40}$') {
        throw "Invalid sample ID or commit in $manifest."
    }
}

$repoRoot = Split-Path -Parent $PSScriptRoot
$testdataRoot = Join-Path $repoRoot 'testdata'
$separator = [IO.Path]::DirectorySeparatorChar
$corpusPath = [IO.Path]::GetFullPath([IO.Path]::Combine($repoRoot, $CorpusRoot)).TrimEnd('\', '/')
if (!$corpusPath.StartsWith("$testdataRoot$separator", [StringComparison]::OrdinalIgnoreCase)) {
    throw 'CorpusRoot must be a directory beneath testdata/.'
}
$relativeRoot = $corpusPath.Substring($repoRoot.Length + 1)
& git -C $repoRoot check-ignore --quiet -- "$relativeRoot/"
if ($LASTEXITCODE -ne 0) {
    throw "The repository must ignore $relativeRoot before downloading public samples."
}

$directory = $repoRoot
foreach ($segment in ($relativeRoot -split '[\\/]')) {
    $directory = Join-Path $directory $segment
    $entry = Get-Item -LiteralPath $directory -Force -ErrorAction Ignore
    if (!$entry) {
        $null = [IO.Directory]::CreateDirectory($directory)
    } elseif (!$entry.PSIsContainer -or ($entry.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw "Expected a regular directory at $directory."
    }
}

# Non-cone patterns select source files and license metadata in any directory.
$names = 'LICENSE', 'LICENCE', 'COPYING', 'COPYRIGHT', 'NOTICE', 'UNLICENSE',
    'THIRD_PARTY_LICENSE', 'THIRD-PARTY-LICENSE', 'THIRD_PARTY_NOTICE', 'THIRD-PARTY-NOTICE', 'THIRDPARTYNOTICE'
$patterns = @('*.[Vv][Bb][Pp]', '*.[Ff][Rr][Mm]', '*.[Bb][Aa][Ss]', '*.[Cc][Ll][Ss]', '*.[Ff][Rr][Xx]', '*.[Cc][Tt][Ll]', '*.[Cc][Tt][Xx]')
foreach ($name in $names) {
    $pattern = foreach ($character in $name.ToCharArray()) {
        if ([char]::IsLetter($character)) {
            "[$character$([char]::ToLowerInvariant($character))]"
        } else {
            $character
        }
    }
    $patterns += ($pattern -join '') + '*'
}

foreach ($sample in $samples) {
    $checkout = Join-Path $corpusPath $sample.id
    $existing = Get-Item -LiteralPath $checkout -Force -ErrorAction Ignore
    if ($existing) {
        if (!$existing.PSIsContainer -or ($existing.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            throw "Expected a regular directory at $checkout."
        }
        Assert-SampleCheckout $sample $checkout
        Write-Host "Reused $($sample.id) at $($sample.commit)."
        continue
    }

    $stage = Join-Path $corpusPath ".$($sample.id)-$([Guid]::NewGuid().ToString('N'))"
    $null = [IO.Directory]::CreateDirectory($stage)
    try {
        Write-Host "Fetching $($sample.id) at $($sample.commit)."
        Invoke-Git -C $stage init --quiet --template= --object-format=sha1
        Invoke-Git -C $stage config core.autocrlf false
        Invoke-Git -C $stage remote add origin $sample.url
        $info = Join-Path $stage '.git/info'
        $null = [IO.Directory]::CreateDirectory($info)
        # Local attributes take precedence over checkout conversion rules from the source tree.
        [IO.File]::WriteAllText((Join-Path $info 'attributes'), "* -text -crlf -ident -filter !eol !working-tree-encoding`n")
        $patterns | Invoke-Git -C $stage sparse-checkout set --no-cone --stdin
        Invoke-Git -C $stage fetch --quiet --no-tags --no-recurse-submodules --refmap= --depth=1 --filter=blob:none `
            origin $sample.commit
        Invoke-Git -C $stage -c core.hooksPath=.git/hooks checkout --quiet --detach --no-recurse-submodules $sample.commit
        Assert-SampleCheckout $sample $stage
        [IO.Directory]::Move($stage, $checkout)
        Write-Host "Ready $($sample.id) at $($sample.commit)."
    } catch {
        throw "Could not prepare $($sample.id). The temporary checkout is at $stage. $($_.Exception.Message)"
    }
}
