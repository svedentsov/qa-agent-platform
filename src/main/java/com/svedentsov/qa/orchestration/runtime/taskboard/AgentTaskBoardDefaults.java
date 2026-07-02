package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRequestInputValues;

import java.util.Map;

/**
 * Единая нормализация дефолтных значений доски задач агентского режима.
 */
final class AgentTaskBoardDefaults {

    private static final String DEFAULT_BOARD_NAME = "Доска задач агентского режима";
    private static final String DEFAULT_WORKER_ID = "исполнитель-агентского-режима";
    private static final String DEFAULT_BLOCKED_REASON = "Достигнут лимит ошибок.";
    private static final String DEFAULT_FAILURE_REASON = "Задача завершилась ошибкой.";

    private AgentTaskBoardDefaults() {
    }

    static String boardName(AgentTaskBoardRequest request) {
        return AgentRuntimeRequestInputValues.firstNonBlank(request == null ? null : request.name(), DEFAULT_BOARD_NAME);
    }

    static String workerId(String workerId) {
        return AgentRuntimeRedactor.redactText(AgentRuntimeRequestInputValues.firstNonBlank(workerId, DEFAULT_WORKER_ID));
    }

    static String blockedReason(String reason) {
        return AgentRuntimeRequestInputValues.firstNonBlank(reason, DEFAULT_BLOCKED_REASON);
    }

    static Map<String, Object> failureResult(Map<String, Object> result, String reason) {
        if (result != null && !result.isEmpty()) {
            return AgentTaskResultPayload.fromWorker(result).values();
        }
        return AgentTaskFailureResultPayload
                .fromReason(AgentRuntimeRequestInputValues.firstNonBlank(reason, DEFAULT_FAILURE_REASON))
                .toMap();
    }

    static String trimToNull(String value) {
        String normalized = AgentRuntimeRequestInputValues.firstNonBlank(value);
        return normalized.isBlank() ? null : normalized;
    }
}
