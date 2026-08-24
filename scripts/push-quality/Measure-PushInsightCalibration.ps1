[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [Guid]$ProjectId,

    [Parameter(Mandatory)]
    [Guid]$DatasetId,

    [Parameter(Mandatory)]
    [Guid[]]$RunId,

    [string]$CorpusPath = 'src/main/resources/push-quality/calibration/insight-aware-p0-v1.json',
    [string]$ApiNetworkEvidencePath,
    [string]$OutputPath = 'build/reports/push-quality-calibration/insight-aware-p0-report.json',
    [string]$PostgresContainer = 'rag-postgres',
    [string]$DatabaseUser = 'user',
    [string]$DatabaseName = 'ragdb'
)

$ErrorActionPreference = 'Stop'
$utf8 = New-Object System.Text.UTF8Encoding($false)
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path

function Resolve-RepositoryPath([string]$Path, [switch]$MustExist) {
    $candidate = if ([IO.Path]::IsPathRooted($Path)) {
        [IO.Path]::GetFullPath($Path)
    } else {
        [IO.Path]::GetFullPath((Join-Path $repoRoot $Path))
    }
    if (-not $candidate.StartsWith($repoRoot + [IO.Path]::DirectorySeparatorChar,
        [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Calibration paths must stay inside the repository.'
    }
    if ($MustExist -and -not (Test-Path -LiteralPath $candidate -PathType Leaf)) {
        throw "Required calibration file is missing: $candidate"
    }
    return $candidate
}

function Invoke-PostgresJson([string]$Sql) {
    $lines = & docker exec $PostgresContainer psql `
        -X -U $DatabaseUser -d $DatabaseName -At `
        -v ON_ERROR_STOP=1 -c $Sql
    if ($LASTEXITCODE -ne 0) {
        throw 'PostgreSQL calibration evidence query failed.'
    }
    return @($lines | Where-Object { -not [string]::IsNullOrWhiteSpace($_) } |
        ForEach-Object { $_ | ConvertFrom-Json })
}

function Get-PropertyValue($Object, [string]$Name) {
    if ($null -eq $Object) { return $null }
    $property = $Object.PSObject.Properties[$Name]
    if ($null -eq $property) { return $null }
    return $property.Value
}

function Get-Class([double]$Score) {
    if ($Score -le 0.25) { return 'VIOLATION' }
    if ($Score -ge 0.75) { return 'PASS' }
    return 'BOUNDARY'
}

function Get-Ratio([int]$Numerator, [int]$Denominator) {
    if ($Denominator -eq 0) { return 0.0 }
    return [double]$Numerator / [double]$Denominator
}

function Get-ScoreDistance([double]$Score, $Band) {
    if ($Score -lt [double]$Band.minimumScore) {
        return [double]$Band.minimumScore - $Score
    }
    if ($Score -gt [double]$Band.maximumScore) {
        return $Score - [double]$Band.maximumScore
    }
    return 0.0
}

$runIds = @($RunId | ForEach-Object { $_.ToString().ToLowerInvariant() } |
    Sort-Object -Unique)
if ($runIds.Count -lt 3) {
    throw 'At least three distinct test-run IDs are required.'
}
if ($runIds.Count -ne $RunId.Count) {
    throw 'Test-run IDs must be distinct.'
}
$quotedRunIds = ($runIds | ForEach-Object { "'$_'::uuid" }) -join ','
$project = $ProjectId.ToString().ToLowerInvariant()
$dataset = $DatasetId.ToString().ToLowerInvariant()
$corpusFile = Resolve-RepositoryPath $CorpusPath -MustExist
$outputFile = Resolve-RepositoryPath $OutputPath
$corpus = Get-Content -LiteralPath $corpusFile -Raw | ConvertFrom-Json

if ($corpus.schemaVersion -ne 'push-insight-calibration-corpus-v1' -or
    $corpus.labelStatus -ne 'ADJUDICATED') {
    throw 'The selected corpus is not the adjudicated insight calibration contract.'
}

$runMetadata = Invoke-PostgresJson @"
SELECT jsonb_build_object(
    'id', run.id,
    'projectId', run.project_id,
    'datasetId', run.dataset_id,
    'datasetRevisionId', run.dataset_revision_id,
    'profilePublicationId', run.profile_publication_id,
    'executionPlanDigest', run.execution_plan_digest,
    'operationalRunId', run.operational_run_id,
    'status', run.status,
    'itemCount', run.item_count,
    'failedItemCount', run.failed_item_count
)::text
FROM push_quality_dataset_test_runs run
WHERE run.id IN ($quotedRunIds)
ORDER BY run.id;
"@
if ($runMetadata.Count -ne $runIds.Count) {
    throw 'One or more requested calibration runs do not exist.'
}
foreach ($run in $runMetadata) {
    if ([string]$run.projectId -ne $project -or
        [string]$run.datasetId -ne $dataset) {
        throw 'Every calibration run must belong to the requested project and dataset.'
    }
    if (@('COMPLETED', 'PARTIAL') -notcontains [string]$run.status) {
        throw 'Every calibration run must be terminal before measurement.'
    }
}
if (@($runMetadata.datasetRevisionId | Sort-Object -Unique).Count -ne 1 -or
    @($runMetadata.profilePublicationId | Sort-Object -Unique).Count -ne 1 -or
    @($runMetadata.executionPlanDigest | Sort-Object -Unique).Count -ne 1) {
    throw 'Calibration reruns must pin one dataset revision, publication and execution plan.'
}

$runItems = Invoke-PostgresJson @"
SELECT jsonb_build_object(
    'runId', item.run_id,
    'caseId', item.item_snapshot ->> 'name',
    'status', item.status,
    'predictions', COALESCE(item.prediction, '{}'::jsonb),
    'oracle', item.item_snapshot -> 'oracle'
)::text
FROM push_quality_dataset_test_run_items item
JOIN push_quality_dataset_test_runs run ON run.id = item.run_id
WHERE run.project_id = '$project'::uuid
  AND run.dataset_id = '$dataset'::uuid
  AND item.run_id IN ($quotedRunIds)
ORDER BY item.run_id, item.ordinal;
"@

$casesById = @{}
foreach ($case in @($corpus.cases)) {
    $caseId = [string]$case.caseId
    if ($casesById.ContainsKey($caseId)) {
        throw "Duplicate corpus case: $caseId"
    }
    $casesById[$caseId] = $case
}
if ($casesById.Count -lt 30) {
    throw 'The MVP calibration corpus must contain at least 30 cases.'
}

$itemsByKey = @{}
foreach ($item in $runItems) {
    $key = "$($item.runId)|$($item.caseId)"
    if ($itemsByKey.ContainsKey($key)) {
        throw "Duplicate run item: $key"
    }
    if (-not $casesById.ContainsKey([string]$item.caseId)) {
        throw "Run contains a case outside the frozen corpus: $($item.caseId)"
    }
    $itemsByKey[$key] = $item
}
if ($itemsByKey.Count -ne ($runIds.Count * $casesById.Count)) {
    throw 'Each rerun must contain every frozen corpus case exactly once.'
}

$bands = @{}
foreach ($name in @('PASS', 'VIOLATION', 'BOUNDARY')) {
    $band = Get-PropertyValue $corpus.scoreBands $name
    if ($null -eq $band) { throw "Missing score band: $name" }
    $bands[$name] = $band
}

$evaluatorReports = @()
foreach ($code in @($corpus.evaluators)) {
    $classCounts = [ordered]@{ PASS = 0; VIOLATION = 0; BOUNDARY = 0 }
    $stableCases = 0
    $scored = 0
    $providerFailures = 0
    $truePositive = 0
    $falsePositive = 0
    $falseNegative = 0
    $falseViolationOnPass = 0
    $scoreError = 0.0
    $mismatches = @()

    foreach ($caseId in @($casesById.Keys | Sort-Object)) {
        $case = $casesById[$caseId]
        $expectedClass = [string](Get-PropertyValue $case.expectations $code)
        if (@('PASS', 'VIOLATION', 'BOUNDARY') -notcontains $expectedClass) {
            throw "Case $caseId has no valid expectation for $code"
        }
        $classCounts[$expectedClass]++
        $rerunClasses = @()
        $complete = $true

        foreach ($currentRunId in $runIds) {
            $item = $itemsByKey["$currentRunId|$caseId"]
            $oracleExpectation = Get-PropertyValue $item.oracle.evaluatorExpectations $code
            if ($null -eq $oracleExpectation -or
                [string]$oracleExpectation.decision -ne
                    [string]$bands[$expectedClass].decision -or
                [double]$oracleExpectation.minimumScore -ne
                    [double]$bands[$expectedClass].minimumScore -or
                [double]$oracleExpectation.maximumScore -ne
                    [double]$bands[$expectedClass].maximumScore) {
                throw "Run oracle does not match the frozen corpus for $caseId / $code"
            }
            $prediction = Get-PropertyValue $item.predictions $code
            if ([string]$item.status -ne 'COMPLETED' -or
                $null -eq $prediction -or $null -eq $prediction.score) {
                $providerFailures++
                $complete = $false
                $mismatches += [ordered]@{
                    runId = $currentRunId
                    caseId = $caseId
                    expectedClass = $expectedClass
                    actualClass = $null
                    failureCode = 'PROVIDER_FAILURE'
                }
                continue
            }
            $score = [double]$prediction.score
            if ($score -lt 0.0 -or $score -gt 1.0) {
                throw "Score is outside 0..1 for $caseId / $code"
            }
            $actualClass = Get-Class $score
            $rerunClasses += $actualClass
            $scored++
            $scoreError += Get-ScoreDistance $score $bands[$expectedClass]
            $expectedViolation = $expectedClass -eq 'VIOLATION'
            $actualViolation = $actualClass -eq 'VIOLATION'
            if ($expectedViolation -and $actualViolation) { $truePositive++ }
            if (-not $expectedViolation -and $actualViolation) { $falsePositive++ }
            if ($expectedViolation -and -not $actualViolation) { $falseNegative++ }
            if ($expectedClass -eq 'PASS' -and $actualViolation) {
                $falseViolationOnPass++
            }
            if ($actualClass -ne $expectedClass) {
                $mismatches += [ordered]@{
                    runId = $currentRunId
                    caseId = $caseId
                    expectedClass = $expectedClass
                    actualClass = $actualClass
                    score = $score
                    failureCode = 'ORACLE_CLASS_MISMATCH'
                }
            }
        }
        if ($complete -and @($rerunClasses | Sort-Object -Unique).Count -eq 1) {
            $stableCases++
        }
    }

    $precision = Get-Ratio $truePositive ($truePositive + $falsePositive)
    $recall = Get-Ratio $truePositive ($truePositive + $falseNegative)
    $f1 = if (($precision + $recall) -eq 0.0) {
        0.0
    } else {
        2.0 * $precision * $recall / ($precision + $recall)
    }
    $agreement = Get-Ratio $stableCases $casesById.Count
    $expectedObservations = $runIds.Count * $casesById.Count
    $failureRate = Get-Ratio $providerFailures $expectedObservations
    $mae = if ($scored -eq 0) { 1.0 } else { $scoreError / $scored }
    $balanced = $classCounts.PASS -ge 10 -and
        $classCounts.VIOLATION -ge 10 -and $classCounts.BOUNDARY -ge 10
    $gatePassed = $balanced -and $agreement -ge 0.95 -and $f1 -ge 0.90 -and
        $mae -le 0.10 -and $failureRate -lt 0.01 -and
        $falseViolationOnPass -eq 0

    $evaluatorReports += [ordered]@{
        evaluatorCode = [string]$code
        caseCount = $casesById.Count
        expectedClassCounts = $classCounts
        expectedObservationCount = $expectedObservations
        scoredObservationCount = $scored
        stableCaseCount = $stableCases
        exactRerunAgreement = $agreement
        violationTruePositive = $truePositive
        violationFalsePositive = $falsePositive
        violationFalseNegative = $falseNegative
        violationPrecision = $precision
        violationRecall = $recall
        violationF1 = $f1
        scoreMeanAbsoluteError = $mae
        providerFailureCount = $providerFailures
        providerFailureRate = $failureRate
        falseViolationOnPassCount = $falseViolationOnPass
        mismatches = $mismatches
        gatePassed = $gatePassed
    }
}

$providerPrivacyEvidence = Invoke-PostgresJson @"
WITH selected_runs AS (
    SELECT operational_run_id
    FROM push_quality_dataset_test_runs
    WHERE id IN ($quotedRunIds)
), identities AS (
    SELECT DISTINCT item.item_snapshot #>> '{input,subjectGroupKey}' AS value
    FROM push_quality_dataset_test_run_items item
    WHERE item.run_id IN ($quotedRunIds)
    UNION
    SELECT DISTINCT row.user_id_hmac
    FROM push_evaluation_rows row
    JOIN selected_runs selected ON selected.operational_run_id = row.run_id
), exchanges AS (
    SELECT exchange.attempt_id,
           COALESCE(exchange.request_text, '') || E'\n' ||
           COALESCE(exchange.response_text, '') AS payload
    FROM push_semantic_llm_exchanges exchange
    JOIN selected_runs selected ON selected.operational_run_id = exchange.run_id
)
SELECT jsonb_build_object(
    'exchangeCount', (SELECT count(*) FROM exchanges),
    'identityCount', (SELECT count(*) FROM identities WHERE value IS NOT NULL),
    'leakageCount', (
        SELECT count(*)
        FROM exchanges exchange
        JOIN identities identity
          ON identity.value IS NOT NULL
         AND identity.value <> ''
         AND position(identity.value IN exchange.payload) > 0
    )
)::text;
"@
$providerPrivacy = $providerPrivacyEvidence[0]

$apiEvidence = $null
$apiEvidenceAccepted = $false
if (-not [string]::IsNullOrWhiteSpace($ApiNetworkEvidencePath)) {
    $apiEvidenceFile = Resolve-RepositoryPath $ApiNetworkEvidencePath -MustExist
    $apiEvidence = Get-Content -LiteralPath $apiEvidenceFile -Raw | ConvertFrom-Json
    $apiRunIds = @($apiEvidence.runIds | ForEach-Object { [string]$_ } |
        Sort-Object -Unique)
    $apiEvidenceAccepted = $apiEvidence.contractVersion -eq
            'push-insight-api-privacy-evidence-v1' -and
        [string]$apiEvidence.projectId -eq $project -and
        [string]$apiEvidence.datasetId -eq $dataset -and
        ($apiRunIds -join ',') -eq ($runIds -join ',') -and
        [int]$apiEvidence.rawIdentityLeakageCount -eq 0 -and
        [int]$apiEvidence.hmacLeakageCount -eq 0
}

$metricsGatePassed = @($evaluatorReports | Where-Object {
    -not $_.gatePassed
}).Count -eq 0
$providerPrivacyPassed = [int]$providerPrivacy.leakageCount -eq 0
$report = [ordered]@{
    contractVersion = 'push-insight-calibration-report-v1'
    generatedAt = [DateTimeOffset]::UtcNow.ToString('O')
    projectId = $project
    datasetId = $dataset
    corpusVersion = [string]$corpus.corpusVersion
    corpusPath = $CorpusPath
    datasetRevisionId = [string]$runMetadata[0].datasetRevisionId
    profilePublicationId = [string]$runMetadata[0].profilePublicationId
    executionPlanDigest = [string]$runMetadata[0].executionPlanDigest
    runIds = $runIds
    evaluators = $evaluatorReports
    providerPrivacy = [ordered]@{
        exchangeCount = [int]$providerPrivacy.exchangeCount
        identityCount = [int]$providerPrivacy.identityCount
        identityLeakageCount = [int]$providerPrivacy.leakageCount
        gatePassed = $providerPrivacyPassed
    }
    apiNetworkPrivacy = [ordered]@{
        evidenceProvided = $null -ne $apiEvidence
        evidenceAccepted = $apiEvidenceAccepted
        rawIdentityLeakageCount = if ($null -eq $apiEvidence) {
            $null
        } else {
            [int]$apiEvidence.rawIdentityLeakageCount
        }
        hmacLeakageCount = if ($null -eq $apiEvidence) {
            $null
        } else {
            [int]$apiEvidence.hmacLeakageCount
        }
    }
    metricGatePassed = $metricsGatePassed
    calibrationGatePassed = $metricsGatePassed -and $providerPrivacyPassed
    releaseEvidenceComplete = $metricsGatePassed -and
        $providerPrivacyPassed -and $apiEvidenceAccepted
}

$outputParent = Split-Path -Parent $outputFile
New-Item -ItemType Directory -Force -Path $outputParent | Out-Null
[IO.File]::WriteAllText(
    $outputFile,
    ($report | ConvertTo-Json -Depth 30),
    $utf8
)
Write-Output "Calibration report: $outputFile"
Write-Output "Metric gate: $($report.metricGatePassed)"
Write-Output "Provider privacy gate: $($report.providerPrivacy.gatePassed)"
Write-Output "Release evidence complete: $($report.releaseEvidenceComplete)"

if (-not $report.calibrationGatePassed) { exit 2 }
if (-not $report.releaseEvidenceComplete) { exit 3 }
