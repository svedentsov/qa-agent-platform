[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$CookieJar = '.codex-tmp\push-quality-e2e\admin.cookies',
    [string]$EvidencePath,
    [string]$PreviousDefaultsPath =
        '.codex-tmp\pcqg-e11\pre-v604-profile-defaults.json',
    [string]$TargetProjectId,
    [string]$TargetFamilyId,
    [switch]$PublishPrunedDefault,
    [switch]$Execute
)

$ErrorActionPreference = 'Stop'
$utf8 = New-Object System.Text.UTF8Encoding($false)
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$cookiePath = (Resolve-Path (Join-Path $repoRoot $CookieJar)).Path
$baseUri = [Uri]$BaseUrl
if ([string]::IsNullOrWhiteSpace($EvidencePath)) {
    $suffix = if ($Execute) { 'execution' } else { 'dry-run' }
    $EvidencePath = ".codex-tmp\pcqg-e11\profile-republication-$suffix.json"
}
$evidenceFile = Join-Path $repoRoot $EvidencePath
$previousDefaultsFile = Join-Path $repoRoot $PreviousDefaultsPath

if (-not $baseUri.IsLoopback) {
    throw 'This reconciliation script is restricted to the local loopback RC.'
}

function Import-E2eSession([string]$Path) {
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

$session = Import-E2eSession $cookiePath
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
        [int[]]$ExpectedStatus = @(200),
        [int]$TimeoutSec = 120
    )
    $requestHeaders = @{ Accept = 'application/json' }
    foreach ($entry in $Headers.GetEnumerator()) {
        $requestHeaders[$entry.Key] = $entry.Value
    }
    if ($Method -notin @('GET', 'HEAD', 'OPTIONS')) {
        $requestHeaders['X-XSRF-TOKEN'] = $script:csrf
    }
    $arguments = @{
        UseBasicParsing = $true
        Uri = $script:BaseUrl.TrimEnd('/') + $Path
        Method = $Method
        Headers = $requestHeaders
        WebSession = $script:session
        TimeoutSec = $TimeoutSec
    }
    if ($null -ne $Body) {
        $json = $Body | ConvertTo-Json -Depth 100 -Compress
        $arguments.ContentType = 'application/json; charset=utf-8'
        $arguments.Body = [Text.Encoding]::UTF8.GetBytes($json)
    }
    try {
        $response = Invoke-WebRequest @arguments
    } catch {
        $status = if ($null -eq $_.Exception.Response) {
            0
        } else {
            [int]$_.Exception.Response.StatusCode
        }
        throw "Unexpected HTTP $status for $Method ${Path}: $($_.ErrorDetails.Message)"
    }
    if ($ExpectedStatus -notcontains [int]$response.StatusCode) {
        throw "Unexpected HTTP $($response.StatusCode) for $Method $Path."
    }
    $content = if ($null -ne $response.RawContentStream) {
        [Text.Encoding]::UTF8.GetString($response.RawContentStream.ToArray())
    } else {
        [string]$response.Content
    }
    $parsed = if ([string]::IsNullOrWhiteSpace($content)) {
        $null
    } else {
        $content | ConvertFrom-Json
    }
    return [pscustomobject]@{
        Status = [int]$response.StatusCode
        ETag = [string]$response.Headers['ETag']
        Body = $parsed
    }
}

function Get-ProjectEvaluators([string]$ProjectId) {
    $items = @()
    $offset = 0
    do {
        $response = Invoke-Api -Method GET -Path (
            "/api/v1/projects/$ProjectId/push-evaluators?limit=100&offset=$offset"
        )
        $page = @($response.Body.items | ForEach-Object { $_ })
        $items += $page
        $offset += $page.Count
    } while ($offset -lt [int]$response.Body.filteredTotal -and $page.Count -gt 0)
    return $items
}

