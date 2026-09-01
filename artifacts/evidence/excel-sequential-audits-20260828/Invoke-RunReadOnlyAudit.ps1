[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [ValidatePattern('^[0-9a-fA-F-]{36}$')]
    [string]$RunId,

    [Parameter(Mandatory)]
    [string]$OutputPath,

    [string]$TemplatePath = 'C:\Users\Igor\IdeaProjects\qa-agent-platform\artifacts\evidence\samokat-20260828\results-v21-final\read-only-audit.sql'
)

$ErrorActionPreference = 'Stop'
$utf8 = New-Object Text.UTF8Encoding($false)
$template = [IO.File]::ReadAllText((Resolve-Path -LiteralPath $TemplatePath), [Text.Encoding]::UTF8)
$sql = [regex]::Replace(
    $template,
    "\\set run_id '[0-9a-fA-F-]{36}'",
    "\set run_id '$RunId'",
    1
)
if ($sql -notmatch [regex]::Escape("\set run_id '$RunId'")) {
    throw 'Could not bind the requested run ID in the read-only SQL template.'
}
if ($sql -notmatch 'BEGIN TRANSACTION READ ONLY;' -or $sql -notmatch 'ROLLBACK;') {
    throw 'The SQL template is not fenced by a read-only transaction and rollback.'
}

$outputDirectory = Split-Path -Parent $OutputPath
if (-not [string]::IsNullOrWhiteSpace($outputDirectory)) {
    New-Item -ItemType Directory -Force -Path $outputDirectory | Out-Null
}

$temporarySql = [IO.Path]::GetTempFileName()
try {
    [IO.File]::WriteAllText($temporarySql, $sql, $utf8)
    $result = Get-Content -LiteralPath $temporarySql -Raw |
        docker exec -i rag-postgres psql -X -U user -d ragdb -v ON_ERROR_STOP=1 2>&1 |
        Out-String -Width 1000
    if ($LASTEXITCODE -ne 0) {
        throw "Read-only SQL audit failed:`n$result"
    }
    [IO.File]::WriteAllText($OutputPath, $result, $utf8)
    $result
} finally {
    Remove-Item -LiteralPath $temporarySql -ErrorAction SilentlyContinue
}
