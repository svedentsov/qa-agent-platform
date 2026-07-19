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
    [datetimeoffset]$ExpectedTo
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$requiredTargetBaseUrl = 'http://localhost:8080'

function Assert-ExactProperties {
    param([object]$Value, [string[]]$Expected, [string]$Path)
    $actual = @($Value.PSObject.Properties.Name | Sort-Object)
    $wanted = @($Expected | Sort-Object)
    if (@(Compare-Object -ReferenceObject $wanted -DifferenceObject $actual).Count -ne 0) {
        throw "$Path properties must be exactly: $($wanted -join ', ')."
    }
}

function Assert-BoundedText {
    param([object]$Value, [int]$Maximum, [string]$Path)
    if ($Value -isnot [string] -or [string]::IsNullOrWhiteSpace($Value) -or $Value.Length -gt $Maximum) {
        throw "$Path must be non-blank text up to $Maximum characters."
    }
    if ($Value -match '(?i)(^|[^a-z0-9])(tbd|todo|pending|replace[-_ ]?with|change[-_ ]?me|placeholder)([^a-z0-9]|$)') {
        throw "$Path must not contain a placeholder."
    }
}

function Assert-ExactSet {
    param([object[]]$Actual, [string[]]$Expected, [string]$Path)
    $values = @($Actual)
    if ($values.Count -ne $Expected.Count -or
        @($values | Select-Object -Unique).Count -ne $values.Count -or
        @(Compare-Object -ReferenceObject @($Expected | Sort-Object) `
            -DifferenceObject @($values | Sort-Object)).Count -ne 0) {
        throw "$Path must contain exactly: $($Expected -join ', ')."
    }
}

function Assert-ZeroInteger {
    param([object]$Value, [string]$Path)
    if ($null -eq $Value -or $Value -is [bool] -or $Value -is [string] -or
        $Value -is [double] -or $Value -is [single] -or $Value -is [decimal] -or
        [long]$Value -ne 0) {
        throw "$Path must be zero."
    }
}

$fromUtc = $ExpectedFrom.ToUniversalTime()
$toUtc = $ExpectedTo.ToUniversalTime()
if ($fromUtc -ge $toUtc) { throw 'Expected journey window must be non-empty.' }
if (($toUtc - $fromUtc) -gt [timespan]::FromHours(8)) {
    throw 'Expected journey window must not exceed 8 hours.'
}

$absolutePath = [System.IO.Path]::GetFullPath($EvidencePath)
$item = Get-Item -LiteralPath $absolutePath -Force
if ($item.PSIsContainer -or $item.LinkType -or
    (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0)) {
    throw 'Target UI journey evidence must be a regular non-link file.'
}
if ($item.Length -le 0 -or $item.Length -gt 1MB) {
    throw 'Target UI journey evidence size must be between 1 byte and 1 MiB.'
}

$evidence = Get-Content -LiteralPath $absolutePath -Raw -Encoding UTF8 | ConvertFrom-Json
Assert-ExactProperties -Value $evidence -Path '$artifact' -Expected @(
    'schemaVersion', 'evidenceType', 'artifactId', 'artifactType', 'subject', 'environment',
    'commitId', 'buildId', 'producedAt', 'status', 'details'
)
if ([int]$evidence.schemaVersion -ne 1) { throw 'schemaVersion must be 1.' }
if ($evidence.evidenceType -ne 'AUDIT_TARGET_UI_JOURNEYS') {
    throw 'evidenceType must be AUDIT_TARGET_UI_JOURNEYS.'
}
if ($evidence.artifactId -ne 'target-ui-journeys') {
    throw 'artifactId must be target-ui-journeys.'
}
if ($evidence.artifactType -ne 'TARGET_UI_JOURNEYS') {
    throw 'artifactType must be TARGET_UI_JOURNEYS.'
}
if ($evidence.subject -ne 'INV-006') { throw 'subject must be INV-006.' }
if ($evidence.status -ne 'PASSED') { throw 'Target UI journey status must be PASSED.' }
if ($evidence.environment -ne $ExpectedEnvironment) {
    throw 'Target UI journey environment does not match the expected environment.'
}
if ($evidence.commitId -ne $ExpectedCommitId) {
    throw 'Target UI journey commitId does not match the trusted release binding.'
}
if ($evidence.buildId -ne $ExpectedBuildId) {
    throw 'Target UI journey buildId does not match the trusted release binding.'
}

$producedAt = [datetimeoffset]::Parse([string]$evidence.producedAt).ToUniversalTime()
if ($producedAt -lt $toUtc -or $producedAt -gt [datetimeoffset]::UtcNow.AddMinutes(5)) {
    throw 'Target UI journey producedAt must be after the window and not in the future.'
}

$details = $evidence.details
Assert-ExactProperties -Value $details -Path '$artifact.details' -Expected @(
    'startedAt', 'finishedAt', 'targetBaseUrl', 'containsIdentifiers', 'blockingFindings',
    'privacyFindings', 'operators', 'journeys'
)
$startedAt = [datetimeoffset]::Parse([string]$details.startedAt).ToUniversalTime()
$finishedAt = [datetimeoffset]::Parse([string]$details.finishedAt).ToUniversalTime()
if ($startedAt -ne $fromUtc -or $finishedAt -ne $toUtc) {
    throw 'Target UI journey window does not match the exact expected window.'
}
if ([string]$details.targetBaseUrl -cne $requiredTargetBaseUrl) {
    throw "artifact.details.targetBaseUrl must be exactly $requiredTargetBaseUrl."
}
if ($details.containsIdentifiers -isnot [bool] -or $details.containsIdentifiers) {
    throw 'Target UI journey evidence must declare containsIdentifiers=false.'
}
foreach ($field in @('blockingFindings', 'privacyFindings')) {
    Assert-ZeroInteger -Value $details.$field -Path "artifact.details.$field"
}

$operators = @($details.operators)
if ($operators.Count -ne 2) { throw 'artifact.details.operators must contain exactly two entries.' }
Assert-ExactSet -Actual @($operators | ForEach-Object { [string]$_.role }) `
    -Expected @('PRODUCT', 'SECURITY') -Path '$artifact.details.operators roles'
$operatorOwners = @($operators | ForEach-Object { [string]$_.owner })
if (@($operatorOwners | Select-Object -Unique).Count -ne 2) {
    throw 'artifact.details.operators must contain two distinct named owners.'
}
foreach ($operator in $operators) {
    Assert-ExactProperties -Value $operator -Path '$artifact.details.operators[]' -Expected @(
        'role', 'owner', 'approvedAt', 'decisionReference', 'authenticityVerifiedExternally'
    )
    Assert-BoundedText -Value $operator.owner -Maximum 200 -Path '$artifact.details.operators[].owner'
    Assert-BoundedText -Value $operator.decisionReference -Maximum 512 `
        -Path '$artifact.details.operators[].decisionReference'
    $approvedAt = [datetimeoffset]::Parse([string]$operator.approvedAt).ToUniversalTime()
    if ($approvedAt -lt $finishedAt -or $approvedAt -gt $producedAt) {
        throw 'Operator approvedAt must be between journey completion and artifact production.'
    }
    if ($operator.authenticityVerifiedExternally -isnot [bool] -or
        -not $operator.authenticityVerifiedExternally) {
        throw 'Operator authenticityVerifiedExternally must be true.'
    }
}

$journeys = @($details.journeys)
if ($journeys.Count -ne 3) { throw 'artifact.details.journeys must contain exactly three entries.' }
Assert-ExactSet -Actual @($journeys | ForEach-Object { [string]$_.domain }) `
    -Expected @('IAM', 'AGENT', 'SYSTEM') -Path '$artifact.details.journeys domains'
$requiredActions = @('LIST', 'DETAIL', 'RELATED', 'DEEP_LINK')
foreach ($journey in $journeys) {
    Assert-ExactProperties -Value $journey -Path '$artifact.details.journeys[]' -Expected @(
        'domain', 'executions'
    )
    $executions = @($journey.executions)
    if ($executions.Count -ne 2) {
        throw 'Each target UI journey must contain exactly two operator executions.'
    }
    Assert-ExactSet -Actual @($executions | ForEach-Object { [string]$_.role }) `
        -Expected @('PRODUCT', 'SECURITY') -Path '$artifact.details.journeys[].executions roles'
    foreach ($execution in $executions) {
        Assert-ExactProperties -Value $execution -Path '$artifact.details.journeys[].executions[]' `
            -Expected @('role', 'result', 'actions')
        if ($execution.result -ne 'PASS') { throw 'Every target UI journey execution result must be PASS.' }
        Assert-ExactSet -Actual @($execution.actions | ForEach-Object { [string]$_ }) `
            -Expected $requiredActions -Path '$artifact.details.journeys[].executions[].actions'
    }
}

Write-Information 'Audit target UI journey evidence is structurally and semantically consistent.' `
    -InformationAction Continue
