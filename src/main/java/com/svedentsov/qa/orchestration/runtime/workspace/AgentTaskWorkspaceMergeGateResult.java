package com.svedentsov.qa.orchestration.runtime.workspace;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Хранит компактный набор данных Agent Task Workspace Merge Gate Result, передаваемый внутри контура рабочих областей agent runtime.
 */
public record AgentTaskWorkspaceMergeGateResult(
        UUID workspaceId,
        boolean allowed,
        AgentTaskWorkspaceStatus nextStatus,
        List<String> passed,
        List<String> blockedReasons,
        Map<String, Object> evidence
) {
    public AgentTaskWorkspaceMergeGateResult {
        passed = List.copyOf(passed == null ? List.of() : passed);
        blockedReasons = List.copyOf(blockedReasons == null ? List.of() : blockedReasons);
        evidence = evidence == null ? Map.of() : Map.copyOf(evidence);
    }
}
