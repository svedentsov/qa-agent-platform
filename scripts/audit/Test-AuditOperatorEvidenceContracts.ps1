[CmdletBinding()]
param()

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Write-Utf8Json {
    param([string]$Path, [object]$Value)
    [System.IO.File]::WriteAllText(
        $Path,
        ($Value | ConvertTo-Json -Depth 16),
        [System.Text.UTF8Encoding]::new($false)
    )
}

function Assert-Rejected {
    param([scriptblock]$Action, [string]$ExpectedMessage)
    try {
        & $Action
        throw 'Expected evidence rejection did not occur.'
    } catch {
        if ($_.Exception.Message -eq 'Expected evidence rejection did not occur.') { throw }
        if ($_.Exception.Message -notlike "*$ExpectedMessage*") {
            throw "Evidence failed for an unexpected reason: $($_.Exception.Message)"
        }
    }
}

$concurrencyValidator = Join-Path $PSScriptRoot 'Test-AuditRuntimeConcurrencyEvidence.ps1'
$baselineValidator = Join-Path $PSScriptRoot 'Test-AuditVolumeBaselineEvidence.ps1'
$investigationValidator = Join-Path $PSScriptRoot 'Test-AuditInvestigationProbeEvidence.ps1'
$targetUiJourneyValidator = Join-Path $PSScriptRoot 'Test-AuditTargetUiJourneyEvidence.ps1'
$accessibilityReviewValidator = Join-Path $PSScriptRoot 'Test-AuditAccessibilityReviewEvidence.ps1'
$shadowRuntimeValidator = Join-Path $PSScriptRoot 'Test-AuditShadowRuntimeEvidence.ps1'
$shadowPlanValidator = Join-Path $PSScriptRoot 'Test-AuditShadowQueryPlanEvidence.ps1'
$shadowValidator = Join-Path $PSScriptRoot 'Test-AuditShadowReadinessEvidence.ps1'
$darkLaunchStateValidator = Join-Path $PSScriptRoot 'Test-AuditDarkLaunchRuntimeState.ps1'
$darkLaunchValidator = Join-Path $PSScriptRoot 'Test-AuditDarkLaunchEvidence.ps1'
$backfillReportValidator = Join-Path $PSScriptRoot 'Test-AuditIamBackfillRunReport.ps1'
$backfillValidator = Join-Path $PSScriptRoot 'Test-AuditBackfillReconciliationEvidence.ps1'
$temporaryDirectory = Join-Path ([System.IO.Path]::GetTempPath()) (
    "audit-operator-evidence-contract-$([guid]::NewGuid().ToString('N'))"
)
$null = New-Item -ItemType Directory -Path $temporaryDirectory
$concurrencyPath = Join-Path $temporaryDirectory 'runtime-concurrency.json'
$baselinePath = Join-Path $temporaryDirectory 'volume-baseline.json'
$rawQueryPath = Join-Path $temporaryDirectory 'raw-query.json'
$collectorOutputPath = Join-Path $temporaryDirectory 'collector-output.json'
$investigationRawPath = Join-Path $temporaryDirectory 'raw-investigation.json'
$investigationOutputPath = Join-Path $temporaryDirectory 'investigation-probe.json'
$invalidInvestigationOutputPath = Join-Path $temporaryDirectory 'invalid-investigation-probe.json'
$targetUiJourneyPath = Join-Path $temporaryDirectory 'target-ui-journeys.json'
$invalidTargetUiJourneyPath = Join-Path $temporaryDirectory 'invalid-target-ui-journeys.json'
$accessibilityReviewPath = Join-Path $temporaryDirectory 'accessibility-review.json'
$invalidAccessibilityReviewPath = Join-Path $temporaryDirectory 'invalid-accessibility-review.json'
$shadowRuntimePath = Join-Path $temporaryDirectory 'shadow-runtime.json'
$shadowPlansPath = Join-Path $temporaryDirectory 'shadow-plans.json'
$shadowRawPath = Join-Path $temporaryDirectory 'raw-shadow.json'
$shadowOutputPath = Join-Path $temporaryDirectory 'shadow-readiness.json'
$invalidShadowOutputPath = Join-Path $temporaryDirectory 'invalid-shadow-readiness.json'
$darkLaunchRuntimeStatePath = Join-Path $temporaryDirectory 'dark-launch-runtime-state.json'
$darkLaunchOutputPath = Join-Path $temporaryDirectory 'dark-launch-readiness.json'
$invalidDarkLaunchOutputPath = Join-Path $temporaryDirectory 'invalid-dark-launch-readiness.json'
$backfillExecutionPath = Join-Path $temporaryDirectory 'backfill-execution.json'
$backfillExecutionCheckpointPath = Join-Path $temporaryDirectory 'backfill-execution-checkpoint.json'
$backfillReconciliationPath = Join-Path $temporaryDirectory 'backfill-reconciliation-run.json'
$backfillCheckpointPath = Join-Path $temporaryDirectory 'backfill-checkpoint.json'
$backfillRawPath = Join-Path $temporaryDirectory 'raw-backfill-reconciliation.json'
$backfillOutputPath = Join-Path $temporaryDirectory 'backfill-reconciliation-evidence.json'
$invalidBackfillOutputPath = Join-Path $temporaryDirectory 'invalid-backfill-reconciliation-evidence.json'
$rollbackBeforeRawPath = Join-Path $temporaryDirectory 'rollback-before-raw.json'
$rollbackAfterRawPath = Join-Path $temporaryDirectory 'rollback-after-raw.json'
$rollbackInvalidAfterRawPath = Join-Path $temporaryDirectory 'rollback-invalid-after-raw.json'
$rollbackBeforeSnapshotPath = Join-Path $temporaryDirectory 'rollback-before-snapshot.json'
$rollbackAfterSnapshotPath = Join-Path $temporaryDirectory 'rollback-after-snapshot.json'
$rollbackInvalidAfterSnapshotPath = Join-Path $temporaryDirectory 'rollback-invalid-after-snapshot.json'
$rollbackRuntimeStatePath = Join-Path $temporaryDirectory 'rollback-runtime-state.json'
$rollbackOutputPath = Join-Path $temporaryDirectory 'rollback-replay-evidence.json'
$rollbackInvalidOutputPath = Join-Path $temporaryDirectory 'rollback-invalid-evidence.json'
$volumeCollector = Join-Path $PSScriptRoot 'Collect-AuditVolumeBaseline.ps1'
$investigationCollector = Join-Path $PSScriptRoot 'Collect-AuditInvestigationEvidence.ps1'
$shadowCollector = Join-Path $PSScriptRoot 'Collect-AuditShadowReadinessEvidence.ps1'
$darkLaunchCollector = Join-Path $PSScriptRoot 'Collect-AuditDarkLaunchEvidence.ps1'
$backfillCollector = Join-Path $PSScriptRoot 'Collect-AuditBackfillReconciliationEvidence.ps1'
$rollbackSnapshotCollector = Join-Path $PSScriptRoot 'Collect-AuditRollbackReplaySnapshot.ps1'
$rollbackSnapshotValidator = Join-Path $PSScriptRoot 'Test-AuditRollbackReplaySnapshot.ps1'
$rollbackStateValidator = Join-Path $PSScriptRoot 'Test-AuditRollbackRuntimeState.ps1'
$rollbackCollector = Join-Path $PSScriptRoot 'Collect-AuditRollbackReplayEvidence.ps1'
$rollbackValidator = Join-Path $PSScriptRoot 'Test-AuditRollbackReplayEvidence.ps1'
$previousPath = $env:PATH
$previousPassword = $env:PGPASSWORD
$previousFakeOutput = $env:FAKE_AUDIT_PSQL_OUTPUT

