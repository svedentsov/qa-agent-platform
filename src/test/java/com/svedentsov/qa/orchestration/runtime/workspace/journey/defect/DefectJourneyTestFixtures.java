package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;

final class DefectJourneyTestFixtures {

    static final Instant NOW = Instant.parse("2026-07-11T12:00:00Z");
    static final UUID WORKSPACE_ID = UUID.fromString("11000000-0000-0000-0000-000000000001");
    static final UUID JOURNEY_ID = UUID.fromString("12000000-0000-0000-0000-000000000002");
    static final DataScope SCOPE = new DataScope("tenant:qa", "project:shop", WORKSPACE_ID);
    static final String ORIGINAL_COMMIT = "a".repeat(40);
    static final String FIXED_COMMIT = "b".repeat(40);
    static final String ORDERS_TEST = "test:orders";
    static final String HEALTH_TEST = "test:health";
    static final List<String> ORIGINAL_TESTS = List.of(ORDERS_TEST, HEALTH_TEST);
    static final String ERROR_CLASS = "AssertionError";
    static final String FAILURE_MESSAGE = sha("orders-total-mismatch");
    static final String FAILURE_STACK = sha("orders-stack-v1");

    private DefectJourneyTestFixtures() {
    }

    static RunLocator locator(String runId) {
        return new RunLocator("github-actions", "svedentsov/qa-agent-platform", "qa.yml", runId, 1);
    }

    static EvidenceRef evidence(
        String seed,
        EvidenceKind kind,
        String contentHash,
        EvidenceIntegrity integrity,
        Instant observedAt
    ) {
        return evidence(SCOPE, seed, kind, contentHash, integrity, observedAt);
    }

