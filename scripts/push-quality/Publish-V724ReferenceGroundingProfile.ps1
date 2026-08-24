[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$ProjectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a',
    [string]$ProfileFamilyId = '482d83a2-e34d-4198-abd0-77c37581a41c',
    [string]$SourceProfileId = 'f4ac41ed-1ece-476b-8388-eb2ac84d4ba3',
    [int]$SourceVersion = 28,
    [string]$Username = 'pcqg-e2e-admin',
    [string]$PasswordFile = '',
    [string]$EvidencePath = '',
    [string]$ReleaseKey = 'v722-v724-production-successors',
    [string]$ExistingDraftId = '',
    [switch]$ValidateRemote,
    [switch]$Publish
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ($ValidateRemote -and $Publish) {
    throw 'Choose either -ValidateRemote or -Publish.'
}

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
if ([string]::IsNullOrWhiteSpace($PasswordFile)) {
    $PasswordFile = Join-Path $repoRoot `
        '.secrets\push-quality-e2e-admin-password'
}
if ([string]::IsNullOrWhiteSpace($EvidencePath)) {
    $EvidencePath = Join-Path $repoRoot `
        'artifacts\evidence\evaluator-llm-audit-20260829\profile-v724-successor-publication.json'
}

$ExpectedBindingCount = 95
$ExpectedFormulaWeightCount = 93
$ExpectedChangedBindingCount = 8
$ExpectedChangedFormulaWeightCount = 6
$ExpectedChangedVersionFieldCount = 14
$SuccessorSpecifications = @(
    [pscustomobject][ordered]@{
        EvaluatorCode = 'INSIGHT_RUSSIAN_COLLOCATION'
        SourceVersion = 10
        ProductionVersion = 11
        FormulaWeightExpected = $true
    },
    [pscustomobject][ordered]@{
        EvaluatorCode = 'INSIGHT_RUSSIAN_GOVERNMENT'
        SourceVersion = 10
        ProductionVersion = 11
        FormulaWeightExpected = $true
    },
    [pscustomobject][ordered]@{
        EvaluatorCode = 'TOV_HEALTH_CLAIM_GROUNDING'
        SourceVersion = 1
        ProductionVersion = 2
        FormulaWeightExpected = $true
    },
    [pscustomobject][ordered]@{
        EvaluatorCode = 'TOV_INSIGHT_UTILIZATION'
        SourceVersion = 8
        ProductionVersion = 9
        FormulaWeightExpected = $false
    },
    [pscustomobject][ordered]@{
        EvaluatorCode = 'TOV_PERSONALIZATION_CONFIDENCE'
        SourceVersion = 13
        ProductionVersion = 14
        FormulaWeightExpected = $true
    },
    [pscustomobject][ordered]@{
        EvaluatorCode = 'TOV_PRODUCT_PROPERTY_GROUNDING'
        SourceVersion = 1
        ProductionVersion = 2
        FormulaWeightExpected = $true
    },
    [pscustomobject][ordered]@{
        EvaluatorCode = 'TOV_PRODUCT_SCENARIO_FIT'
        SourceVersion = 7
        ProductionVersion = 8
        FormulaWeightExpected = $false
    },
    [pscustomobject][ordered]@{
        EvaluatorCode = 'TOV_SENSITIVE_INFERENCE_DISCLOSURE'
        SourceVersion = 12
        ProductionVersion = 13
        FormulaWeightExpected = $true
    }
)

function Assert-StaticContract {
    $codes = @(
        $SuccessorSpecifications |
            ForEach-Object { [string]$_.EvaluatorCode }
    )
    if ($SuccessorSpecifications.Count -ne $ExpectedChangedBindingCount -or
        @($codes | Select-Object -Unique).Count -ne $codes.Count) {
        throw 'The successor evaluator set must contain eight unique codes.'
    }
    $scored = @($SuccessorSpecifications | Where-Object {
        [bool]$_.FormulaWeightExpected
    })
    if ($scored.Count -ne $ExpectedChangedFormulaWeightCount -or
        $ExpectedBindingCount - $ExpectedFormulaWeightCount -ne 2) {
        throw 'The v28 binding/formula cardinality contract is invalid.'
    }
    if ($ExpectedChangedBindingCount +
            $ExpectedChangedFormulaWeightCount -ne
            $ExpectedChangedVersionFieldCount) {
        throw 'The exact changed-field cardinality contract is invalid.'
    }
    foreach ($specification in $SuccessorSpecifications) {
        if ([int]$specification.ProductionVersion -ne
                [int]$specification.SourceVersion + 1) {
            throw "Unexpected successor version for $($specification.EvaluatorCode)."
        }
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
        sourceProfileId = $SourceProfileId
        sourceVersion = $SourceVersion
        expectedBindings = $ExpectedBindingCount
        expectedFormulaWeights = $ExpectedFormulaWeightCount
        expectedChangedBindings = $ExpectedChangedBindingCount
        expectedChangedFormulaWeights = $ExpectedChangedFormulaWeightCount
        expectedChangedVersionFields = $ExpectedChangedVersionFieldCount
        replacements = @($SuccessorSpecifications)
    } | ConvertTo-Json -Depth 10
    exit 0
}

$utf8 = New-Object System.Text.UTF8Encoding($false)
$httpRoot = Join-Path $repoRoot `
    '.codex-tmp\publish-v724-reference-grounding-profile'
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
        $arguments += @(
            '--data-binary', ('@' + $requestPath.Replace('\', '/'))
        )
    }
    foreach ($header in $Headers.GetEnumerator()) {
        $headerLines.Add($header.Key + ': ' + $header.Value)
    }
    [IO.File]::WriteAllLines($requestHeaderPath, $headerLines, $utf8)
    $arguments += @(
        '--header', ('@' + $requestHeaderPath.Replace('\', '/'))
    )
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
        throw "Expected $ExpectedBindingCount active evaluators."
    }
    $map = @{}
    foreach ($item in $items) {
        $code = [string]$item.evaluatorCode
        $versionId = [string]$item.versionRef.evaluatorVersionId
        if ([string]::IsNullOrWhiteSpace($code) -or
            [string]::IsNullOrWhiteSpace($versionId) -or
            $map.ContainsKey($code)) {
            throw 'The active evaluator catalog is incomplete or duplicated.'
        }
        $map[$code] = [pscustomobject]@{
            EvaluatorVersionId = $versionId
            PolicyVersion = [string]$item.versionRef.policyVersion
        }
    }
    return $map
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
    $bindings = @($Form.evaluatorBindings)
    $bindingCodes = @($bindings | ForEach-Object {
        [string]$_.evaluatorCode
    } | Sort-Object)
    $productionCodes = @($ProductionCatalog.Keys | Sort-Object)
    if (($bindingCodes -join "`n") -ne ($productionCodes -join "`n")) {
        throw 'The source profile is not the exact active evaluator set.'
    }
    $successorCodes = @($SuccessorSpecifications | ForEach-Object {
        [string]$_.EvaluatorCode
    })
    foreach ($binding in $bindings) {
        $code = [string]$binding.evaluatorCode
        if ($successorCodes -notcontains $code -and
            [string]$binding.evaluatorVersionId -ne
                [string]$ProductionCatalog[$code].EvaluatorVersionId) {
            throw "Non-successor binding $code is not at production."
        }
    }
    foreach ($specification in $SuccessorSpecifications) {
        $code = [string]$specification.EvaluatorCode
        $binding = Get-ExactItem -Items $bindings -Predicate {
            [string]$_.evaluatorCode -eq $code
        } -Description "source binding for $code"
        $weights = @($Form.scoreFormula.evaluatorWeights | Where-Object {
            [string]$_.evaluatorCode -eq $code
        })
        $expectedWeightCount = if (
            [bool]$specification.FormulaWeightExpected
        ) { 1 } else { 0 }
        if ($weights.Count -ne $expectedWeightCount) {
            throw "Unexpected source formula cardinality for $code."
        }
        if ([string]$binding.evaluatorVersionId -eq
            [string]$ProductionCatalog[$code].EvaluatorVersionId) {
            throw "Source profile already pins the production successor for $code."
        }
    }
}

function New-TargetForm {
    param(
        [Parameter(Mandatory)]$SourceForm,
        [Parameter(Mandatory)][hashtable]$ProductionCatalog
    )
    $target = Clone-Json $SourceForm
    $changes = New-Object System.Collections.Generic.List[object]
    foreach ($specification in $SuccessorSpecifications) {
        $code = [string]$specification.EvaluatorCode
        $targetId = [string]$ProductionCatalog[$code].EvaluatorVersionId
        $binding = Get-ExactItem -Items @($target.evaluatorBindings) `
            -Predicate {
                [string]$_.evaluatorCode -eq $code
            } -Description "target binding for $code"
        $beforeBindingId = [string]$binding.evaluatorVersionId
        $binding.evaluatorVersionId = $targetId
        $changes.Add([pscustomobject][ordered]@{
            evaluatorCode = $code
            location = 'evaluatorBindings'
            before = $beforeBindingId
            after = $targetId
        })
        $weights = @($target.scoreFormula.evaluatorWeights |
            Where-Object { [string]$_.evaluatorCode -eq $code })
        if ([bool]$specification.FormulaWeightExpected) {
            if ($weights.Count -ne 1) {
                throw "Expected one target formula weight for $code."
            }
            $beforeWeightId = [string]$weights[0].evaluatorVersionId
            $weights[0].evaluatorVersionId = $targetId
            $changes.Add([pscustomobject][ordered]@{
                evaluatorCode = $code
                location = 'scoreFormula.evaluatorWeights'
                before = $beforeWeightId
                after = $targetId
            })
        } elseif ($weights.Count -ne 0) {
            throw "$code must remain excluded from the numeric formula."
        }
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
    $bindings = @($TargetForm.evaluatorBindings)
    $bindingCodes = @($bindings | ForEach-Object {
        [string]$_.evaluatorCode
    } | Sort-Object)
    $productionCodes = @($ProductionCatalog.Keys | Sort-Object)
    if (($bindingCodes -join "`n") -ne ($productionCodes -join "`n")) {
        throw 'The target profile is not the exact active evaluator set.'
    }
    foreach ($binding in $bindings) {
        $code = [string]$binding.evaluatorCode
        if ([string]$binding.evaluatorVersionId -ne
            [string]$ProductionCatalog[$code].EvaluatorVersionId) {
            throw "Target binding $code is not at production."
        }
    }
    $expected = New-TargetForm $SourceForm $ProductionCatalog
    if ((Get-CanonicalJson $TargetForm) -ne
        (Get-CanonicalJson $expected.Form)) {
        throw 'The target profile changes more than the exact allowed version fields.'
    }
}