function Copy-Json($Value) {
    if ($Value -is [System.Collections.IEnumerable] -and
        $Value -isnot [string] -and
        $Value -isnot [System.Collections.IDictionary]) {
        $wrapper = [pscustomobject]@{ value = $Value }
        $copy = (ConvertTo-Json -InputObject $wrapper `
            -Depth 100 -Compress | ConvertFrom-Json).value
        return ,$copy
    }
    return (ConvertTo-Json -InputObject $Value -Depth 100 -Compress |
        ConvertFrom-Json)
}

function Convert-CanonicalJsonValue($Value) {
    if ($null -eq $Value -or $Value -is [string] -or
        $Value -is [ValueType]) {
        return $Value
    }
    if ($Value -is [System.Collections.IDictionary]) {
        $ordered = [ordered]@{}
        foreach ($key in @($Value.Keys | Sort-Object)) {
            $ordered[[string]$key] = Convert-CanonicalJsonValue $Value[$key]
        }
        return [pscustomobject]$ordered
    }
    if ($Value -is [System.Collections.IEnumerable]) {
        $items = @()
        foreach ($item in $Value) {
            $items += ,(Convert-CanonicalJsonValue $item)
        }
        return ,$items
    }
    if ($Value -is [pscustomobject]) {
        $ordered = [ordered]@{}
        foreach ($property in @($Value.PSObject.Properties |
            Sort-Object Name)) {
            $ordered[$property.Name] =
                Convert-CanonicalJsonValue $property.Value
        }
        return [pscustomobject]$ordered
    }
    return $Value
}

function Get-CanonicalJson($Value) {
    return (Convert-CanonicalJsonValue $Value) |
        ConvertTo-Json -Depth 100 -Compress
}

function New-RemappedFormula($Formula, $BindingMap) {
    if ($null -eq $Formula) {
        throw 'Existing scoreFormula is required; rollout must not synthesize equal weights.'
    }
    $copy = Copy-Json $Formula
    $weights = @($copy.evaluatorWeights)
    if ($weights.Count -lt 1) {
        throw 'Existing scoreFormula has no evaluator weights.'
    }
    foreach ($weight in $weights) {
        $code = [string]$weight.evaluatorCode
        if (-not $BindingMap.ContainsKey($code)) {
            throw "No current evaluator exists for formula weight $code."
        }
        $weight.evaluatorVersionId =
            [string]$BindingMap[$code].evaluatorVersionId
    }
    # groups, group/evaluator weights, missing-result policy, coverage,
    # display bands and rounding are copied byte-for-byte except for the exact
    # evaluatorVersionId leaves above.
    return $copy
}

function Normalize-IntegerWeights($Items, [string]$WeightProperty) {
    $values = @($Items)
    $total = 0
    foreach ($item in $values) {
        $total += [int]$item.$WeightProperty
    }
    if ($values.Count -lt 1 -or $total -lt 1) {
        throw "Cannot normalize empty or zero $WeightProperty values."
    }

    $allocation = @()
    $allocated = 0
    for ($index = 0; $index -lt $values.Count; $index++) {
        $exact = ([decimal][int]$values[$index].$WeightProperty * 100) /
            [decimal]$total
        $floor = [int][Math]::Floor($exact)
        $allocated += $floor
        $allocation += [pscustomobject]@{
            index = $index
            base = $floor
            remainder = $exact - [decimal]$floor
        }
    }
    $remaining = 100 - $allocated
    foreach ($slot in @($allocation | Sort-Object `
        @{ Expression = 'remainder'; Descending = $true }, `
        @{ Expression = 'index'; Ascending = $true } | `
        Select-Object -First $remaining)) {
        $slot.base++
    }
    foreach ($slot in $allocation) {
        $values[$slot.index].$WeightProperty = [int]$slot.base
    }
    return $values
}

