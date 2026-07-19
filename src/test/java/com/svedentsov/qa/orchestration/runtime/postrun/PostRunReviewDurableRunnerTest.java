package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostRunReviewDurableRunnerTest {

    private PostRunReviewService reviewService;
    private CompletedRunEvidenceQueryPort completedRunQuery;
    private PostRunEvidenceAssembler evidenceAssembler;
    private PostRunLearningReviewer reviewer;
    private PostRunCandidateRouter candidateRouter;
    private PostRunQualityGateEvaluator qualityGateEvaluator;
    private PostRunReviewWorkRepository workRepository;
    private PostRunReviewCandidateReceiptStore receiptStore;
    private PostRunDeterministicPrefilter prefilter;
    private PostRunEvidencePackageStore evidencePackageStore;
    private PostRunReviewProperties properties;
    private ObjectMapper objectMapper;
    private PostRunReviewRunner runner;

    @BeforeEach
    void setUp() {
        reviewService = mock(PostRunReviewService.class);
        completedRunQuery = mock(CompletedRunEvidenceQueryPort.class);
        evidenceAssembler = mock(PostRunEvidenceAssembler.class);
        reviewer = mock(PostRunLearningReviewer.class);
        candidateRouter = mock(PostRunCandidateRouter.class);
        qualityGateEvaluator = mock(PostRunQualityGateEvaluator.class);
        workRepository = mock(PostRunReviewWorkRepository.class);
        receiptStore = mock(PostRunReviewCandidateReceiptStore.class);
        prefilter = mock(PostRunDeterministicPrefilter.class);
        evidencePackageStore = mock(PostRunEvidencePackageStore.class);
        when(evidencePackageStore.findByReviewId(any())).thenReturn(Mono.empty());
        properties = new PostRunReviewProperties();
        properties.setEnabled(true);
        properties.setLeaseTtl(Duration.ofMinutes(2));
        properties.setHeartbeatInterval(Duration.ofSeconds(30));
        objectMapper = new ObjectMapper().findAndRegisterModules();
        runner = new PostRunReviewRunner(
                reviewService,
                completedRunQuery,
                evidenceAssembler,
                reviewer,
                candidateRouter,
                qualityGateEvaluator,
                properties,
                objectMapper,
                workRepository,
                receiptStore,
                prefilter,
                evidencePackageStore
        );
    }

    @Test
    void persistsReviewerOutputBeforeCandidateSideEffects() {
        PostRunReviewRecord review = review(3L);
        PostRunReviewClaim claim = claim(review, "worker-a");
        CompletedRunEvidence trajectory = trajectory(review.getTrajectoryId());
        PostRunEvidencePackage evidence = evidence(review.getTrajectoryId());
        FrozenPostRunEvidencePackage frozen = frozen(review, evidence);
        PostRunReviewerOutput output = output();
        PostRunCandidateRoutingResult routing = routing();
        PostRunReviewRecord completed = review(3L);
        completed.setId(review.getId());
        completed.setStatus(PostRunReviewStatus.COMPLETED.name());

        when(completedRunQuery.findById(review.getTrajectoryId())).thenReturn(Mono.just(trajectory));
        when(evidenceAssembler.assemble(eq(trajectory), any())).thenReturn(evidence);
        when(evidencePackageStore.freeze(eq(claim), eq(review), eq(trajectory), eq(evidence), any()))
                .thenReturn(Mono.just(frozen));
        when(evidenceAssembler.evidenceSummary(evidence)).thenReturn("summary");
        when(prefilter.evaluate(evidence)).thenReturn(PostRunPrefilterResult.reviewRequired("signal"));
        when(workRepository.saveEvidence(eq(claim), eq("summary"), eq(PostRunReviewPhase.REVIEWING)))
                .thenReturn(Mono.just(true));
        when(reviewer.review(evidence)).thenReturn(Mono.just(output));
        when(workRepository.saveReviewerOutput(eq(claim), any(), any())).thenReturn(Mono.just(true));
        when(qualityGateEvaluator.evaluateFrozen(output, frozen)).thenReturn(new PostRunQualityGateResult(
                PostRunQualityGateVerdict.ALLOW_CANDIDATE_CREATION, null, "allowed"));
        when(workRepository.saveEvidenceGate(claim, new PostRunQualityGateResult(
                PostRunQualityGateVerdict.ALLOW_CANDIDATE_CREATION, null, "allowed")))
                .thenReturn(Mono.just(true));
        when(workRepository.markPhase(claim, PostRunReviewPhase.ROUTING)).thenReturn(Mono.just(true));
        when(receiptStore.findComplete(review.getId(), 3L, output.decisions()))
                .thenReturn(Mono.just(Optional.empty()));
        when(candidateRouter.route(review, frozen, output)).thenReturn(Mono.just(routing));
        when(receiptStore.save(claim, output.decisions(), routing)).thenReturn(Mono.just(routing));
        when(workRepository.markPhase(claim, PostRunReviewPhase.FINALIZING)).thenReturn(Mono.just(true));
        when(workRepository.complete(claim, PostRunReviewOutcome.CANDIDATES_CREATED,
                "summary", routing.refsJson(objectMapper))).thenReturn(Mono.just(true));
        when(reviewService.get(review.getId())).thenReturn(Mono.just(completed));

        StepVerifier.create(runner.runClaim(claim, review))
                .expectNext(completed)
                .verifyComplete();

        InOrder order = inOrder(workRepository, candidateRouter);
        order.verify(workRepository).saveReviewerOutput(eq(claim), any(), any());
        order.verify(candidateRouter).route(review, frozen, output);
        verify(completedRunQuery, times(1)).findById(review.getTrajectoryId());
        verify(evidencePackageStore, times(1))
                .freeze(eq(claim), eq(review), eq(trajectory), eq(evidence), any());
    }

    @Test
    void replayAfterCrashUsesPersistedOutputAndReceipts() throws Exception {
        PostRunReviewRecord review = review(8L);
        PostRunReviewerOutput output = output();
        String json = objectMapper.writeValueAsString(output);
        review.setReviewerOutputJson(json);
        review.setReviewerOutputHash(sha256(json));
        PostRunReviewClaim claim = claim(review, "worker-replay");
        CompletedRunEvidence trajectory = trajectory(review.getTrajectoryId());
        PostRunEvidencePackage evidence = evidence(review.getTrajectoryId());
        FrozenPostRunEvidencePackage frozen = frozen(review, evidence);
        PostRunCandidateRoutingResult routing = routing();
        PostRunReviewRecord completed = review(8L);
        completed.setId(review.getId());
        completed.setStatus(PostRunReviewStatus.COMPLETED.name());

        when(evidencePackageStore.findByReviewId(review.getId())).thenReturn(Mono.just(frozen));
        when(evidenceAssembler.evidenceSummary(evidence)).thenReturn("summary");
        when(prefilter.evaluate(evidence)).thenReturn(PostRunPrefilterResult.reviewRequired("signal"));
        when(workRepository.saveEvidence(eq(claim), eq("summary"), eq(PostRunReviewPhase.OUTPUT_PERSISTED)))
                .thenReturn(Mono.just(true));
        when(qualityGateEvaluator.evaluateFrozen(any(PostRunReviewerOutput.class), eq(frozen)))
                .thenReturn(new PostRunQualityGateResult(
                        PostRunQualityGateVerdict.ALLOW_CANDIDATE_CREATION, null, "allowed"));
        when(workRepository.saveEvidenceGate(eq(claim), any())).thenReturn(Mono.just(true));
        when(workRepository.markPhase(claim, PostRunReviewPhase.ROUTING)).thenReturn(Mono.just(true));
        when(receiptStore.findComplete(eq(review.getId()), eq(8L), any())).thenReturn(Mono.just(Optional.of(routing)));
        when(workRepository.markPhase(claim, PostRunReviewPhase.FINALIZING)).thenReturn(Mono.just(true));
        when(workRepository.complete(claim, PostRunReviewOutcome.CANDIDATES_CREATED,
                "summary", routing.refsJson(objectMapper))).thenReturn(Mono.just(true));
        when(reviewService.get(review.getId())).thenReturn(Mono.just(completed));

        StepVerifier.create(runner.runClaim(claim, review))
                .expectNext(completed)
                .verifyComplete();

        verify(reviewer, never()).review(any());
        verify(completedRunQuery, never()).findById(any());
        verify(candidateRouter, never()).route(
                any(PostRunReviewRecord.class),
                any(FrozenPostRunEvidencePackage.class),
                any(PostRunReviewerOutput.class));
    }

    @Test
    void currentOwnerAcknowledgesRemoteCancellationAsNormalCompletion() {
        PostRunReviewRecord review = review(2L);
        PostRunReviewClaim claim = claim(review, "worker-owner");
        when(completedRunQuery.findById(review.getTrajectoryId()))
                .thenReturn(Mono.error(new PostRunReviewLeaseLostException("cancel observed")));
        when(workRepository.acknowledgeCancellation(claim)).thenReturn(Mono.just(true));
        PostRunReviewRecord cancelled = review(2L);
        cancelled.setId(review.getId());
        cancelled.setStatus(PostRunReviewStatus.CANCELLED.name());
        when(reviewService.get(review.getId())).thenReturn(Mono.just(cancelled));

        StepVerifier.create(runner.runClaim(claim, review))
                .expectNext(cancelled)
                .verifyComplete();
    }

    @Test
    void tamperedOrWrongScopeFrozenPackageCompletesAsNotEvaluatedWithoutSideEffects() {
        assertRejectedPackageCompletesAsNotEvaluated("snapshot_hash_mismatch", 4L);
        assertWrongScopePackageCompletesAsNotEvaluated();

        verify(reviewer, never()).review(any());
        verify(candidateRouter, never()).route(any(), any(FrozenPostRunEvidencePackage.class), any());
    }

    @Test
    void everyFrozenPackageBindingCoordinateIsVerifiedIndependently() {
        for (int coordinate = 0; coordinate < 6; coordinate++) {
            PostRunReviewRecord review = review(60L + coordinate);
            PostRunEvidencePackage evidence = evidence(review.getTrajectoryId());
            FrozenPostRunEvidencePackage frozen = frozen(review, evidence);
            switch (coordinate) {
                case 0 -> review.setTenantId("wrong");
                case 1 -> review.setProjectId("wrong");
                case 2 -> review.setWorkspaceId("wrong");
                case 3 -> review.setSessionId("wrong");
                case 4 -> review.setRuntimeModeId("wrong");
                case 5 -> review.setRuntimeModeFingerprint("wrong");
                default -> throw new IllegalStateException();
            }
            assertFrozenBindingRejected(review, frozen, "worker-coordinate-" + coordinate);
        }

        PostRunReviewRecord missingScopeReview = review(70L);
        PostRunEvidencePackage missingScopeEvidence = evidence(missingScopeReview.getTrajectoryId());
        FrozenPostRunEvidencePackage missingScope = new FrozenPostRunEvidencePackage(
                UUID.randomUUID(), missingScopeReview.getId(), missingScopeReview.getTrajectoryId(),
                "post-run-evidence-v1", "REAL", "VERIFIED", "COMPLETE", true,
                "a".repeat(64), "b".repeat(64), Instant.now(), List.of(), missingScopeEvidence, true);
        assertFrozenBindingRejected(missingScopeReview, missingScope, "worker-missing-scope");

        PostRunReviewRecord invalidScopeReview = review(71L);
        PostRunEvidencePackage invalidScopeEvidence = evidence(invalidScopeReview.getTrajectoryId());
        PostRunEvidenceItem validScope = scopeItem(invalidScopeReview);
        PostRunEvidenceItem invalidScopeItem = new PostRunEvidenceItem(
                validScope.id(), validScope.ordinal(), validScope.itemType(), validScope.sourceRef(),
                validScope.sourceVersion(), validScope.contentHash(), "INVALID", validScope.trustLevel(),
                validScope.observedAt(), validScope.expiresAt(), validScope.payload(), validScope.payloadHash());
        FrozenPostRunEvidencePackage invalidScope = new FrozenPostRunEvidencePackage(
                UUID.randomUUID(), invalidScopeReview.getId(), invalidScopeReview.getTrajectoryId(),
                "post-run-evidence-v1", "REAL", "VERIFIED", "COMPLETE", true,
                "a".repeat(64), "b".repeat(64), Instant.now(), List.of(invalidScopeItem),
                invalidScopeEvidence, true);
        assertFrozenBindingRejected(invalidScopeReview, invalidScope, "worker-invalid-scope");
    }

    private void assertWrongScopePackageCompletesAsNotEvaluated() {
        PostRunReviewRecord review = review(7L);
        review.setTenantId("tenant-a");
        PostRunEvidencePackage evidence = evidence(review.getTrajectoryId());
        FrozenPostRunEvidencePackage frozen = frozen(review, evidence);
        review.setTenantId("tenant-b");
        PostRunReviewClaim claim = claim(review, "worker-scope");
        PostRunReviewRecord completed = completed(review);
        PostRunQualityGateResult gate = PostRunQualityGateResult.notEvaluated(
                "immutable evidence package was not accepted: review_package_binding_mismatch",
                "review_package_binding_mismatch"
        );

        when(evidencePackageStore.findByReviewId(review.getId())).thenReturn(Mono.just(frozen));
        when(workRepository.saveEvidenceGate(claim, gate)).thenReturn(Mono.just(true));
        when(workRepository.complete(
                claim,
                PostRunReviewOutcome.NOT_EVALUATED,
                "Post-run evidence was not evaluated: review_package_binding_mismatch",
                "[]"
        )).thenReturn(Mono.just(true));
        when(reviewService.get(review.getId())).thenReturn(Mono.just(completed));

        StepVerifier.create(runner.runClaim(claim, review))
                .expectNext(completed)
                .verifyComplete();
    }

    private void assertRejectedPackageCompletesAsNotEvaluated(String reasonCode, long generation) {
        PostRunReviewRecord review = review(generation);
        PostRunReviewClaim claim = claim(review, "worker-integrity-" + generation);
        PostRunReviewRecord completed = completed(review);
        PostRunQualityGateResult gate = PostRunQualityGateResult.notEvaluated(
                "immutable evidence package was not accepted: " + reasonCode,
                reasonCode
        );

        when(evidencePackageStore.findByReviewId(review.getId())).thenReturn(Mono.error(
                new PostRunEvidencePackageVerificationException(
                        reasonCode, "evidence rejected")));
        when(workRepository.saveEvidenceGate(claim, gate)).thenReturn(Mono.just(true));
        when(workRepository.complete(
                claim,
                PostRunReviewOutcome.NOT_EVALUATED,
                "Post-run evidence was not evaluated: " + reasonCode,
                "[]"
        )).thenReturn(Mono.just(true));
        when(reviewService.get(review.getId())).thenReturn(Mono.just(completed));

        StepVerifier.create(runner.runClaim(claim, review))
                .expectNext(completed)
                .verifyComplete();
    }

    private void assertFrozenBindingRejected(
            PostRunReviewRecord review,
            FrozenPostRunEvidencePackage frozen,
            String worker
    ) {
        PostRunReviewClaim claim = claim(review, worker);
        PostRunReviewRecord completed = completed(review);
        String reasonCode = "review_package_binding_mismatch";
        PostRunQualityGateResult gate = PostRunQualityGateResult.notEvaluated(
                "immutable evidence package was not accepted: " + reasonCode,
                reasonCode);
        when(evidencePackageStore.findByReviewId(review.getId())).thenReturn(Mono.just(frozen));
        when(workRepository.saveEvidenceGate(claim, gate)).thenReturn(Mono.just(true));
        when(workRepository.complete(
                claim, PostRunReviewOutcome.NOT_EVALUATED,
                "Post-run evidence was not evaluated: " + reasonCode, "[]"))
                .thenReturn(Mono.just(true));
        when(reviewService.get(review.getId())).thenReturn(Mono.just(completed));

        StepVerifier.create(runner.runClaim(claim, review)).expectNext(completed).verifyComplete();
    }

    @Test
    void missingCompletedRunCompletesAsNotEvaluated() {
        PostRunReviewRecord review = review(5L);
        PostRunReviewClaim claim = claim(review, "worker-missing");
        PostRunReviewRecord completed = completed(review);
        PostRunQualityGateResult gate = PostRunQualityGateResult.notEvaluated(
                "immutable evidence package was not accepted: completed_run_evidence_missing",
                "completed_run_evidence_missing"
        );

        when(completedRunQuery.findById(review.getTrajectoryId())).thenReturn(Mono.empty());
        when(workRepository.saveEvidenceGate(claim, gate)).thenReturn(Mono.just(true));
        when(workRepository.complete(
                claim,
                PostRunReviewOutcome.NOT_EVALUATED,
                "Post-run evidence was not evaluated: completed_run_evidence_missing",
                "[]"
        )).thenReturn(Mono.just(true));
        when(reviewService.get(review.getId())).thenReturn(Mono.just(completed));

        StepVerifier.create(runner.runClaim(claim, review))
                .expectNext(completed)
                .verifyComplete();

        verify(reviewer, never()).review(any());
        verify(candidateRouter, never()).route(any(), any(FrozenPostRunEvidencePackage.class), any());
    }

    @Test
    void incompleteOrExpiredFrozenPackageCompletesAsNotEvaluatedBeforeReviewer() {
        PostRunReviewRecord review = review(6L);
        PostRunReviewClaim claim = claim(review, "worker-expired");
        PostRunEvidencePackage evidence = evidence(review.getTrajectoryId());
        FrozenPostRunEvidencePackage frozen = new FrozenPostRunEvidencePackage(
                UUID.randomUUID(), review.getId(), review.getTrajectoryId(),
                "post-run-evidence-v1", "REAL", "VERIFIED", "COMPLETE", true,
                "a".repeat(64), "b".repeat(64), Instant.now(), List.of(scopeItem(review)), evidence, false
        );
        PostRunReviewRecord completed = completed(review);
        PostRunQualityGateResult gate = PostRunQualityGateResult.notEvaluated(
                "immutable evidence package is incomplete, mismatched or expired",
                "unusable_frozen_evidence_package"
        );

        when(evidencePackageStore.findByReviewId(review.getId())).thenReturn(Mono.just(frozen));
        when(evidenceAssembler.evidenceSummary(evidence)).thenReturn("summary");
        when(prefilter.evaluate(evidence)).thenReturn(PostRunPrefilterResult.reviewRequired("signal"));
        when(workRepository.saveEvidence(claim, "summary", PostRunReviewPhase.REVIEWING))
                .thenReturn(Mono.just(true));
        when(qualityGateEvaluator.evaluateFrozen(null, frozen)).thenReturn(gate);
        when(workRepository.saveEvidenceGate(claim, gate)).thenReturn(Mono.just(true));
        when(workRepository.complete(
                claim,
                PostRunReviewOutcome.NOT_EVALUATED,
                "summary\nQuality gate: " + gate.reason(),
                "[]"
        )).thenReturn(Mono.just(true));
        when(reviewService.get(review.getId())).thenReturn(Mono.just(completed));

        StepVerifier.create(runner.runClaim(claim, review))
                .expectNext(completed)
                .verifyComplete();

        verify(reviewer, never()).review(any());
        verify(candidateRouter, never()).route(any(), any(FrozenPostRunEvidencePackage.class), any());
    }

    @Test
    void validatesClaims() {
        PostRunReviewRecord review = review(1L);
        StepVerifier.create(runner.runClaim(null, review))
                .expectError(PostRunReviewLeaseLostException.class)
                .verify();
        StepVerifier.create(runner.runClaim(claim(review, "worker"), null))
                .expectError(PostRunReviewLeaseLostException.class)
                .verify();
        PostRunReviewRecord idLess = review(1L);
        PostRunReviewClaim idLessClaim = claim(idLess, "worker");
        idLess.setId(null);
        StepVerifier.create(runner.runClaim(idLessClaim, idLess))
                .expectError(PostRunReviewLeaseLostException.class)
                .verify();
        StepVerifier.create(runner.runClaim(claim(review(1L), "other"), review))
                .expectError(PostRunReviewLeaseLostException.class)
                .verify();
        StepVerifier.create(runner.runClaim(new PostRunReviewClaim(
                        review.getId(), 2L, UUID.randomUUID(), "worker", Instant.now().plusSeconds(60), 1), review))
                .expectError(PostRunReviewLeaseLostException.class)
                .verify();
    }

    @Test
    void terminalPrefilterOutcomesCompleteOrSkipWithoutReviewer() {
        PostRunReviewRecord noOpReview = review(10L);
        PostRunReviewClaim noOpClaim = claim(noOpReview, "worker-noop");
        FrozenPostRunEvidencePackage noOpFrozen = frozen(noOpReview, evidence(noOpReview.getTrajectoryId()));
        stubFrozenPipeline(noOpReview, noOpClaim, noOpFrozen, PostRunPrefilterResult.noOp("nothing"),
                PostRunReviewPhase.FINALIZING);
        PostRunReviewRecord noOpCompleted = completed(noOpReview);
        when(workRepository.complete(noOpClaim, PostRunReviewOutcome.NO_OP, "summary", "[]"))
                .thenReturn(Mono.just(true));
        when(reviewService.get(noOpReview.getId())).thenReturn(Mono.just(noOpCompleted));
        StepVerifier.create(runner.runClaim(noOpClaim, noOpReview))
                .expectNext(noOpCompleted)
                .verifyComplete();

        PostRunReviewRecord skippedReview = review(11L);
        PostRunReviewClaim skippedClaim = claim(skippedReview, "worker-skip");
        FrozenPostRunEvidencePackage skippedFrozen = frozen(skippedReview, evidence(skippedReview.getTrajectoryId()));
        stubFrozenPipeline(skippedReview, skippedClaim, skippedFrozen, PostRunPrefilterResult.skipped("policy"),
                PostRunReviewPhase.FINALIZING);
        PostRunReviewRecord skipped = completed(skippedReview);
        when(workRepository.skip(skippedClaim, "summary", "policy")).thenReturn(Mono.just(true));
        when(reviewService.get(skippedReview.getId())).thenReturn(Mono.just(skipped));
        StepVerifier.create(runner.runClaim(skippedClaim, skippedReview))
                .expectNext(skipped)
                .verifyComplete();

        verify(reviewer, never()).review(any());
    }

    @Test
    void candidateQualityGateCoversEveryTerminalVerdictAndShadowMode() {
        assertCandidateGate(PostRunQualityGateVerdict.NOT_EVALUATED,
                PostRunReviewOutcome.NOT_EVALUATED, 20L, false);
        assertCandidateGate(PostRunQualityGateVerdict.BLOCK_BY_SAFETY,
                PostRunReviewOutcome.BLOCKED_BY_SAFETY, 21L, false);
        assertCandidateGate(PostRunQualityGateVerdict.NO_OP_LOW_VALUE,
                PostRunReviewOutcome.NO_OP, 22L, false);
        properties.setShadowMode(true);
        properties.setCreateCandidatesInShadow(false);
        assertCandidateGate(PostRunQualityGateVerdict.ALLOW_CANDIDATE_CREATION,
                PostRunReviewOutcome.CANDIDATES_CREATED, 23L, true);
    }

    @Test
    void reviewerTerminalOutcomesAndRoutingFailureUseDurableTransitions() {
        assertReviewerOutcome(PostRunReviewOutcome.FAILED, PostRunReviewOutcome.FAILED, 30L);
        assertReviewerOutcome(PostRunReviewOutcome.NO_OP, PostRunReviewOutcome.NO_OP, 31L);

        PostRunReviewRecord review = review(32L);
        PostRunReviewClaim claim = claim(review, "worker-routing-failure");
        FrozenPostRunEvidencePackage frozen = frozen(review, evidence(review.getTrajectoryId()));
        PostRunReviewerOutput output = output();
        stubFrozenPipeline(review, claim, frozen, PostRunPrefilterResult.reviewRequired("signal"),
                PostRunReviewPhase.REVIEWING);
        when(reviewer.review(frozen.evidence())).thenReturn(Mono.just(output));
        when(workRepository.saveReviewerOutput(eq(claim), anyString(), anyString())).thenReturn(Mono.just(true));
        PostRunQualityGateResult allow = new PostRunQualityGateResult(
                PostRunQualityGateVerdict.ALLOW_CANDIDATE_CREATION, null, "allowed");
        when(qualityGateEvaluator.evaluateFrozen(output, frozen)).thenReturn(allow);
        when(workRepository.saveEvidenceGate(claim, allow)).thenReturn(Mono.just(true));
        when(workRepository.markPhase(claim, PostRunReviewPhase.ROUTING)).thenReturn(Mono.just(true));
        when(receiptStore.findComplete(review.getId(), 32L, output.decisions()))
                .thenReturn(Mono.just(Optional.empty()));
        PostRunCandidateRoutingResult failedRouting = new PostRunCandidateRoutingResult(List.of(
                new PostRunCandidateRef("agent_learning_candidate", "", "MEMORY_CANDIDATE",
                        "memory:project", "FAILED", "boom")));
        when(candidateRouter.route(review, frozen, output)).thenReturn(Mono.just(failedRouting));
        when(receiptStore.save(claim, output.decisions(), failedRouting)).thenReturn(Mono.just(failedRouting));
        when(workRepository.fail(eq(claim), eq(PostRunReviewFailureTypes.CANDIDATE_ROUTING_FAILED),
                anyString(), eq(true), eq(properties.getRetryDelay()), anyString())).thenReturn(Mono.just(true));
        PostRunReviewRecord failed = completed(review);
        when(reviewService.get(review.getId())).thenReturn(Mono.just(failed));

        StepVerifier.create(runner.runClaim(claim, review)).expectNext(failed).verifyComplete();
    }

    @Test
    void persistedOutputCorruptionAndReviewerFailuresAreClassifiedFailClosed() throws Exception {
        assertPersistedOutputFailure("{}", "f".repeat(64), 40L);
        assertPersistedOutputFailure("{broken", sha256("{broken"), 41L);
        assertReviewerFailure(new PostRunReviewerOutputException("invalid"),
                PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT, false, 42L);
        assertReviewerFailure(new java.util.concurrent.TimeoutException("slow"),
                PostRunReviewFailureTypes.REVIEWER_TIMEOUT, true, 43L);
        assertReviewerFailure(new IllegalStateException("offline"),
                PostRunReviewFailureTypes.REVIEWER_UNAVAILABLE, true, 44L);
    }

    @Test
    void staleFenceIsReportedWhenCancellationWasNotAcknowledged() {
        PostRunReviewRecord review = review(50L);
        PostRunReviewClaim claim = claim(review, "worker-stale");
        FrozenPostRunEvidencePackage frozen = frozen(review, evidence(review.getTrajectoryId()));
        when(evidencePackageStore.findByReviewId(review.getId())).thenReturn(Mono.just(frozen));
        when(evidenceAssembler.evidenceSummary(frozen.evidence())).thenReturn("summary");
        when(prefilter.evaluate(frozen.evidence())).thenReturn(PostRunPrefilterResult.noOp("none"));
        when(workRepository.saveEvidence(claim, "summary", PostRunReviewPhase.FINALIZING))
                .thenReturn(Mono.just(false));
        when(workRepository.fail(eq(claim), anyString(), anyString(), eq(true),
                eq(properties.getRetryDelay()), eq("[]")))
                .thenReturn(Mono.error(new PostRunReviewLeaseLostException("stale failure fence")));
        when(reviewService.get(review.getId())).thenReturn(Mono.empty());
        when(workRepository.acknowledgeCancellation(claim)).thenReturn(Mono.just(false));

        StepVerifier.create(runner.runClaim(claim, review))
                .expectError(PostRunReviewLeaseLostException.class)
                .verify();
    }

    private void stubFrozenPipeline(
            PostRunReviewRecord review,
            PostRunReviewClaim claim,
            FrozenPostRunEvidencePackage frozen,
            PostRunPrefilterResult result,
            PostRunReviewPhase phase
    ) {
        when(evidencePackageStore.findByReviewId(review.getId())).thenReturn(Mono.just(frozen));
        when(evidenceAssembler.evidenceSummary(frozen.evidence())).thenReturn("summary");
        when(prefilter.evaluate(frozen.evidence())).thenReturn(result);
        when(workRepository.saveEvidence(claim, "summary", phase)).thenReturn(Mono.just(true));
    }

    private void assertCandidateGate(
            PostRunQualityGateVerdict verdict,
            PostRunReviewOutcome expectedOutcome,
            long generation,
            boolean shadow
    ) {
        PostRunReviewRecord review = review(generation);
        PostRunReviewClaim claim = claim(review, "worker-gate-" + generation);
        FrozenPostRunEvidencePackage frozen = frozen(review, evidence(review.getTrajectoryId()));
        PostRunReviewerOutput output = output();
        stubFrozenPipeline(review, claim, frozen, PostRunPrefilterResult.reviewRequired("signal"),
                PostRunReviewPhase.REVIEWING);
        when(reviewer.review(frozen.evidence())).thenReturn(Mono.just(output));
        when(workRepository.saveReviewerOutput(eq(claim), anyString(), anyString())).thenReturn(Mono.just(true));
        PostRunQualityGateResult gate = new PostRunQualityGateResult(verdict, null, "gate-reason");
        when(qualityGateEvaluator.evaluateFrozen(output, frozen)).thenReturn(gate);
        when(workRepository.saveEvidenceGate(claim, gate)).thenReturn(Mono.just(true));
        when(workRepository.complete(eq(claim), eq(expectedOutcome), anyString(), anyString()))
                .thenReturn(Mono.just(true));
        PostRunReviewRecord completed = completed(review);
        when(reviewService.get(review.getId())).thenReturn(Mono.just(completed));

        StepVerifier.create(runner.runClaim(claim, review)).expectNext(completed).verifyComplete();
        if (shadow) {
            verify(candidateRouter, never()).route(eq(review), eq(frozen), eq(output));
        }
    }

    private void assertReviewerOutcome(
            PostRunReviewOutcome reviewerOutcome,
            PostRunReviewOutcome durableOutcome,
            long generation
    ) {
        PostRunReviewRecord review = review(generation);
        PostRunReviewClaim claim = claim(review, "worker-outcome-" + generation);
        FrozenPostRunEvidencePackage frozen = frozen(review, evidence(review.getTrajectoryId()));
        PostRunReviewerOutput output = new PostRunReviewerOutput(
                reviewerOutcome, List.of(), "summary", "rationale", "v-test", Map.of());
        stubFrozenPipeline(review, claim, frozen, PostRunPrefilterResult.reviewRequired("signal"),
                PostRunReviewPhase.REVIEWING);
        when(reviewer.review(frozen.evidence())).thenReturn(Mono.just(output));
        when(workRepository.saveReviewerOutput(eq(claim), anyString(), anyString())).thenReturn(Mono.just(true));
        if (reviewerOutcome == PostRunReviewOutcome.FAILED) {
            when(workRepository.fail(eq(claim), eq(PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT),
                    eq("rationale"), eq(false), eq(properties.getRetryDelay()), eq("[]")))
                    .thenReturn(Mono.just(true));
        } else {
            when(workRepository.complete(claim, durableOutcome, "summary", "[]")).thenReturn(Mono.just(true));
        }
        PostRunReviewRecord completed = completed(review);
        when(reviewService.get(review.getId())).thenReturn(Mono.just(completed));
        StepVerifier.create(runner.runClaim(claim, review)).expectNext(completed).verifyComplete();
    }

    private void assertPersistedOutputFailure(String json, String hash, long generation) {
        PostRunReviewRecord review = review(generation);
        review.setReviewerOutputJson(json);
        review.setReviewerOutputHash(hash);
        PostRunReviewClaim claim = claim(review, "worker-persisted-" + generation);
        FrozenPostRunEvidencePackage frozen = frozen(review, evidence(review.getTrajectoryId()));
        stubFrozenPipeline(review, claim, frozen, PostRunPrefilterResult.reviewRequired("signal"),
                PostRunReviewPhase.OUTPUT_PERSISTED);
        when(workRepository.fail(eq(claim), eq(PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT),
                anyString(), eq(false), eq(properties.getRetryDelay()), eq("[]"))).thenReturn(Mono.just(true));
        PostRunReviewRecord failed = completed(review);
        when(reviewService.get(review.getId())).thenReturn(Mono.just(failed));
        StepVerifier.create(runner.runClaim(claim, review)).expectNext(failed).verifyComplete();
    }

    private void assertReviewerFailure(Throwable failure, String failureType, boolean retryable, long generation) {
        PostRunReviewRecord review = review(generation);
        PostRunReviewClaim claim = claim(review, "worker-failure-" + generation);
        FrozenPostRunEvidencePackage frozen = frozen(review, evidence(review.getTrajectoryId()));
        stubFrozenPipeline(review, claim, frozen, PostRunPrefilterResult.reviewRequired("signal"),
                PostRunReviewPhase.REVIEWING);
        when(reviewer.review(frozen.evidence())).thenReturn(Mono.error(failure));
        when(workRepository.fail(eq(claim), eq(failureType), anyString(), eq(retryable),
                eq(properties.getRetryDelay()), eq("[]"))).thenReturn(Mono.just(true));
        PostRunReviewRecord failed = completed(review);
        when(reviewService.get(review.getId())).thenReturn(Mono.just(failed));
        StepVerifier.create(runner.runClaim(claim, review)).expectNext(failed).verifyComplete();
    }

    private PostRunReviewRecord completed(PostRunReviewRecord source) {
        PostRunReviewRecord completed = review(source.getGeneration());
        completed.setId(source.getId());
        completed.setTrajectoryId(source.getTrajectoryId());
        completed.setStatus(PostRunReviewStatus.COMPLETED.name());
        completed.setOutcome(PostRunReviewOutcome.NOT_EVALUATED.name());
        return completed;
    }

    private PostRunReviewRecord review(long generation) {
        PostRunReviewRecord review = new PostRunReviewRecord();
        review.setId(UUID.randomUUID());
        review.setTrajectoryId(UUID.randomUUID());
        review.setGeneration(generation);
        review.setStatus(PostRunReviewStatus.RUNNING.name());
        review.setSessionId(UUID.randomUUID().toString());
        review.setRuntimeModeId("TMS_WORKER");
        review.setRuntimeModeFingerprint("mode-fp");
        review.setReviewerVersion("v-test");
        return review;
    }

    private PostRunReviewClaim claim(PostRunReviewRecord review, String worker) {
        return new PostRunReviewClaim(
                review.getId(), review.getGeneration(), UUID.randomUUID(), worker,
                Instant.now().plusSeconds(120), 1
        );
    }

    private CompletedRunEvidence trajectory(UUID id) {
        return new CompletedRunEvidence(
                id, null, UUID.randomUUID(), "AGENT", "COMPLETED", 1,
                "final", false, null, null, Instant.now(),
                List.of(Map.of("event", "final")), "REAL", "VERIFIED",
                "a".repeat(64), false, true, null, null, Map.of()
        );
    }

    private PostRunEvidencePackage evidence(UUID trajectoryId) {
        return new PostRunEvidencePackage(
                trajectoryId, null, "agent_runtime", "COMPLETED", false, "final", 1,
                "AGENT", "TMS_WORKER", "mode-fp", List.of("trace:0"), List.of(),
                List.of(PostRunReviewSignal.MEMORY_PROPOSED), Map.of(),
                PostRunEvidenceProvenance.REAL
        );
    }

    private FrozenPostRunEvidencePackage frozen(
            PostRunReviewRecord review,
            PostRunEvidencePackage evidence
    ) {
        return new FrozenPostRunEvidencePackage(
                UUID.randomUUID(), review.getId(), review.getTrajectoryId(),
                "post-run-evidence-v1", "REAL", "VERIFIED", "COMPLETE", true,
                "a".repeat(64), "b".repeat(64), Instant.now(), List.of(scopeItem(review)), evidence, true
        );
    }

    private PostRunEvidenceItem scopeItem(PostRunReviewRecord review) {
        Instant observedAt = Instant.parse("2026-07-03T00:00:00Z");
        return new PostRunEvidenceItem(
                UUID.randomUUID(),
                2,
                "SCOPE_BINDING",
                review.getTrajectoryId() + "#scope",
                "post-run-evidence-v1",
                "c".repeat(64),
                "VERIFIED",
                "TEST",
                observedAt,
                observedAt.plus(Duration.ofDays(30)),
                Map.of(
                        "tenantId", review.getTenantId() == null ? "" : review.getTenantId(),
                        "projectId", review.getProjectId() == null ? "" : review.getProjectId(),
                        "workspaceId", review.getWorkspaceId() == null ? "" : review.getWorkspaceId(),
                        "sessionId", review.getSessionId() == null ? "" : review.getSessionId(),
                        "runtimeModeId", review.getRuntimeModeId() == null ? "" : review.getRuntimeModeId(),
                        "runtimeModeFingerprint", review.getRuntimeModeFingerprint() == null
                                ? ""
                                : review.getRuntimeModeFingerprint(),
                        "bindingStatus", "VERIFIED"
                ),
                "d".repeat(64)
        );
    }

    private PostRunReviewerOutput output() {
        return new PostRunReviewerOutput(
                PostRunReviewOutcome.CANDIDATES_CREATED,
                List.of(new PostRunReviewerDecision(
                        PostRunReviewDecisionType.MEMORY_CANDIDATE,
                        "memory:project", "Title", "Summary", "Rationale",
                        Map.of(), Map.of(), 0.9, List.of("trace:0"), List.of()
                )),
                "summary", "rationale", "v-test", Map.of()
        );
    }

    private PostRunCandidateRoutingResult routing() {
        return new PostRunCandidateRoutingResult(List.of(new PostRunCandidateRef(
                "agent_learning_candidate", UUID.randomUUID().toString(), "MEMORY_CANDIDATE",
                "memory:project", "CREATED", "created"
        )));
    }

    private String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
