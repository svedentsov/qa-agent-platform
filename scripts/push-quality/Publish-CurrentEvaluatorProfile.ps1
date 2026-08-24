[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$ProjectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a',
    [string]$ProfileFamilyId = '482d83a2-e34d-4198-abd0-77c37581a41c',
    [int]$SourceVersion = 22,
    [string]$PostgresContainer = 'rag-postgres',
    [string]$Username = 'pcqg-e2e-admin',
    [string]$PasswordFile = '',
    [string]$ManifestPath = '',
    [string]$EvidencePath = '',
    [string]$ReleaseKey = 'v721-current-catalog',
    [string]$ExistingDraftId = '',
    [switch]$ReferencePreflight,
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
    $EvidencePath = Join-Path $repoRoot `
        'artifacts\evidence\evaluator-llm-audit-20260829\profile-v721-publication.json'
}

$ExpectedProductionEvaluatorCount = 95
$ExpectedSourceBindingCount = 94
$ExpectedCurrentBindingCount = 95
$ExpectedExactReferenceOwnerCount = 15
$ExpectedExactReferenceMappingCount = 20
$ExpectedExactReferenceEntryCount = 31
$ArchivedHealthEvaluatorCode = 'TOV_HEALTH_FACT_GROUNDING'
$FormulaExcludedEvaluatorCodes = @(
    'TOV_INSIGHT_UTILIZATION',
    'TOV_PRODUCT_SCENARIO_FIT'
)
$HealthReplacementSpecifications = @(
    [pscustomobject][ordered]@{
        EvaluatorCode = 'TOV_PRODUCT_PROPERTY_GROUNDING'
        ReferenceType = 'PRODUCT_CATALOG'
    },
    [pscustomobject][ordered]@{
        EvaluatorCode = 'TOV_HEALTH_CLAIM_GROUNDING'
        ReferenceType = 'LEGAL_REFERENCE'
    }
)
# Adding two positive integer weights in place of one makes the QUALITY group
# total 101. Reduce one existing weight=2 owner by one point, which is the
# smallest possible change that preserves the required group total of 100.
# The broad title/description alignment owner remains represented with weight
# 1 while each narrower health owner receives the archived owner's weight 1.
$WeightRebalanceDonorCode = 'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT'

$utf8 = New-Object System.Text.UTF8Encoding($false)
$httpRoot = Join-Path $repoRoot '.codex-tmp\publish-current-evaluator-profile'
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

function Get-MapKeys($Map) {
    if ($null -eq $Map) { return @() }
    if ($Map -is [Collections.IDictionary]) {
        return @($Map.Keys | ForEach-Object { [string]$_ })
    }
    return @($Map.PSObject.Properties | ForEach-Object { [string]$_.Name })
}

function Get-MapValue($Map, [string]$Key) {
    if ($null -eq $Map) { return $null }
    if ($Map -is [Collections.IDictionary]) {
        if (-not $Map.Contains($Key)) { return $null }
        return $Map[$Key]
    }
    $property = $Map.PSObject.Properties[$Key]
    if ($null -eq $property) { return $null }
    return $property.Value
}

function Clone-Json($Value) {
    return $Value | ConvertTo-Json -Depth 100 -Compress | ConvertFrom-Json
}

$referenceVersionEntryCache = @{}

function Get-PublishedReferenceEntryIds {
    param(
        [Parameter(Mandatory)][string]$ReferenceType,
        [Parameter(Mandatory)][string]$ReferenceVersionId
    )
    $cacheKey = "$ReferenceType/$ReferenceVersionId"
    if (-not $referenceVersionEntryCache.ContainsKey($cacheKey)) {
        $published = Invoke-Api -Method GET -Path (
            "/api/v1/projects/$ProjectId/" +
            "push-project-dictionary-versions/$ReferenceType/" +
            $ReferenceVersionId
        )
        if ([string]$published.Body.id -ne $ReferenceVersionId -or
            [string]$published.Body.type -ne $ReferenceType -or
            [string]$published.Body.status -ne 'PUBLISHED') {
            throw "Pinned project dictionary $cacheKey is not the requested published version."
        }
        $entryIds = @(
            $published.Body.entries | ForEach-Object { [string]$_.entryId }
        )
        if ($entryIds.Count -eq 0) {
            throw "Pinned project dictionary $cacheKey has no entries."
        }
        $referenceVersionEntryCache[$cacheKey] = $entryIds
    }
    return @($referenceVersionEntryCache[$cacheKey])
}

function Set-ManifestExactReferenceEntries {
    param(
        [Parameter(Mandatory)]$Binding,
        $ManifestEntryBindings,
        [Parameter(Mandatory)][bool]$ValidateOnly,
        [Parameter(Mandatory)]$Adjustments
    )
    $properties = if ($null -eq $ManifestEntryBindings) {
        @()
    } else {
        @($ManifestEntryBindings.PSObject.Properties)
    }
    if ($properties.Count -eq 0) { return }

    $code = [string]$Binding.evaluatorCode
    $entries = [ordered]@{}
    foreach ($key in @(Get-MapKeys $Binding.referenceEntryBindings)) {
        $entries[$key] = @(Get-MapValue `
            $Binding.referenceEntryBindings $key)
    }
    foreach ($property in $properties) {
        $referenceType = [string]$property.Name
        $requiredEntryIds = @(
            $property.Value.referenceEntryIds | ForEach-Object { [string]$_ }
        )
        $normalizedRequired = @($requiredEntryIds | Sort-Object -Unique)
        if ($requiredEntryIds.Count -eq 0 -or
            $normalizedRequired.Count -ne $requiredEntryIds.Count -or
            @($requiredEntryIds | Where-Object {
                [string]::IsNullOrWhiteSpace($_)
            }).Count -ne 0) {
            throw "$code manifest exact entries for $referenceType are invalid."
        }
        $pinnedVersionId = [string](Get-MapValue `
            $Binding.referenceBindings $referenceType)
        if ([string]::IsNullOrWhiteSpace($pinnedVersionId)) {
            throw "$code has exact entries for $referenceType but no pinned dictionary version."
        }
        $availableEntryIds = @(
            Get-PublishedReferenceEntryIds `
                -ReferenceType $referenceType `
                -ReferenceVersionId $pinnedVersionId
        )
        $missingEntryIds = @($normalizedRequired | Where-Object {
            $availableEntryIds -notcontains $_
        })
        if ($missingEntryIds.Count -ne 0) {
            throw "$code exact entries are absent from pinned dictionary $referenceType/$pinnedVersionId`: $($missingEntryIds -join ', ')"
        }

        $beforeEntryIds = @(
            @(Get-MapValue $Binding.referenceEntryBindings $referenceType) |
                ForEach-Object { [string]$_ } |
                Sort-Object -Unique
        )
        if (($beforeEntryIds -join "`n") -eq
            ($normalizedRequired -join "`n")) {
            continue
        }
        if ($ValidateOnly) {
            throw "$code exact entries for $referenceType do not match the manifest."
        }
        $entries[$referenceType] = $normalizedRequired
        $Adjustments.Add([pscustomobject][ordered]@{
            evaluatorCode = $code
            referenceType = $referenceType
            referenceVersionId = $pinnedVersionId
            beforeReferenceEntryIds = $beforeEntryIds
            referenceEntryIds = $normalizedRequired
            change = 'RESTORED_REQUIRED_REFERENCE_ENTRIES'
        })
    }
    if (-not $ValidateOnly) {
        $Binding | Add-Member `
            -NotePropertyName referenceEntryBindings `
            -NotePropertyValue (Clone-Json $entries) -Force
    }
}

