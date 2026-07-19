package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementCandidateDraft;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementCandidateReceipt;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementCandidateSink;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidate;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateRepository;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateRequest;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateService;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateType;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningImprovementCandidateAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostRunCandidateRouterTest {

    private AgentLearningCandidateService candidateService;
    private AgentLearningCandidateRepository candidateRepository;
    private PostRunCandidateRouter router;
    private UUID evidencePackageId;

    @BeforeEach
    void setUp() {
        candidateService = mock(AgentLearningCandidateService.class);
        candidateRepository = mock(AgentLearningCandidateRepository.class);
        router = new PostRunCandidateRouter(new AgentLearningImprovementCandidateAdapter(
                candidateService, candidateRepository));
        evidencePackageId = UUID.randomUUID();
    }

    @Test
    void routesReviewerDecisionsToDraftLearningCandidates() {
        when(candidateRepository.findFirstBySourceTrajectoryIdAndCandidateTypeAndTargetRefOrderByCreatedAtDesc(
                any(UUID.class),
                anyString(),
                anyString()
        )).thenReturn(Mono.empty());
        when(candidateService.create(any())).thenAnswer(invocation -> Mono.just(candidate(UUID.randomUUID())));

        PostRunCandidateRoutingResult result = route(output(
                decision(PostRunReviewDecisionType.MEMORY_CANDIDATE, "memory:project"),
                decision(PostRunReviewDecisionType.SKILL_PATCH_CANDIDATE, "skill:api-e2e")
        ));

        assertThat(result).isNotNull();
        assertThat(result.refs()).hasSize(2);
        assertThat(result.hasCandidates()).isTrue();
        assertThat(result.hasFailures()).isFalse();
        assertThat(result.refsJson(new ObjectMapper())).contains("MEMORY_CANDIDATE", "SKILL_PATCH_CANDIDATE");

        ArgumentCaptor<AgentLearningCandidateRequest> captor = ArgumentCaptor.forClass(AgentLearningCandidateRequest.class);
        verify(candidateService, org.mockito.Mockito.times(2)).create(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(AgentLearningCandidateRequest::candidateType)
                .containsExactly(AgentLearningCandidateType.MEMORY_ENTRY, AgentLearningCandidateType.SKILL_PATCH);
        assertThat(captor.getAllValues().getFirst().patch())
                .containsEntry("postRunDecisionType", PostRunReviewDecisionType.MEMORY_CANDIDATE.name())
                .containsEntry("autoApply", false);
        assertThat(captor.getAllValues().getFirst().risk())
                .containsEntry("runtimeModeId", "TMS_WORKER")
                .containsEntry("runtimeModeFingerprint", "mode_fp")
                .containsEntry("autoApply", false)
                .containsEntry("scopeExpansion", false);
        assertThat(captor.getAllValues().getFirst().evidencePackageId()).isNotNull();
        assertThat(captor.getAllValues().getFirst().evidencePackageHash()).hasSize(64);
    }

    @Test
    void reusesDuplicateCandidateWithoutCreatingAnotherOne() {
        AgentLearningCandidate existing = candidate(UUID.randomUUID());
        when(candidateRepository.findFirstBySourceTrajectoryIdAndCandidateTypeAndTargetRefOrderByCreatedAtDesc(
                any(UUID.class),
                eq(AgentLearningCandidateType.MEMORY_ENTRY.name()),
                eq("memory:project")
        )).thenReturn(Mono.just(existing));

        PostRunCandidateRoutingResult result = route(output(
                decision(PostRunReviewDecisionType.MEMORY_CANDIDATE, "memory:project")
        ));

        assertThat(result).isNotNull();
        assertThat(result.refs()).hasSize(1);
        assertThat(result.refs().getFirst().status()).isEqualTo("DUPLICATE");
        assertThat(result.refs().getFirst().refId()).isEqualTo(existing.getId().toString());
        verify(candidateService, never()).create(any());
    }

    @Test
    void insertRaceReloadsCommittedCandidateInsteadOfRepeatingSideEffect() {
        AgentLearningCandidate winner = candidate(UUID.randomUUID());
        when(candidateRepository.findFirstBySourceTrajectoryIdAndCandidateTypeAndTargetRefOrderByCreatedAtDesc(
                any(UUID.class),
                eq(AgentLearningCandidateType.MEMORY_ENTRY.name()),
                eq("memory:project")
        )).thenReturn(Mono.empty(), Mono.just(winner));
        when(candidateService.create(any()))
                .thenReturn(Mono.error(new DataIntegrityViolationException("durable idempotency key won")));

        PostRunCandidateRoutingResult result = route(output(
                decision(PostRunReviewDecisionType.MEMORY_CANDIDATE, "memory:project")
        ));

        assertThat(result).isNotNull();
        assertThat(result.refs()).singleElement().satisfies(ref -> {
            assertThat(ref.status()).isEqualTo("DUPLICATE");
            assertThat(ref.refId()).isEqualTo(winner.getId().toString());
        });
        verify(candidateService).create(any());
    }

    @Test
    void keepsPartialSuccessWhenOneCandidateFails() {
        when(candidateRepository.findFirstBySourceTrajectoryIdAndCandidateTypeAndTargetRefOrderByCreatedAtDesc(
                any(UUID.class),
                anyString(),
                anyString()
        )).thenReturn(Mono.empty());
        when(candidateService.create(any())).thenAnswer(invocation -> {
            AgentLearningCandidateRequest request = invocation.getArgument(0);
            if ("memory:ok".equals(request.targetRef())) {
                return Mono.just(candidate(UUID.randomUUID()));
            }
            return Mono.error(new IllegalStateException("learning disabled token=SECRET_POSTRUN"));
        });

        PostRunCandidateRoutingResult result = route(output(
                decision(PostRunReviewDecisionType.MEMORY_CANDIDATE, "memory:ok"),
                decision(PostRunReviewDecisionType.TEST_GAP, "trajectory:test-gap")
        ));

        assertThat(result).isNotNull();
        assertThat(result.refs()).hasSize(2);
        assertThat(result.refs()).extracting(PostRunCandidateRef::status).containsExactly("CREATED", "FAILED");
        assertThat(result.hasCandidates()).isTrue();
        assertThat(result.hasFailures()).isTrue();
        assertThat(result.refs().get(1).message()).doesNotContain("SECRET_POSTRUN");
    }

    @Test
    void rejectsEveryIneligibleEvidencePathAndAllowsEmptyOutput() {
        PostRunReviewRecord review = review();
        PostRunEvidencePackage evidence = evidence();
        FrozenPostRunEvidencePackage frozen = frozen(review, evidence, true, true);

        StepVerifier.create(router.route(review, evidence, output(
                        decision(PostRunReviewDecisionType.MEMORY_CANDIDATE, "memory:x"))))
                .expectErrorSatisfies(error -> assertThat(error).hasMessageContaining("not_eligible"))
                .verify();
        StepVerifier.create(router.route(review, (FrozenPostRunEvidencePackage) null, output(
                        decision(PostRunReviewDecisionType.MEMORY_CANDIDATE, "memory:x"))))
                .expectError(IllegalStateException.class)
                .verify();
        StepVerifier.create(router.route(review, frozen(review, evidence, true, false), output(
                        decision(PostRunReviewDecisionType.MEMORY_CANDIDATE, "memory:x"))))
                .expectError(IllegalStateException.class)
                .verify();

        PostRunEvidencePackage incomplete = new PostRunEvidencePackage(
                evidence.trajectoryId(), null, "runtime", "COMPLETED", false, "done", 1,
                "AGENT", "TMS_WORKER", "mode_fp", List.of("event"), List.of(), List.of(), Map.of(),
                PostRunEvidenceProvenance.INCOMPLETE);
        StepVerifier.create(router.route(review, frozen(review, incomplete, true, true), output(
                        decision(PostRunReviewDecisionType.MEMORY_CANDIDATE, "memory:x"))))
                .expectError(IllegalStateException.class)
                .verify();

        StepVerifier.create(router.route(review, frozen, null))
                .assertNext(result -> assertThat(result.refs()).isEmpty())
                .verifyComplete();
        StepVerifier.create(router.route(review, frozen, output()))
                .assertNext(result -> assertThat(result.refs()).isEmpty())
                .verifyComplete();
    }

    @Test
    void mapsEveryDecisionTypeAndContainsNoOpAsFailedRef() {
        ImprovementCandidateSink sink = mock(ImprovementCandidateSink.class);
        PostRunCandidateRouter directRouter = new PostRunCandidateRouter(sink);
        when(sink.createOrReuse(any())).thenAnswer(invocation -> {
            ImprovementCandidateDraft draft = invocation.getArgument(0);
            return Mono.just(new ImprovementCandidateReceipt(
                    UUID.randomUUID().toString(), "CREATED", draft.candidateType()));
        });
        PostRunReviewRecord review = review();
        PostRunEvidencePackage evidence = evidence();
        FrozenPostRunEvidencePackage frozen = frozen(review, evidence, true, true);
        PostRunReviewerDecision[] decisions = java.util.Arrays.stream(PostRunReviewDecisionType.values())
                .map(type -> decision(type, "target:" + type.name().toLowerCase()))
                .toArray(PostRunReviewerDecision[]::new);

        PostRunCandidateRoutingResult result = directRouter.route(review, frozen, output(decisions)).block();

        assertThat(result.refs()).hasSize(PostRunReviewDecisionType.values().length);
        assertThat(result.refs()).filteredOn(ref -> "FAILED".equals(ref.status()))
                .singleElement().satisfies(ref -> assertThat(ref.decisionType()).isEqualTo("NO_OP"));
        ArgumentCaptor<ImprovementCandidateDraft> drafts = ArgumentCaptor.forClass(ImprovementCandidateDraft.class);
        verify(sink, org.mockito.Mockito.times(7)).createOrReuse(drafts.capture());
        assertThat(drafts.getAllValues()).extracting(ImprovementCandidateDraft::candidateType)
                .containsExactly(
                        "MEMORY_ENTRY", "SKILL_PATCH", "SKILL_PATCH", "MODE_POLICY_TUNING",
                        "TEST_MATRIX_UPDATE", "PROMPT_PATCH", "PROMPT_PATCH");
    }

    @Test
    void nullReviewFallsBackToEvidenceTrajectoryAndEmptyScope() {
        ImprovementCandidateSink sink = mock(ImprovementCandidateSink.class);
        PostRunCandidateRouter directRouter = new PostRunCandidateRouter(sink);
        when(sink.createOrReuse(any())).thenReturn(Mono.just(
                new ImprovementCandidateReceipt("candidate", "CREATED", "created")));
        PostRunEvidencePackage evidence = evidence();
        PostRunReviewRecord binding = review();
        FrozenPostRunEvidencePackage frozen = frozen(binding, evidence, true, true);

        StepVerifier.create(directRouter.route(null, frozen, output(
                        decision(PostRunReviewDecisionType.TEST_GAP, "test:gap"))))
                .assertNext(result -> assertThat(result.hasCandidates()).isTrue())
                .verifyComplete();

        ArgumentCaptor<ImprovementCandidateDraft> draft = ArgumentCaptor.forClass(ImprovementCandidateDraft.class);
        verify(sink).createOrReuse(draft.capture());
        assertThat(draft.getValue().sourceTrajectoryId()).isEqualTo(evidence.trajectoryId());
        assertThat(draft.getValue().scope().tenantId()).isNull();
        assertThat(draft.getValue().sourceExecutionId()).isNull();
        assertThat(draft.getValue().risk()).containsEntry("postRunReviewId", "");
    }

    private PostRunReviewerOutput output(PostRunReviewerDecision... decisions) {
        return new PostRunReviewerOutput(
                PostRunReviewOutcome.CANDIDATES_CREATED,
                List.of(decisions),
                "summary",
                "rationale",
                "v-test",
                Map.of()
        );
    }

    private PostRunCandidateRoutingResult route(PostRunReviewerOutput output) {
        PostRunReviewRecord review = review();
        PostRunEvidencePackage evidence = evidence();
        FrozenPostRunEvidencePackage frozen = frozen(review, evidence, true, true);
        return router.route(review, frozen, output).block();
    }

    private FrozenPostRunEvidencePackage frozen(
            PostRunReviewRecord review,
            PostRunEvidencePackage evidence,
            boolean productionEligible,
            boolean usableNow
    ) {
        return new FrozenPostRunEvidencePackage(
                evidencePackageId, review.getId(), review.getTrajectoryId(),
                "post-run-evidence-v1", "REAL", "VERIFIED", "COMPLETE", productionEligible,
                "a".repeat(64), "b".repeat(64), java.time.Instant.now(),
                List.of(new PostRunEvidenceItem(
                        UUID.randomUUID(), 0, "TRAJECTORY", review.getTrajectoryId().toString(),
                        "v1", "c".repeat(64), "VERIFIED", "DURABLE_DATABASE",
                        java.time.Instant.now(), null, Map.of(), "d".repeat(64)
                )),
                evidence,
                usableNow
        );
    }

    private PostRunReviewerDecision decision(PostRunReviewDecisionType type, String targetRef) {
        return new PostRunReviewerDecision(
                type,
                targetRef,
                "Title",
                "Candidate summary",
                "Candidate rationale",
                Map.of("autoApply", false),
                Map.of("confidence", 0.7),
                0.7,
                List.of("trace:0"),
                List.of("post-run")
        );
    }

    private AgentLearningCandidate candidate(UUID id) {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(id);
        candidate.setCandidateType(AgentLearningCandidateType.MEMORY_ENTRY.name());
        candidate.setTargetRef("memory:project");
        candidate.setEvidencePackageId(evidencePackageId);
        candidate.setEvidencePackageHash("a".repeat(64));
        candidate.setIntegrityStatus("VERIFIED_IMMUTABLE_EVIDENCE");
        candidate.setExcludedFromLearning(false);
        return candidate;
    }

    private PostRunReviewRecord review() {
        PostRunReviewRecord review = new PostRunReviewRecord();
        review.setId(UUID.randomUUID());
        review.setTrajectoryId(UUID.randomUUID());
        review.setSourceTaskId(UUID.randomUUID());
        review.setProjectId(UUID.randomUUID().toString());
        review.setSessionId(UUID.randomUUID().toString());
        review.setTenantId("tenant-1");
        review.setWorkspaceId("workspace-1");
        return review;
    }

    private PostRunEvidencePackage evidence() {
        return new PostRunEvidencePackage(
                UUID.randomUUID(),
                null,
                "agent_runtime",
                "COMPLETED",
                false,
                "final",
                1,
                "AGENT",
                "TMS_WORKER",
                "mode_fp",
                List.of("event"),
                List.of(),
                List.of(PostRunReviewSignal.MEMORY_PROPOSED),
                Map.of(),
                PostRunEvidenceProvenance.REAL
        );
    }
}
