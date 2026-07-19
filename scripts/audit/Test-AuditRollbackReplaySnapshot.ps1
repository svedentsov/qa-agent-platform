[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$SnapshotPath,

    [Parameter(Mandatory = $true)]
    [ValidateSet('BEFORE', 'AFTER')]
    [string]$ExpectedPhase,

    [Parameter(Mandatory = $true)]
    [ValidateSet('STAGE', 'ISOLATED_RESTORE')]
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
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$ExpectedSqlSha256,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$ExpectedTargetBindingSha256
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

function Assert-NonNegativeLong {
    param([object]$Value, [string]$Path)
    try { $parsed = [long]$Value } catch { throw "$Path must be an integer." }
    if ($parsed -lt 0) { throw "$Path must be non-negative." }
    return $parsed
}

$absolutePath = [System.IO.Path]::GetFullPath($SnapshotPath)
$item = Get-Item -LiteralPath $absolutePath -Force
if ($item.PSIsContainer -or $item.LinkType -or
    (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0)) {
    throw 'Rollback/replay snapshot must be a regular non-link file.'
}
if ($item.Length -le 0 -or $item.Length -gt 128KB) {
    throw 'Rollback/replay snapshot size must be between 1 byte and 128 KiB.'
}

$snapshot = Get-Content -LiteralPath $absolutePath -Raw -Encoding UTF8 | ConvertFrom-Json
Assert-ExactProperties -Value $snapshot -Path '$snapshot' -Expected @(
    'schemaVersion', 'evidenceType', 'phase', 'environment', 'commitId', 'buildId',
    'changeReference', 'generatedAt', 'querySha256', 'targetBindingSha256',
    'target', 'database', 'containsIdentifiers', 'releaseEvidence'
)
Assert-ExactProperties -Value $snapshot.target -Path '$snapshot.target' -Expected @(
    'rows', 'terminalStatus', 'replayCount', 'canonicalRows', 'canonicalTypeMatches',
    'canonicalIntegrityMismatches', 'replayTimestampRecorded', 'replayOperatorRecorded'
)
Assert-ExactProperties -Value $snapshot.database -Path '$snapshot.database' -Expected @(
    'canonicalEvents', 'outboxRows', 'totalReplayCount', 'rowsWithReplay',
    'publishedOutbox', 'quarantinedOutbox', 'claimableOutbox', 'processingOutbox',
    'publishedWithoutEvent', 'integrityMismatches', 'duplicateSourceIdentities'
)

if ([long]$snapshot.schemaVersion -ne 1 -or
    $snapshot.evidenceType -ne 'AUDIT_ROLLBACK_REPLAY_RESTRICTED_SNAPSHOT') {
    throw 'Rollback/replay snapshot contract is invalid.'
}
if ($snapshot.phase -ne $ExpectedPhase -or $snapshot.environment -ne $ExpectedEnvironment -or
    $snapshot.commitId -ne $ExpectedCommitId -or $snapshot.buildId -ne $ExpectedBuildId -or
    $snapshot.changeReference -ne $ExpectedChangeReference) {
    throw 'Rollback/replay snapshot binding does not match trusted inputs.'
}
if ($snapshot.querySha256 -ne $ExpectedSqlSha256 -or
    $snapshot.targetBindingSha256 -ne $ExpectedTargetBindingSha256) {
    throw 'Rollback/replay snapshot query or target byte binding is invalid.'
}
[void][datetimeoffset]::Parse([string]$snapshot.generatedAt)
if ($snapshot.containsIdentifiers -isnot [bool] -or -not $snapshot.containsIdentifiers -or
    $snapshot.releaseEvidence -isnot [bool] -or $snapshot.releaseEvidence) {
    throw 'Rollback/replay snapshot must remain restricted and outside release evidence.'
}

$targetCounts = @('rows', 'replayCount', 'canonicalRows', 'canonicalTypeMatches',
    'canonicalIntegrityMismatches')
foreach ($field in $targetCounts) {
    [void](Assert-NonNegativeLong -Value $snapshot.target.$field -Path "`$snapshot.target.$field")
}
foreach ($field in @('replayTimestampRecorded', 'replayOperatorRecorded')) {
    if ($snapshot.target.$field -isnot [bool]) { throw "`$snapshot.target.$field must be boolean." }
}
foreach ($field in $snapshot.database.PSObject.Properties.Name) {
    [void](Assert-NonNegativeLong -Value $snapshot.database.$field -Path "`$snapshot.database.$field")
}

if ([long]$snapshot.target.rows -ne 1) { throw 'Exact rollback/replay target must resolve to one row.' }
if ([long]$snapshot.target.canonicalTypeMatches -ne [long]$snapshot.target.canonicalRows -or
    [long]$snapshot.target.canonicalIntegrityMismatches -ne 0) {
    throw 'Rollback/replay target canonical projection is structurally inconsistent.'
}
if ($snapshot.target.replayTimestampRecorded -ne $snapshot.target.replayOperatorRecorded) {
    throw 'Rollback/replay timestamp/operator markers are inconsistent.'
}
if ([long]$snapshot.target.replayCount -eq 0 -and $snapshot.target.replayTimestampRecorded) {
    throw 'Unreplayed target cannot have replay attribution markers.'
}
if ([long]$snapshot.target.replayCount -gt 0 -and -not $snapshot.target.replayTimestampRecorded) {
    throw 'Replayed target must have replay attribution markers.'
}

if ($ExpectedPhase -eq 'BEFORE') {
    if ($snapshot.target.terminalStatus -ne 'QUARANTINED') {
        throw 'BEFORE rollback/replay snapshot must target a quarantined row.'
    }
    if ([long]$snapshot.target.canonicalRows -gt 1) {
        throw 'BEFORE rollback/replay target has more than one canonical row.'
    }
} else {
    if ($snapshot.target.terminalStatus -ne 'PUBLISHED' -or
        [long]$snapshot.target.canonicalRows -ne 1 -or
        -not $snapshot.target.replayTimestampRecorded) {
        throw 'AFTER rollback/replay snapshot must prove one published canonical target.'
    }
}

Write-Information 'Audit rollback/replay restricted snapshot is structurally consistent.' `
    -InformationAction Continue
