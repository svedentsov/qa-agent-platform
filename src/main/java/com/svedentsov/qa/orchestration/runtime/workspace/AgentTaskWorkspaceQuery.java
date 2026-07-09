package com.svedentsov.qa.orchestration.runtime.workspace;

import java.util.UUID;

/**
 * Хранит компактный набор данных Agent Task Workspace Query, передаваемый внутри контура рабочих областей agent runtime.
 */
public record AgentTaskWorkspaceQuery(
        AgentTaskWorkspaceStatus status,
        String runtimeModeId,
        UUID taskBoardId,
        UUID taskId,
        Boolean hasOpenDefects,
        Boolean cleanupRequired,
        String q,
        int limit
) {
}
