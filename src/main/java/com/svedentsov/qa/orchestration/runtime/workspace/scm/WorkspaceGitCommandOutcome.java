package com.svedentsov.qa.orchestration.runtime.workspace.scm;

/** Полный ограниченный результат одной служебной команды Git. */
public record WorkspaceGitCommandOutcome(
    int exitCode,
    String stdout,
    String stderr,
    boolean stdoutTruncated,
    boolean stderrTruncated,
    boolean timedOut,
    boolean processTreeTerminated
) {
    public WorkspaceGitCommandOutcome {
        stdout = stdout == null ? "" : stdout;
        stderr = stderr == null ? "" : stderr;
    }

    public boolean usable() {
        return exitCode == 0
            && !timedOut
            && processTreeTerminated
            && !stdoutTruncated
            && !stderrTruncated;
    }
}
