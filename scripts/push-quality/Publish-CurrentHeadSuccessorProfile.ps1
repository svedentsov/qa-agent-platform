[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$Username = 'pcqg-e2e-admin',
    [string]$EvidencePath = '',
    [string]$ReleaseKey = 'v732-constructor-linked-current-heads',
    [switch]$ValidateRemote,
    [switch]$Publish
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ($ValidateRemote -and $Publish) {
    throw 'Choose either -ValidateRemote or -Publish.'
}

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$passwordPath = Join-Path $repoRoot `
    '.secrets\push-quality-e2e-admin-password'
if ([string]::IsNullOrWhiteSpace($EvidencePath)) {
    $EvidencePath = Join-Path $repoRoot `
        'artifacts\evidence\evaluator-llm-audit-20260829\profile-v732-constructor-linked-publication.json'
}

$ProjectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a'
$ProfileFamilyId = '482d83a2-e34d-4198-abd0-77c37581a41c'
$SourceProfileId = 'ced57225-9852-4078-8bbd-56666e6b0e30'
$SourceVersion = 31
$ExpectedTargetVersion = 32
$ExpectedBindingCount = 95
$ExpectedFormulaWeightCount = 93
$ExpectedChangedBindingCount = 92
$ExpectedChangedFormulaWeightCount = 90
$ExpectedChangedVersionFieldCount = 182
$ExpectedSourceFormDigest = `
    '22e3a3c4d88ca02ab72d09cc0e069ca1013e99c19eeabc55377adc8caf79d784'
$ExpectedSourceApiFormFingerprint = `
    '98aede6da5bacb688daa0c85fb00c6477383bcd8840975a353c2fa3d192e5f36'
$FormulaExcludedEvaluatorCodes = @(
    'TOV_INSIGHT_UTILIZATION',
    'TOV_PRODUCT_SCENARIO_FIT'
)

function Assert-StaticContract {
    if ($ExpectedTargetVersion -ne $SourceVersion + 1) {
        throw 'The target profile version must be exactly source plus one.'
    }
    if ($ExpectedBindingCount - $ExpectedFormulaWeightCount -ne
        $FormulaExcludedEvaluatorCodes.Count) {
        throw 'The exact binding/formula cardinality contract is invalid.'
    }
    if (@($FormulaExcludedEvaluatorCodes | Select-Object -Unique).Count -ne
        $FormulaExcludedEvaluatorCodes.Count) {
        throw 'The formula exclusion set contains duplicate evaluator codes.'
    }
    if ($ExpectedChangedBindingCount +
        $ExpectedChangedFormulaWeightCount -ne
        $ExpectedChangedVersionFieldCount) {
        throw 'The exact changed-version-field cardinality is invalid.'
    }
    if ($ExpectedSourceFormDigest -notmatch '^[0-9a-f]{64}$') {
        throw 'The expected source digest must be lowercase SHA-256.'
    }
    if ($ExpectedSourceApiFormFingerprint -notmatch '^[0-9a-f]{64}$') {
        throw 'The expected source API form fingerprint must be lowercase SHA-256.'
    }
    if ([string]::IsNullOrWhiteSpace($ReleaseKey)) {
        throw 'ReleaseKey must not be blank.'
    }
}

Assert-StaticContract

if (-not $ValidateRemote -and -not $Publish) {
    [pscustomobject][ordered]@{
        mode = 'VALIDATION_ONLY'
        networkAccess = $false
        mutationPerformed = $false
        mutationRequired = '-Publish'
        optionalReadOnlyValidation = '-ValidateRemote'
        projectId = $ProjectId
        profileFamilyId = $ProfileFamilyId
        sourceProfileId = $SourceProfileId
        sourceVersion = $SourceVersion
        targetVersion = $ExpectedTargetVersion
        expectedSourceFormDigest = $ExpectedSourceFormDigest
        expectedSourceApiFormFingerprint = $ExpectedSourceApiFormFingerprint
        expectedBindings = $ExpectedBindingCount
        expectedFormulaWeights = $ExpectedFormulaWeightCount
        expectedChangedBindings = $ExpectedChangedBindingCount
        expectedChangedFormulaWeights = $ExpectedChangedFormulaWeightCount
        expectedChangedVersionFields = $ExpectedChangedVersionFieldCount
        formulaExcludedEvaluatorCodes = $FormulaExcludedEvaluatorCodes
        credentialSource = '.secrets/push-quality-e2e-admin-password'
    } | ConvertTo-Json -Depth 10
    exit 0
}

