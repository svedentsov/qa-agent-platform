[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$EvidencePath,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{40}([0-9a-f]{24})?$')]
    [string]$ExpectedCommitId,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9._:-]{2,127}$')]
    [string]$ExpectedBuildId,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[a-z0-9][a-z0-9._-]{2,127}$')]
    [string]$ExpectedArtifactId,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$ExpectedProducedAt,

    [string]$BeforeSnapshotPath,

    [string]$AfterSnapshotPath,

    [string]$RuntimeStatePath,

    [switch]$RequireSourceBindings
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Assert-ExactProperties {
    param(
        [Parameter(Mandatory = $true)][object]$Value,
        [Parameter(Mandatory = $true)][string[]]$Expected,
        [Parameter(Mandatory = $true)][string]$Path
    )
    $actual = @($Value.PSObject.Properties.Name | Sort-Object)
    $wanted = @($Expected | Sort-Object)
    if (@(Compare-Object -ReferenceObject $wanted -DifferenceObject $actual).Count -ne 0) {
        throw "$Path properties must be exactly: $($wanted -join ', ')."
    }
}

function Assert-SafeEvidenceNode {
    param([object]$Value, [string]$Path)
    if ($null -eq $Value) { return }
    if ($Value -is [string]) {
        if ([string]::IsNullOrWhiteSpace($Value) -or
            $Value -match '(?i)(^|[^a-z0-9])(tbd|todo|pending|replace[-_ ]?with|change[-_ ]?me|placeholder)([^a-z0-9]|$)') {
            throw "Placeholder or blank text is forbidden at $Path."
        }
        return
    }
    if ($Value -is [pscustomobject]) {
        $forbidden = @(
            'password', 'secret', 'token', 'payload', 'prompt', 'response', 'credential',
            'authorization', 'cookie', 'email', 'actorid', 'userid', 'targetid', 'eventid',
            'sourceeventid', 'sessionid', 'requestid', 'correlationid', 'traceid', 'runid'
        )
        foreach ($property in $Value.PSObject.Properties) {
            $normalized = ($property.Name -replace '[_-]', '').ToLowerInvariant()
            if ($normalized -in $forbidden) {
                throw "Sensitive or high-cardinality field is forbidden at $Path.$($property.Name)."
            }
            Assert-SafeEvidenceNode -Value $property.Value -Path "$Path.$($property.Name)"
        }
        return
    }
    if ($Value -is [System.Collections.IEnumerable] -and $Value -isnot [string]) {
        $index = 0
        foreach ($item in $Value) {
            Assert-SafeEvidenceNode -Value $item -Path "$Path[$index]"
            $index++
        }
    }
}

function Assert-Sha256 {
    param([object]$Value, [string]$Path)
    if ([string]$Value -notmatch '^[0-9a-f]{64}$') { throw "$Path must be lowercase SHA-256." }
}

$absolutePath = [System.IO.Path]::GetFullPath($EvidencePath)
$item = Get-Item -LiteralPath $absolutePath -Force
if ($item.PSIsContainer -or $item.LinkType) { throw 'Evidence must be a regular non-link file.' }
if ($item.Length -le 0 -or $item.Length -gt 1MB) { throw 'Evidence size must be between 1 byte and 1 MiB.' }

$evidence = Get-Content -Raw -Encoding UTF8 -LiteralPath $absolutePath | ConvertFrom-Json
Assert-ExactProperties -Value $evidence -Path '$artifact' -Expected @(
    'schemaVersion', 'evidenceType', 'artifactId', 'artifactType', 'subject',
    'environment', 'commitId', 'buildId', 'producedAt', 'status', 'details'
)
Assert-SafeEvidenceNode -Value $evidence -Path '$artifact'

if ([int]$evidence.schemaVersion -ne 1) { throw 'schemaVersion must be 1.' }
if ($evidence.evidenceType -ne 'AUDIT_ROLLBACK_REPLAY_DRILL') { throw 'evidenceType is invalid.' }
if ($evidence.artifactType -ne 'ROLLBACK_DRILL') { throw 'artifactType is invalid.' }
if ($evidence.artifactId -ne $ExpectedArtifactId) { throw 'artifactId does not match the manifest entry.' }
if ($evidence.subject -ne 'rollbackReplay') { throw 'subject must be rollbackReplay.' }
if ($evidence.environment -notin @('STAGE', 'ISOLATED_RESTORE')) {
    throw 'Rollback drill is allowed only in stage/isolated restore.'
}
if ($evidence.commitId -ne $ExpectedCommitId) { throw 'commitId does not match the trusted release binding.' }
if ($evidence.buildId -ne $ExpectedBuildId) { throw 'buildId does not match the trusted release binding.' }
if ($evidence.status -ne 'PASSED') { throw 'Rollback drill status must be PASSED.' }

