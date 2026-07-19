package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import java.time.Duration;

/** Ограниченный и полностью собранный результат локального процесса. */
public record WorkspaceProcessResult(
    int exitCode,
    String stdout,
    String stderr,
    boolean stdoutTruncated,
    boolean stderrTruncated,
    boolean timedOut,
    boolean processTreeTerminated,
    Duration duration
) {
    public WorkspaceProcessResult {
        stdout = stdout == null ? "" : stdout;
        stderr = stderr == null ? "" : stderr;
        duration = duration == null || duration.isNegative() ? Duration.ZERO : duration;
    }

    public boolean succeeded() {
        return !timedOut && processTreeTerminated && exitCode == 0;
    }

    public boolean outputComplete() {
        return !stdoutTruncated && !stderrTruncated;
    }
}
