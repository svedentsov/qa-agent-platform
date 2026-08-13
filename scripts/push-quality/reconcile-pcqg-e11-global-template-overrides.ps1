[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$CookieJar = '.codex-tmp\push-quality-e2e\admin.cookies',
    [string]$EvidencePath = '.codex-tmp\pcqg-e11\global-template-reconciliation.json',
    [string[]]$EvaluatorCodes = @(),
    [switch]$Execute
)

$ErrorActionPreference = 'Stop'
$utf8 = New-Object System.Text.UTF8Encoding($false)
$numericSchema = 'configurable-evaluator-score-v2'
$numericRuntime = 'push-configurable-evaluator-runtime-v2'
$scoreScaleVersion = 'push-evaluator-score-scale-v2'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$scaffoldPath = Join-Path $repoRoot `
    'docs\plans\push-content-quality-gate\48zo-health-fact-required-evidence-template-successors.json'
$calibrationPath = Join-Path $repoRoot `
    'docs\plans\push-content-quality-gate\48zp-health-fact-required-evidence-cases.json'
$cookiePath = (Resolve-Path (Join-Path $repoRoot $CookieJar)).Path
$evidenceFile = Join-Path $repoRoot $EvidencePath
$baseUri = [Uri]$BaseUrl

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
            $parts[5],
            $parts[6],
            $parts[2],
            $parts[0]
        )
        # Secure localhost cookies are accepted by browsers/curl. .NET Framework
        # does not apply that localhost exception, so only the in-memory copy is
        # relaxed after the loopback guard above.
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
        [int[]]$ExpectedStatus = @(200)
    )
    $requestHeaders = @{
        Accept = 'application/json'
    }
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
    }
    if ($null -ne $Body) {
        $json = $Body | ConvertTo-Json -Depth 100 -Compress
        $arguments.ContentType = 'application/json; charset=utf-8'
        $arguments.Body = [Text.Encoding]::UTF8.GetBytes($json)
    }
    try {
        $response = Invoke-WebRequest @arguments
    } catch {
        $status = [int]$_.Exception.Response.StatusCode
        $message = $_.ErrorDetails.Message
        if ($null -ne $Body) {
            $diagnosticRoot = Join-Path $script:repoRoot `
                '.codex-tmp\pcqg-e11\request-errors'
            New-Item -ItemType Directory -Force `
                -Path $diagnosticRoot | Out-Null
            [IO.File]::WriteAllText(
                (Join-Path $diagnosticRoot 'last-request.json'),
                $json,
                $script:utf8
            )
        }
        throw "Unexpected HTTP $status for $Method ${Path}: $message"
    }
    if ($ExpectedStatus -notcontains [int]$response.StatusCode) {
        throw "Unexpected HTTP $($response.StatusCode) for $Method $Path."
    }
    # Windows PowerShell 5 decodes application/json without an explicit
    # response charset as Windows-1252. Read the original bytes so Russian
    # evaluator text remains exact during preview and immutable publication.
    $content = if ($null -ne $response.RawContentStream) {
        [Text.Encoding]::UTF8.GetString(
            $response.RawContentStream.ToArray()
        )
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

function Copy-Json($Value) {
    if ($Value -is [System.Collections.IEnumerable] -and
        $Value -isnot [string] -and
        $Value -isnot [System.Collections.IDictionary]) {
        # Windows PowerShell 5 decorates a root JSON array returned by
        # ConvertFrom-Json with value/Count properties. If that result is later
        # nested in an API payload it serializes as an object, not an array.
        # Copy through a wrapper property so empty and singleton arrays retain
        # their exact JSON shape.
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

function Get-ComparableRuntimeJson($Value) {
    $runtime = Copy-Json $Value
    $allowedOutcomes = $runtime.output.PSObject.Properties['allowedOutcomes']
    if ($null -ne $allowedOutcomes -and
        @($allowedOutcomes.Value).Count -eq 0) {
        $runtime.output.PSObject.Properties.Remove('allowedOutcomes')
    }
    return Get-CanonicalJson $runtime
}

function Set-IfPresent($Target, $Source, [string]$Name) {
    $property = $Source.PSObject.Properties[$Name]
    if ($null -eq $property) {
        return
    }
    $Target | Add-Member -MemberType NoteProperty -Name $Name `
        -Value (Copy-Json $property.Value) -Force
}

function Build-ModeAwareContent($Current, $Scaffold, [bool]$ExactScaffold) {
    # Hard cutover intentionally does not preserve categorical or scale-v1
    # prompt text. Every successor uses the reviewed score-direction content
    # as one exact authority; the current version supplies lineage only.
    return Copy-Json $Scaffold.content
}

function Measure-ModeAwarePrompt(
    [string]$EvaluatorCode,
    $Content,
    $Preview
) {
    $prompt = [string]$Preview.compiledPrompt
    $sectionCharacters = @(
        @($Content.applicability) +
        @($Content.exclusions) +
        @($Content.exceptions) +
        @($Content.requiredContext) +
        @($Content.numericRubric.highScoreCriteria) +
        @($Content.numericRubric.lowScoreCriteria)
    ) | ForEach-Object { ([string]$_).Length } |
        Measure-Object -Sum
    $lintIssues = @($Preview.lintIssues | ForEach-Object {
        [ordered]@{
            severity = [string]$_.severity
            code = [string]$_.code
            line = [int]$_.line
            column = [int]$_.column
            message = [string]$_.message
            correction = [string]$_.correction
        }
    })
    $errorCodes = @($lintIssues | Where-Object {
        $_.severity -eq 'ERROR'
    } | ForEach-Object { $_.code } | Sort-Object -Unique)
    return [pscustomobject][ordered]@{
        evaluatorCode = $EvaluatorCode
        passed = ($errorCodes.Count -eq 0)
        errorCodes = $errorCodes
        lintIssues = $lintIssues
        promptCharacters = $prompt.Length
        promptBytes = [Text.Encoding]::UTF8.GetByteCount($prompt)
        sectionCharacters = [int]$sectionCharacters.Sum
        exampleCharacters = ($Content.examples | ConvertTo-Json `
            -Depth 20 -Compress).Length
        rubricCharacters = ($Content.numericRubric | ConvertTo-Json `
            -Depth 20 -Compress).Length
        rendererCharacters = ($Content.rendererConfiguration |
            ConvertTo-Json -Depth 20 -Compress).Length
    }
}

function Get-MaximumMeasurement($Rows, [string]$Property) {
    $maximum = @($Rows | Sort-Object -Property $Property -Descending |
        Select-Object -First 1)
    if ($maximum.Count -eq 0) {
        return [pscustomobject][ordered]@{
            evaluatorCode = $null
            value = 0
        }
    }
    return [pscustomobject][ordered]@{
        evaluatorCode = [string]$maximum[0].evaluatorCode
        value = [int]$maximum[0].$Property
    }
}

function Write-ReconciliationEvidence($Evidence) {
    $parent = Split-Path -Parent $script:evidenceFile
    New-Item -ItemType Directory -Force -Path $parent | Out-Null
    [IO.File]::WriteAllText(
        $script:evidenceFile,
        ($Evidence | ConvertTo-Json -Depth 30),
        $script:utf8
    )
}

$scaffolds = Get-Content -LiteralPath $scaffoldPath -Raw -Encoding UTF8 |
    ConvertFrom-Json
$calibration = Get-Content -LiteralPath $calibrationPath -Raw -Encoding UTF8 |
    ConvertFrom-Json
if (@($scaffolds).Count -ne 51 -or [int]$calibration.evaluatorCount -ne 51 -or
    [int]$calibration.caseCount -ne 153 -or
    [int]$calibration.binaryEvaluatorCount -ne 9 -or
    [int]$calibration.continuousEvaluatorCount -ne 42) {
    throw '48j/48k must contain 51 evaluators, 153 cases, 9 binary and 42 continuous.'
}
$scaffoldByCode = @{}
foreach ($item in $scaffolds) {
    $row = @($calibration.rows | Where-Object {
        [string]$_.evaluatorCode -eq [string]$item.evaluatorCode
    })
    if ($row.Count -ne 1 -or
        [string]$row[0].promptDigest -ne [string]$item.promptDigest -or
        [string]$row[0].scoreScaleMode -ne
            [string]$item.runtimeConfiguration.output.scoreScale.mode -or
        @($row[0].cases).Count -ne 3 -or @($item.content.examples).Count -ne 3) {
        throw "48j/48k parity failed for $($item.evaluatorCode)."
    }
    $scaffoldByCode[[string]$item.evaluatorCode] = $item
}

$catalog = (Invoke-Api -Method GET -Path '/api/v1/push-evaluator-templates').Body
$catalogTemplates = @($catalog.templates | Sort-Object evaluatorCode)
if ($EvaluatorCodes.Count -gt 0) {
    $requestedCodes = @($EvaluatorCodes | Sort-Object -Unique)
    $catalogTemplates = @($catalogTemplates | Where-Object {
        $requestedCodes -contains [string]$_.evaluatorCode
    })
    $resolvedCodes = @($catalogTemplates | ForEach-Object {
        [string]$_.evaluatorCode
    })
    $missingCodes = @($requestedCodes | Where-Object {
        $resolvedCodes -notcontains $_
    })
    if ($missingCodes.Count -gt 0) {
        throw "Unknown evaluator templates requested: $($missingCodes -join ', ')."
    }
}
$plans = New-Object System.Collections.Generic.List[object]
foreach ($summary in $catalogTemplates) {
    $code = [string]$summary.evaluatorCode
    $detailResponse = Invoke-Api -Method GET `
        -Path "/api/v1/push-evaluator-templates/$code"
    $detail = $detailResponse.Body
    $currentId = [string]$detail.definition.currentVersionId
    $productionId = [string]$detail.definition.productionVersionId
    $currentResponse = Invoke-Api -Method GET `
        -Path "/api/v1/push-evaluator-templates/$code/versions/$currentId"
    $current = $currentResponse.Body
    $schema = [string]$current.runtimeConfiguration.output.schemaVersion

    $scaffold = $scaffoldByCode[$code]
    if ($null -eq $scaffold) {
        throw "No reviewed mode-aware scaffold exists for $code."
    }
    $exactScaffold = (
        $currentId -eq [string]$scaffold.versionId -and
        [string]$current.contentDigest -eq [string]$scaffold.contentDigest -and
        [string]$current.promptDigest -eq [string]$scaffold.promptDigest
    )
    $content = Build-ModeAwareContent $current $scaffold $exactScaffold
    $runtime = Copy-Json $scaffold.runtimeConfiguration
    $preview = (Invoke-Api -Method POST `
        -Path "/api/v1/push-evaluator-templates/$code/preview" `
        -Body @{
            content = $content
            runtimeConfiguration = $runtime
    }).Body
    $plans.Add([pscustomobject][ordered]@{
        evaluatorCode = $code
        detailResponse = $detailResponse
        detail = $detail
        current = $current
        currentId = $currentId
        productionId = $productionId
        schema = $schema
        content = $content
        runtime = $runtime
        preview = $preview
        measurement = Measure-ModeAwarePrompt $code $content $preview
    })
}

$preflightRows = @($plans | ForEach-Object { $_.measurement })
$preflightFailures = @($preflightRows | Where-Object { -not $_.passed })
$preflight = [pscustomobject][ordered]@{
    templateCount = $preflightRows.Count
    passedCount = $preflightRows.Count - $preflightFailures.Count
    failedCount = $preflightFailures.Count
    limits = [pscustomobject][ordered]@{
        promptCharacters = 4000
        promptBytes = 16384
        promptTokens = 2000
    }
    maxima = [pscustomobject][ordered]@{
        promptCharacters = Get-MaximumMeasurement `
            $preflightRows 'promptCharacters'
        promptBytes = Get-MaximumMeasurement $preflightRows 'promptBytes'
        sectionCharacters = Get-MaximumMeasurement `
            $preflightRows 'sectionCharacters'
        exampleCharacters = Get-MaximumMeasurement `
            $preflightRows 'exampleCharacters'
        rubricCharacters = Get-MaximumMeasurement `
            $preflightRows 'rubricCharacters'
        rendererCharacters = Get-MaximumMeasurement `
            $preflightRows 'rendererCharacters'
    }
    rows = $preflightRows
}
if ($preflight.failedCount -gt 0) {
    $evidence = [ordered]@{
        schemaVersion = 'pcqg-e11-global-template-reconciliation-v3'
        generatedAt = (Get-Date).ToUniversalTime().ToString('o')
        execute = [bool]$Execute
        templateCount = $preflightRows.Count
        preflight = $preflight
        rows = @()
    }
    Write-ReconciliationEvidence $evidence
    $defects = @($preflightFailures | ForEach-Object {
        "$($_.evaluatorCode)[$(@($_.errorCodes) -join ',')]"
    }) -join '; '
    throw (
        "Numeric template preflight failed for " +
        "$($preflightFailures.Count)/$($preflightRows.Count): $defects; " +
        "evidence=$EvidencePath"
    )
}

$results = New-Object System.Collections.Generic.List[object]
foreach ($plan in $plans) {
    $code = [string]$plan.evaluatorCode
    $detailResponse = $plan.detailResponse
    $detail = $plan.detail
    $current = $plan.current
    $currentId = [string]$plan.currentId
    $productionId = [string]$plan.productionId
    $schema = [string]$plan.schema
    $content = $plan.content
    $runtime = $plan.runtime
    $preview = $plan.preview
    $expectedMode = [string]$runtime.output.scoreScale.mode
    $actualMode = [string]$current.runtimeConfiguration.output.scoreScale.mode
    $runtimeParity = (
        [string]$current.runtimeConfiguration.configurationVersion -eq $numericRuntime -and
        [string]$current.runtimeConfiguration.output.scoreScale.scaleVersion -eq $scoreScaleVersion -and
        $actualMode -eq $expectedMode -and
        (($actualMode -eq 'BINARY' -and
            (@($current.runtimeConfiguration.output.scoreScale.allowedValues) -join ',') -eq '0,1') -or
         ($actualMode -eq 'CONTINUOUS' -and
            @($current.runtimeConfiguration.output.scoreScale.allowedValues).Count -eq 0)) -and
        (Get-ComparableRuntimeJson $current.runtimeConfiguration) -eq
            (Get-ComparableRuntimeJson $runtime)
    )
    $digestParity = (
        [string]$current.contentDigest -eq [string]$preview.contentDigest -and
        [string]$current.promptDigest -eq [string]$preview.promptDigest
    )
    if ($schema -eq $numericSchema -and $runtimeParity -and $digestParity) {
        $status = if ($productionId -eq $currentId) {
            'ALREADY_MODE_AWARE'
        } elseif ($Execute) {
            'LABELS_RECONCILED'
        } else {
            'PLANNED_LABEL_MOVE'
        }
        if ($Execute -and $productionId -ne $currentId) {
            $move = Invoke-Api -Method PUT `
                -Path "/api/v1/push-evaluator-templates/$code/labels/PRODUCTION" `
                -Headers @{ 'If-Match' = $detailResponse.ETag } `
                -Body @{ versionId = $currentId }
            $productionId = [string]$move.Body.definition.productionVersionId
        }
        $results.Add([ordered]@{
            evaluatorCode = $code
            status = $status
            oldVersionId = $currentId
            newVersionId = $currentId
            contentDigest = [string]$current.contentDigest
            promptDigest = [string]$current.promptDigest
            scoreScaleMode = $actualMode
            production = ($productionId -eq $currentId)
        })
        continue
    }

    if (-not $Execute) {
        $results.Add([ordered]@{
            evaluatorCode = $code
            status = 'PLANNED'
            oldVersionId = $currentId
            newVersionId = $null
            contentDigest = [string]$preview.contentDigest
            promptDigest = [string]$preview.promptDigest
            scoreScaleMode = $expectedMode
            production = $false
        })
        continue
    }

    $create = Invoke-Api -Method POST `
        -Path "/api/v1/push-evaluator-templates/$code/versions" `
        -Headers @{
            'If-Match' = $detailResponse.ETag
            'Idempotency-Key' = "pcqg-e11-mode-aware-$code-$currentId"
        } `
        -ExpectedStatus @(201) `
        -Body @{
            baseVersionId = $currentId
            content = $content
            modelConfiguration = $current.modelConfiguration
            runtimeConfiguration = $runtime
        }
    $newId = [string]$create.Body.versionId
    $move = Invoke-Api -Method PUT `
        -Path "/api/v1/push-evaluator-templates/$code/labels/PRODUCTION" `
        -Headers @{ 'If-Match' = $create.ETag } `
        -Body @{ versionId = $newId }
    if (
        [string]$move.Body.definition.currentVersionId -ne $newId -or
        [string]$move.Body.definition.productionVersionId -ne $newId
    ) {
        throw "Numeric labels were not moved atomically for $code."
    }
    $results.Add([ordered]@{
        evaluatorCode = $code
        status = 'CREATED_AND_PUBLISHED'
        oldVersionId = $currentId
        newVersionId = $newId
        contentDigest = [string]$create.Body.contentDigest
        promptDigest = [string]$create.Body.promptDigest
        scoreScaleMode = $expectedMode
        production = $true
    })
}

$resultRows = $results.ToArray()
$evidence = [ordered]@{
    schemaVersion = 'pcqg-e11-global-template-reconciliation-v3'
    generatedAt = (Get-Date).ToUniversalTime().ToString('o')
    execute = [bool]$Execute
    templateCount = $results.Count
    expectedBinaryCount = 9
    expectedContinuousCount = 42
    alreadyNumeric = @($resultRows | Where-Object {
        $_.status -eq 'ALREADY_MODE_AWARE'
    }).Count
    plannedLabelMoves = @($resultRows | Where-Object {
        $_.status -eq 'PLANNED_LABEL_MOVE'
    }).Count
    labelsReconciled = @($resultRows | Where-Object {
        $_.status -eq 'LABELS_RECONCILED'
    }).Count
    planned = @($resultRows | Where-Object { $_.status -eq 'PLANNED' }).Count
    createdAndPublished = @($resultRows | Where-Object {
        $_.status -eq 'CREATED_AND_PUBLISHED'
    }).Count
    preflight = $preflight
    rows = $resultRows
}
Write-ReconciliationEvidence $evidence
Write-Output (
    "PCQG-E11 global template reconciliation: total=$($results.Count), " +
    "numeric=$($evidence.alreadyNumeric), planned=$($evidence.planned), " +
    "labelMoves=$($evidence.plannedLabelMoves), " +
    "created=$($evidence.createdAndPublished), evidence=$EvidencePath"
)
