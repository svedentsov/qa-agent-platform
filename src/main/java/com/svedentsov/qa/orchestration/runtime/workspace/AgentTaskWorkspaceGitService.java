package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Описывает вложенный компонент Agent Task Workspace Git Service, используемый в контуре рабочих областей agent runtime.
 */
@Service
public class AgentTaskWorkspaceGitService {

    private static final Pattern SECRET_PATTERN = Pattern.compile(
            "(?i)(api[_-]?key|token|secret|password|authorization|bearer)\\s*[:=]\\s*[^\\s\"']+"
    );
    private static final Duration GIT_TIMEOUT = Duration.ofSeconds(20);

    private final AgentWorkflowProperties properties;

    public AgentTaskWorkspaceGitService(AgentWorkflowProperties properties) {
        this.properties = properties == null ? new AgentWorkflowProperties() : properties;
    }

    public AgentTaskWorkspaceGitResult createWorkspace(
            UUID workspaceId,
            String repoRootValue,
            String baseRefValue,
            String taskTitle
    ) {
        ensureGitOperationsEnabled();
        UUID effectiveId = workspaceId == null ? UUID.randomUUID() : workspaceId;
        Path repoRoot = resolveRepoRoot(repoRootValue);
        Path worktreeRoot = resolveWorktreeRoot(repoRoot);
        String baseRef = hasText(baseRefValue) ? baseRefValue.trim() : "HEAD";
        String branchName = "agent/wt-" + shortId(effectiveId);
        String worktreeName = sanitizeWorktreeName(firstNonBlank(taskTitle, "wt-" + shortId(effectiveId)));
        Path worktreePath = worktreeRoot.resolve(worktreeName + "-" + shortId(effectiveId)).normalize();
        requireWithin(worktreeRoot, worktreePath, "Worktree path должен оставаться внутри управляемой директории.");

        try {
            Files.createDirectories(worktreeRoot);
        } catch (IOException error) {
            throw new IllegalStateException("Не удалось создать директорию для worktree: " + worktreeRoot, error);
        }

        List<String> warnings = new ArrayList<>();
        String baseCommit = runGitText(repoRoot, "rev-parse", "--verify", baseRef + "^{commit}").trim();
        boolean managedRootIgnored = ensureManagedRootIgnored(repoRoot, worktreeRoot, warnings);
        runGit(repoRoot, "worktree", "add", "-B", branchName, worktreePath.toString(), baseRef);
        List<String> includeList = defaultIncludeList();
        writeWorkspaceMetadataFiles(worktreePath, effectiveId, includeList, warnings);
        String lockStatus = lockWorktree(repoRoot, worktreePath, effectiveId, warnings);
        return new AgentTaskWorkspaceGitResult(
                repoRoot,
                worktreePath,
                branchName,
                baseRef,
                warnings,
                lifecycle(effectiveId, repoRoot, worktreeRoot, worktreePath, baseRef, baseCommit, branchName,
                        managedRootIgnored, includeList, lockStatus)
        );
    }

    public AgentTaskWorkspaceDiff diff(AgentTaskWorkspace workspace) {
        if (workspace == null || !hasText(workspace.getWorktreePath())) {
            throw new IllegalArgumentException("Нужно указать рабочее окружение.");
        }
        Path repoRoot = resolveRepoRoot(workspace.getRepoRoot());
        Path worktreePath = resolveExistingPath(workspace.getWorktreePath(), "Worktree path не найден.");
        Path worktreeRoot = resolveWorktreeRoot(repoRoot);
        requireWithin(worktreeRoot, worktreePath, "Worktree path должен оставаться внутри управляемой директории.");

        String status = runGitText(worktreePath, "status", "--short");
        String summary = joinDiff(
                runGitText(worktreePath, "diff", "--cached", "--stat"),
                runGitText(worktreePath, "diff", "--stat")
        );
        String unified = joinDiff(
                runGitText(worktreePath, "diff", "--cached", "--", "."),
                runGitText(worktreePath, "diff", "--", ".")
        );
        List<String> files = changedFiles(status);
        List<String> warnings = diffWarnings(files, unified);
        return new AgentTaskWorkspaceDiff(
                sanitize(summary),
                sanitize(unified),
                files,
                warnings
        );
    }

