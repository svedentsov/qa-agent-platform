package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/** Команда локального процесса без shell-интерполяции. */
public record WorkspaceProcessRequest(
    List<String> command,
    Path workingDirectory,
    Duration timeout
) {
    public WorkspaceProcessRequest {
        List<String> rawCommand = command == null ? List.of() : command;
        if (rawCommand.isEmpty()
            || rawCommand.stream().anyMatch(value -> value == null || value.indexOf('\0') >= 0)
            || rawCommand.getFirst().isBlank()) {
            throw new IllegalArgumentException("Process command must contain safe argument-list values");
        }
        command = List.copyOf(rawCommand);
        if (workingDirectory == null) {
            throw new IllegalArgumentException("Process working directory is required");
        }
    }
}
