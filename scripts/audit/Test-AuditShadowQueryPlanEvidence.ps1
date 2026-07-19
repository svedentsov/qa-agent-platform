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

    [switch]$RequireApproved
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

function Get-Utf8Sha256 {
    param([Parameter(Mandatory = $true)][string]$Value)
    $algorithm = [System.Security.Cryptography.SHA256]::Create()
    try {
        $bytes = [System.Text.Encoding]::UTF8.GetBytes($Value)
        return ([System.BitConverter]::ToString($algorithm.ComputeHash($bytes))).Replace('-', '').ToLowerInvariant()
    } finally {
        $algorithm.Dispose()
    }
}

function Assert-StringArray {
    param(
        [object]$Value,
        [int]$Minimum,
        [int]$Maximum,
        [string]$Pattern,
        [string]$Path
    )
    $items = @($Value)
    if ($items.Count -lt $Minimum -or $items.Count -gt $Maximum) {
        throw "$Path must contain between $Minimum and $Maximum values."
    }
    $seen = @{}
    foreach ($item in $items) {
        if ($item -isnot [string] -or [string]$item -notmatch $Pattern) {
            throw "$Path contains an invalid value."
        }
        if ($seen.ContainsKey([string]$item)) { throw "$Path contains duplicate values." }
        $seen[[string]$item] = $true
    }
}

$fromUtc = $ExpectedFrom.ToUniversalTime()
$toUtc = $ExpectedTo.ToUniversalTime()
$window = $toUtc - $fromUtc
if ($window -lt [timespan]::FromHours(1) -or $window -gt [timespan]::FromDays(31)) {
    throw 'Expected query-plan window must be between 1 hour and 31 days.'
}

$absolutePath = [System.IO.Path]::GetFullPath($EvidencePath)
$item = Get-Item -LiteralPath $absolutePath -Force
if ($item.PSIsContainer -or $item.LinkType -or
    (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0)) {
    throw 'Shadow query-plan evidence must be a regular non-link file.'
}
if ($item.Length -le 0 -or $item.Length -gt 1MB) {
    throw 'Shadow query-plan evidence size must be between 1 byte and 1 MiB.'
}

$evidence = Get-Content -LiteralPath $absolutePath -Raw -Encoding UTF8 | ConvertFrom-Json
Assert-ExactProperties -Value $evidence -Path '$plans' -Expected @(
    'schemaVersion', 'evidenceType', 'status', 'environment', 'commitId', 'buildId',
    'capturedAt', 'reviewedAt', 'generatedAt', 'from', 'to', 'databaseVersion',
    'querySetSha256', 'reviewStatus', 'reviewReference', 'plans',
    'containsIdentifiers', 'limitations'
)

