package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidate;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateRepository;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateRequest;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateService;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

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

    @BeforeEach
    void setUp() {
        candidateService = mock(AgentLearningCandidateService.class);
        candidateRepository = mock(AgentLearningCandidateRepository.class);
        router = new PostRunCandidateRouter(candidateService, candidateRepository);
    }

    @Test
    void routesReviewerDecisionsToDraftLearningCandidates() {
        when(candidateRepository.findFirstBySourceTrajectoryIdAndCandidateTypeAndTargetRefOrderByCreatedAtDesc(
                any(UUID.class),
                anyString(),
                anyString()
        )).thenReturn(Mono.empty());
        when(candidateService.create(any())).thenAnswer(invocation -> Mono.just(candidate(UUID.randomUUID())));

        PostRunCandidateRoutingResult result = router.route(review(), evidence(), output(
                decision(PostRunReviewDecisionType.MEMORY_CANDIDATE, "memory:project"),
                decision(PostRunReviewDecisionType.SKILL_PATCH_CANDIDATE, "skill:api-e2e")
        )).block();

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
    }

    @Test
    void reusesDuplicateCandidateWithoutCreatingAnotherOne() {
        AgentLearningCandidate existing = candidate(UUID.randomUUID());
        when(candidateRepository.findFirstBySourceTrajectoryIdAndCandidateTypeAndTargetRefOrderByCreatedAtDesc(
                any(UUID.class),
                eq(AgentLearningCandidateType.MEMORY_ENTRY.name()),
                eq("memory:project")
        )).thenReturn(Mono.just(existing));

        PostRunCandidateRoutingResult result = router.route(review(), evidence(), output(
                decision(PostRunReviewDecisionType.MEMORY_CANDIDATE, "memory:project")
        )).block();

        assertThat(result).isNotNull();
        assertThat(result.refs()).hasSize(1);
        assertThat(result.refs().getFirst().status()).isEqualTo("DUPLICATE");
        assertThat(result.refs().getFirst().refId()).isEqualTo(existing.getId().toString());
        verify(candidateService, never()).create(any());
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

        PostRunCandidateRoutingResult result = router.route(review(), evidence(), output(
                decision(PostRunReviewDecisionType.MEMORY_CANDIDATE, "memory:ok"),
                decision(PostRunReviewDecisionType.TEST_GAP, "trajectory:test-gap")
        )).block();

        assertThat(result).isNotNull();
        assertThat(result.refs()).hasSize(2);
        assertThat(result.refs()).extracting(PostRunCandidateRef::status).containsExactly("CREATED", "FAILED");
        assertThat(result.hasCandidates()).isTrue();
        assertThat(result.hasFailures()).isTrue();
        assertThat(result.refs().get(1).message()).doesNotContain("SECRET_POSTRUN");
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
                Map.of()
        );
    }
}