    public void cleanup(AgentTaskWorkspace workspace) {
        ensureCleanupEnabled();
        if (workspace == null || !hasText(workspace.getWorktreePath())) {
            throw new IllegalArgumentException("Нужно указать рабочее окружение.");
        }
        Path repoRoot = resolveRepoRoot(workspace.getRepoRoot());
        Path worktreePath = resolveExistingPath(workspace.getWorktreePath(), "Worktree path не найден.");
        requireWithin(resolveWorktreeRoot(repoRoot), worktreePath, "Cleanup разрешен только внутри управляемой директории.");
        unlockWorktree(repoRoot, worktreePath);
        runGit(repoRoot, "worktree", "remove", worktreePath.toString());
        runGit(repoRoot, "worktree", "prune");
    }

    public boolean hasUncommittedChanges(AgentTaskWorkspace workspace) {
        if (workspace == null || !hasText(workspace.getWorktreePath())) {
            return false;
        }
        Path worktreePath = Path.of(workspace.getWorktreePath()).toAbsolutePath().normalize();
        if (!Files.exists(worktreePath)) {
            return false;
        }
        return !runGitText(worktreePath, "status", "--short").isBlank();
    }

    public boolean hasUnpushedCommits(AgentTaskWorkspace workspace) {
        if (workspace == null || !hasText(workspace.getWorktreePath())) {
            return false;
        }
        Path worktreePath = Path.of(workspace.getWorktreePath()).toAbsolutePath().normalize();
        if (!Files.exists(worktreePath)) {
            return false;
        }
        try {
            runGitText(worktreePath, "rev-parse", "--abbrev-ref", "--symbolic-full-name", "@{u}");
        } catch (RuntimeException ignored) {
            return false;
        }
        return !runGitText(worktreePath, "log", "--oneline", "@{u}..HEAD").isBlank();
    }

    private boolean ensureManagedRootIgnored(Path repoRoot, Path worktreeRoot, List<String> warnings) {
        Path gitInfo = repoRoot.resolve(".git").resolve("info");
        Path exclude = gitInfo.resolve("exclude");
        try {
            Files.createDirectories(gitInfo);
            String existing = Files.exists(exclude)
                    ? Files.readString(exclude, StandardCharsets.UTF_8)
                    : "";
            List<String> required = new ArrayList<>();
            Path relativeRoot = repoRoot.relativize(worktreeRoot).normalize();
            if (!relativeRoot.toString().startsWith("..")) {
                required.add(relativeRoot.toString().replace('\\', '/') + "/");
            }
            required.add(".agent-task-workspace-liveness.json");
            required.add(".agent-task-workspace-include.json");
            StringBuilder updated = new StringBuilder(existing);
            for (String pattern : required) {
                if (!existing.contains(pattern)) {
                    if (updated.length() > 0 && updated.charAt(updated.length() - 1) != '\n') {
                        updated.append(System.lineSeparator());
                    }
                    updated.append(pattern).append(System.lineSeparator());
                }
            }
            if (!updated.toString().equals(existing)) {
                Files.writeString(exclude, updated.toString(), StandardCharsets.UTF_8);
            }
            return true;
        } catch (Exception error) {
            warnings.add("Не удалось обновить локальный git exclude для managed worktree root: " + sanitize(error.getMessage()));
            return false;
        }
    }

    private void writeWorkspaceMetadataFiles(
            Path worktreePath,
            UUID workspaceId,
            List<String> includeList,
            List<String> warnings
    ) {
        try {
            Files.writeString(
                    worktreePath.resolve(".agent-task-workspace-liveness.json"),
                    "{\"workspaceId\":\"" + workspaceId + "\",\"status\":\"alive\",\"source\":\"codex\"}",
                    StandardCharsets.UTF_8
            );
            Files.writeString(
                    worktreePath.resolve(".agent-task-workspace-include.json"),
                    "{\"includeList\":" + quotedJsonArray(includeList) + "}",
                    StandardCharsets.UTF_8
            );
        } catch (Exception error) {
            warnings.add("Не удалось записать liveness/include-list metadata в worktree: " + sanitize(error.getMessage()));
        }
    }

    private String lockWorktree(Path repoRoot, Path worktreePath, UUID workspaceId, List<String> warnings) {
        String reason = "agent-task-workspace:" + workspaceId;
        try {
            runGit(repoRoot, "worktree", "lock", "--reason", reason, worktreePath.toString());
            return "LOCKED_WITH_REASON";
        } catch (RuntimeException withReasonError) {
            try {
                runGit(repoRoot, "worktree", "lock", worktreePath.toString());
                warnings.add("Git worktree lock установлен без reason: " + sanitize(withReasonError.getMessage()));
                return "LOCKED";
            } catch (RuntimeException lockError) {
                warnings.add("Не удалось поставить git worktree lock: " + sanitize(lockError.getMessage()));
                return "LOCK_FAILED";
            }
        }
    }

