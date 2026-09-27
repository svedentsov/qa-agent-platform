[CmdletBinding()]
param(
    [switch]$SkipFrontendBuild,
    [switch]$SkipBuild,
    [switch]$EvaluatorQualityReadOnly,
    [switch]$EvaluatorQualityPolicyWrite,
    [switch]$EvaluatorQualityDraftWrite,
    [string]$CandidateJar,
    [ValidateRange(30, 900)]
    [int]$HealthTimeoutSeconds = 240
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$composeFile = Join-Path $repoRoot 'docker-compose.yml'
$localComposeFile = Join-Path $repoRoot 'docker-compose.local-backend.yml'
$evaluatorQualityReadOnlyComposeFile = Join-Path $repoRoot `
    'docker-compose.evaluator-quality-readonly.yml'
$evaluatorQualityPolicyWriteComposeFile = Join-Path $repoRoot `
    'docker-compose.evaluator-quality-policy-write.yml'
$evaluatorQualityDraftWriteComposeFile = Join-Path $repoRoot `
    'docker-compose.evaluator-quality-draft-write.yml'
$runtimeRoot = Join-Path $repoRoot '.local-runtime\rag-app'
$stableJar = Join-Path $runtimeRoot 'app.jar'
$previousJar = Join-Path $runtimeRoot 'app.jar.previous'
$mutex = [System.Threading.Mutex]::new(
        $false,
        'Local\qa-agent-platform-rag-app-deploy')
$lockTaken = $false
$isolatedBuildRoot = $null
$stagedJar = $null
$composeFileArguments = @('-f', $composeFile, '-f', $localComposeFile)
$expectedEvaluatorQualityReadOnlyEnvironment = [ordered]@{
    APP_PUSHQUALITY_EVALUATOR_QUALITY_EARLY_UI_ENABLED = 'true'
    APP_PUSHQUALITY_EVALUATOR_QUALITY_FIXTURE_MODE_ALLOWED = 'true'
    APP_PUSHQUALITY_EVALUATOR_QUALITY_READ_MODEL_ENABLED = 'true'
    APP_PUSHQUALITY_EVALUATOR_QUALITY_COMMANDS_ENABLED = if (
        $EvaluatorQualityPolicyWrite -or $EvaluatorQualityDraftWrite
    ) { 'true' } else { 'false' }
    APP_PUSHQUALITY_EVALUATOR_QUALITY_CANONICAL_ROUTES_ENABLED = 'false'
    APP_PUSHQUALITY_SHARED_CONFIGURABLE_EVALUATOR_CALLS_ENABLED = 'false'
    APP_PUSHQUALITY_EVALUATOR_TEST_RUN_API_COMMANDS_ENABLED = 'false'
    APP_PUSHQUALITY_EVALUATOR_TEST_RUN_WORKER_ENABLED = 'false'
}

$selectedEvaluatorQualityModes = @(
    $EvaluatorQualityReadOnly,
    $EvaluatorQualityPolicyWrite,
    $EvaluatorQualityDraftWrite
).Where({ $_ }).Count
if ($selectedEvaluatorQualityModes -gt 1) {
    throw 'Choose one evaluator-quality runtime mode.'
}
if ($selectedEvaluatorQualityModes -eq 1) {
    if (-not (Test-Path -LiteralPath $evaluatorQualityReadOnlyComposeFile `
            -PathType Leaf)) {
        throw "Evaluator-quality read-only compose overlay does not exist: " +
                $evaluatorQualityReadOnlyComposeFile
    }
    $composeFileArguments += @('-f', $evaluatorQualityReadOnlyComposeFile)
}
if ($EvaluatorQualityPolicyWrite) {
    if (-not (Test-Path -LiteralPath $evaluatorQualityPolicyWriteComposeFile `
            -PathType Leaf)) {
        throw "Evaluator-quality policy-write compose overlay does not exist: " +
                $evaluatorQualityPolicyWriteComposeFile
    }
    $composeFileArguments += @('-f', $evaluatorQualityPolicyWriteComposeFile)
}
if ($EvaluatorQualityDraftWrite) {
    if (-not (Test-Path -LiteralPath $evaluatorQualityDraftWriteComposeFile `
            -PathType Leaf)) {
        throw "Evaluator-quality draft-write compose overlay does not exist: " +
                $evaluatorQualityDraftWriteComposeFile
    }
    $composeFileArguments += @('-f', $evaluatorQualityDraftWriteComposeFile)
}