try {
    $from = [datetimeoffset]::UtcNow.AddHours(-2)
    $to = [datetimeoffset]::UtcNow.AddHours(-1)
    $generatedAt = $to.AddMinutes(1)

    $concurrency = [ordered]@{
        schemaVersion = 1
        evidenceType = 'AUDIT_RUNTIME_CONCURRENCY'
        environment = 'STAGE'
        status = 'COMPLETE'
        from = $from.ToString('O')
        to = $to.ToString('O')
        generatedAt = $generatedAt.ToString('O')
        source = 'PROMETHEUS'
        metricName = 'audit_event_append_in_flight'
        querySha256 = 'a' * 64
        sampleCount = 240
        sampleIntervalSeconds = 15
        coveredInstances = 2
        peakConcurrentAppends = 7
        coverageComplete = $true
        containsIdentifiers = $false
    }
    Write-Utf8Json -Path $concurrencyPath -Value $concurrency
    & $concurrencyValidator -EvidencePath $concurrencyPath -ExpectedEnvironment STAGE `
        -ExpectedFrom $from -ExpectedTo $to

    $concurrency.status = 'PENDING'
    Write-Utf8Json -Path $concurrencyPath -Value $concurrency
    Assert-Rejected -ExpectedMessage 'status must be COMPLETE' -Action {
        & $concurrencyValidator -EvidencePath $concurrencyPath -ExpectedEnvironment STAGE `
            -ExpectedFrom $from -ExpectedTo $to
    }
    $concurrency.status = 'COMPLETE'
    Write-Utf8Json -Path $concurrencyPath -Value $concurrency

    $baseline = [ordered]@{
        schemaVersion = 2
        evidenceType = 'AUDIT_VOLUME_BASELINE'
        status = 'COMPLETE'
        datasetKind = 'STAGE'
        synthetic = $false
        productionMeasurement = $false
        generatedAt = $generatedAt.ToString('O')
        from = $from.ToString('O')
        to = $to.ToString('O')
        windowSeconds = 3600
        totalEvents = 100
        normalizedEventsPerDay = 2400.00
        p95StoredRowBytes = 512.5
        sourceDistribution = [ordered]@{ APPLICATION = 60; IAM = 40 }
        sourceDistributionTruncated = $false
        categoryDistribution = [ordered]@{ USER_ACTIVITY = 60; SECURITY_ACCESS = 40 }
        eventTypeDistribution = [ordered]@{ 'agent.started' = 60; 'auth.login.succeeded' = 40 }
        bucketSeconds = 60
        peakEventsPerBucket = 10
        concurrencyEvidence = [ordered]@{
            available = $true
            metricName = 'audit_event_append_in_flight'
            source = 'PROMETHEUS'
            querySha256 = 'a' * 64
            sampleCount = 240
            sampleIntervalSeconds = 15
            coveredInstances = 2
            peakConcurrentAppends = 7
            coverageComplete = $true
            evidenceSha256 = 'b' * 64
        }
        containsIdentifiers = $false
        limitations = @()
    }
    Write-Utf8Json -Path $baselinePath -Value $baseline
    & $baselineValidator -EvidencePath $baselinePath -ExpectedDatasetKind STAGE `
        -ExpectedFrom $from -ExpectedTo $to -RequireComplete

    $baseline.status = 'INCOMPLETE'
    $baseline.concurrencyEvidence.available = $false
    $baseline.concurrencyEvidence.metricName = $null
    $baseline.concurrencyEvidence.source = $null
    $baseline.concurrencyEvidence.querySha256 = $null
    $baseline.concurrencyEvidence.sampleCount = 0
    $baseline.concurrencyEvidence.sampleIntervalSeconds = $null
    $baseline.concurrencyEvidence.coveredInstances = 0
    $baseline.concurrencyEvidence.peakConcurrentAppends = $null
    $baseline.concurrencyEvidence.coverageComplete = $false
    $baseline.concurrencyEvidence.evidenceSha256 = $null
    $baseline.limitations = @('Runtime concurrency evidence is unavailable.')
    Write-Utf8Json -Path $baselinePath -Value $baseline
    Assert-Rejected -ExpectedMessage 'requires runtime concurrency evidence' -Action {
        & $baselineValidator -EvidencePath $baselinePath -ExpectedDatasetKind STAGE `
            -ExpectedFrom $from -ExpectedTo $to -RequireComplete
    }

    $rawQuery = [ordered]@{
        evidenceType = 'AUDIT_VOLUME_BASELINE'
        datasetKind = 'STAGE'
        synthetic = $false
        productionMeasurement = $false
        generatedAt = $generatedAt.ToString('O')
        from = $from.ToString('O')
        to = $to.ToString('O')
        windowSeconds = 3600
        totalEvents = 100
        normalizedEventsPerDay = 2400.00
        p95StoredRowBytes = 512.5
        sourceDistribution = [ordered]@{ APPLICATION = 60; IAM = 40 }
        sourceDistributionTruncated = $false
        categoryDistribution = [ordered]@{ USER_ACTIVITY = 60; SECURITY_ACCESS = 40 }
        eventTypeDistribution = [ordered]@{ 'agent.started' = 60; 'auth.login.succeeded' = 40 }
        bucketSeconds = 60
        peakEventsPerBucket = 10
        peakConcurrencyAvailable = $false
        peakConcurrencyLimitation = 'Runtime telemetry is supplied independently.'
    }
    Write-Utf8Json -Path $rawQueryPath -Value $rawQuery

    $isWindows = $PSVersionTable.PSEdition -eq 'Desktop' -or $env:OS -eq 'Windows_NT'
    if ($isWindows) {
        $fakePsql = Join-Path $temporaryDirectory 'psql.cmd'
        [System.IO.File]::WriteAllText(
            $fakePsql,
            "@echo off`r`ntype `"%FAKE_AUDIT_PSQL_OUTPUT%`"`r`nexit /b 0`r`n",
            [System.Text.Encoding]::ASCII
        )
    } else {
        $fakePsql = Join-Path $temporaryDirectory 'psql'
        [System.IO.File]::WriteAllText(
            $fakePsql,
            "#!/usr/bin/env sh`ncat `"`$FAKE_AUDIT_PSQL_OUTPUT`"`nexit 0`n",
            [System.Text.UTF8Encoding]::new($false)
        )
        & chmod 700 $fakePsql
        if ($LASTEXITCODE -ne 0) { throw 'Could not make fake psql executable.' }
    }
    $env:PATH = "$temporaryDirectory$([System.IO.Path]::PathSeparator)$previousPath"
    $env:PGPASSWORD = 'contract-test-only'
    $env:FAKE_AUDIT_PSQL_OUTPUT = $rawQueryPath

    & $volumeCollector -DatasetKind STAGE -From $from -To $to `
        -ConcurrencyEvidencePath $concurrencyPath -OutputPath $collectorOutputPath
    & $baselineValidator -EvidencePath $collectorOutputPath -ExpectedDatasetKind STAGE `
        -ExpectedFrom $from -ExpectedTo $to -RequireComplete
    $collected = Get-Content -LiteralPath $collectorOutputPath -Raw -Encoding UTF8 | ConvertFrom-Json
    $expectedHash = (Get-FileHash -LiteralPath $concurrencyPath -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($collected.concurrencyEvidence.evidenceSha256 -ne $expectedHash) {
        throw 'Collector did not bind the exact runtime concurrency artifact hash.'
    }

    Assert-Rejected -ExpectedMessage 'requires -ConcurrencyEvidencePath' -Action {
        & $volumeCollector -DatasetKind STAGE -From $from -To $to -OutputPath $collectorOutputPath
    }

    $investigationRaw = [ordered]@{
        evidenceType = 'AUDIT_SCRIPTED_INVESTIGATION_RAW_PROBE'
        generatedAt = $generatedAt.ToString('O')
        from = $from.ToString('O')
        to = $to.ToString('O')
        iam = [ordered]@{
            event_count = 12
            missing_actor = 0
            missing_target = 0
            missing_correlation = 0
            ambiguous_outcome = 0
        }
        agent = [ordered]@{
            event_count = 20
            non_agent_executor = 0
            missing_initiator = 0
            missing_target = 0
            missing_correlation = 0
            missing_run = 0
            ambiguous_terminal = 0
        }
        system = [ordered]@{
            event_count = 8
            unexpected_actor = 0
            missing_correlation = 0
            ambiguous_outcome = 0
            source_count = 2
        }
        containsIdentifiers = $false
    }
    Write-Utf8Json -Path $investigationRawPath -Value $investigationRaw
    $env:FAKE_AUDIT_PSQL_OUTPUT = $investigationRawPath
    $commitId = 'c' * 40
    $buildId = 'audit-investigation-contract'

    & $investigationCollector -Environment STAGE -CommitId $commitId -BuildId $buildId `
        -From $from -To $to -OutputPath $investigationOutputPath
    $queryHash = (Get-FileHash -LiteralPath (
        Join-Path $PSScriptRoot '..\..\docker\postgres\maintenance\report-audit-investigations.sql'
    ) -Algorithm SHA256).Hash.ToLowerInvariant()
    & $investigationValidator -EvidencePath $investigationOutputPath -ExpectedEnvironment STAGE `
        -ExpectedCommitId $commitId -ExpectedBuildId $buildId -ExpectedFrom $from -ExpectedTo $to `
        -ExpectedQuerySha256 $queryHash

    $investigationRaw.iam.missing_actor = 1
    Write-Utf8Json -Path $investigationRawPath -Value $investigationRaw
    Assert-Rejected -ExpectedMessage 'missingActor must be zero' -Action {
        & $investigationCollector -Environment STAGE -CommitId $commitId -BuildId $buildId `
            -From $from -To $to -OutputPath $invalidInvestigationOutputPath
    }
    if (Test-Path -LiteralPath $invalidInvestigationOutputPath) {
        throw 'Rejected investigation probe must not publish an output artifact.'
    }

    $targetUiJourneys = [ordered]@{
        schemaVersion = 1
        evidenceType = 'AUDIT_TARGET_UI_JOURNEYS'
        artifactId = 'target-ui-journeys'
        artifactType = 'TARGET_UI_JOURNEYS'
        subject = 'INV-006'
        environment = 'STAGE'
        commitId = $commitId
        buildId = $buildId
        producedAt = $to.AddMinutes(3).ToString('O')
        status = 'PASSED'
        details = [ordered]@{
            startedAt = $from.ToString('O')
            finishedAt = $to.ToString('O')
            targetBaseUrl = 'http://localhost:8080'
            containsIdentifiers = $false
            blockingFindings = 0
            privacyFindings = 0
            operators = @(
                [ordered]@{
                    role = 'PRODUCT'
                    owner = 'Product Release Owner'
                    approvedAt = $to.AddMinutes(1).ToString('O')
                    decisionReference = 'approval://audit/inv-006/product'
                    authenticityVerifiedExternally = $true
                },
                [ordered]@{
                    role = 'SECURITY'
                    owner = 'Security Release Owner'
                    approvedAt = $to.AddMinutes(2).ToString('O')
                    decisionReference = 'approval://audit/inv-006/security'
                    authenticityVerifiedExternally = $true
                }
            )
            journeys = @(
                [ordered]@{ domain = 'IAM'; executions = @(
                    [ordered]@{ role = 'PRODUCT'; result = 'PASS'; actions = @('LIST', 'DETAIL', 'RELATED', 'DEEP_LINK') },
                    [ordered]@{ role = 'SECURITY'; result = 'PASS'; actions = @('LIST', 'DETAIL', 'RELATED', 'DEEP_LINK') }
                ) },
                [ordered]@{ domain = 'AGENT'; executions = @(
                    [ordered]@{ role = 'PRODUCT'; result = 'PASS'; actions = @('LIST', 'DETAIL', 'RELATED', 'DEEP_LINK') },
                    [ordered]@{ role = 'SECURITY'; result = 'PASS'; actions = @('LIST', 'DETAIL', 'RELATED', 'DEEP_LINK') }
                ) },
                [ordered]@{ domain = 'SYSTEM'; executions = @(
                    [ordered]@{ role = 'PRODUCT'; result = 'PASS'; actions = @('LIST', 'DETAIL', 'RELATED', 'DEEP_LINK') },
                    [ordered]@{ role = 'SECURITY'; result = 'PASS'; actions = @('LIST', 'DETAIL', 'RELATED', 'DEEP_LINK') }
                ) }
            )
        }
    }
    Write-Utf8Json -Path $targetUiJourneyPath -Value $targetUiJourneys
    & $targetUiJourneyValidator -EvidencePath $targetUiJourneyPath -ExpectedEnvironment STAGE `
        -ExpectedCommitId $commitId -ExpectedBuildId $buildId -ExpectedFrom $from -ExpectedTo $to

    $missingTargetBaseUrl = $targetUiJourneys | ConvertTo-Json -Depth 16 | ConvertFrom-Json
    $missingTargetBaseUrl.details.PSObject.Properties.Remove('targetBaseUrl')
    Write-Utf8Json -Path $invalidTargetUiJourneyPath -Value $missingTargetBaseUrl
    Assert-Rejected -ExpectedMessage 'properties must be exactly' -Action {
        & $targetUiJourneyValidator -EvidencePath $invalidTargetUiJourneyPath -ExpectedEnvironment STAGE `
            -ExpectedCommitId $commitId -ExpectedBuildId $buildId -ExpectedFrom $from -ExpectedTo $to
    }

    foreach ($invalidTargetBaseUrl in @(
        'https://localhost:8080',
        'http://127.0.0.1:8080',
        'http://localhost:8081',
        'http://localhost:8080/audit'
    )) {
        $invalidTargetUiBase = $targetUiJourneys | ConvertTo-Json -Depth 16 | ConvertFrom-Json
        $invalidTargetUiBase.details.targetBaseUrl = $invalidTargetBaseUrl
        Write-Utf8Json -Path $invalidTargetUiJourneyPath -Value $invalidTargetUiBase
        Assert-Rejected -ExpectedMessage 'targetBaseUrl must be exactly http://localhost:8080' -Action {
            & $targetUiJourneyValidator -EvidencePath $invalidTargetUiJourneyPath `
                -ExpectedEnvironment STAGE -ExpectedCommitId $commitId -ExpectedBuildId $buildId `
                -ExpectedFrom $from -ExpectedTo $to
        }
    }

    $invalidTargetUiJourneys = $targetUiJourneys | ConvertTo-Json -Depth 16 | ConvertFrom-Json
    $invalidTargetUiJourneys.details.journeys[0].executions[0].actions = @('LIST', 'DETAIL', 'RELATED')
    Write-Utf8Json -Path $invalidTargetUiJourneyPath -Value $invalidTargetUiJourneys
    Assert-Rejected -ExpectedMessage 'actions must contain exactly' -Action {
        & $targetUiJourneyValidator -EvidencePath $invalidTargetUiJourneyPath -ExpectedEnvironment STAGE `
            -ExpectedCommitId $commitId -ExpectedBuildId $buildId -ExpectedFrom $from -ExpectedTo $to
    }

    $keyboardChecks = @('FOCUS_ORDER', 'VISIBLE_FOCUS', 'NO_KEYBOARD_TRAP', 'OPERABLE_CONTROLS')
    $screenReaderChecks = @('LANDMARKS', 'NAMES_ROLES_VALUES', 'READING_ORDER', 'STATE_COMMUNICATION')
    $accessibilityStates = @(
        'NORMAL_LIST', 'DETAIL_DRAWER', 'ROLLOUT_DISABLED', 'ACCESS_DENIED',
        'DEGRADED_SOURCE', 'EXPORT_CONFIRMATION'
    ) | ForEach-Object {
        [ordered]@{
            state = $_
            executions = @(
                [ordered]@{ mode = 'KEYBOARD'; result = 'PASS'; checks = $keyboardChecks },
                [ordered]@{ mode = 'SCREEN_READER'; result = 'PASS'; checks = $screenReaderChecks }
            )
        }
    }
    $accessibilityReview = [ordered]@{
        schemaVersion = 1
        evidenceType = 'AUDIT_ACCESSIBILITY_REVIEW'
        artifactId = 'accessibility-review'
        artifactType = 'ACCESSIBILITY_REVIEW'
        subject = 'AUD-GATE-5-04'
        environment = 'STAGE'
        commitId = $commitId
        buildId = $buildId
        producedAt = $to.AddMinutes(3).ToString('O')
        status = 'PASSED'
        details = [ordered]@{
            startedAt = $from.ToString('O')
            finishedAt = $to.ToString('O')
            containsIdentifiers = $false
            p0Findings = 0
            criticalFindings = 0
            seriousFindings = 0
            reviewer = [ordered]@{
                role = 'ACCESSIBILITY_REVIEWER'
                owner = 'Accessibility Release Reviewer'
                approvedAt = $to.AddMinutes(2).ToString('O')
                decisionReference = 'approval://audit/gate-5/accessibility'
                authenticityVerifiedExternally = $true
            }
            testEnvironment = [ordered]@{
                browser = 'Chromium'
                browserVersion = '138.0.7204.49'
                operatingSystem = 'Windows'
                operatingSystemVersion = '11'
                screenReader = 'NVDA'
                screenReaderVersion = '2025.1.2'
                keyboardOnly = $true
            }
            states = $accessibilityStates
        }
    }
    Write-Utf8Json -Path $accessibilityReviewPath -Value $accessibilityReview
    & $accessibilityReviewValidator -EvidencePath $accessibilityReviewPath -ExpectedEnvironment STAGE `
        -ExpectedCommitId $commitId -ExpectedBuildId $buildId -ExpectedFrom $from -ExpectedTo $to

    $invalidAccessibilityReview = $accessibilityReview | ConvertTo-Json -Depth 16 | ConvertFrom-Json
    $invalidAccessibilityReview.details.states[0].executions[1].checks = @(
        'LANDMARKS', 'NAMES_ROLES_VALUES', 'READING_ORDER'
    )
    Write-Utf8Json -Path $invalidAccessibilityReviewPath -Value $invalidAccessibilityReview
    Assert-Rejected -ExpectedMessage 'checks must contain exactly' -Action {
        & $accessibilityReviewValidator -EvidencePath $invalidAccessibilityReviewPath `
            -ExpectedEnvironment STAGE -ExpectedCommitId $commitId -ExpectedBuildId $buildId `
            -ExpectedFrom $from -ExpectedTo $to
    }

    $runtimeQuerySetHash = 'd' * 64
    $planQuerySetHash = 'e' * 64
    $runtime = [ordered]@{
        schemaVersion = 1
        evidenceType = 'AUDIT_SHADOW_RUNTIME_TELEMETRY'
        status = 'COMPLETE'
        verdict = 'PASS'
        environment = 'STAGE'
        commitId = $commitId
        buildId = $buildId
        generatedAt = $generatedAt.AddMinutes(1).ToString('O')
        from = $from.ToString('O')
        to = $to.ToString('O')
        source = 'PROMETHEUS'
        querySetSha256 = $runtimeQuerySetHash
        sampleCount = 240
        sampleIntervalSeconds = 15
        expectedInstances = 2
        coveredInstances = 2
        coverageComplete = $true
        freshnessBudgetSeconds = 30
        measurements = [ordered]@{
            appendFailuresIncrease = 0
            rejectedEventsIncrease = 0
            outboxPollFailuresIncrease = 0
            queryFailuresIncrease = 0
            maxOutboxOldestAgeSeconds = 2
            maxQuarantinedOutbox = 0
            minRuntimeProbeAvailable = 1.0
            minRuntimeCoverageRatio = 1.0
            maxRuntimeMissing = 0
            maxRuntimeDuplicates = 0
            maxRuntimeEventTypeMismatches = 0
            maxRuntimeIntegrityMismatches = 0
        }
        containsIdentifiers = $false
        limitations = @(
            'Prometheus aggregates do not prove database completeness or query-plan review.'
        )
    }
    Write-Utf8Json -Path $shadowRuntimePath -Value $runtime
    & $shadowRuntimeValidator -EvidencePath $shadowRuntimePath -ExpectedEnvironment STAGE `
        -ExpectedCommitId $commitId -ExpectedBuildId $buildId `
        -ExpectedFrom $from -ExpectedTo $to -ExpectedQuerySetSha256 $runtimeQuerySetHash `
        -RequirePass
    $runtime.measurements.rejectedEventsIncrease = 1
    Write-Utf8Json -Path $shadowRuntimePath -Value $runtime
    Assert-Rejected -ExpectedMessage 'verdict must be FAIL' -Action {
        & $shadowRuntimeValidator -EvidencePath $shadowRuntimePath -ExpectedEnvironment STAGE `
            -ExpectedCommitId $commitId -ExpectedBuildId $buildId `
            -ExpectedFrom $from -ExpectedTo $to -ExpectedQuerySetSha256 $runtimeQuerySetHash
    }
    $runtime.measurements.rejectedEventsIncrease = 0
    Write-Utf8Json -Path $shadowRuntimePath -Value $runtime

    $planJson = '{"Plan":{"Node Type":"Index Scan","Relation Name":"audit_events","Index Name":"ix_audit_events_occurred","Total Cost":10.5,"Plan Rows":50}}'
    $algorithm = [System.Security.Cryptography.SHA256]::Create()
    try {
        $planHash = ([System.BitConverter]::ToString($algorithm.ComputeHash(
            [System.Text.Encoding]::UTF8.GetBytes($planJson)
        ))).Replace('-', '').ToLowerInvariant()
    } finally {
        $algorithm.Dispose()
    }
    $planNames = @('LIST', 'DETAIL', 'RELATED', 'FACETS')
    $planRows = @()
    for ($index = 0; $index -lt $planNames.Count; $index++) {
        $planRows += [ordered]@{
            queryName = $planNames[$index]
            querySha256 = ([string]($index + 1)) * 64
            planSha256 = $planHash
            planJson = $planJson
            nodeTypes = @('Index Scan')
            relationNames = @('audit_events')
            indexNames = @('ix_audit_events_occurred')
            totalCost = 10.5
            planRows = 50
            sequentialScanDetected = $false
        }
    }
    $plans = [ordered]@{
        schemaVersion = 1
        evidenceType = 'AUDIT_SHADOW_QUERY_PLANS'
        status = 'COMPLETE'
        environment = 'STAGE'
        commitId = $commitId
        buildId = $buildId
        capturedAt = $generatedAt.AddMinutes(1).ToString('O')
        reviewedAt = $generatedAt.AddMinutes(2).ToString('O')
        generatedAt = $generatedAt.AddMinutes(3).ToString('O')
        from = $from.ToString('O')
        to = $to.ToString('O')
        databaseVersion = 'PostgreSQL 16.4'
        querySetSha256 = $planQuerySetHash
        reviewStatus = 'APPROVED'
        reviewReference = 'CHG:AUDIT:SHADOW:1'
        plans = $planRows
        containsIdentifiers = $false
        limitations = @(
            'Query plans use prepared/generic parameters and contain no runtime identifiers.',
            'Approval authenticity remains external to this artifact.'
        )
    }
    Write-Utf8Json -Path $shadowPlansPath -Value $plans
    & $shadowPlanValidator -EvidencePath $shadowPlansPath -ExpectedEnvironment STAGE `
        -ExpectedCommitId $commitId -ExpectedBuildId $buildId `
        -ExpectedFrom $from -ExpectedTo $to -ExpectedQuerySetSha256 $planQuerySetHash `
        -RequireApproved
    $plans.reviewStatus = 'PENDING'
    $plans.reviewReference = $null
    $plans.reviewedAt = $null
    $plans.limitations += 'DBA query-plan review is pending.'
    Write-Utf8Json -Path $shadowPlansPath -Value $plans
    Assert-Rejected -ExpectedMessage 'not APPROVED' -Action {
        & $shadowPlanValidator -EvidencePath $shadowPlansPath -ExpectedEnvironment STAGE `
            -ExpectedCommitId $commitId -ExpectedBuildId $buildId `
            -ExpectedFrom $from -ExpectedTo $to -ExpectedQuerySetSha256 $planQuerySetHash `
            -RequireApproved
    }
    $plans.reviewStatus = 'APPROVED'
    $plans.reviewReference = 'CHG:AUDIT:SHADOW:1'
    $plans.reviewedAt = $generatedAt.AddMinutes(2).ToString('O')
    $plans.limitations = @(
        'Query plans use prepared/generic parameters and contain no runtime identifiers.',
        'Approval authenticity remains external to this artifact.'
    )
    Write-Utf8Json -Path $shadowPlansPath -Value $plans

    $shadowRaw = [ordered]@{
        evidenceType = 'AUDIT_SHADOW_READINESS_RAW_PROBE'
        generatedAt = $generatedAt.AddMinutes(4).ToString('O')
        from = $from.ToString('O')
        to = $to.ToString('O')
        graceSeconds = 120
        coverage = [ordered]@{
            expected_events = 3
            actual_events = 3
            missing_events = 0
            duplicate_events = 0
            event_type_mismatches = 0
            integrity_mismatches = 0
            pending_expectations = 1
            coverage_ratio = 1.0
            p95_projection_lag_seconds = 1.5
            max_projection_lag_seconds = 2.0
        }
        events = [ordered]@{
            total_events = 100
            p95_stored_row_bytes = 512.5
            max_stored_row_bytes = 700
            source_count = 2
        }
        containsIdentifiers = $false
    }
    Write-Utf8Json -Path $shadowRawPath -Value $shadowRaw
    $env:FAKE_AUDIT_PSQL_OUTPUT = $shadowRawPath
    & $shadowCollector -Environment STAGE -CommitId $commitId -BuildId $buildId `
        -From $from -To $to -GraceSeconds 120 `
        -VolumeBaselinePath $collectorOutputPath `
        -RuntimeTelemetryPath $shadowRuntimePath -RuntimeQuerySetSha256 $runtimeQuerySetHash `
        -QueryPlanEvidencePath $shadowPlansPath -QueryPlanSetSha256 $planQuerySetHash `
        -OutputPath $shadowOutputPath -RequirePass
    $shadowSqlHash = (Get-FileHash -LiteralPath (
        Join-Path $PSScriptRoot '..\..\docker\postgres\maintenance\report-audit-shadow-readiness.sql'
    ) -Algorithm SHA256).Hash.ToLowerInvariant()
    & $shadowValidator -EvidencePath $shadowOutputPath `
        -VolumeBaselinePath $collectorOutputPath -RuntimeTelemetryPath $shadowRuntimePath `
        -QueryPlanEvidencePath $shadowPlansPath -ExpectedEnvironment STAGE `
        -ExpectedCommitId $commitId -ExpectedBuildId $buildId `
        -ExpectedFrom $from -ExpectedTo $to -ExpectedSqlSha256 $shadowSqlHash `
        -ExpectedRuntimeQuerySetSha256 $runtimeQuerySetHash `
        -ExpectedQueryPlanSetSha256 $planQuerySetHash -RequirePass

    $darkLaunchChange = 'CHG:AUDIT:DARK-LAUNCH:1'
    $darkLaunchState = [ordered]@{
        schemaVersion = 1
        evidenceType = 'AUDIT_DARK_LAUNCH_RUNTIME_STATE'
        environment = 'STAGE'
        commitId = $commitId
        buildId = $buildId
        changeReference = $darkLaunchChange
        observedAt = $generatedAt.AddMinutes(4).ToString('O')
        source = 'DEPLOYMENT_CONTROL_PLANE'
        deployment = [ordered]@{
            expectedInstances = 2
            observedInstances = 2
            readyInstances = 2
            configurationDigestCount = 1
        }
        flags = [ordered]@{
            rolloutPhase = 'DARK_LAUNCH'
            schemaReady = $true
            canonicalWriterEnabled = $true
            legacyReadsEnabled = $true
            uiEnabled = $false
            exportEnabled = $false
            outboxProjectorEnabled = $true
            agentRuntimeProjectorEnabled = $true
            agentOpsLegacyProjectorEnabled = $true
            legacyAgentHistoryProjectorEnabled = $true
            scheduleProjectorEnabled = $true
            retentionCommandEnabled = $false
            replayCommandEnabled = $false
            repairCommandEnabled = $false
            backfillCommandEnabled = $false
            reconciliationCommandEnabled = $false
        }
        containsIdentifiers = $false
    }
    Write-Utf8Json -Path $darkLaunchRuntimeStatePath -Value $darkLaunchState
    & $darkLaunchStateValidator -StatePath $darkLaunchRuntimeStatePath `
        -ExpectedEnvironment STAGE -ExpectedCommitId $commitId -ExpectedBuildId $buildId `
        -ExpectedChangeReference $darkLaunchChange

    & $darkLaunchCollector -Environment STAGE -CommitId $commitId -BuildId $buildId `
        -ChangeReference $darkLaunchChange -From $from -To $to `
        -RuntimeStatePath $darkLaunchRuntimeStatePath -ShadowReadinessPath $shadowOutputPath `
        -VolumeBaselinePath $collectorOutputPath -RuntimeTelemetryPath $shadowRuntimePath `
        -QueryPlanEvidencePath $shadowPlansPath `
        -RuntimeQuerySetSha256 $runtimeQuerySetHash -QueryPlanSetSha256 $planQuerySetHash `
        -OutputPath $darkLaunchOutputPath
    & $darkLaunchValidator -EvidencePath $darkLaunchOutputPath `
        -RuntimeStatePath $darkLaunchRuntimeStatePath -ShadowReadinessPath $shadowOutputPath `
        -VolumeBaselinePath $collectorOutputPath -RuntimeTelemetryPath $shadowRuntimePath `
        -QueryPlanEvidencePath $shadowPlansPath -ExpectedEnvironment STAGE `
        -ExpectedCommitId $commitId -ExpectedBuildId $buildId `
        -ExpectedChangeReference $darkLaunchChange -ExpectedFrom $from -ExpectedTo $to `
        -ExpectedShadowSqlSha256 $shadowSqlHash `
        -ExpectedRuntimeQuerySetSha256 $runtimeQuerySetHash `
        -ExpectedQueryPlanSetSha256 $planQuerySetHash -RequireSourceBindings

    $darkLaunchState.flags.uiEnabled = $true
    Write-Utf8Json -Path $darkLaunchRuntimeStatePath -Value $darkLaunchState
    Assert-Rejected -ExpectedMessage 'uiEnabled must be false' -Action {
        & $darkLaunchCollector -Environment STAGE -CommitId $commitId -BuildId $buildId `
            -ChangeReference $darkLaunchChange -From $from -To $to `
            -RuntimeStatePath $darkLaunchRuntimeStatePath -ShadowReadinessPath $shadowOutputPath `
            -VolumeBaselinePath $collectorOutputPath -RuntimeTelemetryPath $shadowRuntimePath `
            -QueryPlanEvidencePath $shadowPlansPath `
            -RuntimeQuerySetSha256 $runtimeQuerySetHash -QueryPlanSetSha256 $planQuerySetHash `
            -OutputPath $invalidDarkLaunchOutputPath
    }
    if (Test-Path -LiteralPath $invalidDarkLaunchOutputPath) {
        throw 'Rejected dark-launch state must not publish an output artifact.'
    }
    $darkLaunchState.flags.uiEnabled = $false
    Write-Utf8Json -Path $darkLaunchRuntimeStatePath -Value $darkLaunchState

    $invalidDarkLaunch = Get-Content -LiteralPath $darkLaunchOutputPath `
        -Raw -Encoding UTF8 | ConvertFrom-Json
    $invalidDarkLaunch.runtimeState.evidenceSha256 = '0' * 64
    Write-Utf8Json -Path $invalidDarkLaunchOutputPath -Value $invalidDarkLaunch
    Assert-Rejected -ExpectedMessage 'source file SHA-256 binding is invalid' -Action {
        & $darkLaunchValidator -EvidencePath $invalidDarkLaunchOutputPath `
            -RuntimeStatePath $darkLaunchRuntimeStatePath -ShadowReadinessPath $shadowOutputPath `
            -VolumeBaselinePath $collectorOutputPath -RuntimeTelemetryPath $shadowRuntimePath `
            -QueryPlanEvidencePath $shadowPlansPath -ExpectedEnvironment STAGE `
            -ExpectedCommitId $commitId -ExpectedBuildId $buildId `
            -ExpectedChangeReference $darkLaunchChange -ExpectedFrom $from -ExpectedTo $to `
            -ExpectedShadowSqlSha256 $shadowSqlHash `
            -ExpectedRuntimeQuerySetSha256 $runtimeQuerySetHash `
            -ExpectedQueryPlanSetSha256 $planQuerySetHash -RequireSourceBindings
    }

    $shadowRaw.coverage.actual_events = 2
    $shadowRaw.coverage.missing_events = 1
    $shadowRaw.coverage.coverage_ratio = [decimal]2 / 3
    Write-Utf8Json -Path $shadowRawPath -Value $shadowRaw
    Assert-Rejected -ExpectedMessage 'not PASS' -Action {
        & $shadowCollector -Environment STAGE -CommitId $commitId -BuildId $buildId `
            -From $from -To $to -GraceSeconds 120 `
            -VolumeBaselinePath $collectorOutputPath `
            -RuntimeTelemetryPath $shadowRuntimePath -RuntimeQuerySetSha256 $runtimeQuerySetHash `
            -QueryPlanEvidencePath $shadowPlansPath -QueryPlanSetSha256 $planQuerySetHash `
            -OutputPath $invalidShadowOutputPath -RequirePass
    }
    if (Test-Path -LiteralPath $invalidShadowOutputPath) {
        throw 'Rejected shadow readiness probe must not publish an output artifact.'
    }

    $backfillExecution = [ordered]@{
        schemaVersion = 1
        evidenceType = 'AUDIT_IAM_BACKFILL_RUN_REPORT'
        generatedAt = $generatedAt.AddMinutes(5).ToString('O')
        dryRun = $false
        explicitSnapshotBound = $true
        snapshotAvailable = $true
        exhausted = $true
        healthy = $true
        resumeRequired = $false
        batchSize = 10
        maxBatches = 1
        batches = 1
        scannedRows = 2
        mappedEvents = 2
        eligibleEvents = 2
        writtenEvents = 2
        skippedNativeEvents = 0
        skippedExistingBackfillEvents = 0
        skippedOtherExistingEvents = 0
        conflictingEvents = 0
        unmappableRows = 0
        unmappableByCode = [ordered]@{}
        expectedEvents = 2
        actualEvents = 2
        missingEvents = 0
        coverageKnown = $true
        coverageComplete = $true
        containsIdentifiers = $false
    }
    Write-Utf8Json -Path $backfillExecutionPath -Value $backfillExecution
    & $backfillReportValidator -ReportPath $backfillExecutionPath `
        -RequireExplicitSnapshot -RequireWrite

    $backfillExecution['snapshotUpperBound'] = '20000000-0000-4000-8000-000000000001'
    Write-Utf8Json -Path $backfillExecutionPath -Value $backfillExecution
    Assert-Rejected -ExpectedMessage 'contains a raw identifier' -Action {
        & $backfillReportValidator -ReportPath $backfillExecutionPath `
            -RequireExplicitSnapshot -RequireWrite
    }
    $backfillExecution.Remove('snapshotUpperBound')
    Write-Utf8Json -Path $backfillExecutionPath -Value $backfillExecution

    $backfillReconciliation = [ordered]@{}
    foreach ($entry in $backfillExecution.GetEnumerator()) {
        $backfillReconciliation[$entry.Key] = $entry.Value
    }
    $backfillReconciliation.generatedAt = $generatedAt.AddMinutes(6).ToString('O')
    $backfillReconciliation.dryRun = $true
    $backfillReconciliation.eligibleEvents = 0
    $backfillReconciliation.writtenEvents = 0
    $backfillReconciliation.skippedExistingBackfillEvents = 2
    Write-Utf8Json -Path $backfillReconciliationPath -Value $backfillReconciliation
    & $backfillReportValidator -ReportPath $backfillReconciliationPath `
        -RequireExplicitSnapshot -RequireFinalReconciliation

    $backfillCheckpoint = [ordered]@{
        schemaVersion = 1
        checkpointType = 'AUDIT_IAM_BACKFILL_RESUME_CHECKPOINT'
        generatedAt = $generatedAt.AddMinutes(6).ToString('O')
        exhausted = $true
        snapshotUpperBound = [ordered]@{
            occurredAt = $to.AddMinutes(-1).ToString('O')
            eventId = '20000000-0000-4000-8000-000000000002'
        }
        resumeCursor = $null
        containsIdentifiers = $true
        releaseEvidence = $false
    }
    Write-Utf8Json -Path $backfillCheckpointPath -Value $backfillCheckpoint
    $backfillExecutionCheckpoint = [ordered]@{}
    foreach ($entry in $backfillCheckpoint.GetEnumerator()) {
        $backfillExecutionCheckpoint[$entry.Key] = $entry.Value
    }
    $backfillExecutionCheckpoint.generatedAt = $generatedAt.AddMinutes(5).ToString('O')
    Write-Utf8Json -Path $backfillExecutionCheckpointPath -Value $backfillExecutionCheckpoint
    $backfillRaw = [ordered]@{
        evidenceType = 'AUDIT_BACKFILL_RECONCILIATION_RAW_PROBE'
        generatedAt = $generatedAt.AddMinutes(7).ToString('O')
        snapshotBounded = $true
        reconciliation = [ordered]@{
            legacy_rows = 2
            canonical_events = 2
            canonical_source_rows = 2
            source_rows_without_canonical = 0
            backfilled_events = 2
            native_events = 0
            other_provenance_events = 0
            duplicate_source_identities = 0
            integrity_mismatches = 0
            published_outbox_without_event = 0
            claimable_outbox = 0
            processing_outbox = 0
            quarantined_outbox = 0
            missing_retention_completion_events = 0
            orphan_iam_events = 0
        }
        containsIdentifiers = $false
    }
    Write-Utf8Json -Path $backfillRawPath -Value $backfillRaw
    $env:FAKE_AUDIT_PSQL_OUTPUT = $backfillRawPath
    $backfillChange = 'CHG:AUDIT:BACKFILL:1'
    $backfillApproval = 'APPROVAL:AUDIT:BACKFILL:1'
    & $backfillCollector -Environment STAGE -CommitId $commitId -BuildId $buildId `
        -ChangeReference $backfillChange -ApprovalReference $backfillApproval `
        -ExecutionReportPaths $backfillExecutionPath `
        -ExecutionCheckpointPaths $backfillExecutionCheckpointPath `
        -ReconciliationReportPath $backfillReconciliationPath `
        -SnapshotCheckpointPath $backfillCheckpointPath `
        -OutputPath $backfillOutputPath -RequirePass
    $backfillSqlHash = (Get-FileHash -LiteralPath (
        Join-Path $PSScriptRoot '..\..\docker\postgres\maintenance\report-audit-backfill-reconciliation.sql'
    ) -Algorithm SHA256).Hash.ToLowerInvariant()
    & $backfillValidator -EvidencePath $backfillOutputPath `
        -ExecutionReportPaths $backfillExecutionPath `
        -ExecutionCheckpointPaths $backfillExecutionCheckpointPath `
        -ReconciliationReportPath $backfillReconciliationPath `
        -SnapshotCheckpointPath $backfillCheckpointPath `
        -ExpectedEnvironment STAGE -ExpectedCommitId $commitId -ExpectedBuildId $buildId `
        -ExpectedChangeReference $backfillChange -ExpectedApprovalReference $backfillApproval `
        -ExpectedSqlSha256 $backfillSqlHash -RequirePass

    $backfillRaw.reconciliation.canonical_events = 1
    $backfillRaw.reconciliation.canonical_source_rows = 1
    $backfillRaw.reconciliation.source_rows_without_canonical = 1
    $backfillRaw.reconciliation.backfilled_events = 1
    Write-Utf8Json -Path $backfillRawPath -Value $backfillRaw
    Assert-Rejected -ExpectedMessage 'not PASS' -Action {
        & $backfillCollector -Environment STAGE -CommitId $commitId -BuildId $buildId `
            -ChangeReference $backfillChange -ApprovalReference $backfillApproval `
            -ExecutionReportPaths $backfillExecutionPath `
            -ExecutionCheckpointPaths $backfillExecutionCheckpointPath `
            -ReconciliationReportPath $backfillReconciliationPath `
            -SnapshotCheckpointPath $backfillCheckpointPath `
            -OutputPath $invalidBackfillOutputPath -RequirePass
    }
    if (Test-Path -LiteralPath $invalidBackfillOutputPath) {
        throw 'Rejected backfill reconciliation must not publish an output artifact.'
    }

    $rollbackOutboxId = [guid]'41000000-0000-4000-8000-000000000001'
    $rollbackChange = 'CHG:AUDIT:ROLLBACK:1'
    $rollbackBeforeAt = $generatedAt.AddMinutes(10)
    $rollbackStartedAt = $generatedAt.AddMinutes(11)
    $rollbackStateAt = $generatedAt.AddMinutes(13)
    $rollbackFinishedAt = $generatedAt.AddMinutes(15)
    $rollbackAfterAt = $generatedAt.AddMinutes(16)
    $rollbackBeforeRaw = [ordered]@{
        evidenceType = 'AUDIT_ROLLBACK_REPLAY_RAW_PROBE'
        generatedAt = $rollbackBeforeAt.ToString('O')
        target = [ordered]@{
            rows = 1
            terminal_status = 'QUARANTINED'
            replay_count = 0
            canonical_rows = 0
            canonical_type_matches = 0
            canonical_integrity_mismatches = 0
            replay_timestamp_recorded = $false
            replay_operator_recorded = $false
        }
        database = [ordered]@{
            canonical_events = 99
            outbox_rows = 100
            total_replay_count = 0
            rows_with_replay = 0
            published_outbox = 99
            quarantined_outbox = 1
            claimable_outbox = 0
            processing_outbox = 0
            published_without_event = 0
            integrity_mismatches = 0
            duplicate_source_identities = 0
        }
        containsIdentifiers = $false
    }
    $rollbackAfterRaw = [ordered]@{
        evidenceType = 'AUDIT_ROLLBACK_REPLAY_RAW_PROBE'
        generatedAt = $rollbackAfterAt.ToString('O')
        target = [ordered]@{
            rows = 1
            terminal_status = 'PUBLISHED'
            replay_count = 1
            canonical_rows = 1
            canonical_type_matches = 1
            canonical_integrity_mismatches = 0
            replay_timestamp_recorded = $true
            replay_operator_recorded = $true
        }
        database = [ordered]@{
            canonical_events = 100
            outbox_rows = 100
            total_replay_count = 1
            rows_with_replay = 1
            published_outbox = 100
            quarantined_outbox = 0
            claimable_outbox = 0
            processing_outbox = 0
            published_without_event = 0
            integrity_mismatches = 0
            duplicate_source_identities = 0
        }
        containsIdentifiers = $false
    }
    Write-Utf8Json -Path $rollbackBeforeRawPath -Value $rollbackBeforeRaw
    Write-Utf8Json -Path $rollbackAfterRawPath -Value $rollbackAfterRaw
    $env:FAKE_AUDIT_PSQL_OUTPUT = $rollbackBeforeRawPath
    & $rollbackSnapshotCollector -Phase BEFORE -Environment STAGE -CommitId $commitId `
        -BuildId $buildId -ChangeReference $rollbackChange -OutboxId $rollbackOutboxId `
        -OutputPath $rollbackBeforeSnapshotPath
    $env:FAKE_AUDIT_PSQL_OUTPUT = $rollbackAfterRawPath
    & $rollbackSnapshotCollector -Phase AFTER -Environment STAGE -CommitId $commitId `
        -BuildId $buildId -ChangeReference $rollbackChange -OutboxId $rollbackOutboxId `
        -OutputPath $rollbackAfterSnapshotPath

    $rollbackSqlHash = (Get-FileHash -LiteralPath (
        Join-Path $PSScriptRoot '..\..\docker\postgres\maintenance\report-audit-rollback-replay.sql'
    ) -Algorithm SHA256).Hash.ToLowerInvariant()
    $targetBinding = (Get-Content -LiteralPath $rollbackBeforeSnapshotPath -Raw -Encoding UTF8 |
        ConvertFrom-Json).targetBindingSha256
    & $rollbackSnapshotValidator -SnapshotPath $rollbackBeforeSnapshotPath `
        -ExpectedPhase BEFORE -ExpectedEnvironment STAGE -ExpectedCommitId $commitId `
        -ExpectedBuildId $buildId -ExpectedChangeReference $rollbackChange `
        -ExpectedSqlSha256 $rollbackSqlHash -ExpectedTargetBindingSha256 $targetBinding
    & $rollbackSnapshotValidator -SnapshotPath $rollbackAfterSnapshotPath `
        -ExpectedPhase AFTER -ExpectedEnvironment STAGE -ExpectedCommitId $commitId `
        -ExpectedBuildId $buildId -ExpectedChangeReference $rollbackChange `
        -ExpectedSqlSha256 $rollbackSqlHash -ExpectedTargetBindingSha256 $targetBinding

    $rollbackState = [ordered]@{
        schemaVersion = 1
        evidenceType = 'AUDIT_ROLLBACK_RUNTIME_STATE'
        environment = 'STAGE'
        commitId = $commitId
        buildId = $buildId
        changeReference = $rollbackChange
        observedAt = $rollbackStateAt.ToString('O')
        source = 'DEPLOYMENT_CONTROL_PLANE'
        flags = [ordered]@{
            rolloutPhase = 'ROLLBACK'
            uiEnabled = $false
            exportEnabled = $false
            outboxProjectorEnabled = $false
            agentRuntimeProjectorEnabled = $false
            agentOpsLegacyProjectorEnabled = $false
            legacyAgentHistoryProjectorEnabled = $false
            scheduleProjectorEnabled = $false
        }
        containsIdentifiers = $false
    }
    Write-Utf8Json -Path $rollbackRuntimeStatePath -Value $rollbackState
    & $rollbackStateValidator -StatePath $rollbackRuntimeStatePath `
        -ExpectedEnvironment STAGE -ExpectedCommitId $commitId -ExpectedBuildId $buildId `
        -ExpectedChangeReference $rollbackChange

    & $rollbackCollector -Environment STAGE -CommitId $commitId -BuildId $buildId `
        -ArtifactId drill-rollback-replay -ChangeReference $rollbackChange `
        -Owner 'Audit Operations Owner' -DecisionReference 'DRILL:AUDIT:ROLLBACK:1' `
        -StartedAt $rollbackStartedAt -FinishedAt $rollbackFinishedAt `
        -BeforeSnapshotPath $rollbackBeforeSnapshotPath `
        -AfterSnapshotPath $rollbackAfterSnapshotPath `
        -RuntimeStatePath $rollbackRuntimeStatePath -ApprovalConfirmed `
        -OutputPath $rollbackOutputPath
    $rollbackEvidence = Get-Content -LiteralPath $rollbackOutputPath -Raw -Encoding UTF8 |
        ConvertFrom-Json
    & $rollbackValidator -EvidencePath $rollbackOutputPath -ExpectedCommitId $commitId `
        -ExpectedBuildId $buildId -ExpectedArtifactId drill-rollback-replay `
        -ExpectedProducedAt ([datetimeoffset]::Parse([string]$rollbackEvidence.producedAt)) `
        -BeforeSnapshotPath $rollbackBeforeSnapshotPath `
        -AfterSnapshotPath $rollbackAfterSnapshotPath `
        -RuntimeStatePath $rollbackRuntimeStatePath -RequireSourceBindings

    $rollbackInvalidAfterRaw = Get-Content -LiteralPath $rollbackAfterRawPath `
        -Raw -Encoding UTF8 | ConvertFrom-Json
    $rollbackInvalidAfterRaw.target.replay_operator_recorded = $false
    Write-Utf8Json -Path $rollbackInvalidAfterRawPath -Value $rollbackInvalidAfterRaw
    $env:FAKE_AUDIT_PSQL_OUTPUT = $rollbackInvalidAfterRawPath
    Assert-Rejected -ExpectedMessage 'timestamp/operator markers are inconsistent' -Action {
        & $rollbackSnapshotCollector -Phase AFTER -Environment STAGE -CommitId $commitId `
            -BuildId $buildId -ChangeReference $rollbackChange -OutboxId $rollbackOutboxId `
            -OutputPath $rollbackInvalidAfterSnapshotPath
    }
    if (Test-Path -LiteralPath $rollbackInvalidAfterSnapshotPath) {
        throw 'Rejected rollback/replay snapshot must not be published.'
    }

    $rollbackState.flags.outboxProjectorEnabled = $true
    Write-Utf8Json -Path $rollbackRuntimeStatePath -Value $rollbackState
    Assert-Rejected -ExpectedMessage 'outboxProjectorEnabled must be false' -Action {
        & $rollbackStateValidator -StatePath $rollbackRuntimeStatePath `
            -ExpectedEnvironment STAGE -ExpectedCommitId $commitId -ExpectedBuildId $buildId `
            -ExpectedChangeReference $rollbackChange
    }
    $rollbackState.flags.outboxProjectorEnabled = $false
    Write-Utf8Json -Path $rollbackRuntimeStatePath -Value $rollbackState

    $rollbackInvalidAfterRaw.target.replay_operator_recorded = $true
    $rollbackInvalidAfterRaw.database.total_replay_count = 2
    Write-Utf8Json -Path $rollbackInvalidAfterRawPath -Value $rollbackInvalidAfterRaw
    $env:FAKE_AUDIT_PSQL_OUTPUT = $rollbackInvalidAfterRawPath
    & $rollbackSnapshotCollector -Phase AFTER -Environment STAGE -CommitId $commitId `
        -BuildId $buildId -ChangeReference $rollbackChange -OutboxId $rollbackOutboxId `
        -OutputPath $rollbackInvalidAfterSnapshotPath
    Assert-Rejected -ExpectedMessage 'do not prove an exact healthy replay' -Action {
        & $rollbackCollector -Environment STAGE -CommitId $commitId -BuildId $buildId `
            -ArtifactId drill-rollback-replay -ChangeReference $rollbackChange `
            -Owner 'Audit Operations Owner' -DecisionReference 'DRILL:AUDIT:ROLLBACK:1' `
            -StartedAt $rollbackStartedAt -FinishedAt $rollbackFinishedAt `
            -BeforeSnapshotPath $rollbackBeforeSnapshotPath `
            -AfterSnapshotPath $rollbackInvalidAfterSnapshotPath `
            -RuntimeStatePath $rollbackRuntimeStatePath -ApprovalConfirmed `
            -OutputPath $rollbackInvalidOutputPath
    }
    if (Test-Path -LiteralPath $rollbackInvalidOutputPath) {
        throw 'Rejected rollback/replay composite must not be published.'
    }

    Write-Information 'Audit operator evidence contract self-test passed (16 positive, 21 negative).' `
        -InformationAction Continue
} finally {
    $env:PATH = $previousPath
    if ($null -eq $previousPassword) { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue }
    else { $env:PGPASSWORD = $previousPassword }
    if ($null -eq $previousFakeOutput) { Remove-Item Env:FAKE_AUDIT_PSQL_OUTPUT -ErrorAction SilentlyContinue }
    else { $env:FAKE_AUDIT_PSQL_OUTPUT = $previousFakeOutput }
    Get-ChildItem -LiteralPath $temporaryDirectory -File -ErrorAction SilentlyContinue |
        Remove-Item -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $temporaryDirectory -Force -ErrorAction SilentlyContinue
}
