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
    [string]$ExpectedQuerySetSha256,

    [switch]$RequirePass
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

function Assert-DecimalInRange {
    param([object]$Value, [decimal]$Minimum, [decimal]$Maximum, [string]$Path)
    if ($null -eq $Value -or $Value -is [bool] -or
        $Value -isnot [sbyte] -and $Value -isnot [byte] -and
        $Value -isnot [int16] -and $Value -isnot [uint16] -and
        $Value -isnot [int32] -and $Value -isnot [uint32] -and
        $Value -isnot [int64] -and $Value -isnot [uint64] -and
        $Value -isnot [single] -and $Value -isnot [double] -and $Value -isnot [decimal]) {
        throw "$Path must be a JSON number."
    }
    $parsed = [decimal]$Value
    if ($parsed -lt $Minimum -or $parsed -gt $Maximum) {
        throw "$Path must be between $Minimum and $Maximum."
    }
}

$fromUtc = $ExpectedFrom.ToUniversalTime()
$toUtc = $ExpectedTo.ToUniversalTime()
$window = $toUtc - $fromUtc
if ($window -lt [timespan]::FromHours(1) -or $window -gt [timespan]::FromDays(31)) {
    throw 'Expected shadow telemetry window must be between 1 hour and 31 days.'
}

$absolutePath = [System.IO.Path]::GetFullPath($EvidencePath)
$item = Get-Item -LiteralPath $absolutePath -Force
if ($item.PSIsContainer -or $item.LinkType -or
    (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0)) {
    throw 'Shadow runtime evidence must be a regular non-link file.'
}
if ($item.Length -le 0 -or $item.Length -gt 1MB) {
    throw 'Shadow runtime evidence size must be between 1 byte and 1 MiB.'
}

$evidence = Get-Content -LiteralPath $absolutePath -Raw -Encoding UTF8 | ConvertFrom-Json
Assert-ExactProperties -Value $evidence -Path '$runtime' -Expected @(
    'schemaVersion', 'evidenceType', 'status', 'verdict', 'environment', 'commitId',
    'buildId', 'generatedAt', 'from', 'to', 'source', 'querySetSha256',
    'sampleCount', 'sampleIntervalSeconds', 'expectedInstances', 'coveredInstances',
    'coverageComplete', 'freshnessBudgetSeconds', 'measurements',
    'containsIdentifiers', 'limitations'
)

Assert-IntegerInRange -Value $evidence.schemaVersion -Minimum 1 -Maximum 1 `
    -Path '$runtime.schemaVersion'
if ($evidence.evidenceType -ne 'AUDIT_SHADOW_RUNTIME_TELEMETRY') {
    throw 'evidenceType must be AUDIT_SHADOW_RUNTIME_TELEMETRY.'
}
if ($evidence.status -ne 'COMPLETE') { throw 'Shadow runtime status must be COMPLETE.' }
if ($evidence.verdict -notin @('PASS', 'FAIL')) { throw 'Shadow runtime verdict is invalid.' }
if ($evidence.environment -ne $ExpectedEnvironment) {
    throw 'Shadow runtime environment does not match the expected environment.'
}
if ($evidence.commitId -ne $ExpectedCommitId -or $evidence.buildId -ne $ExpectedBuildId) {
    throw 'Shadow runtime commit/build binding does not match trusted values.'
}
if ($evidence.source -ne 'PROMETHEUS') { throw 'Shadow runtime source must be PROMETHEUS.' }
if ($evidence.querySetSha256 -ne $ExpectedQuerySetSha256) {
    throw 'Shadow runtime querySetSha256 does not match the reviewed PromQL set.'
}
if ($evidence.coverageComplete -isnot [bool]) {
    throw 'Shadow runtime coverageComplete must be a JSON boolean.'
}
if ($evidence.containsIdentifiers -isnot [bool] -or $evidence.containsIdentifiers) {
    throw 'Shadow runtime evidence must declare containsIdentifiers=false.'
}

$from = [datetimeoffset]::Parse([string]$evidence.from).ToUniversalTime()
$to = [datetimeoffset]::Parse([string]$evidence.to).ToUniversalTime()
$generatedAt = [datetimeoffset]::Parse([string]$evidence.generatedAt).ToUniversalTime()
if ($from -ne $fromUtc -or $to -ne $toUtc) {
    throw 'Shadow runtime window does not match independently supplied bounds.'
}
if ($generatedAt -lt $to -or $generatedAt -gt [datetimeoffset]::UtcNow.AddMinutes(5)) {
    throw 'Shadow runtime generatedAt is outside the allowed interval.'
}

Assert-IntegerInRange -Value $evidence.sampleCount -Minimum 1 -Maximum 1000000000 `
    -Path '$runtime.sampleCount'
