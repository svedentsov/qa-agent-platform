[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$EvidencePath,

    [Parameter(Mandatory = $true)]
    [ValidateCount(1, 100)]
    [string[]]$ExecutionReportPaths,

    [Parameter(Mandatory = $true)]
    [ValidateCount(1, 100)]
    [string[]]$ExecutionCheckpointPaths,

    [Parameter(Mandatory = $true)]
    [string]$ReconciliationReportPath,

    [Parameter(Mandatory = $true)]
    [string]$SnapshotCheckpointPath,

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
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9_.:/-]{2,119}$')]
    [string]$ExpectedApprovalReference,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$ExpectedSqlSha256,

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

function Get-ArtifactSha256 {
    param([Parameter(Mandatory = $true)][string]$Path)
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

function Read-RestrictedCheckpoint {
    param([string]$Path, [datetimeoffset]$ExpectedGeneratedAt, [string]$Description)
    $item = Get-Item -LiteralPath $Path -Force
    if ($item.PSIsContainer -or $item.LinkType -or
        (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) -or
        $item.Length -le 0 -or $item.Length -gt 32KB) {
        throw "$Description must be a bounded regular non-link file."
    }
    $checkpoint = Get-Content -LiteralPath $Path -Raw -Encoding UTF8 | ConvertFrom-Json
    Assert-ExactProperties -Value $checkpoint -Path '$checkpoint' -Expected @(
        'schemaVersion', 'checkpointType', 'generatedAt', 'exhausted',
        'snapshotUpperBound', 'resumeCursor', 'containsIdentifiers', 'releaseEvidence'
    )
    if ([long]$checkpoint.schemaVersion -ne 1 -or
        $checkpoint.checkpointType -ne 'AUDIT_IAM_BACKFILL_RESUME_CHECKPOINT' -or
        $checkpoint.exhausted -isnot [bool] -or
        $checkpoint.containsIdentifiers -isnot [bool] -or -not $checkpoint.containsIdentifiers -or
        $checkpoint.releaseEvidence -isnot [bool] -or $checkpoint.releaseEvidence -or
        $null -eq $checkpoint.snapshotUpperBound) {
        throw "$Description has an invalid restricted-checkpoint contract."
    }
    Assert-ExactProperties -Value $checkpoint.snapshotUpperBound `
        -Path '$checkpoint.snapshotUpperBound' -Expected @('occurredAt', 'eventId')
    $generatedAt = [datetimeoffset]::Parse([string]$checkpoint.generatedAt).ToUniversalTime()
    if ($generatedAt -ne $ExpectedGeneratedAt.ToUniversalTime()) {
        throw "$Description was not published with its aggregate report."
    }
    $upperOccurredAt = [datetimeoffset]::Parse(
        [string]$checkpoint.snapshotUpperBound.occurredAt
    ).ToUniversalTime()
    $upperEventId = [guid]::Parse([string]$checkpoint.snapshotUpperBound.eventId)
    if ($upperOccurredAt -gt $generatedAt) {
        throw "$Description snapshot upper bound is after its report."
    }
    if ($null -ne $checkpoint.resumeCursor) {
        Assert-ExactProperties -Value $checkpoint.resumeCursor -Path '$checkpoint.resumeCursor' `
            -Expected @('occurredAt', 'eventId')
        [void][datetimeoffset]::Parse([string]$checkpoint.resumeCursor.occurredAt)
        [void][guid]::Parse([string]$checkpoint.resumeCursor.eventId)
    }
    if ([bool]$checkpoint.exhausted -eq ($null -ne $checkpoint.resumeCursor)) {
        throw "$Description exhausted/resumeCursor fields are inconsistent."
    }
    return [pscustomobject]@{
        Document = $checkpoint
        UpperOccurredAt = $upperOccurredAt
        UpperEventId = $upperEventId
    }
}

