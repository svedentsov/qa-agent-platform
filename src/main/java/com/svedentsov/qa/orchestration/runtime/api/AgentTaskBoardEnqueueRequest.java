package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskInputPayload;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskRequest;

import java.util.Map;
import java.util.UUID;

/**
 * Нормализованный API-boundary запрос постановки task-board задачи.
 *
 * <p>Контроллер получает boardId из пути и опциональный sessionId из query
 * string. Эта запись фиксирует правило маршрутизации: body boardId может быть
 * пустым или совпадать с `boardId` из пути, а `sessionId` добавляется во входные данные только
 * если клиент сам не передал его явно.</p>
 */
record AgentTaskBoardEnqueueRequest(
        UUID boardId,
        UUID parentTaskId,
        String assignedAgent,
        CapabilityProfile capabilityProfile,
        Map<String, Object> input,
        String traceId
) {

    AgentTaskBoardEnqueueRequest {
        capabilityProfile = capabilityProfile == null ? CapabilityProfile.AGENT : capabilityProfile;
        input = AgentRuntimeImmutableMaps.copyNestedNullableValues(input);
    }

    static AgentTaskBoardEnqueueRequest fromPath(UUID boardId, UUID sessionId, AgentTaskRequest request) {
        if (request != null && request.boardId() != null && !boardId.equals(request.boardId())) {
            throw new IllegalArgumentException("ID доски в запросе должен совпадать с ID доски в пути.");
        }
        AgentTaskInputPayload input = AgentTaskInputPayload
                .fromApi(request == null ? Map.of() : request.input())
                .withScopedSessionId(sessionId);
        return new AgentTaskBoardEnqueueRequest(
                boardId,
                request == null ? null : request.parentTaskId(),
                request == null ? null : request.assignedAgent(),
                request == null ? CapabilityProfile.AGENT : request.capabilityProfile(),
                input.values(),
                request == null ? null : request.traceId()
        );
    }

    AgentTaskRequest toTaskRequest() {
        return new AgentTaskRequest(
                boardId,
                parentTaskId,
                assignedAgent,
                capabilityProfile,
                input,
                traceId
        );
    }
}
