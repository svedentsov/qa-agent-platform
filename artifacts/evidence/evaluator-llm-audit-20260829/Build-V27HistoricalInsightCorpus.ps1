[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$SourceRunId = '99300726-cba0-48ab-b25d-bee9a3bed8f3',
    [int[]]$RowNumbers = @(2, 12, 15, 19, 33, 41, 43, 60, 62, 63, 83),
    [string]$Username = 'pcqg-e2e-admin',
    [string]$PasswordFile = '',
    [string]$OutputCsv = '',
    [string]$EvidencePath = ''
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path
if ([string]::IsNullOrWhiteSpace($PasswordFile)) {
    $PasswordFile = Join-Path $repoRoot '.secrets\push-quality-e2e-admin-password'
}
if ([string]::IsNullOrWhiteSpace($OutputCsv)) {
    $OutputCsv = Join-Path $PSScriptRoot 'e2e-v27-insight\v27-historical-insight-regressions.csv'
}
if ([string]::IsNullOrWhiteSpace($EvidencePath)) {
    $EvidencePath = Join-Path $PSScriptRoot 'e2e-v27-insight\corpus-source.json'
}

$utf8 = New-Object Text.UTF8Encoding($false)
$cookieJar = [IO.Path]::GetTempFileName()
try {
    $null = & curl.exe --silent --show-error --output NUL `
        --cookie-jar $cookieJar ($BaseUrl.TrimEnd('/') + '/login')
    if ($LASTEXITCODE -ne 0) {
        throw 'Failed to establish an authenticated API session.'
    }
    $cookieLine = Get-Content -LiteralPath $cookieJar |
        Where-Object { $_ -match "`tXSRF-TOKEN`t" } |
        Select-Object -Last 1
    if ([string]::IsNullOrWhiteSpace([string]$cookieLine)) {
        throw 'The server did not issue an XSRF token.'
    }
    $csrf = [Uri]::UnescapeDataString(([string]$cookieLine).Split("`t")[-1])
    $password = [IO.File]::ReadAllText((Resolve-Path $PasswordFile))
    try {
        $loginBody = [ordered]@{
            username = $Username
            password = $password
        } | ConvertTo-Json -Compress
        $loginRaw = & curl.exe --silent --show-error `
            --cookie $cookieJar --cookie-jar $cookieJar `
            --header ('X-XSRF-TOKEN: ' + $csrf) `
            --header 'Content-Type: application/json' `
            --data-binary $loginBody `
            ($BaseUrl.TrimEnd('/') + '/api/v1/auth/login')
    } finally {
        $password = $null
    }
    if ($LASTEXITCODE -ne 0) {
        throw 'Authentication request failed.'
    }
    $login = $loginRaw | ConvertFrom-Json
    if ([string]$login.user.username -ne $Username) {
        throw 'Unexpected authenticated user.'
    }

    $firstPage = & curl.exe --silent --show-error --cookie $cookieJar `
        ($BaseUrl.TrimEnd('/') + "/api/v1/push-evaluations/$SourceRunId/rows?page=0&size=200")
    if ($LASTEXITCODE -ne 0) {
        throw 'Failed to load source rows.'
    }
    $page = $firstPage | ConvertFrom-Json -Depth 100
    $items = @($page.items)
    for ($pageNumber = 1; $pageNumber -lt [int]$page.totalPages; $pageNumber++) {
        $nextRaw = & curl.exe --silent --show-error --cookie $cookieJar `
            ($BaseUrl.TrimEnd('/') + "/api/v1/push-evaluations/$SourceRunId/rows?page=$pageNumber&size=200")
        if ($LASTEXITCODE -ne 0) {
            throw "Failed to load source page $pageNumber."
        }
        $items += @(($nextRaw | ConvertFrom-Json -Depth 100).items)
    }

    $rowsByNumber = @{}
    foreach ($item in $items) {
        $rowsByNumber[[int]$item.rowNumber] = $item
    }
    $selected = foreach ($rowNumber in $RowNumbers) {
        $item = $rowsByNumber[$rowNumber]
        if ($null -eq $item) {
            throw "Source row $rowNumber was not returned by the API."
        }
        if ([string]::IsNullOrWhiteSpace([string]$item.content.insightTitle) -or
            [string]::IsNullOrWhiteSpace([string]$item.content.insightDescription)) {
            throw "Source row $rowNumber does not contain both insight fields."
        }
        [pscustomobject][ordered]@{
            id = "v27-historical-insight-row-$rowNumber"
            insight_title = [string]$item.content.insightTitle
            insight_description = [string]$item.content.insightDescription
            push_title = [string]$item.content.title
            push_text = [string]$item.content.description
        }
    }

    $outputDirectory = Split-Path -Parent $OutputCsv
    New-Item -ItemType Directory -Force -Path $outputDirectory | Out-Null
    $csvText = ($selected | ConvertTo-Csv -NoTypeInformation -UseQuotes Always) -join "`r`n"
    [IO.File]::WriteAllText($OutputCsv, $csvText + "`r`n", $utf8)

    $evidence = [ordered]@{
        evidenceVersion = 'push-v27-historical-insight-corpus-v1'
        generatedAt = [DateTimeOffset]::UtcNow.ToString('o')
        sourceRunId = $SourceRunId
        sourceProfileVersion = 22
        rowNumbers = @($RowNumbers)
        rowCount = @($selected).Count
        outputCsv = (Resolve-Path $OutputCsv).Path
        sha256 = (Get-FileHash -Algorithm SHA256 -LiteralPath $OutputCsv).Hash.ToLowerInvariant()
        sourceRows = @($RowNumbers | ForEach-Object {
            $sourceItem = $rowsByNumber[$_]
            [ordered]@{
                rowNumber = [int]$_
                rowId = [string]$sourceItem.rowId
                title = [string]$sourceItem.content.title
                insightTitle = [string]$sourceItem.content.insightTitle
            }
        })
    }
    $evidenceDirectory = Split-Path -Parent $EvidencePath
    New-Item -ItemType Directory -Force -Path $evidenceDirectory | Out-Null
    [IO.File]::WriteAllText(
        $EvidencePath,
        ($evidence | ConvertTo-Json -Depth 20) + "`n",
        $utf8
    )
    $evidence | ConvertTo-Json -Depth 20
} finally {
    Remove-Item -LiteralPath $cookieJar -ErrorAction SilentlyContinue
}
