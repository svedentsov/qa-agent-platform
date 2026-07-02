package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Формирует `JobExecutionResult` для планового агентского runtime.
 */
final class ScheduledAgentRuntimeExecutionResultRenderer {

    private static final String EMPTY_RUNTIME_RESULT = "EMPTY_RUNTIME_RESULT";
    private static final String RUNTIME_FALLBACK = "RUNTIME_FALLBACK";

    private ScheduledAgentRuntimeExecutionResultRenderer() {
    }

    static JobExecutionResult fromRuntimeResult(
            Instant startedAt,
            ScheduledJob job,
            UUID runId,
            AgentRuntimeResult result,
            Map<String, Object> reliabilityMetadata
    ) {
        if (result == null) {
            return failure(startedAt, "Агентский режим не вернул результат.", EMPTY_RUNTIME_RESULT);
        }
        Map<String, Object> data = ScheduledAgentRuntimeResultData.from(
                job,
                runId,
                result,
                reliabilityMetadata
        ).toMap();
        boolean success = !result.fallbackToWorkflow() && hasText(result.finalAnswer());
        return new JobExecutionResult(
                success,
                success ? AgentRuntimeRedactor.redactText(result.finalAnswer()) : "Агентский режим перешел в резервный сценарий до получения планового результата.",
                data,
                durationMs(startedAt),
                1L,
                false,
                success ? null : RUNTIME_FALLBACK
        );
    }

    static JobExecutionResult safetyBlocked(
            Instant startedAt,
            ScheduledJob job,
            UUID runId,
            UniversalRequest request,
            ScheduledAgentSafetyProfile.SafetyDecision decision,
            Map<String, Object> reliabilityMetadata
    ) {
        Map<String, Object> data = ScheduledAgentRuntimeSafetyBlockedPayload.from(
                job,
                runId,
                request,
                decision,
                reliabilityMetadata
        ).toMap();
        return new JobExecutionResult(
                false,
                AgentRuntimeRedactor.redactText(decision == null ? "" : decision.message()),
                data,
                durationMs(startedAt),
                1L,
                false,
                decision == null ? null : decision.failureType()
        );
    }

    static JobExecutionResult failure(Instant startedAt, String message, String failureType) {
        String safeMessage = AgentRuntimeRedactor.redactText(message);
        return new JobExecutionResult(
                false,
                safeMessage,
                ScheduledAgentRuntimeFailureData.fromMessage(safeMessage).toMap(),
                durationMs(startedAt),
                1L,
                false,
                failureType
        );
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static long durationMs(Instant startedAt) {
        return Duration.between(startedAt, Instant.now()).toMillis();
    }
}
