[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$EvidencePath,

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
    [datetimeoffset]$ExpectedFrom,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$ExpectedTo,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-f]{64}$')]
    [string]$ExpectedQuerySha256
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
    if ($Value -is [bool] -or $Value -is [double] -or $Value -is [decimal] -or
        $null -eq $Value -or [string]$Value -notmatch '^\d+$') {
        throw "$Path must be an integer."
    }
    $parsed = [long]$Value
    if ($parsed -lt $Minimum -or $parsed -gt $Maximum) {
        throw "$Path must be between $Minimum and $Maximum."
    }
}

function Assert-NoStructuralDefects {
    param([object]$Value, [string[]]$Properties, [string]$Path)
    foreach ($property in $Properties) {
        Assert-IntegerInRange -Value $Value.$property -Minimum 0 -Maximum 1000000000000 `
            -Path "$Path.$property"
        if ([long]$Value.$property -ne 0) {
            throw "$Path.$property must be zero for a successful structural probe."
        }
    }
}

$fromUtc = $ExpectedFrom.ToUniversalTime()
$toUtc = $ExpectedTo.ToUniversalTime()
$window = $toUtc - $fromUtc
if ($window -lt [timespan]::FromHours(1) -or $window -gt [timespan]::FromDays(31)) {
    throw 'Expected investigation window must be between 1 hour and 31 days.'
}

$absolutePath = [System.IO.Path]::GetFullPath($EvidencePath)
$item = Get-Item -LiteralPath $absolutePath -Force
if ($item.PSIsContainer -or $item.LinkType -or
    (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0)) {
    throw 'Investigation evidence must be a regular non-link file.'
}
if ($item.Length -le 0 -or $item.Length -gt 1MB) {
    throw 'Investigation evidence size must be between 1 byte and 1 MiB.'
}

$evidence = Get-Content -LiteralPath $absolutePath -Raw -Encoding UTF8 | ConvertFrom-Json
Assert-ExactProperties -Value $evidence -Path '$probe' -Expected @(
    'schemaVersion', 'evidenceType', 'status', 'environment', 'commitId', 'buildId',
    'generatedAt', 'from', 'to', 'querySha256', 'containsIdentifiers',
    'iam', 'agent', 'system', 'limitations'
)

if ([int]$evidence.schemaVersion -ne 1) { throw 'schemaVersion must be 1.' }
if ($evidence.evidenceType -ne 'AUDIT_SCRIPTED_INVESTIGATION_PROBE') {
    throw 'evidenceType must be AUDIT_SCRIPTED_INVESTIGATION_PROBE.'
}
if ($evidence.status -ne 'COMPLETE') { throw 'Investigation probe status must be COMPLETE.' }
if ($evidence.environment -ne $ExpectedEnvironment) {
    throw 'Investigation probe environment does not match the expected environment.'
}
if ($evidence.commitId -ne $ExpectedCommitId) {
    throw 'Investigation probe commitId does not match the trusted release binding.'
}
if ($evidence.buildId -ne $ExpectedBuildId) {
    throw 'Investigation probe buildId does not match the trusted release binding.'
}
if ($evidence.querySha256 -ne $ExpectedQuerySha256) {
    throw 'Investigation probe querySha256 does not match the reviewed query.'
}
if ($evidence.containsIdentifiers -isnot [bool] -or $evidence.containsIdentifiers) {
    throw 'Investigation probe must declare containsIdentifiers=false.'
}

$from = [datetimeoffset]::Parse([string]$evidence.from).ToUniversalTime()
$to = [datetimeoffset]::Parse([string]$evidence.to).ToUniversalTime()
if ($from -ne $fromUtc -or $to -ne $toUtc) {
    throw 'Investigation probe window does not match the exact expected window.'
}
$generatedAt = [datetimeoffset]::Parse([string]$evidence.generatedAt).ToUniversalTime()
if ($generatedAt -lt $to -or $generatedAt -gt [datetimeoffset]::UtcNow.AddMinutes(5)) {
    throw 'Investigation probe generatedAt must be after the window and not in the future.'
}

Assert-ExactProperties -Value $evidence.iam -Path '$probe.iam' -Expected @(
    'eventCount', 'missingActor', 'missingTarget', 'missingCorrelation', 'ambiguousOutcome'
)
Assert-IntegerInRange -Value $evidence.iam.eventCount -Minimum 1 -Maximum 1000000000000 `
    -Path '$probe.iam.eventCount'
Assert-NoStructuralDefects -Value $evidence.iam -Path '$probe.iam' -Properties @(
    'missingActor', 'missingTarget', 'missingCorrelation', 'ambiguousOutcome'
)

Assert-ExactProperties -Value $evidence.agent -Path '$probe.agent' -Expected @(
    'eventCount', 'nonAgentExecutor', 'missingInitiator', 'missingTarget',
    'missingCorrelation', 'missingRun', 'ambiguousTerminal'
)
Assert-IntegerInRange -Value $evidence.agent.eventCount -Minimum 1 -Maximum 1000000000000 `
    -Path '$probe.agent.eventCount'
Assert-NoStructuralDefects -Value $evidence.agent -Path '$probe.agent' -Properties @(
    'nonAgentExecutor', 'missingInitiator', 'missingTarget', 'missingCorrelation',
    'missingRun', 'ambiguousTerminal'
)

Assert-ExactProperties -Value $evidence.system -Path '$probe.system' -Expected @(
    'eventCount', 'unexpectedActor', 'missingCorrelation', 'ambiguousOutcome', 'sourceCount'
)
Assert-IntegerInRange -Value $evidence.system.eventCount -Minimum 1 -Maximum 1000000000000 `
    -Path '$probe.system.eventCount'
Assert-IntegerInRange -Value $evidence.system.sourceCount -Minimum 1 -Maximum 1000000 `
    -Path '$probe.system.sourceCount'
Assert-NoStructuralDefects -Value $evidence.system -Path '$probe.system' -Properties @(
    'unexpectedActor', 'missingCorrelation', 'ambiguousOutcome'
)

$expectedLimitations = @(
    'Aggregate structural probe only; it does not prove manual list/detail/related/deep-link journeys.',
    'Named Product/Security operators must complete and approve IAM, agent and system investigations.'
)
$actualLimitations = @($evidence.limitations)
if (@(Compare-Object -ReferenceObject $expectedLimitations -DifferenceObject $actualLimitations).Count -ne 0 -or
    $actualLimitations.Count -ne $expectedLimitations.Count) {
    throw 'Investigation probe limitations must preserve the mandatory manual-journey boundary.'
}

Write-Information 'Audit scripted investigation probe evidence is structurally and semantically consistent.' `
    -InformationAction Continue
