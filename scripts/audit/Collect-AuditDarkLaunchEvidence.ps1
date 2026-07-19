[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('STAGE', 'PRODUCTION')]
    [string]$Environment,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{40}([0-9a-f]{24})?$')]
    [string]$CommitId,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9._:-]{2,127}$')]
    [string]$BuildId,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9_.:/-]{2,119}$')]
    [string]$ChangeReference,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$From,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$To,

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
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$RuntimeQuerySetSha256,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$QueryPlanSetSha256,

    [string]$OutputPath = 'build/reports/audit-dark-launch-readiness.json'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Get-ArtifactSha256 {
    param([Parameter(Mandatory = $true)][string]$Path)
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

$fromUtc = $From.ToUniversalTime()
$toUtc = $To.ToUniversalTime()
if ($toUtc -le $fromUtc) { throw 'Dark-launch evidence window must be positive.' }

$runtimeValidator = Join-Path $PSScriptRoot 'Test-AuditDarkLaunchRuntimeState.ps1'
$shadowValidator = Join-Path $PSScriptRoot 'Test-AuditShadowReadinessEvidence.ps1'
$darkLaunchValidator = Join-Path $PSScriptRoot 'Test-AuditDarkLaunchEvidence.ps1'
$shadowSql = [System.IO.Path]::GetFullPath((
    Join-Path $PSScriptRoot '..\..\docker\postgres\maintenance\report-audit-shadow-readiness.sql'
))
foreach ($requiredPath in @($runtimeValidator, $shadowValidator, $darkLaunchValidator, $shadowSql)) {
    if (-not (Test-Path -LiteralPath $requiredPath -PathType Leaf)) {
        throw "Required Audit dark-launch asset is absent: $requiredPath"
    }
}

$absoluteRuntimeState = [System.IO.Path]::GetFullPath($RuntimeStatePath)
$absoluteShadow = [System.IO.Path]::GetFullPath($ShadowReadinessPath)
$absoluteVolume = [System.IO.Path]::GetFullPath($VolumeBaselinePath)
$absoluteTelemetry = [System.IO.Path]::GetFullPath($RuntimeTelemetryPath)
$absolutePlans = [System.IO.Path]::GetFullPath($QueryPlanEvidencePath)
$shadowSqlHash = Get-ArtifactSha256 -Path $shadowSql

& $runtimeValidator -StatePath $absoluteRuntimeState -ExpectedEnvironment $Environment `
    -ExpectedCommitId $CommitId -ExpectedBuildId $BuildId `
    -ExpectedChangeReference $ChangeReference
& $shadowValidator -EvidencePath $absoluteShadow -VolumeBaselinePath $absoluteVolume `
    -RuntimeTelemetryPath $absoluteTelemetry -QueryPlanEvidencePath $absolutePlans `
    -ExpectedEnvironment $Environment -ExpectedCommitId $CommitId -ExpectedBuildId $BuildId `
    -ExpectedFrom $fromUtc -ExpectedTo $toUtc -ExpectedSqlSha256 $shadowSqlHash `
    -ExpectedRuntimeQuerySetSha256 $RuntimeQuerySetSha256 `
    -ExpectedQueryPlanSetSha256 $QueryPlanSetSha256 -RequirePass

$runtimeState = Get-Content -LiteralPath $absoluteRuntimeState -Raw -Encoding UTF8 | ConvertFrom-Json
$shadow = Get-Content -LiteralPath $absoluteShadow -Raw -Encoding UTF8 | ConvertFrom-Json
$runtimeObservedAt = [datetimeoffset]::Parse([string]$runtimeState.observedAt).ToUniversalTime()
if ($runtimeObservedAt -lt $fromUtc -or $runtimeObservedAt -gt $toUtc.AddMinutes(5)) {
    throw 'Dark-launch runtime state must be observed within the measured window or five-minute closeout.'
}

$generatedAt = [datetimeoffset]::UtcNow
$limitations = @(
    'This artifact binds supplied deployment-control-plane state to exact-window shadow evidence; it does not independently prove source authenticity or owner approval.',
    'Legacy read continuity and the actual deployment change require separate target-owned evidence.'
)
$evidence = [ordered]@{
    schemaVersion = 1
    evidenceType = 'AUDIT_DARK_LAUNCH_READINESS'
    status = 'COMPLETE'
    verdict = 'PASS'
    environment = $Environment
    commitId = $CommitId
    buildId = $BuildId
    changeReference = $ChangeReference
    generatedAt = $generatedAt.ToString('O')
    from = $fromUtc.ToString('O')
    to = $toUtc.ToString('O')
    runtimeState = [ordered]@{
        evidenceSha256 = Get-ArtifactSha256 -Path $absoluteRuntimeState
        observedAt = $runtimeObservedAt.ToString('O')
        source = [string]$runtimeState.source
        deployment = $runtimeState.deployment
        flags = $runtimeState.flags
    }
    shadowReadiness = [ordered]@{
        evidenceSha256 = Get-ArtifactSha256 -Path $absoluteShadow
        verdict = [string]$shadow.verdict
        expectedEvents = [long]$shadow.database.coverage.expectedEvents
        actualEvents = [long]$shadow.database.coverage.actualEvents
        coverageRatio = [decimal]$shadow.database.coverage.coverageRatio
        p95ProjectionLagSeconds = [decimal]$shadow.database.coverage.p95ProjectionLagSeconds
        rejectedEventsIncrease = [long]$shadow.runtimeTelemetry.measurements.rejectedEventsIncrease
        totalEvents = [long]$shadow.database.events.totalEvents
        p95StoredRowBytes = [decimal]$shadow.database.events.p95StoredRowBytes
        queryPlanReviewStatus = [string]$shadow.queryPlans.reviewStatus
    }
    containsIdentifiers = $false
    limitations = $limitations
}

$absoluteOutput = [System.IO.Path]::GetFullPath($OutputPath)
$outputDirectory = Split-Path -Parent $absoluteOutput
New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
$temporaryOutput = Join-Path $outputDirectory (
    ".$([System.IO.Path]::GetFileName($absoluteOutput)).$([guid]::NewGuid().ToString('N')).tmp"
)
try {
    [System.IO.File]::WriteAllText(
        $temporaryOutput,
        ($evidence | ConvertTo-Json -Depth 16),
        [System.Text.UTF8Encoding]::new($false)
    )
    & $darkLaunchValidator -EvidencePath $temporaryOutput `
        -RuntimeStatePath $absoluteRuntimeState -ShadowReadinessPath $absoluteShadow `
        -VolumeBaselinePath $absoluteVolume -RuntimeTelemetryPath $absoluteTelemetry `
        -QueryPlanEvidencePath $absolutePlans -ExpectedEnvironment $Environment `
        -ExpectedCommitId $CommitId -ExpectedBuildId $BuildId `
        -ExpectedChangeReference $ChangeReference -ExpectedFrom $fromUtc -ExpectedTo $toUtc `
        -ExpectedShadowSqlSha256 $shadowSqlHash `
        -ExpectedRuntimeQuerySetSha256 $RuntimeQuerySetSha256 `
        -ExpectedQueryPlanSetSha256 $QueryPlanSetSha256 -RequireSourceBindings
    Move-Item -LiteralPath $temporaryOutput -Destination $absoluteOutput -Force
    Write-Information "Audit dark-launch readiness evidence written to $absoluteOutput" `
        -InformationAction Continue
} finally {
    Remove-Item -LiteralPath $temporaryOutput -Force -ErrorAction SilentlyContinue
}