$parsedBaseUrl = $null
if (-not [Uri]::TryCreate(
    $BaseUrl,
    [UriKind]::Absolute,
    [ref]$parsedBaseUrl
) -or
    [string]$parsedBaseUrl.Scheme -ne 'http' -or
    -not [bool]$parsedBaseUrl.IsLoopback -or
    [int]$parsedBaseUrl.Port -ne 8080 -or
    -not [string]::IsNullOrWhiteSpace([string]$parsedBaseUrl.UserInfo) -or
    -not [string]::IsNullOrWhiteSpace([string]$parsedBaseUrl.Query) -or
    -not [string]::IsNullOrWhiteSpace([string]$parsedBaseUrl.Fragment) -or
    [string]$parsedBaseUrl.AbsolutePath -ne '/') {
    throw 'Authenticated publication is restricted to local HTTP port 8080.'
}

$utf8 = New-Object System.Text.UTF8Encoding($false)
$httpRoot = Join-Path $repoRoot `
    '.codex-tmp\publish-current-head-successor-profile'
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
        [switch]$SensitivePayload,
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
    $payloadJson = $null
    if ($SensitivePayload -and
        -not $PSBoundParameters.ContainsKey('Payload')) {
        throw 'SensitivePayload requires a payload.'
    }
    if ($PSBoundParameters.ContainsKey('Payload')) {
        $payloadJson = $Payload | ConvertTo-Json -Depth 100 -Compress
        $headerLines.Add('Content-Type: application/json')
        if ($SensitivePayload) {
            $arguments += @('--data-binary', '@-')
        } else {
            $requestPath = New-TemporaryFile '.request.json'
            [IO.File]::WriteAllText($requestPath, $payloadJson, $utf8)
            $arguments += @(
                '--data-binary', ('@' + $requestPath.Replace('\', '/'))
            )
            $payloadJson = $null
        }
    }
    foreach ($header in $Headers.GetEnumerator()) {
        $headerLines.Add($header.Key + ': ' + $header.Value)
    }
    [IO.File]::WriteAllLines($requestHeaderPath, $headerLines, $utf8)
    $arguments += @(
        '--header', ('@' + $requestHeaderPath.Replace('\', '/'))
    )
    if ($SensitivePayload) {
        $previousOutputEncoding = $OutputEncoding
        try {
            $OutputEncoding = $utf8
            $statusText = $payloadJson | & curl.exe @arguments `
                ($BaseUrl.TrimEnd('/') + $Path)
        } finally {
            $OutputEncoding = $previousOutputEncoding
            $payloadJson = $null
        }
    } else {
        $statusText = & curl.exe @arguments `
            ($BaseUrl.TrimEnd('/') + $Path)
    }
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

function ConvertTo-CanonicalValue($Value) {
    if ($null -eq $Value) { return $null }
    if ($Value -is [string] -or $Value.GetType().IsValueType) {
        return $Value
    }
    if ($Value -is [Collections.IDictionary]) {
        $ordered = [ordered]@{}
        foreach ($key in @($Value.Keys | ForEach-Object {
            [string]$_
        } | Sort-Object)) {
            $ordered[$key] = ConvertTo-CanonicalValue $Value[$key]
        }
        return [pscustomobject]$ordered
    }
    if ($Value -is [Management.Automation.PSCustomObject]) {
        $ordered = [ordered]@{}
        foreach ($property in @($Value.PSObject.Properties |
            Sort-Object Name)) {
            $ordered[$property.Name] = ConvertTo-CanonicalValue `
                $property.Value
        }
        return [pscustomobject]$ordered
    }
    if ($Value -is [Collections.IEnumerable]) {
        $items = New-Object System.Collections.Generic.List[object]
        foreach ($item in $Value) {
            $items.Add((ConvertTo-CanonicalValue $item))
        }
        return ,$items.ToArray()
    }
    return [string]$Value
}

function Get-CanonicalJson($Value) {
    $canonical = ConvertTo-CanonicalValue $Value
    return $canonical | ConvertTo-Json -Depth 100 -Compress
}

