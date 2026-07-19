[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateNotNullOrEmpty()]
    [string]$OutputDirectory,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^(?:[0-9a-fA-F]{40}|[0-9a-fA-F]{64})$')]
    [string]$CommitId,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$')]
    [string]$BuildId,

    [ValidateSet('CI', 'LOCAL')]
    [string]$Environment = 'CI',

    [string]$SourceRoot = '',

    [switch]$RequireCleanWorktree,

    [switch]$RequireGateLogs
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($SourceRoot)) {
    $SourceRoot = Join-Path $PSScriptRoot '..\..'
}

$separatorChars = [char[]]@(
    [System.IO.Path]::DirectorySeparatorChar,
    [System.IO.Path]::AltDirectorySeparatorChar
)

function Get-NormalizedFullPath {
    param([Parameter(Mandatory = $true)][string]$Path)
    return [System.IO.Path]::GetFullPath($Path).TrimEnd($separatorChars)
}

function Test-PathWithin {
    param(
        [Parameter(Mandatory = $true)][string]$Candidate,
        [Parameter(Mandatory = $true)][string]$Boundary
    )
    $candidateFull = Get-NormalizedFullPath $Candidate
    $boundaryFull = Get-NormalizedFullPath $Boundary
    return $candidateFull.Equals($boundaryFull, [System.StringComparison]::OrdinalIgnoreCase) -or
        $candidateFull.StartsWith(
            $boundaryFull + [System.IO.Path]::DirectorySeparatorChar,
            [System.StringComparison]::OrdinalIgnoreCase
        )
}

function Get-RelativePathPortable {
    param(
        [Parameter(Mandatory = $true)][string]$BasePath,
        [Parameter(Mandatory = $true)][string]$TargetPath
    )
    $baseFull = Get-NormalizedFullPath $BasePath
    $targetFull = Get-NormalizedFullPath $TargetPath
    if (-not (Test-PathWithin $targetFull $baseFull) -or
        $targetFull.Equals($baseFull, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "A source artifact must be a file below its base path: $TargetPath"
    }
    $relative = $targetFull.Substring($baseFull.Length).TrimStart($separatorChars)
    return $relative.Replace(
        [System.IO.Path]::DirectorySeparatorChar,
        [char]'/'
    ).Replace(
        [System.IO.Path]::AltDirectorySeparatorChar,
        [char]'/'
    )
}

function Assert-NoReparsePoint {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$Boundary
    )
    $boundaryFull = Get-NormalizedFullPath $Boundary
    $current = Get-Item -LiteralPath $Path -Force
    while ($true) {
        if (($current.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
            throw "Reparse points are forbidden in Audit evidence paths: $($current.FullName)"
        }
        $currentFull = Get-NormalizedFullPath $current.FullName
        if ($currentFull.Equals($boundaryFull, [System.StringComparison]::OrdinalIgnoreCase)) {
            break
        }
        $parentPath = Split-Path -Parent $currentFull
        if ([string]::IsNullOrWhiteSpace($parentPath) -or -not (Test-PathWithin $parentPath $boundaryFull)) {
            throw "Audit evidence path escaped its boundary: $Path"
        }
        $current = Get-Item -LiteralPath $parentPath -Force
    }
}

function Assert-StructuredArtifact {
    param([Parameter(Mandatory = $true)][string]$Path)
    $extension = [System.IO.Path]::GetExtension($Path).ToLowerInvariant()
    if ($extension -eq '.json') {
        Get-Content -LiteralPath $Path -Raw -Encoding UTF8 | ConvertFrom-Json | Out-Null
    } elseif ($extension -eq '.xml') {
        [xml](Get-Content -LiteralPath $Path -Raw -Encoding UTF8) | Out-Null
    }
}

function Assert-JUnitArtifactSuccessful {
    param([Parameter(Mandatory = $true)][string]$Path)
    [xml]$document = Get-Content -LiteralPath $Path -Raw -Encoding UTF8
    $suites = @()
    if ($null -ne $document.testsuite) {
        $suites = @($document.testsuite)
    } elseif ($null -ne $document.testsuites) {
        $suites = @($document.testsuites.testsuite | Where-Object { $null -ne $_ })
    }
    if ($suites.Count -eq 0) {
        throw "JUnit artifact has no test suites: $Path"
    }
    $tests = 0
    $failures = 0
    $errors = 0
    $skipped = 0
    foreach ($suite in $suites) {
        $tests += [int]$suite.tests
        $failures += [int]$suite.failures
        $errors += [int]$suite.errors
        $skipped += [int]$suite.skipped
    }
    if ($tests -le 0) {
        throw "JUnit artifact has no executed tests: $Path"
    }
    if ($failures -ne 0 -or $errors -ne 0) {
        throw "JUnit artifact is not successful: $Path (failures=$failures, errors=$errors)"
    }
    return [pscustomobject]@{
        suites = $suites.Count
        tests = $tests
        skipped = $skipped
    }
}

function Assert-SyntheticSummaryBound {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$ExpectedBuildId
    )
    $summary = Get-Content -LiteralPath $Path -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($summary.PSObject.Properties.Name -notcontains 'buildId' -or
        [string]$summary.buildId -cne $ExpectedBuildId) {
        throw "Synthetic summary buildId mismatch: $Path"
    }
    if ($summary.PSObject.Properties.Name -notcontains 'synthetic' -or
        $summary.synthetic -isnot [bool] -or -not $summary.synthetic) {
        throw "Synthetic summary must explicitly declare synthetic=true: $Path"
    }
    if ($summary.PSObject.Properties.Name -notcontains 'productionMeasurement' -or
        $summary.productionMeasurement -isnot [bool] -or $summary.productionMeasurement) {
        throw "Synthetic summary must explicitly declare productionMeasurement=false: $Path"
    }
    if ($summary.PSObject.Properties.Name -contains 'passed' -and
        ($summary.passed -isnot [bool] -or -not $summary.passed)) {
        throw "Synthetic summary declares a failed result: $Path"
    }
}

