package com.svedentsov.qa.audit.release;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AuditTechnicalEvidencePipelineContractTest {

    @Test
    void workflowIsManualReadOnlyCommitBoundAndKeepsReleaseApprovalExternal() throws IOException {
        String workflow = read(".github/workflows/audit-technical-evidence.yml");
        String build = read("build.gradle");
        String verification = read("gradle/qa-platform-verification.gradle");
        String operatorContract = read("scripts/audit/Test-AuditOperatorEvidenceContracts.ps1");
        String investigationCollector = read("scripts/audit/Collect-AuditInvestigationEvidence.ps1");
        String investigationValidator = read("scripts/audit/Test-AuditInvestigationProbeEvidence.ps1");
        String targetUiJourneyValidator = read("scripts/audit/Test-AuditTargetUiJourneyEvidence.ps1");
        String accessibilityReviewValidator = read("scripts/audit/Test-AuditAccessibilityReviewEvidence.ps1");
        String investigationSql = read("scripts/postgres/maintenance/report-audit-investigations.sql");
        String shadowCollector = read("scripts/audit/Collect-AuditShadowReadinessEvidence.ps1");
        String shadowRuntimeValidator = read("scripts/audit/Test-AuditShadowRuntimeEvidence.ps1");
        String shadowPlanValidator = read("scripts/audit/Test-AuditShadowQueryPlanEvidence.ps1");
        String shadowValidator = read("scripts/audit/Test-AuditShadowReadinessEvidence.ps1");
        String shadowSql = read("scripts/postgres/maintenance/report-audit-shadow-readiness.sql");
        String darkLaunchCollector = read("scripts/audit/Collect-AuditDarkLaunchEvidence.ps1");
        String darkLaunchStateValidator = read("scripts/audit/Test-AuditDarkLaunchRuntimeState.ps1");
        String darkLaunchValidator = read("scripts/audit/Test-AuditDarkLaunchEvidence.ps1");
        String backfillCollector = read("scripts/audit/Collect-AuditBackfillReconciliationEvidence.ps1");
        String backfillReportValidator = read("scripts/audit/Test-AuditIamBackfillRunReport.ps1");
        String backfillValidator = read("scripts/audit/Test-AuditBackfillReconciliationEvidence.ps1");
        String backfillSql = read("scripts/postgres/maintenance/report-audit-backfill-reconciliation.sql");
        String rollbackSnapshotCollector = read("scripts/audit/Collect-AuditRollbackReplaySnapshot.ps1");
        String rollbackCollector = read("scripts/audit/Collect-AuditRollbackReplayEvidence.ps1");
        String rollbackValidator = read("scripts/audit/Test-AuditRollbackReplayEvidence.ps1");
        String rollbackSql = read("scripts/postgres/maintenance/report-audit-rollback-replay.sql");

        assertThat(workflow)
                .contains("workflow_dispatch:")
                .contains("contents: read")
                .contains("actions/checkout@9c091bb21b7c1c1d1991bb908d89e4e9dddfe3e0 # v7.0.0")
                .contains("actions/setup-java@03ad4de0992f5dab5e18fcb136590ce7c4a0ac95 # v5.6.0")
                .contains("gradle/actions/setup-gradle@3f131e8634966bd73d06cc69884922b02e6faf92 # v6.2.0")
                .contains("actions/setup-node@249970729cb0ef3589644e2896645e5dc5ba9c38 # v6.5.0")
                .contains("actions/upload-artifact@043fb46d1a93c77aae656e7c1c64a875d1fc6a0a # v7.0.1")
                .contains("runs-on: ubuntu-24.04")
                .contains("verify-signature: true")
                .contains("node-version: '22.23.1'")
                .contains("npx --no-install playwright install --with-deps chromium")
                .contains("bash ./gradlew installAuditJavaPlaywrightChromium")
                .contains("bash ./gradlew auditTechnicalReleaseGate")
                .contains("bash ./gradlew auditExportGate")
                .contains("npm --prefix src/main/resources/frontend audit --json")
                .contains("auditTechnicalReleaseGate")
                .contains("auditExportGate")
                .contains("-CommitId '${{ github.sha }}'")
                .contains("-RequireCleanWorktree")
                .contains("-RequireGateLogs")
                .contains("Test-AuditTechnicalEvidenceBundle.ps1")
                .doesNotContain("auditReleaseGate")
                .doesNotContain("pull-requests: write")
                .doesNotContain("contents: write");
        assertThat(build).contains("npmInstallCommand = 'ci'");
        assertThat(verification)
                .contains("auditOperatorEvidenceContractGate")
                .contains("Test-AuditOperatorEvidenceContracts.ps1")
                .contains("e2e/audit.spec.ts', '--workers=2")
                .contains("auditOperatorEvidenceContractGate,");
        assertThat(operatorContract)
                .contains("Test-AuditInvestigationProbeEvidence.ps1")
                .contains("Collect-AuditInvestigationEvidence.ps1")
                .contains("Test-AuditTargetUiJourneyEvidence.ps1")
                .contains("Test-AuditAccessibilityReviewEvidence.ps1")
                .contains("Test-AuditShadowRuntimeEvidence.ps1")
                .contains("Test-AuditShadowQueryPlanEvidence.ps1")
                .contains("Test-AuditShadowReadinessEvidence.ps1")
                .contains("Collect-AuditShadowReadinessEvidence.ps1")
                .contains("Test-AuditDarkLaunchRuntimeState.ps1")
                .contains("Test-AuditDarkLaunchEvidence.ps1")
                .contains("Collect-AuditDarkLaunchEvidence.ps1")
                .contains("Test-AuditIamBackfillRunReport.ps1")
                .contains("Test-AuditBackfillReconciliationEvidence.ps1")
                .contains("Collect-AuditBackfillReconciliationEvidence.ps1")
                .contains("Collect-AuditRollbackReplaySnapshot.ps1")
                .contains("Collect-AuditRollbackReplayEvidence.ps1")
                .contains("http://localhost:8080")
                .contains("16 positive, 21 negative");
        assertThat(investigationCollector)
                .contains("AUDIT_SCRIPTED_INVESTIGATION_PROBE")
                .contains("ExpectedQuerySha256")
                .contains("Move-Item -LiteralPath $temporaryOutput")
                .contains("Named Product/Security operators must complete and approve");
        assertThat(investigationValidator)
                .contains("Investigation probe status must be COMPLETE")
                .contains("must be zero for a successful structural probe")
                .contains("mandatory manual-journey boundary");
        assertThat(targetUiJourneyValidator)
                .contains("AUDIT_TARGET_UI_JOURNEYS")
                .contains("PRODUCT", "SECURITY")
                .contains("IAM", "AGENT", "SYSTEM")
                .contains("LIST", "DETAIL", "RELATED", "DEEP_LINK")
                .contains("$requiredTargetBaseUrl = 'http://localhost:8080'")
                .contains("artifact.details.targetBaseUrl must be exactly $requiredTargetBaseUrl")
                .contains("authenticityVerifiedExternally must be true");
        assertThat(accessibilityReviewValidator)
                .contains("AUDIT_ACCESSIBILITY_REVIEW")
                .contains("AUD-GATE-5-04")
                .contains("KEYBOARD", "SCREEN_READER")
                .contains("NORMAL_LIST", "DETAIL_DRAWER", "ROLLOUT_DISABLED", "ACCESS_DENIED",
                        "DEGRADED_SOURCE", "EXPORT_CONFIRMATION")
                .contains("FOCUS_ORDER", "NO_KEYBOARD_TRAP", "NAMES_ROLES_VALUES", "STATE_COMMUNICATION")
                .contains("authenticityVerifiedExternally must be true");
        assertThat(investigationSql)
                .contains("BEGIN TRANSACTION READ ONLY")
                .contains("AUDIT_SCRIPTED_INVESTIGATION_RAW_PROBE")
                .contains("actor_type IS DISTINCT FROM 'AGENT'")
                .contains("ambiguous_outcome");
        assertThat(shadowCollector)
                .contains("AUDIT_SHADOW_READINESS")
                .contains("RuntimeQuerySetSha256")
                .contains("QueryPlanSetSha256")
                .contains("Move-Item -LiteralPath $temporaryOutput");
        assertThat(shadowRuntimeValidator)
                .contains("Shadow runtime verdict must be")
                .contains("Prometheus aggregates do not prove database completeness or query-plan review.");
        assertThat(shadowPlanValidator)
                .contains("must cover LIST, DETAIL, RELATED and FACETS exactly once")
                .contains("Shadow query-plan evidence is not APPROVED.")
                .contains("Approval authenticity remains external to this artifact.");
        assertThat(shadowValidator)
                .contains("Shadow readiness evidence is not PASS.")
                .contains("environment/commit/build binding does not match trusted values")
                .contains("planHashes");
        assertThat(shadowSql)
                .contains("BEGIN TRANSACTION READ ONLY")
                .contains("AUDIT_SHADOW_READINESS_RAW_PROBE")
                .contains("audit_source_expectations")
                .contains("p95_projection_lag_seconds")
                .contains("containsIdentifiers', FALSE");
        assertThat(darkLaunchStateValidator)
                .contains("DARK_LAUNCH")
                .contains("canonicalWriterEnabled")
                .contains("legacyReadsEnabled")
                .contains("configurationDigestCount")
                .contains("Dark-launch runtime flag $field must be false");
        assertThat(darkLaunchCollector)
                .contains("AUDIT_DARK_LAUNCH_READINESS")
                .contains("Test-AuditShadowReadinessEvidence.ps1")
                .contains("Get-ArtifactSha256")
                .contains("Move-Item -LiteralPath $temporaryOutput");
        assertThat(darkLaunchValidator)
                .contains("source file SHA-256 binding is invalid")
                .contains("does not independently prove source authenticity or owner approval")
                .contains("Legacy read continuity and the actual deployment change require separate target-owned evidence");
        assertThat(backfillCollector)
                .contains("AUDIT_IAM_BACKFILL_RECONCILIATION")
                .contains("ExecutionCheckpointPaths")
                .contains("checkpointSha256")
                .contains("Approval authenticity remains external to this artifact.")
                .contains("Move-Item -LiteralPath $temporaryOutput");
        assertThat(backfillReportValidator)
                .contains("RequireFinalReconciliation")
                .contains("contains a raw identifier")
                .contains("expected/actual/missing arithmetic is inconsistent");
        assertThat(backfillValidator)
                .contains("Every IAM Audit backfill execution report must bind the final frozen snapshot")
                .contains("does not bind the exact execution report/checkpoint bytes")
                .contains("evidence is not PASS");
        assertThat(backfillSql)
                .contains("BEGIN TRANSACTION READ ONLY")
                .contains("AUDIT_BACKFILL_RECONCILIATION_RAW_PROBE")
                .contains("source_rows_without_canonical")
                .contains("containsIdentifiers', FALSE");
        assertThat(rollbackSnapshotCollector)
                .contains("AUDIT_ROLLBACK_REPLAY_RESTRICTED_SNAPSHOT")
                .contains("targetBindingSha256")
                .contains("Set-OwnerOnly")
                .contains("Restricted Audit rollback/replay $Phase snapshot published.");
        assertThat(rollbackCollector)
                .contains("database snapshots do not prove an exact healthy replay")
                .contains("beforeSnapshotSha256")
                .contains("restrictedSnapshotsIncluded = $false")
                .contains("Move-Item -LiteralPath $temporaryOutput");
        assertThat(rollbackValidator)
                .contains("Database-wide replay count must increase exactly once")
                .contains("source file SHA-256 binding is invalid")
                .contains("restricted snapshots bind different targets");
        assertThat(rollbackSql)
                .contains("SET TRANSACTION READ ONLY")
                .contains("AUDIT_ROLLBACK_REPLAY_RAW_PROBE")
                .contains("total_replay_count")
                .contains("containsIdentifiers', false");
    }

    @Test
    void bundleContractIsHashBoundFailClosedAndCannotClaimReleaseEvidence() throws IOException {
        String creator = read("scripts/audit/New-AuditTechnicalEvidenceBundle.ps1");
        String validator = read("scripts/audit/Test-AuditTechnicalEvidenceBundle.ps1");

        assertThat(creator)
                .contains("releaseEvidence = $false")
                .contains("Get-FileHash")
                .contains("Reparse points are forbidden")
                .contains("V430")
                .contains("TECHNICAL_G1_G6")
                .contains("CONDITIONAL_EXPORT")
                .contains("Product, Security, Privacy and Operations sign-offs are external evidence.")
                .contains("CI evidence must be created with -RequireCleanWorktree.")
                .contains("CI evidence must be created with -RequireGateLogs.")
                .contains("JUnit artifact is not successful")
                .contains("Synthetic summary buildId mismatch")
                .contains("Playwright artifact does not prove the complete unskipped 15-test Audit run")
                .contains("Gate log does not prove a successful")
                .contains("OutputDirectory is too long for a portable Windows evidence bundle")
                .contains("JUnit task evidence is incomplete")
                .contains("auditContractGate = @{ suites = 71; tests = 232; maxSkipped = 1 }")
                .contains("auditPersistenceGate = @{ suites = 21; tests = 55; maxSkipped = 4 }")
                .contains("auditSecurityContractGate = @{ suites = 18; tests = 80; maxSkipped = 0 }")
                .contains("auditOperationsContractGate = @{ suites = 13; tests = 35; maxSkipped = 0 }");
        assertThat(creator).contains("Frontend npm audit evidence must contain zero vulnerabilities");
        assertThat(validator)
                .contains("independently supplied expected commit")
                .contains("Artifact SHA-256 mismatch")
                .contains("The evidence was not produced from a clean source checkout.")
                .contains("releaseEvidence must be the JSON boolean false.")
                .contains("V416__Create_canonical_audit_foundation.sql")
                .contains("Artifact path is outside the strict Audit evidence allowlist")
                .contains("Bundle contains an unlisted artifact file")
                .contains("JUnit artifact does not prove a successful test run")
                .contains("Synthetic summary buildId does not match independently supplied expected build ID")
                .contains("Playwright artifact does not prove the complete unskipped 15-test Audit run")
                .contains("Gate log does not prove a successful")
                .contains("JUnit task evidence is incomplete")
                .contains("auditContractGate = @{ suites = 71; tests = 232; maxSkipped = 1 }")
                .contains("auditPersistenceGate = @{ suites = 21; tests = 55; maxSkipped = 4 }")
                .contains("auditSecurityContractGate = @{ suites = 18; tests = 80; maxSkipped = 0 }")
                .contains("auditOperationsContractGate = @{ suites = 13; tests = 35; maxSkipped = 0 }");
        assertThat(validator).contains("Frontend npm audit artifact does not prove zero vulnerabilities");
    }

    private static String read(String relativePath) throws IOException {
        return Files.readString(Path.of(relativePath), StandardCharsets.UTF_8);
    }
}