function Get-Sha256([string]$Value) {
    $sha256 = [Security.Cryptography.SHA256]::Create()
    try {
        return [BitConverter]::ToString(
            $sha256.ComputeHash([Text.Encoding]::UTF8.GetBytes($Value))
        ).Replace('-', '').ToLowerInvariant()
    } finally {
        $sha256.Dispose()
    }
}

function Get-ExactItem {
    param(
        [Parameter(Mandatory)][object[]]$Items,
        [Parameter(Mandatory)][scriptblock]$Predicate,
        [Parameter(Mandatory)][string]$Description
    )
    $matches = @($Items | Where-Object $Predicate)
    if ($matches.Count -ne 1) {
        throw "Expected exactly one $Description, received $($matches.Count)."
    }
    return $matches[0]
}

function Get-ActiveProductionCatalog {
    $response = Invoke-Api -Method GET -Path (
        "/api/v1/projects/$ProjectId/push-evaluators" +
        '?lifecycle=ACTIVE&limit=100&offset=0'
    )
    $catalog = $response.Body
    $items = @($catalog.items)
    if ([int]$catalog.total -ne $ExpectedBindingCount -or
        [int]$catalog.filteredTotal -ne $ExpectedBindingCount -or
        $items.Count -ne $ExpectedBindingCount) {
        throw "Expected exactly $ExpectedBindingCount active evaluators."
    }
    $map = @{}
    foreach ($item in $items) {
        $code = [string]$item.evaluatorCode
        $versionId = [string]$item.versionRef.evaluatorVersionId
        $policyVersion = [string]$item.versionRef.policyVersion
        if ([string]::IsNullOrWhiteSpace($code) -or
            [string]::IsNullOrWhiteSpace($versionId) -or
            [string]::IsNullOrWhiteSpace($policyVersion) -or
            $map.ContainsKey($code)) {
            throw 'The active evaluator catalog is incomplete or duplicated.'
        }
        $map[$code] = [pscustomobject]@{
            EvaluatorVersionId = $versionId
            PolicyVersion = $policyVersion
        }
    }
    return $map
}

function Get-CatalogDigest([hashtable]$Catalog) {
    $rows = Get-CatalogHeadRows $Catalog
    return Get-Sha256 (Get-CanonicalJson $rows)
}

function Get-CatalogHeadRows([hashtable]$Catalog) {
    return @($Catalog.Keys | Sort-Object | ForEach-Object {
        [pscustomobject][ordered]@{
            evaluatorCode = $_
            evaluatorVersionId = [string]$Catalog[$_].EvaluatorVersionId
            policyVersion = [string]$Catalog[$_].PolicyVersion
        }
    })
}

function Assert-FormCardinality($Form) {
    $bindings = @($Form.evaluatorBindings)
    $weights = @($Form.scoreFormula.evaluatorWeights)
    $bindingCodes = @($bindings | ForEach-Object {
        [string]$_.evaluatorCode
    })
    $weightCodes = @($weights | ForEach-Object {
        [string]$_.evaluatorCode
    })
    if ($bindings.Count -ne $ExpectedBindingCount -or
        @($bindingCodes | Select-Object -Unique).Count -ne
            $ExpectedBindingCount) {
        throw "Profile must contain exactly $ExpectedBindingCount bindings."
    }
    if ($weights.Count -ne $ExpectedFormulaWeightCount -or
        @($weightCodes | Select-Object -Unique).Count -ne
            $ExpectedFormulaWeightCount) {
        throw "Formula must contain exactly $ExpectedFormulaWeightCount weights."
    }
    $expectedWeightCodes = @($bindingCodes | Where-Object {
        $FormulaExcludedEvaluatorCodes -notcontains $_
    } | Sort-Object)
    if (($expectedWeightCodes -join "`n") -ne
        (@($weightCodes | Sort-Object) -join "`n")) {
        throw 'The formula owner set does not match the exact exclusion set.'
    }
    foreach ($weight in $weights) {
        $binding = Get-ExactItem -Items $bindings -Predicate {
            [string]$_.evaluatorCode -eq [string]$weight.evaluatorCode
        } -Description "binding for formula owner $($weight.evaluatorCode)"
        if ([string]$weight.evaluatorVersionId -ne
            [string]$binding.evaluatorVersionId) {
            throw "Formula version is not exact for $($weight.evaluatorCode)."
        }
    }
}