function New-PrunedFormula($Formula, $BindingMap, $AvailableCodes) {
    if ($null -eq $Formula) {
        throw 'Existing scoreFormula is required; rollout must not synthesize equal weights.'
    }
    $available = New-Object 'System.Collections.Generic.HashSet[string]'
    foreach ($code in @($AvailableCodes)) {
        [void]$available.Add([string]$code)
    }
    if ($available.Count -lt 1) {
        throw 'A pruned default profile must retain at least one evaluator.'
    }

    $copy = Copy-Json $Formula
    $newWeights = @()
    $weightCodes = New-Object 'System.Collections.Generic.HashSet[string]'
    $groupIds = New-Object 'System.Collections.Generic.HashSet[string]'
    foreach ($weight in @($copy.evaluatorWeights)) {
        $code = [string]$weight.evaluatorCode
        if (-not $available.Contains($code)) {
            continue
        }
        if (-not $BindingMap.ContainsKey($code)) {
            throw "No current evaluator exists for retained formula weight $code."
        }
        if (-not $weightCodes.Add($code)) {
            throw "Duplicate evaluator weight $code in existing scoreFormula."
        }
        $weight.evaluatorVersionId =
            [string]$BindingMap[$code].evaluatorVersionId
        [void]$groupIds.Add([string]$weight.groupId)
        $newWeights += $weight
    }
    if (-not $weightCodes.SetEquals($available)) {
        $missing = @($available | Where-Object {
            -not $weightCodes.Contains($_)
        }) -join ','
        throw "Pruned formula does not cover every retained evaluator: $missing."
    }

    $newGroups = @($copy.groups | Where-Object {
        $groupIds.Contains([string]$_.groupId)
    })
    if ($newGroups.Count -ne $groupIds.Count) {
        throw 'Pruned formula references an unknown scoring group.'
    }
    $copy.evaluatorWeights = @(
        Normalize-IntegerWeights $newWeights 'weight'
    )
    $copy.groups = @(
        Normalize-IntegerWeights $newGroups 'weight'
    )
    # Reducer, surviving group/evaluator weights, missing-result policy,
    # coverage threshold, display bands and rounding remain unchanged.
    return $copy
}

function Formula-PolicyFingerprint($Formula) {
    $copy = Copy-Json $Formula
    foreach ($weight in @($copy.evaluatorWeights)) {
        $weight.evaluatorVersionId = '<REMAPPED>'
    }
    return Get-CanonicalJson $copy
}

function Profile-PolicyFingerprint($Form) {
    $copy = Copy-Json $Form
    foreach ($binding in @($copy.evaluatorBindings)) {
        $binding.evaluatorVersionId = '<REMAPPED>'
    }
    if ($null -ne $copy.scoreFormula) {
        foreach ($weight in @($copy.scoreFormula.evaluatorWeights)) {
            $weight.evaluatorVersionId = '<REMAPPED>'
        }
    }
    return Get-CanonicalJson $copy
}

function Test-ModeAwareNumericPrompt($PromptView) {
    $runtime = $PromptView.runtimeConfiguration
    $scale = $runtime.output.scoreScale
    if (-not [bool]$PromptView.current -or
        -not [bool]$PromptView.production -or
        [string]$runtime.configurationVersion -ne
            'push-configurable-evaluator-runtime-v2' -or
        [string]$runtime.mechanism -notin @('LLM', 'DETERMINISTIC') -or
        [string]$runtime.output.schemaVersion -ne
            'configurable-evaluator-score-v2' -or
        [string]$scale.scaleVersion -ne 'push-evaluator-score-scale-v2') {
        return $false
    }
    if ([string]$runtime.mechanism -eq 'DETERMINISTIC' -and
        [string]$runtime.deterministicConfiguration.configurationVersion -ne
            'push-deterministic-evaluator-v1') {
        return $false
    }
    if ([string]$scale.mode -eq 'BINARY') {
        return (@($scale.allowedValues) -join ',') -eq '0,1' -and
            @($scale.anchors).Count -eq 2
    }
    return [string]$scale.mode -eq 'CONTINUOUS' -and
        @($scale.allowedValues).Count -eq 0 -and
        @($scale.anchors).Count -ge 3
}

