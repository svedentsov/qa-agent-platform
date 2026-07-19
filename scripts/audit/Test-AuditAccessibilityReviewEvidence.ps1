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
if ($fromUtc -ge $toUtc) { throw 'Expected accessibility review window must be non-empty.' }
if (($toUtc - $fromUtc) -gt [timespan]::FromHours(8)) {
    throw 'Expected accessibility review window must not exceed 8 hours.'
}

$absolutePath = [System.IO.Path]::GetFullPath($EvidencePath)
$item = Get-Item -LiteralPath $absolutePath -Force
if ($item.PSIsContainer -or $item.LinkType -or
    (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0)) {
    throw 'Accessibility review evidence must be a regular non-link file.'
}
if ($item.Length -le 0 -or $item.Length -gt 1MB) {
    throw 'Accessibility review evidence size must be between 1 byte and 1 MiB.'
}

$evidence = Get-Content -LiteralPath $absolutePath -Raw -Encoding UTF8 | ConvertFrom-Json
Assert-ExactProperties -Value $evidence -Path '$artifact' -Expected @(
    'schemaVersion', 'evidenceType', 'artifactId', 'artifactType', 'subject', 'environment',
    'commitId', 'buildId', 'producedAt', 'status', 'details'
)
if ([int]$evidence.schemaVersion -ne 1) { throw 'schemaVersion must be 1.' }
if ($evidence.evidenceType -ne 'AUDIT_ACCESSIBILITY_REVIEW') {
    throw 'evidenceType must be AUDIT_ACCESSIBILITY_REVIEW.'
}
if ($evidence.artifactId -ne 'accessibility-review') {
    throw 'artifactId must be accessibility-review.'
}
if ($evidence.artifactType -ne 'ACCESSIBILITY_REVIEW') {
    throw 'artifactType must be ACCESSIBILITY_REVIEW.'
}
if ($evidence.subject -ne 'AUD-GATE-5-04') { throw 'subject must be AUD-GATE-5-04.' }
if ($evidence.status -ne 'PASSED') { throw 'Accessibility review status must be PASSED.' }
if ($evidence.environment -ne $ExpectedEnvironment) {
    throw 'Accessibility review environment does not match the expected environment.'
}
if ($evidence.commitId -ne $ExpectedCommitId) {
    throw 'Accessibility review commitId does not match the trusted release binding.'
}
if ($evidence.buildId -ne $ExpectedBuildId) {
    throw 'Accessibility review buildId does not match the trusted release binding.'
}

$producedAt = [datetimeoffset]::Parse([string]$evidence.producedAt).ToUniversalTime()
if ($producedAt -lt $toUtc -or $producedAt -gt [datetimeoffset]::UtcNow.AddMinutes(5)) {
    throw 'Accessibility review producedAt must be after the window and not in the future.'
}

$details = $evidence.details
Assert-ExactProperties -Value $details -Path '$artifact.details' -Expected @(
    'startedAt', 'finishedAt', 'containsIdentifiers', 'p0Findings', 'criticalFindings',
    'seriousFindings', 'reviewer', 'testEnvironment', 'states'
)
$startedAt = [datetimeoffset]::Parse([string]$details.startedAt).ToUniversalTime()
$finishedAt = [datetimeoffset]::Parse([string]$details.finishedAt).ToUniversalTime()
if ($startedAt -ne $fromUtc -or $finishedAt -ne $toUtc) {
    throw 'Accessibility review window does not match the exact expected window.'
}
if ($details.containsIdentifiers -isnot [bool] -or $details.containsIdentifiers) {
    throw 'Accessibility review evidence must declare containsIdentifiers=false.'
}
foreach ($field in @('p0Findings', 'criticalFindings', 'seriousFindings')) {
    Assert-ZeroInteger -Value $details.$field -Path "artifact.details.$field"
}

