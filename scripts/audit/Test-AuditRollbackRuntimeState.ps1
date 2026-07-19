[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$StatePath,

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

$absolutePath = [System.IO.Path]::GetFullPath($StatePath)
$item = Get-Item -LiteralPath $absolutePath -Force
if ($item.PSIsContainer -or $item.LinkType -or
    (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) -or
    $item.Length -le 0 -or $item.Length -gt 128KB) {
    throw 'Rollback runtime state must be a bounded regular non-link file.'
}
$state = Get-Content -LiteralPath $absolutePath -Raw -Encoding UTF8 | ConvertFrom-Json
Assert-ExactProperties -Value $state -Path '$state' -Expected @(
    'schemaVersion', 'evidenceType', 'environment', 'commitId', 'buildId',
    'changeReference', 'observedAt', 'source', 'flags', 'containsIdentifiers'
)
Assert-ExactProperties -Value $state.flags -Path '$state.flags' -Expected @(
    'rolloutPhase', 'uiEnabled', 'exportEnabled', 'outboxProjectorEnabled',
    'agentRuntimeProjectorEnabled', 'agentOpsLegacyProjectorEnabled',
    'legacyAgentHistoryProjectorEnabled', 'scheduleProjectorEnabled'
)
if ([long]$state.schemaVersion -ne 1 -or
    $state.evidenceType -ne 'AUDIT_ROLLBACK_RUNTIME_STATE' -or
    $state.source -ne 'DEPLOYMENT_CONTROL_PLANE') {
    throw 'Rollback runtime state contract is invalid.'
}
if ($state.environment -ne $ExpectedEnvironment -or $state.commitId -ne $ExpectedCommitId -or
    $state.buildId -ne $ExpectedBuildId -or $state.changeReference -ne $ExpectedChangeReference) {
    throw 'Rollback runtime state does not match trusted rollout bindings.'
}
[void][datetimeoffset]::Parse([string]$state.observedAt)
if ($state.flags.rolloutPhase -ne 'ROLLBACK') {
    throw 'Rollback runtime state must report ROLLBACK phase.'
}
foreach ($field in $state.flags.PSObject.Properties.Name) {
    if ($field -eq 'rolloutPhase') { continue }
    if ($state.flags.$field -isnot [bool] -or $state.flags.$field) {
        throw "Rollback runtime flag $field must be false."
    }
}
if ($state.containsIdentifiers -isnot [bool] -or $state.containsIdentifiers) {
    throw 'Rollback runtime state must not contain identifiers.'
}

Write-Information 'Audit rollback runtime state is structurally consistent.' `
    -InformationAction Continue
