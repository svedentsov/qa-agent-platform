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
    [ValidateSet(
        'migrationUpgrade',
        'backfillReconciliation',
        'retentionPurge',
        'backupRestore',
        'failedExportCleanup',
        'alertFiringRecovery',
        'suspectedTampering'
    )]
    [string]$ExpectedDrill,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$ExpectedProducedAt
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
if ($evidence.evidenceType -ne 'AUDIT_OPERATIONAL_DRILL') { throw 'evidenceType is invalid.' }
if ($evidence.artifactType -ne 'OPERATIONAL_DRILL') { throw 'artifactType is invalid.' }
if ($evidence.artifactId -ne $ExpectedArtifactId) { throw 'artifactId does not match the manifest entry.' }
if ($evidence.subject -ne $ExpectedDrill) { throw 'subject does not match the expected drill.' }
if ($evidence.environment -notin @('STAGE', 'ISOLATED_RESTORE')) {
    throw 'Destructive Audit drills require stage/isolated restore.'
}
if ($evidence.commitId -ne $ExpectedCommitId) { throw 'commitId does not match the trusted release binding.' }
if ($evidence.buildId -ne $ExpectedBuildId) { throw 'buildId does not match the trusted release binding.' }
if ($evidence.status -ne 'PASSED') { throw 'Drill status must be PASSED.' }

$produced = [datetimeoffset]::Parse([string]$evidence.producedAt).ToUniversalTime()
if ($produced -ne $ExpectedProducedAt.ToUniversalTime()) {
    throw 'producedAt does not match the manifest entry.'
}

$details = $evidence.details
Assert-ExactProperties -Value $details -Path '$artifact.details' -Expected @(
    'drill', 'startedAt', 'finishedAt', 'safeInputs', 'expectedAggregateResult',
    'actualAggregateResult', 'alertFiredAt', 'alertRecoveredAt',
    'reconciliationHealthyAfter', 'canonicalEvidenceDeleted', 'owner', 'signOff',
    'decisionReference'
)
if ($details.drill -ne $ExpectedDrill) { throw 'details.drill does not match the artifact subject.' }
if ($details.signOff -ne 'APPROVED') { throw 'Drill sign-off is not APPROVED.' }
if (-not $details.reconciliationHealthyAfter) { throw 'Post-drill reconciliation is not healthy.' }
if ($details.canonicalEvidenceDeleted) { throw 'Drill deleted canonical evidence.' }

$started = [datetimeoffset]::Parse([string]$details.startedAt).ToUniversalTime()
$finished = [datetimeoffset]::Parse([string]$details.finishedAt).ToUniversalTime()
if ($finished -le $started -or $finished -gt $produced) { throw 'Drill timestamps are invalid.' }

$hasFired = $null -ne $details.alertFiredAt
$hasRecovered = $null -ne $details.alertRecoveredAt
if ($hasFired -ne $hasRecovered) { throw 'Alert firing and recovery timestamps must be both present or both absent.' }
if ($ExpectedDrill -eq 'alertFiringRecovery' -and -not $hasFired) {
    throw 'alertFiringRecovery requires firing and recovery timestamps.'
}
if ($hasFired) {
    $fired = [datetimeoffset]::Parse([string]$details.alertFiredAt).ToUniversalTime()
    $recovered = [datetimeoffset]::Parse([string]$details.alertRecoveredAt).ToUniversalTime()
    if ($recovered -le $fired -or $recovered -gt $produced) { throw 'Alert recovery timestamps are invalid.' }
}

if (@($details.safeInputs.PSObject.Properties).Count -gt 64) { throw 'safeInputs contains too many fields.' }
$expectedProperties = @($details.expectedAggregateResult.PSObject.Properties)
if ($expectedProperties.Count -eq 0 -or $expectedProperties.Count -gt 64) {
    throw 'expectedAggregateResult must contain between 1 and 64 fields.'
}
if (@($details.actualAggregateResult.PSObject.Properties).Count -eq 0) {
    throw 'actualAggregateResult must not be empty.'
}
foreach ($property in $expectedProperties) {
    $actual = $details.actualAggregateResult.PSObject.Properties[$property.Name]
    if ($null -eq $actual -or
        ($actual.Value | ConvertTo-Json -Compress -Depth 20) -ne
        ($property.Value | ConvertTo-Json -Compress -Depth 20)) {
        throw "actualAggregateResult does not satisfy expected field $($property.Name)."
    }
}

Write-Information 'Audit drill artifact is structurally and semantically consistent.' -InformationAction Continue
