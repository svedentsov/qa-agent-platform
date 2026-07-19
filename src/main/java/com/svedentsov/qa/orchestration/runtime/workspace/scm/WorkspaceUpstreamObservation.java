package com.svedentsov.qa.orchestration.runtime.workspace.scm;

/** Одно согласованное наблюдение настройки вышестоящей ветки. */
public record WorkspaceUpstreamObservation(WorkspaceGitFact fact, String ref) {
    public WorkspaceUpstreamObservation {
        fact = fact == null
            ? WorkspaceGitFact.unknown("UPSTREAM_NOT_OBSERVED", "", null)
            : fact;
        ref = ref == null ? "" : ref;
    }
}