$reviewer = $details.reviewer
Assert-ExactProperties -Value $reviewer -Path '$artifact.details.reviewer' -Expected @(
    'role', 'owner', 'approvedAt', 'decisionReference', 'authenticityVerifiedExternally'
)
if ($reviewer.role -ne 'ACCESSIBILITY_REVIEWER') {
    throw 'Accessibility reviewer role must be ACCESSIBILITY_REVIEWER.'
}
Assert-BoundedText -Value $reviewer.owner -Maximum 200 -Path '$artifact.details.reviewer.owner'
Assert-BoundedText -Value $reviewer.decisionReference -Maximum 512 `
    -Path '$artifact.details.reviewer.decisionReference'
$approvedAt = [datetimeoffset]::Parse([string]$reviewer.approvedAt).ToUniversalTime()
if ($approvedAt -lt $finishedAt -or $approvedAt -gt $producedAt) {
    throw 'Accessibility reviewer approvedAt must be between review completion and artifact production.'
}
if ($reviewer.authenticityVerifiedExternally -isnot [bool] -or
    -not $reviewer.authenticityVerifiedExternally) {
    throw 'Accessibility reviewer authenticityVerifiedExternally must be true.'
}

$testEnvironment = $details.testEnvironment
Assert-ExactProperties -Value $testEnvironment -Path '$artifact.details.testEnvironment' -Expected @(
    'browser', 'browserVersion', 'operatingSystem', 'operatingSystemVersion',
    'screenReader', 'screenReaderVersion', 'keyboardOnly'
)
foreach ($field in @(
    'browser', 'browserVersion', 'operatingSystem', 'operatingSystemVersion',
    'screenReader', 'screenReaderVersion'
)) {
    Assert-BoundedText -Value $testEnvironment.$field -Maximum 200 `
        -Path "`$artifact.details.testEnvironment.$field"
}
if ($testEnvironment.keyboardOnly -isnot [bool] -or -not $testEnvironment.keyboardOnly) {
    throw 'Accessibility test environment must declare keyboardOnly=true.'
}

$states = @($details.states)
$requiredStates = @(
    'NORMAL_LIST', 'DETAIL_DRAWER', 'ROLLOUT_DISABLED', 'ACCESS_DENIED',
    'DEGRADED_SOURCE', 'EXPORT_CONFIRMATION'
)
Assert-ExactSet -Actual @($states | ForEach-Object { [string]$_.state }) `
    -Expected $requiredStates -Path '$artifact.details.states'
$keyboardChecks = @('FOCUS_ORDER', 'VISIBLE_FOCUS', 'NO_KEYBOARD_TRAP', 'OPERABLE_CONTROLS')
$screenReaderChecks = @('LANDMARKS', 'NAMES_ROLES_VALUES', 'READING_ORDER', 'STATE_COMMUNICATION')
foreach ($state in $states) {
    Assert-ExactProperties -Value $state -Path '$artifact.details.states[]' -Expected @('state', 'executions')
    $executions = @($state.executions)
    if ($executions.Count -ne 2) {
        throw 'Every accessibility state must contain exactly two mode executions.'
    }
    Assert-ExactSet -Actual @($executions | ForEach-Object { [string]$_.mode }) `
        -Expected @('KEYBOARD', 'SCREEN_READER') -Path '$artifact.details.states[].executions modes'
    foreach ($execution in $executions) {
        Assert-ExactProperties -Value $execution -Path '$artifact.details.states[].executions[]' `
            -Expected @('mode', 'result', 'checks')
        if ($execution.result -ne 'PASS') {
            throw 'Every accessibility state execution result must be PASS.'
        }
        $expectedChecks = if ($execution.mode -eq 'KEYBOARD') { $keyboardChecks } else { $screenReaderChecks }
        Assert-ExactSet -Actual @($execution.checks | ForEach-Object { [string]$_ }) `
            -Expected $expectedChecks -Path '$artifact.details.states[].executions[].checks'
    }
}

Write-Information 'Audit accessibility review evidence is structurally and semantically consistent.' `
    -InformationAction Continue
