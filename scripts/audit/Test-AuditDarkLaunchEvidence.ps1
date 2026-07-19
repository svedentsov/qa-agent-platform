[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$EvidencePath,

    [Parameter(Mandatory = $true)]
    [string]$RuntimeStatePath,

    [Parameter(Mandatory = $true)]
    [string]$ShadowReadinessPath,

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
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9_.:/-]{2,119}$')]
    [string]$ExpectedChangeReference,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$ExpectedFrom,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$ExpectedTo,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$ExpectedShadowSqlSha256,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$ExpectedRuntimeQuerySetSha256,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$ExpectedQueryPlanSetSha256,

    [switch]$RequireSourceBindings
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

function Get-ArtifactSha256 {
    param([Parameter(Mandatory = $true)][string]$Path)
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

$fromUtc = $ExpectedFrom.ToUniversalTime()
$toUtc = $ExpectedTo.ToUniversalTime()
if ($toUtc -le $fromUtc) { throw 'Expected dark-launch evidence window must be positive.' }

$scriptDirectory = Split-Path -Parent $MyInvocation.MyCommand.Path
$runtimeValidator = Join-Path $scriptDirectory 'Test-AuditDarkLaunchRuntimeState.ps1'
$shadowValidator = Join-Path $scriptDirectory 'Test-AuditShadowReadinessEvidence.ps1'
$absoluteRuntimeState = [System.IO.Path]::GetFullPath($RuntimeStatePath)
$absoluteShadow = [System.IO.Path]::GetFullPath($ShadowReadinessPath)
$absoluteVolume = [System.IO.Path]::GetFullPath($VolumeBaselinePath)
$absoluteTelemetry = [System.IO.Path]::GetFullPath($RuntimeTelemetryPath)
$absolutePlans = [System.IO.Path]::GetFullPath($QueryPlanEvidencePath)

& $runtimeValidator -StatePath $absoluteRuntimeState -ExpectedEnvironment $ExpectedEnvironment `
    -ExpectedCommitId $ExpectedCommitId -ExpectedBuildId $ExpectedBuildId `
    -ExpectedChangeReference $ExpectedChangeReference
& $shadowValidator -EvidencePath $absoluteShadow -VolumeBaselinePath $absoluteVolume `
    -RuntimeTelemetryPath $absoluteTelemetry -QueryPlanEvidencePath $absolutePlans `
    -ExpectedEnvironment $ExpectedEnvironment -ExpectedCommitId $ExpectedCommitId `
    -ExpectedBuildId $ExpectedBuildId -ExpectedFrom $fromUtc -ExpectedTo $toUtc `
    -ExpectedSqlSha256 $ExpectedShadowSqlSha256 `
    -ExpectedRuntimeQuerySetSha256 $ExpectedRuntimeQuerySetSha256 `
    -ExpectedQueryPlanSetSha256 $ExpectedQueryPlanSetSha256 -RequirePass

$runtimeState = Get-Content -LiteralPath $absoluteRuntimeState -Raw -Encoding UTF8 | ConvertFrom-Json
$shadow = Get-Content -LiteralPath $absoluteShadow -Raw -Encoding UTF8 | ConvertFrom-Json
$absoluteEvidence = [System.IO.Path]::GetFullPath($EvidencePath)
$item = Get-Item -LiteralPath $absoluteEvidence -Force
if ($item.PSIsContainer -or $item.LinkType -or
    (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) -or
    $item.Length -le 0 -or $item.Length -gt 512KB) {
    throw 'Dark-launch evidence must be a bounded regular non-link file.'
}
$evidence = Get-Content -LiteralPath $absoluteEvidence -Raw -Encoding UTF8 | ConvertFrom-Json

Assert-ExactProperties -Value $evidence -Path '$darkLaunch' -Expected @(
    'schemaVersion', 'evidenceType', 'status', 'verdict', 'environment', 'commitId',
    'buildId', 'changeReference', 'generatedAt', 'from', 'to', 'runtimeState',
    'shadowReadiness', 'containsIdentifiers', 'limitations'
)
Assert-ExactProperties -Value $evidence.runtimeState -Path '$darkLaunch.runtimeState' -Expected @(
    'evidenceSha256', 'observedAt', 'source', 'deployment', 'flags'
)
Assert-ExactProperties -Value $evidence.shadowReadiness -Path '$darkLaunch.shadowReadiness' -Expected @(
    'evidenceSha256', 'verdict', 'expectedEvents', 'actualEvents', 'coverageRatio',
    'p95ProjectionLagSeconds', 'rejectedEventsIncrease', 'totalEvents',
    'p95StoredRowBytes', 'queryPlanReviewStatus'
)
if ([long]$evidence.schemaVersion -ne 1 -or
    $evidence.evidenceType -ne 'AUDIT_DARK_LAUNCH_READINESS' -or
    $evidence.status -ne 'COMPLETE' -or $evidence.verdict -ne 'PASS') {
    throw 'Dark-launch evidence must be a COMPLETE PASS schema-v1 readiness artifact.'
}
if ($evidence.environment -ne $ExpectedEnvironment -or
    $evidence.commitId -ne $ExpectedCommitId -or $evidence.buildId -ne $ExpectedBuildId -or
    $evidence.changeReference -ne $ExpectedChangeReference) {
    throw 'Dark-launch evidence does not match trusted rollout bindings.'
}
if ([datetimeoffset]::Parse([string]$evidence.from).ToUniversalTime() -ne $fromUtc -or
    [datetimeoffset]::Parse([string]$evidence.to).ToUniversalTime() -ne $toUtc) {
    throw 'Dark-launch evidence window does not match trusted bounds.'
}

$runtimeObservedAt = [datetimeoffset]::Parse([string]$runtimeState.observedAt).ToUniversalTime()
$generatedAt = [datetimeoffset]::Parse([string]$evidence.generatedAt).ToUniversalTime()
$shadowGeneratedAt = [datetimeoffset]::Parse([string]$shadow.generatedAt).ToUniversalTime()
if ($runtimeObservedAt -lt $fromUtc -or $runtimeObservedAt -gt $toUtc.AddMinutes(5)) {
    throw 'Dark-launch runtime state is outside the measured window and closeout allowance.'
}
if ($generatedAt -lt $shadowGeneratedAt -or $generatedAt -lt $runtimeObservedAt -or
    $generatedAt -gt [datetimeoffset]::UtcNow.AddMinutes(5)) {
    throw 'Dark-launch generatedAt must follow every bound input and cannot be in the future.'
}

$runtimeSummary = $evidence.runtimeState
if ($runtimeSummary.observedAt -ne $runtimeObservedAt.ToString('O') -or
    $runtimeSummary.source -ne $runtimeState.source) {
    throw 'Dark-launch runtime summary does not match the bound runtime state.'
}
Assert-ExactProperties -Value $runtimeSummary.deployment -Path '$darkLaunch.runtimeState.deployment' `
    -Expected @('expectedInstances', 'observedInstances', 'readyInstances', 'configurationDigestCount')
Assert-ExactProperties -Value $runtimeSummary.flags -Path '$darkLaunch.runtimeState.flags' `
    -Expected @(
        'rolloutPhase', 'schemaReady', 'canonicalWriterEnabled', 'legacyReadsEnabled',
        'uiEnabled', 'exportEnabled', 'outboxProjectorEnabled',
        'agentRuntimeProjectorEnabled', 'agentOpsLegacyProjectorEnabled',
        'legacyAgentHistoryProjectorEnabled', 'scheduleProjectorEnabled',
        'retentionCommandEnabled', 'replayCommandEnabled', 'repairCommandEnabled',
        'backfillCommandEnabled', 'reconciliationCommandEnabled'
    )
foreach ($field in $runtimeState.deployment.PSObject.Properties.Name) {
    if ([long]$runtimeSummary.deployment.$field -ne [long]$runtimeState.deployment.$field) {
        throw "Dark-launch deployment summary $field does not match the bound state."
    }
}
foreach ($field in $runtimeState.flags.PSObject.Properties.Name) {
    if ($runtimeSummary.flags.$field -ne $runtimeState.flags.$field) {
        throw "Dark-launch flag summary $field does not match the bound state."
    }
}

$shadowSummary = $evidence.shadowReadiness
if ($shadowSummary.verdict -ne 'PASS' -or
    [long]$shadowSummary.expectedEvents -ne [long]$shadow.database.coverage.expectedEvents -or
    [long]$shadowSummary.actualEvents -ne [long]$shadow.database.coverage.actualEvents -or
    [decimal]$shadowSummary.coverageRatio -ne [decimal]$shadow.database.coverage.coverageRatio -or
    [decimal]$shadowSummary.p95ProjectionLagSeconds -ne
        [decimal]$shadow.database.coverage.p95ProjectionLagSeconds -or
    [long]$shadowSummary.rejectedEventsIncrease -ne
        [long]$shadow.runtimeTelemetry.measurements.rejectedEventsIncrease -or
    [long]$shadowSummary.totalEvents -ne [long]$shadow.database.events.totalEvents -or
    [decimal]$shadowSummary.p95StoredRowBytes -ne [decimal]$shadow.database.events.p95StoredRowBytes -or
    $shadowSummary.queryPlanReviewStatus -ne $shadow.queryPlans.reviewStatus) {
    throw 'Dark-launch shadow summary does not match the exact bound readiness artifact.'
}

if ($RequireSourceBindings) {
    if ($runtimeSummary.evidenceSha256 -ne (Get-ArtifactSha256 -Path $absoluteRuntimeState) -or
        $shadowSummary.evidenceSha256 -ne (Get-ArtifactSha256 -Path $absoluteShadow)) {
        throw 'Dark-launch source file SHA-256 binding is invalid.'
    }
}
if ($evidence.containsIdentifiers -isnot [bool] -or $evidence.containsIdentifiers) {
    throw 'Dark-launch evidence must declare containsIdentifiers=false.'
}
$expectedLimitations = @(
    'This artifact binds supplied deployment-control-plane state to exact-window shadow evidence; it does not independently prove source authenticity or owner approval.',
    'Legacy read continuity and the actual deployment change require separate target-owned evidence.'
)
if (@($evidence.limitations).Count -ne $expectedLimitations.Count -or
    @(Compare-Object -ReferenceObject $expectedLimitations `
        -DifferenceObject @($evidence.limitations)).Count -ne 0) {
    throw 'Dark-launch evidence limitations do not preserve the external trust boundary.'
}

Write-Information 'Audit dark-launch readiness evidence is structurally and semantically consistent.' `
    -InformationAction Continue