function Assert-PlaywrightArtifactSuccessful {
    param([Parameter(Mandatory = $true)][string]$Path)
    $result = Get-Content -LiteralPath $Path -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($null -eq $result.stats -or
        [int]$result.stats.expected -lt 15 -or
        [int]$result.stats.unexpected -ne 0 -or
        [int]$result.stats.flaky -ne 0 -or
        [int]$result.stats.skipped -ne 0 -or
        @($result.errors).Count -ne 0) {
        throw "Playwright artifact does not prove the complete unskipped 15-test Audit run: $Path"
    }
}

function Assert-GateLogSuccessful {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$TaskName
    )
    $content = Get-Content -LiteralPath $Path -Raw -Encoding UTF8
    if ($content -notmatch 'BUILD SUCCESSFUL' -or
        $content -match 'BUILD FAILED' -or
        $content -notmatch [regex]::Escape($TaskName)) {
        throw "Gate log does not prove a successful $TaskName execution: $Path"
    }
}

function Get-BundleRelativePath {
    param([Parameter(Mandatory = $true)][string]$SourceRelativePath)
    if ($SourceRelativePath -match '^build/test-results/([^/]+)/([^/]+)$') {
        return "artifacts/junit/$($Matches[1])/$($Matches[2])"
    }
    $fixedMappings = @{
        'build/reports/audit-performance/full/summary.json' = 'artifacts/reports/audit-performance-full.json'
        'build/reports/audit-retention-soak-performance/summary.json' = 'artifacts/reports/audit-retention-soak-performance.json'
        'build/reports/audit-export-performance/full/summary.json' = 'artifacts/reports/audit-export-performance-full.json'
        'build/reports/audit-outbox-performance/summary.json' = 'artifacts/reports/audit-outbox-performance.json'
        'build/reports/audit-prometheus-alert-rules/summary.json' = 'artifacts/reports/audit-prometheus-alert-rules.json'
        'build/audit-ci/npm-audit.json' = 'artifacts/reports/npm-audit.json'
        'src/main/resources/frontend/playwright-report/ui-contract-mocked-results.json' = 'artifacts/frontend/audit-playwright-results.json'
        'src/main/java/com/svedentsov/qa/audit/domain/AuditEventCatalog.java' = 'artifacts/contracts/AuditEventCatalog.java'
        'build/audit-ci/technical-release.log' = 'artifacts/logs/technical-release.log'
        'build/audit-ci/export-gate.log' = 'artifacts/logs/export-gate.log'
    }
    if ($fixedMappings.ContainsKey($SourceRelativePath)) {
        return $fixedMappings[$SourceRelativePath]
    }
    if ($SourceRelativePath -match '^src/main/resources/db/migration/(V4[0-9]{2}__[^/]+\.sql)$') {
        return "artifacts/migrations/$($Matches[1])"
    }
    throw "No allowlisted bundle mapping exists for source artifact: $SourceRelativePath"
}

