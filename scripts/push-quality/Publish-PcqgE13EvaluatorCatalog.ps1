[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$Username = 'pcqg-e2e-admin',
    [string]$PasswordFile = '',
    [string]$ManifestPath = '',
    [string]$EvidencePath = '',
    [switch]$Preflight,
    [switch]$Publish
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
if ([string]::IsNullOrWhiteSpace($PasswordFile)) {
    $PasswordFile = Join-Path $repoRoot '.secrets\push-quality-e2e-admin-password'
}
if ([string]::IsNullOrWhiteSpace($ManifestPath)) {
    $ManifestPath = Join-Path $repoRoot `
        'docs\plans\push-content-quality-gate\51i-editorial-evaluator-target-manifest.json'
}
if ([string]::IsNullOrWhiteSpace($EvidencePath)) {
    $EvidencePath = Join-Path $repoRoot '.codex-tmp\pcqg-e13\evaluator-publication.json'
}

$utf8 = New-Object System.Text.UTF8Encoding($false)
$httpRoot = Join-Path $repoRoot '.codex-tmp\pcqg-e13\catalog-http'
$cookieJar = Join-Path $httpRoot 'cookies.txt'
$temporaryFiles = New-Object System.Collections.Generic.List[string]
New-Item -ItemType Directory -Force -Path $httpRoot | Out-Null
Remove-Item -LiteralPath $cookieJar -ErrorAction SilentlyContinue

function New-TemporaryFile([string]$Suffix) {
    $path = Join-Path $httpRoot ([Guid]::NewGuid().ToString('N') + $Suffix)
    $temporaryFiles.Add($path)
    return $path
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

function Read-Etag([string]$Path) {
    $raw = [IO.File]::ReadAllText($Path, [Text.Encoding]::UTF8)
    $matches = [regex]::Matches($raw, '(?im)^ETag:\s*(.+?)\s*$')
    if ($matches.Count -eq 0) { return $null }
    return $matches[$matches.Count - 1].Groups[1].Value.Trim()
}

function Invoke-Api {
    param(
        [Parameter(Mandatory)][string]$Method,
        [Parameter(Mandatory)][string]$Path,
        $Payload,
        [hashtable]$Headers = @{},
        [int[]]$ExpectedStatus = @(200)
    )
    $responsePath = New-TemporaryFile '.response.json'
    $headerPath = New-TemporaryFile '.headers'
    $requestHeaderPath = New-TemporaryFile '.request.headers'
    $headerLines = New-Object System.Collections.Generic.List[string]
    $headerLines.Add('Accept: application/json')
    $arguments = @(
        '--silent', '--show-error', '--output', $responsePath,
        '--dump-header', $headerPath, '--write-out', '%{http_code}',
        '--cookie', $cookieJar, '--cookie-jar', $cookieJar,
        '--request', $Method.ToUpperInvariant()
    )
    if ($Method.ToUpperInvariant() -notin @('GET', 'HEAD')) {
        $headerLines.Add('X-XSRF-TOKEN: ' + (Read-CsrfToken))
    }
    if ($PSBoundParameters.ContainsKey('Payload')) {
        $requestPath = New-TemporaryFile '.request.json'
        $json = $Payload | ConvertTo-Json -Depth 100 -Compress
        [IO.File]::WriteAllText($requestPath, $json, $utf8)
        $headerLines.Add('Content-Type: application/json')
        $arguments += @('--data-binary', ('@' + $requestPath.Replace('\', '/')))
    }
    foreach ($header in $Headers.GetEnumerator()) {
        $headerLines.Add($header.Key + ': ' + $header.Value)
    }
    [IO.File]::WriteAllLines($requestHeaderPath, $headerLines, $utf8)
    $arguments += @('--header', ('@' + $requestHeaderPath.Replace('\', '/')))
    $statusText = & curl.exe @arguments ($BaseUrl.TrimEnd('/') + $Path)
    if ($LASTEXITCODE -ne 0) { throw "curl failed for $Method $Path" }
    $status = [int]$statusText
    $raw = [IO.File]::ReadAllText($responsePath, [Text.Encoding]::UTF8)
    if ($status -notin $ExpectedStatus) {
        throw "Unexpected HTTP $status for $Method $Path`: $raw"
    }
    return [pscustomobject]@{
        Status = $status
        Etag = Read-Etag $headerPath
        Body = if ([string]::IsNullOrWhiteSpace($raw)) { $null } else {
            $raw | ConvertFrom-Json
        }
    }
}

function Write-Evidence($Value) {
    New-Item -ItemType Directory -Force -Path (
        Split-Path -Parent $EvidencePath
    ) | Out-Null
    [IO.File]::WriteAllText(
        $EvidencePath,
        ($Value | ConvertTo-Json -Depth 30),
        $utf8
    )
}