$scriptDirectory = Split-Path -Parent $MyInvocation.MyCommand.Path
$reportValidator = Join-Path $scriptDirectory 'Test-AuditIamBackfillRunReport.ps1'
$absoluteExecutionReports = @($ExecutionReportPaths | ForEach-Object {
    [System.IO.Path]::GetFullPath($_)
})
if (@($absoluteExecutionReports | Select-Object -Unique).Count -ne
        $absoluteExecutionReports.Count) {
    throw 'IAM Audit backfill execution report paths must be unique.'
}
$absoluteExecutionCheckpoints = @($ExecutionCheckpointPaths | ForEach-Object {
    [System.IO.Path]::GetFullPath($_)
})
if ($absoluteExecutionCheckpoints.Count -ne $absoluteExecutionReports.Count -or
    @($absoluteExecutionCheckpoints | Select-Object -Unique).Count -ne
        $absoluteExecutionCheckpoints.Count) {
    throw 'IAM Audit backfill execution checkpoint inventory must match unique execution reports.'
}
$executionReports = @()
$executionHashes = @()
$executionCheckpointHashes = @()
$totalWritten = 0L
$totalConflicts = 0L
$totalUnmappable = 0L
$latestInputAt = [datetimeoffset]::MinValue
foreach ($path in $absoluteExecutionReports) {
    & $reportValidator -ReportPath $path -RequireExplicitSnapshot -RequireWrite
    $report = Get-Content -LiteralPath $path -Raw -Encoding UTF8 | ConvertFrom-Json
    $executionReports += $report
    $executionHashes += Get-ArtifactSha256 -Path $path
    $totalWritten += [long]$report.writtenEvents
    $totalConflicts += [long]$report.conflictingEvents
    $totalUnmappable += [long]$report.unmappableRows
    $generatedAt = [datetimeoffset]::Parse([string]$report.generatedAt).ToUniversalTime()
    if ($generatedAt -gt $latestInputAt) { $latestInputAt = $generatedAt }
}

$absoluteReconciliation = [System.IO.Path]::GetFullPath($ReconciliationReportPath)
& $reportValidator -ReportPath $absoluteReconciliation -RequireExplicitSnapshot `
    -RequireFinalReconciliation
$reconciliation = Get-Content -LiteralPath $absoluteReconciliation -Raw -Encoding UTF8 |
    ConvertFrom-Json
$reconciliationHash = Get-ArtifactSha256 -Path $absoluteReconciliation
$reconciliationGeneratedAt = [datetimeoffset]::Parse(
    [string]$reconciliation.generatedAt
).ToUniversalTime()
if ($reconciliationGeneratedAt -gt $latestInputAt) { $latestInputAt = $reconciliationGeneratedAt }
$absoluteFinalCheckpoint = [System.IO.Path]::GetFullPath($SnapshotCheckpointPath)
$finalCheckpoint = Read-RestrictedCheckpoint -Path $absoluteFinalCheckpoint `
    -ExpectedGeneratedAt $reconciliationGeneratedAt `
    -Description 'IAM Audit backfill final restricted checkpoint'
if (-not [bool]$finalCheckpoint.Document.exhausted) {
    throw 'Final IAM Audit backfill checkpoint must be exhausted.'
}
for ($index = 0; $index -lt $executionReports.Count; $index++) {
    $executionGeneratedAt = [datetimeoffset]::Parse(
        [string]$executionReports[$index].generatedAt
    ).ToUniversalTime()
    $executionCheckpoint = Read-RestrictedCheckpoint `
        -Path $absoluteExecutionCheckpoints[$index] `
        -ExpectedGeneratedAt $executionGeneratedAt `
        -Description "IAM Audit backfill execution checkpoint $index"
    if ([bool]$executionCheckpoint.Document.exhausted -ne
            [bool]$executionReports[$index].exhausted -or
        $executionCheckpoint.UpperOccurredAt -ne $finalCheckpoint.UpperOccurredAt -or
        $executionCheckpoint.UpperEventId -ne $finalCheckpoint.UpperEventId) {
        throw 'Every IAM Audit backfill execution report must bind the final frozen snapshot.'
    }
    $executionCheckpointHashes += Get-ArtifactSha256 -Path $absoluteExecutionCheckpoints[$index]
}
$finalCheckpointHash = Get-ArtifactSha256 -Path $absoluteFinalCheckpoint