function Assert-SourceForm {
    param(
        [Parameter(Mandatory)]$Form,
        [Parameter(Mandatory)][hashtable]$ProductionCatalog
    )
    Assert-FormCardinality $Form
    $sourceDigest = Get-Sha256 (Get-CanonicalJson $Form)
    if ($sourceDigest -ne $ExpectedSourceFormDigest) {
        throw "Source v31 digest mismatch: expected $ExpectedSourceFormDigest, received $sourceDigest."
    }
    $bindingCodes = @($Form.evaluatorBindings | ForEach-Object {
        [string]$_.evaluatorCode
    } | Sort-Object)
    $productionCodes = @($ProductionCatalog.Keys | Sort-Object)
    if (($bindingCodes -join "`n") -ne ($productionCodes -join "`n")) {
        throw 'The source profile is not the exact active evaluator code set.'
    }
}

function New-TargetForm {
    param(
        [Parameter(Mandatory)]$SourceForm,
        [Parameter(Mandatory)][hashtable]$ProductionCatalog
    )
    $target = Clone-Json $SourceForm
    $changes = New-Object System.Collections.Generic.List[object]
    foreach ($binding in @($target.evaluatorBindings)) {
        $code = [string]$binding.evaluatorCode
        $targetId = [string]$ProductionCatalog[$code].EvaluatorVersionId
        $before = [string]$binding.evaluatorVersionId
        if ($before -ne $targetId) {
            $changes.Add([pscustomobject][ordered]@{
                evaluatorCode = $code
                location = 'evaluatorBindings'
                before = $before
                after = $targetId
            })
        }
        $binding.evaluatorVersionId = $targetId
    }
    foreach ($weight in @($target.scoreFormula.evaluatorWeights)) {
        $code = [string]$weight.evaluatorCode
        $targetId = [string]$ProductionCatalog[$code].EvaluatorVersionId
        $before = [string]$weight.evaluatorVersionId
        if ($before -ne $targetId) {
            $changes.Add([pscustomobject][ordered]@{
                evaluatorCode = $code
                location = 'scoreFormula.evaluatorWeights'
                before = $before
                after = $targetId
            })
        }
        $weight.evaluatorVersionId = $targetId
    }
    Assert-FormCardinality $target
    return [pscustomobject]@{
        Form = $target
        Changes = $changes.ToArray()
    }
}

function Assert-TargetForm {
    param(
        [Parameter(Mandatory)]$SourceForm,
        [Parameter(Mandatory)]$TargetForm,
        [Parameter(Mandatory)][hashtable]$ProductionCatalog
    )
    Assert-FormCardinality $TargetForm
    $bindingCodes = @($TargetForm.evaluatorBindings | ForEach-Object {
        [string]$_.evaluatorCode
    } | Sort-Object)
    $productionCodes = @($ProductionCatalog.Keys | Sort-Object)
    if (($bindingCodes -join "`n") -ne ($productionCodes -join "`n")) {
        throw 'The target profile is not the exact active evaluator set.'
    }
    foreach ($binding in @($TargetForm.evaluatorBindings)) {
        $code = [string]$binding.evaluatorCode
        if ([string]$binding.evaluatorVersionId -ne
            [string]$ProductionCatalog[$code].EvaluatorVersionId) {
            throw "Target binding $code is not the current production head."
        }
    }
    foreach ($weight in @($TargetForm.scoreFormula.evaluatorWeights)) {
        $code = [string]$weight.evaluatorCode
        if ([string]$weight.evaluatorVersionId -ne
            [string]$ProductionCatalog[$code].EvaluatorVersionId) {
            throw "Target formula owner $code is not the current production head."
        }
    }
    $expected = New-TargetForm $SourceForm $ProductionCatalog
    if ((Get-CanonicalJson $TargetForm) -ne
        (Get-CanonicalJson $expected.Form)) {
        throw 'The target profile changes more than production-head version IDs.'
    }
}

