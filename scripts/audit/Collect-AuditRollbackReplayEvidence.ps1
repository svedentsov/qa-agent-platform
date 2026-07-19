[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('STAGE', 'ISOLATED_RESTORE')]
    [string]$Environment,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{40}([0-9a-f]{24})?$')]
    [string]$CommitId,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9._:-]{2,127}$')]
    [string]$BuildId,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[a-z0-9][a-z0-9._-]{2,127}$')]
    [string]$ArtifactId,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9_.:/-]{2,119}$')]
    [string]$ChangeReference,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9_.:/ -]{2,199}$')]
    [string]$Owner,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9_.:/-]{2,511}$')]
    [string]$DecisionReference,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$StartedAt,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$FinishedAt,

    [Parameter(Mandatory = $true)]
    [string]$BeforeSnapshotPath,

    [Parameter(Mandatory = $true)]
    [string]$AfterSnapshotPath,

    [Parameter(Mandatory = $true)]
    [string]$RuntimeStatePath,

    [Parameter(Mandatory = $true)]
    [switch]$ApprovalConfirmed,

    [string]$OutputPath = 'build/reports/audit-rollback-replay.json'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if (-not $ApprovalConfirmed) { throw 'Explicit external rollback drill approval confirmation is required.' }
$started = $StartedAt.ToUniversalTime()
$finished = $FinishedAt.ToUniversalTime()
if ($finished -le $started -or ($finished - $started) -gt [timespan]::FromHours(8)) {
    throw 'Rollback/replay drill interval must be positive and no longer than eight hours.'
}

$snapshotValidator = Join-Path $PSScriptRoot 'Test-AuditRollbackReplaySnapshot.ps1'
$stateValidator = Join-Path $PSScriptRoot 'Test-AuditRollbackRuntimeState.ps1'
$evidenceValidator = Join-Path $PSScriptRoot 'Test-AuditRollbackReplayEvidence.ps1'
$sqlFile = [System.IO.Path]::GetFullPath((
    Join-Path $PSScriptRoot '..\..\docker\postgres\maintenance\report-audit-rollback-replay.sql'
))
foreach ($requiredPath in @($snapshotValidator, $stateValidator, $evidenceValidator, $sqlFile)) {
    if (-not (Test-Path -LiteralPath $requiredPath -PathType Leaf)) {
        throw "Required Audit rollback/replay evidence asset is absent: $requiredPath"
    }
}
$querySha256 = (Get-FileHash -LiteralPath $sqlFile -Algorithm SHA256).Hash.ToLowerInvariant()
$absoluteBefore = [System.IO.Path]::GetFullPath($BeforeSnapshotPath)
$absoluteAfter = [System.IO.Path]::GetFullPath($AfterSnapshotPath)
$absoluteState = [System.IO.Path]::GetFullPath($RuntimeStatePath)
if (@(@($absoluteBefore, $absoluteAfter, $absoluteState) | Select-Object -Unique).Count -ne 3) {
    throw 'Rollback/replay source evidence paths must be distinct.'
}

$beforeDocument = Get-Content -LiteralPath $absoluteBefore -Raw -Encoding UTF8 | ConvertFrom-Json
$afterDocument = Get-Content -LiteralPath $absoluteAfter -Raw -Encoding UTF8 | ConvertFrom-Json
if ($beforeDocument.targetBindingSha256 -ne $afterDocument.targetBindingSha256) {
    throw 'Rollback/replay snapshots do not bind the same exact target.'
}
$targetBinding = [string]$beforeDocument.targetBindingSha256
& $snapshotValidator -SnapshotPath $absoluteBefore -ExpectedPhase BEFORE `
    -ExpectedEnvironment $Environment -ExpectedCommitId $CommitId -ExpectedBuildId $BuildId `
    -ExpectedChangeReference $ChangeReference -ExpectedSqlSha256 $querySha256 `
    -ExpectedTargetBindingSha256 $targetBinding
& $snapshotValidator -SnapshotPath $absoluteAfter -ExpectedPhase AFTER `
    -ExpectedEnvironment $Environment -ExpectedCommitId $CommitId -ExpectedBuildId $BuildId `
    -ExpectedChangeReference $ChangeReference -ExpectedSqlSha256 $querySha256 `
    -ExpectedTargetBindingSha256 $targetBinding
