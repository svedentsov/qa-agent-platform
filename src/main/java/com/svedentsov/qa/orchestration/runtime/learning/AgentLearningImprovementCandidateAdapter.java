package com.svedentsov.qa.orchestration.runtime.learning;

import com.svedentsov.qa.orchestration.improvement.contract.ImprovementCandidateDraft;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementCandidateReceipt;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementCandidateSink;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Learning storage adapter for the neutral improvement-candidate boundary. */
@Component
public class AgentLearningImprovementCandidateAdapter implements ImprovementCandidateSink {

    private final AgentLearningCandidateService candidateService;
    private final AgentLearningCandidateRepository candidateRepository;

    public AgentLearningImprovementCandidateAdapter(
            AgentLearningCandidateService candidateService,
            AgentLearningCandidateRepository candidateRepository
    ) {
        this.candidateService = candidateService;
        this.candidateRepository = candidateRepository;
    }

    @Override
    public Mono<ImprovementCandidateReceipt> createOrReuse(ImprovementCandidateDraft draft) {
        AgentLearningCandidateType type = AgentLearningCandidateType.valueOf(draft.candidateType());
        return candidateRepository
                .findFirstBySourceTrajectoryIdAndCandidateTypeAndTargetRefOrderByCreatedAtDesc(
                        draft.sourceTrajectoryId(), type.name(), draft.targetRef())
                .flatMap(existing -> reusable(existing, draft)
                        ? Mono.just(receipt(existing, "DUPLICATE", "Existing candidate reused"))
                        : Mono.error(new IllegalStateException(
                        "existing_candidate_has_different_or_unverified_evidence")))
                .switchIfEmpty(Mono.defer(() -> candidateService.create(request(draft, type))
                        .map(saved -> receipt(saved, "CREATED", "Learning candidate created"))
                        .onErrorResume(DataIntegrityViolationException.class, conflict ->
                                candidateRepository
                                        .findFirstBySourceTrajectoryIdAndCandidateTypeAndTargetRefOrderByCreatedAtDesc(
                                                draft.sourceTrajectoryId(), type.name(), draft.targetRef())
                                        .flatMap(existing -> reusable(existing, draft)
                                                ? Mono.just(receipt(existing, "DUPLICATE", "Existing candidate reused"))
                                                : Mono.error(new IllegalStateException(
                                                "concurrent_candidate_has_different_or_unverified_evidence")))
                                        .switchIfEmpty(Mono.error(conflict)))));
    }

    private AgentLearningCandidateRequest request(
            ImprovementCandidateDraft draft,
            AgentLearningCandidateType type
    ) {
        return new AgentLearningCandidateRequest(
                type,
                draft.scope().tenantId(),
                uuid(draft.scope().projectId(), "projectId"),
                draft.scope().workspaceId(),
                uuid(draft.scope().sessionId(), "sessionId"),
                null,
                draft.sourceTrajectoryId(),
                draft.sourceExecutionId(),
                draft.sourceAgent(),
                draft.targetRef(),
                draft.runtimeModeId(),
                draft.summary(),
                draft.rationale(),
                draft.patch(),
                draft.risk(),
                draft.evidencePackageId(),
                draft.evidencePackageHash(),
                draft.evidenceItemIds()
        );
    }

    private boolean reusable(AgentLearningCandidate candidate, ImprovementCandidateDraft draft) {
        return candidate != null
                && draft.evidencePackageId().equals(candidate.getEvidencePackageId())
                && draft.evidencePackageHash().equals(candidate.getEvidencePackageHash())
                && "VERIFIED_IMMUTABLE_EVIDENCE".equals(candidate.getIntegrityStatus())
                && !Boolean.TRUE.equals(candidate.getExcludedFromLearning());
    }

    private ImprovementCandidateReceipt receipt(
            AgentLearningCandidate candidate,
            String status,
            String message
    ) {
        return new ImprovementCandidateReceipt(
                candidate == null || candidate.getId() == null ? "" : candidate.getId().toString(),
                status,
                message
        );
    }

    private UUID uuid(String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(field + " must be a canonical UUID", error);
        }
    }
}
