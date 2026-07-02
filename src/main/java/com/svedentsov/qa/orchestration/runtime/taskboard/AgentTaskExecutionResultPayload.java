package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonTracePayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Типизированный сборщик JSON-полезной нагрузки результата выполнения исполнителя доски задач.
 */
final record AgentTaskExecutionResultPayload(
        String completedAt,
        String taskId,
        String boardId,
        String workerId,
        String status,
        Boolean fallback,
        String finalAnswer,
        Integer observationCount,
        List<Map<String, Object>> trace,
        String errorType,
        String error
) {

    static AgentTaskExecutionResultPayload fromResult(AgentTask task, String workerId, AgentRuntimeResult result) {
        boolean success = result != null && !result.fallbackToWorkflow() && hasText(result.finalAnswer());
        return new AgentTaskExecutionResultPayload(
                Instant.now().toString(),
                taskId(task),
                boardId(task),
                workerId,
                success ? "SUCCEEDED" : "FAILED",
                result != null && result.fallbackToWorkflow(),
                result == null ? "" : result.finalAnswer(),
                result == null || result.observations() == null ? 0 : result.observations().size(),
                result == null || result.trace() == null ? List.of() : result.trace(),
                null,
                null
        );
    }

    static AgentTaskExecutionResultPayload fromFailure(
            AgentTask task,
            String workerId,
            Throwable error,
            String errorMessage
    ) {
        return new AgentTaskExecutionResultPayload(
                Instant.now().toString(),
                taskId(task),
                boardId(task),
                workerId,
                "FAILED",
                null,
                null,
                null,
                null,
                errorType(error),
                hasText(errorMessage) ? errorMessage : "Неизвестная ошибка"
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("immutable", true);
        payload.put("completedAt", completedAt);
        payload.put("taskId", taskId);
        payload.put("boardId", boardId);
        payload.put("workerId", AgentRuntimeRedactor.redactText(workerId));
        if (fallback != null) {
            payload.put("fallback", fallback);
        }
        if (finalAnswer != null) {
            payload.put("finalAnswer", AgentRuntimeRedactor.redactText(finalAnswer));
        }
        if (observationCount != null) {
            payload.put("observationCount", observationCount);
        }
        if (trace != null) {
            payload.put("trace", AgentRuntimeJsonTracePayload.redactedCopy(trace));
        }
        payload.put("status", status);
        if (errorType != null) {
            payload.put("errorType", errorType);
        }
        if (error != null) {
            payload.put("error", AgentRuntimeRedactor.redactText(error));
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(payload);
    }

    String statusOrSucceeded() {
        return hasText(status) ? status : "SUCCEEDED";
    }

    private static String taskId(AgentTask task) {
        return task == null || task.getId() == null ? null : task.getId().toString();
    }

    private static String boardId(AgentTask task) {
        return task == null || task.getBoardId() == null ? null : task.getBoardId().toString();
    }

    private static String errorType(Throwable error) {
        if (error instanceof AgentTaskRuntimeRequestValidationException validation) {
            return validation.failureType();
        }
        return error == null ? "Неизвестный тип ошибки" : error.getClass().getSimpleName();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