function Assert-ExactReplacementContract {
    param(
        [Parameter(Mandatory)][object[]]$Changes
    )
    $bindingChanges = @($Changes | Where-Object {
        [string]$_.location -eq 'evaluatorBindings'
    })
    $formulaChanges = @($Changes | Where-Object {
        [string]$_.location -eq 'scoreFormula.evaluatorWeights'
    })
    if ($bindingChanges.Count -ne $ExpectedChangedBindingCount) {
        throw "Expected exactly $ExpectedChangedBindingCount binding replacements, received $($bindingChanges.Count)."
    }
    if ($formulaChanges.Count -ne $ExpectedChangedFormulaWeightCount) {
        throw "Expected exactly $ExpectedChangedFormulaWeightCount formula replacements, received $($formulaChanges.Count)."
    }
    if ($Changes.Count -ne $ExpectedChangedVersionFieldCount) {
        throw "Expected exactly $ExpectedChangedVersionFieldCount changed version fields, received $($Changes.Count)."
    }
    $expectedFormulaChanges = @($bindingChanges | Where-Object {
        $FormulaExcludedEvaluatorCodes -notcontains [string]$_.evaluatorCode
    } | ForEach-Object { [string]$_.evaluatorCode } | Sort-Object)
    $actualFormulaChanges = @($formulaChanges | ForEach-Object {
        [string]$_.evaluatorCode
    } | Sort-Object)
    if (($expectedFormulaChanges -join "`n") -ne
        ($actualFormulaChanges -join "`n")) {
        throw 'Formula replacements are not the exact scored subset of binding replacements.'
    }
}

function Get-ProfileVersions {
    return @((Invoke-Api -Method GET -Path (
        "/api/v1/projects/$ProjectId/push-evaluation-profile-families/" +
        "$ProfileFamilyId/versions?limit=200&offset=0"
    )).Body)
}

function Find-ExistingTargetVersion {
    param(
        [Parameter(Mandatory)]$TargetForm
    )
    $versions = Get-ProfileVersions
    $future = @($versions | Where-Object {
        [int]$_.version -gt $ExpectedTargetVersion
    })
    if ($future.Count -gt 0) {
        throw 'Profile family contains forbidden v33+ successors.'
    }
    $targetSlots = @($versions | Where-Object {
        [int]$_.version -eq $ExpectedTargetVersion
    })
    if ($targetSlots.Count -gt 1) {
        throw 'More than one profile occupies the v32 slot.'
    }
    if ($targetSlots.Count -eq 0) { return $null }
    if ([string]$targetSlots[0].availabilityStatus -ne 'PUBLISHED') {
        throw 'The v32 slot exists but is not a published exact target.'
    }
    $detail = (Invoke-Api -Method GET -Path (
        "/api/v1/projects/$ProjectId/push-evaluation-profile-families/" +
        "$ProfileFamilyId/versions/$ExpectedTargetVersion"
    )).Body
    if ([int]$detail.version.version -ne $ExpectedTargetVersion -or
        (Get-CanonicalJson $detail.form) -ne
            (Get-CanonicalJson $TargetForm)) {
        throw 'Published v32 exists but differs from the exact current-head target.'
    }
    return $detail
}

function Assert-PublicationWindow {
    param(
        [Parameter(Mandatory)]$TargetForm,
        [Parameter(Mandatory)][string]$ExpectedCatalogDigest
    )
    $latestCatalog = Get-ActiveProductionCatalog
    if ((Get-CatalogDigest $latestCatalog) -ne $ExpectedCatalogDigest) {
        throw 'Production evaluator heads changed while preparing the draft.'
    }
    Assert-TargetForm $sourceForm $TargetForm $latestCatalog
    $appearedTarget = Find-ExistingTargetVersion $TargetForm
    if ($null -ne $appearedTarget) {
        throw 'An exact v32 appeared while preparing the draft; rerun to reuse it.'
    }
    $latestSource = (Invoke-Api -Method GET -Path (
        "/api/v1/projects/$ProjectId/push-evaluation-profile-families/" +
        "$ProfileFamilyId/versions/$SourceVersion"
    )).Body
    if ([string]$latestSource.version.profileId -ne $SourceProfileId -or
        -not [bool]$latestSource.version.defaultProfile -or
        [string]$latestSource.formFingerprint -ne
            $ExpectedSourceApiFormFingerprint -or
        (Get-Sha256 (Get-CanonicalJson $latestSource.form)) -ne
            $ExpectedSourceFormDigest) {
        throw 'Source v31 changed or stopped being default before publication.'
    }
}