$sourceRootFull = Get-NormalizedFullPath (Resolve-Path -LiteralPath $SourceRoot).Path
$allowedOutputRoot = Get-NormalizedFullPath (Join-Path $sourceRootFull 'build\audit-technical-evidence')
$outputFull = if ([System.IO.Path]::IsPathRooted($OutputDirectory)) {
    Get-NormalizedFullPath $OutputDirectory
} else {
    Get-NormalizedFullPath (Join-Path $sourceRootFull $OutputDirectory)
}

if ($outputFull.Equals($allowedOutputRoot, [System.StringComparison]::OrdinalIgnoreCase) -or
    -not (Test-PathWithin $outputFull $allowedOutputRoot)) {
    throw "OutputDirectory must be a child of $allowedOutputRoot"
}
if (Test-Path -LiteralPath $outputFull) {
    throw "Refusing to overwrite an existing Audit evidence bundle: $outputFull"
}

$actualCommit = (& git -C $sourceRootFull rev-parse HEAD 2>&1 | Out-String).Trim()
if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($actualCommit)) {
    throw 'Unable to resolve the repository HEAD commit.'
}
if (-not $actualCommit.Equals($CommitId, [System.StringComparison]::OrdinalIgnoreCase)) {
    throw "Commit binding mismatch: expected $CommitId, repository HEAD is $actualCommit"
}

$statusLines = @(& git -C $sourceRootFull status --porcelain=v1 --untracked-files=all 2>&1)
if ($LASTEXITCODE -ne 0) {
    throw 'Unable to inspect the repository worktree.'
}
$dirtyLines = @($statusLines | Where-Object { -not [string]::IsNullOrWhiteSpace([string]$_) })
$sourceState = if ($dirtyLines.Count -eq 0) { 'CLEAN' } else { 'DIRTY' }
if ($RequireCleanWorktree -and $sourceState -ne 'CLEAN') {
    $sample = ($dirtyLines | Select-Object -First 10) -join [Environment]::NewLine
    throw "Technical CI evidence requires a clean worktree. Detected changes:`n$sample"
}
if ($Environment -eq 'CI' -and -not $RequireCleanWorktree) {
    throw 'CI evidence must be created with -RequireCleanWorktree.'
}
if ($Environment -eq 'CI' -and -not $RequireGateLogs) {
    throw 'CI evidence must be created with -RequireGateLogs.'
}

$sourceFiles = [System.Collections.Generic.List[string]]::new()
$seenSourceFiles = [System.Collections.Generic.HashSet[string]]::new(
    [System.StringComparer]::OrdinalIgnoreCase
)

