package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class ReleaseEvidenceSelectionRegistryTest {

    private static final String HASH = "a".repeat(64);
    private static final String OTHER_HASH = "b".repeat(64);
    private static final String REVISION = "c".repeat(40);
    private static final String ORIGINAL_REVISION = "d".repeat(40);
    private static final UUID WORKSPACE = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID BOARD = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID TASK = UUID.fromString("10000000-0000-0000-0000-000000000003");
    private static final UUID PROJECT = UUID.fromString("10000000-0000-0000-0000-000000000004");
    private static final UUID SESSION = UUID.fromString("10000000-0000-0000-0000-000000000005");
    private static final Instant AS_OF = Instant.parse("2026-07-13T12:00:00Z");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final ReleaseEvidenceSelectionRegistry registry = new ReleaseEvidenceSelectionRegistry(
        mock(DatabaseClient.class), mapper);
    private final ReleaseScope scope = new ReleaseScope(
        "tenant-a", PROJECT, WORKSPACE, BOARD, TASK,
        "release-1", "1.0.0", "candidate-1", "staging", REVISION);

    @Test
    void compactSourceWatermarkBindsEverySelectionAndRunCoordinate() {
        UUID selectionId = UUID.fromString("20000000-0000-0000-0000-000000000001");
        UUID sourceRunId = UUID.fromString("20000000-0000-0000-0000-000000000002");
        String baseline = ReleaseEvidenceSelectionRegistry.sourceWatermark(
            selectionId, HASH, sourceRunId, OTHER_HASH);

        assertThat(baseline)
            .startsWith("j7-v2:selection:" + selectionId
                + ":workspace-run:" + sourceRunId + ":binding:")
            .matches("j7-v2:selection:[0-9a-f-]{36}:workspace-run:"
                + "[0-9a-f-]{36}:binding:[0-9a-f]{64}")
            .hasSizeLessThanOrEqualTo(200);
        assertThat(List.of(
            ReleaseEvidenceSelectionRegistry.sourceWatermark(
                UUID.fromString("20000000-0000-0000-0000-000000000003"),
                HASH, sourceRunId, OTHER_HASH),
            ReleaseEvidenceSelectionRegistry.sourceWatermark(
                selectionId, "c".repeat(64), sourceRunId, OTHER_HASH),
            ReleaseEvidenceSelectionRegistry.sourceWatermark(
                selectionId, HASH,
                UUID.fromString("20000000-0000-0000-0000-000000000004"), OTHER_HASH),
            ReleaseEvidenceSelectionRegistry.sourceWatermark(
                selectionId, HASH, sourceRunId, "d".repeat(64))))
            .doesNotContain(baseline)
            .doesNotHaveDuplicates();
    }

    @Test
    void readsConfirmedConclusionsFromAllTwelveExactArtifactContracts() throws Exception {
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.coverage-matrix",
            j1Coverage(false), SignalState.PASS, false);
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.tms-publish-receipt",
            j1Publication(), SignalState.PASS, false);

        assertAssessment(JourneySource.J2_REGRESSION, "j2.regression-plan",
            j2Plan("PASSED", 9_500, 8_000), SignalState.PASS, true);
        assertAssessment(JourneySource.J2_REGRESSION, "j2.ci-run-receipt",
            j2CiReceipt(), SignalState.PASS, true);

        assertAssessment(JourneySource.J3_DEFECT_RETEST, "j3.root-cause",
            j3RootCause(), SignalState.PASS, false);
        assertAssessment(JourneySource.J3_DEFECT_RETEST, "j3.retest-receipt",
            j3Retest(), SignalState.PASS, true);

        assertAssessment(JourneySource.J4_EXPLORATORY_UI, "j4.browser-artifacts",
            j4BrowserArtifacts(), SignalState.PASS, false);
        assertAssessment(JourneySource.J4_EXPLORATORY_UI, "j4.findings",
            j4Findings("REJECTED", "HIGH"), SignalState.PASS, false);

        assertAssessment(JourneySource.J5_SECURITY, "j5.security-findings",
            j5Findings("PASSED", List.of()), SignalState.PASS, false);
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-sandbox-receipt",
            j5Sandbox(), SignalState.PASS, true);

        assertAssessment(JourneySource.J6_TEST_DATA, "j6.cleanup-receipt",
            j6Cleanup(), SignalState.PASS, false);
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.lifecycle-decision",
            j6Decision(), SignalState.PASS, false);
    }

    @Test
    void mapsKnownFailuresAndNonBlockingConcernsWithoutInventingSuccess() throws Exception {
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.coverage-matrix",
            j1Coverage(true), SignalState.FAIL, false);
        assertAssessment(JourneySource.J2_REGRESSION, "j2.regression-plan",
            j2Plan("FAILED", 7_000, 6_000), SignalState.FAIL, true);
        assertAssessment(JourneySource.J4_EXPLORATORY_UI, "j4.findings",
            j4Findings("CONFIRMED", "CRITICAL"), SignalState.FAIL, false);
        assertAssessment(JourneySource.J4_EXPLORATORY_UI, "j4.findings",
            j4Findings("CONFIRMED", "LOW"), SignalState.WARN, false);
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-findings",
            j5Findings("FAILED", List.of(map(
                "findingId", "security-1", "certainty", "CONFIRMED", "severity", "HIGH"))),
            SignalState.FAIL, false);
    }

    @Test
    void j6SuccessRequiresDeletedCleanupPassedResidualScanAndVerifiedReceipt() throws Exception {
        Map<String, Object> cleanup = j6Cleanup();
        nested(cleanup, "cleanup", "cleanup", "residualScanStatus", "UNKNOWN");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.cleanup-receipt",
            cleanup, SignalState.UNKNOWN, false);

        Map<String, Object> contradictory = j6Decision();
        nested(contradictory, "cleanupArtifact", "cleanup", "cleanup",
            "residualScanStatus", "FAILED");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.lifecycle-decision",
            contradictory, SignalState.UNKNOWN, false);

        Map<String, Object> unverified = j6Cleanup();
        nested(unverified, "cleanup", "cleanupVerification", "verdict", "UNKNOWN");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.cleanup-receipt",
            unverified, SignalState.UNKNOWN, false);

        Map<String, Object> foreign = j6Decision();
        nested(foreign, "cleanupArtifact", "cleanup", "envelope", "scope", "tenantId", "tenant-b");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.lifecycle-decision",
            foreign, SignalState.UNKNOWN, false);

        Map<String, Object> foreignSession = j6Cleanup();
        nested(foreignSession, "cleanup", "envelope", "scope", "sessionId", UUID.randomUUID());
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.cleanup-receipt",
            foreignSession, SignalState.UNKNOWN, false);
    }

    @Test
    void unknownAndContradictoryTypedFieldsRemainUnknown() throws Exception {
        Map<String, Object> plan = j2Plan("PASSED", 9_500, 8_000);
        nested(plan, "assessment", "evaluation", "status", "NOT_EVALUATED");
        assertAssessment(JourneySource.J2_REGRESSION, "j2.regression-plan",
            plan, SignalState.UNKNOWN, true);

        Map<String, Object> criticalButPassed = j5Findings("PASSED", List.of(map(
            "findingId", "security-1", "certainty", "CONFIRMED", "severity", "CRITICAL")));
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-findings",
            criticalButPassed, SignalState.UNKNOWN, false);

        Map<String, Object> foreignRetest = j3Retest();
        nested(foreignRetest, "snapshot", "scope", "workspaceId", UUID.randomUUID().toString());
        assertAssessment(JourneySource.J3_DEFECT_RETEST, "j3.retest-receipt",
            foreignRetest, SignalState.UNKNOWN, true);

        Map<String, Object> unknownOutcome = j2CiReceipt();
        nested(unknownOutcome, "receipt", "outcome", "MAYBE");
        assertAssessment(JourneySource.J2_REGRESSION, "j2.ci-run-receipt",
            unknownOutcome, SignalState.UNKNOWN, true);
    }

    @Test
    void revisionIsProvenOnlyAtAnExactContractPath() throws Exception {
        Map<String, Object> j2 = j2Plan("PASSED", 9_500, 8_000);
        nested(j2, "assessment", "unrelated", map("commitHash", REVISION));
        nested(j2, "assessment", "diff", "head", "commitHash", "d".repeat(40));
        assertAssessment(JourneySource.J2_REGRESSION, "j2.regression-plan",
            j2, SignalState.PASS, false);

        Map<String, Object> j6 = j6Decision();
        nested(j6, "cleanupArtifact", "issuedArtifact", "unrelated",
            map("sourceRevision", REVISION));
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.lifecycle-decision",
            j6, SignalState.PASS, false);
    }

    @Test
    void consistentArtifactPairsBindTheReleaseRevisionWithoutInventingADirectClaim()
        throws Exception {
        assertFinalizedPair(JourneySource.J1_REQUIREMENTS,
            "j1.coverage-matrix", j1Coverage(false),
            "j1.tms-publish-receipt", j1Publication());
        assertFinalizedPair(JourneySource.J2_REGRESSION,
            "j2.regression-plan", j2Plan("PASSED", 9_500, 8_000),
            "j2.ci-run-receipt", j2CiReceipt());
        assertFinalizedPair(JourneySource.J3_DEFECT_RETEST,
            "j3.root-cause", j3RootCause(),
            "j3.retest-receipt", j3Retest());
        assertFinalizedPair(JourneySource.J4_EXPLORATORY_UI,
            "j4.browser-artifacts", j4BrowserArtifacts(),
            "j4.findings", j4Findings("REJECTED", "HIGH"));
        assertFinalizedPair(JourneySource.J5_SECURITY,
            "j5.security-findings", j5Findings("PASSED", List.of()),
            "j5.security-sandbox-receipt", j5Sandbox());
        assertFinalizedPair(JourneySource.J6_TEST_DATA,
            "j6.cleanup-receipt", j6Cleanup(),
            "j6.lifecycle-decision", j6Decision());
    }

    @Test
    void j1RejectsLegacyOrTamperedCoverageAndAnInexactPublicationPartition()
        throws Exception {
        Map<String, Object> legacy = j1Coverage(false);
        legacy.put("schemaVersion", "j1-coverage-matrix-v1");
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.coverage-matrix",
            legacy, SignalState.UNKNOWN, false);

        Map<String, Object> staleHash = j1Coverage(false);
        firstListMap(staleHash, "rows").put("candidateCaseIds", List.of(id(99)));
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.coverage-matrix",
            staleHash, SignalState.UNKNOWN, false);

        Map<String, Object> coverage = j1Coverage(false);
        Map<String, Object> publication = j1Publication();
        firstListMap(object(publication, "receipt"), "publishedCases")
            .put("candidateCaseId", id(99));
        Map<String, com.fasterxml.jackson.databind.JsonNode> pair = pair(
            "j1.coverage-matrix", coverage,
            "j1.tms-publish-receipt", publication);
        assertThat(registry.sourceArtifactsConsistent(JourneySource.J1_REQUIREMENTS, pair))
            .isFalse();
        assertFinalized(JourneySource.J1_REQUIREMENTS, "j1.tms-publish-receipt",
            publication, pair, SignalState.UNKNOWN, false);
    }

    @Test
    void j1PairConsistencyRejectsEveryOperationBindingAndConfirmationAmbiguity() {
        assertJ1Consistent(j1Coverage(false), j1Publication());
        assertJ1Consistent(j1Coverage(false), j1SkipPublication());

        Map<String, JsonNode> missingCoverage = new HashMap<>();
        missingCoverage.put("j1.tms-publish-receipt", mapper.valueToTree(j1Publication()));
        assertThat(registry.sourceArtifactsConsistent(JourneySource.J1_REQUIREMENTS, missingCoverage)).isFalse();
        Map<String, JsonNode> missingPublication = new HashMap<>();
        missingPublication.put("j1.coverage-matrix", mapper.valueToTree(j1Coverage(false)));
        assertThat(registry.sourceArtifactsConsistent(JourneySource.J1_REQUIREMENTS, missingPublication)).isFalse();

        Map<String, Object> coverage = j1Coverage(false);
        Map<String, Object> publication = j1Publication();
        coverage.put("schemaVersion", "legacy");
        assertJ1Inconsistent(coverage, publication);

        coverage = j1Coverage(false);
        publication = j1Publication();
        publication.put("schemaVersion", "legacy");
        assertJ1Inconsistent(coverage, publication);

        coverage = j1Coverage(false);
        publication = j1Publication();
        publication.put("requirementId", id(99));
        assertJ1Inconsistent(coverage, publication);

        coverage = j1Coverage(false);
        publication = j1Publication();
        publication.put("coverageEvidenceHash", OTHER_HASH);
        assertJ1Inconsistent(coverage, publication);

        coverage = j1Coverage(false);
        publication = j1Publication();
        firstListMap(coverage, "rows").put("candidateCaseIds", List.of(id(99)));
        assertJ1Inconsistent(coverage, publication);

        coverage = j1Coverage(false);
        publication = j1Publication();
        publication.put("coverageCandidateCaseIds", List.of(id(12), id(12)));
        assertJ1Inconsistent(coverage, publication);

        coverage = j1Coverage(false);
        rehashCoverage(coverage);
        publication = j1Publication();
        publication.put("coverageEvidenceHash", coverage.get("evidenceHash"));
        publication.put("coverageCandidateCaseIds", List.of(id(99)));
        assertJ1Inconsistent(coverage, publication);

        assertInvalidJ1Operation(operation -> operation.put("candidateCaseId", "bad"));
        assertInvalidJ1Operation(operation -> operation.remove("action"));
        assertInvalidJ1Operation(operation -> operation.put("action", "DELETE"));
        assertInvalidJ1Operation(operation -> operation.remove("targetTmsCaseId"));
        assertInvalidJ1Operation(operation -> operation.put("targetTmsCaseId", id(98)));
        assertInvalidJ1Operation(operation -> {
            operation.put("action", "UPDATE");
            operation.put("targetTmsCaseId", "");
        });

        coverage = j1Coverage(false);
        publication = j1Publication();
        Map<String, Object> duplicateOperation = new LinkedHashMap<>(
            firstListMap(publication, "changeOperations"));
        publication.put("changeOperations", List.of(
            firstListMap(publication, "changeOperations"), duplicateOperation));
        assertJ1Inconsistent(coverage, publication);

        coverage = j1Coverage(false);
        publication = j1Publication();
        publication.put("changeOperations", List.of());
        assertJ1Inconsistent(coverage, publication);

        assertInvalidJ1Binding(binding -> binding.put("candidateCaseId", "bad"));
        assertInvalidJ1Binding(binding -> binding.put("existingTmsCaseId", "bad"));
        assertInvalidJ1Binding(binding -> binding.put("existingTmsProjectId", "bad"));
        assertInvalidJ1Binding(binding -> binding.put("duplicateFindingEvidenceHash", "bad"));
        assertInvalidJ1Binding(binding -> binding.put("existingTmsCaseEvidenceHash", "bad"));
        assertInvalidJ1Binding(binding -> binding.put("candidateCaseId", id(99)));
        assertInvalidJ1Binding(binding -> binding.put("existingTmsCaseId", id(97)));

        coverage = j1Coverage(false);
        publication = j1SkipPublication();
        Map<String, Object> duplicateBinding = new LinkedHashMap<>(
            firstListMap(publication, "skippedDuplicateBindings"));
        publication.put("skippedDuplicateBindings", List.of(
            firstListMap(publication, "skippedDuplicateBindings"), duplicateBinding));
        assertJ1Inconsistent(coverage, publication);

        coverage = j1Coverage(false);
        publication = j1SkipPublication();
        publication.put("skippedDuplicateBindings", List.of());
        assertJ1Inconsistent(coverage, publication);

        assertInvalidJ1Confirmation(confirmation -> confirmation.put("candidateCaseId", "bad"));
        assertInvalidJ1Confirmation(confirmation -> confirmation.remove("action"));
        assertInvalidJ1Confirmation(confirmation -> confirmation.put("action", "SKIP_DUPLICATE"));
        assertInvalidJ1Confirmation(confirmation -> confirmation.put("candidateCaseId", id(99)));
        assertInvalidJ1Confirmation(confirmation -> confirmation.put("action", "UPDATE"));
        assertInvalidJ1Confirmation(confirmation -> confirmation.remove("remoteCaseId"));
        assertInvalidJ1Confirmation(confirmation -> confirmation.put("remoteCaseId", " "));

        coverage = j1Coverage(false);
        publication = j1Publication();
        Map<String, Object> duplicateConfirmation = new LinkedHashMap<>(
            firstListMap(object(publication, "receipt"), "publishedCases"));
        duplicateConfirmation.put("remoteCaseId", "TC-2");
        object(publication, "receipt").put("publishedCases", List.of(
            firstListMap(object(publication, "receipt"), "publishedCases"), duplicateConfirmation));
        assertJ1Inconsistent(coverage, publication);

        coverage = j1Coverage(false);
        publication = j1Publication();
        object(publication, "receipt").put("publishedCases", List.of());
        assertJ1Inconsistent(coverage, publication);
    }

    @Test
    void j2RequiresTheExactSelectedAndExecutedTestSetsAndTheirHashes() throws Exception {
        Map<String, Object> changedSelection = j2Plan("PASSED", 9_500, 8_000);
        firstListMap(object(object(changedSelection, "assessment"), "plan"), "selectedTests")
            .put("testId", "T-2");
        Map<String, com.fasterxml.jackson.databind.JsonNode> changedSetPair = pair(
            "j2.regression-plan", changedSelection,
            "j2.ci-run-receipt", j2CiReceipt());
        assertFinalized(JourneySource.J2_REGRESSION, "j2.regression-plan",
            changedSelection, changedSetPair, SignalState.UNKNOWN, false);

        Map<String, Object> changedHashReceipt = j2CiReceipt();
        nested(changedHashReceipt, "receipt", "binding", "selectedTestSetHash", OTHER_HASH);
        Map<String, com.fasterxml.jackson.databind.JsonNode> changedHashPair = pair(
            "j2.regression-plan", j2Plan("PASSED", 9_500, 8_000),
            "j2.ci-run-receipt", changedHashReceipt);
        assertFinalized(JourneySource.J2_REGRESSION, "j2.ci-run-receipt",
            changedHashReceipt, changedHashPair, SignalState.UNKNOWN, false);
    }

    @Test
    void j3AcceptsAnOlderFailedCommitOnlyThroughTheExactAnalysisRetestFixChain()
        throws Exception {
        Map<String, Object> root = j3RootCause();
        assertThat(nestedValue(root, "snapshot", "originalRun", "binding", "commitHash"))
            .isEqualTo(ORIGINAL_REVISION)
            .isNotEqualTo(REVISION);
        assertFinalizedPair(JourneySource.J3_DEFECT_RETEST,
            "j3.root-cause", root, "j3.retest-receipt", j3Retest());

        Map<String, Object> changedAnalysis = j3Retest();
        nested(changedAnalysis, "snapshot", "analysis", "analysisHash", OTHER_HASH);
        Map<String, com.fasterxml.jackson.databind.JsonNode> pair = pair(
            "j3.root-cause", j3RootCause(), "j3.retest-receipt", changedAnalysis);
        assertFinalized(JourneySource.J3_DEFECT_RETEST, "j3.retest-receipt",
            changedAnalysis, pair, SignalState.UNKNOWN, false);

        Map<String, Object> brokenFix = j3Retest();
        nested(brokenFix, "snapshot", "retestReceipt", "runReceipt", "binding",
            "commitHash", ORIGINAL_REVISION);
        assertAssessment(JourneySource.J3_DEFECT_RETEST, "j3.retest-receipt",
            brokenFix, SignalState.UNKNOWN, false);

        Map<String, Object> unprovenOriginal = j3RootCause();
        nested(unprovenOriginal, "snapshot", "originalRun", "binding", "commitHash", "main");
        assertAssessment(JourneySource.J3_DEFECT_RETEST, "j3.root-cause",
            unprovenOriginal, SignalState.UNKNOWN, false);
    }

    @Test
    void j5FailedScenarioCannotPassAndAllPlansResultsAndFilesMustMatch() throws Exception {
        Map<String, Object> failedScenario = j5Sandbox();
        firstListMap(object(failedScenario, "receipt"), "scenarioResults")
            .put("status", "FAILED");
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-sandbox-receipt",
            failedScenario, SignalState.FAIL, true);

        Map<String, Object> changedPlan = j5Sandbox();
        firstListMap(object(object(changedPlan, "snapshot"), "plan"), "scenarios")
            .put("scenarioId", "scenario-2");
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-sandbox-receipt",
            changedPlan, SignalState.UNKNOWN, true);

        Map<String, Object> changedFiles = j5Sandbox();
        firstListMap(object(object(object(changedFiles, "snapshot"), "sources"), "code"),
            "files").put("contentHash", OTHER_HASH);
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-sandbox-receipt",
            changedFiles, SignalState.UNKNOWN, true);

        Map<String, Object> changedFindings = j5Findings("PASSED", List.of());
        nested(changedFindings, "assessment", "planHash", OTHER_HASH);
        Map<String, com.fasterxml.jackson.databind.JsonNode> pair = pair(
            "j5.security-findings", changedFindings,
            "j5.security-sandbox-receipt", j5Sandbox());
        assertFinalized(JourneySource.J5_SECURITY, "j5.security-findings",
            changedFindings, pair, SignalState.UNKNOWN, false);
    }

    @Test
    void j4AcceptsOnlyAnExactV2DeploymentPairAndSafeArtifactReferences()
        throws Exception {
        Map<String, Object> legacy = j4BrowserArtifacts();
        legacy.put("schemaVersion", "j4-browser-artifacts-v1");
        assertAssessment(JourneySource.J4_EXPLORATORY_UI, "j4.browser-artifacts",
            legacy, SignalState.UNKNOWN, false);

        for (String unsafe : List.of(
            "https://example.test/screen.png",
            "artifact://sanitized/../secret",
            "artifact://sanitized/user@example.test/file",
            "artifact://sanitized/https://example.test/file")) {
            Map<String, Object> browser = j4BrowserArtifacts();
            firstListMap(browser, "artifacts").put("safeStorageRef", unsafe);
            assertAssessment(JourneySource.J4_EXPLORATORY_UI, "j4.browser-artifacts",
                browser, SignalState.UNKNOWN, false);
        }

        Map<String, Object> browser = j4BrowserArtifacts();
        Map<String, Object> foreignFindings = j4Findings("REJECTED", "HIGH");
        foreignFindings.put("deploymentEvidenceHash", OTHER_HASH);
        Map<String, com.fasterxml.jackson.databind.JsonNode> pair = pair(
            "j4.browser-artifacts", browser, "j4.findings", foreignFindings);
        assertFinalized(JourneySource.J4_EXPLORATORY_UI, "j4.browser-artifacts",
            browser, pair, SignalState.UNKNOWN, false);

        Map<String, Object> foreignRevision = j4Findings("REJECTED", "HIGH");
        foreignRevision.put("deploymentRevision", ORIGINAL_REVISION);
        Map<String, com.fasterxml.jackson.databind.JsonNode> revisionPair = pair(
            "j4.browser-artifacts", j4BrowserArtifacts(), "j4.findings", foreignRevision);
        assertFinalized(JourneySource.J4_EXPLORATORY_UI, "j4.findings",
            foreignRevision, revisionPair, SignalState.UNKNOWN, false);
    }

    @Test
    void j6RejectsFutureEventsAndImpossibleDocumentTimeOrder() throws Exception {
        Map<String, Object> futureIssuance = j6Cleanup();
        nested(futureIssuance, "issuedArtifact", "issued", "envelope", "createdAt",
            "2026-07-13T12:10:00Z");
        nested(futureIssuance, "issuedArtifact", "issued", "issuance", "issuedAt",
            "2026-07-13T12:10:00Z");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.cleanup-receipt",
            futureIssuance, SignalState.UNKNOWN, false);

        Map<String, Object> futureCleanup = j6Cleanup();
        nested(futureCleanup, "cleanup", "envelope", "createdAt", "2026-07-13T12:10:00Z");
        nested(futureCleanup, "cleanup", "cleanup", "cleanedAt", "2026-07-13T12:10:00Z");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.cleanup-receipt",
            futureCleanup, SignalState.UNKNOWN, false);

        Map<String, Object> expiredBeforeIssue = j6Cleanup();
        nested(expiredBeforeIssue, "issuedArtifact", "issued", "issuance", "expiresAt",
            "2026-07-13T09:59:59Z");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.cleanup-receipt",
            expiredBeforeIssue, SignalState.UNKNOWN, false);

        Map<String, Object> mismatchedDocumentTime = j6Cleanup();
        nested(mismatchedDocumentTime, "cleanup", "envelope", "createdAt",
            "2026-07-13T10:39:59Z");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.cleanup-receipt",
            mismatchedDocumentTime, SignalState.UNKNOWN, false);

        Map<String, Object> futureDecision = j6Decision();
        nested(futureDecision, "decision", "envelope", "createdAt", "2026-07-13T12:01:00Z");
        nested(futureDecision, "decision", "evaluatedAt", "2026-07-13T12:01:00Z");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.lifecycle-decision",
            futureDecision, SignalState.UNKNOWN, false);
    }

    @Test
    void everyJourneyContractFailsClosedAtItsSemanticBoundaries() throws Exception {
        Map<String, Object> coveragePlan = j1Coverage(false);
        object(coveragePlan, "plan").remove("planId");
        rehashCoverage(coveragePlan);
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.coverage-matrix",
            coveragePlan, SignalState.UNKNOWN, false);

        Map<String, Object> coverageTarget = j1Coverage(false);
        firstListMap(object(coverageTarget, "plan"), "coverageTargets").put("reason", " ");
        rehashCoverage(coverageTarget);
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.coverage-matrix",
            coverageTarget, SignalState.UNKNOWN, false);

        Map<String, Object> duplicateTarget = j1Coverage(false);
        Map<String, Object> target = firstListMap(object(duplicateTarget, "plan"), "coverageTargets");
        object(duplicateTarget, "plan").put("coverageTargets", List.of(target, new LinkedHashMap<>(target)));
        rehashCoverage(duplicateTarget);
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.coverage-matrix",
            duplicateTarget, SignalState.UNKNOWN, false);

        Map<String, Object> coverageRow = j1Coverage(false);
        firstListMap(coverageRow, "rows").put("referenceId", "");
        rehashCoverage(coverageRow);
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.coverage-matrix",
            coverageRow, SignalState.UNKNOWN, false);

        Map<String, Object> duplicateRow = j1Coverage(false);
        Map<String, Object> row = firstListMap(duplicateRow, "rows");
        duplicateRow.put("rows", List.of(row, new LinkedHashMap<>(row)));
        rehashCoverage(duplicateRow);
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.coverage-matrix",
            duplicateRow, SignalState.UNKNOWN, false);

        Map<String, Object> invalidCase = j1Coverage(false);
        firstListMap(invalidCase, "rows").put("candidateCaseIds", List.of("not-a-uuid"));
        rehashCoverage(invalidCase);
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.coverage-matrix",
            invalidCase, SignalState.UNKNOWN, false);

        Map<String, Object> publicationShape = j1Publication();
        publicationShape.remove("receipt");
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.tms-publish-receipt",
            publicationShape, SignalState.UNKNOWN, false);

        Map<String, Object> publicationOperation = j1Publication();
        firstListMap(publicationOperation, "changeOperations").put("action", "DELETE");
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.tms-publish-receipt",
            publicationOperation, SignalState.UNKNOWN, false);

        Map<String, Object> publicationSet = j1Publication();
        publicationSet.put("coverageCandidateCaseIds", List.of(id(12), id(99)));
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.tms-publish-receipt",
            publicationSet, SignalState.UNKNOWN, false);

        Map<String, Object> publicationBinding = j1Publication();
        publicationBinding.put("skippedDuplicateBindings", List.of(map(
            "candidateCaseId", id(12), "existingTmsCaseId", id(98),
            "existingTmsProjectId", UUID.randomUUID(),
            "duplicateFindingEvidenceHash", HASH, "existingTmsCaseEvidenceHash", HASH)));
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.tms-publish-receipt",
            publicationBinding, SignalState.UNKNOWN, false);

        Map<String, Object> publicationDuplicateSet = j1Publication();
        Map<String, Object> skipOperation = firstListMap(publicationDuplicateSet, "changeOperations");
        skipOperation.put("action", "SKIP_DUPLICATE");
        skipOperation.put("targetTmsCaseId", "TC-existing");
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.tms-publish-receipt",
            publicationDuplicateSet, SignalState.UNKNOWN, false);

        Map<String, Object> publicationReceipt = j1Publication();
        object(publicationReceipt, "receipt").put("confirmedAt", "not-an-instant");
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.tms-publish-receipt",
            publicationReceipt, SignalState.UNKNOWN, false);

        Map<String, Object> publicationConfirmation = j1Publication();
        firstListMap(object(publicationConfirmation, "receipt"), "publishedCases").put("remoteCaseId", "");
        assertAssessment(JourneySource.J1_REQUIREMENTS, "j1.tms-publish-receipt",
            publicationConfirmation, SignalState.UNKNOWN, false);

        Map<String, Object> j2Shape = j2Plan("PASSED", 9_500, 8_000);
        j2Shape.put("schemaVersion", "unknown");
        assertAssessment(JourneySource.J2_REGRESSION, "j2.regression-plan",
            j2Shape, SignalState.UNKNOWN, false);

        Map<String, Object> j2Fields = j2Plan("PASSED", 9_500, 8_000);
        object(j2Fields, "assessment").put("workspaceId", UUID.randomUUID());
        assertAssessment(JourneySource.J2_REGRESSION, "j2.regression-plan",
            j2Fields, SignalState.UNKNOWN, true);

        Map<String, Object> j2Conclusion = j2Plan("PASSED", 9_500, 8_000);
        object(object(j2Conclusion, "assessment"), "plan").put("selectedTests", List.of());
        assertAssessment(JourneySource.J2_REGRESSION, "j2.regression-plan",
            j2Conclusion, SignalState.UNKNOWN, true);

        assertAssessment(JourneySource.J2_REGRESSION, "j2.regression-plan",
            j2Plan("PASSED", 5_000, 5_000), SignalState.UNKNOWN, true);

        Map<String, Object> ciShape = j2CiReceipt();
        ciShape.put("schemaVersion", "unknown");
        assertAssessment(JourneySource.J2_REGRESSION, "j2.ci-run-receipt",
            ciShape, SignalState.UNKNOWN, false);

        Map<String, Object> ciContradiction = j2CiReceipt();
        object(ciContradiction, "receipt").put("exitCode", 1);
        assertAssessment(JourneySource.J2_REGRESSION, "j2.ci-run-receipt",
            ciContradiction, SignalState.UNKNOWN, true);

        Map<String, Object> ciFailure = j2CiReceipt();
        object(ciFailure, "receipt").put("outcome", "FAILED");
        object(ciFailure, "receipt").put("exitCode", 1);
        assertAssessment(JourneySource.J2_REGRESSION, "j2.ci-run-receipt",
            ciFailure, SignalState.FAIL, true);

        Map<String, Object> rootShape = j3RootCause();
        rootShape.put("schemaVersion", "unknown");
        assertAssessment(JourneySource.J3_DEFECT_RETEST, "j3.root-cause",
            rootShape, SignalState.UNKNOWN, false);

        Map<String, Object> rootPending = j3RootCause();
        nested(rootPending, "snapshot", "analysis", "status", "NOT_EVALUATED");
        assertAssessment(JourneySource.J3_DEFECT_RETEST, "j3.root-cause",
            rootPending, SignalState.UNKNOWN, false);

        Map<String, Object> rootConclusion = j3RootCause();
        nested(rootConclusion, "snapshot", "analysis", "rootCause", "cause", "UNKNOWN");
        assertAssessment(JourneySource.J3_DEFECT_RETEST, "j3.root-cause",
            rootConclusion, SignalState.UNKNOWN, false);

        Map<String, Object> retestShape = j3Retest();
        retestShape.put("schemaVersion", "unknown");
        assertAssessment(JourneySource.J3_DEFECT_RETEST, "j3.retest-receipt",
            retestShape, SignalState.UNKNOWN, false);

        Map<String, Object> retestFailure = j3Retest();
        nested(retestFailure, "snapshot", "stage", "RETEST_FAILED");
        nested(retestFailure, "snapshot", "retestReceipt", "status", "FAILED");
        nested(retestFailure, "snapshot", "retestReceipt", "runReceipt", "outcome", "FAILED");
        nested(retestFailure, "snapshot", "retestReceipt", "runReceipt", "exitCode", 1);
        assertAssessment(JourneySource.J3_DEFECT_RETEST, "j3.retest-receipt",
            retestFailure, SignalState.FAIL, true);

        Map<String, Object> retestContradiction = j3Retest();
        nested(retestContradiction, "snapshot", "stage", "RETEST_FAILED");
        assertAssessment(JourneySource.J3_DEFECT_RETEST, "j3.retest-receipt",
            retestContradiction, SignalState.UNKNOWN, true);

        Map<String, Object> browserClaim = j4BrowserArtifacts();
        firstListMap(browserClaim, "artifacts").put("byteSize", -1);
        assertAssessment(JourneySource.J4_EXPLORATORY_UI, "j4.browser-artifacts",
            browserClaim, SignalState.UNKNOWN, false);

        Map<String, Object> findingsShape = j4Findings("REJECTED", "HIGH");
        findingsShape.put("schemaVersion", "unknown");
        assertAssessment(JourneySource.J4_EXPLORATORY_UI, "j4.findings",
            findingsShape, SignalState.UNKNOWN, false);

        Map<String, Object> findingsBinding = j4Findings("REJECTED", "HIGH");
        nested(findingsBinding, "review", "claim", "scope", "workspaceId", UUID.randomUUID());
        assertAssessment(JourneySource.J4_EXPLORATORY_UI, "j4.findings",
            findingsBinding, SignalState.UNKNOWN, false);

        Map<String, Object> findingInvalid = j4Findings("REJECTED", "HIGH");
        firstListMap(object(findingInvalid, "findings"), "findings").put("severity", "UNKNOWN");
        assertAssessment(JourneySource.J4_EXPLORATORY_UI, "j4.findings",
            findingInvalid, SignalState.UNKNOWN, false);

        Map<String, Object> reviewInvalid = j4Findings("REJECTED", "HIGH");
        firstListMap(object(object(reviewInvalid, "review"), "claim"), "items").put("findingId", id(99));
        assertAssessment(JourneySource.J4_EXPLORATORY_UI, "j4.findings",
            reviewInvalid, SignalState.UNKNOWN, false);

        Map<String, Object> notReproduced = j4Findings("CONFIRMED", "HIGH");
        firstListMap(object(object(notReproduced, "review"), "claim"), "items")
            .put("reproducedByHuman", false);
        assertAssessment(JourneySource.J4_EXPLORATORY_UI, "j4.findings",
            notReproduced, SignalState.UNKNOWN, false);

        assertAssessment(JourneySource.J4_EXPLORATORY_UI, "j4.findings",
            j4Findings("NEEDS_MORE_EVIDENCE", "HIGH"), SignalState.UNKNOWN, false);

        Map<String, Object> securityShape = j5Findings("PASSED", List.of());
        securityShape.put("schemaVersion", "unknown");
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-findings",
            securityShape, SignalState.UNKNOWN, false);

        Map<String, Object> securityFields = j5Findings("PASSED", List.of());
        object(securityFields, "assessment").put("assessedAt", "invalid");
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-findings",
            securityFields, SignalState.UNKNOWN, false);

        Map<String, Object> securityCounts = j5Findings("PASSED", List.of());
        object(securityCounts, "assessment").put("coveredConfirmedCriticalRuleCount", 3);
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-findings",
            securityCounts, SignalState.UNKNOWN, false);

        assertAssessment(JourneySource.J5_SECURITY, "j5.security-findings",
            j5Findings("PASSED", List.of(map("certainty", "MAYBE", "severity", "HIGH"))),
            SignalState.UNKNOWN, false);
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-findings",
            j5Findings("NOT_EVALUATED", List.of()), SignalState.UNKNOWN, false);
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-findings",
            j5Findings("FAILED", List.of()), SignalState.UNKNOWN, false);
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-findings",
            j5Findings("PASSED", List.of(map("certainty", "CONFIRMED", "severity", "LOW"))),
            SignalState.WARN, false);

        Map<String, Object> sandboxShape = j5Sandbox();
        sandboxShape.put("schemaVersion", "unknown");
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-sandbox-receipt",
            sandboxShape, SignalState.UNKNOWN, false);

        Map<String, Object> sandboxBinding = j5Sandbox();
        nested(sandboxBinding, "snapshot", "scope", "tenantId", "foreign");
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-sandbox-receipt",
            sandboxBinding, SignalState.UNKNOWN, true);

        Map<String, Object> sandboxFailure = j5Sandbox();
        object(sandboxFailure, "receipt").put("outcome", "FAILED");
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-sandbox-receipt",
            sandboxFailure, SignalState.FAIL, true);

        Map<String, Object> sandboxIncomplete = j5Sandbox();
        object(sandboxIncomplete, "receipt").put("outcome", "PARTIAL");
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-sandbox-receipt",
            sandboxIncomplete, SignalState.UNKNOWN, true);

        Map<String, Object> sandboxResult = j5Sandbox();
        firstListMap(object(sandboxResult, "receipt"), "scenarioResults").put("status", "NOT_EVALUATED");
        assertAssessment(JourneySource.J5_SECURITY, "j5.security-sandbox-receipt",
            sandboxResult, SignalState.UNKNOWN, true);

        Map<String, Object> cleanupShape = j6Cleanup();
        cleanupShape.put("schemaVersion", "unknown");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.cleanup-receipt",
            cleanupShape, SignalState.UNKNOWN, false);

        Map<String, Object> decisionShape = j6Decision();
        decisionShape.put("schemaVersion", "unknown");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.lifecycle-decision",
            decisionShape, SignalState.UNKNOWN, false);

        Map<String, Object> decisionCleanup = j6Decision();
        object(decisionCleanup, "cleanupArtifact").put("schemaVersion", "unknown");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.lifecycle-decision",
            decisionCleanup, SignalState.UNKNOWN, false);

        Map<String, Object> decisionUnknown = j6Decision();
        nested(decisionUnknown, "decision", "status", "UNKNOWN");
        nested(decisionUnknown, "decision", "envelope", "state", "UNKNOWN");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.lifecycle-decision",
            decisionUnknown, SignalState.UNKNOWN, false);

        Map<String, Object> decisionBlockedContradiction = j6Decision();
        nested(decisionBlockedContradiction, "decision", "status", "BLOCKED");
        nested(decisionBlockedContradiction, "decision", "envelope", "state", "BLOCKED");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.lifecycle-decision",
            decisionBlockedContradiction, SignalState.UNKNOWN, false);

        Map<String, Object> decisionBlocked = j6Decision();
        nested(decisionBlocked, "decision", "status", "BLOCKED");
        nested(decisionBlocked, "decision", "envelope", "state", "BLOCKED");
        nested(decisionBlocked, "decision", "reasons", List.of("cleanup failed"));
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.lifecycle-decision",
            decisionBlocked, SignalState.FAIL, false);

        Map<String, Object> cleanupFailure = j6Cleanup();
        nested(cleanupFailure, "cleanup", "envelope", "state", "BLOCKED");
        nested(cleanupFailure, "cleanup", "envelope", "cleanupStatus", "FAILED");
        nested(cleanupFailure, "cleanup", "cleanup", "status", "FAILED");
        nested(cleanupFailure, "cleanup", "cleanup", "residualScanStatus", "FAILED");
        nested(cleanupFailure, "cleanup", "cleanupVerification", "verdict", "REJECTED");
        assertAssessment(JourneySource.J6_TEST_DATA, "j6.cleanup-receipt",
            cleanupFailure, SignalState.FAIL, false);
    }

    @Test
    void systematicallyRejectsMissingNullWrongTypeAndUnexpectedContractFields() throws Exception {
        List<ArtifactFixture> fixtures = List.of(
            new ArtifactFixture(JourneySource.J1_REQUIREMENTS,
                "j1.coverage-matrix", j1Coverage(false)),
            new ArtifactFixture(JourneySource.J1_REQUIREMENTS,
                "j1.tms-publish-receipt", j1Publication()),
            new ArtifactFixture(JourneySource.J2_REGRESSION,
                "j2.regression-plan", j2Plan("PASSED", 9_500, 8_000)),
            new ArtifactFixture(JourneySource.J2_REGRESSION,
                "j2.ci-run-receipt", j2CiReceipt()),
            new ArtifactFixture(JourneySource.J3_DEFECT_RETEST,
                "j3.root-cause", j3RootCause()),
            new ArtifactFixture(JourneySource.J3_DEFECT_RETEST,
                "j3.retest-receipt", j3Retest()),
            new ArtifactFixture(JourneySource.J4_EXPLORATORY_UI,
                "j4.browser-artifacts", j4BrowserArtifacts()),
            new ArtifactFixture(JourneySource.J4_EXPLORATORY_UI,
                "j4.findings", j4Findings("REJECTED", "HIGH")),
            new ArtifactFixture(JourneySource.J5_SECURITY,
                "j5.security-findings", j5Findings("PASSED", List.of())),
            new ArtifactFixture(JourneySource.J5_SECURITY,
                "j5.security-sandbox-receipt", j5Sandbox()),
            new ArtifactFixture(JourneySource.J6_TEST_DATA,
                "j6.cleanup-receipt", j6Cleanup()),
            new ArtifactFixture(JourneySource.J6_TEST_DATA,
                "j6.lifecycle-decision", j6Decision()));

        int assessments = 0;
        for (ArtifactFixture fixture : fixtures) {
            JsonNode original = mapper.valueToTree(fixture.value());
            ArtifactFixture companion = fixtures.stream()
                .filter(candidate -> candidate.source() == fixture.source()
                    && !candidate.artifactType().equals(fixture.artifactType()))
                .findFirst().orElseThrow();
            JsonNode companionValue = mapper.valueToTree(companion.value());

            List<FieldPath> fields = new ArrayList<>();
            List<String> objects = new ArrayList<>();
            collectContractPaths(original, "", fields, objects);
            for (FieldPath field : fields) {
                for (Mutation mutation : Mutation.values()) {
                    JsonNode changed = mutate(original, field, mutation);
                    refreshCoverageHash(fixture.artifactType(), changed);
                    assessMutation(fixture, changed);
                    registry.sourceArtifactsConsistent(fixture.source(), Map.of(
                        fixture.artifactType(), changed,
                        companion.artifactType(), companionValue));
                    assessments++;
                }
            }
            for (String pointer : objects) {
                JsonNode changed = original.deepCopy();
                JsonNode object = pointer.isEmpty() ? changed : changed.at(pointer);
                ((ObjectNode) object).put("__unexpectedContractField", true);
                refreshCoverageHash(fixture.artifactType(), changed);
                assessMutation(fixture, changed);
                registry.sourceArtifactsConsistent(fixture.source(), Map.of(
                    fixture.artifactType(), changed,
                    companion.artifactType(), companionValue));
                assessments++;
            }
        }
        assertThat(assessments).isGreaterThan(1_000);
    }

    private void assessMutation(ArtifactFixture fixture, JsonNode value) throws Exception {
        ReleaseEvidenceSelectionRegistry.ArtifactAssessment assessment = registry.assessArtifact(
            fixture.source(), fixture.artifactType(), mapper.writeValueAsString(map(
                "schemaVersion", "workspace-step-artifact-v1",
                "artifactType", fixture.artifactType(),
                "summary", "Systematic contract boundary check",
                "value", value)), scope, SESSION, AS_OF);
        assertThat(assessment.conclusionState()).isNotNull();
        assertThat(assessment.reasonCode()).isNotBlank();
    }

    private void refreshCoverageHash(String artifactType, JsonNode value) {
        if ("j1.coverage-matrix".equals(artifactType)
            && value instanceof ObjectNode object && object.has("evidenceHash")) {
            object.put("evidenceHash", registry.canonicalHashWithoutField(object, "evidenceHash"));
        }
    }

    private JsonNode mutate(JsonNode original, FieldPath field, Mutation mutation) {
        JsonNode changed = original.deepCopy();
        ObjectNode parent = (ObjectNode) (field.parentPointer().isEmpty()
            ? changed : changed.at(field.parentPointer()));
        JsonNode previous = parent.get(field.field());
        switch (mutation) {
            case REMOVE -> parent.remove(field.field());
            case NULL -> parent.set(field.field(), JsonNodeFactory.instance.nullNode());
            case WRONG_TYPE -> parent.set(field.field(), wrongType(previous));
        }
        return changed;
    }

    private JsonNode wrongType(JsonNode value) {
        if (value == null || value.isNull()) return JsonNodeFactory.instance.textNode("invalid");
        if (value.isTextual()) return JsonNodeFactory.instance.numberNode(7);
        if (value.isNumber() || value.isBoolean()) {
            return JsonNodeFactory.instance.textNode("invalid");
        }
        if (value.isArray()) return JsonNodeFactory.instance.objectNode();
        return JsonNodeFactory.instance.arrayNode();
    }

    private void collectContractPaths(
        JsonNode node,
        String pointer,
        List<FieldPath> fields,
        List<String> objects
    ) {
        if (node.isObject()) {
            objects.add(pointer);
            Iterator<Map.Entry<String, JsonNode>> iterator = node.fields();
            while (iterator.hasNext()) {
                Map.Entry<String, JsonNode> entry = iterator.next();
                fields.add(new FieldPath(pointer, entry.getKey()));
                collectContractPaths(entry.getValue(), pointer + "/" + escape(entry.getKey()),
                    fields, objects);
            }
        } else if (node.isArray()) {
            for (int index = 0; index < node.size(); index++) {
                collectContractPaths(node.get(index), pointer + "/" + index, fields, objects);
            }
        }
    }

    private String escape(String value) {
        return value.replace("~", "~0").replace("/", "~1");
    }

    private void rehashCoverage(Map<String, Object> coverage) {
        coverage.put("evidenceHash", registry.canonicalHashWithoutField(
            mapper.valueToTree(coverage), "evidenceHash"));
    }

    private void assertAssessment(
        JourneySource source,
        String artifactType,
        Map<String, Object> value,
        SignalState expectedState,
        boolean expectedRevision
    ) throws Exception {
        ReleaseEvidenceSelectionRegistry.ArtifactAssessment assessment = registry.assessArtifact(
            source, artifactType, wrapper(artifactType, value), scope, SESSION, AS_OF);
        assertThat(assessment.conclusionState())
            .as(artifactType + " -> " + assessment.reasonCode())
            .isEqualTo(expectedState);
        assertThat(assessment.revisionBound()).isEqualTo(expectedRevision);
    }

    private void assertFinalizedPair(
        JourneySource source,
        String firstType,
        Map<String, Object> firstValue,
        String secondType,
        Map<String, Object> secondValue
    ) throws Exception {
        Map<String, com.fasterxml.jackson.databind.JsonNode> values = pair(
            firstType, firstValue, secondType, secondValue);
        assertThat(registry.sourceArtifactsConsistent(source, values)).isTrue();
        assertFinalized(source, firstType, firstValue, values, SignalState.PASS, true);
        assertFinalized(source, secondType, secondValue, values, SignalState.PASS, true);
    }

    private void assertFinalized(
        JourneySource source,
        String artifactType,
        Map<String, Object> value,
        Map<String, com.fasterxml.jackson.databind.JsonNode> values,
        SignalState expectedState,
        boolean expectedRevision
    ) throws Exception {
        ReleaseEvidenceSelectionRegistry.ArtifactAssessment raw = registry.assessArtifact(
            source, artifactType, wrapper(artifactType, value), scope, SESSION, AS_OF);
        ReleaseEvidenceSelectionRegistry.ArtifactAssessment finalized =
            registry.finalizeSourceAssessment(source, artifactType, raw, values, scope);
        assertThat(finalized.conclusionState())
            .as(artifactType + " -> " + finalized.reasonCode())
            .isEqualTo(expectedState);
        assertThat(finalized.revisionBound()).isEqualTo(expectedRevision);
    }

    private Map<String, com.fasterxml.jackson.databind.JsonNode> pair(
        String firstType,
        Map<String, Object> firstValue,
        String secondType,
        Map<String, Object> secondValue
    ) {
        return Map.of(
            firstType, mapper.valueToTree(firstValue),
            secondType, mapper.valueToTree(secondValue));
    }

    private Map<String, Object> j1Coverage(boolean gap) {
        UUID requirement = id(11);
        Map<String, Object> target = map(
            "type", "ACCEPTANCE_CRITERION", "referenceId", "AC-1",
            "depth", "NORMAL", "reason", "Verified criterion");
        Map<String, Object> row = map(
            "targetType", "ACCEPTANCE_CRITERION", "referenceId", "AC-1",
            "candidateCaseIds", gap ? List.of() : List.of(id(12)));
        Map<String, Object> result = map(
            "schemaVersion", "j1-coverage-matrix-v2",
            "requirementId", requirement,
            "risks", List.of(),
            "plan", map(
                "planId", id(13), "requirementId", requirement,
                "coverageTargets", List.of(target), "assumptions", List.of(),
                "exclusions", List.of(), "strategy", "Exact coverage"),
            "rows", List.of(row),
            "evidenceHash", HASH);
        result.put("evidenceHash", registry.canonicalHashWithoutField(
            mapper.valueToTree(result), "evidenceHash"));
        return result;
    }

    private Map<String, Object> j1Publication() {
        return map(
            "schemaVersion", "j1-tms-publish-receipt-v2",
            "requirementId", id(11),
            "coverageEvidenceHash", j1Coverage(false).get("evidenceHash"),
            "coverageCandidateCaseIds", List.of(id(12)),
            "candidatesHash", HASH,
            "changeSetHash", OTHER_HASH,
            "reviewEvidenceHash", "1".repeat(64),
            "changeOperations", List.of(map(
                "candidateCaseId", id(12), "action", "CREATE",
                "targetTmsCaseId", "", "reason", "Create the covered case.")),
            "skippedDuplicateBindings", List.of(),
            "receipt", map(
                "receiptId", id(20), "publicationId", id(21), "journeyId", id(22),
                "changeSetId", id(23), "idempotencyKey", "publish-1", "requestHash", HASH,
                "serverId", "local-tms", "serverReceiptId", "receipt-1",
                "publishedCases", List.of(map(
                    "candidateCaseId", id(12), "action", "CREATE",
                    "remoteCaseId", "TC-1", "remoteRevision", "1")),
            "confirmedAt", "2026-07-13T10:00:00Z"));
    }

    private Map<String, Object> j1SkipPublication() {
        Map<String, Object> publication = j1Publication();
        Map<String, Object> operation = firstListMap(publication, "changeOperations");
        operation.put("action", "SKIP_DUPLICATE");
        operation.put("targetTmsCaseId", id(98));
        publication.put("skippedDuplicateBindings", List.of(map(
            "candidateCaseId", id(12),
            "existingTmsCaseId", id(98),
            "existingTmsProjectId", PROJECT,
            "duplicateFindingEvidenceHash", HASH,
            "existingTmsCaseEvidenceHash", OTHER_HASH)));
        object(publication, "receipt").put("publishedCases", List.of());
        return publication;
    }

    private void assertInvalidJ1Operation(java.util.function.Consumer<Map<String, Object>> mutation) {
        Map<String, Object> coverage = j1Coverage(false);
        Map<String, Object> publication = j1Publication();
        mutation.accept(firstListMap(publication, "changeOperations"));
        assertJ1Inconsistent(coverage, publication);
    }

    private void assertInvalidJ1Binding(java.util.function.Consumer<Map<String, Object>> mutation) {
        Map<String, Object> coverage = j1Coverage(false);
        Map<String, Object> publication = j1SkipPublication();
        mutation.accept(firstListMap(publication, "skippedDuplicateBindings"));
        assertJ1Inconsistent(coverage, publication);
    }

    private void assertInvalidJ1Confirmation(java.util.function.Consumer<Map<String, Object>> mutation) {
        Map<String, Object> coverage = j1Coverage(false);
        Map<String, Object> publication = j1Publication();
        mutation.accept(firstListMap(object(publication, "receipt"), "publishedCases"));
        assertJ1Inconsistent(coverage, publication);
    }

    private void assertJ1Consistent(Map<String, Object> coverage, Map<String, Object> publication) {
        assertThat(registry.sourceArtifactsConsistent(
            JourneySource.J1_REQUIREMENTS,
            pair("j1.coverage-matrix", coverage, "j1.tms-publish-receipt", publication)))
            .isTrue();
    }

    private void assertJ1Inconsistent(Map<String, Object> coverage, Map<String, Object> publication) {
        assertThat(registry.sourceArtifactsConsistent(
            JourneySource.J1_REQUIREMENTS,
            pair("j1.coverage-matrix", coverage, "j1.tms-publish-receipt", publication)))
            .isFalse();
    }

    private Map<String, Object> j2Plan(String evaluationStatus, int recall, int precision) {
        return map(
            "schemaVersion", "j2-regression-plan-v1",
            "assessment", map(
                "journeyId", id(30),
                "workspaceId", WORKSPACE,
                "assessmentHash", "1".repeat(64),
                "diff", map(
                    "snapshotHash", "2".repeat(64),
                    "base", map("commitHash", ORIGINAL_REVISION),
                    "head", map("commitHash", REVISION)),
                "impact", map("impactHash", "3".repeat(64)),
                "affectedTests", map("testSetHash", "4".repeat(64)),
                "plan", map(
                    "diffSnapshotHash", "2".repeat(64),
                    "impactHash", "3".repeat(64),
                    "affectedTestSetHash", "4".repeat(64),
                    "selectedTestSetHash", "5".repeat(64),
                    "planHash", "6".repeat(64),
                    "status", "READY", "selectedTests", List.of(map("testId", "T-1"))),
                "evaluation", map(
                    "status", evaluationStatus,
                    "evaluationHash", "7".repeat(64),
                    "recall", map("evaluated", true, "basisPoints", recall),
                    "precision", map("evaluated", true, "basisPoints", precision),
                    "targetRecallBasisPoints", 9_000,
                    "targetPrecisionBasisPoints", 7_000)));
    }

    private Map<String, Object> j2CiReceipt() {
        return map(
            "schemaVersion", "j2-ci-run-receipt-v1",
            "receipt", map(
                "receiptId", id(31), "journeyId", id(30),
                "handle", map("requestBindingHash", "8".repeat(64)),
                "binding", map(
                    "workspaceId", WORKSPACE,
                    "diffSnapshotHash", "2".repeat(64),
                    "baseCommit", ORIGINAL_REVISION, "headCommit", REVISION,
                    "assessmentHash", "1".repeat(64),
                    "regressionPlanHash", "6".repeat(64),
                    "selectedTestSetHash", "5".repeat(64),
                    "approvalTargetHash", "9".repeat(64),
                    "approvalHash", "a".repeat(64),
                    "ciConfigurationHash", "b".repeat(64),
                    "bindingHash", "8".repeat(64)),
                "outcome", "SUCCEEDED", "exitCode", 0,
                "resultDigest", "c".repeat(64), "receiptHash", "d".repeat(64),
                "executedTestIds", List.of("T-1")));
    }

    private Map<String, Object> j3RootCause() {
        return map(
            "schemaVersion", "j3-root-cause-snapshot-v1",
            "snapshot", map(
                "journeyId", id(32),
                "scope", tenantProjectWorkspace(),
                "stage", "ANALYZED", "snapshotHash", "1".repeat(64),
                "originalRun", map(
                    "receiptHash", "2".repeat(64),
                    "binding", map("commitHash", ORIGINAL_REVISION)),
                "analysis", map(
                    "analysisHash", "3".repeat(64),
                    "originalRunReceiptHash", "2".repeat(64),
                    "status", "READY",
                    "rootCause", map(
                        "status", "ESTABLISHED", "cause", "PRODUCT_CODE",
                        "confidenceBasisPoints", 9_000))));
    }

    private Map<String, Object> j3Retest() {
        @SuppressWarnings("unchecked")
        Map<String, Object> root = (Map<String, Object>) j3RootCause().get("snapshot");
        return map(
            "schemaVersion", "j3-retest-receipt-snapshot-v1",
            "snapshot", map(
                "journeyId", root.get("journeyId"),
                "scope", tenantProjectWorkspace(), "stage", "RETEST_PASSED",
                "snapshotHash", "4".repeat(64),
                "originalRun", root.get("originalRun"),
                "analysis", root.get("analysis"),
                "defectReceipt", map("receiptHash", "5".repeat(64)),
                "retestReceipt", map(
                    "status", "PASSED", "fixedCommitHash", REVISION,
                    "defectReceiptHash", "5".repeat(64),
                    "receiptHash", "6".repeat(64),
                    "runReceipt", map(
                        "receiptHash", "7".repeat(64),
                        "binding", map(
                            "commitHash", REVISION, "sourceHash", "5".repeat(64)),
                        "outcome", "PASSED", "exitCode", 0))));
    }

    private Map<String, Object> j4BrowserArtifacts() {
        return map(
            "schemaVersion", "j4-browser-artifacts-v2",
            "deploymentRevision", REVISION,
            "deploymentEvidenceHash", "4".repeat(64),
            "runHash", HASH,
            "traceHash", OTHER_HASH,
            "artifacts", List.of(map(
                "artifactId", id(40), "kind", "SCREENSHOT",
                "safeStorageRef", "artifact://sanitized/screenshot-1",
                "sourceHash", HASH, "safeContentHash", HASH, "byteSize", 100,
                "sanitizationStatus", "CLEAN", "scannerReceiptHash", OTHER_HASH,
                "capturedAt", "2026-07-13T10:00:00Z")));
    }

    private Map<String, Object> j4Findings(String verdict, String severity) {
        UUID packageId = id(41);
        UUID runId = id(42);
        UUID findingId = id(43);
        UUID journeyId = id(44);
        return map(
            "schemaVersion", "j4-reviewed-findings-v2",
            "deploymentRevision", REVISION,
            "deploymentEvidenceHash", "4".repeat(64),
            "findings", map(
                "packageId", packageId, "journeyId", journeyId,
                "runId", runId, "packageHash", HASH,
                "runHash", HASH, "traceHash", OTHER_HASH, "state", "REVIEW_REQUIRED",
                "scope", workspaceTaskScope(),
                "findings", List.of(map(
                    "findingId", findingId, "severity", severity,
                    "title", sanitizedText("Finding title"),
                    "observed", sanitizedText("Observed state"),
                    "expected", sanitizedText("Expected state"),
                    "reproductionActionIds", List.of(id(45)),
                    "evidenceArtifactIds", List.of(id(40)))),
                "createdAt", "2026-07-13T10:00:00Z",
                "idempotencyKey", "j4-package-1"),
            "review", map(
                "claim", map(
                    "reviewId", id(46),
                    "packageId", packageId, "journeyId", journeyId,
                    "runId", runId, "packageHash", HASH,
                    "runHash", HASH, "scope", workspaceTaskScope(),
                    "reviewerSubject", "qa-lead-j4",
                    "items", List.of(map(
                        "findingId", findingId, "verdict", verdict,
                        "reproducedByHuman", "CONFIRMED".equals(verdict),
                        "note", sanitizedText("Human review note"))),
                    "reviewedAt", "2026-07-13T10:01:00Z",
                    "serverReceiptId", "j4-review-1",
                    "serverReceiptHash", "5".repeat(64)),
                "verifierId", "j4-human-review-verifier-v1",
                "verifiedAt", "2026-07-13T10:02:00Z",
                "reviewHash", "6".repeat(64),
                "idempotencyKey", "j4-reviewed-1"));
    }

    private Map<String, Object> sanitizedText(String value) {
        return map(
            "value", value,
            "status", "CLEAN",
            "scannerReceiptHash", "7".repeat(64));
    }

    private Map<String, Object> j5Findings(String status, List<Map<String, Object>> findings) {
        return map(
            "schemaVersion", "j5-security-findings-v1",
            "assessment", map(
                "planHash", "1".repeat(64),
                "executionReceiptHash", "2".repeat(64),
                "assessmentHash", "3".repeat(64),
                "assessedAt", "2026-07-13T10:30:00Z",
                "status", status,
                "confirmedCriticalRuleCount", 2,
                "coveredConfirmedCriticalRuleCount", 2,
                "executedScenarioCount", 1,
                "plannedScenarioCount", 1,
                "findings", findings,
                "uncoveredRuleIds", List.of()));
    }

    private Map<String, Object> j5Sandbox() {
        Map<String, Object> receipt = map(
            "receiptHash", "2".repeat(64),
            "resultDigest", "4".repeat(64),
            "binding", map(
                "bindingHash", "5".repeat(64),
                "sourceBundleHash", "6".repeat(64),
                "planHash", "1".repeat(64),
                "scenarioSetHash", "7".repeat(64)),
            "outcome", "COMPLETE",
            "executedScenarioIds", List.of("scenario-1"),
            "scenarioResults", List.of(map("scenarioId", "scenario-1", "status", "PASSED")),
            "sastReport", map(
                "status", "COMPLETE",
                "analyzedFileHashes", List.of("8".repeat(64), "9".repeat(64))));
        @SuppressWarnings("unchecked")
        Map<String, Object> assessment = (Map<String, Object>) j5Findings(
            "PASSED", List.of()).get("assessment");
        return map(
            "schemaVersion", "j5-sandbox-receipt-v1",
            "snapshot", map(
                "scope", tenantProjectWorkspace(), "stage", "EXECUTED",
                "snapshotHash", "a".repeat(64),
                "sources", map(
                    "bundleHash", "6".repeat(64),
                    "code", map(
                        "commitHash", REVISION,
                        "snapshotHash", "b".repeat(64),
                        "files", List.of(
                            map("contentHash", "8".repeat(64)),
                            map("contentHash", "9".repeat(64))))),
                "plan", map(
                    "planHash", "1".repeat(64),
                    "scenarios", List.of(map("scenarioId", "scenario-1"))),
                "executionReceipt", receipt,
                "assessment", assessment),
            "receipt", receipt);
    }

    private Map<String, Object> j6Cleanup() {
        Map<String, Object> issuedEnvelope = map(
            "documentId", id(61), "lifecycleHash", "1".repeat(64),
            "scope", j6Scope(), "kind", "ISSUANCE", "state", "ISSUED",
            "retentionExpiresAt", "2026-07-13T11:00:00Z",
            "createdAt", "2026-07-13T10:00:00Z");
        Map<String, Object> issued = map(
            "envelope", issuedEnvelope,
            "datasetId", id(62),
            "manifestHash", "2".repeat(64),
            "contentHash", "3".repeat(64),
            "storageHandleHash", "4".repeat(64),
            "issuance", map(
                "status", "PASSED", "issuedAt", "2026-07-13T10:00:00Z",
                "expiresAt", "2026-07-13T10:50:00Z"),
            "issuanceVerification", map(
                "kind", "ISSUANCE", "verdict", "VERIFIED",
                "verifiedAt", "2026-07-13T10:01:00Z",
                "expiresAt", "2026-07-13T11:30:00Z"));
        return map(
            "schemaVersion", "j6-cleanup-receipt-v1",
            "issuedArtifact", map(
                "schemaVersion", "j6-issuance-receipt-v1",
                "provisionArtifact", map(), "issued", issued),
            "cleanup", map(
                "envelope", map(
                    "documentId", id(60), "lifecycleHash", HASH,
                    "scope", j6Scope(), "kind", "CLEANUP", "state", "CLEANED",
                    "retentionExpiresAt", "2026-07-13T11:00:00Z",
                    "createdAt", "2026-07-13T10:40:00Z",
                    "privacyStatus", "PASSED", "constraintsStatus", "PASSED",
                    "qualityStatus", "PASSED", "cleanupStatus", "DELETED",
                    "evidenceReceiptHash", OTHER_HASH),
                "datasetId", id(62),
                "issuanceDocumentId", id(61),
                "issuanceHash", "1".repeat(64),
                "manifestHash", "2".repeat(64),
                "contentHash", "3".repeat(64),
                "storageHandleHash", "4".repeat(64),
                "cleanup", map(
                    "datasetId", id(62),
                    "manifestHash", "2".repeat(64),
                    "contentHash", "3".repeat(64),
                    "storageHandleHash", "4".repeat(64),
                    "status", "DELETED", "residualScanStatus", "PASSED",
                    "deletedObjectCount", 1,
                    "cleanedAt", "2026-07-13T10:40:00Z"),
                "cleanupVerification", map(
                    "kind", "CLEANUP", "verdict", "VERIFIED", "receiptHash", OTHER_HASH,
                    "verifiedAt", "2026-07-13T10:41:00Z",
                    "expiresAt", "2026-07-13T12:30:00Z")));
    }

    private Map<String, Object> j6Decision() {
        Map<String, Object> cleanup = j6Cleanup();
        return map(
            "schemaVersion", "j6-lifecycle-decision-v1",
            "cleanupArtifact", cleanup,
            "decision", map(
                "envelope", map(
                    "scope", j6Scope(), "kind", "DECISION", "state", "SUCCEEDED",
                    "cleanupStatus", "DELETED", "previousHash", HASH,
                    "retentionExpiresAt", "2026-07-13T11:00:00Z",
                    "createdAt", "2026-07-13T10:50:00Z"),
                "status", "SUCCEEDED", "reasons", List.of(),
                "latestDocumentId", id(60), "latestDocumentHash", HASH,
                "evaluatedAt", "2026-07-13T10:50:00Z"));
    }

    private Map<String, Object> tenantProjectWorkspace() {
        return map(
            "tenantId", scope.tenantId(), "projectId", PROJECT.toString(),
            "workspaceId", WORKSPACE);
    }

    private Map<String, Object> workspaceTaskScope() {
        return map("workspaceId", WORKSPACE, "taskBoardId", BOARD, "taskId", TASK);
    }

    private Map<String, Object> j6Scope() {
        return map(
            "workspaceId", WORKSPACE, "taskBoardId", BOARD, "taskId", TASK,
            "tenantId", scope.tenantId(), "projectId", PROJECT, "sessionId", SESSION);
    }

    private String wrapper(String artifactType, Map<String, Object> value) throws Exception {
        return mapper.writeValueAsString(map(
            "schemaVersion", "workspace-step-artifact-v1",
            "artifactType", artifactType,
            "summary", "Verified production artifact",
            "value", value));
    }

    @SuppressWarnings("unchecked")
    private void nested(Map<String, Object> root, Object... pathAndValue) {
        Map<String, Object> current = root;
        for (int index = 0; index < pathAndValue.length - 2; index++) {
            current = (Map<String, Object>) current.get((String) pathAndValue[index]);
        }
        current.put((String) pathAndValue[pathAndValue.length - 2],
            pathAndValue[pathAndValue.length - 1]);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> object(Map<String, Object> root, String field) {
        return (Map<String, Object>) root.get(field);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> firstListMap(Map<String, Object> root, String field) {
        return ((List<Map<String, Object>>) root.get(field)).getFirst();
    }

    @SuppressWarnings("unchecked")
    private Object nestedValue(Map<String, Object> root, String... path) {
        Object current = root;
        for (String field : path) {
            current = ((Map<String, Object>) current).get(field);
        }
        return current;
    }

    private Map<String, Object> map(Object... entries) {
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            result.put((String) entries[index], entries[index + 1]);
        }
        return result;
    }

    private UUID id(long suffix) {
        return new UUID(0x2000000000000000L, suffix);
    }

    private enum Mutation {
        REMOVE,
        NULL,
        WRONG_TYPE
    }

    private record ArtifactFixture(
        JourneySource source,
        String artifactType,
        Map<String, Object> value
    ) {
    }

    private record FieldPath(String parentPointer, String field) {
    }
}
