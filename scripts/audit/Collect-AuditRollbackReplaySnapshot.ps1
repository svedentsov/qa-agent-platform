[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('BEFORE', 'AFTER')]
    [string]$Phase,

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
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9_.:/-]{2,119}$')]
    [string]$ChangeReference,

    [Parameter(Mandatory = $true)]
    [guid]$OutboxId,

    [string]$DatabaseHost = 'localhost',

    [ValidateRange(1, 65535)]
    [int]$DatabasePort = 5432,

    [ValidatePattern('^[A-Za-z0-9_][A-Za-z0-9_.-]{0,62}$')]
    [string]$DatabaseName = 'ragdb',

    [ValidatePattern('^[A-Za-z0-9_][A-Za-z0-9_.-]{0,62}$')]
    [string]$DatabaseUser = 'qa_runtime',

    [Parameter(Mandatory = $true)]
    [string]$OutputPath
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

function Get-Sha256Text {
    param([Parameter(Mandatory = $true)][string]$Value)
    $algorithm = [System.Security.Cryptography.SHA256]::Create()
    try {
        $bytes = [System.Text.Encoding]::UTF8.GetBytes($Value)
        return ([System.BitConverter]::ToString($algorithm.ComputeHash($bytes)) -replace '-', '').ToLowerInvariant()
    } finally {
        $algorithm.Dispose()
    }
}

function Set-OwnerOnly {
    param([Parameter(Mandatory = $true)][string]$Path)
    if ($env:OS -eq 'Windows_NT') {
        $icacls = Get-Command icacls.exe -ErrorAction Stop
        $currentUser = [System.Security.Principal.WindowsIdentity]::GetCurrent().Name
        & $icacls.Source $Path '/inheritance:r' '/grant:r' "${currentUser}:(F)" | Out-Null
        if ($LASTEXITCODE -ne 0) {
            throw 'Unable to restrict rollback/replay snapshot to its Windows owner.'
        }
        return
    }
    $chmod = Get-Command chmod -ErrorAction Stop
    & $chmod.Source 600 $Path
    if ($LASTEXITCODE -ne 0) { throw 'Unable to restrict rollback/replay snapshot to its owner.' }
}

$psql = Get-Command psql -ErrorAction Stop
$sqlFile = [System.IO.Path]::GetFullPath((
    Join-Path $PSScriptRoot '..\..\docker\postgres\maintenance\report-audit-rollback-replay.sql'
))
$validator = Join-Path $PSScriptRoot 'Test-AuditRollbackReplaySnapshot.ps1'
foreach ($requiredPath in @($sqlFile, $validator)) {
    if (-not (Test-Path -LiteralPath $requiredPath -PathType Leaf)) {
        throw "Required Audit rollback/replay asset is absent: $requiredPath"
    }
}
$querySha256 = (Get-FileHash -LiteralPath $sqlFile -Algorithm SHA256).Hash.ToLowerInvariant()
$targetBindingSha256 = Get-Sha256Text -Value $OutboxId.ToString().ToLowerInvariant()

