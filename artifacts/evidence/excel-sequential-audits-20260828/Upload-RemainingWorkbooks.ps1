[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$ProjectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a',
    [string]$Username = 'pcqg-e2e-admin',
    [string]$PasswordFile = 'C:\Users\Igor\IdeaProjects\qa-agent-platform\.secrets\push-quality-e2e-admin-password',
    [string]$ManifestPath = 'C:\Users\Igor\IdeaProjects\qa-agent-platform\artifacts\evidence\excel-sequential-audits-20260828\remaining-workbooks.manifest.json',
    [string]$EvidencePath = 'C:\Users\Igor\IdeaProjects\qa-agent-platform\artifacts\evidence\excel-sequential-audits-20260828\remaining-workbooks.uploads.json'
)

$ErrorActionPreference = 'Stop'
$utf8 = New-Object Text.UTF8Encoding($false)
$httpRoot = 'C:\Users\Igor\IdeaProjects\qa-agent-platform\.codex-tmp\remaining-workbooks-20260828-http'
$cookieJar = Join-Path $httpRoot 'cookies.txt'
New-Item -ItemType Directory -Force -Path $httpRoot | Out-Null
Remove-Item -LiteralPath $cookieJar -ErrorAction SilentlyContinue

function Read-CsrfToken {
    $line = Get-Content -LiteralPath $cookieJar |
        Where-Object { $_ -match "`tXSRF-TOKEN`t" } |
        Select-Object -Last 1
    if ([string]::IsNullOrWhiteSpace([string]$line)) {
        throw 'The server did not issue an XSRF token.'
    }
    return [Uri]::UnescapeDataString(([string]$line).Split("`t")[-1])
}

