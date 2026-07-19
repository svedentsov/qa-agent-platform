[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$EvidencePath,

    [Parameter(Mandatory = $true)]
    [string]$VolumeBaselinePath,

    [Parameter(Mandatory = $true)]
    [string]$RuntimeTelemetryPath,

    [Parameter(Mandatory = $true)]
    [string]$QueryPlanEvidencePath,

    [Parameter(Mandatory = $true)]
    [ValidateSet('STAGE', 'PRODUCTION')]
    [string]$ExpectedEnvironment,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{40}([0-9a-f]{24})?$')]
    [string]$ExpectedCommitId,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9._:-]{2,127}$')]
    [string]$ExpectedBuildId,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$ExpectedFrom,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$ExpectedTo,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$ExpectedSqlSha256,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$ExpectedRuntimeQuerySetSha256,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$ExpectedQueryPlanSetSha256,

    [switch]$RequirePass
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Assert-ExactProperties {
    param([object]$Value, [string[]]$Expected, [string]$Path)
    $actual = @($Value.PSObject.Properties.Name | Sort-Object)
    $wanted = @($Expected | Sort-Object)
    if (@(Compare-Object -ReferenceObject $wanted -DifferenceObject $actual).Count -ne 0) {
        throw "$Path properties must be exactly: $($wanted -join ', ')."
    }
}

function Assert-IntegerInRange {
    param([object]$Value, [long]$Minimum, [long]$Maximum, [string]$Path)
    if ($null -eq $Value -or $Value -is [bool] -or
        $Value -isnot [sbyte] -and $Value -isnot [byte] -and
        $Value -isnot [int16] -and $Value -isnot [uint16] -and
        $Value -isnot [int32] -and $Value -isnot [uint32] -and
        $Value -isnot [int64] -and $Value -isnot [uint64]) {
        throw "$Path must be a JSON integer."
    }
    $parsed = [long]$Value
    if ($parsed -lt $Minimum -or $parsed -gt $Maximum) {
        throw "$Path must be between $Minimum and $Maximum."
    }
}

function Assert-DecimalInRange {
    param([object]$Value, [decimal]$Minimum, [decimal]$Maximum, [string]$Path)
    if ($null -eq $Value -or $Value -is [bool] -or
        $Value -isnot [sbyte] -and $Value -isnot [byte] -and
        $Value -isnot [int16] -and $Value -isnot [uint16] -and
        $Value -isnot [int32] -and $Value -isnot [uint32] -and
        $Value -isnot [int64] -and $Value -isnot [uint64] -and
        $Value -isnot [single] -and $Value -isnot [double] -and $Value -isnot [decimal]) {
        throw "$Path must be a JSON number."
    }
    $parsed = [decimal]$Value
    if ($parsed -lt $Minimum -or $parsed -gt $Maximum) {
        throw "$Path must be between $Minimum and $Maximum."
    }
}

