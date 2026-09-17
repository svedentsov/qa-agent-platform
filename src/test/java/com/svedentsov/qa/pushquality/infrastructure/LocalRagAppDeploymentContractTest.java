package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class LocalRagAppDeploymentContractTest {

    @Test
    void deployAndRollbackRequireDatabaseRuntimeArtifactStorage()
            throws IOException {
        String deployScript = read("scripts/Deploy-LocalRagApp.ps1");
        String migration = "BOOT-INF/classes/db/migration/"
                + "V869__Store_agent_runtime_artifacts_in_postgresql.sql";
        int rollbackReader = deployScript.indexOf("function Test-DatabaseRunArtifactReader");
        int candidateCheck = deployScript.indexOf("function Assert-BootJar");
        int healthCheck = deployScript.indexOf("function Wait-RagAppHealthy");

        assertThat(rollbackReader).isGreaterThanOrEqualTo(0);
        assertThat(candidateCheck).isGreaterThan(rollbackReader);
        assertThat(healthCheck).isGreaterThan(candidateCheck);
        assertThat(deployScript.substring(rollbackReader, candidateCheck)).contains(migration);
        assertThat(deployScript.substring(candidateCheck, healthCheck)).contains(migration);
        assertThat(deployScript).contains("Test-DatabaseRunArtifactReader -JarPath $previousJar");
    }

    @Test
    void deploymentAndRollbackRequireCurrentGoldenLifecycleAndFlyway()
            throws IOException {
        String deployScript = read("scripts/Deploy-LocalRagApp.ps1");
        int rollbackReader = deployScript.indexOf("function Test-DatabaseRunArtifactReader");
        int candidateCheck = deployScript.indexOf("function Assert-BootJar");
        int healthCheck = deployScript.indexOf("function Wait-RagAppHealthy");
        int rollbackCheck = deployScript.indexOf(
                "if (Test-DatabaseRunArtifactReader -JarPath $previousJar)");
        int rollbackCopy = deployScript.indexOf(
                "Copy-Item -LiteralPath $previousJar", rollbackCheck);
        int rollbackLiveJarCheck = deployScript.indexOf(
                "Assert-LiveJar -ExpectedHash $previousExpectedHash", rollbackCopy);

        assertThat(rollbackReader).isGreaterThanOrEqualTo(0);
        assertThat(candidateCheck).isGreaterThan(rollbackReader);
        assertThat(healthCheck).isGreaterThan(candidateCheck);
        assertThat(rollbackCheck).isGreaterThan(healthCheck);
        assertThat(rollbackCopy).isGreaterThan(rollbackCheck);
        assertThat(rollbackLiveJarCheck).isGreaterThan(rollbackCopy);
        assertThat(deployScript).contains(
                "$env:SPRING_FLYWAY_ENABLED = 'true'",
                "function Assert-FlywayEnabled",
                "Assert-FlywayEnabled",
                "V870__Add_golden_source_intent_fidelity.sql",
                "V871__Add_native_golden_source_preparation.sql",
                "V872__Add_golden_independent_control_successors.sql",
                "V873__Remove_j4_from_j7_release_contract.sql",
                "V875__Fix_independent_control_successor_guard.sql",
                "V876__Retire_j4_runtime_paths.sql",
                "V877__Remove_j4_from_workspace_merge_readiness.sql",
                "V878__Align_release_snapshot_binding_to_five_sources.sql",
                "V879__Reconcile_golden_source_intent_function_privileges.sql");

        String reader = deployScript.substring(rollbackReader, candidateCheck);
        String candidate = deployScript.substring(candidateCheck, healthCheck);
        for (String requiredEntry : new String[] {
                "PushGoldenSourceIntentFidelityService.class",
                "PostgresPushGoldenSourceIntentFidelityRepository.class",
                "PushGoldenSourceIntentFidelityCommandService.class",
                "CanonicalPushGoldenSourceIntentFidelityAuditAdapter.class",
                "PushGoldenSourceIntentFidelityController.class",
                "PushGoldenNativeReadinessService.class",
                "PostgresPushGoldenDatasetReleaseRepository.class",
                "PostgresPushGoldenNativePublicationRepository.class",
                "PushGoldenNativeSourceCandidatePort.class",
                "PushGoldenNativeWaveBootstrap.class",
                "PostgresPushGoldenNativeAdmissionRepository.class",
                "PushGoldenIndependentControlSuccessorController.class",
                "PushGoldenNativeControlService.class",
                "PushGoldenNativeControlPort.class",
                "PostgresPushGoldenNativeControlRepository.class"
        }) {
            assertThat(reader).contains(requiredEntry);
            assertThat(candidate).contains(requiredEntry);
        }
    }

    @Test
    void readOnlyEvaluatorQualityDeployUsesAndVerifiesTheDedicatedOverlay()
            throws IOException {
        String deployScript = read("scripts/Deploy-LocalRagApp.ps1");
        String overlay = read(
                "docker-compose.evaluator-quality-readonly.yml"
        );
        String draftWriteOverlay = read(
                "docker-compose.evaluator-quality-draft-write.yml"
        );

        assertThat(deployScript).contains(
                "[switch]$EvaluatorQualityReadOnly",
                "[switch]$EvaluatorQualityDraftWrite",
                "'docker-compose.evaluator-quality-readonly.yml'",
                "'docker-compose.evaluator-quality-draft-write.yml'",
                "$composeFileArguments += @('-f', "
                        + "$evaluatorQualityReadOnlyComposeFile)",
                "$composeFileArguments += @('-f', "
                        + "$evaluatorQualityDraftWriteComposeFile)",
                "function Assert-EvaluatorQualityReadOnlyRuntime",
                "Invoke-Compose -ComposeArguments @('config', '--quiet')",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_EARLY_UI_ENABLED = 'true'",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_FIXTURE_MODE_ALLOWED = 'true'",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_READ_MODEL_ENABLED = 'true'",
                "$EvaluatorQualityPolicyWrite -or "
                        + "$EvaluatorQualityDraftWrite",
                ") { 'true' } else { 'false' }",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_CANONICAL_ROUTES_ENABLED = 'false'",
                "APP_PUSHQUALITY_EVALUATOR_TEST_RUN_API_COMMANDS_ENABLED = 'false'",
                "APP_PUSHQUALITY_EVALUATOR_TEST_RUN_WORKER_ENABLED = 'false'"
        );
        assertThat(count(deployScript, "Assert-EvaluatorQualityReadOnlyRuntime"))
                .as("definition plus post-deploy and rollback assertions")
                .isEqualTo(3);

        assertThat(overlay).contains(
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_EARLY_UI_ENABLED: \"true\"",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_FIXTURE_MODE_ALLOWED: \"true\"",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_READ_MODEL_ENABLED: \"true\"",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_COMMANDS_ENABLED: \"false\"",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_CANONICAL_ROUTES_ENABLED: \"false\"",
                "APP_PUSHQUALITY_SHARED_CONFIGURABLE_EVALUATOR_CALLS_ENABLED: \"false\""
        );
        assertThat(draftWriteOverlay).contains(
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_COMMANDS_ENABLED: \"true\"",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_CANONICAL_ROUTES_ENABLED: \"false\"",
                "APP_PUSHQUALITY_SHARED_CONFIGURABLE_EVALUATOR_CALLS_ENABLED: \"false\""
        );
    }

    @Test
    void baseComposeRemainsFailClosedWithoutTheExplicitReadOnlySwitch()
            throws IOException {
        String compose = read("docker-compose.yml");

        assertThat(compose).contains(
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_EARLY_UI_ENABLED="
                        + "${APP_PUSHQUALITY_EVALUATOR_QUALITY_EARLY_UI_ENABLED:-false}",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_FIXTURE_MODE_ALLOWED="
                        + "${APP_PUSHQUALITY_EVALUATOR_QUALITY_FIXTURE_MODE_ALLOWED:-false}",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_READ_MODEL_ENABLED="
                        + "${APP_PUSHQUALITY_EVALUATOR_QUALITY_READ_MODEL_ENABLED:-false}",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_COMMANDS_ENABLED="
                        + "${APP_PUSHQUALITY_EVALUATOR_QUALITY_COMMANDS_ENABLED:-false}",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_CANONICAL_ROUTES_ENABLED="
                        + "${APP_PUSHQUALITY_EVALUATOR_QUALITY_CANONICAL_ROUTES_ENABLED:-false}",
                "APP_PUSHQUALITY_EVALUATOR_TEST_RUN_API_COMMANDS_ENABLED="
                        + "${APP_PUSHQUALITY_EVALUATOR_TEST_RUN_API_COMMANDS_ENABLED:-false}",
                "APP_PUSHQUALITY_EVALUATOR_TEST_RUN_WORKER_ENABLED="
                        + "${APP_PUSHQUALITY_EVALUATOR_TEST_RUN_WORKER_ENABLED:-false}"
        );
        assertThat(read("docker-compose.local-backend.yml")).contains(
                "APP_PUSHQUALITY_EVALUATOR_TEST_RUN_API_COMMANDS_ENABLED: \"true\"",
                "APP_PUSHQUALITY_EVALUATOR_TEST_RUN_WORKER_ENABLED: \"true\""
        );
    }

    private static int count(String text, String fragment) {
        int matches = 0;
        int offset = 0;
        while ((offset = text.indexOf(fragment, offset)) >= 0) {
            matches++;
            offset += fragment.length();
        }
        return matches;
    }

    private static String read(String path) throws IOException {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8);
    }
}
