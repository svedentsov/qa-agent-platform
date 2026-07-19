package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Выполняет только служебные команды Git через защищённый исполнитель процессов. */
@Component
public class WorkspaceGitCommandExecutor {

    private final AgentTaskWorkspaceScmProperties properties;
    private final WorkspaceCanonicalPathPolicy pathPolicy;
    private final WorkspaceProcessRunner processRunner;

    public WorkspaceGitCommandExecutor(
        AgentTaskWorkspaceScmProperties properties,
        WorkspaceCanonicalPathPolicy pathPolicy,
        WorkspaceProcessRunner processRunner
    ) {
        this.properties = properties == null ? new AgentTaskWorkspaceScmProperties() : properties;
        this.pathPolicy = pathPolicy;
        this.processRunner = processRunner;
    }

    public String text(Path allowedRoot, Path workingDirectory, String... args) {
        return require(allowedRoot, workingDirectory, args).stdout();
    }

    public WorkspaceGitCommandOutcome require(
        Path allowedRoot,
        Path workingDirectory,
        String... args
    ) {
        WorkspaceGitCommandOutcome outcome = outcome(allowedRoot, workingDirectory, args);
        if (outcome.timedOut()) {
            throw new IllegalStateException("Команда Git превысила предел времени: " + safeCommand(args));
        }
        if (!outcome.processTreeTerminated()) {
            throw new IllegalStateException("Дерево процессов Git не завершено: " + safeCommand(args));
        }
        if (outcome.stdoutTruncated() || outcome.stderrTruncated()) {
            throw new IllegalStateException("Вывод команды Git превысил безопасный предел: " + safeCommand(args));
        }
        if (outcome.exitCode() != 0) {
            throw new IllegalStateException(
                "Команда Git завершилась с ошибкой: " + safeCommand(args)
                    + "; " + sanitize(outcome.stderr())
            );
        }
        return outcome;
    }

    public WorkspaceGitCommandOutcome outcome(
        Path allowedRoot,
        Path workingDirectory,
        String... args
    ) {
        if (pathPolicy == null || processRunner == null) {
            throw new IllegalStateException("Исполнитель команд Git не настроен");
        }
        Path verifiedDirectory = pathPolicy.revalidateExistingWithin(
            allowedRoot,
            workingDirectory,
            "Git working directory"
        );
        List<String> command = new ArrayList<>();
        command.add(gitExecutable());
        command.add("-c");
        command.add("core.hooksPath=" + (isWindows() ? "NUL" : "/dev/null"));
        command.add("-c");
        command.add("core.fsmonitor=false");
        command.add("-c");
        command.add("credential.helper=");
        command.addAll(List.of(args));
        WorkspaceProcessResult result = processRunner.execute(new WorkspaceProcessRequest(
            command,
            verifiedDirectory,
            properties.getCommandTimeout()
        ));
        return new WorkspaceGitCommandOutcome(
            result.exitCode(),
            result.stdout(),
            result.stderr(),
            result.stdoutTruncated(),
            result.stderrTruncated(),
            result.timedOut(),
            result.processTreeTerminated()
        );
    }

    public String sanitizedDetail(WorkspaceGitCommandOutcome outcome) {
        if (outcome == null) {
            return "";
        }
        String detail = outcome.stderr().isBlank() ? outcome.stdout() : outcome.stderr();
        return sanitize(detail);
    }

    private String gitExecutable() {
        String configured = properties.getGitExecutable();
        return configured == null || configured.isBlank() ? "git" : configured.trim();
    }

    private String safeCommand(String... args) {
        return String.join(" ", List.of(args).stream()
            .map(this::sanitize)
            .map(value -> value.replace('\r', ' ').replace('\n', ' ').replace('\t', ' '))
            .toList());
    }

    private String sanitize(String value) {
        return AgentRuntimeRedactor.redactText(value == null ? "" : value);
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
