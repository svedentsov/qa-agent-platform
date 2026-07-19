[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$EvidencePath,

    [Parameter(Mandatory = $true)]
    [ValidateSet('STAGE', 'PRODUCTION')]
    [string]$ExpectedEnvironment,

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

function Assert-IntegerInRange {
    param([object]$Value, [long]$Minimum, [long]$Maximum, [string]$Path)
    if ($Value -isnot [sbyte] -and $Value -isnot [byte] -and
        $Value -isnot [int16] -and $Value -isnot [uint16] -and
        $Value -isnot [int32] -and $Value -isnot [uint32] -and
        $Value -isnot [int64] -and $Value -isnot [uint64]) {
        throw "$Path must be an integer JSON number."
    }
    $number = [decimal]$Value
    if ($number -lt $Minimum -or $number -gt $Maximum) {
        throw "$Path must be between $Minimum and $Maximum."
    }
}

if ($ExpectedTo.ToUniversalTime() -le $ExpectedFrom.ToUniversalTime()) {
    throw 'Expected concurrency evidence window is invalid.'
}

$absolutePath = [System.IO.Path]::GetFullPath($EvidencePath)
$item = Get-Item -LiteralPath $absolutePath -Force
if ($item.PSIsContainer -or $item.LinkType) {
    throw 'Concurrency evidence must be a regular non-link file.'
}
if ($item.Length -le 0 -or $item.Length -gt 1MB) {
    throw 'Concurrency evidence size must be between 1 byte and 1 MiB.'
}

$evidence = Get-Content -LiteralPath $absolutePath -Raw -Encoding UTF8 | ConvertFrom-Json
Assert-ExactProperties -Value $evidence -Path '$concurrency' -Expected @(
    'schemaVersion', 'evidenceType', 'environment', 'status', 'from', 'to',
    'generatedAt', 'source', 'metricName', 'querySha256', 'sampleCount',
    'sampleIntervalSeconds', 'coveredInstances', 'peakConcurrentAppends',
    'coverageComplete', 'containsIdentifiers'
)

if ([int]$evidence.schemaVersion -ne 1) { throw 'schemaVersion must be 1.' }
if ($evidence.evidenceType -ne 'AUDIT_RUNTIME_CONCURRENCY') {
    throw 'evidenceType must be AUDIT_RUNTIME_CONCURRENCY.'
}
if ($evidence.environment -ne $ExpectedEnvironment) {
    throw 'Concurrency evidence environment does not match DatasetKind.'
}
if ($evidence.status -ne 'COMPLETE') { throw 'Concurrency evidence status must be COMPLETE.' }
if ($evidence.source -ne 'PROMETHEUS') { throw 'Concurrency evidence source must be PROMETHEUS.' }
if ($evidence.metricName -ne 'audit_event_append_in_flight') {
    throw 'Concurrency evidence must use audit_event_append_in_flight.'
}
if ([string]$evidence.querySha256 -notmatch '^[0-9a-f]{64}$') {
    throw 'querySha256 must be a lowercase SHA-256 digest.'
}
if ($evidence.coverageComplete -isnot [bool] -or -not $evidence.coverageComplete) {
    throw 'Concurrency evidence must declare coverageComplete=true.'
}
if ($evidence.containsIdentifiers -isnot [bool] -or $evidence.containsIdentifiers) {
    throw 'Concurrency evidence must declare containsIdentifiers=false.'
}

Assert-IntegerInRange -Value $evidence.sampleCount -Minimum 1 -Maximum 1000000000 `
    -Path '$concurrency.sampleCount'
Assert-IntegerInRange -Value $evidence.sampleIntervalSeconds -Minimum 1 -Maximum 300 `
    -Path '$concurrency.sampleIntervalSeconds'
Assert-IntegerInRange -Value $evidence.coveredInstances -Minimum 1 -Maximum 10000 `
    -Path '$concurrency.coveredInstances'
Assert-IntegerInRange -Value $evidence.peakConcurrentAppends -Minimum 1 -Maximum 10000000 `
    -Path '$concurrency.peakConcurrentAppends'

$from = [datetimeoffset]::Parse([string]$evidence.from).ToUniversalTime()
$to = [datetimeoffset]::Parse([string]$evidence.to).ToUniversalTime()
$generatedAt = [datetimeoffset]::Parse([string]$evidence.generatedAt).ToUniversalTime()
if ($from -ne $ExpectedFrom.ToUniversalTime() -or $to -ne $ExpectedTo.ToUniversalTime()) {
    throw 'Concurrency evidence window does not exactly match the database baseline window.'
}
if ($generatedAt -lt $to -or $generatedAt -gt [datetimeoffset]::UtcNow.AddMinutes(5)) {
    throw 'Concurrency evidence generatedAt is outside the allowed interval.'
}

Write-Information 'Audit runtime concurrency evidence is structurally and semantically consistent.' `
    -InformationAction Continue
