[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$PostgresContainer = 'rag-postgres',
    [string]$Username = 'pcqg-e2e-admin',
    [string]$PasswordFile = ''
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
if ([string]::IsNullOrWhiteSpace($PasswordFile)) {
    $PasswordFile = Join-Path $repoRoot '.secrets\push-quality-e2e-admin-password'
}

$utf8 = New-Object System.Text.UTF8Encoding($false)
$httpRoot = Join-Path $repoRoot '.codex-tmp\push-evaluator-lineage-diagnostic'
$cookieJar = Join-Path $httpRoot 'cookies.txt'
$loginBody = Join-Path $httpRoot 'login.json'
$loginHeaders = Join-Path $httpRoot 'login.headers'
$loginResponse = Join-Path $httpRoot 'login.response.json'
$versionResponse = Join-Path $httpRoot 'version.response.json'
New-Item -ItemType Directory -Force -Path $httpRoot | Out-Null
foreach ($path in @(
    $cookieJar,
    $loginBody,
    $loginHeaders,
    $loginResponse,
    $versionResponse
)) {
    Remove-Item -LiteralPath $path -ErrorAction SilentlyContinue
}

function Read-CsrfToken {
    $line = Get-Content -LiteralPath $cookieJar |
        Where-Object { $_ -match "`tXSRF-TOKEN`t" } |
        Select-Object -Last 1
    if ([string]::IsNullOrWhiteSpace([string]$line)) {
        throw 'The server did not issue an XSRF token.'
    }
    return [Uri]::UnescapeDataString(([string]$line).Split("`t")[-1])
}

function Invoke-AuthenticatedGet([string]$Path) {
    $statusText = & curl.exe --silent --show-error `
        --output $versionResponse `
        --write-out '%{http_code}' `
        --cookie $cookieJar `
        --cookie-jar $cookieJar `
        --header 'Accept: application/json' `
        ($BaseUrl.TrimEnd('/') + $Path)
    if ($LASTEXITCODE -ne 0) {
        throw "curl failed for GET $Path"
    }
    return [pscustomobject]@{
        Status = [int]$statusText
        Body = [IO.File]::ReadAllText(
            $versionResponse,
            [Text.Encoding]::UTF8
        )
    }
}

try {
    if (-not (Test-Path -LiteralPath $PasswordFile)) {
        throw "Password file does not exist: $PasswordFile"
    }

    $null = & curl.exe --silent --show-error --output NUL `
        --cookie-jar $cookieJar ($BaseUrl.TrimEnd('/') + '/login')
    $password = [IO.File]::ReadAllText((Resolve-Path $PasswordFile))
    try {
        [IO.File]::WriteAllText(
            $loginBody,
            (@{ username = $Username; password = $password } |
                ConvertTo-Json -Compress),
            $utf8
        )
    } finally {
        $password = $null
    }
    [IO.File]::WriteAllLines(
        $loginHeaders,
        @(
            'Accept: application/json',
            'Content-Type: application/json',
            ('X-XSRF-TOKEN: ' + (Read-CsrfToken))
        ),
        $utf8
    )
    $loginStatus = & curl.exe --silent --show-error `
        --output $loginResponse `
        --write-out '%{http_code}' `
        --cookie $cookieJar `
        --cookie-jar $cookieJar `
        --header ('@' + $loginHeaders.Replace('\', '/')) `
        --data-binary ('@' + $loginBody.Replace('\', '/')) `
        ($BaseUrl.TrimEnd('/') + '/api/v1/auth/login')
    if ($LASTEXITCODE -ne 0 -or [int]$loginStatus -ne 200) {
        throw "Login failed with HTTP $loginStatus"
    }

    $sql = @"
SELECT d.evaluator_code || E'\t' || d.production_version_id
FROM push_evaluator_template_definitions d
JOIN push_evaluator_template_versions v
  ON v.id = d.production_version_id
WHERE d.lifecycle_state = 'ACTIVE'
  AND d.current_version_id = d.production_version_id
ORDER BY d.evaluator_code;
"@
    $rows = @(& docker exec $PostgresContainer psql -U user -d ragdb `
        -t -A -P pager=off -v ON_ERROR_STOP=1 -c $sql)
    if ($LASTEXITCODE -ne 0) {
        throw 'Current production evaluator map is unavailable.'
    }

    $results = foreach ($row in $rows) {
        if ([string]::IsNullOrWhiteSpace([string]$row)) { continue }
        $parts = ([string]$row).Split("`t", 2)
        $code = $parts[0]
        $versionId = $parts[1]
        $response = Invoke-AuthenticatedGet (
            '/api/v1/push-evaluators/' +
            [Uri]::EscapeDataString($code) +
            '/versions/' + $versionId
        )
        [pscustomobject]@{
            evaluatorCode = $code
            evaluatorVersionId = $versionId
            status = $response.Status
            error = if ($response.Status -eq 200) {
                $null
            } else {
                try {
                    ($response.Body | ConvertFrom-Json).code
                } catch {
                    $response.Body
                }
            }
        }
    }

    [pscustomobject]@{
        inspected = @($results).Count
        succeeded = @($results | Where-Object status -eq 200).Count
        failed = @($results | Where-Object status -ne 200)
    } | ConvertTo-Json -Depth 10
} finally {
    foreach ($path in @(
        $cookieJar,
        $loginBody,
        $loginHeaders,
        $loginResponse,
        $versionResponse
    )) {
        Remove-Item -LiteralPath $path -ErrorAction SilentlyContinue
    }
}
