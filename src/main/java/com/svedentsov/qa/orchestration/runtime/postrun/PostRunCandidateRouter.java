package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.ImprovementCandidateDraft;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementCandidateReceipt;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementCandidateSink;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementScope;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;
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

    private final ImprovementCandidateSink candidateSink;

    public PostRunCandidateRouter(ImprovementCandidateSink candidateSink) {
        this.candidateSink = candidateSink;
    }

    public Mono<PostRunCandidateRoutingResult> route(
            PostRunReviewRecord review,
            PostRunEvidencePackage evidence,
            PostRunReviewerOutput output
    ) {
        return route(review, null, evidence, output);
    }

    public Mono<PostRunCandidateRoutingResult> route(
            PostRunReviewRecord review,
            FrozenPostRunEvidencePackage frozen,
            PostRunReviewerOutput output
    ) {
        return route(review, frozen, frozen == null ? null : frozen.evidence(), output);
    }

    private Mono<PostRunCandidateRoutingResult> route(
            PostRunReviewRecord review,
            FrozenPostRunEvidencePackage frozen,
            PostRunEvidencePackage evidence,
            PostRunReviewerOutput output
    ) {
        if (frozen == null || !frozen.allowsProductionLearning()
                || evidence == null || !evidence.provenance().productionLearningEligible()) {
            return Mono.error(new IllegalStateException("post_run_evidence_not_eligible_for_learning"));
        }
        if (output == null || output.decisions().isEmpty()) {
            return Mono.just(new PostRunCandidateRoutingResult(java.util.List.of()));
        }
        return Flux.fromIterable(output.decisions())
                .concatMap(decision -> Mono.defer(() -> routeDecision(review, frozen, evidence, decision))
                        .onErrorResume(error -> Mono.just(failedRef(decision, error))))
                .collectList()
                .map(PostRunCandidateRoutingResult::new);
    }

    private Mono<PostRunCandidateRef> routeDecision(
            PostRunReviewRecord review,
            FrozenPostRunEvidencePackage frozen,
            PostRunEvidencePackage evidence,
            PostRunReviewerDecision decision
    ) {
        String candidateType = candidateType(decision.type());
        UUID trajectoryId = trajectoryId(review, evidence);
        return candidateSink.createOrReuse(request(
                        review, frozen, evidence, decision, candidateType, trajectoryId))
                .map(receipt -> candidateRef(decision, receipt));
    }

    private ImprovementCandidateDraft request(
            PostRunReviewRecord review,
            FrozenPostRunEvidencePackage frozen,
            PostRunEvidencePackage evidence,
            PostRunReviewerDecision decision,
            String candidateType,
            UUID trajectoryId
    ) {
        return new ImprovementCandidateDraft(
                candidateType,
                new ImprovementScope(
                        review == null ? null : review.getTenantId(),
                        review == null ? null : review.getProjectId(),
                        review == null ? null : review.getWorkspaceId(),
                        review == null ? null : review.getSessionId()
                ),
                trajectoryId,
                review == null ? null : review.getSourceTaskId(),
                "post-run-reviewer",
                decision.targetRef(),
                evidence == null ? null : evidence.runtimeModeId(),
                decision.summary(),
                decision.rationale(),
                patch(review, frozen, evidence, decision),
                risk(review, frozen, evidence, decision),
                frozen.packageId(),
                frozen.snapshotHash(),
                frozen.itemIds()
        );
    }

    private Map<String, Object> patch(
            PostRunReviewRecord review,
            FrozenPostRunEvidencePackage frozen,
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
        patch.put("evidencePackageId", frozen.packageId().toString());
        patch.put("evidencePackageHash", frozen.snapshotHash());
        patch.put("evidenceItemIds", frozen.itemIds().stream().map(UUID::toString).toList());
        if (evidence != null) {
            patch.put("signals", evidence.signals().stream().map(Enum::name).toList());
            patch.put("evidenceProvenance", evidence.provenance().name());
            patch.put("productionLearningEligible", evidence.provenance().productionLearningEligible());
        }
        return ImprovementContractValues.immutableMap(patch);
    }

    private Map<String, Object> risk(
            PostRunReviewRecord review,
            FrozenPostRunEvidencePackage frozen,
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
        risk.put("evidenceProvenance", evidence == null ? "" : evidence.provenance().name());
        risk.put("productionLearningEligible", evidence != null && evidence.provenance().productionLearningEligible());
        risk.put("immutableEvidencePackage", true);
        risk.put("evidencePackageId", frozen.packageId().toString());
        risk.put("evidencePackageHash", frozen.snapshotHash());
        return ImprovementContractValues.immutableMap(risk);
    }

    private String candidateType(PostRunReviewDecisionType type) {
        return switch (type) {
            case MEMORY_CANDIDATE -> "MEMORY_ENTRY";
            case SKILL_PATCH_CANDIDATE, NEW_SKILL_CANDIDATE -> "SKILL_PATCH";
            case MODE_POLICY_RECOMMENDATION -> "MODE_POLICY_TUNING";
            case TEST_GAP -> "TEST_MATRIX_UPDATE";
            case DOC_GAP, INCIDENT_PATTERN -> "PROMPT_PATCH";
            case NO_OP -> throw new IllegalArgumentException("NO_OP cannot be routed as a candidate");
        };
    }

    private UUID trajectoryId(PostRunReviewRecord review, PostRunEvidencePackage evidence) {
        if (review != null && review.getTrajectoryId() != null) {
            return review.getTrajectoryId();
        }
        return evidence == null ? null : evidence.trajectoryId();
    }

    private PostRunCandidateRef candidateRef(
            PostRunReviewerDecision decision,
            ImprovementCandidateReceipt receipt
    ) {
        return new PostRunCandidateRef(
                "agent_learning_candidate",
                receipt == null ? "" : receipt.candidateId(),
                decision.type().name(),
                decision.targetRef(),
                receipt == null ? "FAILED" : receipt.status(),
                receipt == null ? "Candidate sink returned no receipt" : receipt.message()
        );
    }

    private PostRunCandidateRef failedRef(PostRunReviewerDecision decision, Throwable error) {
        return new PostRunCandidateRef(
                "agent_learning_candidate",
                "",
                decision == null || decision.type() == null ? "" : decision.type().name(),
                decision == null ? "" : decision.targetRef(),
                "FAILED",
                ImprovementContractValues.safeErrorSummary(error)
        );
    }

}
