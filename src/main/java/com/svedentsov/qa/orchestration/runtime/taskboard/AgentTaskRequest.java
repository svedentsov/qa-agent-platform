package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import java.util.Map;
import java.util.UUID;

/**
 * Команда постановки агентской задачи в устойчивую доску задач.
 *
 * <p>Вход остается JSON-подобной картой на границе API и хранения; внутри агентской среды
 * специализированные исполнители должны нормализовать его в типизированный контракт.</p>
 */
public record AgentTaskRequest(
        UUID boardId,
        UUID parentTaskId,
        String assignedAgent,
        CapabilityProfile capabilityProfile,
        Map<String, Object> input,
        String traceId
) {

    public AgentTaskRequest {
        capabilityProfile = capabilityProfile == null ? CapabilityProfile.AGENT : capabilityProfile;
        input = AgentTaskInputPayload.fromApi(input).values();
    }
}
