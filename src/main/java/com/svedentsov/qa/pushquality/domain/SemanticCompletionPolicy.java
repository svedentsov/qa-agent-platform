package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .SemanticState;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .EvaluatorResultEnvelope;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.row
        .PushRowEvaluationContractPolicy.bounded;
import static com.svedentsov.qa.pushquality.domain.row
        .PushRowEvaluationContractPolicy.machineCode;
import static com.svedentsov.qa.pushquality.domain.row
        .PushRowEvaluationContractPolicy.requireHash;

/** Safe row-level semantic projection without hidden test-corpus state. */
record SemanticCompletionPolicy(
        SemanticState state,
        CacheStatus cacheStatus,
        UUID latestSemanticExecutionId,
        String promptVersion,
        String rubricVersion,
        String modelCapabilityProfileVersion,
        String modelFingerprint,
        String failureCode,
        int acceptedFindingCount,
        boolean freshVerificationRequired,
        boolean reviewRequired,
        List<EvaluatorResultEnvelope> evaluatorResults
) {

    SemanticCompletionPolicy {
        state = Objects.requireNonNull(state, "state");
        cacheStatus = Objects.requireNonNull(cacheStatus, "cacheStatus");
        evaluatorResults = List.copyOf(
                evaluatorResults == null ? List.of() : evaluatorResults
        );
        validateEvaluatorResultCoverage(evaluatorResults);
        if (state == SemanticState.NOT_REQUESTED) {
            if (latestSemanticExecutionId != null
                    || promptVersion != null
                    || rubricVersion != null
                    || modelCapabilityProfileVersion != null
                    || modelFingerprint != null
                    || failureCode != null
                    || acceptedFindingCount != 0
                    || freshVerificationRequired
                    || reviewRequired
                    || !evaluatorResults.isEmpty()) {
                throw new IllegalArgumentException(
                        "not-requested semantic completion is invalid"
                );
            }
        } else {
            if (state != SemanticState.PARTIAL
                    && state != SemanticState.COMPLETED) {
                throw new IllegalArgumentException(
                        "semantic completion state is unsupported"
                );
            }
            promptVersion = bounded(promptVersion, "promptVersion", 80);
            rubricVersion = bounded(rubricVersion, "rubricVersion", 80);
            modelCapabilityProfileVersion = bounded(
                    modelCapabilityProfileVersion,
                    "modelCapabilityProfileVersion",
                    80
            );
            if (modelFingerprint != null) {
                requireHash(modelFingerprint, "modelFingerprint");
            }
            if (failureCode != null) {
                failureCode = machineCode(failureCode, "failureCode");
            }
            if (state == SemanticState.PARTIAL) {
                if (acceptedFindingCount != 0
                        || !freshVerificationRequired
                        || !reviewRequired) {
                    throw new IllegalArgumentException(
                            "partial semantic completion must remain untrusted"
                    );
                }
            } else if (acceptedFindingCount < 0
                    || freshVerificationRequired
                    || failureCode != null) {
                throw new IllegalArgumentException(
                        "completed semantic result is invalid"
                );
            }
        }
    }

    static SemanticCompletionPolicy notRequested() {
        return new SemanticCompletionPolicy(
                SemanticState.NOT_REQUESTED,
                CacheStatus.MISS,
                null, null, null, null, null, null,
                0, false, false, List.of()
        );
    }

    static SemanticCompletionPolicy partial(
            UUID executionId,
            String promptVersion,
            String rubricVersion,
            String capabilityVersion,
            String modelFingerprint,
            String failureCode,
            CacheStatus cacheStatus
    ) {
        return new SemanticCompletionPolicy(
                SemanticState.PARTIAL,
                cacheStatus,
                executionId,
                promptVersion,
                rubricVersion,
                capabilityVersion,
                modelFingerprint,
                failureCode,
                0,
                true,
                true,
                List.of()
        );
    }

    static SemanticCompletionPolicy evaluated(
            UUID executionId,
            String promptVersion,
            String rubricVersion,
            String capabilityVersion,
            String modelFingerprint,
            int acceptedFindingCount,
            CacheStatus cacheStatus,
            List<EvaluatorResultEnvelope> evaluatorResults
    ) {
        return new SemanticCompletionPolicy(
                SemanticState.COMPLETED,
                cacheStatus,
                executionId,
                promptVersion,
                rubricVersion,
                capabilityVersion,
                modelFingerprint,
                null,
                acceptedFindingCount,
                false,
                false,
                evaluatorResults
        );
    }

    private static void validateEvaluatorResultCoverage(
            List<EvaluatorResultEnvelope> results
    ) {
        if (results.stream()
                .map(EvaluatorResultEnvelope::evaluatorCode)
                .distinct()
                .count() != results.size()) {
            throw new IllegalArgumentException(
                    "evaluator result coverage is invalid"
            );
        }
    }
}