function Current-BindingMap([string]$ProjectId) {
    $map = @{}
    foreach ($item in @(Get-ProjectEvaluators $ProjectId)) {
        $versionId = [string]$item.versionRef.evaluatorVersionId
        if ([string]::IsNullOrWhiteSpace($versionId)) {
            continue
        }
        $code = [string]$item.evaluatorCode
        $prompt = $null
        if ([string]$item.resultContract.valueKind -eq 'NUMERIC') {
            $encodedCode = [Uri]::EscapeDataString($code)
            $prompt = (Invoke-Api -Method GET -Path (
                "/api/v1/push-evaluators/$encodedCode/versions/$versionId"
            )).Body
        }
        $map[$code] = [pscustomobject]@{
            evaluatorVersionId = $versionId
            active = ([string]$item.lifecycleState -eq 'ACTIVE')
            numeric = ([string]$item.resultContract.valueKind -eq 'NUMERIC')
            modeAware = ($null -ne $prompt -and
                (Test-ModeAwareNumericPrompt $prompt))
            definitionDigest = [string]$item.versionRef.definitionDigest
            promptDigest = if ($null -eq $prompt) {
                $null
            } else {
                [string]$prompt.promptDigest
            }
        }
    }
    return $map
}

$projects = (Invoke-Api -Method GET -Path '/api/v1/projects?status=ALL').Body
if (-not [string]::IsNullOrWhiteSpace($TargetProjectId)) {
    $parsedTargetProjectId = [Guid]::Empty
    if (-not [Guid]::TryParse($TargetProjectId, [ref]$parsedTargetProjectId)) {
        throw 'TargetProjectId must be a UUID.'
    }
    $projects = @($projects | Where-Object {
        [string]$_.id -eq $parsedTargetProjectId.ToString()
    })
    if (@($projects).Count -ne 1) {
        throw "Target project $TargetProjectId is not accessible."
    }
}
$previousDefaultKeys = New-Object 'System.Collections.Generic.HashSet[string]'
if (Test-Path -LiteralPath $previousDefaultsFile) {
    $previousDefaults = Get-Content -LiteralPath $previousDefaultsFile `
        -Raw -Encoding UTF8 | ConvertFrom-Json
    foreach ($entry in @($previousDefaults.defaults)) {
        [void]$previousDefaultKeys.Add(
            "$([string]$entry.projectId)|$([string]$entry.profileFamilyId)"
        )
    }
}

# Building the binding map reads the project evaluator catalog.  That catalog
# performs application-owned seed reconciliation and is consequently a write
# boundary even though the HTTP method is GET.  Keep the default invocation a
# genuinely read-only static preflight; publication planning/execution begins
# only after the caller supplies the explicit -Execute authorization.
if (-not $Execute) {
    $evidence = [ordered]@{
        evidenceVersion = 'pcqg-e11-profile-republication-v2'
        generatedAt = [DateTimeOffset]::UtcNow.ToString('O')
        baseUrl = $BaseUrl
        execute = $false
        preflightScope = 'STATIC_CONTRACTS_ONLY'
        projectCount = @($projects).Count
        familyCount = $null
        plannedCount = $null
        republishedCount = 0
        alreadyNumericCount = $null
        defaultMoveCount = 0
        results = @()
    }
    $evidenceDirectory = Split-Path -Parent $evidenceFile
    New-Item -ItemType Directory -Path $evidenceDirectory -Force | Out-Null
    [IO.File]::WriteAllText(
        $evidenceFile,
        ($evidence | ConvertTo-Json -Depth 30),
        $utf8
    )
    ([pscustomobject]$evidence) | Format-List `
        execute,preflightScope,projectCount,familyCount
    return
}

