package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryHashing;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.LearningEvaluationResultPort;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/** Reads a frozen, positive learning proof instead of accepting evaluation data from an API caller. */
@Component
final class AgentLearningCanaryEvaluationAdapter implements LearningEvaluationResultPort {

    private static final Duration PROOF_VALIDITY = Duration.ofDays(8);

    private final AgentLearningCandidateRepository candidateRepository;
    private final AgentLearningEvaluationRunRepository evaluationRepository;
    private final ObjectMapper objectMapper;
    private final CanaryHashing hashing;

    AgentLearningCanaryEvaluationAdapter(
            AgentLearningCandidateRepository candidateRepository,
            AgentLearningEvaluationRunRepository evaluationRepository,
            ObjectMapper objectMapper,
            CanaryHashing hashing
    ) {
        this.candidateRepository = candidateRepository;
        this.evaluationRepository = evaluationRepository;
        this.objectMapper = objectMapper;
        this.hashing = hashing;
    }

    @Override
    public Mono<EvaluationReadResult> read(EvaluationQuery query) {
        if (query == null || !hashing.evaluationQueryHash(query).equals(query.queryHash())) {
            return Mono.just(EvaluationReadResult.unavailable(query == null ? Instant.now() : query.asOf()));
        }
        return candidateRepository.findById(query.candidate().candidateId())
                .filter(candidate -> matchesFrozenCandidate(query, candidate))
                .flatMap(candidate -> evaluationRepository
                        .findByCandidateIdOrderByCreatedAtDesc(candidate.getId())
                        .next()
                        .map(run -> present(query, candidate, run)))
                .switchIfEmpty(Mono.just(EvaluationReadResult.missing(query.asOf())));
    }

    private boolean matchesFrozenCandidate(EvaluationQuery query, AgentLearningCandidate candidate) {
        try {
            CandidateVersion expected = AgentLearningCanaryProjection.candidate(
                    candidate, query.candidate().ownerSubject());
            return AgentLearningCanaryProjection.scope(candidate).equals(query.scope())
                    && expected.equals(query.candidate())
                    && AgentLearningEvaluationIntegrity.sha256Value(candidate.getFrozenCandidateHash())
                    && candidate.getFrozenCandidateRevisionId() != null;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private EvaluationReadResult present(
            EvaluationQuery query,
            AgentLearningCandidate candidate,
            AgentLearningEvaluationRun run
    ) {
        Instant evaluatedAt = run.getFinishedAt() == null ? run.getCreatedAt() : run.getFinishedAt();
        if (evaluatedAt == null) {
            return EvaluationReadResult.unavailable(query.asOf());
        }
        EvaluationVerdict verdict = AgentLearningEvaluationIntegrity.isPositivePromotionProof(candidate, run)
                ? EvaluationVerdict.PASSED
                : failedVerdict(run);
        String sourceHash = sourceHash(candidate, run);
        EvaluationSnapshot draft = new EvaluationSnapshot(
                run.getId(),
                evaluationVersion(run),
                query.scope(),
                query.candidate(),
                verdict,
                AgentLearningCanaryProjection.baselineVersionRef(run),
                "evaluation://agent-learning/" + run.getId() + "/" + sourceHash,
                sourceHash,
                evaluatedAt,
                evaluatedAt.plus(PROOF_VALIDITY),
                ZERO_SHA256
        );
        EvaluationSnapshot snapshot = new EvaluationSnapshot(
                draft.evaluationId(), draft.evaluationVersion(), draft.scope(), draft.candidate(),
                draft.verdict(), draft.baselineVersionRef(), draft.immutableResultRef(),
                draft.sourceResultHash(), draft.evaluatedAt(), draft.validUntil(),
                hashing.evaluationSnapshotHash(draft)
        );
        return new EvaluationReadResult(EvaluationReadStatus.PRESENT, snapshot, query.asOf(), "PRESENT");
    }

    private EvaluationVerdict failedVerdict(AgentLearningEvaluationRun run) {
        if (AgentLearningEvaluationStatus.NOT_EVALUATED.name().equals(run.getStatus())) {
            return EvaluationVerdict.NOT_EVALUATED;
        }
        return EvaluationVerdict.FAILED;
    }

    private String evaluationVersion(AgentLearningEvaluationRun run) {
        String value = run.getEvaluatorVersion();
        return value == null || value.isBlank() || value.length() > 80
                ? "agent-learning-evaluation-v1"
                : value.trim();
    }

    private String sourceHash(AgentLearningCandidate candidate, AgentLearningEvaluationRun run) {
        Map<String, Object> proof = new LinkedHashMap<>();
        proof.put("candidateId", string(candidate.getId()));
        proof.put("candidateRevisionId", string(run.getCandidateRevisionId()));
        proof.put("candidateRevisionHash", string(run.getCandidateRevisionHash()));
        proof.put("candidateArtifactHash", string(run.getCandidateArtifactHash()));
        proof.put("candidateArtifactVerificationStatus", string(run.getCandidateArtifactVerificationStatus()));
        proof.put("evaluationId", string(run.getId()));
        proof.put("evaluationSetId", string(run.getEvaluationSetId()));
        proof.put("evaluationSetHash", string(run.getEvaluationSetHash()));
        proof.put("evaluatorVersion", string(run.getEvaluatorVersion()));
        proof.put("baselineVersionRef", string(run.getBaselineVersionRef()));
        proof.put("candidateVersionRef", string(run.getCandidateVersionRef()));
        proof.put("status", string(run.getStatus()));
        proof.put("gateVerdict", string(run.getGateVerdict()));
        proof.put("sampleSize", run.getSampleSize());
        proof.put("scoreDelta", run.getScoreDelta());
        proof.put("minimumScoreDelta", run.getMinimumScoreDelta());
        proof.put("confidenceLowerBound", run.getConfidenceLowerBound());
        proof.put("confidenceConditionMet", Boolean.TRUE.equals(run.getConfidenceConditionMet()));
        proof.put("hardFailuresJson", string(run.getHardFailuresJson()));
        proof.put("finishedAt", string(run.getFinishedAt()));
        return AgentLearningEvaluationIntegrity.sha256(
                AgentLearningEvaluationIntegrity.canonicalJson(proof, objectMapper));
    }

    private String string(Object value) {
        return value == null ? "" : value.toString();
    }
}
