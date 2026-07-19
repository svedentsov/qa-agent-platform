[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$ReportPath,

    [switch]$RequireExplicitSnapshot,

    [switch]$RequireWrite,

    [switch]$RequireFinalReconciliation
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

function Assert-Boolean {
    param([object]$Value, [string]$Path)
    if ($Value -isnot [bool]) { throw "$Path must be a JSON boolean." }
}

$absoluteReport = [System.IO.Path]::GetFullPath($ReportPath)
$item = Get-Item -LiteralPath $absoluteReport -Force
if ($item.PSIsContainer -or $item.LinkType -or
    (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0)) {
    throw 'IAM Audit backfill report must be a regular non-link file.'
}
if ($item.Length -le 0 -or $item.Length -gt 64KB) {
    throw 'IAM Audit backfill report size must be between 1 byte and 64 KiB.'
}

$rawText = Get-Content -LiteralPath $absoluteReport -Raw -Encoding UTF8
if ($rawText -match '(?i)\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b' -or
    $rawText -match '(?i)\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}\b') {
    throw 'IAM Audit backfill report contains a raw identifier.'
}

$report = $rawText | ConvertFrom-Json
$fields = @(
    'schemaVersion', 'evidenceType', 'generatedAt', 'dryRun', 'explicitSnapshotBound',
    'snapshotAvailable', 'exhausted', 'healthy', 'resumeRequired', 'batchSize',
    'maxBatches', 'batches', 'scannedRows', 'mappedEvents', 'eligibleEvents',
    'writtenEvents', 'skippedNativeEvents', 'skippedExistingBackfillEvents',
    'skippedOtherExistingEvents', 'conflictingEvents', 'unmappableRows',
    'unmappableByCode', 'expectedEvents', 'actualEvents', 'missingEvents',
    'coverageKnown', 'coverageComplete', 'containsIdentifiers'
)
Assert-ExactProperties -Value $report -Expected $fields -Path '$backfillReport'
Assert-IntegerInRange -Value $report.schemaVersion -Minimum 1 -Maximum 1 `
    -Path '$backfillReport.schemaVersion'
if ($report.evidenceType -ne 'AUDIT_IAM_BACKFILL_RUN_REPORT') {
    throw 'Backfill report evidenceType must be AUDIT_IAM_BACKFILL_RUN_REPORT.'
}
$generatedAt = [datetimeoffset]::Parse([string]$report.generatedAt).ToUniversalTime()
if ($generatedAt -gt [datetimeoffset]::UtcNow.AddMinutes(5)) {
    throw 'Backfill report generatedAt is in the future.'
}

foreach ($name in @(
    'dryRun', 'explicitSnapshotBound', 'snapshotAvailable', 'exhausted', 'healthy',
    'resumeRequired', 'coverageKnown', 'coverageComplete', 'containsIdentifiers'
)) {
    Assert-Boolean -Value $report.$name -Path "`$backfillReport.$name"
}
if ($report.containsIdentifiers) {
    throw 'IAM Audit backfill report must declare containsIdentifiers=false.'
}

Assert-IntegerInRange -Value $report.batchSize -Minimum 1 -Maximum 1000 `
    -Path '$backfillReport.batchSize'
Assert-IntegerInRange -Value $report.maxBatches -Minimum 1 -Maximum 10000 `
    -Path '$backfillReport.maxBatches'
foreach ($name in @(
    'batches', 'scannedRows', 'mappedEvents', 'eligibleEvents', 'writtenEvents',
    'skippedNativeEvents', 'skippedExistingBackfillEvents',
    'skippedOtherExistingEvents', 'conflictingEvents', 'unmappableRows',
    'expectedEvents', 'actualEvents', 'missingEvents'
)) {
    Assert-IntegerInRange -Value $report.$name -Minimum 0 -Maximum 9223372036854775807 `
        -Path "`$backfillReport.$name"
}
if ([long]$report.batches -gt [long]$report.maxBatches -or
    [long]$report.scannedRows -gt ([long]$report.batches * [long]$report.batchSize)) {
    throw 'Backfill report batch/scanned arithmetic is inconsistent.'
}