try {
    $manifest = Get-Content -LiteralPath $ManifestPath -Raw -Encoding UTF8 |
        ConvertFrom-Json
    $rows = @($manifest.rows)
    if ([string]$manifest.contractVersion -ne
        'pcqg-e13-editorial-evaluator-target-v1' -or
        $rows.Count -ne 76 -or
        @($rows.evaluatorCode | Sort-Object -Unique).Count -ne 76 -or
        @($rows | Where-Object {
            [string]$_.runtimeConfiguration.mechanism -eq 'DETERMINISTIC'
        }).Count -ne 39 -or
        @($rows | Where-Object {
            [string]$_.runtimeConfiguration.mechanism -eq 'LLM'
        }).Count -ne 37) {
        throw 'E13 evaluator manifest is invalid.'
    }
    if ($Publish -and $Preflight) {
        throw 'Choose either Preflight or Publish, not both.'
    }
    if (-not $Publish -and -not $Preflight) {
        [pscustomobject]@{
            contractVersion = [string]$manifest.contractVersion
            evaluators = $rows.Count
            deterministic = 39
            llm = 37
            mode = 'VALIDATION_ONLY'
        } | ConvertTo-Json
        exit 0
    }
    if (-not (Test-Path -LiteralPath $PasswordFile)) {
        throw "Password file does not exist: $PasswordFile"
    }
    $null = & curl.exe --silent --show-error --output NUL `
        --cookie-jar $cookieJar ($BaseUrl.TrimEnd('/') + '/login')
    $password = [IO.File]::ReadAllText((Resolve-Path $PasswordFile))
    try {
        $login = Invoke-Api -Method POST -Path '/api/v1/auth/login' `
            -Payload ([ordered]@{ username = $Username; password = $password })
    } finally {
        $password = $null
    }
    if ([string]$login.Body.user.username -ne $Username) {
        throw 'Unexpected authenticated user.'
    }

    $catalog = (Invoke-Api -Method GET -Path '/api/v1/push-evaluators').Body
    $existing = @{}
    foreach ($definition in @($catalog.evaluators)) {
        $existing[[string]$definition.evaluatorCode] = $definition
    }
    if ($Preflight) {
        $previewed = New-Object System.Collections.Generic.List[object]
        foreach ($row in @($rows | Sort-Object evaluatorCode)) {
            $code = [string]$row.evaluatorCode
            if (-not $existing.ContainsKey($code)) {
                throw "Preflight requires an existing evaluator definition: $code"
            }
            $preview = (Invoke-Api -Method POST `
                -Path "/api/v1/push-evaluators/$code/preview" `
                -Payload ([ordered]@{
                    content = $row.content
                    runtimeConfiguration = $row.runtimeConfiguration
                })).Body
            $errors = @($preview.lintIssues | Where-Object {
                [string]$_.severity -eq 'ERROR'
            })
            if ($errors.Count -gt 0) {
                $compiledPrompt = [string]$preview.compiledPrompt
                $promptBytes = [Text.Encoding]::UTF8.GetByteCount($compiledPrompt)
                throw (
                    "Prompt lint failed for $code`: " +
                    "$(@($errors.code) -join ','); " +
                    "characters=$($compiledPrompt.Length), bytes=$promptBytes"
                )
            }
            $previewed.Add([ordered]@{
                evaluatorCode = $code
                contentDigest = [string]$preview.contentDigest
                promptDigest = [string]$preview.promptDigest
            })
        }
        [pscustomobject]@{
            contractVersion = [string]$manifest.contractVersion
            mode = 'AUTHENTICATED_PREFLIGHT'
            previewed = $previewed.Count
            lintErrors = 0
        } | ConvertTo-Json
        exit 0
    }
    $results = New-Object System.Collections.Generic.List[object]
    foreach ($row in @($rows | Sort-Object evaluatorCode)) {
        $code = [string]$row.evaluatorCode
        $detailResponse = $null
        if (-not $existing.ContainsKey($code)) {
            $detailResponse = Invoke-Api -Method POST `
                -Path '/api/v1/push-evaluators' `
                -Headers @{ 'Idempotency-Key' = "pcqg-e13-definition-$code" } `
                -ExpectedStatus @(201) `
                -Payload ([ordered]@{
                    evaluatorCode = $code
                    familyCode = [string]$row.familyCode
                    label = [string]$row.label
                    description = [string]$row.description
                })
        } else {
            $detailResponse = Invoke-Api -Method GET `
                -Path "/api/v1/push-evaluators/$code"
        }
        $detail = $detailResponse.Body
        if ([string]$detail.definition.lifecycleState -eq 'ARCHIVED') {
            $results.Add([ordered]@{
                evaluatorCode = $code
                status = 'SKIPPED_ARCHIVED'
                versionId = [string]$detail.definition.productionVersionId
                contentDigest = $null
                promptDigest = $null
                mechanism = [string]$row.runtimeConfiguration.mechanism
                mode = [string]$row.runtimeConfiguration.output.scoreScale.mode
                defaultBinding = $false
                referenceEntryBindings = $row.referenceEntryBindings
            })
            continue
        }
        $baseVersionId = [string]$detail.definition.currentVersionId
        $current = $null
        if (-not [string]::IsNullOrWhiteSpace($baseVersionId)) {
            $current = (Invoke-Api -Method GET `
                -Path "/api/v1/push-evaluators/$code/versions/$baseVersionId").Body
        }
        $preview = (Invoke-Api -Method POST `
            -Path "/api/v1/push-evaluators/$code/preview" `
            -Payload ([ordered]@{
                content = $row.content
                runtimeConfiguration = $row.runtimeConfiguration
            })).Body
        $errors = @($preview.lintIssues | Where-Object {
            [string]$_.severity -eq 'ERROR'
        })
        if ($errors.Count -gt 0) {
            $compiledPrompt = [string]$preview.compiledPrompt
            $promptBytes = [Text.Encoding]::UTF8.GetByteCount($compiledPrompt)
            throw (
                "Prompt lint failed for $code`: " +
                "$(@($errors.code) -join ','); " +
                "characters=$($compiledPrompt.Length), bytes=$promptBytes"
            )
        }
        $same = $null -ne $current -and
            [string]$current.contentDigest -eq [string]$preview.contentDigest -and
            [string]$current.promptDigest -eq [string]$preview.promptDigest -and
            [string]$current.runtimeConfiguration.mechanism -eq
                [string]$row.runtimeConfiguration.mechanism -and
            [string]$current.runtimeConfiguration.output.scoreScale.mode -eq
                [string]$row.runtimeConfiguration.output.scoreScale.mode
        $versionId = $baseVersionId
        $status = 'REUSED'
        if (-not $same) {
            $created = Invoke-Api -Method POST `
                -Path "/api/v1/push-evaluators/$code/versions" `
                -Headers @{
                    'If-Match' = $detailResponse.Etag
                    'Idempotency-Key' = "pcqg-e13-version-$code-$baseVersionId"
                } `
                -ExpectedStatus @(201) `
                -Payload ([ordered]@{
                    baseVersionId = if ([string]::IsNullOrWhiteSpace(
                        $baseVersionId
                    )) { $null } else { $baseVersionId }
                    content = $row.content
                    modelConfiguration = $row.modelConfiguration
                    runtimeConfiguration = $row.runtimeConfiguration
                })
            $versionId = [string]$created.Body.versionId
            $detailResponse = Invoke-Api -Method GET `
                -Path "/api/v1/push-evaluators/$code"
            $status = 'CREATED'
        }
        if ([string]$detailResponse.Body.definition.productionVersionId -ne
            $versionId) {
            $detailResponse = Invoke-Api -Method PUT `
                -Path "/api/v1/push-evaluators/$code/labels/PRODUCTION" `
                -Headers @{ 'If-Match' = $detailResponse.Etag } `
                -Payload @{ versionId = $versionId }
        }
        if ([string]$detailResponse.Body.definition.lifecycleState -ne
            'ACTIVE') {
            $detailResponse = Invoke-Api -Method POST `
                -Path "/api/v1/push-evaluators/$code/activate" `
                -Headers @{ 'If-Match' = $detailResponse.Etag } `
                -Payload @{ versionId = $versionId }
        }
        $results.Add([ordered]@{
            evaluatorCode = $code
            status = $status
            versionId = $versionId
            contentDigest = [string]$preview.contentDigest
            promptDigest = [string]$preview.promptDigest
            mechanism = [string]$row.runtimeConfiguration.mechanism
            mode = [string]$row.runtimeConfiguration.output.scoreScale.mode
            defaultBinding = [bool]$row.defaultBinding
            referenceEntryBindings = $row.referenceEntryBindings
        })
    }
    $evidence = [ordered]@{
        contractVersion = 'pcqg-e13-evaluator-publication-v1'
        publishedAt = (Get-Date).ToUniversalTime().ToString('o')
        targetFingerprint = [string]$manifest.targetFingerprint
        count = $results.Count
        created = @($results | Where-Object { $_.status -eq 'CREATED' }).Count
        reused = @($results | Where-Object { $_.status -eq 'REUSED' }).Count
        skippedArchived = @($results | Where-Object {
            $_.status -eq 'SKIPPED_ARCHIVED'
        }).Count
        rows = $results.ToArray()
    }
    Write-Evidence $evidence
    $evidence | ConvertTo-Json -Depth 5
} finally {
    foreach ($temporary in $temporaryFiles) {
        Remove-Item -LiteralPath $temporary -ErrorAction SilentlyContinue
    }
    Remove-Item -LiteralPath $cookieJar -ErrorAction SilentlyContinue
}
