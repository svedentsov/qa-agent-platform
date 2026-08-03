[CmdletBinding()]
param(
    [string]$OutputPath = '',
    [int]$Rows = 100000,
    [int]$Seed = 7919
)

$ErrorActionPreference = 'Stop'

if ($Rows -ne 100000) {
    throw 'UI-E2E-LARGE v1 is frozen at exactly 100000 data rows.'
}
if ($Seed -ne 7919) {
    throw 'UI-E2E-LARGE v1 uses the frozen seed 7919.'
}

$fixtureRoot = $PSScriptRoot
$repoRoot = (Resolve-Path (Join-Path $fixtureRoot '..\..\..\..\..\..\..\..')).Path
if ([string]::IsNullOrWhiteSpace($OutputPath)) {
    $outputDirectory = Join-Path $repoRoot '.codex-tmp\push-quality-e2e'
    New-Item -ItemType Directory -Force -Path $outputDirectory | Out-Null
    $OutputPath = Join-Path $outputDirectory 'UI-E2E-LARGE.csv'
}

$absoluteOutput = [System.IO.Path]::GetFullPath($OutputPath)
$parent = Split-Path -Parent $absoluteOutput
New-Item -ItemType Directory -Force -Path $parent | Out-Null

$encoding = New-Object System.Text.UTF8Encoding($false)
$writer = New-Object System.IO.StreamWriter($absoluteOutput, $false, $encoding, 65536)
try {
    $writer.NewLine = "`n"
    $writer.WriteLine('user_id,title,description')
    for ($index = 1; $index -le $Rows; $index++) {
        $group = ($index * $Seed) % 997
        $writer.WriteLine(
            ('large-{0:D6},Safe title {0:D6},Safe description {0:D6} group {1:D3}' -f $index, $group)
        )
    }
} finally {
    $writer.Dispose()
}

$file = Get-Item -LiteralPath $absoluteOutput
if ($file.Length -gt 10MB) {
    throw "Generated fixture exceeds the 10 MiB contract: $($file.Length) bytes."
}

$sha256 = (Get-FileHash -LiteralPath $absoluteOutput -Algorithm SHA256).Hash.ToLowerInvariant()
Write-Output "path=$absoluteOutput rows=$Rows bytes=$($file.Length) sha256=$sha256 seed=$Seed"