function Assert-ExactEvaluatorVersions {
    param(
        [Parameter(Mandatory)]$SourceForm,
        [Parameter(Mandatory)][hashtable]$ProductionCatalog
    )
    foreach ($specification in $SuccessorSpecifications) {
        $code = [string]$specification.EvaluatorCode
        $sourceBinding = Get-ExactItem `
            -Items @($SourceForm.evaluatorBindings) -Predicate {
                [string]$_.evaluatorCode -eq $code
            } -Description "source binding for $code"
        $sourceDetail = (Invoke-Api -Method GET -Path (
            "/api/v1/projects/$ProjectId/push-evaluators/$code/versions/" +
            [string]$sourceBinding.evaluatorVersionId
        )).Body
        $expectedSourcePolicyVersion = 'stored-evaluator-version-' +
            [int]$specification.SourceVersion
        if ([string]$sourceDetail.summary.versionRef.policyVersion -ne
                $expectedSourcePolicyVersion -or
            [string]$sourceDetail.summary.versionRef.evaluatorVersionId -ne
                [string]$sourceBinding.evaluatorVersionId) {
            throw "$code source is not version $($specification.SourceVersion)."
        }
        $expectedProductionPolicyVersion = 'stored-evaluator-version-' +
            [int]$specification.ProductionVersion
        if ([string]$ProductionCatalog[$code].PolicyVersion -ne
            $expectedProductionPolicyVersion) {
            throw "$code production is not version $($specification.ProductionVersion)."
        }
    }
}

function Find-ExistingTargetVersion {
    param(
        [Parameter(Mandatory)]$TargetForm
    )
    $versions = @((Invoke-Api -Method GET -Path (
        "/api/v1/projects/$ProjectId/push-evaluation-profile-families/" +
        "$ProfileFamilyId/versions?limit=200&offset=0"
    )).Body)
    $matches = New-Object System.Collections.Generic.List[object]
    $targetJson = Get-CanonicalJson $TargetForm
    foreach ($version in @($versions | Where-Object {
        [int]$_.version -gt $SourceVersion -and
        [string]$_.availabilityStatus -eq 'PUBLISHED'
    })) {
        $detail = (Invoke-Api -Method GET -Path (
            "/api/v1/projects/$ProjectId/push-evaluation-profile-families/" +
            "$ProfileFamilyId/versions/$($version.version)"
        )).Body
        if ((Get-CanonicalJson $detail.form) -eq $targetJson) {
            $matches.Add($detail)
        }
    }
    if ($matches.Count -gt 1) {
        throw 'More than one exact production successor profile already exists.'
    }
    if ($matches.Count -eq 0) { return $null }
    return $matches[0]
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
    if (-not (Test-Path -LiteralPath $PasswordFile)) {
        throw "Password file does not exist: $PasswordFile"
    }
    $null = & curl.exe --silent --show-error --output NUL `
        --cookie-jar $cookieJar ($BaseUrl.TrimEnd('/') + '/login')
    if ($LASTEXITCODE -ne 0) { throw 'Could not initialize authentication.' }
    $password = [IO.File]::ReadAllText((Resolve-Path $PasswordFile))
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
        throw 'Unexpected authenticated user.'
    }

    $productionCatalog = Get-ActiveProductionCatalog
    $sourceDetail = (Invoke-Api -Method GET -Path (
        "/api/v1/projects/$ProjectId/push-evaluation-profile-families/" +
        "$ProfileFamilyId/versions/$SourceVersion"
    )).Body
    if ([string]$sourceDetail.version.profileFamilyId -ne $ProfileFamilyId -or
        [string]$sourceDetail.version.profileId -ne $SourceProfileId -or
        [int]$sourceDetail.version.version -ne $SourceVersion -or
        [string]$sourceDetail.version.availabilityStatus -ne 'PUBLISHED') {
        throw 'The configured source is not the immutable published v28 profile.'
    }
    $sourceForm = $sourceDetail.form
    Assert-SourceForm $sourceForm $productionCatalog
    Assert-ExactEvaluatorVersions $sourceForm $productionCatalog
    $target = New-TargetForm $sourceForm $productionCatalog
    Assert-TargetForm $sourceForm $target.Form $productionCatalog
    if ($target.Changes.Count -ne $ExpectedChangedVersionFieldCount) {
        throw 'The production successor must change exactly fourteen version fields.'
    }
    $sourceDigest = Get-Sha256 (Get-CanonicalJson $sourceForm)
    $targetDigest = Get-Sha256 (Get-CanonicalJson $target.Form)
    $existing = Find-ExistingTargetVersion $target.Form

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
                'CREATE_VALIDATE_PUBLISH_MAKE_DEFAULT'
            } elseif ([bool]$existing.version.defaultProfile) {
                'NONE'
            } else {
                'MAKE_DEFAULT'
            }
            sourceVersion = $SourceVersion
            existingTargetVersion = if ($null -eq $existing) {
                $null
            } else {
                [int]$existing.version.version
            }
            bindings = $ExpectedBindingCount
            formulaWeights = $ExpectedFormulaWeightCount
            changedBindings = $ExpectedChangedBindingCount
            changedFormulaWeights = $ExpectedChangedFormulaWeightCount
            changedVersionFields = $ExpectedChangedVersionFieldCount
            sourceFormDigest = $sourceDigest
            targetFormDigest = $targetDigest
            changes = $target.Changes
        } | ConvertTo-Json -Depth 20
        exit 0
    }

    $keyMaterial = @(
        $ProjectId,
        $ProfileFamilyId,
        $SourceVersion,
        $SourceProfileId,
        $sourceDigest,
        $targetDigest,
        $ReleaseKey
    ) -join '|'
    $key = 'publish-v722-v724-production-successors-' +
        (Get-Sha256 $keyMaterial)
    $reusedPublication = $null -ne $existing
    if ($null -eq $existing) {
        if (-not [bool]$sourceDetail.version.defaultProfile) {
            throw 'Source v28 is no longer default and no exact successor exists.'
        }
        $reusingDraft = -not [string]::IsNullOrWhiteSpace($ExistingDraftId)
        if ($reusingDraft) {
            try {
                $draftGuid = [Guid]::Parse($ExistingDraftId)
            } catch {
                throw "ExistingDraftId is not a UUID: $ExistingDraftId"
            }
            $draft = Invoke-Api -Method GET -Path (
                "/api/v1/projects/$ProjectId/" +
                "push-evaluation-profile-drafts/$draftGuid"
            )
        } else {
            $draft = Invoke-Api -Method POST -Path (
                "/api/v1/projects/$ProjectId/" +
                "push-evaluation-profile-families/$ProfileFamilyId/" +
                "versions/$SourceVersion/drafts"
            ) -Headers @{ 'Idempotency-Key' = "$key-draft" } `
                -ExpectedStatus @(201)
        }
        if ([string]$draft.Body.profileFamilyId -ne $ProfileFamilyId -or
            [string]$draft.Body.status -ne 'DRAFT') {
            throw 'The reusable resource is not an active draft in the source family.'
        }
        $draftPath = "/api/v1/projects/$ProjectId/" +
            "push-evaluation-profile-drafts/$($draft.Body.id)"
        $draftJson = Get-CanonicalJson $draft.Body.form
        if ($draftJson -eq (Get-CanonicalJson $sourceForm)) {
            $patched = Invoke-Api -Method PATCH -Path $draftPath `
                -Headers @{ 'If-Match' = $draft.Etag } `
                -Payload @{ form = $target.Form }
            $working = $patched
        } elseif ($draftJson -eq (Get-CanonicalJson $target.Form)) {
            $working = $draft
        } else {
            throw 'The reusable draft differs from both source and exact target.'
        }
        Assert-TargetForm $sourceForm $working.Body.form $productionCatalog
        if ([string]$working.Body.validationState -eq 'VALID') {
            $validated = $working
        } else {
            $validated = Invoke-Api -Method POST `
                -Path "$draftPath/validate" -Headers @{
                    'If-Match' = $working.Etag
                    'Idempotency-Key' = "$key-validate-$($working.Body.revision)"
                }
        }
        if ([string]$validated.Body.validationState -ne 'VALID') {
            throw ('Profile validation failed: ' + (
                @($validated.Body.validationIssues) |
                    ConvertTo-Json -Depth 20 -Compress
            ))
        }
        $published = Invoke-Api -Method POST -Path "$draftPath/publish" `
            -Headers @{
                'If-Match' = $validated.Etag
                'Idempotency-Key' = "$key-publish"
            }
        $targetVersion = [int]$published.Body.version
        $targetProfileId = [string]$published.Body.profileId
    } else {
        Assert-TargetForm $sourceForm $existing.form $productionCatalog
        $targetVersion = [int]$existing.version.version
        $targetProfileId = [string]$existing.version.profileId
    }

    $defaultSelectionPerformed = $false
    $default = $null
    if ($null -eq $existing -or
        -not [bool]$existing.version.defaultProfile) {
        $default = Invoke-Api -Method POST -Path (
            "/api/v1/projects/$ProjectId/push-evaluation-profile-families/" +
            "$ProfileFamilyId/versions/$targetVersion/make-default"
        ) -Headers @{ 'Idempotency-Key' = "$key-default-$targetVersion" }
        $defaultSelectionPerformed = $true
    }
    $stored = (Invoke-Api -Method GET -Path (
        "/api/v1/projects/$ProjectId/push-evaluation-profile-families/" +
        "$ProfileFamilyId/versions/$targetVersion"
    )).Body
    Assert-TargetForm $sourceForm $stored.form $productionCatalog
    if ([string]$stored.version.profileId -ne $targetProfileId -or
        -not [bool]$stored.version.defaultProfile -or
        ($defaultSelectionPerformed -and
            -not [bool]$default.Body.defaultProfile)) {
        throw 'Published successor verification or default selection failed.'
    }

    $evidence = [ordered]@{
        evidenceVersion = 'push-v722-v724-profile-publication-v2'
        publishedAt = [DateTimeOffset]::UtcNow.ToString('O')
        projectId = $ProjectId
        profileFamilyId = $ProfileFamilyId
        sourceProfileId = $SourceProfileId
        sourceVersion = $SourceVersion
        profileId = $targetProfileId
        profileVersion = $targetVersion
        defaultProfile = [bool]$stored.version.defaultProfile
        reusedExistingPublication = $reusedPublication
        defaultSelectionPerformed = $defaultSelectionPerformed
        bindingCount = $ExpectedBindingCount
        formulaWeightCount = $ExpectedFormulaWeightCount
        sourceFormDigest = $sourceDigest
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