function Get-ArtifactSha256 {
    param([Parameter(Mandatory = $true)][string]$Path)
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

$fromUtc = $ExpectedFrom.ToUniversalTime()
$toUtc = $ExpectedTo.ToUniversalTime()
$window = $toUtc - $fromUtc
if ($window -lt [timespan]::FromHours(1) -or $window -gt [timespan]::FromDays(31)) {
    throw 'Expected shadow readiness window must be between 1 hour and 31 days.'
}

$scriptDirectory = Split-Path -Parent $MyInvocation.MyCommand.Path
$runtimeValidator = Join-Path $scriptDirectory 'Test-AuditShadowRuntimeEvidence.ps1'
$planValidator = Join-Path $scriptDirectory 'Test-AuditShadowQueryPlanEvidence.ps1'
$volumeValidator = Join-Path $scriptDirectory 'Test-AuditVolumeBaselineEvidence.ps1'

$absoluteVolume = [System.IO.Path]::GetFullPath($VolumeBaselinePath)
$absoluteRuntime = [System.IO.Path]::GetFullPath($RuntimeTelemetryPath)
$absolutePlans = [System.IO.Path]::GetFullPath($QueryPlanEvidencePath)
& $volumeValidator -EvidencePath $absoluteVolume -ExpectedDatasetKind $ExpectedEnvironment `
    -ExpectedFrom $fromUtc -ExpectedTo $toUtc -RequireComplete
& $runtimeValidator -EvidencePath $absoluteRuntime -ExpectedEnvironment $ExpectedEnvironment `
    -ExpectedCommitId $ExpectedCommitId -ExpectedBuildId $ExpectedBuildId `
    -ExpectedFrom $fromUtc -ExpectedTo $toUtc `
    -ExpectedQuerySetSha256 $ExpectedRuntimeQuerySetSha256
& $planValidator -EvidencePath $absolutePlans -ExpectedEnvironment $ExpectedEnvironment `
    -ExpectedCommitId $ExpectedCommitId -ExpectedBuildId $ExpectedBuildId `
    -ExpectedFrom $fromUtc -ExpectedTo $toUtc `
    -ExpectedQuerySetSha256 $ExpectedQueryPlanSetSha256

$volume = Get-Content -LiteralPath $absoluteVolume -Raw -Encoding UTF8 | ConvertFrom-Json
$runtime = Get-Content -LiteralPath $absoluteRuntime -Raw -Encoding UTF8 | ConvertFrom-Json
$plans = Get-Content -LiteralPath $absolutePlans -Raw -Encoding UTF8 | ConvertFrom-Json
$volumeHash = Get-ArtifactSha256 -Path $absoluteVolume
$runtimeHash = Get-ArtifactSha256 -Path $absoluteRuntime
$plansHash = Get-ArtifactSha256 -Path $absolutePlans

$absoluteEvidence = [System.IO.Path]::GetFullPath($EvidencePath)
$item = Get-Item -LiteralPath $absoluteEvidence -Force
if ($item.PSIsContainer -or $item.LinkType -or
    (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0)) {
    throw 'Shadow readiness evidence must be a regular non-link file.'
}
if ($item.Length -le 0 -or $item.Length -gt 1MB) {
    throw 'Shadow readiness evidence size must be between 1 byte and 1 MiB.'
}

$evidence = Get-Content -LiteralPath $absoluteEvidence -Raw -Encoding UTF8 | ConvertFrom-Json
Assert-ExactProperties -Value $evidence -Path '$shadow' -Expected @(
    'schemaVersion', 'evidenceType', 'status', 'verdict', 'environment', 'commitId',
    'buildId', 'generatedAt', 'from', 'to', 'graceSeconds', 'querySha256',
    'volumeBaseline', 'runtimeTelemetry', 'queryPlans', 'database',
    'containsIdentifiers', 'limitations'
)

Assert-IntegerInRange -Value $evidence.schemaVersion -Minimum 1 -Maximum 1 `
    -Path '$shadow.schemaVersion'
if ($evidence.evidenceType -ne 'AUDIT_SHADOW_READINESS') {
    throw 'evidenceType must be AUDIT_SHADOW_READINESS.'
}
if ($evidence.status -ne 'COMPLETE') { throw 'Shadow readiness status must be COMPLETE.' }
if ($evidence.verdict -notin @('PASS', 'FAIL', 'REVIEW_REQUIRED')) {
    throw 'Shadow readiness verdict is invalid.'
}
if ($evidence.environment -ne $ExpectedEnvironment -or
    $evidence.commitId -ne $ExpectedCommitId -or $evidence.buildId -ne $ExpectedBuildId) {
    throw 'Shadow readiness environment/commit/build binding does not match trusted values.'
}
if ($evidence.querySha256 -ne $ExpectedSqlSha256) {
    throw 'Shadow readiness querySha256 does not match the reviewed SQL.'
}
if ($evidence.containsIdentifiers -isnot [bool] -or $evidence.containsIdentifiers) {
    throw 'Shadow readiness evidence must declare containsIdentifiers=false.'
}

$from = [datetimeoffset]::Parse([string]$evidence.from).ToUniversalTime()
$to = [datetimeoffset]::Parse([string]$evidence.to).ToUniversalTime()
$generatedAt = [datetimeoffset]::Parse([string]$evidence.generatedAt).ToUniversalTime()
if ($from -ne $fromUtc -or $to -ne $toUtc) {
    throw 'Shadow readiness window does not match independently supplied bounds.'
}
$latestInputAt = @(
    [datetimeoffset]::Parse([string]$volume.generatedAt).ToUniversalTime(),
    [datetimeoffset]::Parse([string]$runtime.generatedAt).ToUniversalTime(),
    [datetimeoffset]::Parse([string]$plans.generatedAt).ToUniversalTime()
) | Sort-Object -Descending | Select-Object -First 1
if ($generatedAt -lt $to -or $generatedAt -lt $latestInputAt -or
    $generatedAt -gt [datetimeoffset]::UtcNow.AddMinutes(5)) {
    throw 'Shadow readiness generatedAt must follow the window and every input artifact.'
}
Assert-IntegerInRange -Value $evidence.graceSeconds -Minimum 1 -Maximum 3600 `
    -Path '$shadow.graceSeconds'
if ([long]$evidence.graceSeconds -ge [long]$window.TotalSeconds) {
    throw 'Shadow readiness graceSeconds must be shorter than the window.'
}

$volumeSummary = $evidence.volumeBaseline
Assert-ExactProperties -Value $volumeSummary -Path '$shadow.volumeBaseline' -Expected @(
    'evidenceSha256', 'totalEvents', 'p95StoredRowBytes', 'peakConcurrentAppends'
)
if ($volumeSummary.evidenceSha256 -ne $volumeHash) {
    throw 'Shadow readiness does not bind the exact volume baseline bytes.'
}
Assert-IntegerInRange -Value $volumeSummary.totalEvents -Minimum 1 -Maximum 9223372036854775807 `
    -Path '$shadow.volumeBaseline.totalEvents'
Assert-IntegerInRange -Value $volumeSummary.peakConcurrentAppends -Minimum 1 -Maximum 10000000 `
    -Path '$shadow.volumeBaseline.peakConcurrentAppends'
Assert-DecimalInRange -Value $volumeSummary.p95StoredRowBytes -Minimum 1 -Maximum 1073741824 `
    -Path '$shadow.volumeBaseline.p95StoredRowBytes'
if ([long]$volumeSummary.totalEvents -ne [long]$volume.totalEvents -or
    [decimal]$volumeSummary.p95StoredRowBytes -ne [decimal]$volume.p95StoredRowBytes -or
    [long]$volumeSummary.peakConcurrentAppends -ne
        [long]$volume.concurrencyEvidence.peakConcurrentAppends) {
    throw 'Shadow readiness volume summary does not match the bound baseline.'
}

$runtimeSummary = $evidence.runtimeTelemetry
Assert-ExactProperties -Value $runtimeSummary -Path '$shadow.runtimeTelemetry' -Expected @(
    'evidenceSha256', 'querySetSha256', 'verdict', 'expectedInstances',
    'coveredInstances', 'freshnessBudgetSeconds', 'measurements'
)
if ($runtimeSummary.evidenceSha256 -ne $runtimeHash -or
    $runtimeSummary.querySetSha256 -ne $ExpectedRuntimeQuerySetSha256 -or
    $runtimeSummary.verdict -ne $runtime.verdict -or
    [long]$runtimeSummary.expectedInstances -ne [long]$runtime.expectedInstances -or
    [long]$runtimeSummary.coveredInstances -ne [long]$runtime.coveredInstances -or
    [long]$runtimeSummary.freshnessBudgetSeconds -ne [long]$runtime.freshnessBudgetSeconds) {
    throw 'Shadow readiness runtime summary does not match the bound telemetry.'
}
$runtimeMeasurementNames = @(
    'appendFailuresIncrease', 'rejectedEventsIncrease', 'outboxPollFailuresIncrease',
    'queryFailuresIncrease', 'maxOutboxOldestAgeSeconds', 'maxQuarantinedOutbox',
    'minRuntimeProbeAvailable', 'minRuntimeCoverageRatio', 'maxRuntimeMissing',
    'maxRuntimeDuplicates', 'maxRuntimeEventTypeMismatches',
    'maxRuntimeIntegrityMismatches'
)
Assert-ExactProperties -Value $runtimeSummary.measurements -Path '$shadow.runtimeTelemetry.measurements' `
    -Expected $runtimeMeasurementNames
foreach ($name in $runtimeMeasurementNames) {
    if ([decimal]$runtimeSummary.measurements.$name -ne [decimal]$runtime.measurements.$name) {
        throw "Shadow readiness runtime measurement $name does not match the bound telemetry."
    }
}

$planSummary = $evidence.queryPlans
Assert-ExactProperties -Value $planSummary -Path '$shadow.queryPlans' -Expected @(
    'evidenceSha256', 'querySetSha256', 'reviewStatus', 'reviewReference',
    'planCount', 'planHashes'
)
if ($planSummary.evidenceSha256 -ne $plansHash -or
    $planSummary.querySetSha256 -ne $ExpectedQueryPlanSetSha256 -or
    $planSummary.reviewStatus -ne $plans.reviewStatus -or
    $planSummary.reviewReference -ne $plans.reviewReference -or
    [long]$planSummary.planCount -ne @($plans.plans).Count) {
    throw 'Shadow readiness query-plan summary does not match the bound artifact.'
}
Assert-ExactProperties -Value $planSummary.planHashes -Path '$shadow.queryPlans.planHashes' `
    -Expected @('DETAIL', 'FACETS', 'LIST', 'RELATED')
foreach ($plan in @($plans.plans)) {
    $planHashProperty = $planSummary.planHashes.PSObject.Properties[[string]$plan.queryName]
    if ($null -eq $planHashProperty -or $planHashProperty.Value -ne [string]$plan.planSha256) {
        throw "Shadow readiness plan hash for $($plan.queryName) does not match the bound artifact."
    }
}

$database = $evidence.database
Assert-ExactProperties -Value $database -Path '$shadow.database' -Expected @('coverage', 'events')
$coverage = $database.coverage
Assert-ExactProperties -Value $coverage -Path '$shadow.database.coverage' -Expected @(
    'expectedEvents', 'actualEvents', 'missingEvents', 'duplicateEvents',
    'eventTypeMismatches', 'integrityMismatches', 'pendingExpectations',
    'coverageRatio', 'p95ProjectionLagSeconds', 'maxProjectionLagSeconds'
)
foreach ($name in @(
    'expectedEvents', 'actualEvents', 'missingEvents', 'duplicateEvents',
    'eventTypeMismatches', 'integrityMismatches', 'pendingExpectations'
)) {
    Assert-IntegerInRange -Value $coverage.$name -Minimum 0 -Maximum 9223372036854775807 `
        -Path "`$shadow.database.coverage.$name"
}
Assert-DecimalInRange -Value $coverage.coverageRatio -Minimum 0 -Maximum 1 `
    -Path '$shadow.database.coverage.coverageRatio'
Assert-DecimalInRange -Value $coverage.p95ProjectionLagSeconds -Minimum 0 -Maximum 2678400 `
    -Path '$shadow.database.coverage.p95ProjectionLagSeconds'
Assert-DecimalInRange -Value $coverage.maxProjectionLagSeconds -Minimum 0 -Maximum 2678400 `
    -Path '$shadow.database.coverage.maxProjectionLagSeconds'
if ([decimal]$coverage.p95ProjectionLagSeconds -gt [decimal]$coverage.maxProjectionLagSeconds) {
    throw 'Shadow projection p95 lag cannot exceed max lag.'
}
if ([long]$coverage.expectedEvents -ne
    [long]$coverage.actualEvents + [long]$coverage.missingEvents +
        [long]$coverage.duplicateEvents + [long]$coverage.eventTypeMismatches +
        [long]$coverage.integrityMismatches) {
    throw 'Shadow coverage classifications must sum to expectedEvents.'
}

$events = $database.events
Assert-ExactProperties -Value $events -Path '$shadow.database.events' -Expected @(
    'totalEvents', 'p95StoredRowBytes', 'maxStoredRowBytes', 'sourceCount'
)
Assert-IntegerInRange -Value $events.totalEvents -Minimum 0 -Maximum 9223372036854775807 `
    -Path '$shadow.database.events.totalEvents'
Assert-DecimalInRange -Value $events.p95StoredRowBytes -Minimum 0 -Maximum 1073741824 `
    -Path '$shadow.database.events.p95StoredRowBytes'
Assert-IntegerInRange -Value $events.maxStoredRowBytes -Minimum 0 -Maximum 1073741824 `
    -Path '$shadow.database.events.maxStoredRowBytes'
Assert-IntegerInRange -Value $events.sourceCount -Minimum 0 -Maximum 1000000 `
    -Path '$shadow.database.events.sourceCount'
if ([decimal]$events.p95StoredRowBytes -gt [decimal]$events.maxStoredRowBytes) {
    throw 'Shadow event p95 size cannot exceed max size.'
}
if ([long]$events.sourceCount -gt [long]$events.totalEvents) {
    throw 'Shadow event sourceCount cannot exceed totalEvents.'
}
if ([long]$events.totalEvents -ne [long]$volume.totalEvents -or
    [math]::Abs([double]([decimal]$events.p95StoredRowBytes -
        [decimal]$volume.p95StoredRowBytes)) -gt 0.01d) {
    throw 'Shadow database event profile does not match the exact-window volume baseline.'
}

$databaseHealthy = [long]$coverage.expectedEvents -gt 0 -and
    [long]$coverage.actualEvents -eq [long]$coverage.expectedEvents -and
    [long]$coverage.missingEvents -eq 0 -and
    [long]$coverage.duplicateEvents -eq 0 -and
    [long]$coverage.eventTypeMismatches -eq 0 -and
    [long]$coverage.integrityMismatches -eq 0 -and
    [decimal]$coverage.coverageRatio -eq 1 -and
    [decimal]$coverage.p95ProjectionLagSeconds -le [long]$runtime.freshnessBudgetSeconds -and
    [decimal]$coverage.maxProjectionLagSeconds -le [long]$runtime.freshnessBudgetSeconds -and
    [long]$events.totalEvents -gt 0 -and [long]$events.sourceCount -gt 0 -and
    [decimal]$events.p95StoredRowBytes -gt 0 -and [long]$events.maxStoredRowBytes -gt 0
$runtimeHealthy = $runtime.verdict -eq 'PASS'
$plansApproved = $plans.reviewStatus -eq 'APPROVED'
$expectedVerdict = if (-not $databaseHealthy -or -not $runtimeHealthy) {
    'FAIL'
} elseif (-not $plansApproved) {
    'REVIEW_REQUIRED'
} else {
    'PASS'
}
if ($evidence.verdict -ne $expectedVerdict) {
    throw "Shadow readiness verdict must be $expectedVerdict for the bound evidence."
}

$mandatoryLimitations = @(
    'Shadow baseline does not prove dark deploy, owner approval, production enablement or observation.',
    'Approval authenticity remains external to this artifact.'
)
$expectedLimitations = @($mandatoryLimitations)
if ($expectedVerdict -eq 'FAIL') { $expectedLimitations += 'One or more shadow readiness criteria failed.' }
if ($expectedVerdict -eq 'REVIEW_REQUIRED') { $expectedLimitations += 'DBA query-plan review is pending.' }
$actualLimitations = @($evidence.limitations)
if ($actualLimitations.Count -ne $expectedLimitations.Count -or
    @(Compare-Object -ReferenceObject $expectedLimitations -DifferenceObject $actualLimitations).Count -ne 0) {
    throw 'Shadow readiness limitations do not match the computed verdict boundary.'
}
if ($RequirePass -and $expectedVerdict -ne 'PASS') {
    throw 'Shadow readiness evidence is not PASS.'
}

Write-Information 'Audit shadow readiness evidence is structurally and semantically consistent.' `
    -InformationAction Continue