function Write-Evidence {
    param(
        [Parameter(Mandatory)]$Evidence
    )
    New-Item -ItemType Directory -Force -Path (
        Split-Path -Parent $EvidencePath
    ) | Out-Null
    [IO.File]::WriteAllText(
        $EvidencePath,
        ($Evidence | ConvertTo-Json -Depth 30),
        $utf8
    )
}

try {
    $secretsDirectory = Join-Path $repoRoot '.secrets'
    if (-not (Test-Path -LiteralPath $secretsDirectory -PathType Container) -or
        -not (Test-Path -LiteralPath $passwordPath -PathType Leaf)) {
        throw 'The fixed .secrets credential file does not exist.'
    }
    $resolvedSecretsDirectory = [IO.Path]::GetFullPath(
        (Resolve-Path -LiteralPath $secretsDirectory).Path
    ).TrimEnd([IO.Path]::DirectorySeparatorChar) +
        [IO.Path]::DirectorySeparatorChar
    $resolvedPasswordPath = [IO.Path]::GetFullPath(
        (Resolve-Path -LiteralPath $passwordPath).Path
    )
    if (-not $resolvedPasswordPath.StartsWith(
        $resolvedSecretsDirectory,
        [StringComparison]::OrdinalIgnoreCase
    )) {
        throw 'The authentication credential must resolve inside .secrets.'
    }

    $null = & curl.exe --silent --show-error --output NUL `
        --cookie-jar $cookieJar `
        ($BaseUrl.TrimEnd('/') + '/api/v1/auth/me')
    if ($LASTEXITCODE -ne 0) { throw 'Could not initialize authentication.' }
    $password = [IO.File]::ReadAllText($resolvedPasswordPath)
    try {
        $login = Invoke-Api -Method POST -Path '/api/v1/auth/login' `
            -Payload ([ordered]@{
                username = $Username
                password = $password
            }) -SensitivePayload
    } finally {
        $password = $null
    }
    if ([string]$login.Body.user.username -ne $Username) {
        throw 'Unexpected authenticated user.'
    }

    $productionCatalog = Get-ActiveProductionCatalog
    $catalogDigest = Get-CatalogDigest $productionCatalog
    $sourceDetail = (Invoke-Api -Method GET -Path (
        "/api/v1/projects/$ProjectId/push-evaluation-profile-families/" +
        "$ProfileFamilyId/versions/$SourceVersion"
    )).Body
    if ([string]$sourceDetail.version.profileFamilyId -ne $ProfileFamilyId -or
        [string]$sourceDetail.version.profileId -ne $SourceProfileId -or
        [int]$sourceDetail.version.version -ne $SourceVersion -or
        [string]$sourceDetail.version.availabilityStatus -ne 'PUBLISHED') {
        throw 'The configured source is not the immutable published v31 profile.'
    }
    $sourceForm = $sourceDetail.form
    Assert-SourceForm $sourceForm $productionCatalog
    if ([string]$sourceDetail.formFingerprint -ne
        $ExpectedSourceApiFormFingerprint) {
        throw ('Source v31 API form fingerprint differs from the pinned ' +
            'API fingerprint.')
    }
    $sourceSnapshotDigest = [string]$sourceDetail.formFingerprint
    $target = New-TargetForm $sourceForm $productionCatalog
    Assert-ExactReplacementContract @($target.Changes)
    Assert-TargetForm $sourceForm $target.Form $productionCatalog
    $sourceDigest = Get-Sha256 (Get-CanonicalJson $sourceForm)
    $targetDigest = Get-Sha256 (Get-CanonicalJson $target.Form)
    $existing = Find-ExistingTargetVersion $target.Form
    if ($null -eq $existing -and
        -not [bool]$sourceDetail.version.defaultProfile) {
        throw 'Source v31 is no longer default and no exact v32 exists.'
    }
    if ($null -ne $existing -and
        -not [bool]$existing.version.defaultProfile) {
        throw ('Exact v32 exists but is not default; the atomic successor ' +
            'contract refuses a standalone default mutation.')
    }

    if (-not $Publish) {
        [pscustomobject][ordered]@{
            mode = 'REMOTE_VALIDATION'
            mutationPerformed = $false
            status = if ($null -eq $existing) {
                'READY_TO_PUBLISH'
            } else {
                'TARGET_ALREADY_PUBLISHED'
            }
            mutationRequired = if ($null -eq $existing) {
                'CREATE_VALIDATE_ATOMIC_PUBLISH_AND_MAKE_DEFAULT'
            } else {
                'NONE'
            }
            sourceProfileId = $SourceProfileId
            sourceVersion = $SourceVersion
            targetVersion = $ExpectedTargetVersion
            existingTargetProfileId = if ($null -eq $existing) {
                $null
            } else {
                [string]$existing.version.profileId
            }
            bindings = $ExpectedBindingCount
            formulaWeights = $ExpectedFormulaWeightCount
            changedBindings = $ExpectedChangedBindingCount
            changedFormulaWeights = $ExpectedChangedFormulaWeightCount
            changedVersionFields = $ExpectedChangedVersionFieldCount
            sourceFormDigest = $sourceDigest
            targetFormDigest = $targetDigest
            productionCatalogDigest = $catalogDigest
            changes = $target.Changes
        } | ConvertTo-Json -Depth 20
        exit 0
    }

    $keyMaterial = @(
        $ProjectId,
        $ProfileFamilyId,
        $SourceProfileId,
        $SourceVersion,
        $ExpectedTargetVersion,
        $sourceDigest,
        $targetDigest,
        $catalogDigest,
        $ReleaseKey
    ) -join '|'
    $key = 'publish-current-head-successor-' +
        (Get-Sha256 $keyMaterial)
    $reusedPublication = $null -ne $existing
    $atomicPublicationPerformed = $false
    if ($null -eq $existing) {
        $draft = Invoke-Api -Method POST -Path (
            "/api/v1/projects/$ProjectId/" +
            "push-evaluation-profile-families/$ProfileFamilyId/" +
            "versions/$SourceVersion/drafts"
        ) -Headers @{ 'Idempotency-Key' = "$key-draft" } `
            -ExpectedStatus @(201)
        if ([string]$draft.Body.profileFamilyId -ne $ProfileFamilyId -or
            [string]$draft.Body.status -ne 'DRAFT') {
            throw 'The idempotent resource is not an active family draft.'
        }
        if ([string]::IsNullOrWhiteSpace([string]$draft.Etag)) {
            throw 'The idempotent draft response has no ETag.'
        }
        $draftPath = "/api/v1/projects/$ProjectId/" +
            "push-evaluation-profile-drafts/$($draft.Body.id)"
        $draftJson = Get-CanonicalJson $draft.Body.form
        if ($draftJson -eq (Get-CanonicalJson $sourceForm)) {
            $working = Invoke-Api -Method PATCH -Path $draftPath `
                -Headers @{ 'If-Match' = $draft.Etag } `
                -Payload @{ form = $target.Form }
        } elseif ($draftJson -eq (Get-CanonicalJson $target.Form)) {
            $working = $draft
        } else {
            throw 'The idempotent draft differs from source and exact target.'
        }
        Assert-TargetForm $sourceForm $working.Body.form $productionCatalog
        if ([string]::IsNullOrWhiteSpace([string]$working.Etag)) {
            throw 'The exact working draft response has no ETag.'
        }
        if ([string]$working.Body.validationState -eq 'VALID') {
            $validated = $working
        } else {
            $validated = Invoke-Api -Method POST `
                -Path "$draftPath/validate" -Headers @{
                    'If-Match' = $working.Etag
                    'Idempotency-Key' =
                        "$key-validate-$($working.Body.revision)"
                }
        }
        if ([string]$validated.Body.validationState -ne 'VALID') {
            throw ('Profile validation failed: ' + (
                @($validated.Body.validationIssues) |
                    ConvertTo-Json -Depth 20 -Compress
            ))
        }
        if ([string]::IsNullOrWhiteSpace([string]$validated.Etag)) {
            throw 'The validated draft response has no ETag.'
        }
        Assert-PublicationWindow $target.Form $catalogDigest
        $atomicRequest = [ordered]@{
            expectedSourceProfileId = $SourceProfileId
            expectedSourceVersion = $SourceVersion
            expectedSourceSnapshotDigest = $sourceSnapshotDigest
            expectedSourceDefault = $true
            expectedTargetVersion = $ExpectedTargetVersion
            expectedActiveEvaluatorCount = $ExpectedBindingCount
            expectedActiveEvaluatorCatalogDigest = $catalogDigest
            expectedActiveEvaluatorHeads = @(
                Get-CatalogHeadRows $productionCatalog
            )
        }
        $published = Invoke-Api -Method POST -Path (
            "$draftPath/publish-exact-successor-and-make-default"
        ) -Payload $atomicRequest `
            -Headers @{
                'If-Match' = $validated.Etag
                'Idempotency-Key' = "$key-atomic-publish-default"
            }
        $atomicPublicationPerformed = $true
        $targetVersion = [int]$published.Body.version
        $targetProfileId = [string]$published.Body.profileId
    } else {
        Assert-TargetForm $sourceForm $existing.form $productionCatalog
        $targetVersion = [int]$existing.version.version
        $targetProfileId = [string]$existing.version.profileId
    }
    if ($targetVersion -ne $ExpectedTargetVersion) {
        throw 'Publication must create or reuse exactly profile v32.'
    }

    $postCatalog = Get-ActiveProductionCatalog
    $postCatalogDigest = Get-CatalogDigest $postCatalog
    if ($postCatalogDigest -ne $catalogDigest) {
        throw 'Production evaluator heads changed during profile publication.'
    }
    $stored = (Invoke-Api -Method GET -Path (
        "/api/v1/projects/$ProjectId/push-evaluation-profile-families/" +
        "$ProfileFamilyId/versions/$targetVersion"
    )).Body
    Assert-TargetForm $sourceForm $stored.form $postCatalog
    if ([int]$stored.version.version -ne $ExpectedTargetVersion -or
        [string]$stored.version.profileId -ne $targetProfileId -or
        -not [bool]$stored.version.defaultProfile -or
        ($atomicPublicationPerformed -and
            -not [bool]$published.Body.defaultProfile) -or
        (Get-Sha256 (Get-CanonicalJson $stored.form)) -ne $targetDigest) {
        throw 'Atomic published/default v32 verification failed.'
    }
    $postCheck = Find-ExistingTargetVersion $target.Form
    if ($null -eq $postCheck -or
        [int]$postCheck.version.version -ne $ExpectedTargetVersion -or
        [string]$postCheck.version.profileId -ne $targetProfileId -or
        -not [bool]$postCheck.version.defaultProfile) {
        throw 'Post-publication exact v32 verification failed.'
    }

    $evidence = [ordered]@{
        evidenceVersion = 'push-current-head-successor-profile-v32-publication-v1'
        publishedAt = [DateTimeOffset]::UtcNow.ToString('O')
        projectId = $ProjectId
        profileFamilyId = $ProfileFamilyId
        sourceProfileId = $SourceProfileId
        sourceVersion = $SourceVersion
        expectedSourceFormDigest = $ExpectedSourceFormDigest
        expectedSourceApiFormFingerprint = $ExpectedSourceApiFormFingerprint
        sourceSnapshotDigest = $sourceSnapshotDigest
        sourceFormDigest = $sourceDigest
        profileId = $targetProfileId
        profileVersion = $targetVersion
        defaultProfile = [bool]$stored.version.defaultProfile
        reusedExistingPublication = $reusedPublication
        atomicPublicationPerformed = $atomicPublicationPerformed
        bindingCount = $ExpectedBindingCount
        formulaWeightCount = $ExpectedFormulaWeightCount
        changedBindingCount = $ExpectedChangedBindingCount
        changedFormulaWeightCount = $ExpectedChangedFormulaWeightCount
        changedVersionFieldCount = $ExpectedChangedVersionFieldCount
        productionCatalogDigest = $catalogDigest
        targetFormDigest = $targetDigest
        changedVersionFields = $target.Changes
    }
    Write-Evidence $evidence
    $evidence | ConvertTo-Json -Depth 20
} finally {
    foreach ($temporary in $temporaryFiles) {
        Remove-Item -LiteralPath $temporary -ErrorAction SilentlyContinue
    }
    Remove-Item -LiteralPath $cookieJar -ErrorAction SilentlyContinue
}
