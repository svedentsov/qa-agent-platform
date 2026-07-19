[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$EvidencePath,

    [Parameter(Mandatory = $true)]
    [ValidateSet('SYNTHETIC', 'STAGE', 'PRODUCTION')]
    [string]$ExpectedDatasetKind,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$ExpectedFrom,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$ExpectedTo,

    [switch]$RequireComplete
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

function Assert-Distribution {
    param(
        [object]$Value,
        [long]$ExpectedTotal,
        [int]$MaximumKeys,
        [string]$Path,
        [switch]$AllowPartial
    )
    $properties = @($Value.PSObject.Properties)
    if ($properties.Count -eq 0 -or $properties.Count -gt $MaximumKeys) {
        throw "$Path must contain between 1 and $MaximumKeys bounded keys."
    }
    [long]$sum = 0
    foreach ($property in $properties) {
        if ($property.Name -notmatch '^[A-Za-z][A-Za-z0-9._-]{0,127}$') {
            throw "$Path contains an invalid catalog key."
        }
        Assert-IntegerInRange -Value $property.Value -Minimum 1 -Maximum 9223372036854775807 `
            -Path "$Path.$($property.Name)"
        $sum += [long]$property.Value
    }
    if (($AllowPartial -and $sum -gt $ExpectedTotal) -or
        (-not $AllowPartial -and $sum -ne $ExpectedTotal)) {
        throw "$Path counts do not sum to totalEvents."
    }
}

$absolutePath = [System.IO.Path]::GetFullPath($EvidencePath)
$item = Get-Item -LiteralPath $absolutePath -Force
if ($item.PSIsContainer -or $item.LinkType) { throw 'Baseline evidence must be a regular non-link file.' }
if ($item.Length -le 0 -or $item.Length -gt 1MB) {
    throw 'Baseline evidence size must be between 1 byte and 1 MiB.'
}

$evidence = Get-Content -LiteralPath $absolutePath -Raw -Encoding UTF8 | ConvertFrom-Json
Assert-ExactProperties -Value $evidence -Path '$baseline' -Expected @(
    'schemaVersion', 'evidenceType', 'status', 'datasetKind', 'synthetic',
    'productionMeasurement', 'generatedAt', 'from', 'to', 'windowSeconds',
    'totalEvents', 'normalizedEventsPerDay', 'p95StoredRowBytes',
    'sourceDistribution', 'sourceDistributionTruncated', 'categoryDistribution',
    'eventTypeDistribution', 'bucketSeconds', 'peakEventsPerBucket',
    'concurrencyEvidence', 'containsIdentifiers', 'limitations'
)

if ([int]$evidence.schemaVersion -ne 2) { throw 'schemaVersion must be 2.' }
if ($evidence.evidenceType -ne 'AUDIT_VOLUME_BASELINE') {
    throw 'evidenceType must be AUDIT_VOLUME_BASELINE.'
}
if ($evidence.datasetKind -ne $ExpectedDatasetKind) {
    throw 'datasetKind does not match the independently supplied expected kind.'
}
if ($evidence.status -notin @('COMPLETE', 'INCOMPLETE')) { throw 'Baseline status is invalid.' }
if ($evidence.synthetic -isnot [bool] -or
    $evidence.synthetic -ne ($ExpectedDatasetKind -eq 'SYNTHETIC')) {
    throw 'synthetic marker does not match datasetKind.'
}
if ($evidence.productionMeasurement -isnot [bool] -or
    $evidence.productionMeasurement -ne ($ExpectedDatasetKind -eq 'PRODUCTION')) {
    throw 'productionMeasurement marker does not match datasetKind.'
}
if ($evidence.containsIdentifiers -isnot [bool] -or $evidence.containsIdentifiers) {
    throw 'Baseline evidence must declare containsIdentifiers=false.'
}

$from = [datetimeoffset]::Parse([string]$evidence.from).ToUniversalTime()
$to = [datetimeoffset]::Parse([string]$evidence.to).ToUniversalTime()
$generatedAt = [datetimeoffset]::Parse([string]$evidence.generatedAt).ToUniversalTime()
if ($from -ne $ExpectedFrom.ToUniversalTime() -or $to -ne $ExpectedTo.ToUniversalTime()) {
    throw 'Baseline window does not match independently supplied expected bounds.'
}
if ($generatedAt -lt $to -or $generatedAt -gt [datetimeoffset]::UtcNow.AddMinutes(5)) {
    throw 'Baseline generatedAt is outside the allowed interval.'
}

$expectedWindowSeconds = [long]($to - $from).TotalSeconds
Assert-IntegerInRange -Value $evidence.windowSeconds -Minimum 3600 -Maximum 2678400 `
    -Path '$baseline.windowSeconds'
if ([long]$evidence.windowSeconds -ne $expectedWindowSeconds) {
    throw 'windowSeconds does not match from/to.'
}
Assert-IntegerInRange -Value $evidence.totalEvents -Minimum 1 -Maximum 9223372036854775807 `
    -Path '$baseline.totalEvents'
Assert-IntegerInRange -Value $evidence.bucketSeconds -Minimum 60 -Maximum 3600 `
    -Path '$baseline.bucketSeconds'
Assert-IntegerInRange -Value $evidence.peakEventsPerBucket -Minimum 1 `
    -Maximum ([long]$evidence.totalEvents) -Path '$baseline.peakEventsPerBucket'
if ([decimal]$evidence.p95StoredRowBytes -le 0) { throw 'p95StoredRowBytes must be positive.' }

$expectedPerDay = [decimal]$evidence.totalEvents * 86400 / [decimal]$evidence.windowSeconds
if ([math]::Abs([double]([decimal]$evidence.normalizedEventsPerDay - $expectedPerDay)) -gt 0.02d) {
    throw 'normalizedEventsPerDay is inconsistent with totalEvents/windowSeconds.'
}

if ($evidence.sourceDistributionTruncated -isnot [bool]) {
    throw 'sourceDistributionTruncated must be a JSON boolean.'
}
if ($evidence.sourceDistributionTruncated) {
    if ($RequireComplete) { throw 'Complete baseline evidence cannot truncate sourceDistribution.' }
    Assert-Distribution -Value $evidence.sourceDistribution -ExpectedTotal ([long]$evidence.totalEvents) `
        -MaximumKeys 50 -Path '$baseline.sourceDistribution' -AllowPartial
} else {
    Assert-Distribution -Value $evidence.sourceDistribution -ExpectedTotal ([long]$evidence.totalEvents) `
        -MaximumKeys 50 -Path '$baseline.sourceDistribution'
}
Assert-Distribution -Value $evidence.categoryDistribution -ExpectedTotal ([long]$evidence.totalEvents) `
    -MaximumKeys 16 -Path '$baseline.categoryDistribution'
Assert-Distribution -Value $evidence.eventTypeDistribution -ExpectedTotal ([long]$evidence.totalEvents) `
    -MaximumKeys 128 -Path '$baseline.eventTypeDistribution'

$concurrency = $evidence.concurrencyEvidence
Assert-ExactProperties -Value $concurrency -Path '$baseline.concurrencyEvidence' -Expected @(
    'available', 'metricName', 'source', 'querySha256', 'sampleCount',
    'sampleIntervalSeconds', 'coveredInstances', 'peakConcurrentAppends',
    'coverageComplete', 'evidenceSha256'
)
if ($concurrency.available -isnot [bool] -or $concurrency.coverageComplete -isnot [bool]) {
    throw 'Concurrency availability/coverage markers must be JSON booleans.'
}
if ($concurrency.available) {
    if (-not $concurrency.coverageComplete -or
        $concurrency.metricName -ne 'audit_event_append_in_flight' -or
        $concurrency.source -ne 'PROMETHEUS' -or
        [string]$concurrency.querySha256 -notmatch '^[0-9a-f]{64}$' -or
        [string]$concurrency.evidenceSha256 -notmatch '^[0-9a-f]{64}$') {
        throw 'Available concurrency evidence is not fully bound and covered.'
    }
    Assert-IntegerInRange -Value $concurrency.sampleCount -Minimum 1 -Maximum 1000000000 `
        -Path '$baseline.concurrencyEvidence.sampleCount'
    Assert-IntegerInRange -Value $concurrency.sampleIntervalSeconds -Minimum 1 -Maximum 300 `
        -Path '$baseline.concurrencyEvidence.sampleIntervalSeconds'
    Assert-IntegerInRange -Value $concurrency.coveredInstances -Minimum 1 -Maximum 10000 `
        -Path '$baseline.concurrencyEvidence.coveredInstances'
    Assert-IntegerInRange -Value $concurrency.peakConcurrentAppends -Minimum 1 -Maximum 10000000 `
        -Path '$baseline.concurrencyEvidence.peakConcurrentAppends'
} else {
    if ($null -ne $concurrency.metricName -or $null -ne $concurrency.source -or
        $null -ne $concurrency.querySha256 -or $null -ne $concurrency.sampleIntervalSeconds -or
        $null -ne $concurrency.peakConcurrentAppends -or $null -ne $concurrency.evidenceSha256 -or
        [long]$concurrency.sampleCount -ne 0 -or [long]$concurrency.coveredInstances -ne 0 -or
        $concurrency.coverageComplete) {
        throw 'Unavailable concurrency evidence must not carry unverified measurements or bindings.'
    }
    if ($RequireComplete) {
        throw 'Complete baseline evidence requires runtime concurrency evidence.'
    }
}

$limitations = @($evidence.limitations)
if ($evidence.status -eq 'COMPLETE') {
    if ($limitations.Count -ne 0 -or -not $concurrency.available -or $evidence.sourceDistributionTruncated) {
        throw 'COMPLETE baseline cannot contain unresolved limitations.'
    }
} elseif ($limitations.Count -eq 0) {
    throw 'INCOMPLETE baseline must explain its limitations.'
}
if ($RequireComplete -and $evidence.status -ne 'COMPLETE') {
    throw 'Baseline evidence is not COMPLETE.'
}

Write-Information 'Audit volume baseline evidence is structurally and semantically consistent.' `
    -InformationAction Continue
