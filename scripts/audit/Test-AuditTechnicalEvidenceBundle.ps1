[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$BundleDirectory,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^(?:[0-9a-fA-F]{40}|[0-9a-fA-F]{64})$')]
    [string]$ExpectedCommitId,

    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$')]
    [string]$ExpectedBuildId,

    [switch]$RequireCleanSource,

    [switch]$RequireGateLogs
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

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
        throw "A bundle entry must be below the bundle root: $TargetPath"
    }
    return $targetFull.Substring($baseFull.Length).TrimStart($separatorChars).Replace(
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
            throw "Audit evidence path escaped its bundle boundary: $Path"
        }
        $current = Get-Item -LiteralPath $parentPath -Force
    }
}

function Assert-ExactProperties {
    param(
        [Parameter(Mandatory = $true)]$Object,
        [Parameter(Mandatory = $true)][string[]]$Expected,
        [Parameter(Mandatory = $true)][string]$Label
    )
    $actual = @($Object.PSObject.Properties.Name | Sort-Object)
    $wanted = @($Expected | Sort-Object)
    $difference = @(Compare-Object -ReferenceObject $wanted -DifferenceObject $actual)
    if ($difference.Count -ne 0) {
        throw "$Label does not match the strict schema. Properties: $($actual -join ', ')"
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
    if ($tests -le 0 -or $failures -ne 0 -or $errors -ne 0) {
        throw "JUnit artifact does not prove a successful test run: $Path (tests=$tests, failures=$failures, errors=$errors)"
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
        throw "Synthetic summary buildId does not match independently supplied expected build ID: $Path"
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

$bundleFull = Get-NormalizedFullPath (Resolve-Path -LiteralPath $BundleDirectory).Path
if (-not (Test-Path -LiteralPath $bundleFull -PathType Container)) {
    throw "Audit technical evidence bundle does not exist: $bundleFull"
}
Assert-NoReparsePoint -Path $bundleFull -Boundary $bundleFull

$manifestPath = Join-Path $bundleFull 'technical-evidence.json'
if (-not (Test-Path -LiteralPath $manifestPath -PathType Leaf)) {
    throw 'technical-evidence.json is missing.'
}
$manifestItem = Get-Item -LiteralPath $manifestPath -Force
if ($manifestItem.Length -le 0 -or $manifestItem.Length -gt 1MB) {
    throw 'technical-evidence.json must be non-empty and at most 1 MiB.'
}
Assert-NoReparsePoint -Path $manifestPath -Boundary $bundleFull
$manifest = Get-Content -LiteralPath $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json

Assert-ExactProperties $manifest @(
    'schemaVersion', 'evidenceType', 'releaseEvidence', 'environment', 'generatedAt',
    'binding', 'source', 'gates', 'limitations', 'gateLogsIncluded', 'artifactCount', 'artifacts'
) 'technical evidence manifest'
if ([int]$manifest.schemaVersion -ne 1) { throw 'schemaVersion must be 1.' }
if ($manifest.evidenceType -ne 'AUDIT_TECHNICAL_EVIDENCE') { throw 'evidenceType is invalid.' }
if ($manifest.releaseEvidence -isnot [bool] -or $manifest.releaseEvidence) {
    throw 'releaseEvidence must be the JSON boolean false.'
}
if ($manifest.environment -notin @('CI', 'LOCAL')) { throw 'environment must be CI or LOCAL.' }
try {
    [DateTimeOffset]::Parse([string]$manifest.generatedAt) | Out-Null
} catch {
    throw 'generatedAt is not a valid timestamp.'
}

Assert-ExactProperties $manifest.binding @(
    'commitId', 'buildId', 'flywayHead', 'catalogSourceSha256'
) 'binding'
if (-not ([string]$manifest.binding.commitId).Equals(
        $ExpectedCommitId,
        [System.StringComparison]::OrdinalIgnoreCase
    )) {
    throw 'Manifest commitId does not match the independently supplied expected commit.'
}
if ([string]$manifest.binding.buildId -cne $ExpectedBuildId) {
    throw 'Manifest buildId does not match the independently supplied expected build ID.'
}
if ($manifest.binding.flywayHead -ne 'V430') { throw 'flywayHead must be V430.' }
if ([string]$manifest.binding.catalogSourceSha256 -notmatch '^[0-9a-f]{64}$') {
    throw 'catalogSourceSha256 must be lowercase SHA-256.'
}

Assert-ExactProperties $manifest.source @('state', 'cleanRequired') 'source'
if ($manifest.source.state -notin @('CLEAN', 'DIRTY')) { throw 'source.state is invalid.' }
if ($manifest.source.cleanRequired -isnot [bool]) { throw 'source.cleanRequired must be boolean.' }
if ($RequireCleanSource -and $manifest.source.state -ne 'CLEAN') {
    throw 'The evidence was not produced from a clean source checkout.'
}
if ($manifest.environment -eq 'CI' -and
    ($manifest.source.state -ne 'CLEAN' -or -not $manifest.source.cleanRequired)) {
    throw 'CI evidence must attest a required clean source checkout.'
}

$gates = @($manifest.gates)
if ($gates.Count -ne 2) { throw 'Exactly two technical gate claims are required.' }
$gateMap = @{}
foreach ($gate in $gates) {
    Assert-ExactProperties $gate @('id', 'status') 'gate'
    if ($gateMap.ContainsKey([string]$gate.id)) { throw "Duplicate gate id: $($gate.id)" }
    $gateMap[[string]$gate.id] = [string]$gate.status
}
foreach ($requiredGate in @('TECHNICAL_G1_G6', 'CONDITIONAL_EXPORT')) {
    if (-not $gateMap.ContainsKey($requiredGate) -or $gateMap[$requiredGate] -ne 'PASSED') {
        throw "Required technical gate is not PASSED: $requiredGate"
    }
}
if (@($manifest.limitations).Count -lt 3) {
    throw 'Technical evidence limitations must explicitly preserve external release boundaries.'
}
if ($manifest.gateLogsIncluded -isnot [bool]) { throw 'gateLogsIncluded must be boolean.' }
if ($RequireGateLogs -and -not $manifest.gateLogsIncluded) {
    throw 'Gate logs were required but not declared in the bundle.'
}

$requiredTestTasks = @(
    'auditContractGate', 'auditPersistenceGate', 'auditProducerContractGate',
    'auditProducerPersistenceGate', 'auditSecurityContractGate', 'auditFullStackHttpGate',
    'auditBrowserFullStackGate', 'auditExportContractGate', 'auditExportPerformanceGate',
    'auditOperationsContractGate', 'auditOutboxPerformanceGate',
    'auditRetentionSoakPerformanceGate', 'auditPerformanceFullGate',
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
$expectedMigrationPaths = @(
    'artifacts/migrations/V416__Create_canonical_audit_foundation.sql',
    'artifacts/migrations/V417__Seed_audit_permission_catalog.sql',
    'artifacts/migrations/V418__Harden_audit_retention_operations.sql',
    'artifacts/migrations/V419__Create_secure_audit_export_jobs.sql',
    'artifacts/migrations/V420__Make_audit_export_trail_and_cleanup_crash_safe.sql',
    'artifacts/migrations/V421__Separate_durable_delegation_child_run_coordinates.sql',
    'artifacts/migrations/V422__Index_audit_related_coordinates.sql',
    'artifacts/migrations/V423__Create_audit_runtime_completeness_ledger.sql',
    'artifacts/migrations/V424__Register_audit_export_runtime_expectations.sql',
    'artifacts/migrations/V425__Register_agent_runtime_expectations.sql',
    'artifacts/migrations/V426__Register_remaining_runtime_source_receipts.sql',
    'artifacts/migrations/V427__Project_assistant_failures_to_canonical_audit.sql',
    'artifacts/migrations/V428__Allow_distinct_file_uploads_with_same_name.sql',
    'artifacts/migrations/V429__Trust_proven_owner_source_inheritance.sql',
    'artifacts/migrations/V430__Harden_security_definer_execution_privileges.sql'
)
$summaryArtifactPaths = @(
    'artifacts/reports/audit-performance-full.json',
    'artifacts/reports/audit-retention-soak-performance.json',
    'artifacts/reports/audit-export-performance-full.json',
    'artifacts/reports/audit-outbox-performance.json',
    'artifacts/reports/audit-prometheus-alert-rules.json'
)
$requiredExactPaths = [System.Collections.Generic.List[string]]::new()
foreach ($requiredPath in @(
    $summaryArtifactPaths + @(
    'artifacts/reports/npm-audit.json',
    'artifacts/frontend/audit-playwright-results.json',
    'artifacts/contracts/AuditEventCatalog.java'
    ) + $expectedMigrationPaths
)) {
    $requiredExactPaths.Add($requiredPath)
}
$includeGateLogs = [bool]$manifest.gateLogsIncluded
if ($includeGateLogs) {
    $requiredExactPaths.Add('artifacts/logs/technical-release.log')
    $requiredExactPaths.Add('artifacts/logs/export-gate.log')
}
$allowedExactPaths = [System.Collections.Generic.HashSet[string]]::new(
    [System.StringComparer]::Ordinal
)
foreach ($requiredPath in $requiredExactPaths) {
    $null = $allowedExactPaths.Add($requiredPath)
}

$artifacts = @($manifest.artifacts)
if ($artifacts.Count -eq 0 -or [int]$manifest.artifactCount -ne $artifacts.Count) {
    throw 'artifactCount must match a non-empty artifacts array.'
}
$artifactPaths = [System.Collections.Generic.HashSet[string]]::new(
    [System.StringComparer]::OrdinalIgnoreCase
)
$artifactPathsExact = [System.Collections.Generic.HashSet[string]]::new(
    [System.StringComparer]::Ordinal
)
$artifactByPath = @{}
$junitTaskCounts = @{}
foreach ($taskName in $requiredTestTasks) {
    $junitTaskCounts[$taskName] = [ordered]@{ suites = 0; tests = 0; skipped = 0 }
}
foreach ($artifact in $artifacts) {
    Assert-ExactProperties $artifact @('path', 'sha256', 'sizeBytes') 'artifact'
    $relativePath = [string]$artifact.path
    if ([string]::IsNullOrWhiteSpace($relativePath) -or
        $relativePath.Contains('\') -or
        [System.IO.Path]::IsPathRooted($relativePath) -or
        -not $relativePath.StartsWith('artifacts/', [System.StringComparison]::Ordinal) -or
        @($relativePath.Split('/') | Where-Object { $_ -in @('', '.', '..') }).Count -ne 0) {
        throw "Unsafe artifact path: $relativePath"
    }
    if (-not $artifactPaths.Add($relativePath)) { throw "Duplicate artifact path: $relativePath" }
    $null = $artifactPathsExact.Add($relativePath)
    $junitTaskName = $null
    $isJUnitPath = $relativePath -match '^artifacts/junit/([^/]+)/TEST-[^/]+\.xml$'
    if ($isJUnitPath) {
        $junitTaskName = [string]$Matches[1]
        if ($junitTaskName -cnotin $requiredTestTasks) {
            throw "JUnit artifact belongs to a non-allowlisted task: $relativePath"
        }
    } elseif (-not $allowedExactPaths.Contains($relativePath)) {
        throw "Artifact path is outside the strict Audit evidence allowlist: $relativePath"
    }
    if ([string]$artifact.sha256 -notmatch '^[0-9a-f]{64}$') {
        throw "Artifact SHA-256 is invalid: $relativePath"
    }
    $absolutePath = Get-NormalizedFullPath (Join-Path $bundleFull $relativePath)
    if (-not (Test-PathWithin $absolutePath $bundleFull) -or
        -not (Test-Path -LiteralPath $absolutePath -PathType Leaf)) {
        throw "Artifact is missing or escaped the bundle: $relativePath"
    }
    Assert-NoReparsePoint -Path $absolutePath -Boundary $bundleFull
    $item = Get-Item -LiteralPath $absolutePath
    if ($item.Length -le 0 -or [long]$artifact.sizeBytes -ne [long]$item.Length) {
        throw "Artifact size mismatch: $relativePath"
    }
    $actualHash = (Get-FileHash -LiteralPath $absolutePath -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actualHash -cne [string]$artifact.sha256) {
        throw "Artifact SHA-256 mismatch: $relativePath"
    }
    $extension = [System.IO.Path]::GetExtension($absolutePath).ToLowerInvariant()
    if ($extension -eq '.json') {
        Get-Content -LiteralPath $absolutePath -Raw -Encoding UTF8 | ConvertFrom-Json | Out-Null
    } elseif ($extension -eq '.xml') {
        [xml](Get-Content -LiteralPath $absolutePath -Raw -Encoding UTF8) | Out-Null
    }
    if ($isJUnitPath) {
        $counts = Assert-JUnitArtifactSuccessful -Path $absolutePath
        $junitTaskCounts[$junitTaskName].suites += [int]$counts.suites
        $junitTaskCounts[$junitTaskName].tests += [int]$counts.tests
        $junitTaskCounts[$junitTaskName].skipped += [int]$counts.skipped
    }
    $artifactByPath[$relativePath] = $artifact
}

foreach ($taskName in $requiredTestTasks) {
    $prefix = "artifacts/junit/$taskName/TEST-"
    if (@($artifactPaths | Where-Object { $_.StartsWith($prefix, [System.StringComparison]::Ordinal) -and $_.EndsWith('.xml') }).Count -eq 0) {
        throw "JUnit evidence is missing for $taskName"
    }
    $actual = $junitTaskCounts[$taskName]
    $minimum = $expectedTaskMinimums[$taskName]
    if ([int]$actual.suites -lt [int]$minimum.suites -or
        [int]$actual.tests -lt [int]$minimum.tests -or
        [int]$actual.skipped -gt [int]$minimum.maxSkipped) {
        throw "JUnit task evidence is incomplete for $taskName (suites=$($actual.suites)/$($minimum.suites), tests=$($actual.tests)/$($minimum.tests), skipped=$($actual.skipped)/$($minimum.maxSkipped) max)"
    }
}
foreach ($requiredPath in $requiredExactPaths) {
    if (-not $artifactPaths.Contains($requiredPath)) {
        throw "Required Audit technical artifact is absent: $requiredPath"
    }
}

$allowedDirectories = [System.Collections.Generic.HashSet[string]]::new(
    [System.StringComparer]::Ordinal
)
foreach ($artifactPath in $artifactPathsExact) {
    $segments = $artifactPath.Split('/')
    for ($index = 1; $index -lt $segments.Length; $index++) {
        $null = $allowedDirectories.Add(($segments[0..($index - 1)] -join '/'))
    }
}
$actualArtifactPaths = [System.Collections.Generic.HashSet[string]]::new(
    [System.StringComparer]::Ordinal
)
foreach ($bundleItem in @(Get-ChildItem -LiteralPath $bundleFull -Recurse -Force)) {
    if (($bundleItem.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
        throw "Reparse points are forbidden in Audit evidence paths: $($bundleItem.FullName)"
    }
    $entryPath = Get-RelativePathPortable -BasePath $bundleFull -TargetPath $bundleItem.FullName
    if ($bundleItem.PSIsContainer) {
        if (-not $allowedDirectories.Contains($entryPath)) {
            throw "Bundle contains a non-allowlisted directory: $entryPath"
        }
        continue
    }
    if ($entryPath -ceq 'technical-evidence.json') {
        continue
    }
    if (-not $actualArtifactPaths.Add($entryPath) -or -not $artifactPathsExact.Contains($entryPath)) {
        throw "Bundle contains an unlisted artifact file: $entryPath"
    }
}
if ($actualArtifactPaths.Count -ne $artifactPathsExact.Count) {
    throw 'Bundle file inventory does not exactly match the manifest artifact inventory.'
}

foreach ($summaryPath in $summaryArtifactPaths) {
    Assert-SyntheticSummaryBound `
        -Path (Join-Path $bundleFull $summaryPath) `
        -ExpectedBuildId $ExpectedBuildId
}
Assert-PlaywrightArtifactSuccessful -Path (
    Join-Path $bundleFull 'artifacts/frontend/audit-playwright-results.json'
)
if ($includeGateLogs) {
    Assert-GateLogSuccessful `
        -Path (Join-Path $bundleFull 'artifacts/logs/technical-release.log') `
        -TaskName 'auditTechnicalReleaseGate'
    Assert-GateLogSuccessful `
        -Path (Join-Path $bundleFull 'artifacts/logs/export-gate.log') `
        -TaskName 'auditExportGate'
}

$catalogPath = 'artifacts/contracts/AuditEventCatalog.java'
if ([string]$artifactByPath[$catalogPath].sha256 -cne [string]$manifest.binding.catalogSourceSha256) {
    throw 'Catalog binding does not match the captured catalog artifact.'
}

$npmAuditPath = Join-Path $bundleFull 'artifacts/reports/npm-audit.json'
$npmAudit = Get-Content -LiteralPath $npmAuditPath -Raw -Encoding UTF8 | ConvertFrom-Json
if ([int]$npmAudit.metadata.vulnerabilities.total -ne 0 -or
    [int]$npmAudit.metadata.vulnerabilities.critical -ne 0 -or
    [int]$npmAudit.metadata.vulnerabilities.high -ne 0 -or
    [int]$npmAudit.metadata.vulnerabilities.moderate -ne 0 -or
    [int]$npmAudit.metadata.vulnerabilities.low -ne 0) {
    throw 'Frontend npm audit artifact does not prove zero vulnerabilities.'
}

Write-Information "Audit technical evidence is valid: $bundleFull" -InformationAction Continue
Write-Information "Verified $($artifacts.Count) artifacts for $ExpectedCommitId / $ExpectedBuildId" -InformationAction Continue
