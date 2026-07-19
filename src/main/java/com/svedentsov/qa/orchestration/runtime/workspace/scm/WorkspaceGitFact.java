package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Git-факт, который никогда не превращает отсутствие данных в FALSE. */
public record WorkspaceGitFact(
    WorkspaceGitFactStatus status,
    String reasonCode,
    String detail,
    Instant observedAt
) {
    public WorkspaceGitFact {
        status = status == null ? WorkspaceGitFactStatus.UNKNOWN : status;
        reasonCode = reasonCode == null || reasonCode.isBlank() ? "UNSPECIFIED" : reasonCode.trim();
        detail = detail == null ? "" : detail;
        observedAt = observedAt == null ? Instant.now() : observedAt;
    }

    public static WorkspaceGitFact known(boolean value, String reasonCode, Instant observedAt) {
        return new WorkspaceGitFact(
            value ? WorkspaceGitFactStatus.TRUE : WorkspaceGitFactStatus.FALSE,
            reasonCode,
            "",
            observedAt
        );
    }

    public static WorkspaceGitFact unknown(String reasonCode, String detail, Instant observedAt) {
        return new WorkspaceGitFact(WorkspaceGitFactStatus.UNKNOWN, reasonCode, detail, observedAt);
    }

    public boolean requireKnown() {
        if (status == WorkspaceGitFactStatus.UNKNOWN) {
            throw new IllegalStateException("Git fact is UNKNOWN: " + reasonCode);
        }
        return status == WorkspaceGitFactStatus.TRUE;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", status.name());
        result.put("reasonCode", reasonCode);
        result.put("detail", detail);
        result.put("observedAt", observedAt.toString());
        return Map.copyOf(result);
    }
}
