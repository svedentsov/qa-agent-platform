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
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9_.:/-]{2,119}$')]
    [string]$ApprovalReference,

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

    [string]$DatabaseHost = 'localhost',

    [ValidateRange(1, 65535)]
    [int]$DatabasePort = 5432,

    [ValidatePattern('^[A-Za-z0-9_][A-Za-z0-9_.-]{0,62}$')]
    [string]$DatabaseName = 'ragdb',

    [ValidatePattern('^[A-Za-z0-9_][A-Za-z0-9_.-]{0,62}$')]
    [string]$DatabaseUser = 'qa_runtime',

    [string]$OutputPath = 'build/reports/audit-backfill-reconciliation.json',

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

function Assert-RegularFile {
    param([string]$Path, [long]$MaximumBytes, [string]$Description)
    $item = Get-Item -LiteralPath $Path -Force
    if ($item.PSIsContainer -or $item.LinkType -or
        (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0)) {
        throw "$Description must be a regular non-link file."
    }
    if ($item.Length -le 0 -or $item.Length -gt $MaximumBytes) {
        throw "$Description has an invalid size."
    }
}

function Read-RestrictedCheckpoint {
    param([string]$Path, [datetimeoffset]$ExpectedGeneratedAt, [string]$Description)
    Assert-RegularFile -Path $Path -MaximumBytes 32KB -Description $Description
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
        GeneratedAt = $generatedAt
        UpperOccurredAt = $upperOccurredAt
        UpperEventId = $upperEventId
    }
}

$psql = Get-Command psql -ErrorAction Stop
$sqlFile = [System.IO.Path]::GetFullPath((
    Join-Path $PSScriptRoot '..\..\docker\postgres\maintenance\report-audit-backfill-reconciliation.sql'
))
$reportValidator = Join-Path $PSScriptRoot 'Test-AuditIamBackfillRunReport.ps1'
$evidenceValidator = Join-Path $PSScriptRoot 'Test-AuditBackfillReconciliationEvidence.ps1'
foreach ($requiredPath in @($sqlFile, $reportValidator, $evidenceValidator)) {
    if (-not (Test-Path -LiteralPath $requiredPath -PathType Leaf)) {
        throw "Required Audit backfill evidence asset is absent: $requiredPath"
    }
}
$querySha256 = Get-ArtifactSha256 -Path $sqlFile

$absoluteExecutionReports = @($ExecutionReportPaths | ForEach-Object {
    [System.IO.Path]::GetFullPath($_)
})
if (@($absoluteExecutionReports | Select-Object -Unique).Count -ne $absoluteExecutionReports.Count) {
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
$totalWrittenEvents = 0L
$totalConflictingEvents = 0L
$totalUnmappableRows = 0L
foreach ($path in $absoluteExecutionReports) {
    & $reportValidator -ReportPath $path -RequireExplicitSnapshot -RequireWrite
    $report = Get-Content -LiteralPath $path -Raw -Encoding UTF8 | ConvertFrom-Json
    $executionReports += $report
    $executionHashes += Get-ArtifactSha256 -Path $path
    $totalWrittenEvents += [long]$report.writtenEvents
    $totalConflictingEvents += [long]$report.conflictingEvents
    $totalUnmappableRows += [long]$report.unmappableRows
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
foreach ($execution in $executionReports) {
    if ([datetimeoffset]::Parse([string]$execution.generatedAt).ToUniversalTime() -gt
        $reconciliationGeneratedAt) {
        throw 'Backfill execution reports must precede the final reconciliation report.'
    }
}

$absoluteCheckpoint = [System.IO.Path]::GetFullPath($SnapshotCheckpointPath)
$finalCheckpoint = Read-RestrictedCheckpoint -Path $absoluteCheckpoint `
    -ExpectedGeneratedAt $reconciliationGeneratedAt `
    -Description 'IAM Audit backfill final restricted checkpoint'
if (-not [bool]$finalCheckpoint.Document.exhausted) {
    throw 'Restricted checkpoint is not an exhausted non-release IAM Audit snapshot checkpoint.'
}
$snapshotUpperOccurredAt = $finalCheckpoint.UpperOccurredAt
$snapshotUpperEventId = $finalCheckpoint.UpperEventId
$finalCheckpointHash = Get-ArtifactSha256 -Path $absoluteCheckpoint
$executionCheckpointHashes = @()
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
        $executionCheckpoint.UpperOccurredAt -ne $snapshotUpperOccurredAt -or
        $executionCheckpoint.UpperEventId -ne $snapshotUpperEventId) {
        throw 'Every IAM Audit backfill execution report must bind the final frozen snapshot.'
    }
    $executionCheckpointHashes += Get-ArtifactSha256 -Path $absoluteExecutionCheckpoints[$index]
}

