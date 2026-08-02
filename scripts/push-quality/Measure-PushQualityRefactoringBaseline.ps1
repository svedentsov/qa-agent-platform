[CmdletBinding()]
param(
    [string]$RepositoryRoot,

    [datetimeoffset]$CapturedAt = [datetimeoffset]::Now
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($RepositoryRoot)) {
    $RepositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
} else {
    $RepositoryRoot = (Resolve-Path $RepositoryRoot).Path
}

function Invoke-GitLines {
    param([string[]]$Arguments)

    $output = @(& git -C $RepositoryRoot @Arguments)
    if ($LASTEXITCODE -ne 0) {
        throw "git $($Arguments -join ' ') failed with exit code $LASTEXITCODE"
    }
    return @($output | ForEach-Object { $_.ToString().Replace('\', '/') })
}

function Get-TrackedFiles {
    param(
        [string]$Prefix,
        [string[]]$Extensions
    )

    $files = @(Invoke-GitLines -Arguments @("ls-tree", "-r", "--name-only", "HEAD", "--", $Prefix))
    if ($Extensions.Count -eq 0) {
        return $files
    }

    return @($files | Where-Object {
        $extension = [System.IO.Path]::GetExtension($_).ToLowerInvariant()
        $Extensions -contains $extension
    })
}

$script:HeadFileCache = @{}

function Read-HeadFile {
    param([string]$RelativePath)

    if (-not $script:HeadFileCache.ContainsKey($RelativePath)) {
        $lines = @(& git -C $RepositoryRoot show "HEAD:$RelativePath")
        if ($LASTEXITCODE -ne 0) {
            throw "Cannot read HEAD:$RelativePath (git exit code $LASTEXITCODE)"
        }
        $script:HeadFileCache[$RelativePath] = [pscustomobject]@{
            Lines = $lines
            Text = $lines -join "`n"
        }
    }
    return $script:HeadFileCache[$RelativePath]
}

function Read-TrackedText {
    param([string]$RelativePath)

    return (Read-HeadFile -RelativePath $RelativePath).Text
}

function Get-LineCount {
    param([string]$RelativePath)

    return (Read-HeadFile -RelativePath $RelativePath).Lines.Count
}

function Get-FileMetrics {
    param([string[]]$Files)

    return @($Files | ForEach-Object {
        [pscustomobject][ordered]@{
            path = $_
            lines = Get-LineCount -RelativePath $_
        }
    })
}

function Get-PatternStats {
    param(
        [string[]]$Files,
        [string]$Pattern
    )

    $matches = 0
    $matchingFiles = [System.Collections.Generic.List[string]]::new()
    foreach ($file in $Files) {
        $fileMatches = [regex]::Matches(
            (Read-TrackedText -RelativePath $file),
            $Pattern,
            [System.Text.RegularExpressions.RegexOptions]::Multiline
        ).Count
        if ($fileMatches -gt 0) {
            $matches += $fileMatches
            $matchingFiles.Add($file)
        }
    }

    return [ordered]@{
        occurrences = $matches
        fileCount = $matchingFiles.Count
        files = @($matchingFiles | Sort-Object)
    }
}

function Get-LayerMetrics {
    param(
        [object[]]$Metrics,
        [string]$Prefix
    )

    $layers = [ordered]@{}
    foreach ($metric in $Metrics) {
        $relative = $metric.path.Substring($Prefix.Length).TrimStart('/')
        $separator = $relative.IndexOf('/')
        if ($separator -lt 0) {
            $layer = "root"
        } else {
            $layer = $relative.Substring(0, $separator)
        }
        if (-not $layers.Contains($layer)) {
            $layers[$layer] = [ordered]@{ files = 0; lines = 0 }
        }
        $layers[$layer].files++
        $layers[$layer].lines += $metric.lines
    }
    return $layers
}

function Get-Sha256 {
    param([string]$RelativePath)

    return (Get-FileHash -LiteralPath (Join-Path $RepositoryRoot $RelativePath) -Algorithm SHA256).Hash.ToLowerInvariant()
}

$productionPrefix = "src/main/java/com/svedentsov/qa/pushquality/"
$testPrefix = "src/test/java/com/svedentsov/qa/pushquality/"
$frontendPrefix = "src/main/resources/frontend/src/features/push-quality/"

$productionFiles = @(Get-TrackedFiles -Prefix $productionPrefix -Extensions @(".java"))
$testFiles = @(Get-TrackedFiles -Prefix $testPrefix -Extensions @(".java"))
$frontendFiles = @(Get-TrackedFiles -Prefix $frontendPrefix -Extensions @(".ts", ".tsx", ".css"))
$applicationFiles = @($productionFiles | Where-Object { $_ -like "${productionPrefix}application/*" })
$infrastructureFiles = @($productionFiles | Where-Object { $_ -like "${productionPrefix}infrastructure/*" })

$productionMetrics = @(Get-FileMetrics -Files $productionFiles)
$testMetrics = @(Get-FileMetrics -Files $testFiles)
$frontendMetrics = @(Get-FileMetrics -Files $frontendFiles)

$testcontainersFiles = @($testFiles | Where-Object {
    (Read-TrackedText -RelativePath $_) -match "@Testcontainers|PostgreSQLContainer|JdbcDatabaseContainer"
} | Sort-Object)

$buildText = Read-TrackedText -RelativePath "build.gradle"
$migrationGateMatch = [regex]::Match(
    $buildText,
    "(?ms)tasks\.register\('pushQualityMigrationGate'.*?^\}"
)
if (-not $migrationGateMatch.Success) {
    throw "Cannot locate pushQualityMigrationGate in build.gradle"
}
$explicitMigrationGateClasses = @(
    [regex]::Matches($migrationGateMatch.Value, "includeTestsMatching\s+'([^']+)'") |
        ForEach-Object { $_.Groups[1].Value } |
        Sort-Object -Unique
)
$testcontainersClasses = @($testcontainersFiles | ForEach-Object {
    $relativeClass = $_.Substring("src/test/java/".Length).Replace("/", ".")
    $relativeClass.Substring(0, $relativeClass.Length - ".java".Length)
} | Sort-Object)
$unselectedTestcontainersClasses = @($testcontainersClasses | Where-Object {
    $explicitMigrationGateClasses -notcontains $_
})

$migrationFiles = @(Get-TrackedFiles -Prefix "src/main/resources/db/migration/" -Extensions @(".sql"))
$refactoringMigrationFiles = @($migrationFiles | Where-Object {
    $name = [System.IO.Path]::GetFileName($_)
    $match = [regex]::Match($name, "^V([0-9]+)__")
    $match.Success -and [int]$match.Groups[1].Value -ge 466
} | Sort-Object)

$semanticManifests = @(Get-TrackedFiles -Prefix "src/main/resources/pushquality/calibration/" -Extensions @(".json"))
$semanticManifestDigests = @($semanticManifests | Sort-Object | ForEach-Object {
    [pscustomobject][ordered]@{ path = $_; sha256 = Get-Sha256 -RelativePath $_ }
})

$trackedFiles = @(Invoke-GitLines -Arguments @("ls-tree", "-r", "--name-only", "HEAD"))
$forbiddenTracked = @($trackedFiles | Where-Object {
    $_ -match "(^|/)\.codex-tmp/" -or
    $_ -match "\.class$" -or
    $_ -match "(^|/)native-confirm-context\.txt$"
} | Sort-Object)

$treeLines = @(Invoke-GitLines -Arguments @("ls-tree", "-rl", "HEAD"))
$blobMetrics = @($treeLines | ForEach-Object {
    $match = [regex]::Match($_, "^[0-9]+\s+blob\s+[0-9a-f]+\s+([0-9]+)\t(.+)$")
    if ($match.Success) {
        [pscustomobject][ordered]@{
            path = $match.Groups[2].Value
            bytes = [int64]$match.Groups[1].Value
        }
    }
} | Where-Object { $null -ne $_ } | Sort-Object bytes -Descending | Select-Object -First 10)

$dashboardRepository = "src/main/java/com/svedentsov/qa/pushquality/infrastructure/PostgresPushOperationalDashboardRepository.java"
$sourceRowsTable = "src/main/resources/frontend/src/features/push-quality/PushSourceRowsTable.tsx"
$dashboardText = Read-TrackedText -RelativePath $dashboardRepository
$dashboardMerge = [regex]::Match(
    $dashboardText,
    "(?ms)return\s+Flux\.merge\((.*?)\)\s*\.collectList\(\)"
)
if (-not $dashboardMerge.Success) {
    throw "Cannot locate the operational dashboard Flux.merge fan-out"
}
$dashboardParallelBranches = [regex]::Matches(
    $dashboardMerge.Groups[1].Value,
    "(?m)^\s{24}[a-z][A-Za-z0-9]*\("
).Count

$result = [ordered]@{
    schema = "pcqg-refactoring-baseline-v1"
    capturedAt = $CapturedAt.ToString("o")
    git = [ordered]@{
        branch = (Invoke-GitLines -Arguments @("branch", "--show-current") | Select-Object -First 1)
        head = (Invoke-GitLines -Arguments @("rev-parse", "HEAD") | Select-Object -First 1)
        status = @(Invoke-GitLines -Arguments @("status", "--short", "--untracked-files=all"))
    }
    production = [ordered]@{
        files = $productionMetrics.Count
        lines = ($productionMetrics | Measure-Object -Property lines -Sum).Sum
        layers = Get-LayerMetrics -Metrics $productionMetrics -Prefix $productionPrefix
        largest = @($productionMetrics | Sort-Object lines -Descending | Select-Object -First 12)
    }
    tests = [ordered]@{
        files = $testMetrics.Count
        lines = ($testMetrics | Measure-Object -Property lines -Sum).Sum
        largest = @($testMetrics | Sort-Object lines -Descending | Select-Object -First 8)
        testcontainersCandidateCount = $testcontainersFiles.Count
        testcontainersCandidates = $testcontainersFiles
        migrationGateExplicitClassCount = $explicitMigrationGateClasses.Count
        migrationGateExplicitClasses = $explicitMigrationGateClasses
        unselectedTestcontainersCandidateCount = $unselectedTestcontainersClasses.Count
        unselectedTestcontainersCandidates = $unselectedTestcontainersClasses
    }
    frontend = [ordered]@{
        files = $frontendMetrics.Count
        lines = ($frontendMetrics | Measure-Object -Property lines -Sum).Sum
        largest = @($frontendMetrics | Sort-Object lines -Descending | Select-Object -First 10)
        literalPushQualityQueryKeys = Get-PatternStats -Files $frontendFiles -Pattern '[''"]push-quality-[^''"]+'
        placeholderData = Get-PatternStats -Files $frontendFiles -Pattern "\bplaceholderData\b"
        useQueries = Get-PatternStats -Files $frontendFiles -Pattern "\buseQueries\s*\("
        sessionStorage = Get-PatternStats -Files $frontendFiles -Pattern "\bsessionStorage\."
    }
    architecture = [ordered]@{
        applicationToInfrastructure = Get-PatternStats -Files $applicationFiles -Pattern "^import\s+com\.svedentsov\.qa\.pushquality\.infrastructure\."
        applicationToAgent = Get-PatternStats -Files $applicationFiles -Pattern "^import\s+com\.svedentsov\.qa\.agent(?:\.|;)"
        applicationToHttp = Get-PatternStats -Files $applicationFiles -Pattern "^import\s+org\.springframework\.(http|web\.server)\."
        responseStatusException = Get-PatternStats -Files $applicationFiles -Pattern "\bResponseStatusException\b"
        blockingCalls = Get-PatternStats -Files $applicationFiles -Pattern "\.block\s*\("
        infrastructureSqlCallSites = Get-PatternStats -Files $infrastructureFiles -Pattern "\.sql\s*\("
    }
    performanceShape = [ordered]@{
        dashboardDatabaseSqlEntryPoints = (Get-PatternStats -Files @($dashboardRepository) -Pattern "\.sql\s*\(").occurrences
        dashboardParallelBranches = $dashboardParallelBranches
        dashboardPotentialRoundtripsIncludingDatabaseTime = $dashboardParallelBranches + 1
        sourceRowUseQueriesCallSites = (Get-PatternStats -Files @($sourceRowsTable) -Pattern "\buseQueries\s*\(").occurrences
        sourceRowMaximumPageSize = 200
        sourceRowWorstCaseInitialRequests = 201
        sourceRowDetailPollingIntervalMillis = 2000
        configuredMaximumRows = 100000
        dashboardTargetRoundtrips = 2
    }
    migrations = [ordered]@{
        totalTracked = $migrationFiles.Count
        v466ToHeadCount = $refactoringMigrationFiles.Count
        v466ToHead = $refactoringMigrationFiles
    }
    semanticGolden = [ordered]@{
        manifests = $semanticManifestDigests
    }
    repositoryHygiene = [ordered]@{
        forbiddenTrackedCount = $forbiddenTracked.Count
        forbiddenTracked = $forbiddenTracked
        largestTrackedBlobs = $blobMetrics
    }
}

$result | ConvertTo-Json -Depth 12
