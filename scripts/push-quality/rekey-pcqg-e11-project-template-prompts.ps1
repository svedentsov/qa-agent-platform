[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [Parameter(Mandatory)][string]$ProjectId,
    [string]$CookieJar = '.codex-tmp\push-quality-e2e\admin.cookies',
    [string]$Username = 'pcqg-e2e-admin',
    [string]$PasswordSecretPath = '.secrets\push-quality-e2e-admin-password',
    [string]$EvidencePath,
    [string[]]$EvaluatorCodes = @(),
    [switch]$Execute
)

$ErrorActionPreference = 'Stop'
$utf8 = New-Object System.Text.UTF8Encoding($false)
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$baseUri = [Uri]$BaseUrl
if (-not $baseUri.IsLoopback) {
    throw 'Prompt rekey is restricted to the local loopback RC.'
}
$parsedProjectId = [Guid]::Empty
if (-not [Guid]::TryParse($ProjectId, [ref]$parsedProjectId)) {
    throw 'ProjectId must be a UUID.'
}
$ProjectId = $parsedProjectId.ToString()
$cookiePath = (Resolve-Path (Join-Path $repoRoot $CookieJar)).Path
$passwordPath = (Resolve-Path (
    Join-Path $repoRoot $PasswordSecretPath
)).Path
if ([string]::IsNullOrWhiteSpace($EvidencePath)) {
    $suffix = if ($Execute) { 'execution' } else { 'dry-run' }
    $EvidencePath = ".codex-tmp\pcqg-e11\prompt-rekey-$ProjectId-$suffix.json"
}
$evidenceFile = Join-Path $repoRoot $EvidencePath

function Import-Session([string]$Path) {
    $session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    Get-Content -LiteralPath $Path | ForEach-Object {
        $line = $_.Replace('#HttpOnly_', '')
        if ([string]::IsNullOrWhiteSpace($line) -or $line.StartsWith('#')) {
            return
        }
        $parts = $line -split "`t"
        if ($parts.Count -lt 7) {
            return
        }
        $cookie = New-Object System.Net.Cookie(
            $parts[5], $parts[6], $parts[2], $parts[0]
        )
        $cookie.Secure = $false
        $session.Cookies.Add($cookie)
    }
    return $session
}

function Initialize-AuthenticatedCookieJar {
    $requestFile = [IO.Path]::GetTempFileName()
    $responseFile = [IO.Path]::GetTempFileName()
    try {
        & curl.exe --silent --show-error --output NUL `
            --cookie-jar $script:cookiePath `
            "$($script:BaseUrl.TrimEnd('/'))/api/v1/auth/me"
        if ($LASTEXITCODE -ne 0) {
            throw 'Could not initialize the API session.'
        }
        $line = Get-Content -LiteralPath $script:cookiePath |
            Where-Object { $_ -match "`tXSRF-TOKEN`t" } |
            Select-Object -Last 1
        if ([string]::IsNullOrWhiteSpace($line)) {
            throw 'The server did not issue an XSRF token.'
        }
        $token = [Uri]::UnescapeDataString($line.Split("`t")[-1])
        $password = [IO.File]::ReadAllText($script:passwordPath).Trim()
        [IO.File]::WriteAllText(
            $requestFile,
            (@{
                username = $script:Username
                password = $password
            } | ConvertTo-Json -Compress),
            $script:utf8
        )
        $password = $null
        $status = & curl.exe --silent --show-error `
            --output $responseFile `
            --write-out '%{http_code}' `
            --cookie $script:cookiePath `
            --cookie-jar $script:cookiePath `
            --header ("X-XSRF-TOKEN: " + $token) `
            --header 'Content-Type: application/json' `
            --data-binary ('@' + $requestFile.Replace('\', '/')) `
            "$($script:BaseUrl.TrimEnd('/'))/api/v1/auth/login"
        if ($LASTEXITCODE -ne 0 -or [int]$status -ne 200) {
            throw "Authentication returned HTTP $status."
        }
    } finally {
        Remove-Item -LiteralPath $requestFile -ErrorAction SilentlyContinue
        Remove-Item -LiteralPath $responseFile -ErrorAction SilentlyContinue
    }
}

