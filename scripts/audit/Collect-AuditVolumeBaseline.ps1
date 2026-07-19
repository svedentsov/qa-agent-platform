[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('SYNTHETIC', 'STAGE', 'PRODUCTION')]
    [string]$DatasetKind,

    [Parameter(Mandatory = $true)]
    [datetimeoffset]$From,

    [datetimeoffset]$To = [datetimeoffset]::UtcNow,

    [ValidateRange(60, 3600)]
    [int]$BucketSeconds = 60,

    [ValidateRange(1, 50)]
    [int]$MaxSources = 25,

    [string]$ConcurrencyEvidencePath,

    [string]$DatabaseHost = 'localhost',

    [ValidateRange(1, 65535)]
    [int]$DatabasePort = 5432,

    [ValidatePattern('^[A-Za-z0-9_][A-Za-z0-9_.-]{0,62}$')]
    [string]$DatabaseName = 'ragdb',

    [ValidatePattern('^[A-Za-z0-9_][A-Za-z0-9_.-]{0,62}$')]
    [string]$DatabaseUser = 'qa_audit_query',

    [string]$OutputPath = 'build/reports/audit-volume-baseline.json'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$fromUtc = $From.ToUniversalTime()
$toUtc = $To.ToUniversalTime()
$window = $toUtc - $fromUtc
if ($window -lt [timespan]::FromHours(1) -or $window -gt [timespan]::FromDays(31)) {
    throw 'Audit volume baseline window must be between 1 hour and 31 days.'
}
if ($DatasetKind -ne 'SYNTHETIC' -and [string]::IsNullOrWhiteSpace($ConcurrencyEvidencePath)) {
    throw 'STAGE/PRODUCTION baseline requires -ConcurrencyEvidencePath for the exact same window.'
}
if ($DatasetKind -eq 'SYNTHETIC' -and -not [string]::IsNullOrWhiteSpace($ConcurrencyEvidencePath)) {
    throw 'Synthetic baseline cannot consume stage/production runtime concurrency evidence.'
}

$psql = Get-Command psql -ErrorAction Stop
$sqlFile = [System.IO.Path]::GetFullPath((
    Join-Path $PSScriptRoot '..\..\docker\postgres\maintenance\report-audit-volume-baseline.sql'
))
$concurrencyValidator = [System.IO.Path]::GetFullPath((
    Join-Path $PSScriptRoot 'Test-AuditRuntimeConcurrencyEvidence.ps1'
))
$baselineValidator = [System.IO.Path]::GetFullPath((
    Join-Path $PSScriptRoot 'Test-AuditVolumeBaselineEvidence.ps1'
))
foreach ($requiredPath in @($sqlFile, $concurrencyValidator, $baselineValidator)) {
    if (-not (Test-Path -LiteralPath $requiredPath -PathType Leaf)) {
        throw "Required Audit baseline asset is absent: $requiredPath"
    }
}

$absoluteOutput = [System.IO.Path]::GetFullPath($OutputPath)
$outputDirectory = Split-Path -Parent $absoluteOutput
New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null

$concurrency = $null
$concurrencyHash = $null
if (-not [string]::IsNullOrWhiteSpace($ConcurrencyEvidencePath)) {
    $absoluteConcurrency = [System.IO.Path]::GetFullPath($ConcurrencyEvidencePath)
    & $concurrencyValidator `
        -EvidencePath $absoluteConcurrency `
        -ExpectedEnvironment $DatasetKind `
        -ExpectedFrom $fromUtc `
        -ExpectedTo $toUtc
    $concurrency = Get-Content -LiteralPath $absoluteConcurrency -Raw -Encoding UTF8 | ConvertFrom-Json
    $concurrencyHash = (Get-FileHash -LiteralPath $absoluteConcurrency -Algorithm SHA256).Hash.ToLowerInvariant()
}

