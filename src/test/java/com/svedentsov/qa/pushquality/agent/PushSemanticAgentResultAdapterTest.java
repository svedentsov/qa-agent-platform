package com.svedentsov.qa.pushquality.agent;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker;
import com.svedentsov.qa.pushquality.application.PushSemanticFailureCodes;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .Status;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticAgentResultAdapterTest {

    private static final String PRIVATE_SENTINEL =
            "private-semantic-result-sentinel";
    private final PushSemanticAgentResultAdapter adapter =
            new PushSemanticAgentResultAdapter();

    @Test
    void decodesCurrentSuccessIntoApplicationOwnedContract() {
        Map<String, Object> details = successDetails();

        PushSemanticAgentInvoker.Result result = adapter.adapt(agentResult(
                AgentResult.Status.SUCCESS,
                details
        ));

        assertThat(result.status()).isEqualTo(Status.SUCCESS);
        assertThat(result.success().semanticExecutionId())
                .isEqualTo(id(1));
        assertThat(result.success().semanticBatchId()).isEqualTo(id(2));
        assertThat(result.success().taskType())
                .isEqualTo(SemanticTaskType.CLAIM_EXTRACT);
        assertThat(result.success().cacheStatus())
                .isEqualTo(CacheStatus.MISS);
        assertThat(result.success().usage())
                .isEqualTo(PushSemanticAgentInvoker.TokenUsage
                        .confirmed(17, 5));
    }

    @Test
    void rejectsLegacyFailureShapesWithoutSynthesizingUsage() {
        PushSemanticAgentInvoker.Result withoutUsage = adapter.adapt(
                agentResult(
                        AgentResult.Status.FAILURE,
                        Map.of(
                                "failureCode",
                                "SEMANTIC_PROVIDER_UNAVAILABLE",
                                "retryable",
                                true
                        )
                )
        );
        PushSemanticAgentInvoker.Result withUsage = adapter.adapt(
                agentResult(
                        AgentResult.Status.FAILURE,
                        Map.of(
                                "failureCode",
                                "SEMANTIC_PROVIDER_OUTPUT_REJECTED",
                                "retryable",
                                false,
                                "inputTokens",
                                13,
                                "outputTokens",
                                2
                        )
                )
        );

        assertThat(withoutUsage.failure().failureCode())
                .isEqualTo(PushSemanticAgentResultAdapter.INVALID_RESULT);
        assertThat(withUsage.failure().failureCode())
                .isEqualTo(PushSemanticAgentResultAdapter.INVALID_RESULT);
    }

    @Test
    void preservesBoundedCoefficientDiagnosticAndConfirmedUsage() {
        String failureCode = PushSemanticFailureCodes.reference(
            "EVALUATOR_REASON_COEFFICIENTS_MISSING"
        );

        PushSemanticAgentInvoker.Result result = adapter.adapt(agentResult(
            AgentResult.Status.FAILURE,
            Map.of(
                "failureCode", failureCode,
                "retryable", true,
                "usageConfirmed", true,
                "inputTokens", 123,
                "outputTokens", 17
            )
        ));

        assertThat(failureCode).hasSizeLessThanOrEqualTo(80);
        assertThat(result.status()).isEqualTo(Status.FAILURE);
        assertThat(result.failure().failureCode()).isEqualTo(failureCode);
        assertThat(result.failure().usage()).isEqualTo(
            PushSemanticAgentInvoker.TokenUsage.confirmed(123, 17)
        );
    }

    @Test
    void rejectsUnknownOrInconsistentFieldsAsBoundedTypedFailure() {
        Map<String, Object> poisoned = successDetails();
        poisoned.put("privateContent", PRIVATE_SENTINEL);
        Map<String, Object> inconsistentUsage = new LinkedHashMap<>(Map.of(
                "failureCode", "SEMANTIC_PROVIDER_UNAVAILABLE",
                "retryable", true,
                "usageConfirmed", false,
                "inputTokens", 7,
                "outputTokens", 0
        ));

        for (Map<String, Object> details : java.util.List.of(
                poisoned,
                inconsistentUsage
        )) {
            PushSemanticAgentInvoker.Result result = adapter.adapt(
                    agentResult(AgentResult.Status.SUCCESS, details)
            );

            assertThat(result.status()).isEqualTo(Status.FAILURE);
            assertThat(result.failure().failureCode())
                    .isEqualTo(
                            PushSemanticAgentResultAdapter.INVALID_RESULT
                    );
            assertThat(result.toString()).doesNotContain(PRIVATE_SENTINEL);
        }
    }

    private static AgentResult agentResult(
            AgentResult.Status status,
            Map<String, Object> details
    ) {
        return new AgentResult(
                PushMessageSemanticEvaluatorAgent.AGENT_NAME,
                status,
                "bounded result",
                details
        );
    }

    private static Map<String, Object> successDetails() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("semanticExecutionId", id(1).toString());
        details.put("semanticBatchId", id(2).toString());
        details.put("semanticTaskType", "CLAIM_EXTRACT");
        details.put("stageResultId", id(3).toString());
        details.put("outputFingerprint", "1".repeat(64));
        details.put("resultCount", 1);
        details.put("replay", false);
        details.put("securedRequestDigest", "2".repeat(64));
        details.put("sourceSecuredRequestDigest", "2".repeat(64));
        details.put("providerOutputDigest", "3".repeat(64));
        details.put("providerReasoningDiscarded", true);
        details.put("inputTokens", 17);
        details.put("outputTokens", 5);
        details.put("usageConfirmed", true);
        details.put("cacheStatus", "MISS");
        details.put("evaluationFingerprint", "4".repeat(64));
        details.put("cacheSourceExecutionId", null);
        details.put("cacheSourceStageAttemptId", null);
        return details;
    }

    private static UUID id(int value) {
        return UUID.fromString(
                "10000000-0000-0000-0000-" + "%012d".formatted(value)
        );
    }
}