$plans = @()
foreach ($project in @($projects | Sort-Object id)) {
    $projectId = [string]$project.id
    $bindingMap = $null
    $families = @()
    $familyOffset = 0
    do {
        $familyPage = @((Invoke-Api -Method GET -Path (
            "/api/v1/projects/$projectId/" +
            "push-evaluation-profile-families?limit=200&offset=$familyOffset"
        )).Body)
        $families += $familyPage
        $familyOffset += $familyPage.Count
    } while ($familyPage.Count -eq 200)
    foreach ($family in @($families | Where-Object {
        $null -ne $_.latestVersion -and
        ([string]::IsNullOrWhiteSpace($TargetFamilyId) -or
            [string]$_.profileFamilyId -eq $TargetFamilyId)
    } | Sort-Object profileFamilyId)) {
        $familyId = [string]$family.profileFamilyId
        $wasDefault = [bool]$family.defaultProfile -or
            $previousDefaultKeys.Contains("$projectId|$familyId")
        $latestVersion = [int]$family.latestVersion
        $detail = (Invoke-Api -Method GET -Path (
            "/api/v1/projects/$projectId/push-evaluation-profile-families/$familyId/versions/$latestVersion"
        )).Body
        $oldBindings = @($detail.form.evaluatorBindings | ForEach-Object { $_ })
        if ($null -eq $bindingMap) {
            $bindingMap = Current-BindingMap $projectId
        }
        $newBindings = @()
        $bindingLineage = @()
        $unavailableReasons = @()
        foreach ($binding in $oldBindings) {
            $code = [string]$binding.evaluatorCode
            if (-not $bindingMap.ContainsKey($code)) {
                $unavailableReasons +=
                    "NO_ACTIVE_CURRENT_VERSION:$code"
                continue
            }
            $current = $bindingMap[$code]
            if (-not $current.active) {
                $unavailableReasons += "NOT_ACTIVE:$code"
                continue
            }
            if (-not $current.numeric) {
                $unavailableReasons += "NOT_NUMERIC_V2:$code"
                continue
            }
            if (-not $current.modeAware) {
                $unavailableReasons += "NOT_MODE_AWARE_V2:$code"
                continue
            }
            $newBinding = [ordered]@{
                evaluatorCode = $code
                evaluatorVersionId = [string]$current.evaluatorVersionId
            }
            $referenceBindings = $binding.PSObject.Properties[
                'referenceBindings'
            ]
            if ($null -ne $referenceBindings) {
                $newBinding.referenceBindings = Copy-Json `
                    $referenceBindings.Value
            }
            $newBindings += $newBinding
            $bindingLineage += [ordered]@{
                evaluatorCode = $code
                oldEvaluatorVersionId = [string]$binding.evaluatorVersionId
                newEvaluatorVersionId = [string]$current.evaluatorVersionId
                definitionDigest = [string]$current.definitionDigest
                promptDigest = [string]$current.promptDigest
            }
        }
        $canPublishPrunedDefault = $PublishPrunedDefault -and $wasDefault -and
            $newBindings.Count -gt 0
        if ($unavailableReasons.Count -gt 0 -and -not $canPublishPrunedDefault) {
            $plans += [pscustomobject]@{
                projectId = $projectId
                familyId = $familyId
                oldVersion = $latestVersion
                newVersion = $null
                bindingCount = $oldBindings.Count
                wasDefault = $wasDefault
                status = 'RETIRED_UNAVAILABLE'
                unavailableReasons = @($unavailableReasons | Sort-Object -Unique)
                formulaPolicyFingerprint = $null
                profilePolicyFingerprint = Profile-PolicyFingerprint $detail.form
                bindingLineage = @()
            }
            continue
        }
        $oldFormula = $detail.form.scoreFormula
        $isPrunedDefault = $unavailableReasons.Count -gt 0
        if ($isPrunedDefault) {
            $newFormula = New-PrunedFormula $oldFormula $bindingMap @(
                $newBindings | ForEach-Object { [string]$_.evaluatorCode }
            )
        } else {
            $newFormula = New-RemappedFormula $oldFormula $bindingMap
            if ((Formula-PolicyFingerprint $oldFormula) -ne
                (Formula-PolicyFingerprint $newFormula)) {
                throw "Formula policy changed while remapping $projectId/$familyId."
            }
        }
        $oldPolicyFingerprint = Profile-PolicyFingerprint $detail.form
        $alreadyCurrent = ([string]$family.status -eq 'PUBLISHED')
        if ($alreadyCurrent) {
            foreach ($binding in $newBindings) {
                $stored = @($detail.form.evaluatorBindings | Where-Object {
                    $_.evaluatorCode -eq $binding.evaluatorCode
                }) | Select-Object -First 1
                if ($null -eq $stored -or [string]$stored.evaluatorVersionId -ne
                    [string]$binding.evaluatorVersionId) {
                    $alreadyCurrent = $false
                    break
                }
            }
            foreach ($weight in @($detail.form.scoreFormula.evaluatorWeights)) {
                $current = $bindingMap[[string]$weight.evaluatorCode]
                if ($null -eq $current -or
                    [string]$weight.evaluatorVersionId -ne
                        [string]$current.evaluatorVersionId) {
                    $alreadyCurrent = $false
                    break
                }
            }
        }
        if ($alreadyCurrent) {
            $plans += [pscustomobject]@{
                projectId = $projectId
                familyId = $familyId
                oldVersion = $latestVersion
                newVersion = $latestVersion
                bindingCount = $newBindings.Count
                wasDefault = $wasDefault
                status = 'ALREADY_NUMERIC'
                formulaPolicyFingerprint = Formula-PolicyFingerprint $newFormula
                profilePolicyFingerprint = $oldPolicyFingerprint
                bindingLineage = $bindingLineage
            }
            continue
        }
        $form = Copy-Json $detail.form
        $form.evaluatorBindings = $newBindings
        $form | Add-Member -MemberType NoteProperty -Name scoreFormula `
            -Value $newFormula -Force
        $newPolicyFingerprint = Profile-PolicyFingerprint $form
        if (-not $isPrunedDefault -and
            $newPolicyFingerprint -ne $oldPolicyFingerprint) {
            throw "Profile policy changed while remapping $projectId/$familyId."
        }
        $plans += [pscustomobject]@{
            projectId = $projectId
            familyId = $familyId
            oldVersion = $latestVersion
            newVersion = $null
            bindingCount = $newBindings.Count
            wasDefault = $wasDefault
            status = 'PLANNED'
            prunedDefault = $isPrunedDefault
            removedEvaluatorCodes = @($unavailableReasons | ForEach-Object {
                ([string]$_ -split ':', 2)[1]
            } | Sort-Object -Unique)
            formulaPolicyFingerprint = Formula-PolicyFingerprint $newFormula
            previousProfilePolicyFingerprint = $oldPolicyFingerprint
            profilePolicyFingerprint = $newPolicyFingerprint
            bindingLineage = $bindingLineage
            form = $form
        }
    }
}

$results = @()
$index = 0
foreach ($plan in $plans) {
    $index++
    if ($plan.status -ne 'PLANNED' -or -not $Execute) {
        $results += [ordered]@{
            projectId = $plan.projectId
            familyId = $plan.familyId
            oldVersion = $plan.oldVersion
            newVersion = $plan.newVersion
            bindingCount = $plan.bindingCount
            wasDefault = $plan.wasDefault
            status = $plan.status
            prunedDefault = [bool]$plan.prunedDefault
            removedEvaluatorCodes = @($plan.removedEvaluatorCodes)
            unavailableReasons = if (
                $plan.status -eq 'RETIRED_UNAVAILABLE'
            ) {
                @($plan.unavailableReasons)
            } else {
                @()
            }
            formulaPolicyFingerprint = $plan.formulaPolicyFingerprint
            profilePolicyFingerprint = $plan.profilePolicyFingerprint
            bindingLineage = $plan.bindingLineage
        }
        continue
    }
    Write-Progress `
        -Activity 'Republishing numeric score profiles' `
        -Status "$index / $($plans.Count): $($plan.familyId)" `
        -PercentComplete (($index * 100) / $plans.Count)
    $projectId = [string]$plan.projectId
    $familyId = [string]$plan.familyId
    $oldVersion = [int]$plan.oldVersion
    $idempotency = "pcqg-e11-profile-$projectId-$familyId-$oldVersion"
    $draft = Invoke-Api `
        -Method POST `
        -Path "/api/v1/projects/$projectId/push-evaluation-profile-families/$familyId/versions/$oldVersion/drafts" `
        -Headers @{ 'Idempotency-Key' = "$idempotency-draft" } `
        -ExpectedStatus @(201)
    $draftId = [string]$draft.Body.id
    $patched = Invoke-Api `
        -Method PATCH `
        -Path "/api/v1/projects/$projectId/push-evaluation-profile-drafts/$draftId" `
        -Headers @{ 'If-Match' = $draft.ETag } `
        -Body @{ form = $plan.form }
    $validated = Invoke-Api `
        -Method POST `
        -Path "/api/v1/projects/$projectId/push-evaluation-profile-drafts/$draftId/validate" `
        -Headers @{
            'If-Match' = $patched.ETag
            'Idempotency-Key' = (
                "$idempotency-validate-$($patched.Body.revision)"
            )
        }
    if ([string]$validated.Body.validationState -ne 'VALID') {
        $issues = @($validated.Body.validationIssues | ForEach-Object { $_ }) |
            ConvertTo-Json -Depth 20 -Compress
        throw "Numeric profile validation failed for $projectId/${familyId}: $issues"
    }
    $published = Invoke-Api `
        -Method POST `
        -Path "/api/v1/projects/$projectId/push-evaluation-profile-drafts/$draftId/publish" `
        -Headers @{
            'If-Match' = $validated.ETag
            'Idempotency-Key' = "$idempotency-publish"
        }
    $newVersion = [int]$published.Body.version
    $newProfileId = [string]$published.Body.profileId
    $storedDetail = (Invoke-Api -Method GET -Path (
        "/api/v1/projects/$projectId/push-evaluation-profile-families/$familyId/versions/$newVersion"
    )).Body
    if ((Profile-PolicyFingerprint $storedDetail.form) -ne
        [string]$plan.profilePolicyFingerprint) {
        throw "Published profile policy changed for $projectId/$familyId."
    }
    $publication = (Invoke-Api -Method GET -Path (
        "/api/v1/projects/$projectId/push-evaluation-profiles/$newProfileId/versions/$newVersion/evaluator-publication"
    )).Body
    $actualBindings = @($publication.publication.bindings)
    foreach ($expected in @($plan.bindingLineage)) {
        $actual = @($actualBindings | Where-Object {
            [string]$_.evaluatorCode -eq [string]$expected.evaluatorCode
        })
        if ($actual.Count -ne 1 -or
            [string]$actual[0].evaluatorVersionId -ne
                [string]$expected.newEvaluatorVersionId -or
            [string]$actual[0].promptDigest -ne
                [string]$expected.promptDigest) {
            throw "Published evaluator lineage mismatch for $projectId/$familyId/$($expected.evaluatorCode)."
        }
        # definitionDigest also binds exact project-owned reference UUIDs and
        # therefore intentionally differs from the global catalog projection.
        # Persist the publication-owned digest as the lineage authority.
        $expected.definitionDigest = [string]$actual[0].definitionDigest
    }
    if ($plan.wasDefault) {
        $published = Invoke-Api `
            -Method POST `
            -Path "/api/v1/projects/$projectId/push-evaluation-profile-families/$familyId/versions/$newVersion/make-default" `
            -Headers @{ 'Idempotency-Key' = "$idempotency-default" }
        if (-not [bool]$published.Body.defaultProfile) {
            throw "Default profile was not moved for $projectId/$familyId."
        }
    }
    $results += [ordered]@{
        projectId = $projectId
        familyId = $familyId
        oldVersion = $oldVersion
        newVersion = $newVersion
        bindingCount = $plan.bindingCount
        wasDefault = $plan.wasDefault
        status = if ([bool]$plan.prunedDefault) {
            'REPUBLISHED_NUMERIC_PRUNED_DEFAULT'
        } else {
            'REPUBLISHED_NUMERIC'
        }
        prunedDefault = [bool]$plan.prunedDefault
        removedEvaluatorCodes = @($plan.removedEvaluatorCodes)
        previousProfilePolicyFingerprint =
            [string]$plan.previousProfilePolicyFingerprint
        formulaPolicyFingerprint = $plan.formulaPolicyFingerprint
        profilePolicyFingerprint = $plan.profilePolicyFingerprint
        executionPlanDigest = [string]$publication.publication.executionPlanDigest
        bindingLineage = $plan.bindingLineage
    }
}
Write-Progress -Activity 'Republishing numeric score profiles' -Completed

# A published predecessor remains selectable by the run API even when a newer
# family version exists. After exact successor publication/default movement,
# retire every older published version through the normal lifecycle API so the
# selectable catalog contains only the reviewed current prompt bindings.
$supersededRetirements = @()
foreach ($result in $results) {
    if ($result.status -notin @(
        'REPUBLISHED_NUMERIC',
        'REPUBLISHED_NUMERIC_PRUNED_DEFAULT',
        'ALREADY_NUMERIC'
    )) {
        continue
    }
    $projectId = [string]$result.projectId
    $familyId = [string]$result.familyId
    $keepVersion = [int]$result.newVersion
    $offset = 0
    do {
        $versions = @((Invoke-Api -Method GET -Path (
            "/api/v1/projects/$projectId/push-evaluation-profile-families/" +
            "$familyId/versions?limit=200&offset=$offset"
        )).Body)
        foreach ($version in @($versions | Where-Object {
            [string]$_.availabilityStatus -eq 'PUBLISHED' -and
            [int]$_.version -ne $keepVersion
        })) {
            if ([bool]$version.defaultProfile) {
                throw "Superseded profile is still default: $projectId/$familyId/v$($version.version)."
            }
            $retired = Invoke-Api `
                -Method POST `
                -Path (
                    "/api/v1/projects/$projectId/" +
                    "push-evaluation-profile-families/$familyId/" +
                    "versions/$($version.version)/retire"
                ) `
                -Headers @{
                    'Idempotency-Key' = (
                        "pcqg-e11-retire-$projectId-$familyId-" +
                        "$($version.version)"
                    )
                } `
                -Body @{
                    reasonCode = 'PCQG_E11_SUPERSEDED_NUMERIC_SUCCESSOR'
                }
            if ([string]$retired.Body.availabilityStatus -ne 'RETIRED') {
                throw "Profile retirement failed for $projectId/$familyId/v$($version.version)."
            }
            $supersededRetirements += [ordered]@{
                projectId = $projectId
                familyId = $familyId
                retiredVersion = [int]$version.version
                retainedVersion = $keepVersion
                status = 'RETIRED'
            }
        }
        $offset += $versions.Count
    } while ($versions.Count -eq 200)
}

$evidence = [ordered]@{
    evidenceVersion = 'pcqg-e11-profile-republication-v2'
    generatedAt = [DateTimeOffset]::UtcNow.ToString('O')
    baseUrl = $BaseUrl
    execute = [bool]$Execute
    projectCount = @($projects).Count
    previousDefaultCount = $previousDefaultKeys.Count
    familyCount = $plans.Count
    plannedCount = @($results | Where-Object {
        $_.status -eq 'PLANNED'
    }).Count
    republishedCount = @($results | Where-Object {
        $_.status -in @(
            'REPUBLISHED_NUMERIC',
            'REPUBLISHED_NUMERIC_PRUNED_DEFAULT'
        )
    }).Count
    alreadyNumericCount = @($results | Where-Object {
        $_.status -eq 'ALREADY_NUMERIC'
    }).Count
    retiredUnavailableCount = @($results | Where-Object {
        $_.status -eq 'RETIRED_UNAVAILABLE'
    }).Count
    defaultMoveCount = @($results | Where-Object {
        $_.status -in @(
            'REPUBLISHED_NUMERIC',
            'REPUBLISHED_NUMERIC_PRUNED_DEFAULT'
        ) -and $_.wasDefault
    }).Count
    supersededRetirementCount = $supersededRetirements.Count
    supersededRetirements = $supersededRetirements
    results = $results
}
$evidenceDirectory = Split-Path -Parent $evidenceFile
New-Item -ItemType Directory -Path $evidenceDirectory -Force | Out-Null
[IO.File]::WriteAllText(
    $evidenceFile,
    ($evidence | ConvertTo-Json -Depth 30),
    $utf8
)
([pscustomobject]$evidence) | Format-List execute,projectCount,familyCount,plannedCount,republishedCount,alreadyNumericCount,defaultMoveCount,supersededRetirementCount