$providedFlywayEnabled = [Environment]::GetEnvironmentVariable('SPRING_FLYWAY_ENABLED')
if (-not [string]::IsNullOrWhiteSpace($providedFlywayEnabled) -and
        $providedFlywayEnabled -ine 'true') {
    throw 'Local deployment requires SPRING_FLYWAY_ENABLED=true. Refusing to start against an unverified schema.'
}
$env:SPRING_FLYWAY_ENABLED = 'true'

function Invoke-Compose {
    param([Parameter(Mandatory = $true)][string[]]$ComposeArguments)

    & docker compose @composeFileArguments @ComposeArguments
    if ($LASTEXITCODE -ne 0) {
        throw "docker compose failed with exit code $LASTEXITCODE."
    }
}

function Assert-EvaluatorQualityReadOnlyRuntime {
    if (-not $EvaluatorQualityReadOnly -and
            -not $EvaluatorQualityPolicyWrite -and
            -not $EvaluatorQualityDraftWrite) {
        return
    }

    $environmentOutput = & docker inspect `
        --format '{{range .Config.Env}}{{println .}}{{end}}' rag-app 2>$null
    if ($LASTEXITCODE -ne 0) {
        throw 'Cannot inspect rag-app environment.'
    }

    $actualEnvironment = @{}
    foreach ($line in $environmentOutput) {
        $separator = $line.IndexOf('=')
        if ($separator -gt 0) {
            $name = $line.Substring(0, $separator)
            $value = $line.Substring($separator + 1)
            $actualEnvironment[$name] = $value
        }
    }

    foreach ($setting in $expectedEvaluatorQualityReadOnlyEnvironment.GetEnumerator()) {
        $actualValue = $actualEnvironment[$setting.Key]
        if ($actualValue -cne $setting.Value) {
            throw "rag-app evaluator-quality runtime flag mismatch: " +
                    "$($setting.Key) expected $($setting.Value), got " +
                    "$(if ($null -eq $actualValue) { '<missing>' } else { $actualValue })."
        }
    }
}

function Test-DatabaseRunArtifactReader {
    param([Parameter(Mandatory = $true)][string]$JarPath)
    if (-not (Test-Path -LiteralPath $JarPath -PathType Leaf)) { return $false }
    $archive = $null
    try {
        $archive = [System.IO.Compression.ZipFile]::OpenRead($JarPath)
        foreach ($entry in @(
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/infrastructure/PostgresPushDatasetRunArtifactStore.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/infrastructure/PostgresPushDatasetSemanticArtifactStore.class',
                'BOOT-INF/classes/db/migration/V823__Store_dataset_run_payloads_in_postgresql.sql',
                'BOOT-INF/classes/db/migration/V826__Store_j6_test_data_without_application_encryption.sql',
                'BOOT-INF/classes/db/migration/V827__Store_system_audit_exports_in_postgresql.sql',
                'BOOT-INF/classes/db/migration/V869__Store_agent_runtime_artifacts_in_postgresql.sql',
                'BOOT-INF/classes/db/migration/V870__Add_golden_source_intent_fidelity.sql',
                'BOOT-INF/classes/db/migration/V871__Add_native_golden_source_preparation.sql',
                'BOOT-INF/classes/db/migration/V872__Add_golden_independent_control_successors.sql',
                'BOOT-INF/classes/db/migration/V873__Remove_j4_from_j7_release_contract.sql',
                'BOOT-INF/classes/db/migration/V875__Fix_independent_control_successor_guard.sql',
                'BOOT-INF/classes/db/migration/V876__Retire_j4_runtime_paths.sql',
                'BOOT-INF/classes/db/migration/V877__Remove_j4_from_workspace_merge_readiness.sql',
                'BOOT-INF/classes/db/migration/V878__Align_release_snapshot_binding_to_five_sources.sql',
                'BOOT-INF/classes/db/migration/V879__Reconcile_golden_source_intent_function_privileges.sql',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenSourceIntentFidelityService.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/infrastructure/PostgresPushGoldenSourceIntentFidelityRepository.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenSourceIntentFidelityCommandService.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/infrastructure/CanonicalPushGoldenSourceIntentFidelityAuditAdapter.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/api/PushGoldenSourceIntentFidelityController.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenNativeReadinessService.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/infrastructure/PostgresPushGoldenDatasetReleaseRepository.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/infrastructure/PostgresPushGoldenNativePublicationRepository.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenNativeSourceCandidatePort.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenNativeWaveBootstrap.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/infrastructure/PostgresPushGoldenNativeAdmissionRepository.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/api/PushGoldenIndependentControlSuccessorController.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenNativeControlService.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenNativeControlPort.class',
                'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/infrastructure/PostgresPushGoldenNativeControlRepository.class',
                'BOOT-INF/classes/com/svedentsov/qa/audit/export/PostgresAuditExportArtifactStore.class')) {
            if ($null -eq $archive.GetEntry($entry)) { return $false }
        }
        return $true
    } catch {
        return $false
    } finally {
        if ($null -ne $archive) { $archive.Dispose() }
    }
}

function Assert-BootJar {
    param([Parameter(Mandatory = $true)][string]$JarPath)

    if (-not (Test-Path -LiteralPath $JarPath -PathType Leaf)) {
        throw "Candidate JAR does not exist: $JarPath"
    }

    $requiredEntries = @(
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/domain/PushEvaluatorPromptContracts$DeterministicEvaluatorAlgorithm.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/infrastructure/PostgresPushEvaluationWorkRepository.class',
        'BOOT-INF/classes/db/migration/V687__Add_emoji_placement_and_retire_question_mark.sql',
        'BOOT-INF/classes/db/migration/V713__Harden_government_grounding_and_retry.sql',
        'BOOT-INF/classes/db/migration/V714__Normalize_government_source_trace.sql',
        'BOOT-INF/classes/db/migration/V768__Publish_profile_owned_score_decision_policy.sql',
        'BOOT-INF/classes/db/migration/V769__Create_per_evaluator_golden_datasets.sql',
        'BOOT-INF/classes/db/migration/V770__Require_exact_replay_for_per_evaluator_golden_release.sql',
        'BOOT-INF/classes/db/migration/V771__Add_ai_operated_per_evaluator_golden_authority.sql',
        'BOOT-INF/classes/db/migration/V813__Store_push_quality_dataset_artifacts_in_database.sql',
        'BOOT-INF/classes/db/migration/V814__Separate_dataset_payload_and_content_hashes.sql',
        'BOOT-INF/classes/db/migration/V815__Persist_golden_pipeline_run_heartbeats.sql',
        'BOOT-INF/classes/db/migration/V816__Index_live_golden_label_progress.sql',
        'BOOT-INF/classes/db/migration/V817__Allow_working_revisions_for_published_golden_datasets.sql',
        'BOOT-INF/classes/db/migration/V818__Unify_golden_working_dataset_crud.sql',
        'BOOT-INF/classes/db/migration/V819__Store_golden_operator_artifacts_in_database.sql',
        'BOOT-INF/classes/db/migration/V820__Grant_runtime_golden_working_projection_helpers.sql',
        'BOOT-INF/classes/db/migration/V821__Grant_runtime_golden_release_manifest_helper.sql',
        'BOOT-INF/classes/db/migration/V822__Read_immutable_golden_control_candidate_without_update_privilege.sql',
        'BOOT-INF/classes/db/migration/V823__Store_dataset_run_payloads_in_postgresql.sql',
        'BOOT-INF/classes/db/migration/V824__Permit_verified_dictionary_payload_decryption.sql',
        'BOOT-INF/classes/db/migration/V826__Store_j6_test_data_without_application_encryption.sql',
        'BOOT-INF/classes/db/migration/V827__Store_system_audit_exports_in_postgresql.sql',
        'BOOT-INF/classes/db/migration/V869__Store_agent_runtime_artifacts_in_postgresql.sql',
        'BOOT-INF/classes/db/migration/V870__Add_golden_source_intent_fidelity.sql',
        'BOOT-INF/classes/db/migration/V871__Add_native_golden_source_preparation.sql',
        'BOOT-INF/classes/db/migration/V872__Add_golden_independent_control_successors.sql',
        'BOOT-INF/classes/db/migration/V873__Remove_j4_from_j7_release_contract.sql',
        'BOOT-INF/classes/db/migration/V875__Fix_independent_control_successor_guard.sql',
        'BOOT-INF/classes/db/migration/V876__Retire_j4_runtime_paths.sql',
        'BOOT-INF/classes/db/migration/V877__Remove_j4_from_workspace_merge_readiness.sql',
        'BOOT-INF/classes/db/migration/V878__Align_release_snapshot_binding_to_five_sources.sql',
        'BOOT-INF/classes/db/migration/V879__Reconcile_golden_source_intent_function_privileges.sql',
        'BOOT-INF/classes/com/svedentsov/qa/audit/export/PostgresAuditExportArtifactStore.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/infrastructure/PushDatasetRunDatabaseArtifacts.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/infrastructure/PostgresPushDatasetRunArtifactStore.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/infrastructure/PostgresPushDatasetSemanticArtifactStore.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenAiAuthorityService.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenAiExecution.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenDatasetReleaseService.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/infrastructure/PostgresPushGoldenAiAuthorityRepository.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/infrastructure/PostgresPushGoldenDatasetReleaseRepository.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenSourceIntentFidelityService.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/infrastructure/PostgresPushGoldenSourceIntentFidelityRepository.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenSourceIntentFidelityCommandService.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/infrastructure/CanonicalPushGoldenSourceIntentFidelityAuditAdapter.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/api/PushGoldenSourceIntentFidelityController.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenNativeReadinessService.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/infrastructure/PostgresPushGoldenNativePublicationRepository.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenNativeSourceCandidatePort.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenNativeWaveBootstrap.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/infrastructure/PostgresPushGoldenNativeAdmissionRepository.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/api/PushGoldenIndependentControlSuccessorController.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenNativeControlService.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/application/PushGoldenNativeControlPort.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/evaluatorquality/infrastructure/PostgresPushGoldenNativeControlRepository.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/infrastructure/PostgresPushQualityDatasetArtifactStore.class',
        'BOOT-INF/classes/com/svedentsov/qa/pushquality/infrastructure/PushQualityDatasetDatabaseOnlyStartupValidator.class'
    )
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [System.IO.Compression.ZipFile]::OpenRead($JarPath)
    try {
        foreach ($entry in $requiredEntries) {
            if ($null -eq $archive.GetEntry($entry)) {
                throw "Candidate JAR is missing required entry: $entry"
            }
        }

        $algorithmEntry = $archive.GetEntry($requiredEntries[0])
        $algorithmStream = $algorithmEntry.Open()
        $algorithmBuffer = [System.IO.MemoryStream]::new()
        try {
            $algorithmStream.CopyTo($algorithmBuffer)
            $algorithmContract = [System.Text.Encoding]::UTF8.GetString(
                    $algorithmBuffer.ToArray())
        } finally {
            $algorithmBuffer.Dispose()
            $algorithmStream.Dispose()
        }
        if (-not $algorithmContract.Contains('EMOJI_PLACEMENT')) {
            throw 'Candidate JAR contains V687 but not EMOJI_PLACEMENT runtime support.'
        }
    } finally {
        $archive.Dispose()
    }
}

function Wait-RagAppHealthy {
    $deadline = [DateTime]::UtcNow.AddSeconds($HealthTimeoutSeconds)
    do {
        $stateOutput = (& docker inspect `
                --format '{{.State.Status}}|{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' `
                rag-app 2>$null | Out-String).Trim()
        $stateParts = $stateOutput.Split('|', 2)
        $containerState = if ($stateParts.Count -gt 0) {
            $stateParts[0]
        } else {
            ''
        }
        $health = if ($stateParts.Count -gt 1) {
            $stateParts[1]
        } else {
            $containerState
        }
        if ($LASTEXITCODE -eq 0 -and
                $containerState -eq 'running' -and
                $health -eq 'healthy') {
            return
        }
        if ($containerState -in @('dead', 'exited')) {
            throw "rag-app entered terminal container state: $containerState"
        }
        Start-Sleep -Seconds 2
    } while ([DateTime]::UtcNow -lt $deadline)

    throw "rag-app did not become healthy within $HealthTimeoutSeconds seconds."
}

function Assert-FlywayEnabled {
    $environmentOutput = & docker inspect `
        --format '{{range .Config.Env}}{{println .}}{{end}}' rag-app 2>$null
    if ($LASTEXITCODE -ne 0) {
        throw 'Cannot inspect rag-app environment for Flyway.'
    }
    $flywaySetting = @($environmentOutput | Where-Object {
            $_ -ceq 'SPRING_FLYWAY_ENABLED=true'
        })
    if ($flywaySetting.Count -ne 1) {
        throw 'rag-app must run with SPRING_FLYWAY_ENABLED=true.'
    }
}