$absoluteOutput = [System.IO.Path]::GetFullPath($OutputPath)
$outputDirectory = Split-Path -Parent $absoluteOutput
if (-not (Test-Path -LiteralPath $outputDirectory -PathType Container)) {
    throw 'Restricted rollback/replay snapshot directory must be pre-provisioned.'
}
$existing = Get-Item -LiteralPath $absoluteOutput -Force -ErrorAction SilentlyContinue
if ($null -ne $existing -and ($existing.PSIsContainer -or $existing.LinkType -or
    (($existing.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0))) {
    throw 'Rollback/replay snapshot output must not be a directory or link.'
}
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
        '--set', "replay_outbox_id=$($OutboxId.ToString())",
        '--file', $sqlFile
    )
    $result = & $psql.Source @arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Audit rollback/replay snapshot query failed with exit code $LASTEXITCODE."
    }
    $json = ($result -join [Environment]::NewLine).Trim()
    if ([string]::IsNullOrWhiteSpace($json)) {
        throw 'Audit rollback/replay snapshot query returned an empty result.'
    }
    $raw = $json | ConvertFrom-Json
    Assert-ExactProperties -Value $raw -Path '$raw' -Expected @(
        'evidenceType', 'generatedAt', 'target', 'database', 'containsIdentifiers'
    )
    Assert-ExactProperties -Value $raw.target -Path '$raw.target' -Expected @(
        'rows', 'terminal_status', 'replay_count', 'canonical_rows',
        'canonical_type_matches', 'canonical_integrity_mismatches',
        'replay_timestamp_recorded', 'replay_operator_recorded'
    )
    Assert-ExactProperties -Value $raw.database -Path '$raw.database' -Expected @(
        'canonical_events', 'outbox_rows', 'total_replay_count', 'rows_with_replay',
        'published_outbox', 'quarantined_outbox', 'claimable_outbox', 'processing_outbox',
        'published_without_event', 'integrity_mismatches', 'duplicate_source_identities'
    )
    if ($raw.evidenceType -ne 'AUDIT_ROLLBACK_REPLAY_RAW_PROBE' -or
        $raw.containsIdentifiers -isnot [bool] -or $raw.containsIdentifiers) {
        throw 'Audit rollback/replay query returned an invalid privacy contract.'
    }

    $snapshot = [ordered]@{
        schemaVersion = 1
        evidenceType = 'AUDIT_ROLLBACK_REPLAY_RESTRICTED_SNAPSHOT'
        phase = $Phase
        environment = $Environment
        commitId = $CommitId
        buildId = $BuildId
        changeReference = $ChangeReference
        generatedAt = ([datetimeoffset]::Parse([string]$raw.generatedAt).ToUniversalTime().ToString('O'))
        querySha256 = $querySha256
        targetBindingSha256 = $targetBindingSha256
        target = [ordered]@{
            rows = [long]$raw.target.rows
            terminalStatus = [string]$raw.target.terminal_status
            replayCount = [long]$raw.target.replay_count
            canonicalRows = [long]$raw.target.canonical_rows
            canonicalTypeMatches = [long]$raw.target.canonical_type_matches
            canonicalIntegrityMismatches = [long]$raw.target.canonical_integrity_mismatches
            replayTimestampRecorded = [bool]$raw.target.replay_timestamp_recorded
            replayOperatorRecorded = [bool]$raw.target.replay_operator_recorded
        }
        database = [ordered]@{
            canonicalEvents = [long]$raw.database.canonical_events
            outboxRows = [long]$raw.database.outbox_rows
            totalReplayCount = [long]$raw.database.total_replay_count
            rowsWithReplay = [long]$raw.database.rows_with_replay
            publishedOutbox = [long]$raw.database.published_outbox
            quarantinedOutbox = [long]$raw.database.quarantined_outbox
            claimableOutbox = [long]$raw.database.claimable_outbox
            processingOutbox = [long]$raw.database.processing_outbox
            publishedWithoutEvent = [long]$raw.database.published_without_event
            integrityMismatches = [long]$raw.database.integrity_mismatches
            duplicateSourceIdentities = [long]$raw.database.duplicate_source_identities
        }
        containsIdentifiers = $true
        releaseEvidence = $false
    }
    [System.IO.File]::WriteAllText(
        $temporaryOutput,
        ($snapshot | ConvertTo-Json -Depth 10),
        [System.Text.UTF8Encoding]::new($false)
    )
    Set-OwnerOnly -Path $temporaryOutput
    & $validator -SnapshotPath $temporaryOutput -ExpectedPhase $Phase `
        -ExpectedEnvironment $Environment -ExpectedCommitId $CommitId `
        -ExpectedBuildId $BuildId -ExpectedChangeReference $ChangeReference `
        -ExpectedSqlSha256 $querySha256 -ExpectedTargetBindingSha256 $targetBindingSha256
    Move-Item -LiteralPath $temporaryOutput -Destination $absoluteOutput -Force
    Set-OwnerOnly -Path $absoluteOutput
    Write-Information "Restricted Audit rollback/replay $Phase snapshot published." `
        -InformationAction Continue
} finally {
    if ($null -eq $previousPassword) { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue }
    else { $env:PGPASSWORD = $previousPassword }
    Remove-Item -LiteralPath $temporaryOutput -Force -ErrorAction SilentlyContinue
}