$absoluteEvidence = [System.IO.Path]::GetFullPath($EvidencePath)
$item = Get-Item -LiteralPath $absoluteEvidence -Force
if ($item.PSIsContainer -or $item.LinkType -or
    (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0)) {
    throw 'Audit backfill reconciliation evidence must be a regular non-link file.'
}
if ($item.Length -le 0 -or $item.Length -gt 256KB) {
    throw 'Audit backfill reconciliation evidence size must be between 1 byte and 256 KiB.'
}
$rawText = Get-Content -LiteralPath $absoluteEvidence -Raw -Encoding UTF8
if ($rawText -match '(?i)\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b' -or
    $rawText -match '(?i)\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}\b') {
    throw 'Audit backfill reconciliation evidence contains a raw identifier.'
}
$evidence = $rawText | ConvertFrom-Json
Assert-ExactProperties -Value $evidence -Path '$backfillReconciliation' -Expected @(
    'schemaVersion', 'evidenceType', 'status', 'verdict', 'environment', 'commitId',
    'buildId', 'changeReference', 'approvalReference', 'generatedAt', 'querySha256',
    'execution', 'reconciliationReport', 'database', 'containsIdentifiers', 'limitations'
)
Assert-IntegerInRange -Value $evidence.schemaVersion -Minimum 1 -Maximum 1 `
    -Path '$backfillReconciliation.schemaVersion'
if ($evidence.evidenceType -ne 'AUDIT_IAM_BACKFILL_RECONCILIATION' -or
    $evidence.status -ne 'COMPLETE' -or $evidence.verdict -notin @('PASS', 'FAIL')) {
    throw 'Audit backfill reconciliation evidence type/status/verdict is invalid.'
}
if ($evidence.environment -ne $ExpectedEnvironment -or
    $evidence.commitId -ne $ExpectedCommitId -or $evidence.buildId -ne $ExpectedBuildId -or
    $evidence.changeReference -ne $ExpectedChangeReference -or
    $evidence.approvalReference -ne $ExpectedApprovalReference) {
    throw 'Audit backfill reconciliation trusted binding does not match.'
}
if ($evidence.querySha256 -ne $ExpectedSqlSha256) {
    throw 'Audit backfill reconciliation querySha256 does not match reviewed SQL.'
}
if ($evidence.containsIdentifiers -isnot [bool] -or $evidence.containsIdentifiers) {
    throw 'Audit backfill reconciliation must declare containsIdentifiers=false.'
}
$generatedAt = [datetimeoffset]::Parse([string]$evidence.generatedAt).ToUniversalTime()
if ($generatedAt -lt $latestInputAt -or $generatedAt -gt [datetimeoffset]::UtcNow.AddMinutes(5)) {
    throw 'Audit backfill reconciliation generatedAt does not follow its bound reports.'
}

Assert-ExactProperties -Value $evidence.execution -Path '$backfillReconciliation.execution' `
    -Expected @(
        'reportCount', 'reportSha256', 'checkpointSha256', 'totalWrittenEvents', 'totalConflictingEvents',
        'totalUnmappableRows', 'allExplicitSnapshot', 'allHealthy'
    )
Assert-IntegerInRange -Value $evidence.execution.reportCount -Minimum 1 -Maximum 100 `
    -Path '$backfillReconciliation.execution.reportCount'
if ([long]$evidence.execution.reportCount -ne $executionReports.Count -or
    @($evidence.execution.reportSha256).Count -ne $executionHashes.Count -or
    @($evidence.execution.checkpointSha256).Count -ne $executionCheckpointHashes.Count) {
    throw 'Audit backfill reconciliation execution report inventory does not match inputs.'
}
for ($index = 0; $index -lt $executionHashes.Count; $index++) {
    if (@($evidence.execution.reportSha256)[$index] -ne $executionHashes[$index] -or
        @($evidence.execution.checkpointSha256)[$index] -ne
            $executionCheckpointHashes[$index]) {
        throw 'Audit backfill reconciliation does not bind the exact execution report/checkpoint bytes.'
    }
}
foreach ($name in @('totalWrittenEvents', 'totalConflictingEvents', 'totalUnmappableRows')) {
    Assert-IntegerInRange -Value $evidence.execution.$name -Minimum 0 `
        -Maximum 9223372036854775807 -Path "`$backfillReconciliation.execution.$name"
}
if ([long]$evidence.execution.totalWrittenEvents -ne $totalWritten -or
    [long]$evidence.execution.totalConflictingEvents -ne $totalConflicts -or
    [long]$evidence.execution.totalUnmappableRows -ne $totalUnmappable -or
    $evidence.execution.allExplicitSnapshot -isnot [bool] -or
    -not $evidence.execution.allExplicitSnapshot -or
    $evidence.execution.allHealthy -isnot [bool] -or
    [bool]$evidence.execution.allHealthy -ne ($totalConflicts -eq 0 -and $totalUnmappable -eq 0)) {
    throw 'Audit backfill reconciliation execution summary is inconsistent.'
}

