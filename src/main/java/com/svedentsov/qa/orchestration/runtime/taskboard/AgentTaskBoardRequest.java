package com.svedentsov.qa.orchestration.runtime.taskboard;

import java.util.UUID;

/**
 * Команда создания доски задач с областью клиента, проекта, рабочего пространства и сессии.
 */
public record AgentTaskBoardRequest(
        String name,
        String tenantId,
        UUID projectId,
        String workspaceId,
        UUID sessionId
) {
}