Assert-IntegerInRange -Value $evidence.schemaVersion -Minimum 1 -Maximum 1 `
    -Path '$plans.schemaVersion'
if ($evidence.evidenceType -ne 'AUDIT_SHADOW_QUERY_PLANS') {
    throw 'evidenceType must be AUDIT_SHADOW_QUERY_PLANS.'
}
if ($evidence.status -ne 'COMPLETE') { throw 'Shadow query-plan status must be COMPLETE.' }
if ($evidence.environment -ne $ExpectedEnvironment) {
    throw 'Shadow query-plan environment does not match the expected environment.'
}
if ($evidence.commitId -ne $ExpectedCommitId -or $evidence.buildId -ne $ExpectedBuildId) {
    throw 'Shadow query-plan commit/build binding does not match trusted values.'
}
if ($evidence.querySetSha256 -ne $ExpectedQuerySetSha256) {
    throw 'Shadow querySetSha256 does not match the reviewed query set.'
}
if ([string]$evidence.databaseVersion -notmatch '^PostgreSQL 1[4-9](?:\.[0-9]+)*(?: .*)?$') {
    throw 'databaseVersion must identify a supported PostgreSQL release.'
}
if ($evidence.reviewStatus -notin @('PENDING', 'APPROVED')) {
    throw 'Shadow query-plan reviewStatus is invalid.'
}
if ($evidence.containsIdentifiers -isnot [bool] -or $evidence.containsIdentifiers) {
    throw 'Shadow query-plan evidence must declare containsIdentifiers=false.'
}

$from = [datetimeoffset]::Parse([string]$evidence.from).ToUniversalTime()
$to = [datetimeoffset]::Parse([string]$evidence.to).ToUniversalTime()
$capturedAt = [datetimeoffset]::Parse([string]$evidence.capturedAt).ToUniversalTime()
$generatedAt = [datetimeoffset]::Parse([string]$evidence.generatedAt).ToUniversalTime()
if ($from -ne $fromUtc -or $to -ne $toUtc) {
    throw 'Shadow query-plan window does not match independently supplied bounds.'
}
if ($capturedAt -lt $to -or $generatedAt -lt $capturedAt -or
    $generatedAt -gt [datetimeoffset]::UtcNow.AddMinutes(5)) {
    throw 'Shadow query-plan timestamps are outside the allowed order.'
}
if ($evidence.reviewStatus -eq 'APPROVED') {
    if ([string]$evidence.reviewReference -notmatch '^[A-Z][A-Z0-9._:-]{2,127}$') {
        throw 'Approved query plans require a bounded reviewReference.'
    }
    $reviewedAt = [datetimeoffset]::Parse([string]$evidence.reviewedAt).ToUniversalTime()
    if ($reviewedAt -lt $capturedAt -or $reviewedAt -gt $generatedAt) {
        throw 'reviewedAt must be between capturedAt and generatedAt.'
    }
} elseif ($null -ne $evidence.reviewReference -or $null -ne $evidence.reviewedAt) {
    throw 'Pending query plans must not claim reviewReference or reviewedAt.'
}

$plans = @($evidence.plans)
if ($plans.Count -ne 4) { throw 'Shadow query-plan evidence must contain exactly four plans.' }
$expectedNames = @('DETAIL', 'FACETS', 'LIST', 'RELATED')
$actualNames = @($plans | ForEach-Object { [string]$_.queryName } | Sort-Object)
if (@(Compare-Object -ReferenceObject $expectedNames -DifferenceObject $actualNames).Count -ne 0) {
    throw 'Shadow query-plan evidence must cover LIST, DETAIL, RELATED and FACETS exactly once.'
}

$queryHashes = @{}
foreach ($plan in $plans) {
    $path = "`$plans.$($plan.queryName)"
    Assert-ExactProperties -Value $plan -Path $path -Expected @(
        'queryName', 'querySha256', 'planSha256', 'planJson', 'nodeTypes',
        'relationNames', 'indexNames', 'totalCost', 'planRows',
        'sequentialScanDetected'
    )
    if ([string]$plan.querySha256 -notmatch '^[0-9a-f]{64}$' -or
        [string]$plan.planSha256 -notmatch '^[0-9a-f]{64}$') {
        throw "$path query/plan digests must be lowercase SHA-256 values."
    }
    if ($queryHashes.ContainsKey([string]$plan.querySha256)) {
        throw 'Each shadow query plan must bind a distinct reviewed query.'
    }
    $queryHashes[[string]$plan.querySha256] = $true
    $planJson = [string]$plan.planJson
    if ([string]::IsNullOrWhiteSpace($planJson) -or $planJson.Length -gt 262144) {
        throw "$path planJson must be non-empty and at most 256 KiB."
    }
    if ((Get-Utf8Sha256 -Value $planJson) -ne [string]$plan.planSha256) {
        throw "$path planSha256 does not bind the exact planJson bytes."
    }
    try { $planDocument = $planJson | ConvertFrom-Json } catch { throw "$path planJson is not valid JSON." }
    $planDocuments = @($planDocument)
    if ($planDocuments.Count -ne 1 -or $null -eq $planDocuments[0].Plan) {
        throw "$path planJson must contain exactly one root Plan object."
    }
    if ($planJson -match '(?i)[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}' -or
        $planJson -match '(?i)\b[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}\b' -or
        $planJson -match '(?i)\b[0-9a-f]{32,64}\b') {
        throw "$path planJson contains a possible runtime identifier."
    }
    Assert-StringArray -Value $plan.nodeTypes -Minimum 1 -Maximum 32 `
        -Pattern '^[A-Za-z][A-Za-z0-9 _-]{0,63}$' -Path "$path.nodeTypes"
    Assert-StringArray -Value $plan.relationNames -Minimum 1 -Maximum 8 `
        -Pattern '^audit_events$' -Path "$path.relationNames"
    Assert-StringArray -Value $plan.indexNames -Minimum 0 -Maximum 32 `
        -Pattern '^(?:ix_audit_events_[a-z0-9_]+|audit_events_pkey)$' -Path "$path.indexNames"
    $derivedNodeTypes = @([regex]::Matches(
        $planJson, '"Node Type"\s*:\s*"([^"]+)"'
    ) | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique)
    $derivedRelationNames = @([regex]::Matches(
        $planJson, '"Relation Name"\s*:\s*"([^"]+)"'
    ) | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique)
    $derivedIndexNames = @([regex]::Matches(
        $planJson, '"Index Name"\s*:\s*"([^"]+)"'
    ) | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique)
    if ((@($plan.nodeTypes | Sort-Object) -join "`n") -ne ($derivedNodeTypes -join "`n") -or
        (@($plan.relationNames | Sort-Object) -join "`n") -ne ($derivedRelationNames -join "`n") -or
        (@($plan.indexNames | Sort-Object) -join "`n") -ne ($derivedIndexNames -join "`n")) {
        throw "$path summaries must exactly match planJson."
    }
    Assert-DecimalInRange -Value $plan.totalCost -Minimum 0.000001 -Maximum 1000000000000000 `
        -Path "$path.totalCost"
    Assert-DecimalInRange -Value $planDocuments[0].Plan.'Total Cost' `
        -Minimum 0.000001 -Maximum 1000000000000000 -Path "$path.planJson.Plan.Total Cost"
    if ([decimal]$plan.totalCost -ne [decimal]$planDocuments[0].Plan.'Total Cost') {
        throw "$path.totalCost does not match the root planJson cost."
    }
    Assert-IntegerInRange -Value $plan.planRows -Minimum 0 -Maximum 9223372036854775807 `
        -Path "$path.planRows"
    Assert-IntegerInRange -Value $planDocuments[0].Plan.'Plan Rows' -Minimum 0 `
        -Maximum 9223372036854775807 -Path "$path.planJson.Plan.Plan Rows"
    if ([long]$plan.planRows -ne [long]$planDocuments[0].Plan.'Plan Rows') {
        throw "$path.planRows does not match the root planJson row estimate."
    }
    if ($plan.sequentialScanDetected -isnot [bool]) {
        throw "$path.sequentialScanDetected must be a JSON boolean."
    }
    $actualSequential = $derivedNodeTypes -contains 'Seq Scan'
    if ([bool]$plan.sequentialScanDetected -ne $actualSequential) {
        throw "$path.sequentialScanDetected does not match planJson."
    }
}

$mandatoryLimitations = @(
    'Query plans use prepared/generic parameters and contain no runtime identifiers.',
    'Approval authenticity remains external to this artifact.'
)
$expectedLimitations = @($mandatoryLimitations)
if ($evidence.reviewStatus -eq 'PENDING') { $expectedLimitations += 'DBA query-plan review is pending.' }
$actualLimitations = @($evidence.limitations)
if ($actualLimitations.Count -ne $expectedLimitations.Count -or
    @(Compare-Object -ReferenceObject $expectedLimitations -DifferenceObject $actualLimitations).Count -ne 0) {
    throw 'Shadow query-plan limitations do not preserve the review boundary.'
}
if ($RequireApproved -and $evidence.reviewStatus -ne 'APPROVED') {
    throw 'Shadow query-plan evidence is not APPROVED.'
}

Write-Information 'Audit shadow query-plan evidence is structurally and semantically consistent.' `
    -InformationAction Continue