function Add-RequiredFile {
    param([Parameter(Mandatory = $true)][string]$RelativePath)
    $normalizedRelative = $RelativePath.Replace('\', '/')
    $absolutePath = Get-NormalizedFullPath (Join-Path $sourceRootFull $normalizedRelative)
    if (-not (Test-PathWithin $absolutePath $sourceRootFull)) {
        throw "Required artifact escaped the repository root: $RelativePath"
    }
    if (-not (Test-Path -LiteralPath $absolutePath -PathType Leaf)) {
        throw "Required Audit technical artifact is missing: $normalizedRelative"
    }
    $item = Get-Item -LiteralPath $absolutePath -Force
    if ($item.Length -le 0) {
        throw "Required Audit technical artifact is empty: $normalizedRelative"
    }
    Assert-NoReparsePoint -Path $absolutePath -Boundary $sourceRootFull
    Assert-StructuredArtifact -Path $absolutePath
    if ($seenSourceFiles.Add($absolutePath)) {
        $sourceFiles.Add($absolutePath)
    }
}

function Add-RequiredPattern {
    param([Parameter(Mandatory = $true)][string]$Pattern)
    $patternPath = Join-Path $sourceRootFull $Pattern.Replace('/', [System.IO.Path]::DirectorySeparatorChar)
    $matches = @(Get-ChildItem -Path $patternPath -File -ErrorAction SilentlyContinue | Sort-Object FullName)
    if ($matches.Count -eq 0) {
        throw "Required Audit technical artifact pattern has no matches: $Pattern"
    }
    foreach ($match in $matches) {
        $relative = Get-RelativePathPortable -BasePath $sourceRootFull -TargetPath $match.FullName
        Add-RequiredFile $relative
    }
}

$requiredTestTasks = @(
    'auditContractGate',
    'auditPersistenceGate',
    'auditProducerContractGate',
    'auditProducerPersistenceGate',
    'auditSecurityContractGate',
    'auditFullStackHttpGate',
    'auditBrowserFullStackGate',
    'auditExportContractGate',
    'auditExportPerformanceGate',
    'auditOperationsContractGate',
    'auditOutboxPerformanceGate',
    'auditRetentionSoakPerformanceGate',
    'auditPerformanceFullGate',
    'auditPrometheusAlertRulesGate'
)
$expectedTaskMinimums = [ordered]@{
    auditContractGate = @{ suites = 71; tests = 232; maxSkipped = 1 }
    auditPersistenceGate = @{ suites = 21; tests = 55; maxSkipped = 4 }
    auditProducerContractGate = @{ suites = 23; tests = 98; maxSkipped = 0 }
    auditProducerPersistenceGate = @{ suites = 6; tests = 44; maxSkipped = 0 }
    auditSecurityContractGate = @{ suites = 18; tests = 80; maxSkipped = 0 }
    auditFullStackHttpGate = @{ suites = 1; tests = 3; maxSkipped = 0 }
    auditBrowserFullStackGate = @{ suites = 1; tests = 1; maxSkipped = 0 }
    auditExportContractGate = @{ suites = 7; tests = 18; maxSkipped = 0 }
    auditExportPerformanceGate = @{ suites = 1; tests = 1; maxSkipped = 0 }
    auditOperationsContractGate = @{ suites = 13; tests = 35; maxSkipped = 0 }
    auditOutboxPerformanceGate = @{ suites = 2; tests = 6; maxSkipped = 0 }
    auditRetentionSoakPerformanceGate = @{ suites = 1; tests = 1; maxSkipped = 0 }
    auditPerformanceFullGate = @{ suites = 1; tests = 1; maxSkipped = 0 }
    auditPrometheusAlertRulesGate = @{ suites = 2; tests = 4; maxSkipped = 0 }
}
foreach ($taskName in $requiredTestTasks) {
    Add-RequiredPattern "build/test-results/$taskName/TEST-*.xml"
}
foreach ($taskName in $requiredTestTasks) {
    $taskRoot = Get-NormalizedFullPath (Join-Path $sourceRootFull "build/test-results/$taskName")
    $taskFiles = @($sourceFiles | Where-Object { Test-PathWithin $_ $taskRoot })
    $suiteCount = 0
    $testCount = 0
    $skippedCount = 0
    foreach ($taskFile in $taskFiles) {
        $counts = Assert-JUnitArtifactSuccessful -Path $taskFile
        $suiteCount += [int]$counts.suites
        $testCount += [int]$counts.tests
        $skippedCount += [int]$counts.skipped
    }
    $minimum = $expectedTaskMinimums[$taskName]
    if ($suiteCount -lt [int]$minimum.suites -or
        $testCount -lt [int]$minimum.tests -or
        $skippedCount -gt [int]$minimum.maxSkipped) {
        throw "JUnit task evidence is incomplete for $taskName (suites=$suiteCount/$($minimum.suites), tests=$testCount/$($minimum.tests), skipped=$skippedCount/$($minimum.maxSkipped) max)"
    }
}

$requiredReports = @(
    'build/reports/audit-performance/full/summary.json',
    'build/reports/audit-retention-soak-performance/summary.json',
    'build/reports/audit-export-performance/full/summary.json',
    'build/reports/audit-outbox-performance/summary.json',
    'build/reports/audit-prometheus-alert-rules/summary.json',
    'build/audit-ci/npm-audit.json',
    'src/main/resources/frontend/playwright-report/ui-contract-mocked-results.json'
)
foreach ($report in $requiredReports) {
    Add-RequiredFile $report
}
foreach ($summaryPath in $requiredReports[0..4]) {
    Assert-SyntheticSummaryBound `
        -Path (Join-Path $sourceRootFull $summaryPath) `
        -ExpectedBuildId $BuildId
}
Assert-PlaywrightArtifactSuccessful -Path (
    Join-Path $sourceRootFull 'src/main/resources/frontend/playwright-report/ui-contract-mocked-results.json'
)

$npmAudit = Get-Content -LiteralPath (Join-Path $sourceRootFull 'build/audit-ci/npm-audit.json') `
    -Raw -Encoding UTF8 | ConvertFrom-Json
if ([int]$npmAudit.metadata.vulnerabilities.total -ne 0 -or
    [int]$npmAudit.metadata.vulnerabilities.critical -ne 0 -or
    [int]$npmAudit.metadata.vulnerabilities.high -ne 0 -or
    [int]$npmAudit.metadata.vulnerabilities.moderate -ne 0 -or
    [int]$npmAudit.metadata.vulnerabilities.low -ne 0) {
    throw 'Frontend npm audit evidence must contain zero vulnerabilities at every severity.'
}

$catalogPath = 'src/main/java/com/svedentsov/qa/audit/domain/AuditEventCatalog.java'
Add-RequiredFile $catalogPath
foreach ($version in 416..430) {
    Add-RequiredPattern "src/main/resources/db/migration/V${version}__*.sql"
}
if ($RequireGateLogs) {
    Add-RequiredFile 'build/audit-ci/technical-release.log'
    Add-RequiredFile 'build/audit-ci/export-gate.log'
    Assert-GateLogSuccessful `
        -Path (Join-Path $sourceRootFull 'build/audit-ci/technical-release.log') `
        -TaskName 'auditTechnicalReleaseGate'
    Assert-GateLogSuccessful `
        -Path (Join-Path $sourceRootFull 'build/audit-ci/export-gate.log') `
        -TaskName 'auditExportGate'
}

if ($env:OS -eq 'Windows_NT') {
    foreach ($sourceFile in $sourceFiles) {
        $sourceRelative = Get-RelativePathPortable -BasePath $sourceRootFull -TargetPath $sourceFile
        $bundleRelative = Get-BundleRelativePath $sourceRelative
        $destination = Join-Path $outputFull $bundleRelative.Replace(
            '/',
            [System.IO.Path]::DirectorySeparatorChar
        )
        if ($destination.Length -ge 260) {
            throw "OutputDirectory is too long for a portable Windows evidence bundle; projected path length is $($destination.Length): $destination"
        }
    }
}

New-Item -ItemType Directory -Path $outputFull -Force | Out-Null
Assert-NoReparsePoint -Path $outputFull -Boundary $sourceRootFull
$artifactRecords = [System.Collections.Generic.List[object]]::new()
foreach ($sourceFile in ($sourceFiles | Sort-Object)) {
    $sourceRelative = Get-RelativePathPortable -BasePath $sourceRootFull -TargetPath $sourceFile
    $bundleRelative = Get-BundleRelativePath $sourceRelative
    $destination = Join-Path $outputFull $bundleRelative.Replace('/', [System.IO.Path]::DirectorySeparatorChar)
    New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force | Out-Null
    Copy-Item -LiteralPath $sourceFile -Destination $destination
    Assert-NoReparsePoint -Path $destination -Boundary $outputFull
    $destinationItem = Get-Item -LiteralPath $destination
    $artifactRecords.Add([ordered]@{
        path = $bundleRelative
        sha256 = (Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash.ToLowerInvariant()
        sizeBytes = [long]$destinationItem.Length
    })
}

$catalogArtifactPath = 'artifacts/contracts/AuditEventCatalog.java'
$catalogRecord = @($artifactRecords | Where-Object { $_.path -eq $catalogArtifactPath })
if ($catalogRecord.Count -ne 1) {
    throw 'The canonical Audit event catalog was not captured exactly once.'
}

$manifest = [ordered]@{
    schemaVersion = 1
    evidenceType = 'AUDIT_TECHNICAL_EVIDENCE'
    releaseEvidence = $false
    environment = $Environment
    generatedAt = [DateTimeOffset]::UtcNow.ToString('o')
    binding = [ordered]@{
        commitId = $actualCommit.ToLowerInvariant()
        buildId = $BuildId
        flywayHead = 'V430'
        catalogSourceSha256 = $catalogRecord[0].sha256
    }
    source = [ordered]@{
        state = $sourceState
        cleanRequired = [bool]$RequireCleanWorktree
    }
    gates = @(
        [ordered]@{ id = 'TECHNICAL_G1_G6'; status = 'PASSED' },
        [ordered]@{ id = 'CONDITIONAL_EXPORT'; status = 'PASSED' }
    )
    limitations = @(
        'This bundle is technical evidence only and is not release approval.',
        'Product, Security, Privacy and Operations sign-offs are external evidence.',
        'Stage drills, production rollout and the 24-72 hour observation are external evidence.'
    )
    gateLogsIncluded = [bool]$RequireGateLogs
    artifactCount = $artifactRecords.Count
    artifacts = @($artifactRecords)
}

$manifestPath = Join-Path $outputFull 'technical-evidence.json'
$manifest | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $manifestPath -Encoding UTF8
if ((Get-Item -LiteralPath $manifestPath).Length -gt 1MB) {
    throw 'Audit technical evidence manifest exceeds 1 MiB.'
}

Write-Information "Created Audit technical evidence bundle: $outputFull" -InformationAction Continue
Write-Information "Captured $($artifactRecords.Count) hash-bound artifacts for $actualCommit / $BuildId" -InformationAction Continue
Write-Output $outputFull
