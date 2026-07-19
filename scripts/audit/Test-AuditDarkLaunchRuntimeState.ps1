[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$StatePath,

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
    [string]$ExpectedChangeReference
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

$absolutePath = [System.IO.Path]::GetFullPath($StatePath)
$item = Get-Item -LiteralPath $absolutePath -Force
if ($item.PSIsContainer -or $item.LinkType -or
    (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) -or
    $item.Length -le 0 -or $item.Length -gt 128KB) {
    throw 'Dark-launch runtime state must be a bounded regular non-link file.'
}

$state = Get-Content -LiteralPath $absolutePath -Raw -Encoding UTF8 | ConvertFrom-Json
Assert-ExactProperties -Value $state -Path '$state' -Expected @(
    'schemaVersion', 'evidenceType', 'environment', 'commitId', 'buildId',
    'changeReference', 'observedAt', 'source', 'deployment', 'flags',
    'containsIdentifiers'
)
Assert-ExactProperties -Value $state.deployment -Path '$state.deployment' -Expected @(
    'expectedInstances', 'observedInstances', 'readyInstances', 'configurationDigestCount'
)
Assert-ExactProperties -Value $state.flags -Path '$state.flags' -Expected @(
    'rolloutPhase', 'schemaReady', 'canonicalWriterEnabled', 'legacyReadsEnabled',
    'uiEnabled', 'exportEnabled', 'outboxProjectorEnabled',
    'agentRuntimeProjectorEnabled', 'agentOpsLegacyProjectorEnabled',
    'legacyAgentHistoryProjectorEnabled', 'scheduleProjectorEnabled',
    'retentionCommandEnabled', 'replayCommandEnabled', 'repairCommandEnabled',
    'backfillCommandEnabled', 'reconciliationCommandEnabled'
)

Assert-IntegerInRange -Value $state.schemaVersion -Minimum 1 -Maximum 1 `
    -Path '$state.schemaVersion'
if ($state.evidenceType -ne 'AUDIT_DARK_LAUNCH_RUNTIME_STATE' -or
    $state.source -ne 'DEPLOYMENT_CONTROL_PLANE') {
    throw 'Dark-launch runtime state contract is invalid.'
}
if ($state.environment -ne $ExpectedEnvironment -or $state.commitId -ne $ExpectedCommitId -or
    $state.buildId -ne $ExpectedBuildId -or $state.changeReference -ne $ExpectedChangeReference) {
    throw 'Dark-launch runtime state does not match trusted rollout bindings.'
}
$observedAt = [datetimeoffset]::Parse([string]$state.observedAt).ToUniversalTime()
if ($observedAt -gt [datetimeoffset]::UtcNow.AddMinutes(5)) {
    throw 'Dark-launch runtime state observedAt cannot be in the future.'
}

foreach ($field in @('expectedInstances', 'observedInstances', 'readyInstances')) {
    Assert-IntegerInRange -Value $state.deployment.$field -Minimum 1 -Maximum 100000 `
        -Path "`$state.deployment.$field"
}
Assert-IntegerInRange -Value $state.deployment.configurationDigestCount -Minimum 1 -Maximum 1 `
    -Path '$state.deployment.configurationDigestCount'
if ([long]$state.deployment.observedInstances -ne [long]$state.deployment.expectedInstances -or
    [long]$state.deployment.readyInstances -ne [long]$state.deployment.expectedInstances) {
    throw 'Dark-launch deployment must observe every expected instance as ready.'
}

if ($state.flags.rolloutPhase -ne 'DARK_LAUNCH') {
    throw 'Dark-launch runtime state must report DARK_LAUNCH phase.'
}
$requiredTrue = @(
    'schemaReady', 'canonicalWriterEnabled', 'legacyReadsEnabled',
    'outboxProjectorEnabled', 'agentRuntimeProjectorEnabled',
    'agentOpsLegacyProjectorEnabled', 'legacyAgentHistoryProjectorEnabled',
    'scheduleProjectorEnabled'
)
$requiredFalse = @(
    'uiEnabled', 'exportEnabled', 'retentionCommandEnabled', 'replayCommandEnabled',
    'repairCommandEnabled', 'backfillCommandEnabled', 'reconciliationCommandEnabled'
)
foreach ($field in $requiredTrue) {
    if ($state.flags.$field -isnot [bool] -or -not $state.flags.$field) {
        throw "Dark-launch runtime flag $field must be true."
    }
}
foreach ($field in $requiredFalse) {
    if ($state.flags.$field -isnot [bool] -or $state.flags.$field) {
        throw "Dark-launch runtime flag $field must be false."
    }
}
if ($state.containsIdentifiers -isnot [bool] -or $state.containsIdentifiers) {
    throw 'Dark-launch runtime state must not contain identifiers.'
}

Write-Information 'Audit dark-launch runtime state is structurally consistent.' `
    -InformationAction Continue