Assert-IntegerInRange -Value $evidence.sampleIntervalSeconds -Minimum 1 -Maximum 300 `
    -Path '$runtime.sampleIntervalSeconds'
Assert-IntegerInRange -Value $evidence.expectedInstances -Minimum 1 -Maximum 10000 `
    -Path '$runtime.expectedInstances'
Assert-IntegerInRange -Value $evidence.coveredInstances -Minimum 1 -Maximum 10000 `
    -Path '$runtime.coveredInstances'
Assert-IntegerInRange -Value $evidence.freshnessBudgetSeconds -Minimum 1 -Maximum 3600 `
    -Path '$runtime.freshnessBudgetSeconds'

$measurements = $evidence.measurements
Assert-ExactProperties -Value $measurements -Path '$runtime.measurements' -Expected @(
    'appendFailuresIncrease', 'rejectedEventsIncrease', 'outboxPollFailuresIncrease',
    'queryFailuresIncrease', 'maxOutboxOldestAgeSeconds', 'maxQuarantinedOutbox',
    'minRuntimeProbeAvailable', 'minRuntimeCoverageRatio', 'maxRuntimeMissing',
    'maxRuntimeDuplicates', 'maxRuntimeEventTypeMismatches',
    'maxRuntimeIntegrityMismatches'
)
foreach ($property in @(
    'appendFailuresIncrease', 'rejectedEventsIncrease', 'outboxPollFailuresIncrease',
    'queryFailuresIncrease', 'maxOutboxOldestAgeSeconds', 'maxQuarantinedOutbox',
    'maxRuntimeMissing', 'maxRuntimeDuplicates', 'maxRuntimeEventTypeMismatches',
    'maxRuntimeIntegrityMismatches'
)) {
    Assert-IntegerInRange -Value $measurements.$property -Minimum 0 -Maximum 1000000000000 `
        -Path "`$runtime.measurements.$property"
}
Assert-DecimalInRange -Value $measurements.minRuntimeProbeAvailable -Minimum 0 -Maximum 1 `
    -Path '$runtime.measurements.minRuntimeProbeAvailable'
Assert-DecimalInRange -Value $measurements.minRuntimeCoverageRatio -Minimum 0 -Maximum 1 `
    -Path '$runtime.measurements.minRuntimeCoverageRatio'

$healthy = [bool]$evidence.coverageComplete -and
    [long]$evidence.coveredInstances -eq [long]$evidence.expectedInstances -and
    [long]$measurements.appendFailuresIncrease -eq 0 -and
    [long]$measurements.rejectedEventsIncrease -eq 0 -and
    [long]$measurements.outboxPollFailuresIncrease -eq 0 -and
    [long]$measurements.queryFailuresIncrease -eq 0 -and
    [long]$measurements.maxOutboxOldestAgeSeconds -le [long]$evidence.freshnessBudgetSeconds -and
    [long]$measurements.maxQuarantinedOutbox -eq 0 -and
    [decimal]$measurements.minRuntimeProbeAvailable -eq 1 -and
    [decimal]$measurements.minRuntimeCoverageRatio -eq 1 -and
    [long]$measurements.maxRuntimeMissing -eq 0 -and
    [long]$measurements.maxRuntimeDuplicates -eq 0 -and
    [long]$measurements.maxRuntimeEventTypeMismatches -eq 0 -and
    [long]$measurements.maxRuntimeIntegrityMismatches -eq 0
$expectedVerdict = if ($healthy) { 'PASS' } else { 'FAIL' }
if ($evidence.verdict -ne $expectedVerdict) {
    throw "Shadow runtime verdict must be $expectedVerdict for the supplied measurements."
}

$mandatoryLimitation = 'Prometheus aggregates do not prove database completeness or query-plan review.'
$expectedLimitations = @($mandatoryLimitation)
if (-not $healthy) { $expectedLimitations += 'One or more shadow runtime health criteria failed.' }
$actualLimitations = @($evidence.limitations)
if ($actualLimitations.Count -ne $expectedLimitations.Count -or
    @(Compare-Object -ReferenceObject $expectedLimitations -DifferenceObject $actualLimitations).Count -ne 0) {
    throw 'Shadow runtime limitations do not match the computed verdict boundary.'
}
if ($RequirePass -and -not $healthy) { throw 'Shadow runtime evidence is not PASS.' }

Write-Information 'Audit shadow runtime evidence is structurally and semantically consistent.' `
    -InformationAction Continue