& $stateValidator -StatePath $absoluteState -ExpectedEnvironment $Environment `
    -ExpectedCommitId $CommitId -ExpectedBuildId $BuildId `
    -ExpectedChangeReference $ChangeReference

$beforeGenerated = [datetimeoffset]::Parse([string]$beforeDocument.generatedAt).ToUniversalTime()
$afterGenerated = [datetimeoffset]::Parse([string]$afterDocument.generatedAt).ToUniversalTime()
$runtimeState = Get-Content -LiteralPath $absoluteState -Raw -Encoding UTF8 | ConvertFrom-Json
$stateObserved = [datetimeoffset]::Parse([string]$runtimeState.observedAt).ToUniversalTime()
if ($beforeGenerated -gt $started -or $afterGenerated -lt $finished -or
    $afterGenerated -le $beforeGenerated -or
    $stateObserved -lt $started -or $stateObserved -gt $finished) {
    throw 'Rollback/replay source evidence does not bracket the declared drill interval.'
}

$beforeTarget = $beforeDocument.target
$afterTarget = $afterDocument.target
$beforeDatabase = $beforeDocument.database
$afterDatabase = $afterDocument.database
$expectedCanonicalDelta = 1L - [long]$beforeTarget.canonicalRows
$expectedRowsWithReplayDelta = if ([long]$beforeTarget.replayCount -eq 0) { 1L } else { 0L }
$healthy =
    [long]$beforeDatabase.outboxRows -eq [long]$afterDatabase.outboxRows -and
    ([long]$afterDatabase.canonicalEvents - [long]$beforeDatabase.canonicalEvents) -eq $expectedCanonicalDelta -and
    ([long]$afterTarget.replayCount - [long]$beforeTarget.replayCount) -eq 1L -and
    ([long]$afterDatabase.totalReplayCount - [long]$beforeDatabase.totalReplayCount) -eq 1L -and
    ([long]$afterDatabase.rowsWithReplay - [long]$beforeDatabase.rowsWithReplay) -eq $expectedRowsWithReplayDelta -and
    ([long]$afterDatabase.publishedOutbox - [long]$beforeDatabase.publishedOutbox) -eq 1L -and
    [long]$beforeDatabase.quarantinedOutbox -eq 1L -and
    [long]$afterDatabase.quarantinedOutbox -eq 0L -and
    [long]$beforeDatabase.claimableOutbox -eq 0L -and
    [long]$afterDatabase.claimableOutbox -eq 0L -and
    [long]$beforeDatabase.processingOutbox -eq 0L -and
    [long]$afterDatabase.processingOutbox -eq 0L -and
    [long]$beforeDatabase.publishedWithoutEvent -eq 0L -and
    [long]$afterDatabase.publishedWithoutEvent -eq 0L -and
    [long]$beforeDatabase.integrityMismatches -eq 0L -and
    [long]$afterDatabase.integrityMismatches -eq 0L -and
    [long]$beforeDatabase.duplicateSourceIdentities -eq 0L -and
    [long]$afterDatabase.duplicateSourceIdentities -eq 0L -and
    [long]$afterTarget.canonicalRows -eq 1L -and
    [long]$afterTarget.canonicalTypeMatches -eq 1L -and
    [long]$afterTarget.canonicalIntegrityMismatches -eq 0L -and
    [string]$afterTarget.terminalStatus -eq 'PUBLISHED' -and
    [bool]$afterTarget.replayTimestampRecorded -and [bool]$afterTarget.replayOperatorRecorded
if (-not $healthy) {
    throw 'Rollback/replay database snapshots do not prove an exact healthy replay.'
}