$allowedCodes = @(
    'EVENT_TYPE_NOT_APPROVED', 'LEGACY_IDENTITY_UNVERIFIABLE',
    'LEGACY_OUTCOME_UNVERIFIABLE', 'LEGACY_SOURCE_UNVERIFIABLE',
    'LEGACY_TARGET_UNVERIFIABLE', 'LEGACY_METADATA_UNVERIFIABLE'
)
$unmappableTotal = 0L
foreach ($property in @($report.unmappableByCode.PSObject.Properties)) {
    if ($property.Name -notin $allowedCodes) {
        throw "Backfill report contains an unknown unmappable code: $($property.Name)."
    }
    Assert-IntegerInRange -Value $property.Value -Minimum 1 -Maximum 9223372036854775807 `
        -Path "`$backfillReport.unmappableByCode.$($property.Name)"
    $unmappableTotal += [long]$property.Value
}
if ($unmappableTotal -ne [long]$report.unmappableRows) {
    throw 'Backfill report unmappableByCode sum does not match unmappableRows.'
}

$existing = [long]$report.skippedNativeEvents +
    [long]$report.skippedExistingBackfillEvents +
    [long]$report.skippedOtherExistingEvents
$expected = [long]$report.mappedEvents
$actual = $existing + [long]$report.writtenEvents
$missing = [Math]::Max(0L, $expected - $actual)
$coverageKnown = [bool]$report.exhausted -and [long]$report.unmappableRows -eq 0
$coverageComplete = $coverageKnown -and $missing -eq 0 -and
    [long]$report.conflictingEvents -eq 0

if ([long]$report.expectedEvents -ne $expected -or
    [long]$report.actualEvents -ne $actual -or [long]$report.missingEvents -ne $missing) {
    throw 'Backfill report expected/actual/missing arithmetic is inconsistent.'
}
if ($expected -ne ([long]$report.eligibleEvents + $existing) -or
    [long]$report.writtenEvents -gt [long]$report.eligibleEvents) {
    throw 'Backfill report eligibility accounting is inconsistent.'
}
if ([bool]$report.healthy -ne ([long]$report.conflictingEvents -eq 0) -or
    [bool]$report.resumeRequired -ne (-not [bool]$report.exhausted) -or
    [bool]$report.coverageKnown -ne $coverageKnown -or
    [bool]$report.coverageComplete -ne $coverageComplete) {
    throw 'Backfill report health/coverage flags are inconsistent with its counts.'
}
if ([bool]$report.explicitSnapshotBound -and -not [bool]$report.snapshotAvailable) {
    throw 'An explicitly bounded backfill report must have an available snapshot.'
}
if ([bool]$report.dryRun -and [long]$report.writtenEvents -ne 0) {
    throw 'A dry-run backfill report must have zero writtenEvents.'
}

if ($RequireExplicitSnapshot -and
    (-not [bool]$report.explicitSnapshotBound -or -not [bool]$report.snapshotAvailable)) {
    throw 'Backfill report does not prove an explicit frozen snapshot.'
}
if ($RequireWrite -and [bool]$report.dryRun) {
    throw 'Backfill execution report must describe a write run.'
}
if ($RequireFinalReconciliation) {
    if (-not [bool]$report.dryRun -or -not [bool]$report.exhausted -or
        -not [bool]$report.coverageComplete -or [long]$report.eligibleEvents -ne 0 -or
        [long]$report.conflictingEvents -ne 0 -or [long]$report.unmappableRows -ne 0 -or
        [long]$report.missingEvents -ne 0) {
        throw 'Final backfill reconciliation report is not complete and clean.'
    }
}

Write-Information "IAM Audit backfill run report is valid: $absoluteReport" `
    -InformationAction Continue