    static EvidenceRef evidence(
        DataScope scope,
        String seed,
        EvidenceKind kind,
        String contentHash,
        EvidenceIntegrity integrity,
        Instant observedAt
    ) {
        return new EvidenceRef(
            UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)),
            scope.scopeHash(),
            kind,
            contentHash,
            integrity,
            "fixture:j3",
            "subject:" + seed.replace(':', '-'),
            observedAt
        );
    }

    static TestObservation failedObservation(String seed, int attempt, Instant at) {
        String logHash = sha("failure-log:" + seed + ":" + attempt);
        return new TestObservation(
            UUID.nameUUIDFromBytes((seed + ":" + attempt).getBytes(StandardCharsets.UTF_8)),
            ORDERS_TEST,
            attempt,
            TestOutcome.FAILED,
            ERROR_CLASS,
            FAILURE_MESSAGE,
            FAILURE_STACK,
            1_500,
            List.of(evidence(
                "failure:" + seed + ":" + attempt,
                EvidenceKind.FAILURE_LOG,
                logHash,
                EvidenceIntegrity.VERIFIED,
                at
            )),
            at
        );
    }

    static TestObservation passedObservation(String testId, String seed, int attempt, Instant at) {
        return new TestObservation(
            UUID.nameUUIDFromBytes((seed + ":" + testId + ":" + attempt).getBytes(StandardCharsets.UTF_8)),
            testId,
            attempt,
            TestOutcome.PASSED,
            "",
            "",
            "",
            900,
            List.of(),
            at
        );
    }

    static AuthoritativeRun originalOfficial(RunBinding binding) {
        Instant startedAt = NOW.plusSeconds(1);
        Instant finishedAt = NOW.plusSeconds(10);
        Instant fetchedAt = NOW.plusSeconds(11);
        String digest = sha("original-result");
        return new AuthoritativeRun(
            locator("1001"),
            binding,
            ORIGINAL_TESTS,
            List.of(
                failedObservation("original", 1, finishedAt),
                failedObservation("original", 2, finishedAt),
                passedObservation(HEALTH_TEST, "original", 1, finishedAt)
            ),
            RunOutcome.FAILED,
            1,
            digest,
            List.of(evidence(
                "original-run", EvidenceKind.RUN_RESULT, digest,
                EvidenceIntegrity.VERIFIED, fetchedAt
            )),
            startedAt,
            finishedAt,
            fetchedAt
        );
    }

    static VerifiedRunReceipt originalReceipt() {
        DefectRunReceiptVerifier verifier = new DefectRunReceiptVerifier();
        RunBinding binding = verifier.binding(
            SCOPE, RunPurpose.ORIGINAL, ORIGINAL_COMMIT, ORIGINAL_TESTS,
            sha("original-config"), sha("code-snapshot")
        );
        return verifier.verifyExisting(
            UUID.fromString("13000000-0000-0000-0000-000000000003"),
            SCOPE,
            locator("1001"),
            binding,
            ORIGINAL_TESTS,
            NOW,
            originalOfficial(binding)
        );
    }

    static FlakinessProfile profile(boolean flaky) {
        FlakinessProfile unhashed = new FlakinessProfile(
            SCOPE.scopeHash(), ORDERS_TEST, 20, flaky ? 8 : 20, flaky ? 7 : 0,
            List.of(evidence(
                "history:orders", EvidenceKind.TEST_HISTORY, sha("history:orders"),
                EvidenceIntegrity.VERIFIED, NOW.plusSeconds(12)
            )),
            NO_HASH
        );
        return new FlakinessProfile(
            unhashed.scopeHash(), unhashed.testId(), unhashed.observedRuns(), unhashed.failedRuns(),
            unhashed.outcomeTransitions(), unhashed.evidence(),
            DefectJourneyHashing.flakinessProfileHash(unhashed)
        );
    }

    static RootCauseAssessment rootCause(
        VerifiedRunReceipt original,
        List<FailureCluster> clusters
    ) {
        RootCauseAssessment unhashed = new RootCauseAssessment(
            SCOPE.scopeHash(),
            original.receiptHash(),
            clusters.stream().map(FailureCluster::clusterHash).toList(),
            CauseStatus.ESTABLISHED,
            "CAUSE_ESTABLISHED",
            CauseKind.PRODUCT_CODE,
            8_500,
            List.of(sha("artifact:order-service")),
            List.of(evidence(
                "root-cause", EvidenceKind.ROOT_CAUSE, sha("root-cause-report"),
                EvidenceIntegrity.VERIFIED, NOW.plusSeconds(13)
            )),
            NOW.plusSeconds(13),
            NO_HASH
        );
        return new RootCauseAssessment(
            unhashed.scopeHash(), unhashed.originalRunReceiptHash(), unhashed.clusterHashes(),
            unhashed.status(), unhashed.reasonCode(), unhashed.cause(),
            unhashed.confidenceBasisPoints(), unhashed.suspectedArtifactHashes(),
            unhashed.evidence(), unhashed.assessedAt(), DefectJourneyHashing.rootCauseHash(unhashed)
        );
    }

    static ReproductionRecipe recipe(
        VerifiedRunReceipt original,
        RootCauseAssessment cause
    ) {
        ReproductionRecipe unhashed = new ReproductionRecipe(
            UUID.fromString("14000000-0000-0000-0000-000000000004"),
            SCOPE.scopeHash(),
            original.receiptHash(),
            cause.assessmentHash(),
            List.of(ORDERS_TEST),
            sha("reproduction-environment"),
            sha("reproduction-inputs"),
            "junit5:orders",
            List.of(evidence(
                "reproduction-plan", EvidenceKind.REPRODUCTION_PLAN, sha("reproduction-plan"),
                EvidenceIntegrity.VERIFIED, NOW.plusSeconds(14)
            )),
            NOW.plusSeconds(14),
            NO_HASH
        );
        return new ReproductionRecipe(
            unhashed.recipeId(), unhashed.scopeHash(), unhashed.originalRunReceiptHash(),
            unhashed.rootCauseAssessmentHash(), unhashed.targetTestIds(), unhashed.environmentHash(),
            unhashed.inputBundleHash(), unhashed.runnerProfile(), unhashed.evidence(),
            unhashed.createdAt(), DefectJourneyHashing.reproductionRecipeHash(unhashed)
        );
    }

    static JourneySnapshot analyzedSnapshot() {
        VerifiedRunReceipt original = originalReceipt();
        FlakinessProfile profile = profile(false);
        FailureClusterer.ClusterResult clustered = new FailureClusterer(new DefectJourneyProperties())
            .cluster(SCOPE, original, List.of(profile));
        RootCauseAssessment cause = rootCause(original, clustered.clusters());
        ReproductionRecipe recipe = recipe(original, cause);
        AnalysisBundle analysisUnhashed = new AnalysisBundle(
            original.receiptHash(), AnalysisStatus.READY, "READY", List.of(profile),
            clustered.clusters(), Optional.of(cause), Optional.of(recipe),
            recipe.createdAt(), NO_HASH
        );
        AnalysisBundle analysis = new AnalysisBundle(
            analysisUnhashed.originalRunReceiptHash(), analysisUnhashed.status(),
            analysisUnhashed.reasonCode(), analysisUnhashed.history(), analysisUnhashed.clusters(),
            analysisUnhashed.rootCause(), analysisUnhashed.recipe(), analysisUnhashed.analyzedAt(),
            DefectJourneyHashing.analysisHash(analysisUnhashed)
        );
        JourneySnapshot unhashed = new JourneySnapshot(
            JOURNEY_ID, SCOPE, 1, JourneyStage.ANALYZED, NO_HASH, original, analysis,
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
            "analyze:j3:fixture", sha("analyze-command"), analysis.analyzedAt(), NO_HASH
        );
        return withSnapshotHash(unhashed);
    }

    static JourneySnapshot withSnapshotHash(JourneySnapshot value) {
        return new JourneySnapshot(
            value.journeyId(), value.scope(), value.sequence(), value.stage(),
            value.previousSnapshotHash(), value.originalRun(), value.analysis(), value.reproduction(),
            value.defectDraft(), value.approval(), value.defectReceipt(), value.retestReceipt(),
            value.lastIdempotencyKey(), value.lastCommandHash(), value.createdAt(),
            DefectJourneyHashing.snapshotHash(value)
        );
    }

    static DefectDraft draft(JourneySnapshot reproduced) {
        ReproductionReceipt receipt = reproduced.reproduction().orElseThrow();
        ProtectedArtifactRef title = new ProtectedArtifactRef(
            "artifact:j3:defect-title", sha("title-artifact"), "text/plain"
        );
        ProtectedArtifactRef description = new ProtectedArtifactRef(
            "artifact:j3:defect-description", sha("description-artifact"), "text/markdown"
        );
        ProtectedArtifactRef log = new ProtectedArtifactRef(
            "artifact:j3:failure-log", sha("log-artifact"), "text/plain"
        );
        DefectDraft unhashed = new DefectDraft(
            SCOPE.scopeHash(), receipt.receiptHash(), "QA", "Bug", Severity.HIGH,
            title, description, List.of(log),
            NO_HASH
        );
        return new DefectDraft(
            unhashed.scopeHash(), unhashed.reproductionReceiptHash(), unhashed.trackerProject(),
            unhashed.issueType(), unhashed.severity(), unhashed.titleArtifact(),
            unhashed.descriptionArtifact(), unhashed.attachmentArtifacts(),
            DefectJourneyHashing.defectDraftHash(unhashed)
        );
    }

    static AuthoritativeRun officialForRequest(
        RunStartRequest request,
        RunLocator locator,
        Instant acceptedAt
    ) {
        Instant startedAt = acceptedAt.plusSeconds(1);
        Instant finishedAt = startedAt.plusSeconds(5);
        Instant fetchedAt = finishedAt.plusSeconds(1);
        boolean retest = request.binding().purpose() == RunPurpose.RETEST;
        List<TestObservation> observations = retest
            ? request.orderedTestIds().stream()
                .map(testId -> passedObservation(testId, locator.externalRunId(), 1, finishedAt))
                .toList()
            : List.of(failedObservation(locator.externalRunId(), 1, finishedAt));
        String digest = sha("run-result:" + locator.externalRunId());
        return new AuthoritativeRun(
            locator,
            request.binding(),
            request.orderedTestIds(),
            observations,
            retest ? RunOutcome.PASSED : RunOutcome.FAILED,
            retest ? 0 : 1,
            digest,
            List.of(evidence(
                "run-result:" + locator.externalRunId(), EvidenceKind.RUN_RESULT, digest,
                EvidenceIntegrity.VERIFIED, fetchedAt
            )),
            startedAt,
            finishedAt,
            fetchedAt
        );
    }

    static String sha(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