Initialize-AuthenticatedCookieJar
$session = Import-Session $cookiePath
$csrfCookie = @($session.Cookies.GetCookies($baseUri)) |
    Where-Object { $_.Name -eq 'XSRF-TOKEN' } |
    Select-Object -Last 1
if ($null -eq $csrfCookie) {
    throw 'The authenticated cookie jar has no XSRF-TOKEN.'
}
$csrf = [Uri]::UnescapeDataString($csrfCookie.Value)

function Invoke-Api {
    param(
        [Parameter(Mandatory)][string]$Method,
        [Parameter(Mandatory)][string]$Path,
        $Body,
        [hashtable]$Headers = @{},
        [int[]]$ExpectedStatus = @(200)
    )
    $requestHeaders = @{ Accept = 'application/json' }
    foreach ($entry in $Headers.GetEnumerator()) {
        $requestHeaders[$entry.Key] = $entry.Value
    }
    if ($Method -notin @('GET', 'HEAD')) {
        $requestHeaders['X-XSRF-TOKEN'] = $script:csrf
    }
    $arguments = @{
        UseBasicParsing = $true
        Uri = $script:BaseUrl.TrimEnd('/') + $Path
        Method = $Method
        Headers = $requestHeaders
        WebSession = $script:session
        TimeoutSec = 120
    }
    if ($null -ne $Body) {
        $arguments.ContentType = 'application/json'
        $arguments.Body = $Body | ConvertTo-Json -Depth 40 -Compress
    }
    try {
        $response = Invoke-WebRequest @arguments
    } catch {
        $response = $_.Exception.Response
        if ($null -eq $response) {
            throw
        }
    }
    $status = [int]$response.StatusCode
    if ($ExpectedStatus -notcontains $status) {
        $raw = if ($null -ne $response.Content) {
            [string]$response.Content
        } else { '' }
        throw "$Method $Path returned HTTP $status`: $raw"
    }
    $bodyValue = if ([string]::IsNullOrWhiteSpace($response.Content)) {
        $null
    } else {
        $response.Content | ConvertFrom-Json
    }
    return [pscustomobject]@{
        Body = $bodyValue
        ETag = [string]$response.Headers.ETag
        StatusCode = $status
    }
}

$catalog = (Invoke-Api -Method GET -Path '/api/v1/push-evaluator-templates').Body
$templates = @($catalog.templates | Where-Object {
    [string]$_.lifecycleState -eq 'ACTIVE' -and
    -not [string]::IsNullOrWhiteSpace([string]$_.productionVersionId)
} | Sort-Object evaluatorCode)
if ($EvaluatorCodes.Count -eq 0 -and $templates.Count -ne 51) {
    throw "Expected 51 active production templates, got $($templates.Count)."
}
if ($EvaluatorCodes.Count -gt 0) {
    $requestedCodes = @($EvaluatorCodes | Where-Object {
        -not [string]::IsNullOrWhiteSpace($_)
    } | Sort-Object -Unique)
    if ($requestedCodes.Count -ne $EvaluatorCodes.Count) {
        throw 'EvaluatorCodes must contain unique non-blank values.'
    }
    $templates = @($templates | Where-Object {
        $requestedCodes -contains [string]$_.evaluatorCode
    })
    $resolvedCodes = @($templates.evaluatorCode | Sort-Object -Unique)
    $missingCodes = @($requestedCodes | Where-Object {
        $resolvedCodes -notcontains $_
    })
    if ($missingCodes.Count -gt 0) {
        throw "Active production templates are missing: $($missingCodes -join ', ')."
    }
}