function Assert-LiveJar {
    param([Parameter(Mandatory = $true)][string]$ExpectedHash)

    $mountsJson = (& docker inspect --format '{{json .Mounts}}' rag-app |
            Out-String).Trim()
    if ($LASTEXITCODE -ne 0) {
        throw 'Cannot inspect rag-app mounts.'
    }
    $mounts = $mountsJson | ConvertFrom-Json
    $jarMount = $null
    foreach ($mount in $mounts) {
        if ($mount.Destination -eq '/app/app.jar') {
            $jarMount = $mount
            break
        }
    }
    $mountSource = if ($null -eq $jarMount) {
        ''
    } else {
        ([string]$jarMount.Source).Replace('\', '/').ToLowerInvariant()
    }
    if (
            -not $mountSource.EndsWith('/.local-runtime/rag-app/app.jar')) {
        throw "rag-app is not using the stable local JAR mount: $mountSource"
    }

    $containerHashOutput = (& docker exec rag-app sha256sum /app/app.jar 2>$null |
            Out-String).Trim()
    if ($LASTEXITCODE -eq 0 -and $containerHashOutput) {
        $containerHash = ($containerHashOutput -split '\s+')[0].ToUpperInvariant()
        if ($containerHash -ne $ExpectedHash.ToUpperInvariant()) {
            throw "Live JAR hash mismatch: expected $ExpectedHash, got $containerHash."
        }
    }
}

try {
    try {
        $lockTaken = $mutex.WaitOne([TimeSpan]::FromMinutes(15))
    } catch [System.Threading.AbandonedMutexException] {
        $lockTaken = $true
    }
    if (-not $lockTaken) {
        throw 'Timed out waiting for another rag-app deployment to finish.'
    }

    New-Item -ItemType Directory -Path $runtimeRoot -Force | Out-Null

    if (-not [string]::IsNullOrWhiteSpace($CandidateJar)) {
        $candidate = (Resolve-Path -LiteralPath $CandidateJar).Path
    } elseif ($SkipBuild) {
        $candidate = Join-Path $repoRoot 'build\libs\app.jar'
    } else {
        $buildId = [Guid]::NewGuid().ToString('N')
        $isolatedBuildRoot = Join-Path $repoRoot ".local-runtime\builds\$buildId"
        $gradleArguments = @(
            'bootJar',
            '--rerun-tasks',
            '--no-daemon',
            '--max-workers=1',
            "-PqaLocalDeployBuildDir=$isolatedBuildRoot"
        )
        if ($SkipFrontendBuild) {
            $gradleArguments += '-PskipFrontendBuild=true'
        }
        Push-Location $repoRoot
        try {
            & .\gradlew.bat @gradleArguments
            if ($LASTEXITCODE -ne 0) {
                throw "Gradle bootJar failed with exit code $LASTEXITCODE."
            }
        } finally {
            Pop-Location
        }
        $candidate = Join-Path $isolatedBuildRoot 'libs\app.jar'
    }

    Assert-BootJar -JarPath $candidate
    $stagedJar = Join-Path $runtimeRoot (
        'app.jar.next-' + [Guid]::NewGuid().ToString('N'))
    Copy-Item -LiteralPath $candidate -Destination $stagedJar
    Assert-BootJar -JarPath $stagedJar
    $expectedHash = (Get-FileHash -LiteralPath $stagedJar -Algorithm SHA256).Hash

    if (Test-Path -LiteralPath $stableJar -PathType Leaf) {
        Copy-Item -LiteralPath $stableJar -Destination $previousJar -Force
    }

    try {
        Invoke-Compose -ComposeArguments @('config', '--quiet')
        Invoke-Compose -ComposeArguments @('stop', 'rag-app')
        # Docker Desktop can retain the old inode when a bind-mounted file is
        # replaced with an atomic rename. The container is already stopped, so
        # publishing in place is race-free and guarantees a fresh bind mount.
        Copy-Item -LiteralPath $stagedJar -Destination $stableJar -Force
        Remove-Item -LiteralPath $stagedJar -Force
        $stagedJar = $null
        Invoke-Compose -ComposeArguments @(
            'up', '-d', '--no-deps', '--force-recreate', 'rag-app')
        Wait-RagAppHealthy
        Assert-FlywayEnabled
        Assert-LiveJar -ExpectedHash $expectedHash
        Assert-EvaluatorQualityReadOnlyRuntime
    } catch {
        $deploymentError = $_
        # V823/V826/V827/V869/V870/V871/V872/V873/V875/V876/V877/V878/V879 may already have committed one-way
        # storage and Golden lifecycle migrations. An older JAR could bypass
        # required source-intent or successor safeguards, so preserve the
        # candidate and roll forward unless the previous JAR passes every check.
        if (Test-DatabaseRunArtifactReader -JarPath $previousJar) {
            $previousExpectedHash = (
                Get-FileHash -LiteralPath $previousJar -Algorithm SHA256).Hash
            Invoke-Compose -ComposeArguments @('stop', 'rag-app')
            Copy-Item -LiteralPath $previousJar -Destination $stableJar -Force
            Invoke-Compose -ComposeArguments @(
                'up', '-d', '--no-deps', '--force-recreate', 'rag-app')
            Wait-RagAppHealthy
            Assert-FlywayEnabled
            Assert-LiveJar -ExpectedHash $previousExpectedHash
            Assert-EvaluatorQualityReadOnlyRuntime
        } else {
            Write-Warning 'Automatic rollback refused: previous JAR cannot satisfy current DB-only storage and Golden lifecycle safeguards. Keep the candidate and repair forward; never reconstruct test-data files.'
        }
        throw $deploymentError
    }

    Write-Output "rag-app deployed and healthy. SHA-256: $expectedHash"
} finally {
    if ($null -ne $stagedJar -and (Test-Path -LiteralPath $stagedJar)) {
        Remove-Item -LiteralPath $stagedJar -Force -ErrorAction SilentlyContinue
    }
    if ($null -ne $isolatedBuildRoot -and
            (Test-Path -LiteralPath $isolatedBuildRoot)) {
        Remove-Item -LiteralPath $isolatedBuildRoot -Recurse -Force `
            -ErrorAction SilentlyContinue
    }
    if ($lockTaken) {
        $mutex.ReleaseMutex()
    }
    $mutex.Dispose()
}