function Invoke-Json {
    param([string]$Method, [string]$Path, $Payload = $null)
    $response = [IO.Path]::GetTempFileName()
    $request = [IO.Path]::GetTempFileName()
    try {
        $arguments = @(
            '--silent', '--show-error', '--output', $response,
            '--write-out', '%{http_code}', '--cookie', $cookieJar,
            '--cookie-jar', $cookieJar, '--request', $Method,
            '--header', 'Accept: application/json'
        )
        if ($Method -notin @('GET', 'HEAD')) {
            $arguments += @('--header', ('X-XSRF-TOKEN: ' + (Read-CsrfToken)))
        }
        if ($null -ne $Payload) {
            [IO.File]::WriteAllText(
                $request,
                ($Payload | ConvertTo-Json -Depth 30 -Compress),
                $utf8
            )
            $arguments += @(
                '--header', 'Content-Type: application/json',
                '--data-binary', ('@' + $request.Replace('\', '/'))
            )
        }
        $status = & curl.exe @arguments ($BaseUrl.TrimEnd('/') + $Path)
        $raw = [IO.File]::ReadAllText($response, [Text.Encoding]::UTF8)
        if ($LASTEXITCODE -ne 0 -or [int]$status -notin @(200, 201)) {
            throw "Unexpected HTTP $status for $Method $Path`: $raw"
        }
        return $raw | ConvertFrom-Json
    } finally {
        Remove-Item -LiteralPath $response, $request -ErrorAction SilentlyContinue
    }
}

function Save-Evidence($Document) {
    [IO.File]::WriteAllText(
        $EvidencePath,
        ($Document | ConvertTo-Json -Depth 40),
        $utf8
    )
}

$manifest = Get-Content -Raw -LiteralPath $ManifestPath | ConvertFrom-Json
$preparedEntries = @($manifest.entries | Where-Object { $_.status -eq 'PREPARED' })
if ($preparedEntries.Count -ne [int]$manifest.preparedSheetCount) {
    throw "Manifest count mismatch: entries=$($preparedEntries.Count), expected=$($manifest.preparedSheetCount)."
}
if ($preparedEntries.Count -ne 15) {
    throw "Expected 15 prepared sheets; got $($preparedEntries.Count)."
}
if (Test-Path -LiteralPath $EvidencePath) {
    throw "Upload evidence already exists at $EvidencePath; refusing to create duplicate drafts."
}

$null = & curl.exe --silent --show-error --output NUL `
    --cookie-jar $cookieJar ($BaseUrl.TrimEnd('/') + '/login')
$password = [IO.File]::ReadAllText((Resolve-Path $PasswordFile))
try {
    $login = Invoke-Json POST '/api/v1/auth/login' ([ordered]@{
        username = $Username
        password = $password
    })
} finally {
    $password = $null
}
if ([string]$login.user.username -ne $Username) {
    throw 'Unexpected authenticated user.'
}

$defaultProfile = Invoke-Json GET (
    "/api/v1/projects/$ProjectId/push-evaluation-profiles/evaluator-default"
)
$publication = $defaultProfile.publication.publication
if ($null -eq $publication -or @($publication.bindings).Count -lt 1) {
    throw 'The project has no usable default evaluator profile publication.'
}

$evidence = [ordered]@{
    evidenceVersion = 'remaining-workbooks-upload-v1'
    createdAt = [DateTimeOffset]::UtcNow.ToString('O')
    projectId = $ProjectId
    manifestPath = $ManifestPath
    defaultProfile = [ordered]@{
        profileId = [string]$publication.profileId
        profileVersion = [int]$publication.profileVersion
        bindingCount = @($publication.bindings).Count
    }
    uploads = @()
}
Save-Evidence $evidence

foreach ($entry in $preparedEntries) {
    $csvPath = (Resolve-Path -LiteralPath ([string]$entry.csvPath)).Path
    $responseFile = [IO.Path]::GetTempFileName()
    try {
        $status = & curl.exe --silent --show-error --output $responseFile `
            --write-out '%{http_code}' --cookie $cookieJar --cookie-jar $cookieJar `
            --header ('X-XSRF-TOKEN: ' + (Read-CsrfToken)) `
            --form ('file=@' + $csvPath.Replace('\', '/') +
                ';filename=' + [string]$entry.auditName +
                ';type=text/csv;charset=utf-8') `
            ($BaseUrl.TrimEnd('/') + "/api/v1/projects/$ProjectId/push-evaluations")
        $raw = [IO.File]::ReadAllText($responseFile, [Text.Encoding]::UTF8)
        if ($LASTEXITCODE -ne 0 -or [int]$status -ne 201) {
            throw "CSV upload for $($entry.auditName) returned HTTP $status`: $raw"
        }
        $upload = $raw | ConvertFrom-Json
    } finally {
        Remove-Item -LiteralPath $responseFile -ErrorAction SilentlyContinue
    }

    if ([string]$upload.status -ne 'UPLOADED') {
        throw "Audit $($entry.auditName) upload status is $($upload.status), expected UPLOADED."
    }
    if ([int]$upload.totalRows -ne [int]$entry.acceptedRows) {
        throw "Audit $($entry.auditName) row count mismatch: API=$($upload.totalRows), expected=$($entry.acceptedRows)."
    }
    if ([string]$upload.sourceSha256 -ne [string]$entry.csvSha256) {
        throw "Audit $($entry.auditName) SHA-256 mismatch."
    }

    $receipt = [ordered]@{
        ordinal = @($evidence.uploads).Count + 1
        sourceOrder = [int]$entry.sourceOrder
        sourcePath = [string]$entry.sourcePath
        sourceSha256 = [string]$entry.sourceSha256
        sheetIndex = [int]$entry.sheetIndex
        sheetName = [string]$entry.sheetName
        effectiveDate = [string]$entry.effectiveDate
        auditName = [string]$entry.auditName
        expectedRows = [int]$entry.acceptedRows
        sourceCsvSha256 = [string]$entry.csvSha256
        uploadedAt = [DateTimeOffset]::UtcNow.ToString('O')
        runId = [string]$upload.runId
        status = [string]$upload.status
        apiTotalRows = [int]$upload.totalRows
        preflightStatus = [string]$upload.preflight.status
        upload = $upload
    }
    $evidence.uploads = @($evidence.uploads) + @($receipt)
    Save-Evidence $evidence
    [pscustomobject]@{
        ordinal = $receipt.ordinal
        date = $receipt.effectiveDate
        sheet = $receipt.sheetName
        audit = $receipt.auditName
        rows = $receipt.apiTotalRows
        runId = $receipt.runId
        status = $receipt.status
    } | ConvertTo-Json -Compress
}

if (@($evidence.uploads).Count -ne $preparedEntries.Count) {
    throw 'Not all prepared sheets were uploaded.'
}
$evidence.completedAt = [DateTimeOffset]::UtcNow.ToString('O')
Save-Evidence $evidence
