package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceCanonicalPathPolicy;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.Objects;

/** Adapts the shared canonical-path policy without exposing its implementation to the J2 core. */
@Component
public final class LocalRegressionWorkspacePathAdapter implements RegressionWorkspacePathPort {

    private final WorkspaceCanonicalPathPolicy delegate;

    public LocalRegressionWorkspacePathAdapter(WorkspaceCanonicalPathPolicy delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public Path resolveRepositoryRoot(String value) {
        return delegate.resolveRepositoryRoot(value);
    }

    @Override
    public Path resolveExistingWorktree(Path canonicalRepositoryRoot, String value) {
        return delegate.resolveExistingWorktree(canonicalRepositoryRoot, value);
    }
}
