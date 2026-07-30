package com.svedentsov.qa.pushquality.agent;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .FailureDetails;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .Result;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .SuccessDetails;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .TokenUsage;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The sole decoder from the platform's generic {@link AgentResult} map into
 * the application-owned semantic result contract.
 */
@Component
public final class PushSemanticAgentResultAdapter {

    public static final String INVALID_RESULT =
            "SEMANTIC_AGENT_RESULT_INVALID";

    private static final Set<String> LEGACY_SUCCESS_KEYS = Set.of(
            "semanticExecutionId",
            "semanticBatchId",
            "semanticTaskType",
            "stageResultId",
            "outputFingerprint",
            "resultCount",
            "replay",
            "securedRequestDigest",
            "sourceSecuredRequestDigest",
            "providerOutputDigest",
            "providerReasoningDiscarded",
            "inputTokens",
            "outputTokens",
            "cacheStatus",
            "evaluationFingerprint",
            "cacheSourceExecutionId",
            "cacheSourceStageAttemptId"
    );
    private static final Set<String> SUCCESS_KEYS = withUsageStatus(
            LEGACY_SUCCESS_KEYS
    );
    private static final Set<String> LEGACY_FAILURE_KEYS = Set.of(
            "failureCode",
            "retryable"
    );
    private static final Set<String> LEGACY_FAILURE_USAGE_KEYS = Set.of(
            "failureCode",
            "retryable",
            "inputTokens",
            "outputTokens"
    );
    private static final Set<String> FAILURE_KEYS = Set.of(
            "failureCode",
            "retryable",
            "usageConfirmed",
            "inputTokens",
            "outputTokens"
    );

    public Result adapt(AgentResult result) {
        if (result == null
                || !PushMessageSemanticEvaluatorAgent.AGENT_NAME.equals(
                result.agentName()
        )) {
            throw new IllegalArgumentException(
                    "semantic agent returned an invalid result envelope"
            );
        }
        Map<String, Object> details = result.details() == null
                ? Map.of()
                : result.details();
        try {
            return switch (result.status()) {
                case SUCCESS -> success(details);
                case FAILURE -> failure(details);
                case PENDING -> details.isEmpty()
                        ? Result.pending()
                        : invalid();
            };
        } catch (RuntimeException ignored) {
            return invalid();
        }
    }

    private static Result success(Map<String, Object> details) {
        boolean current = details.keySet().equals(SUCCESS_KEYS);
        boolean legacy = details.keySet().equals(LEGACY_SUCCESS_KEYS);
        if (!current && !legacy) {
            return invalid();
        }
        int inputTokens = integer(details, "inputTokens");
        int outputTokens = integer(details, "outputTokens");
        CacheStatus cacheStatus = enumValue(
                details,
                "cacheStatus",
                CacheStatus.class
        );
        boolean usageConfirmed = current
                ? bool(details, "usageConfirmed")
                : cacheStatus != CacheStatus.REUSED
                && (inputTokens > 0 || outputTokens > 0);
        return Result.succeeded(new SuccessDetails(
                uuid(details, "semanticExecutionId", false),
                uuid(details, "semanticBatchId", false),
                enumValue(
                        details,
                        "semanticTaskType",
                        SemanticTaskType.class
                ),
                uuid(details, "stageResultId", false),
                hash(details, "outputFingerprint"),
                integer(details, "resultCount"),
                bool(details, "replay"),
                hash(details, "securedRequestDigest"),
                hash(details, "sourceSecuredRequestDigest"),
                hash(details, "providerOutputDigest"),
                bool(details, "providerReasoningDiscarded"),
                new TokenUsage(
                        inputTokens,
                        outputTokens,
                        usageConfirmed
                ),
                cacheStatus,
                hash(details, "evaluationFingerprint"),
                uuid(details, "cacheSourceExecutionId", true),
                uuid(details, "cacheSourceStageAttemptId", true)
        ));
    }

    private static Result failure(Map<String, Object> details) {
        boolean current = details.keySet().equals(FAILURE_KEYS);
        boolean legacyUsage = details.keySet().equals(
                LEGACY_FAILURE_USAGE_KEYS
        );
        boolean legacy = details.keySet().equals(LEGACY_FAILURE_KEYS);
        if (!current && !legacyUsage && !legacy) {
            return invalid();
        }
        int inputTokens = legacy ? 0 : integer(details, "inputTokens");
        int outputTokens = legacy ? 0 : integer(details, "outputTokens");
        boolean usageConfirmed = current
                ? bool(details, "usageConfirmed")
                : legacyUsage;
        return Result.failed(new FailureDetails(
                text(details, "failureCode"),
                bool(details, "retryable"),
                new TokenUsage(
                        inputTokens,
                        outputTokens,
                        usageConfirmed
                )
        ));
    }

    private static Result invalid() {
        return Result.failed(new FailureDetails(
                INVALID_RESULT,
                false,
                TokenUsage.unavailable()
        ));
    }

    private static Set<String> withUsageStatus(Set<String> legacy) {
        java.util.HashSet<String> keys = new java.util.HashSet<>(legacy);
        keys.add("usageConfirmed");
        return Set.copyOf(keys);
    }

    private static String text(
            Map<String, Object> details,
            String key
    ) {
        Object value = details.get(key);
        if (!(value instanceof String text) || text.isBlank()) {
            throw invalidField(key);
        }
        return text;
    }

    private static String hash(
            Map<String, Object> details,
            String key
    ) {
        String value = text(details, key);
        if (!value.matches("[0-9a-f]{64}")) {
            throw invalidField(key);
        }
        return value;
    }

    private static int integer(
            Map<String, Object> details,
            String key
    ) {
        Object value = details.get(key);
        if (!(value instanceof Integer integer) || integer < 0) {
            throw invalidField(key);
        }
        return integer;
    }

    private static boolean bool(
            Map<String, Object> details,
            String key
    ) {
        Object value = details.get(key);
        if (!(value instanceof Boolean bool)) {
            throw invalidField(key);
        }
        return bool;
    }

    private static UUID uuid(
            Map<String, Object> details,
            String key,
            boolean nullable
    ) {
        Object raw = details.get(key);
        if (raw == null && nullable) {
            return null;
        }
        String value = text(details, key);
        UUID parsed = UUID.fromString(value);
        if (!parsed.toString().equals(value)) {
            throw invalidField(key);
        }
        return parsed;
    }

    private static <E extends Enum<E>> E enumValue(
            Map<String, Object> details,
            String key,
            Class<E> type
    ) {
        return Enum.valueOf(type, text(details, key));
    }

    private static IllegalArgumentException invalidField(String key) {
        return new IllegalArgumentException(
                "semantic agent result field is invalid: " + key
        );
    }
}
