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
    [datetimeoffset]$From,

    [datetimeoffset]$To = [datetimeoffset]::UtcNow,

    [ValidateRange(1, 3600)]
    [int]$GraceSeconds = 120,

    [Parameter(Mandatory = $true)]
    [string]$VolumeBaselinePath,

    [Parameter(Mandatory = $true)]
    [string]$RuntimeTelemetryPath,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$RuntimeQuerySetSha256,

    [Parameter(Mandatory = $true)]
    [string]$QueryPlanEvidencePath,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$QueryPlanSetSha256,

    [string]$DatabaseHost = 'localhost',

    [ValidateRange(1, 65535)]
    [int]$DatabasePort = 5432,

    [ValidatePattern('^[A-Za-z0-9_][A-Za-z0-9_.-]{0,62}$')]
    [string]$DatabaseName = 'ragdb',

    [ValidatePattern('^[A-Za-z0-9_][A-Za-z0-9_.-]{0,62}$')]
    [string]$DatabaseUser = 'qa_audit_query',

    [string]$OutputPath = 'build/reports/audit-shadow-readiness.json',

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

function Get-ArtifactSha256 {
    param([Parameter(Mandatory = $true)][string]$Path)
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

$fromUtc = $From.ToUniversalTime()
$toUtc = $To.ToUniversalTime()
$window = $toUtc - $fromUtc
if ($window -lt [timespan]::FromHours(1) -or $window -gt [timespan]::FromDays(31)) {
    throw 'Audit shadow readiness window must be between 1 hour and 31 days.'
}
if ($GraceSeconds -ge [long]$window.TotalSeconds) {
    throw 'Audit shadow readiness grace must be shorter than the window.'
}

$psql = Get-Command psql -ErrorAction Stop
$sqlFile = [System.IO.Path]::GetFullPath((
    Join-Path $PSScriptRoot '..\..\docker\postgres\maintenance\report-audit-shadow-readiness.sql'
))
$volumeValidator = Join-Path $PSScriptRoot 'Test-AuditVolumeBaselineEvidence.ps1'
$runtimeValidator = Join-Path $PSScriptRoot 'Test-AuditShadowRuntimeEvidence.ps1'
$planValidator = Join-Path $PSScriptRoot 'Test-AuditShadowQueryPlanEvidence.ps1'
$shadowValidator = Join-Path $PSScriptRoot 'Test-AuditShadowReadinessEvidence.ps1'
foreach ($requiredPath in @(
    $sqlFile, $volumeValidator, $runtimeValidator, $planValidator, $shadowValidator
)) {
    if (-not (Test-Path -LiteralPath $requiredPath -PathType Leaf)) {
        throw "Required Audit shadow-readiness asset is absent: $requiredPath"
    }
}
$querySha256 = Get-ArtifactSha256 -Path $sqlFile

$absoluteVolume = [System.IO.Path]::GetFullPath($VolumeBaselinePath)
$absoluteRuntime = [System.IO.Path]::GetFullPath($RuntimeTelemetryPath)
$absolutePlans = [System.IO.Path]::GetFullPath($QueryPlanEvidencePath)
& $volumeValidator -EvidencePath $absoluteVolume -ExpectedDatasetKind $Environment `
    -ExpectedFrom $fromUtc -ExpectedTo $toUtc -RequireComplete
& $runtimeValidator -EvidencePath $absoluteRuntime -ExpectedEnvironment $Environment `
    -ExpectedCommitId $CommitId -ExpectedBuildId $BuildId `
    -ExpectedFrom $fromUtc -ExpectedTo $toUtc `
    -ExpectedQuerySetSha256 $RuntimeQuerySetSha256
& $planValidator -EvidencePath $absolutePlans -ExpectedEnvironment $Environment `
    -ExpectedCommitId $CommitId -ExpectedBuildId $BuildId `
    -ExpectedFrom $fromUtc -ExpectedTo $toUtc `
    -ExpectedQuerySetSha256 $QueryPlanSetSha256

$volume = Get-Content -LiteralPath $absoluteVolume -Raw -Encoding UTF8 | ConvertFrom-Json
$runtime = Get-Content -LiteralPath $absoluteRuntime -Raw -Encoding UTF8 | ConvertFrom-Json
$plans = Get-Content -LiteralPath $absolutePlans -Raw -Encoding UTF8 | ConvertFrom-Json
$volumeHash = Get-ArtifactSha256 -Path $absoluteVolume
$runtimeHash = Get-ArtifactSha256 -Path $absoluteRuntime
$plansHash = Get-ArtifactSha256 -Path $absolutePlans

$absoluteOutput = [System.IO.Path]::GetFullPath($OutputPath)
$outputDirectory = Split-Path -Parent $absoluteOutput
New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
$temporaryOutput = Join-Path $outputDirectory (
    ".$([System.IO.Path]::GetFileName($absoluteOutput)).$([guid]::NewGuid().ToString('N')).tmp"
)

$previousPassword = $env:PGPASSWORD
try {
    if ([string]::IsNullOrWhiteSpace($env:PGPASSWORD)) {
        if ([string]::IsNullOrWhiteSpace($env:QA_DB_AUDIT_QUERY_PASSWORD)) {
            throw 'Set PGPASSWORD or QA_DB_AUDIT_QUERY_PASSWORD from the secret manager.'
        }
        $env:PGPASSWORD = $env:QA_DB_AUDIT_QUERY_PASSWORD
    }

    $arguments = @(
        '--no-psqlrc', '--quiet', '--tuples-only', '--no-align',
        '--host', $DatabaseHost, '--port', $DatabasePort,
        '--dbname', $DatabaseName, '--username', $DatabaseUser,
        '--set', "from_utc=$($fromUtc.ToString('O'))",
        '--set', "to_utc=$($toUtc.ToString('O'))",
        '--set', "grace_seconds=$GraceSeconds",
        '--file', $sqlFile
    )
    $result = & $psql.Source @arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Audit shadow readiness query failed with exit code $LASTEXITCODE."
    }
    $json = ($result -join [Environment]::NewLine).Trim()
    if ([string]::IsNullOrWhiteSpace($json)) {
        throw 'Audit shadow readiness query returned an empty result.'
    }
    $raw = $json | ConvertFrom-Json
    Assert-ExactProperties -Value $raw -Path '$rawShadow' -Expected @(
        'evidenceType', 'generatedAt', 'from', 'to', 'graceSeconds',
        'coverage', 'events', 'containsIdentifiers'
    )
    Assert-ExactProperties -Value $raw.coverage -Path '$rawShadow.coverage' -Expected @(
        'expected_events', 'actual_events', 'missing_events', 'duplicate_events',
        'event_type_mismatches', 'integrity_mismatches', 'pending_expectations',
        'coverage_ratio', 'p95_projection_lag_seconds', 'max_projection_lag_seconds'
    )
    Assert-ExactProperties -Value $raw.events -Path '$rawShadow.events' -Expected @(
        'total_events', 'p95_stored_row_bytes', 'max_stored_row_bytes', 'source_count'
    )
    if ($raw.evidenceType -ne 'AUDIT_SHADOW_READINESS_RAW_PROBE') {
        throw 'Audit shadow readiness query returned an unexpected evidence type.'
    }
    if ($raw.containsIdentifiers -isnot [bool] -or $raw.containsIdentifiers) {
        throw 'Audit shadow readiness query must return containsIdentifiers=false.'
    }
    if ([datetimeoffset]::Parse([string]$raw.from).ToUniversalTime() -ne $fromUtc -or
        [datetimeoffset]::Parse([string]$raw.to).ToUniversalTime() -ne $toUtc -or
        [long]$raw.graceSeconds -ne $GraceSeconds) {
        throw 'Audit shadow readiness query returned a different window or grace.'
    }

    $database = [ordered]@{
        coverage = [ordered]@{
            expectedEvents = [long]$raw.coverage.expected_events
            actualEvents = [long]$raw.coverage.actual_events
            missingEvents = [long]$raw.coverage.missing_events
            duplicateEvents = [long]$raw.coverage.duplicate_events
            eventTypeMismatches = [long]$raw.coverage.event_type_mismatches
            integrityMismatches = [long]$raw.coverage.integrity_mismatches
            pendingExpectations = [long]$raw.coverage.pending_expectations
            coverageRatio = [decimal]$raw.coverage.coverage_ratio
            p95ProjectionLagSeconds = [decimal]$raw.coverage.p95_projection_lag_seconds
            maxProjectionLagSeconds = [decimal]$raw.coverage.max_projection_lag_seconds
        }
        events = [ordered]@{
            totalEvents = [long]$raw.events.total_events
            p95StoredRowBytes = [decimal]$raw.events.p95_stored_row_bytes
            maxStoredRowBytes = [long]$raw.events.max_stored_row_bytes
            sourceCount = [long]$raw.events.source_count
        }
    }

    $coverage = $database.coverage
    $events = $database.events
    $databaseHealthy = $coverage.expectedEvents -gt 0 -and
        $coverage.actualEvents -eq $coverage.expectedEvents -and
        $coverage.missingEvents -eq 0 -and $coverage.duplicateEvents -eq 0 -and
        $coverage.eventTypeMismatches -eq 0 -and $coverage.integrityMismatches -eq 0 -and
        $coverage.coverageRatio -eq 1 -and
        $coverage.p95ProjectionLagSeconds -le [long]$runtime.freshnessBudgetSeconds -and
        $coverage.maxProjectionLagSeconds -le [long]$runtime.freshnessBudgetSeconds -and
        $events.totalEvents -gt 0 -and $events.sourceCount -gt 0 -and
        $events.p95StoredRowBytes -gt 0 -and $events.maxStoredRowBytes -gt 0
    $verdict = if (-not $databaseHealthy -or $runtime.verdict -ne 'PASS') {
        'FAIL'
    } elseif ($plans.reviewStatus -ne 'APPROVED') {
        'REVIEW_REQUIRED'
    } else {
        'PASS'
    }

    $planHashes = [ordered]@{}
    foreach ($plan in @($plans.plans | Sort-Object queryName)) {
        $planHashes[[string]$plan.queryName] = [string]$plan.planSha256
    }
    $limitations = @(
        'Shadow baseline does not prove dark deploy, owner approval, production enablement or observation.',
        'Approval authenticity remains external to this artifact.'
    )
    if ($verdict -eq 'FAIL') { $limitations += 'One or more shadow readiness criteria failed.' }
    if ($verdict -eq 'REVIEW_REQUIRED') { $limitations += 'DBA query-plan review is pending.' }

    $evidence = [ordered]@{
        schemaVersion = 1
        evidenceType = 'AUDIT_SHADOW_READINESS'
        status = 'COMPLETE'
        verdict = $verdict
        environment = $Environment
        commitId = $CommitId
        buildId = $BuildId
        generatedAt = ([datetimeoffset]::Parse([string]$raw.generatedAt).ToUniversalTime().ToString('O'))
        from = $fromUtc.ToString('O')
        to = $toUtc.ToString('O')
        graceSeconds = $GraceSeconds
        querySha256 = $querySha256
        volumeBaseline = [ordered]@{
            evidenceSha256 = $volumeHash
            totalEvents = [long]$volume.totalEvents
            p95StoredRowBytes = [decimal]$volume.p95StoredRowBytes
            peakConcurrentAppends = [long]$volume.concurrencyEvidence.peakConcurrentAppends
        }
        runtimeTelemetry = [ordered]@{
            evidenceSha256 = $runtimeHash
            querySetSha256 = [string]$runtime.querySetSha256
            verdict = [string]$runtime.verdict
            expectedInstances = [long]$runtime.expectedInstances
            coveredInstances = [long]$runtime.coveredInstances
            freshnessBudgetSeconds = [long]$runtime.freshnessBudgetSeconds
            measurements = $runtime.measurements
        }
        queryPlans = [ordered]@{
            evidenceSha256 = $plansHash
            querySetSha256 = [string]$plans.querySetSha256
            reviewStatus = [string]$plans.reviewStatus
            reviewReference = $plans.reviewReference
            planCount = @($plans.plans).Count
            planHashes = $planHashes
        }
        database = $database
        containsIdentifiers = $false
        limitations = $limitations
    }

    [System.IO.File]::WriteAllText(
        $temporaryOutput,
        ($evidence | ConvertTo-Json -Depth 16),
        [System.Text.UTF8Encoding]::new($false)
    )

    $validationArguments = @{
        EvidencePath = $temporaryOutput
        VolumeBaselinePath = $absoluteVolume
        RuntimeTelemetryPath = $absoluteRuntime
        QueryPlanEvidencePath = $absolutePlans
        ExpectedEnvironment = $Environment
        ExpectedCommitId = $CommitId
        ExpectedBuildId = $BuildId
        ExpectedFrom = $fromUtc
        ExpectedTo = $toUtc
        ExpectedSqlSha256 = $querySha256
        ExpectedRuntimeQuerySetSha256 = $RuntimeQuerySetSha256
        ExpectedQueryPlanSetSha256 = $QueryPlanSetSha256
    }
    if ($RequirePass) { $validationArguments.RequirePass = $true }
    & $shadowValidator @validationArguments

    Move-Item -LiteralPath $temporaryOutput -Destination $absoluteOutput -Force
    Write-Information "Audit shadow readiness evidence written to $absoluteOutput" `
        -InformationAction Continue
} finally {
    if ($null -eq $previousPassword) { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue }
    else { $env:PGPASSWORD = $previousPassword }
    Remove-Item -LiteralPath $temporaryOutput -Force -ErrorAction SilentlyContinue
}