$produced = [datetimeoffset]::Parse([string]$evidence.producedAt).ToUniversalTime()
if ($produced -ne $ExpectedProducedAt.ToUniversalTime()) {
    throw 'producedAt does not match the manifest entry.'
}

$details = $evidence.details
Assert-ExactProperties -Value $details -Path '$artifact.details' -Expected @(
    'changeReference', 'startedAt', 'finishedAt', 'flags', 'before', 'afterRollback',
    'replay', 'databaseEvidence', 'reconciliationHealthy', 'canonicalEvidenceDeleted',
    'owner', 'signOff', 'decisionReference'
)
Assert-ExactProperties -Value $details.flags -Path '$artifact.details.flags' -Expected @(
    'rolloutPhase', 'uiEnabled', 'exportEnabled', 'outboxProjectorEnabled',
    'agentRuntimeProjectorEnabled', 'agentOpsLegacyProjectorEnabled',
    'legacyAgentHistoryProjectorEnabled', 'scheduleProjectorEnabled'
)
Assert-ExactProperties -Value $details.before -Path '$artifact.details.before' -Expected @(
    'canonicalEvents', 'outboxRows', 'totalReplayCount', 'quarantinedOutbox',
    'publishedOutbox'
)
Assert-ExactProperties -Value $details.afterRollback -Path '$artifact.details.afterRollback' -Expected @(
    'canonicalEvents', 'outboxRows', 'totalReplayCount', 'quarantinedOutbox',
    'publishedOutbox'
)
Assert-ExactProperties -Value $details.replay -Path '$artifact.details.replay' -Expected @(
    'exactItemOnly', 'replayCountDelta', 'canonicalRowsForSource', 'terminalStatus'
)
Assert-ExactProperties -Value $details.databaseEvidence -Path '$artifact.details.databaseEvidence' `
    -Expected @(
        'querySha256', 'beforeSnapshotSha256', 'afterSnapshotSha256',
        'runtimeStateSha256', 'targetBindingMatched', 'containsIdentifiers',
        'restrictedSnapshotsIncluded'
    )

$started = [datetimeoffset]::Parse([string]$details.startedAt).ToUniversalTime()
$finished = [datetimeoffset]::Parse([string]$details.finishedAt).ToUniversalTime()
if ($finished -le $started -or $finished -gt $produced) { throw 'Rollback drill timestamps are invalid.' }
if ($details.flags.rolloutPhase -ne 'ROLLBACK') { throw 'Rollback phase was not recorded.' }
foreach ($flag in @(
    'uiEnabled',
    'exportEnabled',
    'outboxProjectorEnabled',
    'agentRuntimeProjectorEnabled',
    'agentOpsLegacyProjectorEnabled',
    'legacyAgentHistoryProjectorEnabled',
    'scheduleProjectorEnabled'
)) {
    if ($details.flags.$flag) { throw "Rollback must disable $flag." }
}
foreach ($section in @('before', 'afterRollback')) {
    foreach ($field in @(
        'canonicalEvents', 'outboxRows', 'totalReplayCount', 'quarantinedOutbox',
        'publishedOutbox'
    )) {
        if ([long]$details.$section.$field -lt 0) {
            throw "Rollback count $section.$field must be non-negative."
        }
    }
}
if ([long]$details.afterRollback.canonicalEvents -lt [long]$details.before.canonicalEvents) {
    throw 'Rollback deleted canonical evidence.'
}
if ([long]$details.afterRollback.outboxRows -ne [long]$details.before.outboxRows) {
    throw 'Rollback/replay must preserve the exact durable outbox row count.'
}
if ([long]$details.afterRollback.totalReplayCount -
        [long]$details.before.totalReplayCount -ne 1) {
    throw 'Database-wide replay count must increase exactly once.'
}
if ([long]$details.before.quarantinedOutbox -ne 1 -or
    [long]$details.afterRollback.quarantinedOutbox -ne 0) {
    throw 'Rollback/replay must resolve the one isolated quarantined row.'
}
if ([long]$details.afterRollback.publishedOutbox -
        [long]$details.before.publishedOutbox -ne 1) {
    throw 'Rollback/replay must publish exactly one outbox row.'
}
if (-not $details.replay.exactItemOnly) { throw 'Replay was not bounded to one exact item.' }
if ([int]$details.replay.replayCountDelta -ne 1) { throw 'Replay count must increase exactly once.' }
if ([int]$details.replay.canonicalRowsForSource -ne 1) {
    throw 'Replay must retain exactly one canonical source identity.'
}
if ($details.replay.terminalStatus -ne 'PUBLISHED') { throw 'Replayed item is not published.' }
foreach ($field in @('querySha256', 'beforeSnapshotSha256', 'afterSnapshotSha256',
    'runtimeStateSha256')) {
    Assert-Sha256 -Value $details.databaseEvidence.$field `
        -Path "`$artifact.details.databaseEvidence.$field"
}
if (-not $details.databaseEvidence.targetBindingMatched -or
    $details.databaseEvidence.containsIdentifiers -or
    $details.databaseEvidence.restrictedSnapshotsIncluded) {
    throw 'Rollback/replay database evidence privacy or target binding is invalid.'
}
if (-not $details.reconciliationHealthy) { throw 'Post-replay reconciliation is not healthy.' }
if ($details.canonicalEvidenceDeleted) { throw 'Evidence reports canonical deletion.' }
if ($details.signOff -ne 'APPROVED') { throw 'Rollback drill is not approved.' }