$absoluteOutput = [System.IO.Path]::GetFullPath($OutputPath)
$outputDirectory = Split-Path -Parent $absoluteOutput
New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
$temporaryOutput = Join-Path $outputDirectory (
    ".$([System.IO.Path]::GetFileName($absoluteOutput)).$([guid]::NewGuid().ToString('N')).tmp"
)

$previousPassword = $env:PGPASSWORD
try {
    if ([string]::IsNullOrWhiteSpace($env:PGPASSWORD)) {
        if ([string]::IsNullOrWhiteSpace($env:QA_DB_RUNTIME_PASSWORD)) {
            throw 'Set PGPASSWORD or QA_DB_RUNTIME_PASSWORD from the secret manager.'
        }
        $env:PGPASSWORD = $env:QA_DB_RUNTIME_PASSWORD
    }
    $arguments = @(
        '--no-psqlrc', '--quiet', '--tuples-only', '--no-align',
        '--host', $DatabaseHost, '--port', $DatabasePort,
        '--dbname', $DatabaseName, '--username', $DatabaseUser,
        '--set', "snapshot_upper_occurred_at=$($snapshotUpperOccurredAt.ToString('O'))",
        '--set', "snapshot_upper_event_id=$($snapshotUpperEventId.ToString())",
        '--file', $sqlFile
    )
    $result = & $psql.Source @arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Audit backfill reconciliation query failed with exit code $LASTEXITCODE."
    }
    $json = ($result -join [Environment]::NewLine).Trim()
    if ([string]::IsNullOrWhiteSpace($json)) {
        throw 'Audit backfill reconciliation query returned an empty result.'
    }
    $raw = $json | ConvertFrom-Json
    Assert-ExactProperties -Value $raw -Path '$rawBackfillReconciliation' -Expected @(
        'evidenceType', 'generatedAt', 'snapshotBounded', 'reconciliation',
        'containsIdentifiers'
    )
    $databaseFields = @(
        'legacy_rows', 'canonical_events', 'canonical_source_rows',
        'source_rows_without_canonical', 'backfilled_events', 'native_events',
        'other_provenance_events', 'duplicate_source_identities', 'integrity_mismatches',
        'published_outbox_without_event', 'claimable_outbox', 'processing_outbox',
        'quarantined_outbox', 'missing_retention_completion_events', 'orphan_iam_events'
    )
    Assert-ExactProperties -Value $raw.reconciliation -Path '$rawBackfillReconciliation.reconciliation' `
        -Expected $databaseFields
    if ($raw.evidenceType -ne 'AUDIT_BACKFILL_RECONCILIATION_RAW_PROBE' -or
        $raw.snapshotBounded -isnot [bool] -or -not $raw.snapshotBounded -or
        $raw.containsIdentifiers -isnot [bool] -or $raw.containsIdentifiers) {
        throw 'Audit backfill reconciliation query returned an invalid contract.'
    }

    $database = [ordered]@{
        legacyRows = [long]$raw.reconciliation.legacy_rows
        canonicalEvents = [long]$raw.reconciliation.canonical_events
        canonicalSourceRows = [long]$raw.reconciliation.canonical_source_rows
        sourceRowsWithoutCanonical = [long]$raw.reconciliation.source_rows_without_canonical
        backfilledEvents = [long]$raw.reconciliation.backfilled_events
        nativeEvents = [long]$raw.reconciliation.native_events
        otherProvenanceEvents = [long]$raw.reconciliation.other_provenance_events
        duplicateSourceIdentities = [long]$raw.reconciliation.duplicate_source_identities
        integrityMismatches = [long]$raw.reconciliation.integrity_mismatches
        publishedOutboxWithoutEvent = [long]$raw.reconciliation.published_outbox_without_event
        claimableOutbox = [long]$raw.reconciliation.claimable_outbox
        processingOutbox = [long]$raw.reconciliation.processing_outbox
        quarantinedOutbox = [long]$raw.reconciliation.quarantined_outbox
        missingRetentionCompletionEvents = [long]$raw.reconciliation.missing_retention_completion_events
        orphanIamEvents = [long]$raw.reconciliation.orphan_iam_events
    }
    foreach ($value in $database.Values) {
        if ([long]$value -lt 0) { throw 'Audit backfill reconciliation returned a negative count.' }
    }

    $executionHealthy = $totalConflictingEvents -eq 0 -and $totalUnmappableRows -eq 0
    $databaseHealthy = $database.legacyRows -eq [long]$reconciliation.scannedRows -and
        $database.canonicalEvents -eq [long]$reconciliation.actualEvents -and
        $database.canonicalSourceRows -eq $database.legacyRows -and
        $database.sourceRowsWithoutCanonical -eq 0 -and
        $database.canonicalEvents -eq ($database.backfilledEvents + $database.nativeEvents +
            $database.otherProvenanceEvents) -and
        $database.duplicateSourceIdentities -eq 0 -and $database.integrityMismatches -eq 0 -and
        $database.publishedOutboxWithoutEvent -eq 0 -and $database.claimableOutbox -eq 0 -and
        $database.processingOutbox -eq 0 -and $database.quarantinedOutbox -eq 0 -and
        $database.missingRetentionCompletionEvents -eq 0 -and $database.orphanIamEvents -eq 0
    $verdict = if ($executionHealthy -and $databaseHealthy) { 'PASS' } else { 'FAIL' }

    $evidence = [ordered]@{
        schemaVersion = 1
        evidenceType = 'AUDIT_IAM_BACKFILL_RECONCILIATION'
        status = 'COMPLETE'
        verdict = $verdict
        environment = $Environment
        commitId = $CommitId
        buildId = $BuildId
        changeReference = $ChangeReference
        approvalReference = $ApprovalReference
        generatedAt = ([datetimeoffset]::Parse([string]$raw.generatedAt).ToUniversalTime().ToString('O'))
        querySha256 = $querySha256
        execution = [ordered]@{
            reportCount = $executionReports.Count
            reportSha256 = @($executionHashes)
            checkpointSha256 = @($executionCheckpointHashes)
            totalWrittenEvents = $totalWrittenEvents
            totalConflictingEvents = $totalConflictingEvents
            totalUnmappableRows = $totalUnmappableRows
            allExplicitSnapshot = $true
            allHealthy = $executionHealthy
        }
        reconciliationReport = [ordered]@{
            evidenceSha256 = $reconciliationHash
            checkpointSha256 = $finalCheckpointHash
            generatedAt = $reconciliationGeneratedAt.ToString('O')
            scannedRows = [long]$reconciliation.scannedRows
            expectedEvents = [long]$reconciliation.expectedEvents
            actualEvents = [long]$reconciliation.actualEvents
            missingEvents = [long]$reconciliation.missingEvents
            eligibleEvents = [long]$reconciliation.eligibleEvents
            coverageComplete = [bool]$reconciliation.coverageComplete
        }
        database = $database
        containsIdentifiers = $false
        limitations = @(
            'Approval authenticity remains external to this artifact.',
            'Restricted checkpoint coordinates are consumed only by the reviewed query and are excluded from evidence.'
        )
    }
    [System.IO.File]::WriteAllText(
        $temporaryOutput,
        ($evidence | ConvertTo-Json -Depth 12),
        [System.Text.UTF8Encoding]::new($false)
    )

    $validationArguments = @{
        EvidencePath = $temporaryOutput
        ExecutionReportPaths = $absoluteExecutionReports
        ExecutionCheckpointPaths = $absoluteExecutionCheckpoints
        ReconciliationReportPath = $absoluteReconciliation
        SnapshotCheckpointPath = $absoluteCheckpoint
        ExpectedEnvironment = $Environment
        ExpectedCommitId = $CommitId
        ExpectedBuildId = $BuildId
        ExpectedChangeReference = $ChangeReference
        ExpectedApprovalReference = $ApprovalReference
        ExpectedSqlSha256 = $querySha256
    }
    if ($RequirePass) { $validationArguments.RequirePass = $true }
    & $evidenceValidator @validationArguments

    Move-Item -LiteralPath $temporaryOutput -Destination $absoluteOutput -Force
    Write-Information "Audit backfill reconciliation evidence written to $absoluteOutput" `
        -InformationAction Continue
} finally {
    if ($null -eq $previousPassword) { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue }
    else { $env:PGPASSWORD = $previousPassword }
    Remove-Item -LiteralPath $temporaryOutput -Force -ErrorAction SilentlyContinue
}