$producedAt = [datetimeoffset]::UtcNow
$absoluteOutput = [System.IO.Path]::GetFullPath($OutputPath)
$outputDirectory = Split-Path -Parent $absoluteOutput
New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
$existing = Get-Item -LiteralPath $absoluteOutput -Force -ErrorAction SilentlyContinue
if ($null -ne $existing -and ($existing.PSIsContainer -or $existing.LinkType -or
    (($existing.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0))) {
    throw 'Rollback/replay evidence output must not be a directory or link.'
}
$temporaryOutput = Join-Path $outputDirectory (
    ".$([System.IO.Path]::GetFileName($absoluteOutput)).$([guid]::NewGuid().ToString('N')).tmp"
)
try {
    $evidence = [ordered]@{
        schemaVersion = 1
        evidenceType = 'AUDIT_ROLLBACK_REPLAY_DRILL'
        artifactId = $ArtifactId
        artifactType = 'ROLLBACK_DRILL'
        subject = 'rollbackReplay'
        environment = $Environment
        commitId = $CommitId
        buildId = $BuildId
        producedAt = $producedAt.ToString('O')
        status = 'PASSED'
        details = [ordered]@{
            changeReference = $ChangeReference
            startedAt = $started.ToString('O')
            finishedAt = $finished.ToString('O')
            flags = [ordered]@{
                rolloutPhase = [string]$runtimeState.flags.rolloutPhase
                uiEnabled = [bool]$runtimeState.flags.uiEnabled
                exportEnabled = [bool]$runtimeState.flags.exportEnabled
                outboxProjectorEnabled = [bool]$runtimeState.flags.outboxProjectorEnabled
                agentRuntimeProjectorEnabled = [bool]$runtimeState.flags.agentRuntimeProjectorEnabled
                agentOpsLegacyProjectorEnabled = [bool]$runtimeState.flags.agentOpsLegacyProjectorEnabled
                legacyAgentHistoryProjectorEnabled = [bool]$runtimeState.flags.legacyAgentHistoryProjectorEnabled
                scheduleProjectorEnabled = [bool]$runtimeState.flags.scheduleProjectorEnabled
            }
            before = [ordered]@{
                canonicalEvents = [long]$beforeDatabase.canonicalEvents
                outboxRows = [long]$beforeDatabase.outboxRows
                totalReplayCount = [long]$beforeDatabase.totalReplayCount
                quarantinedOutbox = [long]$beforeDatabase.quarantinedOutbox
                publishedOutbox = [long]$beforeDatabase.publishedOutbox
            }
            afterRollback = [ordered]@{
                canonicalEvents = [long]$afterDatabase.canonicalEvents
                outboxRows = [long]$afterDatabase.outboxRows
                totalReplayCount = [long]$afterDatabase.totalReplayCount
                quarantinedOutbox = [long]$afterDatabase.quarantinedOutbox
                publishedOutbox = [long]$afterDatabase.publishedOutbox
            }
            replay = [ordered]@{
                exactItemOnly = $true
                replayCountDelta = 1
                canonicalRowsForSource = 1
                terminalStatus = 'PUBLISHED'
            }
            databaseEvidence = [ordered]@{
                querySha256 = $querySha256
                beforeSnapshotSha256 = (Get-FileHash -LiteralPath $absoluteBefore -Algorithm SHA256).Hash.ToLowerInvariant()
                afterSnapshotSha256 = (Get-FileHash -LiteralPath $absoluteAfter -Algorithm SHA256).Hash.ToLowerInvariant()
                runtimeStateSha256 = (Get-FileHash -LiteralPath $absoluteState -Algorithm SHA256).Hash.ToLowerInvariant()
                targetBindingMatched = $true
                containsIdentifiers = $false
                restrictedSnapshotsIncluded = $false
            }
            reconciliationHealthy = $true
            canonicalEvidenceDeleted = $false
            owner = $Owner
            signOff = 'APPROVED'
            decisionReference = $DecisionReference
        }
    }
    [System.IO.File]::WriteAllText(
        $temporaryOutput,
        ($evidence | ConvertTo-Json -Depth 12),
        [System.Text.UTF8Encoding]::new($false)
    )
    & $evidenceValidator -EvidencePath $temporaryOutput -ExpectedCommitId $CommitId `
        -ExpectedBuildId $BuildId -ExpectedArtifactId $ArtifactId `
        -ExpectedProducedAt $producedAt -BeforeSnapshotPath $absoluteBefore `
        -AfterSnapshotPath $absoluteAfter -RuntimeStatePath $absoluteState `
        -RequireSourceBindings
    Move-Item -LiteralPath $temporaryOutput -Destination $absoluteOutput -Force
    Write-Information 'Audit rollback/replay composite evidence published.' `
        -InformationAction Continue
} finally {
    Remove-Item -LiteralPath $temporaryOutput -Force -ErrorAction SilentlyContinue
}
