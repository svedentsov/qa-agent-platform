package com.svedentsov.qa.orchestration.runtime.workspace;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Хранит компактный набор данных Agent Task Workspace Git Result, передаваемый внутри контура рабочих областей agent runtime.
 */
public record AgentTaskWorkspaceGitResult(
        Path repoRoot,
        Path worktreePath,
        String branchName,
        String baseRef,
        List<String> warnings,
        Map<String, Object> lifecycle
) {
    public AgentTaskWorkspaceGitResult {
        warnings = List.copyOf(warnings == null ? List.of() : warnings);
        lifecycle = Map.copyOf(lifecycle == null ? Map.of() : lifecycle);
    }
}
