[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$ProjectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a',
    [string]$SourceProfileId = '91c67e64-95eb-42c4-8873-97e49afada89',
    [string]$PostgresContainer = 'rag-postgres',
    [string]$Username = 'pcqg-e2e-admin',
    [string]$PasswordFile = '',
    [string]$ManifestPath = '',
    [string]$CatalogEvidencePath = '',
    [string]$EvidencePath = '',
    [string]$ReleaseLabel = 'RC3',
    [switch]$IncludeAdvisory,
    [switch]$DoNotMakeDefault,
    [switch]$Publish
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
if ([string]::IsNullOrWhiteSpace($PasswordFile)) {
    $PasswordFile = Join-Path $repoRoot '.secrets\push-quality-e2e-admin-password'
}
if ([string]::IsNullOrWhiteSpace($ManifestPath)) {
    $ManifestPath = Join-Path $repoRoot 'docs\plans\push-content-quality-gate\51i-editorial-evaluator-target-manifest.json'
}
if ([string]::IsNullOrWhiteSpace($CatalogEvidencePath)) {
    $CatalogEvidencePath = Join-Path $repoRoot '.codex-tmp\pcqg-e13\evaluator-publication.json'
}
if ([string]::IsNullOrWhiteSpace($EvidencePath)) {
    $EvidencePath = Join-Path $repoRoot '.codex-tmp\pcqg-e13\profile-publication.json'
}

$utf8 = New-Object System.Text.UTF8Encoding($false)
$httpRoot = Join-Path $repoRoot '.codex-tmp\pcqg-e13\profile-http'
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
        [IO.File]::WriteAllText(
            $requestPath,
            ($Payload | ConvertTo-Json -Depth 100 -Compress),
            $utf8
        )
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

function Clone-Json($Value) {
    return $Value | ConvertTo-Json -Depth 100 -Compress | ConvertFrom-Json
}

function Read-ExactSourceForm {
    $project = [Guid]::Parse($ProjectId).ToString()
    $profile = [Guid]::Parse($SourceProfileId).ToString()
    $sql = "select publication_snapshot_json->'form' from push_profile_publication_snapshots where project_id='$project'::uuid and profile_id='$profile'::uuid"
    $raw = & docker exec $PostgresContainer psql -U user -d ragdb `
        -t -A -P pager=off -c $sql
    if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace([string]$raw)) {
        throw 'Exact source profile snapshot is unavailable.'
    }
    return ([string]::Join("`n", @($raw)) | ConvertFrom-Json)
}

try {
    $manifest = Get-Content -LiteralPath $ManifestPath -Raw -Encoding UTF8 |
        ConvertFrom-Json
    $catalogEvidence = Get-Content -LiteralPath $CatalogEvidencePath -Raw -Encoding UTF8 |
        ConvertFrom-Json
    $targets = if ($IncludeAdvisory) {
        @($manifest.rows)
    } else {
        @($manifest.rows | Where-Object { [bool]$_.defaultBinding })
    }
    $targetCount = if ($IncludeAdvisory) { 75 } else { 74 }
    if ($targets.Count -ne $targetCount -or [int]$catalogEvidence.count -ne 75) {
        throw "E13 profile inputs must contain $targetCount selected and 75 catalog rows."
    }
    if (-not $Publish) {
        [pscustomobject]@{
            mode = 'VALIDATION_ONLY'
        targetBindings = $targetCount
        includesAdvisory = [bool]$IncludeAdvisory
        targetFingerprint = [string]$manifest.targetFingerprint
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

    $form = Clone-Json (Read-ExactSourceForm)
    $oldBindings = @{}
    foreach ($binding in @($form.evaluatorBindings)) {
        $oldBindings[[string]$binding.evaluatorCode] = $binding
    }
    $versions = @{}
    foreach ($row in @($catalogEvidence.rows)) {
        $versions[[string]$row.evaluatorCode] = [string]$row.versionId
    }
    $referenceVersionCache = @{}

    $bindings = New-Object System.Collections.Generic.List[object]
    $weights = New-Object System.Collections.Generic.List[object]
    $targetIndex = 0
    foreach ($target in @($targets | Sort-Object evaluatorCode)) {
        $code = [string]$target.evaluatorCode
        if (-not $versions.ContainsKey($code)) {
            throw "Catalog publication is missing $code"
        }
        $requiredReferenceTypes = @(
            $target.content.requiredReferenceTypes | ForEach-Object {
                [string]$_
            }
        )
        if ($oldBindings.ContainsKey($code)) {
            $binding = Clone-Json $oldBindings[$code]
            $binding.evaluatorVersionId = $versions[$code]
            $referenceBindings = [ordered]@{}
            $entryBindings = [ordered]@{}
            foreach ($property in @($binding.referenceBindings.PSObject.Properties)) {
                if ([string]::IsNullOrWhiteSpace([string]$property.Name)) {
                    continue
                }
                if ($requiredReferenceTypes -notcontains [string]$property.Name) {
                    continue
                }
                $referenceBindings[[string]$property.Name] = [string]$property.Value
            }
            foreach ($property in @($binding.referenceEntryBindings.PSObject.Properties)) {
                if ([string]::IsNullOrWhiteSpace([string]$property.Name)) {
                    continue
                }
                if ($requiredReferenceTypes -notcontains [string]$property.Name) {
                    continue
                }
                $entryBindings[[string]$property.Name] = @($property.Value)
            }
            $targetReferenceProperties = @(
                $target.referenceEntryBindings.PSObject.Properties
            )
            if ($targetReferenceProperties.Count -gt 0) {
                foreach ($property in $targetReferenceProperties) {
                    if ($requiredReferenceTypes -notcontains [string]$property.Name) {
                        throw "$code target binds undeclared reference type $($property.Name)"
                    }
                    $referenceBindings[$property.Name] =
                        [string]$property.Value.referenceVersionId
                    $entryBindings[$property.Name] =
                        @($property.Value.referenceEntryIds)
                }
            }
            foreach ($property in @($referenceBindings.GetEnumerator())) {
                $type = [string]$property.Key
                if (-not $entryBindings.Contains($type) -or @($entryBindings[$type]).Count -eq 0) {
                    $referenceVersionId = [string]$referenceBindings[$type]
                    $cacheKey = "$type/$referenceVersionId"
                    if (-not $referenceVersionCache.ContainsKey($cacheKey)) {
                        $publishedReference = Invoke-Api -Method GET -Path (
                            "/api/v1/projects/$ProjectId/" +
                            "push-project-dictionary-versions/$type/" +
                            $referenceVersionId
                        )
                        $entryIds = @(
                            $publishedReference.Body.entries | ForEach-Object {
                                [string]$_.entryId
                            }
                        )
                        if ($entryIds.Count -eq 0) {
                            throw "$code reference $cacheKey has no exact entries"
                        }
                        $referenceVersionCache[$cacheKey] = $entryIds
                    }
                    $entryBindings[$type] =
                        @($referenceVersionCache[$cacheKey])
                }
            }
            $binding | Add-Member -NotePropertyName referenceBindings `
                -NotePropertyValue (Clone-Json $referenceBindings) -Force
            $binding | Add-Member -NotePropertyName referenceEntryBindings `
                -NotePropertyValue (Clone-Json $entryBindings) -Force
        } else {
            $referenceBindings = [ordered]@{}
            $entryBindings = [ordered]@{}
            foreach ($property in @($target.referenceEntryBindings.PSObject.Properties)) {
                $referenceBindings[$property.Name] = [string]$property.Value.referenceVersionId
                $entryBindings[$property.Name] = @($property.Value.referenceEntryIds)
            }
            $binding = [ordered]@{
                evaluatorCode = $code
                evaluatorVersionId = $versions[$code]
                referenceBindings = $referenceBindings
                referenceEntryBindings = $entryBindings
            }
        }
        $requiredReferenceKey = @($requiredReferenceTypes | Sort-Object) -join ','
        $referenceBindingKey = @(
            $referenceBindings.Keys | ForEach-Object { [string]$_ } | Sort-Object
        ) -join ','
        $entryBindingKey = @(
            $entryBindings.Keys | ForEach-Object { [string]$_ } | Sort-Object
        ) -join ','
        if ($referenceBindingKey -ne $requiredReferenceKey -or
            $entryBindingKey -ne $requiredReferenceKey) {
            throw "$code exact reference bindings do not match declared types"
        }
        $bindings.Add($binding)
        $weight = [ordered]@{
            evaluatorCode = $code
            evaluatorVersionId = $versions[$code]
            groupId = 'OVERALL_QUALITY'
            weight = if ($targetIndex -lt (100 - $targetCount)) { 2 } else { 1 }
        }
        $weights.Add($weight)
        $targetIndex++
    }
    [int]$weightTotal = 0
    foreach ($item in $weights.ToArray()) {
        $weightTotal += [int]$item['weight']
    }
    if ($weightTotal -ne 100) {
        throw "E13 evaluator weights must sum to 100, actual=$weightTotal"
    }
    $nameTemplate = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String(
        '0KDQtdC00LDQutGG0LjQvtC90L3Ri9C5INC60LDRgtCw0LvQvtCzIEUxMyDigJQgezB9INC/0YDQvtCy0LXRgNC+0Lo='
    ))
    $descriptionTemplate = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String(
        '0JDQutGC0YPQsNC70YzQvdGL0Lkg0L/RgNC+0YTQuNC70YwgRTEzOiB7MH0g0YLQvtGH0L3Ri9GFINC+0YbQtdC90L7Rh9C90YvRhSDQv9GA0L7QstC10YDQvtC6LCBleGFjdCBnbG9iYWwgdmVyc2lvbnMsIHByb2plY3QgcmVmZXJlbmNlcyDQuCDQtdC00LjQvdCw0Y8g0LLQtdGB0L7QstCw0Y8g0YTQvtGA0LzRg9C70LAu'
    ))
    $form.name = ($nameTemplate -f $targetCount) + ' ' + $ReleaseLabel.Trim()
    $form.description = $descriptionTemplate -f $targetCount
    $form.evaluatorBindings = $bindings.ToArray()
    $form.scoreFormula.evaluatorWeights = $weights.ToArray()

    $releaseKey = $ReleaseLabel.Trim() -replace '[^A-Za-z0-9._-]', '-'
    if ([string]::IsNullOrWhiteSpace($releaseKey)) {
        throw 'ReleaseLabel must contain at least one key-safe character.'
    }
    $selectionKey = if ($IncludeAdvisory) { 'all-75' } else { 'default-74' }
    $keyMaterial = "$ProjectId|$($manifest.targetFingerprint)|$($versions['TOV_INLINE_ASIDE'])|$selectionKey|$releaseKey"
    $sha256 = [Security.Cryptography.SHA256]::Create()
    try {
        $keyDigest = [BitConverter]::ToString(
            $sha256.ComputeHash([Text.Encoding]::UTF8.GetBytes($keyMaterial))
        ).Replace('-', '').ToLowerInvariant()
    } finally {
        $sha256.Dispose()
    }
    $key = "pcqg-e13-profile-$selectionKey-$releaseKey-$keyDigest"
    $draft = Invoke-Api -Method POST `
        -Path "/api/v1/projects/$ProjectId/push-evaluation-profile-drafts" `
        -Headers @{ 'Idempotency-Key' = "$key-draft" } `
        -Payload @{ presetCode = 'RECOMMENDED' } `
        -ExpectedStatus @(201)
    $familyId = [string]$draft.Body.profileFamilyId
    $draftPath = "/api/v1/projects/$ProjectId/push-evaluation-profile-drafts/$($draft.Body.id)"
    $patched = Invoke-Api -Method PATCH -Path $draftPath `
        -Headers @{ 'If-Match' = $draft.Etag } `
        -Payload @{ form = $form }
    $validated = Invoke-Api -Method POST -Path "$draftPath/validate" `
        -Headers @{
            'If-Match' = $patched.Etag
            'Idempotency-Key' = "$key-validate-$($patched.Body.revision)"
        }
    if ([string]$validated.Body.validationState -ne 'VALID') {
        throw ('Profile validation failed: ' + (
            @($validated.Body.validationIssues) | ConvertTo-Json -Depth 20 -Compress
        ))
    }
    $published = Invoke-Api -Method POST -Path "$draftPath/publish" `
        -Headers @{
            'If-Match' = $validated.Etag
            'Idempotency-Key' = "$key-publish"
        }
    $version = [int]$published.Body.version
    $profileId = [string]$published.Body.profileId
    $defaultProfile = $false
    if (-not $DoNotMakeDefault) {
        $default = Invoke-Api -Method POST `
            -Path "/api/v1/projects/$ProjectId/push-evaluation-profile-families/$familyId/versions/$version/make-default" `
            -Headers @{ 'Idempotency-Key' = "$key-default-$version" }
        $defaultProfile = [bool]$default.Body.defaultProfile
    }
    $stored = (Invoke-Api -Method GET `
        -Path "/api/v1/projects/$ProjectId/push-evaluation-profile-families/$familyId/versions/$version").Body
    if (@($stored.form.evaluatorBindings).Count -ne $targetCount -or
        @($stored.form.scoreFormula.evaluatorWeights).Count -ne $targetCount -or
        ((-not $DoNotMakeDefault) -and -not $defaultProfile)) {
        throw 'E13 profile publication verification failed.'
    }
    $evidence = [ordered]@{
        evidenceVersion = 'pcqg-e13-profile-publication-v1'
        publishedAt = [DateTimeOffset]::UtcNow.ToString('O')
        projectId = $ProjectId
        profileFamilyId = $familyId
        sourceProfileId = $SourceProfileId
        profileId = $profileId
        profileVersion = $version
        defaultProfile = $defaultProfile
        includesAdvisory = [bool]$IncludeAdvisory
        bindingCount = $targetCount
        weightCount = $targetCount
        targetFingerprint = [string]$manifest.targetFingerprint
        evaluatorVersionIds = @($bindings | ForEach-Object {
            [string]$_.evaluatorVersionId
        } | Sort-Object)
    }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $EvidencePath) |
        Out-Null
    [IO.File]::WriteAllText(
        $EvidencePath,
        ($evidence | ConvertTo-Json -Depth 20),
        $utf8
    )
    $evidence | ConvertTo-Json -Depth 5
} finally {
    foreach ($temporary in $temporaryFiles) {
        Remove-Item -LiteralPath $temporary -ErrorAction SilentlyContinue
    }
    Remove-Item -LiteralPath $cookieJar -ErrorAction SilentlyContinue
}