if ($RequireSourceBindings) {
    foreach ($sourcePath in @($BeforeSnapshotPath, $AfterSnapshotPath, $RuntimeStatePath)) {
        if ([string]::IsNullOrWhiteSpace($sourcePath)) {
            throw 'All rollback/replay source paths are required for byte binding.'
        }
    }
    $absoluteBefore = [System.IO.Path]::GetFullPath($BeforeSnapshotPath)
    $absoluteAfter = [System.IO.Path]::GetFullPath($AfterSnapshotPath)
    $absoluteState = [System.IO.Path]::GetFullPath($RuntimeStatePath)
    if ((Get-FileHash -LiteralPath $absoluteBefore -Algorithm SHA256).Hash.ToLowerInvariant() -ne
            $details.databaseEvidence.beforeSnapshotSha256 -or
        (Get-FileHash -LiteralPath $absoluteAfter -Algorithm SHA256).Hash.ToLowerInvariant() -ne
            $details.databaseEvidence.afterSnapshotSha256 -or
        (Get-FileHash -LiteralPath $absoluteState -Algorithm SHA256).Hash.ToLowerInvariant() -ne
            $details.databaseEvidence.runtimeStateSha256) {
        throw 'Rollback/replay source file SHA-256 binding is invalid.'
    }
    $before = Get-Content -LiteralPath $absoluteBefore -Raw -Encoding UTF8 | ConvertFrom-Json
    $after = Get-Content -LiteralPath $absoluteAfter -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($before.targetBindingSha256 -ne $after.targetBindingSha256) {
        throw 'Rollback/replay restricted snapshots bind different targets.'
    }
    $snapshotValidator = Join-Path $PSScriptRoot 'Test-AuditRollbackReplaySnapshot.ps1'
    $stateValidator = Join-Path $PSScriptRoot 'Test-AuditRollbackRuntimeState.ps1'
    & $snapshotValidator -SnapshotPath $absoluteBefore -ExpectedPhase BEFORE `
        -ExpectedEnvironment $evidence.environment -ExpectedCommitId $ExpectedCommitId `
        -ExpectedBuildId $ExpectedBuildId -ExpectedChangeReference $details.changeReference `
        -ExpectedSqlSha256 $details.databaseEvidence.querySha256 `
        -ExpectedTargetBindingSha256 $before.targetBindingSha256
    & $snapshotValidator -SnapshotPath $absoluteAfter -ExpectedPhase AFTER `
        -ExpectedEnvironment $evidence.environment -ExpectedCommitId $ExpectedCommitId `
        -ExpectedBuildId $ExpectedBuildId -ExpectedChangeReference $details.changeReference `
        -ExpectedSqlSha256 $details.databaseEvidence.querySha256 `
        -ExpectedTargetBindingSha256 $before.targetBindingSha256
    & $stateValidator -StatePath $absoluteState -ExpectedEnvironment $evidence.environment `
        -ExpectedCommitId $ExpectedCommitId -ExpectedBuildId $ExpectedBuildId `
        -ExpectedChangeReference $details.changeReference
    $beforeGenerated = [datetimeoffset]::Parse([string]$before.generatedAt).ToUniversalTime()
    $afterGenerated = [datetimeoffset]::Parse([string]$after.generatedAt).ToUniversalTime()
    $state = Get-Content -LiteralPath $absoluteState -Raw -Encoding UTF8 | ConvertFrom-Json
    $stateObserved = [datetimeoffset]::Parse([string]$state.observedAt).ToUniversalTime()
    if ($beforeGenerated -gt $started -or $afterGenerated -lt $finished -or
        $stateObserved -lt $started -or $stateObserved -gt $finished) {
        throw 'Rollback/replay source evidence does not bracket the drill interval.'
    }
}

Write-Information 'Audit rollback/replay artifact is structurally and semantically consistent.' -InformationAction Continue
