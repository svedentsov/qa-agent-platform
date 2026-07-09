package com.svedentsov.qa.orchestration.runtime.workspace;

import java.util.List;

/**
 * Хранит компактный набор данных Agent Task Workspace Diff, передаваемый внутри контура рабочих областей agent runtime.
 */
public record AgentTaskWorkspaceDiff(
        String summary,
        String unifiedDiff,
        List<String> changedFiles,
        List<String> warnings
) {
    public AgentTaskWorkspaceDiff {
        changedFiles = List.copyOf(changedFiles == null ? List.of() : changedFiles);
        warnings = List.copyOf(warnings == null ? List.of() : warnings);
    }
}