$results = @()
foreach ($template in $templates) {
    $code = [string]$template.evaluatorCode
    $encodedCode = [Uri]::EscapeDataString($code)
    $historyPath = "/api/v1/projects/$ProjectId/push-evaluators/$encodedCode/versions"
    $history = Invoke-Api -Method GET -Path $historyPath
    $latest = @($history.Body.versions | Where-Object {
        @($_.labels) -contains 'LATEST'
    })
    if ($latest.Count -ne 1) {
        throw "Expected one latest version for $ProjectId/$code."
    }
    $oldId = [string]$latest[0].evaluatorVersionId
    $templateVersionId = [string]$template.productionVersionId
    $result = [ordered]@{
        evaluatorCode = $code
        oldVersionId = $oldId
        templateVersionId = $templateVersionId
        newVersionId = $null
        promptDigest = $null
        status = if ($Execute) { 'STARTED' } else { 'PLANNED' }
    }
    if ($Execute) {
        $created = Invoke-Api `
            -Method POST `
            -Path "/api/v1/projects/$ProjectId/push-evaluators/$encodedCode/template-imports" `
            -Headers @{
                'If-Match' = $history.ETag
                'Idempotency-Key' = "pcqg-e11-rekey-$ProjectId-$code-$oldId"
            } `
            -ExpectedStatus @(201) `
            -Body @{
                templateVersionId = $templateVersionId
                baseEvaluatorVersionId = $oldId
            }
        $newId = [string]$created.Body.evaluatorVersionId
        if ([string]::IsNullOrWhiteSpace($newId) -or
            [string]$created.Body.sourceTemplateVersionId -ne $templateVersionId) {
            throw "Template import returned invalid provenance for $code."
        }
        $moved = Invoke-Api `
            -Method PUT `
            -Path "/api/v1/projects/$ProjectId/push-evaluators/$encodedCode/labels/PRODUCTION" `
            -Headers @{ 'If-Match' = $created.ETag } `
            -Body @{ versionId = $newId }
        $published = @($moved.Body.versions | Where-Object {
            [string]$_.evaluatorVersionId -eq $newId -and
            @($_.labels) -contains 'LATEST' -and
            @($_.labels) -contains 'PRODUCTION'
        })
        if ($published.Count -ne 1) {
            throw "The rekeyed version was not made current+production for $code."
        }
        $view = (Invoke-Api -Method GET -Path (
            "/api/v1/projects/$ProjectId/push-evaluators/$encodedCode/versions/$newId/prompt"
        )).Body
        if ([string]$view.promptDigest -ne [string]$created.Body.promptDigest -or
            [string]::IsNullOrWhiteSpace([string]$view.promptTemplate)) {
            throw "The rekeyed prompt cannot be read back for $code."
        }
        $result.newVersionId = $newId
        $result.promptDigest = [string]$view.promptDigest
        $result.status = 'REKEYED_AND_PUBLISHED'
    }
    $results += [pscustomobject]$result
    Write-Host ("{0}/{1} {2} {3}" -f (
        $results.Count
    ), $templates.Count, $code, $result.status)
}

$evidence = [ordered]@{
    evidenceVersion = 'pcqg-e11-project-prompt-rekey-v1'
    generatedAt = [DateTimeOffset]::UtcNow.ToString('O')
    projectId = $ProjectId
    execute = [bool]$Execute
    templateCount = $templates.Count
    rekeyedCount = @($results | Where-Object {
        $_.status -eq 'REKEYED_AND_PUBLISHED'
    }).Count
    results = $results
}
$parent = Split-Path -Parent $evidenceFile
[void](New-Item -ItemType Directory -Path $parent -Force)
[IO.File]::WriteAllText(
    $evidenceFile,
    ($evidence | ConvertTo-Json -Depth 20),
    $utf8
)
[pscustomobject]$evidence | Format-List `
    projectId,execute,templateCount,rekeyedCount