    private void unlockWorktree(Path repoRoot, Path worktreePath) {
        try {
            runGit(repoRoot, "worktree", "unlock", worktreePath.toString());
        } catch (RuntimeException ignored) {
            // Cleanup may run for old or already-unlocked worktrees.
        }
    }

    private Map<String, Object> lifecycle(
            UUID workspaceId,
            Path repoRoot,
            Path worktreeRoot,
            Path worktreePath,
            String baseRef,
            String baseCommit,
            String branchName,
            boolean managedRootIgnored,
            List<String> includeList,
            String lockStatus
    ) {
        Map<String, Object> lifecycle = new LinkedHashMap<>();
        lifecycle.put("workspaceId", workspaceId.toString());
        lifecycle.put("repoRoot", repoRoot.toString());
        lifecycle.put("worktreeRoot", worktreeRoot.toString());
        lifecycle.put("worktreePath", worktreePath.toString());
        lifecycle.put("branchName", branchName);
        lifecycle.put("baseSync", Map.of(
                "baseRef", baseRef,
                "baseCommit", sanitize(baseCommit),
                "verified", true,
                "remoteFetch", "SKIPPED_LOCAL_WORKSPACE"
        ));
        lifecycle.put("managedRootIgnored", managedRootIgnored);
        lifecycle.put("includeList", includeList);
        lifecycle.put("includeListPath", worktreePath.resolve(".agent-task-workspace-include.json").toString());
        lifecycle.put("lock", Map.of(
                "status", lockStatus,
                "reason", "agent-task-workspace:" + workspaceId
        ));
        lifecycle.put("liveness", Map.of(
                "status", "ALIVE",
                "markerPath", worktreePath.resolve(".agent-task-workspace-liveness.json").toString(),
                "source", "git-worktree-lock+metadata-file"
        ));
        lifecycle.put("safeCleanupPolicy", Map.of(
                "requiresMergedOrAbandoned", true,
                "blocksUncommittedChanges", true,
                "blocksUnpushedCommitsWhenUpstreamExists", true,
                "blocksUnfinishedRouteRun", true
        ));
        return lifecycle;
    }

    private List<String> defaultIncludeList() {
        return List.of(
                ".env.example",
                "src/test",
                "src/main/resources",
                "docs",
                "AGENTS.md"
        );
    }

