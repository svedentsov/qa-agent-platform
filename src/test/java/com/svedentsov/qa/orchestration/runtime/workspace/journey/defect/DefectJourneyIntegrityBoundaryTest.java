package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DefectJourneyIntegrityBoundaryTest {

    private static final String OTHER_HASH = "f".repeat(64);

    @Test
    void stageShapeExhaustivelyAcceptsOnlyTheDocumentedArtifactCombination() {
        for (JourneyStage stage : JourneyStage.values()) {
            for (int mask = 0; mask < 32; mask++) {
                boolean reproduction = (mask & 1) != 0;
                boolean draft = (mask & 2) != 0;
                boolean approval = (mask & 4) != 0;
                boolean defect = (mask & 8) != 0;
                boolean retest = (mask & 16) != 0;
                JourneySnapshot snapshot = mock(JourneySnapshot.class);
                when(snapshot.stage()).thenReturn(stage);
                when(snapshot.reproduction()).thenReturn(reproduction
                        ? Optional.of(mock(ReproductionReceipt.class)) : Optional.empty());
                when(snapshot.defectDraft()).thenReturn(draft
                        ? Optional.of(mock(DefectDraft.class)) : Optional.empty());
                when(snapshot.approval()).thenReturn(approval
                        ? Optional.of(mock(DefectApproval.class)) : Optional.empty());
                when(snapshot.defectReceipt()).thenReturn(defect
                        ? Optional.of(mock(VerifiedDefectReceipt.class)) : Optional.empty());
                when(snapshot.retestReceipt()).thenReturn(retest
                        ? Optional.of(mock(RetestReceipt.class)) : Optional.empty());

                boolean valid = switch (stage) {
                    case ANALYZED -> !reproduction && !draft && !approval && !defect && !retest;
                    case REPRODUCTION_FAILED, REPRODUCED -> reproduction
                            && !draft && !approval && !defect && !retest;
                    case DEFECT_APPROVED, DEFECT_REJECTED -> reproduction
                            && draft && approval && !defect && !retest;
                    case DEFECT_CREATED -> reproduction && draft && approval && defect && !retest;
                    case RETEST_FAILED, RETEST_PASSED -> reproduction
                            && draft && approval && defect && retest;
                };
                if (valid) {
                    assertThatCode(() -> invokeStageShape(snapshot)).doesNotThrowAnyException();
                } else {
                    assertThatThrownBy(() -> invokeStageShape(snapshot))
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessageContaining("J3_STAGE_ARTIFACT_SHAPE_INVALID");
                }
            }
        }
    }

    @Test
    void runReceiptRejectsEveryBindingScopeEvidenceObservationAndOutcomeMutation() {
        DataScope scope = DefectJourneyTestFixtures.SCOPE;
        VerifiedRunReceipt receipt = DefectJourneyTestFixtures.originalReceipt();
        assertThatCode(() -> DefectJourneyIntegrity.requireRunReceipt(scope, receipt))
                .doesNotThrowAnyException();

        RunBinding binding = receipt.binding();
        for (RunBinding changed : List.of(
                binding(binding, OTHER_HASH, binding.selectedTestSetHash(), true),
                binding(binding, binding.scopeHash(), OTHER_HASH, true),
                binding(binding, binding.scopeHash(), binding.selectedTestSetHash(), false))) {
            rejectedReceipt(scope, receipt(receipt, changed, receipt.executedTestIds(),
                    receipt.observations(), receipt.outcome(), receipt.exitCode(), receipt.evidence(), true),
                    "RUN_RECEIPT_HASH_OR_SCOPE_INVALID");
        }
        rejectedReceipt(scope, receipt(receipt, receipt.binding(), receipt.executedTestIds(),
                receipt.observations(), receipt.outcome(), receipt.exitCode(), receipt.evidence(), false),
                "RUN_RECEIPT_HASH_OR_SCOPE_INVALID");

        EvidenceRef official = receipt.evidence().getFirst();
        for (EvidenceRef changed : List.of(
                evidence(official, OTHER_HASH, official.kind(), official.contentHash(),
                        official.integrity(), official.observedAt()),
                evidence(official, official.scopeHash(), EvidenceKind.TEST_HISTORY,
                        official.contentHash(), official.integrity(), official.observedAt()),
                evidence(official, official.scopeHash(), official.kind(), OTHER_HASH,
                        official.integrity(), official.observedAt()),
                evidence(official, official.scopeHash(), official.kind(), official.contentHash(),
                        EvidenceIntegrity.UNVERIFIED, official.observedAt()),
                evidence(official, official.scopeHash(), official.kind(), official.contentHash(),
                        official.integrity(), receipt.finishedAt().minusSeconds(1)))) {
            String code = changed.scopeHash().equals(scope.scopeHash())
                    ? "RUN_RECEIPT_OFFICIAL_EVIDENCE_MISSING" : "RUN_RECEIPT_SCOPE_LEAK";
            rejectedReceipt(scope, receipt(receipt, receipt.binding(), receipt.executedTestIds(),
                    receipt.observations(), receipt.outcome(), receipt.exitCode(), List.of(changed), true),
                    code);
        }

        TestObservation failure = receipt.observations().getFirst();
        TestObservation scopeLeak = observation(failure, failure.testId(), failure.outcome(),
                List.of(evidence(failure.evidence().getFirst(), OTHER_HASH,
                        failure.evidence().getFirst().kind(), failure.evidence().getFirst().contentHash(),
                        failure.evidence().getFirst().integrity(),
                        failure.evidence().getFirst().observedAt())));
        rejectedReceipt(scope, receipt(receipt, receipt.binding(), receipt.executedTestIds(),
                replaceObservation(receipt.observations(), scopeLeak), receipt.outcome(),
                receipt.exitCode(), receipt.evidence(), true), "RUN_RECEIPT_SCOPE_LEAK");

        TestObservation outside = observation(failure, "test:outside", failure.outcome(),
                failure.evidence());
        rejectedReceipt(scope, receipt(receipt, receipt.binding(), receipt.executedTestIds(),
                replaceObservation(receipt.observations(), outside), receipt.outcome(),
                receipt.exitCode(), receipt.evidence(), true), "RUN_OBSERVATION_OUTSIDE_SCOPE");

        TestObservation noFailureEvidence = observation(failure, failure.testId(), failure.outcome(),
                List.of());
        rejectedReceipt(scope, receipt(receipt, receipt.binding(), receipt.executedTestIds(),
                replaceObservation(receipt.observations(), noFailureEvidence), receipt.outcome(),
                receipt.exitCode(), receipt.evidence(), true), "RUN_FAILURE_EVIDENCE_MISSING");

        List<TestObservation> incomplete = receipt.observations().stream()
                .filter(item -> !item.testId().equals(DefectJourneyTestFixtures.HEALTH_TEST)).toList();
        rejectedReceipt(scope, receipt(receipt, receipt.binding(), receipt.executedTestIds(), incomplete,
                receipt.outcome(), receipt.exitCode(), receipt.evidence(), true),
                "RUN_OBSERVATIONS_INCOMPLETE");

        rejectedReceipt(scope, receipt(receipt, receipt.binding(), receipt.executedTestIds(),
                receipt.observations(), RunOutcome.PASSED, 0, receipt.evidence(), true),
                "RUN_RECEIPT_OUTCOME_INVALID");
        List<TestObservation> passed = List.of(
                DefectJourneyTestFixtures.passedObservation(DefectJourneyTestFixtures.ORDERS_TEST,
                        "boundary-pass-orders", 1, receipt.finishedAt()),
                DefectJourneyTestFixtures.passedObservation(DefectJourneyTestFixtures.HEALTH_TEST,
                        "boundary-pass-health", 1, receipt.finishedAt()));
        rejectedReceipt(scope, receipt(receipt, receipt.binding(), receipt.executedTestIds(), passed,
                RunOutcome.FAILED, 1, receipt.evidence(), true), "RUN_RECEIPT_OUTCOME_INVALID");
    }

    @Test
    void analysisRejectsEveryHistoryClusterRootCauseRecipeAndReadyEvidenceMutation() {
        JourneySnapshot snapshot = DefectJourneyTestFixtures.analyzedSnapshot();
        VerifiedRunReceipt original = snapshot.originalRun();
        AnalysisBundle analysis = snapshot.analysis();
        assertThatCode(() -> DefectJourneyIntegrity.requireAnalysis(snapshot.scope(), original, analysis))
                .doesNotThrowAnyException();

        rejectedAnalysis(snapshot, analysis(analysis, OTHER_HASH, analysis.history(),
                analysis.clusters(), analysis.rootCause(), analysis.recipe(), true),
                "ANALYSIS_HASH_INVALID");
        rejectedAnalysis(snapshot, analysis(analysis, analysis.originalRunReceiptHash(),
                analysis.history(), analysis.clusters(), analysis.rootCause(), analysis.recipe(), false),
                "ANALYSIS_HASH_INVALID");

        FlakinessProfile profile = analysis.history().getFirst();
        for (FlakinessProfile changed : List.of(
                profile(profile, OTHER_HASH, profile.testId(), profile.evidence(), true),
                profile(profile, profile.scopeHash(), "test:outside", profile.evidence(), true),
                profile(profile, profile.scopeHash(), profile.testId(), profile.evidence(), false),
                profile(profile, profile.scopeHash(), profile.testId(), List.of(evidence(
                        profile.evidence().getFirst(), OTHER_HASH, profile.evidence().getFirst().kind(),
                        profile.evidence().getFirst().contentHash(),
                        profile.evidence().getFirst().integrity(),
                        profile.evidence().getFirst().observedAt())), true))) {
            rejectedAnalysis(snapshot, analysis(analysis, analysis.originalRunReceiptHash(),
                    List.of(changed), analysis.clusters(), analysis.rootCause(), analysis.recipe(), true),
                    "TEST_HISTORY_BINDING_INVALID");
        }

        FailureCluster cluster = analysis.clusters().getFirst();
        rejectedAnalysis(snapshot, analysis(analysis, analysis.originalRunReceiptHash(),
                analysis.history(), List.of(cluster(cluster, cluster.observationIds(), false)),
                analysis.rootCause(), analysis.recipe(), true), "FAILURE_CLUSTER_HASH_INVALID");
        rejectedAnalysis(snapshot, analysis(analysis, analysis.originalRunReceiptHash(),
                analysis.history(), List.of(cluster(cluster, List.of(UUID.randomUUID()), true)),
                analysis.rootCause(), analysis.recipe(), true), "FAILURE_CLUSTER_OBSERVATION_INVALID");

        RootCauseAssessment cause = analysis.rootCause().orElseThrow();
        for (RootCauseAssessment changed : List.of(
                cause(cause, OTHER_HASH, cause.originalRunReceiptHash(), cause.clusterHashes(),
                        cause.evidence(), cause.assessedAt(), true),
                cause(cause, cause.scopeHash(), OTHER_HASH, cause.clusterHashes(), cause.evidence(),
                        cause.assessedAt(), true),
                cause(cause, cause.scopeHash(), cause.originalRunReceiptHash(), List.of(OTHER_HASH),
                        cause.evidence(), cause.assessedAt(), true),
                cause(cause, cause.scopeHash(), cause.originalRunReceiptHash(), cause.clusterHashes(),
                        cause.evidence(), cause.assessedAt(), false),
                cause(cause, cause.scopeHash(), cause.originalRunReceiptHash(), cause.clusterHashes(),
                        cause.evidence(), original.verifiedAt().minusSeconds(1), true),
                cause(cause, cause.scopeHash(), cause.originalRunReceiptHash(), cause.clusterHashes(),
                        List.of(evidence(cause.evidence().getFirst(), OTHER_HASH,
                                cause.evidence().getFirst().kind(),
                                cause.evidence().getFirst().contentHash(),
                                cause.evidence().getFirst().integrity(),
                                cause.evidence().getFirst().observedAt())), cause.assessedAt(), true))) {
            rejectedAnalysis(snapshot, analysis(analysis, analysis.originalRunReceiptHash(),
                    analysis.history(), analysis.clusters(), Optional.of(changed), analysis.recipe(), true),
                    "ROOT_CAUSE_BINDING_INVALID");
        }
        RootCauseAssessment lateEvidence = cause(cause, cause.scopeHash(),
                cause.originalRunReceiptHash(), cause.clusterHashes(), List.of(evidence(
                        cause.evidence().getFirst(), cause.scopeHash(), cause.evidence().getFirst().kind(),
                        cause.evidence().getFirst().contentHash(), cause.evidence().getFirst().integrity(),
                        cause.assessedAt().plusSeconds(1))), cause.assessedAt(), true);
        rejectedAnalysis(snapshot, analysis(analysis, analysis.originalRunReceiptHash(),
                analysis.history(), analysis.clusters(), Optional.of(lateEvidence), analysis.recipe(), true),
                "ROOT_CAUSE_EVIDENCE_TIME_INVALID");

        ReproductionRecipe recipe = analysis.recipe().orElseThrow();
        for (ReproductionRecipe changed : List.of(
                recipe(recipe, OTHER_HASH, recipe.originalRunReceiptHash(),
                        recipe.rootCauseAssessmentHash(), recipe.targetTestIds(), recipe.evidence(),
                        recipe.createdAt(), true),
                recipe(recipe, recipe.scopeHash(), OTHER_HASH, recipe.rootCauseAssessmentHash(),
                        recipe.targetTestIds(), recipe.evidence(), recipe.createdAt(), true),
                recipe(recipe, recipe.scopeHash(), recipe.originalRunReceiptHash(), OTHER_HASH,
                        recipe.targetTestIds(), recipe.evidence(), recipe.createdAt(), true),
                recipe(recipe, recipe.scopeHash(), recipe.originalRunReceiptHash(),
                        recipe.rootCauseAssessmentHash(), List.of("test:outside"), recipe.evidence(),
                        recipe.createdAt(), true),
                recipe(recipe, recipe.scopeHash(), recipe.originalRunReceiptHash(),
                        recipe.rootCauseAssessmentHash(), recipe.targetTestIds(), recipe.evidence(),
                        recipe.createdAt(), false),
                recipe(recipe, recipe.scopeHash(), recipe.originalRunReceiptHash(),
                        recipe.rootCauseAssessmentHash(), recipe.targetTestIds(), recipe.evidence(),
                        cause.assessedAt().minusSeconds(1), true))) {
            rejectedAnalysis(snapshot, analysis(analysis, analysis.originalRunReceiptHash(),
                    analysis.history(), analysis.clusters(), analysis.rootCause(), Optional.of(changed), true),
                    "REPRODUCTION_RECIPE_BINDING_INVALID");
        }
        ReproductionRecipe lateRecipeEvidence = recipe(recipe, recipe.scopeHash(),
                recipe.originalRunReceiptHash(), recipe.rootCauseAssessmentHash(), recipe.targetTestIds(),
                List.of(evidence(recipe.evidence().getFirst(), recipe.scopeHash(),
                        recipe.evidence().getFirst().kind(), recipe.evidence().getFirst().contentHash(),
                        recipe.evidence().getFirst().integrity(), recipe.createdAt().plusSeconds(1))),
                recipe.createdAt(), true);
        rejectedAnalysis(snapshot, analysis(analysis, analysis.originalRunReceiptHash(),
                analysis.history(), analysis.clusters(), analysis.rootCause(),
                Optional.of(lateRecipeEvidence), true), "REPRODUCTION_RECIPE_EVIDENCE_TIME_INVALID");

        RootCauseAssessment unverifiedCause = cause(cause, cause.scopeHash(),
                cause.originalRunReceiptHash(), cause.clusterHashes(), List.of(evidence(
                        cause.evidence().getFirst(), cause.scopeHash(), EvidenceKind.TEST_HISTORY,
                        cause.evidence().getFirst().contentHash(), EvidenceIntegrity.VERIFIED,
                        cause.evidence().getFirst().observedAt())), cause.assessedAt(), true);
        ReproductionRecipe reboundRecipe = recipe(recipe, recipe.scopeHash(),
                recipe.originalRunReceiptHash(), unverifiedCause.assessmentHash(),
                recipe.targetTestIds(), recipe.evidence(), recipe.createdAt(), true);
        rejectedAnalysis(snapshot, analysis(analysis, analysis.originalRunReceiptHash(),
                analysis.history(), analysis.clusters(), Optional.of(unverifiedCause),
                Optional.of(reboundRecipe), true),
                "ANALYSIS_READY_EVIDENCE_INVALID");
    }

    @Test
    void snapshotRejectsNullInitialChainShapeAndHashMutation() {
        JourneySnapshot snapshot = DefectJourneyTestFixtures.analyzedSnapshot();
        assertThatCode(() -> DefectJourneyIntegrity.requireSnapshot(snapshot)).doesNotThrowAnyException();
        assertThatThrownBy(() -> DefectJourneyIntegrity.requireSnapshot(null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("snapshot");
        rejectedSnapshot(snapshot(snapshot, 1, snapshot.stage(), OTHER_HASH, false),
                "J3_SNAPSHOT_HASH_OR_ANALYSIS_BINDING_INVALID");
        rejectedSnapshot(snapshot(snapshot, 1, snapshot.stage(), OTHER_HASH, true),
                "J3_INITIAL_PREVIOUS_HASH_INVALID");
        rejectedSnapshot(snapshot(snapshot, 2, snapshot.stage(), NO_HASH, true),
                "J3_PREVIOUS_HASH_MISSING");
        rejectedSnapshot(snapshot(snapshot, snapshot.sequence(), JourneyStage.REPRODUCED,
                snapshot.previousSnapshotHash(), true), "J3_STAGE_ARTIFACT_SHAPE_INVALID");
    }

    private void rejectedReceipt(DataScope scope, VerifiedRunReceipt receipt, String code) {
        assertThatThrownBy(() -> DefectJourneyIntegrity.requireRunReceipt(scope, receipt))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(code);
    }

    private void invokeStageShape(JourneySnapshot snapshot) throws Throwable {
        try {
            Method method = DefectJourneyIntegrity.class.getDeclaredMethod(
                    "requireStageShape", JourneySnapshot.class);
            method.setAccessible(true);
            method.invoke(null, snapshot);
        } catch (InvocationTargetException error) {
            throw error.getCause();
        }
    }

    private void rejectedAnalysis(JourneySnapshot snapshot, AnalysisBundle analysis, String code) {
        assertThatThrownBy(() -> DefectJourneyIntegrity.requireAnalysis(
                snapshot.scope(), snapshot.originalRun(), analysis))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(code);
    }

    private void rejectedSnapshot(JourneySnapshot snapshot, String code) {
        assertThatThrownBy(() -> DefectJourneyIntegrity.requireSnapshot(snapshot))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(code);
    }

    private EvidenceRef evidence(EvidenceRef base, String scopeHash, EvidenceKind kind,
                                 String contentHash, EvidenceIntegrity integrity, Instant observedAt) {
        return new EvidenceRef(UUID.randomUUID(), scopeHash, kind, contentHash, integrity,
                base.source(), base.subjectId(), observedAt);
    }

    private RunBinding binding(RunBinding base, String scopeHash, String selectedHash,
                               boolean validHash) {
        RunBinding draft = new RunBinding(scopeHash, base.purpose(), base.commitHash(), selectedHash,
                base.configurationHash(), base.sourceHash(), NO_HASH);
        return new RunBinding(scopeHash, base.purpose(), base.commitHash(), selectedHash,
                base.configurationHash(), base.sourceHash(),
                validHash ? DefectJourneyHashing.runBindingHash(draft) : OTHER_HASH);
    }

    private VerifiedRunReceipt receipt(VerifiedRunReceipt base, RunBinding binding,
                                       List<String> executed, List<TestObservation> observations,
                                       RunOutcome outcome, int exitCode, List<EvidenceRef> evidence,
                                       boolean validHash) {
        VerifiedRunReceipt draft = new VerifiedRunReceipt(base.receiptId(), base.locator(), binding,
                executed, observations, outcome, exitCode, base.resultDigest(), evidence,
                base.startedAt(), base.finishedAt(), base.verifiedAt(), NO_HASH);
        return new VerifiedRunReceipt(base.receiptId(), base.locator(), binding, executed,
                observations, outcome, exitCode, base.resultDigest(), evidence, base.startedAt(),
                base.finishedAt(), base.verifiedAt(),
                validHash ? DefectJourneyHashing.runReceiptHash(draft) : OTHER_HASH);
    }

    private TestObservation observation(TestObservation base, String testId, TestOutcome outcome,
                                        List<EvidenceRef> evidence) {
        return new TestObservation(base.observationId(), testId, base.attempt(), outcome,
                base.errorClass(), base.failureMessageHash(), base.stackTraceHash(),
                base.durationMillis(), evidence, base.observedAt());
    }

    private List<TestObservation> replaceObservation(List<TestObservation> observations,
                                                     TestObservation changed) {
        List<TestObservation> result = new ArrayList<>(observations);
        result.set(0, changed);
        return result;
    }

    private AnalysisBundle analysis(AnalysisBundle base, String originalHash,
                                    List<FlakinessProfile> history, List<FailureCluster> clusters,
                                    Optional<RootCauseAssessment> cause,
                                    Optional<ReproductionRecipe> recipe, boolean validHash) {
        AnalysisBundle draft = new AnalysisBundle(originalHash, base.status(), base.reasonCode(),
                history, clusters, cause, recipe, base.analyzedAt(), NO_HASH);
        return new AnalysisBundle(originalHash, base.status(), base.reasonCode(), history, clusters,
                cause, recipe, base.analyzedAt(),
                validHash ? DefectJourneyHashing.analysisHash(draft) : OTHER_HASH);
    }

    private FlakinessProfile profile(FlakinessProfile base, String scopeHash, String testId,
                                     List<EvidenceRef> evidence, boolean validHash) {
        FlakinessProfile draft = new FlakinessProfile(scopeHash, testId, base.observedRuns(),
                base.failedRuns(), base.outcomeTransitions(), evidence, NO_HASH);
        return new FlakinessProfile(scopeHash, testId, base.observedRuns(), base.failedRuns(),
                base.outcomeTransitions(), evidence,
                validHash ? DefectJourneyHashing.flakinessProfileHash(draft) : OTHER_HASH);
    }

    private FailureCluster cluster(FailureCluster base, List<UUID> observations,
                                   boolean validHash) {
        FailureCluster draft = new FailureCluster(base.clusterId(), base.fingerprintHash(),
                base.kind(), base.testIds(), observations, base.profileHashes(),
                base.evidenceHashes(), NO_HASH);
        return new FailureCluster(base.clusterId(), base.fingerprintHash(), base.kind(),
                base.testIds(), observations, base.profileHashes(), base.evidenceHashes(),
                validHash ? DefectJourneyHashing.failureClusterHash(draft) : OTHER_HASH);
    }

    private RootCauseAssessment cause(RootCauseAssessment base, String scopeHash,
                                      String originalHash, List<String> clusterHashes,
                                      List<EvidenceRef> evidence, Instant assessedAt,
                                      boolean validHash) {
        RootCauseAssessment draft = new RootCauseAssessment(scopeHash, originalHash, clusterHashes,
                base.status(), base.reasonCode(), base.cause(), base.confidenceBasisPoints(),
                base.suspectedArtifactHashes(), evidence, assessedAt, NO_HASH);
        return new RootCauseAssessment(scopeHash, originalHash, clusterHashes, base.status(),
                base.reasonCode(), base.cause(), base.confidenceBasisPoints(),
                base.suspectedArtifactHashes(), evidence, assessedAt,
                validHash ? DefectJourneyHashing.rootCauseHash(draft) : OTHER_HASH);
    }

    private ReproductionRecipe recipe(ReproductionRecipe base, String scopeHash,
                                      String originalHash, String causeHash, List<String> targets,
                                      List<EvidenceRef> evidence, Instant createdAt,
                                      boolean validHash) {
        ReproductionRecipe draft = new ReproductionRecipe(base.recipeId(), scopeHash, originalHash,
                causeHash, targets, base.environmentHash(), base.inputBundleHash(),
                base.runnerProfile(), evidence, createdAt, NO_HASH);
        return new ReproductionRecipe(base.recipeId(), scopeHash, originalHash, causeHash, targets,
                base.environmentHash(), base.inputBundleHash(), base.runnerProfile(), evidence,
                createdAt, validHash ? DefectJourneyHashing.reproductionRecipeHash(draft) : OTHER_HASH);
    }

    private JourneySnapshot snapshot(JourneySnapshot base, long sequence, JourneyStage stage,
                                     String previousHash, boolean validHash) {
        JourneySnapshot draft = new JourneySnapshot(base.journeyId(), base.scope(), sequence, stage,
                previousHash, base.originalRun(), base.analysis(), base.reproduction(),
                base.defectDraft(), base.approval(), base.defectReceipt(), base.retestReceipt(),
                base.lastIdempotencyKey(), base.lastCommandHash(), base.createdAt(), NO_HASH);
        return new JourneySnapshot(base.journeyId(), base.scope(), sequence, stage, previousHash,
                base.originalRun(), base.analysis(), base.reproduction(), base.defectDraft(),
                base.approval(), base.defectReceipt(), base.retestReceipt(), base.lastIdempotencyKey(),
                base.lastCommandHash(), base.createdAt(),
                validHash ? DefectJourneyHashing.snapshotHash(draft) : OTHER_HASH);
    }
}