function Assert-ManifestReferenceSelections {
    param(
        [Parameter(Mandatory)]$Form,
        [Parameter(Mandatory)]$ManifestReferenceBindings
    )
    [int]$ownerCount = 0
    [int]$mappingCount = 0
    [int]$entryCount = 0
    foreach ($binding in @($Form.evaluatorBindings)) {
        $code = [string]$binding.evaluatorCode
        if (-not $ManifestReferenceBindings.ContainsKey($code)) {
            continue
        }
        $expectedProperties = @(
            $ManifestReferenceBindings[$code].PSObject.Properties
        )
        $actualKeys = @(
            Get-MapKeys $binding.referenceEntryBindings | Sort-Object
        )
        $expectedKeys = @(
            $expectedProperties | ForEach-Object { [string]$_.Name } |
                Sort-Object
        )
        if (($actualKeys -join "`n") -ne ($expectedKeys -join "`n")) {
            throw "$code reference entry selector keys do not match the manifest."
        }
        if ($expectedKeys.Count -eq 0) { continue }
        $ownerCount++
        $mappingCount += $expectedKeys.Count
        foreach ($property in $expectedProperties) {
            $expectedIds = @(
                $property.Value.referenceEntryIds |
                    ForEach-Object { [string]$_ } |
                    Sort-Object -Unique
            )
            $actualIds = @(
                @(Get-MapValue `
                    $binding.referenceEntryBindings $property.Name) |
                    ForEach-Object { [string]$_ } |
                    Sort-Object -Unique
            )
            if (($actualIds -join "`n") -ne ($expectedIds -join "`n")) {
                throw "$code exact entries for $($property.Name) do not match the manifest."
            }
            $entryCount += $actualIds.Count
        }
    }
    if ($ownerCount -ne $ExpectedExactReferenceOwnerCount -or
        $mappingCount -ne $ExpectedExactReferenceMappingCount -or
        $entryCount -ne $ExpectedExactReferenceEntryCount) {
        throw "Profile exact reference authority is incomplete: owners=$ownerCount mappings=$mappingCount entries=$entryCount."
    }
}

function Get-ProductionVersion([object]$ProductionVersions, [string]$Code) {
    $value = Get-MapValue $ProductionVersions $Code
    if ($null -eq $value -or [string]::IsNullOrWhiteSpace([string]$value)) {
        throw "Production version is missing for $Code."
    }
    return [string]$value
}

function New-HealthReplacementBinding {
    param(
        [Parameter(Mandatory)]$SourceBinding,
        [Parameter(Mandatory)][string]$EvaluatorCode,
        [Parameter(Mandatory)][string]$EvaluatorVersionId,
        [Parameter(Mandatory)][string]$ReferenceType
    )
    $referenceVersionId = Get-MapValue `
        $SourceBinding.referenceBindings $ReferenceType
    if ($null -eq $referenceVersionId -or
        [string]::IsNullOrWhiteSpace([string]$referenceVersionId)) {
        throw "$ArchivedHealthEvaluatorCode does not bind $ReferenceType."
    }
    $referenceBindings = [ordered]@{}
    $referenceBindings[$ReferenceType] = [string]$referenceVersionId
    $referenceEntryBindings = [ordered]@{}
    $entryIds = Get-MapValue `
        $SourceBinding.referenceEntryBindings $ReferenceType
    if ($null -ne $entryIds -and @($entryIds).Count -gt 0) {
        $referenceEntryBindings[$ReferenceType] = @($entryIds)
    }
    return [pscustomobject][ordered]@{
        evaluatorCode = $EvaluatorCode
        evaluatorVersionId = $EvaluatorVersionId
        referenceBindings = [pscustomobject]$referenceBindings
        referenceEntryBindings = [pscustomobject]$referenceEntryBindings
    }
}

function Get-FormulaSignature($Form) {
    return (@($Form.scoreFormula.evaluatorWeights | ForEach-Object {
        '{0}|{1}|{2}|{3}' -f [string]$_.evaluatorCode, [string]$_.evaluatorVersionId, [string]$_.groupId, [int]$_.weight
    } | Sort-Object) -join "`n")
}

function Get-BindingSignature($Form) {
    return (@($Form.evaluatorBindings | ForEach-Object {
        $binding = $_
        $references = @(
            Get-MapKeys $binding.referenceBindings | Sort-Object |
                ForEach-Object {
                    '{0}={1}' -f $_, [string](Get-MapValue `
                        $binding.referenceBindings $_)
                }
        ) -join ','
        $entrySelections = @(
            Get-MapKeys $binding.referenceEntryBindings | Sort-Object |
                ForEach-Object {
                    $entryIds = @(
                        @(Get-MapValue `
                            $binding.referenceEntryBindings $_) |
                            ForEach-Object { [string]$_ } |
                            Sort-Object
                    ) -join ','
                    '{0}={1}' -f $_, $entryIds
                }
        ) -join ';'
        '{0}|{1}|{2}|{3}' -f `
            [string]$binding.evaluatorCode,
            [string]$binding.evaluatorVersionId,
            $references,
            $entrySelections
    } | Sort-Object) -join "`n")
}

function Get-ProductionVersionSignature($ProductionVersions) {
    return (@(Get-MapKeys $ProductionVersions | Sort-Object |
        ForEach-Object {
            '{0}|{1}' -f $_, [string](Get-MapValue $ProductionVersions $_)
        }) -join "`n")
}

function Assert-SourceVersionIsPublishedDefault($Detail) {
    if ([string]$Detail.version.profileFamilyId -ne $ProfileFamilyId -or
        [int]$Detail.version.version -ne $SourceVersion -or
        [string]$Detail.version.availabilityStatus -ne 'PUBLISHED' -or
        -not [bool]$Detail.version.defaultProfile) {
        throw "Source profile v$SourceVersion is no longer the published default."
    }
}

function Assert-TargetForm {
    param(
        [Parameter(Mandatory)]$Form,
        [Parameter(Mandatory)]$ProductionVersions,
        [Parameter(Mandatory)][int]$ExpectedFormulaWeightCount
    )
    $productionCodes = @(Get-MapKeys $ProductionVersions | Sort-Object)
    $bindings = @($Form.evaluatorBindings)
    $bindingCodes = @(
        $bindings | ForEach-Object { [string]$_.evaluatorCode } | Sort-Object
    )
    if ($bindings.Count -ne $ExpectedProductionEvaluatorCount -or
        ($bindingCodes -join "`n") -ne ($productionCodes -join "`n") -or
        @($bindingCodes | Select-Object -Unique).Count -ne $bindingCodes.Count) {
        throw 'Target profile bindings are not the exact active production evaluator set.'
    }
    foreach ($binding in $bindings) {
        $code = [string]$binding.evaluatorCode
        if ([string]$binding.evaluatorVersionId -ne
            (Get-ProductionVersion $ProductionVersions $code)) {
            throw "Target binding does not pin the production version for $code."
        }
    }
    if ($bindingCodes -contains $ArchivedHealthEvaluatorCode) {
        throw "$ArchivedHealthEvaluatorCode must not remain in the target profile."
    }
    foreach ($specification in $HealthReplacementSpecifications) {
        $binding = @($bindings | Where-Object {
            [string]$_.evaluatorCode -eq [string]$specification.EvaluatorCode
        })
        if ($binding.Count -ne 1) {
            throw "Expected one binding for $($specification.EvaluatorCode)."
        }
        $referenceKeys = @(
            Get-MapKeys $binding[0].referenceBindings | Sort-Object
        )
        $entryKeys = @(
            Get-MapKeys $binding[0].referenceEntryBindings | Sort-Object
        )
        if ($referenceKeys.Count -ne 1 -or
            $referenceKeys[0] -ne [string]$specification.ReferenceType -or
            ($entryKeys.Count -gt 0 -and
                ($entryKeys.Count -ne 1 -or
                    $entryKeys[0] -ne [string]$specification.ReferenceType))) {
            throw "$($specification.EvaluatorCode) has invalid reference bindings."
        }
    }

    $weights = @($Form.scoreFormula.evaluatorWeights)
    $weightCodes = @(
        $weights | ForEach-Object { [string]$_.evaluatorCode } | Sort-Object
    )
    $expectedWeightCodes = @(
        $productionCodes | Where-Object {
            $FormulaExcludedEvaluatorCodes -notcontains [string]$_
        }
    )
    if ($weights.Count -ne $ExpectedFormulaWeightCount -or
        ($weightCodes -join "`n") -ne ($expectedWeightCodes -join "`n") -or
        @($weightCodes | Select-Object -Unique).Count -ne $weightCodes.Count) {
        throw 'Target formula owners are not the exact scored production set.'
    }
    foreach ($weight in $weights) {
        $code = [string]$weight.evaluatorCode
        if ([string]$weight.evaluatorVersionId -ne
            (Get-ProductionVersion $ProductionVersions $code)) {
            throw "Target formula does not pin the production version for $code."
        }
    }
    $groupIds = @(
        $Form.scoreFormula.groups | ForEach-Object { [string]$_.groupId }
    )
    foreach ($groupId in $groupIds) {
        [int]$groupTotal = @(
            $weights | Where-Object { [string]$_.groupId -eq $groupId }
        ) | Measure-Object -Property weight -Sum | Select-Object -ExpandProperty Sum
        if ($groupTotal -ne 100) {
            throw "Formula weights for group $groupId sum to $groupTotal instead of 100."
        }
    }
    $unknownGroups = @($weights | Where-Object {
        $groupIds -notcontains [string]$_.groupId
    })
    if ($unknownGroups.Count -ne 0) {
        throw 'Target formula contains an unknown score group.'
    }
}

function Read-ProductionVersionMap {
    $sql = @"
SELECT jsonb_object_agg(d.evaluator_code, d.production_version_id)
FROM push_evaluator_template_definitions d
JOIN push_evaluator_template_versions v ON v.id = d.production_version_id
WHERE d.lifecycle_state = 'ACTIVE'
  AND d.current_version_id = d.production_version_id;
"@
    $raw = & docker exec $PostgresContainer psql -U user -d ragdb `
        -t -A -P pager=off -v ON_ERROR_STOP=1 -c $sql
    if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace([string]$raw)) {
        throw 'Current production evaluator map is unavailable.'
    }
    $map = ([string]::Join("`n", @($raw)) | ConvertFrom-Json)
    if (@($map.PSObject.Properties).Count -ne $ExpectedProductionEvaluatorCount) {
        $actualCount = @($map.PSObject.Properties).Count
        throw "Expected $ExpectedProductionEvaluatorCount active production evaluators, received $actualCount."
    }
    if ($null -ne (Get-MapValue $map $ArchivedHealthEvaluatorCode)) {
        throw "$ArchivedHealthEvaluatorCode is unexpectedly active."
    }
    foreach ($specification in $HealthReplacementSpecifications) {
        $null = Get-ProductionVersion $map `
            ([string]$specification.EvaluatorCode)
    }
    return $map
}

try {
    if (-not (Test-Path -LiteralPath $PasswordFile)) {
        throw "Password file does not exist: $PasswordFile"
    }
    $productionVersions = Read-ProductionVersionMap
    $manifestReferenceBindings = @{}
    $manifest = Get-Content -LiteralPath $ManifestPath -Raw -Encoding UTF8 |
        ConvertFrom-Json
    foreach ($manifestRow in @($manifest.rows)) {
        $manifestReferenceBindings[[string]$manifestRow.evaluatorCode] =
            $manifestRow.referenceEntryBindings
    }
    $exactManifestCodes = @(
        $manifestReferenceBindings.GetEnumerator() | Where-Object {
            @($_.Value.PSObject.Properties).Count -gt 0
        } | ForEach-Object { [string]$_.Key } | Sort-Object
    )
    [int]$exactManifestMappingCount = (
        $exactManifestCodes | ForEach-Object {
            @($manifestReferenceBindings[$_].PSObject.Properties).Count
        } | Measure-Object -Sum
    ).Sum
    [int]$exactManifestEntryCount = (
        $exactManifestCodes | ForEach-Object {
            $manifestReferenceBindings[$_].PSObject.Properties |
                ForEach-Object {
                    @($_.Value.referenceEntryIds).Count
                }
        } | Measure-Object -Sum
    ).Sum
    if ($exactManifestCodes.Count -ne $ExpectedExactReferenceOwnerCount -or
        $exactManifestMappingCount -ne $ExpectedExactReferenceMappingCount -or
        $exactManifestEntryCount -ne $ExpectedExactReferenceEntryCount) {
        throw "Manifest exact reference authority is incomplete: owners=$($exactManifestCodes.Count) mappings=$exactManifestMappingCount entries=$exactManifestEntryCount."
    }
    if (-not $Publish -and -not $ReferencePreflight) {
        [pscustomobject]@{
            mode = 'VALIDATION_ONLY'
            activeProductionEvaluators = @($productionVersions.PSObject.Properties).Count
            targetBindings = $ExpectedProductionEvaluatorCount
            targetFormulaWeights = (
                $ExpectedProductionEvaluatorCount -
                $FormulaExcludedEvaluatorCodes.Count
            )
            archivedEvaluator = $ArchivedHealthEvaluatorCode
            replacementEvaluators = @(
                $HealthReplacementSpecifications | ForEach-Object {
                    [string]$_.EvaluatorCode
                }
            )
            sourceVersion = $SourceVersion
        } | ConvertTo-Json
        exit 0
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

    $versionPath = (
        "/api/v1/projects/$ProjectId/" +
        "push-evaluation-profile-families/$ProfileFamilyId/versions"
    )
    $sourceBefore = (Invoke-Api -Method GET -Path (
        "$versionPath/$SourceVersion"
    )).Body
    Assert-SourceVersionIsPublishedDefault $sourceBefore

    if ($ReferencePreflight) {
        $preflightForm = Clone-Json $sourceBefore.form
        $preflightAdjustments = New-Object `
            System.Collections.Generic.List[object]
        $sourceBindingCodes = @(
            $preflightForm.evaluatorBindings | ForEach-Object {
                [string]$_.evaluatorCode
            }
        )
        $missingOwners = @($exactManifestCodes | Where-Object {
            $sourceBindingCodes -notcontains $_
        })
        if ($missingOwners.Count -ne 0) {
            throw ('Source profile omits manifest exact owners: ' +
                ($missingOwners -join ', '))
        }
        foreach ($binding in @($preflightForm.evaluatorBindings)) {
            $code = [string]$binding.evaluatorCode
            if (-not $manifestReferenceBindings.ContainsKey($code)) {
                continue
            }
            Set-ManifestExactReferenceEntries `
                -Binding $binding `
                -ManifestEntryBindings $manifestReferenceBindings[$code] `
                -ValidateOnly $false `
                -Adjustments $preflightAdjustments
        }
        foreach ($binding in @($preflightForm.evaluatorBindings)) {
            $code = [string]$binding.evaluatorCode
            if (-not $manifestReferenceBindings.ContainsKey($code)) {
                continue
            }
            Set-ManifestExactReferenceEntries `
                -Binding $binding `
                -ManifestEntryBindings $manifestReferenceBindings[$code] `
                -ValidateOnly $true `
                -Adjustments $preflightAdjustments
        }
        Assert-ManifestReferenceSelections `
            -Form $preflightForm `
            -ManifestReferenceBindings $manifestReferenceBindings
        [pscustomobject][ordered]@{
            mode = 'REFERENCE_PREFLIGHT'
            sourceVersion = $SourceVersion
            exactManifestOwners = $exactManifestCodes.Count
            exactManifestMappings = $exactManifestMappingCount
            exactManifestEntryIds = $exactManifestEntryCount
            restoredSelectorSets = $preflightAdjustments.Count
            validatedPinnedDictionaryVersions =
                $referenceVersionEntryCache.Count
            adjustments = $preflightAdjustments.ToArray()
        } | ConvertTo-Json -Depth 20
        exit 0
    }

    $key = "publish-current-$ProjectId-$ProfileFamilyId-$SourceVersion-$ReleaseKey"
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
        if ([string]$draft.Body.profileFamilyId -ne $ProfileFamilyId -or
            [string]$draft.Body.status -ne 'DRAFT') {
            throw 'The existing draft does not belong to the requested active profile family.'
        }
    } else {
        $draft = Invoke-Api -Method POST -Path (
            "/api/v1/projects/$ProjectId/push-evaluation-profile-families/" +
            "$ProfileFamilyId/versions/$SourceVersion/drafts"
        ) -Headers @{ 'Idempotency-Key' = "$key-draft" } -ExpectedStatus @(201)
    }

    $form = $draft.Body.form
    $changed = New-Object System.Collections.Generic.List[object]
    $weightAdjustments = New-Object System.Collections.Generic.List[object]
    $referenceAdjustments = New-Object System.Collections.Generic.List[object]
    [int]$expectedFormulaWeightCount = (
        $ExpectedProductionEvaluatorCount - $FormulaExcludedEvaluatorCodes.Count
    )
    if ($reusingDraft) {
        Assert-TargetForm $form $productionVersions $expectedFormulaWeightCount
    } else {
        $sourceBindings = @($form.evaluatorBindings)
        if ($sourceBindings.Count -eq $ExpectedCurrentBindingCount) {
            $targetBindings = New-Object System.Collections.Generic.List[object]
            foreach ($binding in $sourceBindings) {
                $code = [string]$binding.evaluatorCode
                $next = Get-ProductionVersion $productionVersions $code
                if ([string]$binding.evaluatorVersionId -ne $next) {
                    $changed.Add([pscustomobject][ordered]@{
                        evaluatorCode = $code
                        before = [string]$binding.evaluatorVersionId
                        after = $next
                        change = 'UPDATED_VERSION'
                    })
                    $binding.evaluatorVersionId = $next
                }
                $targetBindings.Add($binding)
            }
            $form.evaluatorBindings = $targetBindings.ToArray()

            $sourceWeights = @($form.scoreFormula.evaluatorWeights)
            if ($sourceWeights.Count -ne $expectedFormulaWeightCount) {
                throw "Current profile must contain $expectedFormulaWeightCount weights, received $($sourceWeights.Count)."
            }
            foreach ($weight in $sourceWeights) {
                $weight.evaluatorVersionId = Get-ProductionVersion `
                    $productionVersions ([string]$weight.evaluatorCode)
            }
            $form.scoreFormula.evaluatorWeights = $sourceWeights
            Assert-TargetForm $form $productionVersions $expectedFormulaWeightCount
        } elseif ($sourceBindings.Count -ne $ExpectedSourceBindingCount) {
            throw "Source profile must contain $ExpectedSourceBindingCount bindings, received $($sourceBindings.Count)."
        } else {
            $archivedBindings = @($sourceBindings | Where-Object {
            [string]$_.evaluatorCode -eq $ArchivedHealthEvaluatorCode
            })
            if ($archivedBindings.Count -ne 1) {
                throw "Source profile must contain exactly one $ArchivedHealthEvaluatorCode binding."
            }
            foreach ($specification in $HealthReplacementSpecifications) {
                if (@($sourceBindings | Where-Object {
                    [string]$_.evaluatorCode -eq [string]$specification.EvaluatorCode
                }).Count -ne 0) {
                    throw "Source profile unexpectedly contains $($specification.EvaluatorCode)."
                }
            }

            $targetBindings = New-Object System.Collections.Generic.List[object]
            foreach ($binding in $sourceBindings) {
            $code = [string]$binding.evaluatorCode
            if ($code -eq $ArchivedHealthEvaluatorCode) {
                $changed.Add([pscustomobject][ordered]@{
                    evaluatorCode = $code
                    before = [string]$binding.evaluatorVersionId
                    after = $null
                    change = 'REMOVED_ARCHIVED_OWNER'
                })
                foreach ($specification in $HealthReplacementSpecifications) {
                    $nextCode = [string]$specification.EvaluatorCode
                    $nextVersion = Get-ProductionVersion `
                        $productionVersions $nextCode
                    $targetBindings.Add((New-HealthReplacementBinding `
                        -SourceBinding $binding `
                        -EvaluatorCode $nextCode `
                        -EvaluatorVersionId $nextVersion `
                        -ReferenceType ([string]$specification.ReferenceType)))
                    $changed.Add([pscustomobject][ordered]@{
                        evaluatorCode = $nextCode
                        before = $null
                        after = $nextVersion
                        change = 'ADDED_SPLIT_OWNER'
                    })
                }
                continue
            }
            $next = Get-ProductionVersion $productionVersions $code
            if ([string]$binding.evaluatorVersionId -ne $next) {
                $changed.Add([pscustomobject][ordered]@{
                    evaluatorCode = $code
                    before = [string]$binding.evaluatorVersionId
                    after = $next
                    change = 'UPDATED_VERSION'
                })
                $binding.evaluatorVersionId = $next
            }
            $targetBindings.Add($binding)
            }
            $form.evaluatorBindings = $targetBindings.ToArray()

            $sourceWeights = @($form.scoreFormula.evaluatorWeights)
            $archivedWeights = @($sourceWeights | Where-Object {
            [string]$_.evaluatorCode -eq $ArchivedHealthEvaluatorCode
            })
            if ($archivedWeights.Count -ne 1 -or
            [int]$archivedWeights[0].weight -ne 1) {
            throw "$ArchivedHealthEvaluatorCode must have one source formula weight equal to 1."
            }
            $targetWeights = New-Object System.Collections.Generic.List[object]
            foreach ($weight in $sourceWeights) {
            $code = [string]$weight.evaluatorCode
            if ($code -eq $ArchivedHealthEvaluatorCode) {
                foreach ($specification in $HealthReplacementSpecifications) {
                    $nextCode = [string]$specification.EvaluatorCode
                    $targetWeights.Add([pscustomobject][ordered]@{
                        evaluatorCode = $nextCode
                        evaluatorVersionId = Get-ProductionVersion `
                            $productionVersions $nextCode
                        groupId = [string]$weight.groupId
                        weight = [int]$weight.weight
                    })
                }
                continue
            }
            $weight.evaluatorVersionId = Get-ProductionVersion `
                $productionVersions $code
            $targetWeights.Add($weight)
            }
            $expectedFromSource = (
            $sourceWeights.Count - $archivedWeights.Count +
            $HealthReplacementSpecifications.Count
            )
            if ($expectedFromSource -ne $expectedFormulaWeightCount -or
            $targetWeights.Count -ne $expectedFormulaWeightCount) {
            throw "Target formula must contain $expectedFormulaWeightCount weights."
            }

            $donors = @($targetWeights | Where-Object {
            [string]$_.evaluatorCode -eq $WeightRebalanceDonorCode
            })
            if ($donors.Count -ne 1 -or
            [string]$donors[0].groupId -ne
                [string]$archivedWeights[0].groupId -or
            [int]$donors[0].weight -le 1) {
            throw "$WeightRebalanceDonorCode cannot rebalance the split formula."
            }
            [int]$donorWeightBefore = [int]$donors[0].weight
            $donors[0].weight = $donorWeightBefore - 1
            $weightAdjustments.Add([pscustomobject][ordered]@{
            evaluatorCode = $WeightRebalanceDonorCode
            groupId = [string]$donors[0].groupId
            before = $donorWeightBefore
            after = [int]$donors[0].weight
            reason = 'MINIMAL_INTEGER_REBALANCE_AFTER_HEALTH_SPLIT'
            })
            $form.scoreFormula.evaluatorWeights = $targetWeights.ToArray()
            Assert-TargetForm $form $productionVersions $expectedFormulaWeightCount
        }
    }
    foreach ($binding in @($form.evaluatorBindings)) {
        $code = [string]$binding.evaluatorCode
        if (-not $manifestReferenceBindings.ContainsKey($code)) { continue }
        Set-ManifestExactReferenceEntries `
            -Binding $binding `
            -ManifestEntryBindings $manifestReferenceBindings[$code] `
            -ValidateOnly $reusingDraft `
            -Adjustments $referenceAdjustments
    }
    Assert-TargetForm $form $productionVersions $expectedFormulaWeightCount
    Assert-ManifestReferenceSelections `
        -Form $form `
        -ManifestReferenceBindings $manifestReferenceBindings
    $targetFormulaSignature = Get-FormulaSignature $form
    $targetBindingSignature = Get-BindingSignature $form
    $productionVersionSignature = Get-ProductionVersionSignature `
        $productionVersions

    $draftPath = "/api/v1/projects/$ProjectId/push-evaluation-profile-drafts/$($draft.Body.id)"
    if ($reusingDraft) {
        if ([string]$draft.Body.validationState -eq 'VALID') {
            $validated = $draft
        } else {
            $validated = Invoke-Api -Method POST -Path "$draftPath/validate" -Headers @{
                'If-Match' = $draft.Etag
                'Idempotency-Key' = "$key-validate-$($draft.Body.revision)"
            }
        }
    } else {
        # A profile version already provides the immutable publication ledger.
        # Do not grow the human description with every successor release until
        # it crosses the API's 1,000-character boundary.
        $baseDescription = ([string]$form.description -replace (
            '\s*Актуализированы production-версии проверок \([^)]*\)\.'
        ), '').Trim()
        $form.description = (
            $baseDescription +
            " Актуализированы production-версии проверок ($ReleaseKey)."
        ).Trim()
        if ($form.description.Length -gt 1000) {
            throw 'Target profile description exceeds the API boundary.'
        }
        $patched = Invoke-Api -Method PATCH -Path $draftPath `
            -Headers @{ 'If-Match' = $draft.Etag } -Payload @{ form = $form }
        $validated = Invoke-Api -Method POST -Path "$draftPath/validate" -Headers @{
            'If-Match' = $patched.Etag
            'Idempotency-Key' = "$key-validate-$($patched.Body.revision)"
        }
    }
    if ([string]$validated.Body.validationState -ne 'VALID') {
        throw ('Profile validation failed: ' + (
            @($validated.Body.validationIssues) | ConvertTo-Json -Depth 20 -Compress
        ))
    }
    $validatedFormFingerprint = [string]$validated.Body.configFingerprint
    if ($validatedFormFingerprint -notmatch '^[0-9a-f]{64}$') {
        throw 'Validated profile form fingerprint is unavailable.'
    }
    $productionBeforePublish = Read-ProductionVersionMap
    if ((Get-ProductionVersionSignature $productionBeforePublish) -ne
        $productionVersionSignature) {
        throw 'Production evaluator heads changed before profile publication.'
    }
    $sourceBeforePublish = (Invoke-Api -Method GET -Path (
        "$versionPath/$SourceVersion"
    )).Body
    Assert-SourceVersionIsPublishedDefault $sourceBeforePublish
    $published = Invoke-Api -Method POST -Path "$draftPath/publish" -Headers @{
        'If-Match' = $validated.Etag
        'Idempotency-Key' = "$key-publish"
    }
    $profileId = [string]$published.Body.profileId
    $version = [int]$published.Body.version
    $expectedTargetVersion = $SourceVersion + 1
    if ([string]$published.Body.profileFamilyId -ne $ProfileFamilyId -or
        $version -ne $expectedTargetVersion -or
        [string]$published.Body.availabilityStatus -ne 'PUBLISHED' -or
        [bool]$published.Body.defaultProfile) {
        throw 'Published profile identity or initial default state is invalid.'
    }
    $stored = (Invoke-Api -Method GET -Path (
        "$versionPath/$version"
    )).Body
    if ([string]$stored.version.profileFamilyId -ne $ProfileFamilyId -or
        [string]$stored.version.profileId -ne $profileId -or
        [int]$stored.version.version -ne $version -or
        [string]$stored.version.availabilityStatus -ne 'PUBLISHED' -or
        [bool]$stored.version.defaultProfile -or
        [string]$stored.version.configFingerprint -ne
            [string]$published.Body.configFingerprint) {
        throw 'Stored non-default profile identity is invalid.'
    }
    Assert-TargetForm `
        $stored.form $productionVersions $expectedFormulaWeightCount
    foreach ($binding in @($stored.form.evaluatorBindings)) {
        $code = [string]$binding.evaluatorCode
        if (-not $manifestReferenceBindings.ContainsKey($code)) { continue }
        Set-ManifestExactReferenceEntries `
            -Binding $binding `
            -ManifestEntryBindings $manifestReferenceBindings[$code] `
            -ValidateOnly $true `
            -Adjustments $referenceAdjustments
    }
    Assert-ManifestReferenceSelections `
        -Form $stored.form `
        -ManifestReferenceBindings $manifestReferenceBindings
    if ([string]$stored.formFingerprint -ne $validatedFormFingerprint) {
        throw 'Stored form fingerprint does not match the validated draft.'
    }
    if ((Get-FormulaSignature $stored.form) -ne $targetFormulaSignature) {
        throw 'Published profile verification failed.'
    }
    if ((Get-BindingSignature $stored.form) -ne $targetBindingSignature) {
        throw 'Published profile binding verification failed.'
    }
    $productionBeforeDefault = Read-ProductionVersionMap
    if ((Get-ProductionVersionSignature $productionBeforeDefault) -ne
        $productionVersionSignature) {
        throw 'Production evaluator heads changed before default selection.'
    }
    $sourceBeforeDefault = (Invoke-Api -Method GET -Path (
        "$versionPath/$SourceVersion"
    )).Body
    Assert-SourceVersionIsPublishedDefault $sourceBeforeDefault
    $default = Invoke-Api -Method POST -Path (
        "/api/v1/projects/$ProjectId/push-evaluation-profile-families/" +
        "$ProfileFamilyId/versions/$version/make-default"
    ) -Headers @{ 'Idempotency-Key' = "$key-default-$version" }
    if (-not [bool]$default.Body.defaultProfile) {
        throw 'Published profile was not made default.'
    }
    $targetAfterDefault = (Invoke-Api -Method GET -Path (
        "$versionPath/$version"
    )).Body
    $sourceAfterDefault = (Invoke-Api -Method GET -Path (
        "$versionPath/$SourceVersion"
    )).Body
    if (-not [bool]$targetAfterDefault.version.defaultProfile -or
        [bool]$sourceAfterDefault.version.defaultProfile -or
        (Get-BindingSignature $targetAfterDefault.form) -ne
            $targetBindingSignature -or
        (Get-FormulaSignature $targetAfterDefault.form) -ne
            $targetFormulaSignature -or
        [string]$targetAfterDefault.formFingerprint -ne
            $validatedFormFingerprint) {
        throw 'Final default profile verification failed.'
    }

    $evidence = [ordered]@{
        evidenceVersion = 'push-current-evaluator-profile-publication-v2'
        publishedAt = [DateTimeOffset]::UtcNow.ToString('O')
        projectId = $ProjectId
        profileFamilyId = $ProfileFamilyId
        sourceVersion = $SourceVersion
        reusedDraftId = if ($reusingDraft) { [string]$draft.Body.id } else { $null }
        profileId = $profileId
        profileVersion = $version
        defaultProfile = [bool]$default.Body.defaultProfile
        sourceDefaultBeforePublication = [bool]$sourceBefore.version.defaultProfile
        sourceDefaultAfterPublication = [bool]$sourceAfterDefault.version.defaultProfile
        targetDefaultAfterPublication = [bool]$targetAfterDefault.version.defaultProfile
        targetConfigFingerprint = [string]$targetAfterDefault.version.configFingerprint
        validatedFormFingerprint = $validatedFormFingerprint
        exactReferenceOwnerCount = $ExpectedExactReferenceOwnerCount
        exactReferenceMappingCount = $ExpectedExactReferenceMappingCount
        exactReferenceEntryCount = $ExpectedExactReferenceEntryCount
        bindingCount = $ExpectedProductionEvaluatorCount
        formulaWeightCount = $expectedFormulaWeightCount
        archivedEvaluator = $ArchivedHealthEvaluatorCode
        replacementEvaluators = @(
            $HealthReplacementSpecifications | ForEach-Object {
                [string]$_.EvaluatorCode
            }
        )
        changedVersions = $changed.ToArray()
        referenceBindingAdjustments = $referenceAdjustments.ToArray()
        formulaWeightAdjustments = $weightAdjustments.ToArray()
    }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $EvidencePath) |
        Out-Null
    [IO.File]::WriteAllText(
        $EvidencePath,
        ($evidence | ConvertTo-Json -Depth 20),
        $utf8
    )
    $evidence | ConvertTo-Json -Depth 20
} finally {
    foreach ($temporary in $temporaryFiles) {
        Remove-Item -LiteralPath $temporary -ErrorAction SilentlyContinue
    }
    Remove-Item -LiteralPath $cookieJar -ErrorAction SilentlyContinue
}