    private String quotedJsonArray(List<String> values) {
        return "[" + values.stream()
                .map(value -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
                .reduce((left, right) -> left + "," + right)
                .orElse("") + "]";
    }

    private Path resolveRepoRoot(String value) {
        Path repoRoot = hasText(value)
                ? Path.of(value.trim()).toAbsolutePath().normalize()
                : Path.of("").toAbsolutePath().normalize();
        if (!Files.isDirectory(repoRoot)) {
            throw new IllegalArgumentException("Repo root не найден: " + repoRoot);
        }
        requireAllowedRepoRoot(repoRoot);
        return repoRoot;
    }

    private Path resolveExistingPath(String value, String message) {
        Path path = Path.of(value).toAbsolutePath().normalize();
        if (!Files.exists(path)) {
            throw new IllegalArgumentException(message + " " + path);
        }
        return path;
    }

    private Path resolveWorktreeRoot(Path repoRoot) {
        String configured = properties.getTaskWorkspacesRoot();
        Path root = hasText(configured)
                ? Path.of(configured.trim())
                : Path.of(".agent-worktrees");
        if (!root.isAbsolute()) {
            root = repoRoot.resolve(root);
        }
        return root.toAbsolutePath().normalize();
    }

    private void requireAllowedRepoRoot(Path repoRoot) {
        Set<Path> allowed = allowedRepositoryRoots();
        for (Path root : allowed) {
            if (repoRoot.equals(root) || repoRoot.startsWith(root)) {
                return;
            }
        }
        throw new IllegalArgumentException("Repo root не входит в список разрешенных путей: " + repoRoot);
    }

    private Set<Path> allowedRepositoryRoots() {
        Set<Path> result = new LinkedHashSet<>();
        String configured = properties.getTaskWorkspacesAllowedRepositoryRoots();
        if (hasText(configured)) {
            Arrays.stream(configured.split("[,;]"))
                    .filter(this::hasText)
                    .map(String::trim)
                    .map(Path::of)
                    .map(Path::toAbsolutePath)
                    .map(Path::normalize)
                    .forEach(result::add);
        }
        result.add(Path.of("").toAbsolutePath().normalize());
        return result;
    }

    private void requireWithin(Path root, Path candidate, String message) {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path normalizedCandidate = candidate.toAbsolutePath().normalize();
        if (!normalizedCandidate.startsWith(normalizedRoot)) {
            throw new IllegalArgumentException(message + " root=" + normalizedRoot + " path=" + normalizedCandidate);
        }
    }

    private void ensureGitOperationsEnabled() {
        if (!properties.isTaskWorkspacesEnabled()) {
            throw new IllegalStateException("Рабочие окружения задач отключены feature flag.");
        }
        if (!properties.isTaskWorkspacesGitOperationsEnabled()) {
            throw new IllegalStateException("Git операции рабочих окружений отключены feature flag.");
        }
    }

    private void ensureCleanupEnabled() {
        ensureGitOperationsEnabled();
        if (!properties.isTaskWorkspacesCleanupEnabled()) {
            throw new IllegalStateException("Cleanup рабочих окружений отключен feature flag.");
        }
    }

    private String runGitText(Path workingDirectory, String... args) {
        GitCommandResult result = runGit(workingDirectory, args);
        return result.stdout();
    }

    private GitCommandResult runGit(Path workingDirectory, String... args) {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(workingDirectory.toFile());
        try {
            Process process = builder.start();
            boolean finished = process.waitFor(GIT_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IllegalStateException("Git команда превысила лимит времени: " + safeCommand(command));
            }
            String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            if (process.exitValue() != 0) {
                throw new IllegalStateException("Git команда завершилась ошибкой: "
                        + safeCommand(command) + "; " + sanitize(stderr));
            }
            return new GitCommandResult(stdout, stderr);
        } catch (IOException error) {
            throw new IllegalStateException("Не удалось запустить git команду: " + safeCommand(command), error);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Git команда прервана: " + safeCommand(command), error);
        }
    }

    private List<String> changedFiles(String status) {
        if (!hasText(status)) {
            return List.of();
        }
        return status.lines()
                .map(line -> line.length() <= 3 ? line : line.substring(3))
                .map(String::trim)
                .filter(this::hasText)
                .distinct()
                .toList();
    }

    private String joinDiff(String first, String second) {
        String left = first == null ? "" : first.trim();
        String right = second == null ? "" : second.trim();
        if (left.isBlank()) {
            return right;
        }
        if (right.isBlank()) {
            return left;
        }
        return left + System.lineSeparator() + right;
    }

    private List<String> diffWarnings(List<String> files, String unifiedDiff) {
        List<String> warnings = new ArrayList<>();
        for (String file : files) {
            String normalized = file.toLowerCase(Locale.ROOT);
            if (normalized.contains("migration")) {
                warnings.add("Изменены миграции БД.");
            }
            if (normalized.contains("security") || normalized.contains("auth")) {
                warnings.add("Изменена зона безопасности или авторизации.");
            }
            if (normalized.contains("application.yml") || normalized.contains("application.yaml")) {
                warnings.add("Изменена конфигурация приложения.");
            }
            if (normalized.startsWith(".env") || normalized.contains("secret")) {
                warnings.add("Diff содержит путь, похожий на секрет.");
            }
        }
        if (SECRET_PATTERN.matcher(unifiedDiff == null ? "" : unifiedDiff).find()) {
            warnings.add("Diff содержит строки, похожие на секреты; вывод отредактирован.");
        }
        return warnings.stream().distinct().toList();
    }

    private String sanitize(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String redacted = SECRET_PATTERN.matcher(value).replaceAll("$1=[REDACTED]");
        return AgentRuntimeRedactor.redactText(redacted);
    }

    private String sanitizeWorktreeName(String value) {
        String normalized = value == null ? "task" : value.trim().toLowerCase(Locale.ROOT);
        normalized = normalized.replaceAll("[^a-z0-9а-яё._-]+", "-");
        normalized = normalized.replaceAll("(^-+|-+$)", "");
        if (normalized.isBlank()) {
            return "task";
        }
        return normalized.length() > 48 ? normalized.substring(0, 48) : normalized;
    }

    private String shortId(UUID value) {
        return value.toString().replace("-", "").substring(0, 12);
    }

    private String firstNonBlank(String value, String fallback) {
        return hasText(value) ? value.trim() : fallback;
    }

    private String safeCommand(List<String> command) {
        return String.join(" ", command.stream().map(this::sanitize).toList());
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Хранит компактный набор данных Git Command Result, передаваемый внутри контура рабочих областей agent runtime.
     */
    private record GitCommandResult(String stdout, String stderr) {
    }
}
