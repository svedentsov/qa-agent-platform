[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$ProjectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a',
    [string]$Username = 'pcqg-e2e-admin',
    [string]$PasswordFile = '',
    [string]$CsvPath = '',
    [string]$EvidencePath = '',
    [string]$ProfileEvidencePath = '',
    [int]$ExpectedRows = 4,
    [int]$ExpectedBindings = 68
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
if ([string]::IsNullOrWhiteSpace($PasswordFile)) {
    $PasswordFile = Join-Path $repoRoot '.secrets\push-quality-e2e-admin-password'
}
if ([string]::IsNullOrWhiteSpace($CsvPath)) {
    $CsvPath = Join-Path $repoRoot '.codex-tmp\pcqg-e13\e13-reviewed-browser-e2e.csv'
}
if ([string]::IsNullOrWhiteSpace($EvidencePath)) {
    $EvidencePath = Join-Path $repoRoot '.codex-tmp\pcqg-e13\browser-e2e-upload.json'
}
$utf8 = New-Object Text.UTF8Encoding($false)
$httpRoot = Join-Path $repoRoot '.codex-tmp\pcqg-e13\upload-http'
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
$publication = if ([string]::IsNullOrWhiteSpace($ProfileEvidencePath)) {
    $default = Invoke-Json GET (
        "/api/v1/projects/$ProjectId/push-evaluation-profiles/evaluator-default"
    )
    $default.publication.publication
} else {
    $profileEvidence = Get-Content -Raw -LiteralPath $ProfileEvidencePath |
        ConvertFrom-Json
    [pscustomobject]@{
        profileId = [string]$profileEvidence.profileId
        profileVersion = [int]$profileEvidence.profileVersion
        bindings = @(1..([int]$profileEvidence.bindingCount))
    }
}
if (@($publication.bindings).Count -ne $ExpectedBindings) {
    throw "The selected E13 profile must have $ExpectedBindings exact bindings."
}
$responseFile = [IO.Path]::GetTempFileName()
try {
    $status = & curl.exe --silent --show-error --output $responseFile `
        --write-out '%{http_code}' --cookie $cookieJar --cookie-jar $cookieJar `
        --header ('X-XSRF-TOKEN: ' + (Read-CsrfToken)) `
        --form ('file=@' + (Resolve-Path $CsvPath).Path.Replace('\', '/') +
            ';type=text/csv;charset=utf-8') `
        ($BaseUrl.TrimEnd('/') + "/api/v1/projects/$ProjectId/push-evaluations")
    $raw = [IO.File]::ReadAllText($responseFile, [Text.Encoding]::UTF8)
    if ($LASTEXITCODE -ne 0 -or [int]$status -ne 201) {
        throw "CSV upload returned HTTP $status`: $raw"
    }
    $upload = $raw | ConvertFrom-Json
} finally {
    Remove-Item -LiteralPath $responseFile -ErrorAction SilentlyContinue
}
if ([string]$upload.status -ne 'UPLOADED' -or
    [int]$upload.totalRows -ne $ExpectedRows) {
    throw 'The E13 upload receipt is invalid.'
}
$evidence = [ordered]@{
    evidenceVersion = 'pcqg-e13-browser-upload-v1'
    uploadedAt = [DateTimeOffset]::UtcNow.ToString('O')
    projectId = $ProjectId
    runId = [string]$upload.runId
    sourceSha256 = [string]$upload.sourceSha256
    rows = [int]$upload.totalRows
    profileId = [string]$publication.profileId
    profileVersion = [int]$publication.profileVersion
    bindings = @($publication.bindings).Count
    upload = $upload
}
[IO.File]::WriteAllText(
    $EvidencePath,
    ($evidence | ConvertTo-Json -Depth 30),
    $utf8
)
$evidence | ConvertTo-Json -Depth 4
