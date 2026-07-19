package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Формирует `JobExecutionResult` для планового агентского runtime.
 */
final class ScheduledAgentRuntimeExecutionResultRenderer {

    private static final String EMPTY_RUNTIME_RESULT = "EMPTY_RUNTIME_RESULT";
    private static final String INCOMPLETE_RUNTIME_RESULT = "INCOMPLETE_RUNTIME_RESULT";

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
        boolean success = result.completed();
        String failureType = success ? null : runtimeFailureType(result);
        return new JobExecutionResult(
                success,
                success ? AgentRuntimeRedactor.redactText(result.finalAnswer()) : "Агентский режим завершился без полного планового результата.",
                data,
                durationMs(startedAt),
                1L,
                false,
                failureType
        );
    }

    static JobExecutionResult noAgentResult(
            Instant startedAt,
            ScheduledJob job,
            UUID runId,
            String handlerClass,
            JobExecutionResult handlerResult,
            Map<String, Object> reliabilityMetadata
    ) {
        boolean success = handlerResult != null && handlerResult.success();
        String failureType = success ? null : firstNonBlank(
                handlerResult == null ? null : handlerResult.failureType(),
                ScheduledAgentRuntimeFailureTypes.NO_AGENT_HANDLER_FAILED
        );
        Map<String, Object> data = new ScheduledExecutionResultData(
                ScheduledExecutionMode.NO_AGENT,
                job,
                runId,
                true,
                null,
                handlerClass,
                null,
                null,
                false,
                failureType,
                sourceResult(handlerResult),
                reliabilityMetadata,
                success
                        ? AgentRuntimeTraceEvent.SCHEDULED_NO_AGENT_EXECUTION
                        : AgentRuntimeTraceEvent.SCHEDULED_NO_AGENT_EXECUTION_FAILED
        ).toMap();
        return new JobExecutionResult(
                success,
                AgentRuntimeRedactor.redactText(message(handlerResult, success ? "No-agent execution completed." : "No-agent execution failed.")),
                data,
                durationMs(startedAt),
                1L,
                handlerResult != null && handlerResult.timedOut(),
                failureType,
                handlerResult == null ? java.util.List.of() : handlerResult.warnings()
        );
    }

    static JobExecutionResult gatedSkip(
            Instant startedAt,
            ScheduledJob job,
            UUID runId,
            String gateHandlerClass,
            ScheduledGateResult gateResult,
            JobExecutionResult gateExecutionResult,
            Map<String, Object> reliabilityMetadata
    ) {
        String reason = gateResult == null ? null : gateResult.reason();
        Map<String, Object> data = new ScheduledExecutionResultData(
                ScheduledExecutionMode.GATED_AGENT,
                job,
                runId,
                true,
                false,
                null,
                gateHandlerClass,
                reason,
                false,
                null,
                sourceResult(gateExecutionResult),
                reliabilityMetadata,
                AgentRuntimeTraceEvent.SCHEDULED_GATED_AGENT_SKIPPED
        ).toMap();
        return new JobExecutionResult(
                true,
                AgentRuntimeRedactor.redactText(firstNonBlank(reason, "Gated agent skipped: no wake signal.")),
                data,
                durationMs(startedAt),
                1L,
                false,
                null,
                gateExecutionResult == null ? java.util.List.of() : gateExecutionResult.warnings()
        );
    }

    static JobExecutionResult gatedFailure(
            Instant startedAt,
            ScheduledJob job,
            UUID runId,
            String gateHandlerClass,
            String message,
            String failureType,
            JobExecutionResult gateExecutionResult,
            Map<String, Object> reliabilityMetadata
    ) {
        String safeFailureType = firstNonBlank(failureType, ScheduledAgentRuntimeFailureTypes.GATED_AGENT_GATE_FAILED);
        Map<String, Object> data = new ScheduledExecutionResultData(
                ScheduledExecutionMode.GATED_AGENT,
                job,
                runId,
                true,
                null,
                null,
                gateHandlerClass,
                null,
                false,
                safeFailureType,
                sourceResult(gateExecutionResult),
                reliabilityMetadata,
                AgentRuntimeTraceEvent.SCHEDULED_GATED_AGENT_GATE_FAILED
        ).toMap();
        return new JobExecutionResult(
                false,
                AgentRuntimeRedactor.redactText(message),
                data,
                durationMs(startedAt),
                1L,
                gateExecutionResult != null && gateExecutionResult.timedOut(),
                safeFailureType,
                gateExecutionResult == null ? java.util.List.of() : gateExecutionResult.warnings()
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

    private static String runtimeFailureType(AgentRuntimeResult result) {
        if (result == null || result.status() == null) {
            return INCOMPLETE_RUNTIME_RESULT;
        }
        return "AGENT_RUNTIME_" + result.status().name();
    }

    private static long durationMs(Instant startedAt) {
        return Duration.between(startedAt, Instant.now()).toMillis();
    }

    private static Map<String, Object> sourceResult(JobExecutionResult result) {
        if (result == null) {
            return Map.of();
        }
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("success", result.success());
        source.put("message", result.message());
        source.put("data", result.data());
        source.put("durationMs", result.durationMs());
        source.put("attempts", result.attempts());
        source.put("timedOut", result.timedOut());
        source.put("failureType", result.failureType());
        source.put("warnings", result.warnings());
        return source;
    }

    private static String message(JobExecutionResult result, String fallback) {
        return firstNonBlank(result == null ? null : result.message(), fallback);
    }

    private static String firstNonBlank(String first, String second) {
        return hasText(first) ? first : second;
    }
}