$previousPassword = $env:PGPASSWORD
try {
    if ([string]::IsNullOrWhiteSpace($env:PGPASSWORD)) {
        if ([string]::IsNullOrWhiteSpace($env:QA_DB_AUDIT_QUERY_PASSWORD)) {
            throw 'Set PGPASSWORD or QA_DB_AUDIT_QUERY_PASSWORD from the secret manager.'
        }
        $env:PGPASSWORD = $env:QA_DB_AUDIT_QUERY_PASSWORD
    }

    $arguments = @(
        '--no-psqlrc',
        '--quiet',
        '--tuples-only',
        '--no-align',
        '--host', $DatabaseHost,
        '--port', $DatabasePort,
        '--dbname', $DatabaseName,
        '--username', $DatabaseUser,
        '--set', "from_utc=$($fromUtc.ToString('O'))",
        '--set', "to_utc=$($toUtc.ToString('O'))",
        '--set', "bucket_seconds=$BucketSeconds",
        '--set', "max_sources=$MaxSources",
        '--set', "dataset_kind=$DatasetKind",
        '--file', $sqlFile
    )
    $result = & $psql.Source @arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Audit volume baseline query failed with exit code $LASTEXITCODE."
    }
    $rawJson = ($result -join [Environment]::NewLine).Trim()
    if ([string]::IsNullOrWhiteSpace($rawJson)) {
        throw 'Audit volume baseline query returned no JSON.'
    }
    $raw = $rawJson | ConvertFrom-Json
    if ($raw.evidenceType -ne 'AUDIT_VOLUME_BASELINE' -or $raw.datasetKind -ne $DatasetKind) {
        throw 'Audit volume baseline query returned an unexpected contract.'
    }
    if ([long]$raw.totalEvents -le 0) {
        throw 'Audit volume baseline window contains no events.'
    }
    if ($raw.sourceDistributionTruncated -and $DatasetKind -ne 'SYNTHETIC') {
        throw 'STAGE/PRODUCTION sourceDistribution is truncated; increase -MaxSources and rerun.'
    }

    $hasConcurrency = $null -ne $concurrency
    $limitations = @()
    if (-not $hasConcurrency) {
        $limitations += 'Runtime concurrency evidence is unavailable; this result cannot close the production load-profile decision.'
    }
    if ($raw.sourceDistributionTruncated) {
        $limitations += 'Source distribution is truncated; this result cannot close the production load-profile decision.'
    }

    $evidence = [ordered]@{
        schemaVersion = 2
        evidenceType = 'AUDIT_VOLUME_BASELINE'
        status = if ($limitations.Count -eq 0) { 'COMPLETE' } else { 'INCOMPLETE' }
        datasetKind = $DatasetKind
        synthetic = $DatasetKind -eq 'SYNTHETIC'
        productionMeasurement = $DatasetKind -eq 'PRODUCTION'
        generatedAt = [string]$raw.generatedAt
        from = $fromUtc.ToString('O')
        to = $toUtc.ToString('O')
        windowSeconds = [long]$raw.windowSeconds
        totalEvents = [long]$raw.totalEvents
        normalizedEventsPerDay = [decimal]$raw.normalizedEventsPerDay
        p95StoredRowBytes = [decimal]$raw.p95StoredRowBytes
        sourceDistribution = $raw.sourceDistribution
        sourceDistributionTruncated = [bool]$raw.sourceDistributionTruncated
        categoryDistribution = $raw.categoryDistribution
        eventTypeDistribution = $raw.eventTypeDistribution
        bucketSeconds = [int]$raw.bucketSeconds
        peakEventsPerBucket = [long]$raw.peakEventsPerBucket
        concurrencyEvidence = if ($hasConcurrency) {
            [ordered]@{
                available = $true
                metricName = [string]$concurrency.metricName
                source = [string]$concurrency.source
                querySha256 = [string]$concurrency.querySha256
                sampleCount = [long]$concurrency.sampleCount
                sampleIntervalSeconds = [int]$concurrency.sampleIntervalSeconds
                coveredInstances = [int]$concurrency.coveredInstances
                peakConcurrentAppends = [long]$concurrency.peakConcurrentAppends
                coverageComplete = [bool]$concurrency.coverageComplete
                evidenceSha256 = $concurrencyHash
            }
        } else {
            [ordered]@{
                available = $false
                metricName = $null
                source = $null
                querySha256 = $null
                sampleCount = 0
                sampleIntervalSeconds = $null
                coveredInstances = 0
                peakConcurrentAppends = $null
                coverageComplete = $false
                evidenceSha256 = $null
            }
        }
        containsIdentifiers = $false
        limitations = $limitations
    }

    $json = $evidence | ConvertTo-Json -Depth 10
    $temporaryOutput = Join-Path $outputDirectory ([System.IO.Path]::GetRandomFileName())
    try {
        [System.IO.File]::WriteAllText(
            $temporaryOutput,
            $json,
            [System.Text.UTF8Encoding]::new($false)
        )
        $validationArguments = @{
            EvidencePath = $temporaryOutput
            ExpectedDatasetKind = $DatasetKind
            ExpectedFrom = $fromUtc
            ExpectedTo = $toUtc
        }
        if ($DatasetKind -ne 'SYNTHETIC') {
            $validationArguments.RequireComplete = $true
        }
        & $baselineValidator @validationArguments
        Move-Item -LiteralPath $temporaryOutput -Destination $absoluteOutput -Force
    } finally {
        Remove-Item -LiteralPath $temporaryOutput -Force -ErrorAction SilentlyContinue
    }
    Write-Information "Audit volume baseline evidence written to $absoluteOutput" `
        -InformationAction Continue
} finally {
    if ($null -eq $previousPassword) {
        Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
    } else {
        $env:PGPASSWORD = $previousPassword
    }
}
