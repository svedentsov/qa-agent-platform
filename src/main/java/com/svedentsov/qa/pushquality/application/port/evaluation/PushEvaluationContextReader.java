package com.svedentsov.qa.pushquality.application.port.evaluation;

import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.ReusableSemanticResultSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.CorpusRow;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reads immutable input context required by an evaluation stage.
 */
public interface PushEvaluationContextReader {

    record DeterministicRuleIdentity(String ruleCode, String ruleVersion) {
        public DeterministicRuleIdentity {
            if (ruleCode == null || !ruleCode.matches("[A-Z][A-Z0-9_]{1,99}")
                || ruleVersion == null
                || !ruleVersion.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,79}")) {
                throw new IllegalArgumentException(
                    "persisted deterministic rule identity is invalid"
                );
            }
        }
    }

    Mono<EvaluationContext> loadEvaluationContext(UUID projectId, UUID runId);

    /**
     * Loads only validated semantic result projections from a completed source
     * run. Implementations must not return source content or raw provider
     * exchanges.
     */
    Mono<Map<Integer, ReusableSemanticResultSnapshot>>
        loadReusableSemanticResults(UUID projectId, UUID sourceRunId);

    Mono<Boolean> verifyPersistedCorrection(
        EvaluationContext context
    );

    Mono<EvaluationContext> loadCompletedEvaluationContext(
        UUID projectId,
        UUID runId
    );

    Mono<EvaluationContext> loadAggregationContext(
        UUID projectId,
        UUID runId
    );

    Mono<List<CorpusRow>> loadCorpusRows(UUID projectId, UUID runId);

    /** Read-only rule identities from one immutable, completed audit row evaluation. */
    Mono<List<DeterministicRuleIdentity>> loadDeterministicRuleIdentities(
        UUID projectId,
        UUID runId,
        UUID rowEvaluationId
    );
}