Assert-ExactProperties -Value $evidence.reconciliationReport `
    -Path '$backfillReconciliation.reconciliationReport' -Expected @(
        'evidenceSha256', 'checkpointSha256', 'generatedAt', 'scannedRows', 'expectedEvents', 'actualEvents',
        'missingEvents', 'eligibleEvents', 'coverageComplete'
    )
if ($evidence.reconciliationReport.evidenceSha256 -ne $reconciliationHash -or
    $evidence.reconciliationReport.checkpointSha256 -ne $finalCheckpointHash -or
    [datetimeoffset]::Parse([string]$evidence.reconciliationReport.generatedAt).ToUniversalTime() -ne
        $reconciliationGeneratedAt) {
    throw 'Audit backfill reconciliation does not bind the final report bytes/time.'
}
foreach ($name in @('scannedRows', 'expectedEvents', 'actualEvents', 'missingEvents', 'eligibleEvents')) {
    Assert-IntegerInRange -Value $evidence.reconciliationReport.$name -Minimum 0 `
        -Maximum 9223372036854775807 -Path "`$backfillReconciliation.reconciliationReport.$name"
    if ([long]$evidence.reconciliationReport.$name -ne [long]$reconciliation.$name) {
        throw "Audit backfill reconciliation final report field $name does not match."
    }
}
if ($evidence.reconciliationReport.coverageComplete -isnot [bool] -or
    [bool]$evidence.reconciliationReport.coverageComplete -ne
        [bool]$reconciliation.coverageComplete) {
    throw 'Audit backfill reconciliation coverageComplete does not match the final report.'
}

$databaseFields = @(
    'legacyRows', 'canonicalEvents', 'canonicalSourceRows', 'sourceRowsWithoutCanonical',
    'backfilledEvents', 'nativeEvents', 'otherProvenanceEvents',
    'duplicateSourceIdentities', 'integrityMismatches', 'publishedOutboxWithoutEvent',
    'claimableOutbox', 'processingOutbox', 'quarantinedOutbox',
    'missingRetentionCompletionEvents', 'orphanIamEvents'
)
Assert-ExactProperties -Value $evidence.database -Path '$backfillReconciliation.database' `
    -Expected $databaseFields
foreach ($name in $databaseFields) {
    Assert-IntegerInRange -Value $evidence.database.$name -Minimum 0 `
        -Maximum 9223372036854775807 -Path "`$backfillReconciliation.database.$name"
}
$database = $evidence.database
if ([long]$database.canonicalEvents -ne (
        [long]$database.backfilledEvents + [long]$database.nativeEvents +
        [long]$database.otherProvenanceEvents
    ) -or [long]$database.canonicalSourceRows -gt [long]$database.legacyRows -or
    [long]$database.sourceRowsWithoutCanonical -ne (
        [long]$database.legacyRows - [long]$database.canonicalSourceRows
    )) {
    throw 'Audit backfill reconciliation database accounting is inconsistent.'
}
$executionHealthy = $totalConflicts -eq 0 -and $totalUnmappable -eq 0
$databaseHealthy = [long]$database.legacyRows -eq [long]$reconciliation.scannedRows -and
    [long]$database.canonicalEvents -eq [long]$reconciliation.actualEvents -and
    [long]$database.canonicalSourceRows -eq [long]$database.legacyRows -and
    [long]$database.sourceRowsWithoutCanonical -eq 0 -and
    [long]$database.duplicateSourceIdentities -eq 0 -and [long]$database.integrityMismatches -eq 0 -and
    [long]$database.publishedOutboxWithoutEvent -eq 0 -and [long]$database.claimableOutbox -eq 0 -and
    [long]$database.processingOutbox -eq 0 -and [long]$database.quarantinedOutbox -eq 0 -and
    [long]$database.missingRetentionCompletionEvents -eq 0 -and [long]$database.orphanIamEvents -eq 0
$expectedVerdict = if ($executionHealthy -and $databaseHealthy) { 'PASS' } else { 'FAIL' }
if ($evidence.verdict -ne $expectedVerdict) {
    throw 'Audit backfill reconciliation verdict contradicts its counts.'
}
if (@($evidence.limitations).Count -lt 2 -or
    @($evidence.limitations) -notcontains 'Approval authenticity remains external to this artifact.' -or
    @($evidence.limitations) -notcontains
        'Restricted checkpoint coordinates are consumed only by the reviewed query and are excluded from evidence.') {
    throw 'Audit backfill reconciliation limitations are incomplete.'
}
if ($RequirePass -and $evidence.verdict -ne 'PASS') {
    throw 'Audit backfill reconciliation evidence is not PASS.'
}

Write-Information "Audit backfill reconciliation evidence is valid: $absoluteEvidence" `
    -InformationAction Continue
