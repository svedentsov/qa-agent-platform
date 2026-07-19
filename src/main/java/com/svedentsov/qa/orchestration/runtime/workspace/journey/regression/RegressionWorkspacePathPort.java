package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import java.nio.file.Path;

/** Neutral J2 boundary for resolving only server-approved repository and worktree paths. */
public interface RegressionWorkspacePathPort {

    Path resolveRepositoryRoot(String value);

    Path resolveExistingWorktree(Path canonicalRepositoryRoot, String value);
}
