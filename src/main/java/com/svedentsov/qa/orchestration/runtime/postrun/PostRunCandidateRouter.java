package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidate;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateRepository;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateRequest;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateService;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningCandidateType;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Post Run Candidate Router, используемый в контуре post-run анализа agent runtime.
 */
@Service
public class PostRunCandidateRouter {

    private final AgentLearningCandidateService candidateService;
    private final AgentLearningCandidateRepository candidateRepository;

    public PostRunCandidateRouter(
            AgentLearningCandidateService candidateService,
            AgentLearningCandidateRepository candidateRepository
    ) {
        this.candidateService = candidateService;
        this.candidateRepository = candidateRepository;
    }

    public Mono<PostRunCandidateRoutingResult> route(
            PostRunReviewRecord review,
            PostRunEvidencePackage evidence,
            PostRunReviewerOutput output
    ) {
        if (output == null || output.decisions().isEmpty()) {
            return Mono.just(new PostRunCandidateRoutingResult(java.util.List.of()));
        }
        return Flux.fromIterable(output.decisions())
                .concatMap(decision -> routeDecision(review, evidence, decision)
                        .onErrorResume(error -> Mono.just(failedRef(decision, error))))
                .collectList()
                .map(PostRunCandidateRoutingResult::new);
    }

    private Mono<PostRunCandidateRef> routeDecision(
            PostRunReviewRecord review,
            PostRunEvidencePackage evidence,
            PostRunReviewerDecision decision
    ) {
        AgentLearningCandidateType candidateType = candidateType(decision.type());
        UUID trajectoryId = trajectoryId(review, evidence);
        String targetRef = decision.targetRef();
        return candidateRepository.findFirstBySourceTrajectoryIdAndCandidateTypeAndTargetRefOrderByCreatedAtDesc(
                        trajectoryId,
                        candidateType.name(),
                        targetRef
                )
                .map(existing -> duplicateRef(decision, existing))
                .switchIfEmpty(Mono.defer(() -> candidateService.create(request(review, evidence, decision, candidateType))
                        .map(saved -> createdRef(decision, saved))));
    }

    private AgentLearningCandidateRequest request(
            PostRunReviewRecord review,
            PostRunEvidencePackage evidence,
            PostRunReviewerDecision decision,
            AgentLearningCandidateType candidateType
    ) {
        UUID trajectoryId = trajectoryId(review, evidence);
        return new AgentLearningCandidateRequest(
                candidateType,
                review == null ? null : review.getTenantId(),
                parseUuid(review == null ? null : review.getProjectId()),
                review == null ? null : review.getWorkspaceId(),
                parseUuid(review == null ? null : review.getSessionId()),
                null,
                trajectoryId,
                review == null ? null : review.getSourceTaskId(),
                "post-run-reviewer",
                decision.targetRef(),
                evidence == null ? null : evidence.runtimeModeId(),
                decision.summary(),
                decision.rationale(),
                patch(review, evidence, decision),
                risk(review, evidence, decision)
        );
    }

    private Map<String, Object> patch(
            PostRunReviewRecord review,
            PostRunEvidencePackage evidence,
            PostRunReviewerDecision decision
    ) {
        Map<String, Object> patch = new LinkedHashMap<>(decision.patch());
        patch.put("source", "post_run_review");
        patch.put("postRunDecisionType", decision.type().name());
        patch.put("targetRef", decision.targetRef());
        patch.put("title", decision.title());
        patch.put("summary", decision.summary());
        patch.put("evidenceRefs", decision.evidenceRefs());
        patch.put("trajectoryId", String.valueOf(trajectoryId(review, evidence)));
        if (evidence != null) {
            patch.put("signals", evidence.signals().stream().map(Enum::name).toList());
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(patch);
    }

    private Map<String, Object> risk(
            PostRunReviewRecord review,
            PostRunEvidencePackage evidence,
            PostRunReviewerDecision decision
    ) {
        Map<String, Object> risk = new LinkedHashMap<>(decision.risk());
        risk.put("source", "post_run_review");
        risk.put("confidence", decision.confidence());
        risk.put("autoApply", false);
        risk.putIfAbsent("scopeExpansion", false);
        risk.put("shadowMode", false);
        risk.put("postRunReviewId", review == null || review.getId() == null ? "" : review.getId().toString());
        risk.put("runtimeModeId", evidence == null ? "" : evidence.runtimeModeId());
        risk.put("runtimeModeFingerprint", evidence == null ? "" : evidence.runtimeModeFingerprint());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(risk);
    }

    private AgentLearningCandidateType candidateType(PostRunReviewDecisionType type) {
        return switch (type) {
            case MEMORY_CANDIDATE -> AgentLearningCandidateType.MEMORY_ENTRY;
            case SKILL_PATCH_CANDIDATE, NEW_SKILL_CANDIDATE -> AgentLearningCandidateType.SKILL_PATCH;
            case MODE_POLICY_RECOMMENDATION -> AgentLearningCandidateType.MODE_POLICY_TUNING;
            case TEST_GAP -> AgentLearningCandidateType.TEST_MATRIX_UPDATE;
            case DOC_GAP, INCIDENT_PATTERN -> AgentLearningCandidateType.PROMPT_PATCH;
            case NO_OP -> throw new IllegalArgumentException("NO_OP cannot be routed as a candidate");
        };
    }

    private UUID trajectoryId(PostRunReviewRecord review, PostRunEvidencePackage evidence) {
        if (review != null && review.getTrajectoryId() != null) {
            return review.getTrajectoryId();
        }
        return evidence == null ? null : evidence.trajectoryId();
    }

    private PostRunCandidateRef createdRef(PostRunReviewerDecision decision, AgentLearningCandidate candidate) {
        return new PostRunCandidateRef(
                "agent_learning_candidate",
                candidate == null || candidate.getId() == null ? "" : candidate.getId().toString(),
                decision.type().name(),
                decision.targetRef(),
                "CREATED",
                "Learning candidate created"
        );
    }

    private PostRunCandidateRef duplicateRef(PostRunReviewerDecision decision, AgentLearningCandidate candidate) {
        return new PostRunCandidateRef(
                "agent_learning_candidate",
                candidate == null || candidate.getId() == null ? "" : candidate.getId().toString(),
                decision.type().name(),
                decision.targetRef(),
                "DUPLICATE",
                "Existing candidate reused"
        );
    }

    private PostRunCandidateRef failedRef(PostRunReviewerDecision decision, Throwable error) {
        return new PostRunCandidateRef(
                "agent_learning_candidate",
                "",
                decision == null || decision.type() == null ? "" : decision.type().name(),
                decision == null ? "" : decision.targetRef(),
                "FAILED",
                AgentRuntimeLogSanitizer.errorSummary(error)
        );
    }

    private UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
