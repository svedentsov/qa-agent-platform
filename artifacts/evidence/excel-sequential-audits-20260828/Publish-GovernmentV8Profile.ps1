[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://localhost:8080',
    [string]$ProjectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a',
    [string]$ProfileFamilyId = '482d83a2-e34d-4198-abd0-77c37581a41c',
    [int]$BaseVersion = 21,
    [string]$EvaluatorCode = 'TOV_RUSSIAN_GOVERNMENT',
    [string]$EvaluatorVersionId = 'cbd049a9-a56b-4e6b-8101-222ccf11eb83',
    [string]$Username = 'pcqg-e2e-admin',
    [string]$PasswordFile = '.secrets/push-quality-e2e-admin-password',
    [string]$EvidencePath = 'artifacts/evidence/excel-sequential-audits-20260828/runs/001-2026-07-01-push-sber/government-v8-profile-publication.json'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$utf8 = [System.Text.UTF8Encoding]::new($false)
$root = $BaseUrl.TrimEnd('/')
$tempRoot = Join-Path ([IO.Path]::GetTempPath()) (
    'qa-push-government-v8-' + [Guid]::NewGuid().ToString('N')
)
$cookieJar = Join-Path $tempRoot 'cookies.txt'
$temporaryFiles = [Collections.Generic.List[string]]::new()
New-Item -ItemType Directory -Path $tempRoot -Force | Out-Null

function New-RequestFile([string]$Suffix) {
    $path = Join-Path $tempRoot ([Guid]::NewGuid().ToString('N') + $Suffix)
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
    if ($matches.Count -eq 0) {
        return $null
    }
    return $matches[$matches.Count - 1].Groups[1].Value.Trim()
}

function Invoke-Api {
    param(
        [Parameter(Mandatory = $true)][string]$Method,
        [Parameter(Mandatory = $true)][string]$Path,
        $Payload,
        [hashtable]$Headers = @{},
        [int[]]$ExpectedStatus = @(200)
    )

    $responsePath = New-RequestFile '.response.json'
    $headerPath = New-RequestFile '.response.headers'
    $requestHeaderPath = New-RequestFile '.request.headers'
    $headerLines = [Collections.Generic.List[string]]::new()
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
        $requestPath = New-RequestFile '.request.json'
        [IO.File]::WriteAllText(
            $requestPath,
            ($Payload | ConvertTo-Json -Depth 100 -Compress),
            $utf8
        )
        $headerLines.Add('Content-Type: application/json')
        $arguments += @('--data-binary', ('@' + $requestPath.Replace('\', '/')))
    }
    foreach ($entry in $Headers.GetEnumerator()) {
        $headerLines.Add($entry.Key + ': ' + $entry.Value)
    }
    [IO.File]::WriteAllLines($requestHeaderPath, $headerLines, $utf8)
    $arguments += @('--header', ('@' + $requestHeaderPath.Replace('\', '/')))
    $statusText = & curl.exe @arguments ($root + $Path)
    if ($LASTEXITCODE -ne 0) {
        throw "curl failed for $Method $Path"
    }
    $status = [int]$statusText
    $raw = [IO.File]::ReadAllText($responsePath, [Text.Encoding]::UTF8)
    if ($status -notin $ExpectedStatus) {
        throw "Unexpected HTTP $status for $Method $Path`: $raw"
    }
    return [pscustomobject]@{
        Body = if ([string]::IsNullOrWhiteSpace($raw)) {
            $null
        } else {
            $raw | ConvertFrom-Json
        }
        Etag = Read-Etag $headerPath
        StatusCode = $status
    }
}

try {
    $null = & curl.exe --silent --show-error --output NUL `
        --cookie-jar $cookieJar "$root/login"
    if ($LASTEXITCODE -ne 0) {
        throw 'Unable to initialize the authenticated browser-compatible session.'
    }
    $passwordPath = (Resolve-Path -LiteralPath $PasswordFile).Path
    $password = [IO.File]::ReadAllText(
        $passwordPath,
        [Text.Encoding]::UTF8
    ).Trim()
    try {
        $login = Invoke-Api -Method POST -Path '/api/v1/auth/login' `
            -Payload ([ordered]@{
                username = $Username
                password = $password
            })
    } finally {
        $password = $null
    }
    if ([string]$login.Body.user.username -ne $Username) {
        throw 'The API authenticated an unexpected user.'
    }

    $key = 'e2e-20260828-government-v8'
    $familyRoot = "/api/v1/projects/$ProjectId/" +
        "push-evaluation-profile-families/$ProfileFamilyId"
    $draft = Invoke-Api -Method POST `
        -Path "$familyRoot/versions/$BaseVersion/drafts" `
        -Headers @{ 'Idempotency-Key' = "$key-draft" } `
        -ExpectedStatus @(201)

    $bindings = @($draft.Body.form.evaluatorBindings)
    $target = @($bindings | Where-Object {
        [string]$_.evaluatorCode -eq $EvaluatorCode
    })
    if ($bindings.Count -ne 94 -or $target.Count -ne 1) {
        throw "Expected 94 bindings and one $EvaluatorCode binding."
    }
    $target[0].evaluatorVersionId = $EvaluatorVersionId
    $weights = @($draft.Body.form.scoreFormula.evaluatorWeights)
    $targetWeight = @($weights | Where-Object {
        [string]$_.evaluatorCode -eq $EvaluatorCode
    })
    if ($targetWeight.Count -ne 1) {
        throw "Expected one formula weight for $EvaluatorCode."
    }
    $targetWeight[0].evaluatorVersionId = $EvaluatorVersionId
    $draftPath = "/api/v1/projects/$ProjectId/" +
        "push-evaluation-profile-drafts/$($draft.Body.id)"
    $patched = Invoke-Api -Method PATCH -Path $draftPath `
        -Headers @{ 'If-Match' = $draft.Etag } `
        -Payload @{ form = $draft.Body.form }
    $validated = Invoke-Api -Method POST -Path "$draftPath/validate" `
        -Headers @{
            'If-Match' = $patched.Etag
            'Idempotency-Key' = "$key-validate-$($patched.Body.revision)"
        }
    if ([string]$validated.Body.validationState -ne 'VALID') {
        $issues = @($validated.Body.validationIssues) |
            ConvertTo-Json -Depth 20 -Compress
        throw "Profile validation failed: $issues"
    }
    $published = Invoke-Api -Method POST -Path "$draftPath/publish" `
        -Headers @{
            'If-Match' = $validated.Etag
            'Idempotency-Key' = "$key-publish"
        }
    $profileId = [string]$published.Body.profileId
    $version = [int]$published.Body.version
    $default = Invoke-Api -Method POST `
        -Path "$familyRoot/versions/$version/make-default" `
        -Headers @{ 'Idempotency-Key' = "$key-default-$version" }
    $publication = Invoke-Api -Method GET -Path (
        "/api/v1/projects/$ProjectId/push-evaluation-profiles/" +
        "$profileId/versions/$version/evaluator-publication"
    )
    $publishedBindings = @($publication.Body.publication.bindings)
    $publishedTarget = @($publishedBindings | Where-Object {
        [string]$_.evaluatorCode -eq $EvaluatorCode
    })
    if ($publishedBindings.Count -ne 94 -or
        $publishedTarget.Count -ne 1 -or
        [string]$publishedTarget[0].evaluatorVersionId -ne
            $EvaluatorVersionId -or
        -not [bool]$default.Body.defaultProfile) {
        throw 'Published default profile verification failed.'
    }

    $evidence = [ordered]@{
        evidenceVersion = 'government-hardened-profile-publication-v1'
        publishedAt = [DateTimeOffset]::UtcNow.ToString('O')
        projectId = $ProjectId
        profileFamilyId = $ProfileFamilyId
        baseVersion = $BaseVersion
        profileId = $profileId
        profileVersion = $version
        defaultProfile = [bool]$default.Body.defaultProfile
        bindingCount = $publishedBindings.Count
        evaluatorCode = $EvaluatorCode
        evaluatorVersionId = [string]$publishedTarget[0].evaluatorVersionId
        evaluatorVersion = [int]$publishedTarget[0].evaluatorVersion
        executionPlanDigest = [string](
            $publication.Body.publication.executionPlanDigest
        )
    }
    $resolvedEvidence = Join-Path (Get-Location) $EvidencePath
    New-Item -ItemType Directory `
        -Path (Split-Path -Parent $resolvedEvidence) -Force | Out-Null
    [IO.File]::WriteAllText(
        $resolvedEvidence,
        ($evidence | ConvertTo-Json -Depth 10),
        $utf8
    )
    $evidence | ConvertTo-Json -Depth 10
} finally {
    foreach ($temporaryFile in $temporaryFiles) {
        Remove-Item -LiteralPath $temporaryFile -ErrorAction SilentlyContinue
    }
    Remove-Item -LiteralPath $cookieJar -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $tempRoot -Recurse -Force `
        -ErrorAction SilentlyContinue
}
