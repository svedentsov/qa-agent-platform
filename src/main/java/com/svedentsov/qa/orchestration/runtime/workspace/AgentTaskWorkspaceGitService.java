package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.AgentTaskWorkspaceScmProperties;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceCanonicalPathPolicy;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceGitCommandExecutor;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceGitFact;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceGitFactInspector;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceProcessRunner;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceScmScheduler;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceScmSnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceUpstreamObservation;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Безопасный Git/SCM-адаптер изолированных рабочих окружений.
 */
@Service
public class AgentTaskWorkspaceGitService implements AutoCloseable {

    private static final Pattern SECRET_PATTERN = Pattern.compile(
        "(?i)(api[_-]?key|token|secret|password|authorization|bearer)\\s*[:=]\\s*[^\\s\"']+"
    );
    private static final Pattern SAFE_BASE_REF = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._/-]{0,254}");

    private final AgentWorkflowProperties properties;
    private final WorkspaceCanonicalPathPolicy pathPolicy;
    private final WorkspaceGitCommandExecutor git;
    private final WorkspaceGitFactInspector factInspector;
    private final WorkspaceScmScheduler scmScheduler;
    private final boolean ownsScheduler;

    @Autowired
    public AgentTaskWorkspaceGitService(
        AgentWorkflowProperties properties,
        WorkspaceCanonicalPathPolicy pathPolicy,
        WorkspaceGitCommandExecutor git,
        WorkspaceGitFactInspector factInspector,
        WorkspaceScmScheduler scmScheduler
    ) {
        if (pathPolicy == null || git == null || factInspector == null || scmScheduler == null) {
            throw new IllegalArgumentException("SCM collaborators are required");
        }
        this.properties = properties == null ? new AgentWorkflowProperties() : properties;
        this.pathPolicy = pathPolicy;
        this.git = git;
        this.factInspector = factInspector;
        this.scmScheduler = scmScheduler;
        this.ownsScheduler = false;
    }

    /** Упрощённый конструктор для изолированных тестов и CLI-адаптеров. */
    public AgentTaskWorkspaceGitService(AgentWorkflowProperties properties) {
        this.properties = properties == null ? new AgentWorkflowProperties() : properties;
        AgentTaskWorkspaceScmProperties scmProperties = new AgentTaskWorkspaceScmProperties();
        this.pathPolicy = new WorkspaceCanonicalPathPolicy(this.properties);
        WorkspaceProcessRunner processRunner = new WorkspaceProcessRunner(scmProperties);
        this.git = new WorkspaceGitCommandExecutor(scmProperties, this.pathPolicy, processRunner);
        this.factInspector = new WorkspaceGitFactInspector(this.git);
        this.scmScheduler = new WorkspaceScmScheduler(scmProperties);
        this.ownsScheduler = true;
    }

    public Mono<AgentTaskWorkspaceGitResult> createWorkspaceAsync(
        UUID workspaceId,
        String repoRootValue,
        String baseRefValue,
        String taskTitle
    ) {
        return scmScheduler.submit(() -> createWorkspaceBlocking(workspaceId, repoRootValue, baseRefValue, taskTitle));
    }

    /** Совместимая блокирующая обёртка; новые вызовы должны использовать {@link #createWorkspaceAsync}. */
    public AgentTaskWorkspaceGitResult createWorkspace(
        UUID workspaceId,
        String repoRootValue,
        String baseRefValue,
        String taskTitle
    ) {
        return scmScheduler.await(() -> createWorkspaceBlocking(workspaceId, repoRootValue, baseRefValue, taskTitle));
    }

    public Mono<AgentTaskWorkspaceDiff> diffAsync(AgentTaskWorkspace workspace) {
        return scmScheduler.submit(() -> diffBlocking(workspace));
    }

    /** Совместимая блокирующая обёртка; новые вызовы должны использовать {@link #diffAsync}. */
    public AgentTaskWorkspaceDiff diff(AgentTaskWorkspace workspace) {
        return scmScheduler.await(() -> diffBlocking(workspace));
    }

    public Mono<Void> cleanupAsync(AgentTaskWorkspace workspace) {
        return scmScheduler.submit(() -> {
            cleanupBlocking(workspace);
            return null;
        }).then();
    }

    /** Совместимая блокирующая обёртка; новые вызовы должны использовать {@link #cleanupAsync}. */
    public void cleanup(AgentTaskWorkspace workspace) {
        scmScheduler.await(() -> {
            cleanupBlocking(workspace);
            return null;
        });
    }

    public Mono<WorkspaceGitFact> uncommittedChangesFactAsync(AgentTaskWorkspace workspace) {
        return scmScheduler.submit(() -> uncommittedChangesFactBlocking(workspace));
    }

    /** Совместимая блокирующая обёртка для трёхзначного факта. */
    public WorkspaceGitFact uncommittedChangesFact(AgentTaskWorkspace workspace) {
        return scmScheduler.await(() -> uncommittedChangesFactBlocking(workspace));
    }

    public Mono<WorkspaceGitFact> unpushedCommitsFactAsync(AgentTaskWorkspace workspace) {
        return scmScheduler.submit(() -> unpushedCommitsFactBlocking(workspace));
    }

    /** Совместимая блокирующая обёртка для трёхзначного факта. */
    public WorkspaceGitFact unpushedCommitsFact(AgentTaskWorkspace workspace) {
        return scmScheduler.await(() -> unpushedCommitsFactBlocking(workspace));
    }

    public Mono<WorkspaceScmSnapshot> snapshotAsync(AgentTaskWorkspace workspace) {
        return scmScheduler.submit(() -> snapshotBlocking(workspace));
    }

    /** Совместимая блокирующая обёртка для снимка SCM. */
    public WorkspaceScmSnapshot snapshot(AgentTaskWorkspace workspace) {
        return scmScheduler.await(() -> snapshotBlocking(workspace));
    }

    /** Старый блокирующий boolean-контракт теперь отклоняет UNKNOWN вместо ложного FALSE. */
    public boolean hasUncommittedChanges(AgentTaskWorkspace workspace) {
        return uncommittedChangesFact(workspace).requireKnown();
    }

    /** Старый блокирующий boolean-контракт теперь отклоняет UNKNOWN вместо ложного FALSE. */
    public boolean hasUnpushedCommits(AgentTaskWorkspace workspace) {
        return unpushedCommitsFact(workspace).requireKnown();
    }

    private AgentTaskWorkspaceGitResult createWorkspaceBlocking(
        UUID workspaceId,
        String repoRootValue,
        String baseRefValue,
        String taskTitle
    ) {
        ensureGitOperationsEnabled();
        UUID effectiveId = workspaceId == null ? UUID.randomUUID() : workspaceId;
        Path repoRoot = pathPolicy.resolveRepositoryRoot(repoRootValue);
        String baseRef = validateBaseRef(hasText(baseRefValue) ? baseRefValue.trim() : "HEAD");
        String baseCommit = runGitText(
            repoRoot,
            repoRoot,
            "rev-parse", "--verify", "--end-of-options", baseRef + "^{commit}"
        ).trim();
        Path worktreeRoot = pathPolicy.prepareWorktreeRoot(repoRoot);
        String branchName = "agent/wt-" + shortId(effectiveId);
        String worktreeName = sanitizeWorktreeName(firstNonBlank(taskTitle, "wt-" + shortId(effectiveId)));
        Path worktreePath = pathPolicy.worktreeCandidate(
            worktreeRoot,
            worktreeName + "-" + shortId(effectiveId)
        );

        List<String> warnings = new ArrayList<>();
        boolean managedRootIgnored = ensureManagedRootIgnored(repoRoot, worktreeRoot, warnings);
        boolean worktreeAdded = false;
        try {
            runGit(repoRoot, repoRoot, "worktree", "add", "-B", branchName, worktreePath.toString(), baseCommit);
            worktreeAdded = true;
            worktreePath = pathPolicy.revalidateExistingWithin(worktreeRoot, worktreePath, "Created worktree");
            List<String> includeList = defaultIncludeList();
            writeWorkspaceMetadataFiles(worktreePath, effectiveId, includeList);
            String lockStatus = lockWorktree(repoRoot, worktreePath, effectiveId, warnings);
            String headCommit = runGitText(worktreeRoot, worktreePath, "rev-parse", "--verify", "HEAD^{commit}").trim();
            if (!baseCommit.equals(headCommit)) {
                throw new IllegalStateException("Created worktree HEAD differs from resolved base commit");
            }
            WorkspaceGitFact remoteFreshness = WorkspaceGitFact.unknown(
                "REMOTE_NOT_FETCHED",
                "Only the local base ref was resolved",
                Instant.now()
            );
            WorkspaceGitFact uncommitted = uncommittedChangesFact(worktreeRoot, worktreePath);
            WorkspaceGitFact unpushed = unpushedCommitsFact(worktreeRoot, worktreePath);
            return new AgentTaskWorkspaceGitResult(
                repoRoot,
                worktreePath,
                branchName,
                baseRef,
                warnings,
                lifecycle(
                    effectiveId,
                    repoRoot,
                    worktreeRoot,
                    worktreePath,
                    baseRef,
                    baseCommit,
                    headCommit,
                    branchName,
                    managedRootIgnored,
                    includeList,
                    lockStatus,
                    remoteFreshness,
                    uncommitted,
                    unpushed
                )
            );
        } catch (RuntimeException error) {
            if (worktreeAdded) {
                bestEffortRemoveFailedWorktree(repoRoot, worktreeRoot, worktreePath);
            }
            throw error;
        }
    }

    private AgentTaskWorkspaceDiff diffBlocking(AgentTaskWorkspace workspace) {
        WorkspacePaths paths = requireWorkspacePaths(workspace);
        String status = runGitText(paths.worktreeRoot(), paths.worktreePath(), "status", "--short");
        String summary = joinDiff(
            runGitText(
                paths.worktreeRoot(), paths.worktreePath(),
                "diff", "--no-ext-diff", "--no-textconv", "--cached", "--stat"
            ),
            runGitText(
                paths.worktreeRoot(), paths.worktreePath(),
                "diff", "--no-ext-diff", "--no-textconv", "--stat"
            )
        );
        String unified = joinDiff(
            runGitText(
                paths.worktreeRoot(), paths.worktreePath(),
                "diff", "--no-ext-diff", "--no-textconv", "--cached", "--", "."
            ),
            runGitText(
                paths.worktreeRoot(), paths.worktreePath(),
                "diff", "--no-ext-diff", "--no-textconv", "--", "."
            )
        );
        List<String> files = changedFiles(status);
        List<String> warnings = diffWarnings(files, unified);
        return new AgentTaskWorkspaceDiff(sanitize(summary), sanitize(unified), files, warnings);
    }

    private void cleanupBlocking(AgentTaskWorkspace workspace) {
        ensureCleanupEnabled();
        WorkspacePaths paths = requireWorkspacePaths(workspace);
        unlockWorktree(paths.repoRoot(), paths.worktreePath());
        runGit(paths.repoRoot(), paths.repoRoot(), "worktree", "remove", paths.worktreePath().toString());
        runGit(paths.repoRoot(), paths.repoRoot(), "worktree", "prune");
    }

    private WorkspaceGitFact uncommittedChangesFactBlocking(AgentTaskWorkspace workspace) {
        Instant observedAt = Instant.now();
        try {
            WorkspacePaths paths = requireWorkspacePaths(workspace);
            return factInspector.uncommittedChanges(paths.worktreeRoot(), paths.worktreePath(), observedAt);
        } catch (RuntimeException error) {
            return unknownFact("WORKTREE_UNAVAILABLE", error, observedAt);
        }
    }

    private WorkspaceGitFact unpushedCommitsFactBlocking(AgentTaskWorkspace workspace) {
        Instant observedAt = Instant.now();
        try {
            WorkspacePaths paths = requireWorkspacePaths(workspace);
            return factInspector.unpushedCommits(paths.worktreeRoot(), paths.worktreePath(), observedAt);
        } catch (RuntimeException error) {
            return unknownFact("WORKTREE_UNAVAILABLE", error, observedAt);
        }
    }

    private WorkspaceGitFact uncommittedChangesFact(
        Path worktreeRoot,
        Path worktreePath
    ) {
        return factInspector.uncommittedChanges(worktreeRoot, worktreePath, Instant.now());
    }

    private WorkspaceGitFact unpushedCommitsFact(
        Path worktreeRoot,
        Path worktreePath
    ) {
        return factInspector.unpushedCommits(worktreeRoot, worktreePath, Instant.now());
    }

    private WorkspaceScmSnapshot snapshotBlocking(AgentTaskWorkspace workspace) {
        Instant observedAt = Instant.now();
        UUID workspaceId = workspace == null ? null : workspace.getId();
        try {
            WorkspacePaths paths = requireWorkspacePaths(workspace);
            String headCommit = runGitText(
                paths.worktreeRoot(), paths.worktreePath(), "rev-parse", "--verify", "HEAD^{commit}"
            ).trim();
            String baseCommit = "";
            if (workspace != null && hasText(workspace.getBaseRef())) {
                String baseRef = validateBaseRef(workspace.getBaseRef());
                baseCommit = runGitText(
                    paths.repoRoot(), paths.repoRoot(),
                    "rev-parse", "--verify", "--end-of-options", baseRef + "^{commit}"
                ).trim();
            }
            WorkspaceUpstreamObservation upstream = factInspector.observeUpstream(
                paths.worktreeRoot(), paths.worktreePath(), observedAt
            );
            WorkspaceGitFact upstreamFact = upstream.fact();
            String upstreamRef = upstream.ref();
            WorkspaceGitFact uncommitted = factInspector.uncommittedChanges(
                paths.worktreeRoot(), paths.worktreePath(), observedAt
            );
            WorkspaceGitFact unpushed = factInspector.unpushedCommits(
                paths.worktreeRoot(), paths.worktreePath(), observedAt, upstream
            );
            String status = runGitText(
                paths.worktreeRoot(), paths.worktreePath(), "status", "--porcelain=v1", "--untracked-files=all"
            );
            String rawDiff = joinDiff(
                runGitText(
                    paths.worktreeRoot(), paths.worktreePath(),
                    "diff", "--no-ext-diff", "--no-textconv", "--cached", "--binary", "--", "."
                ),
                runGitText(
                    paths.worktreeRoot(), paths.worktreePath(),
                    "diff", "--no-ext-diff", "--no-textconv", "--binary", "--", "."
                )
            );
            String diffHash = sha256(status + "\n" + rawDiff);
            String gitVersion = runGitText(paths.repoRoot(), paths.repoRoot(), "--version").trim();
            String snapshotHash = canonicalHash(
                workspaceId, paths.repoRoot(), paths.worktreePath(),
                baseCommit, headCommit, upstreamRef,
                upstreamFact.status(), upstreamFact.reasonCode(), upstreamFact.detail(),
                uncommitted.status(), uncommitted.reasonCode(), uncommitted.detail(),
                unpushed.status(), unpushed.reasonCode(), unpushed.detail(),
                diffHash, gitVersion, observedAt
            );
            return new WorkspaceScmSnapshot(
                workspaceId,
                paths.repoRoot().toString(),
                paths.worktreePath().toString(),
                baseCommit,
                headCommit,
                upstreamRef,
                upstreamFact,
                uncommitted,
                unpushed,
                diffHash,
                gitVersion,
                observedAt,
                snapshotHash
            );
        } catch (RuntimeException error) {
            WorkspaceGitFact unknown = unknownFact("SCM_SNAPSHOT_UNAVAILABLE", error, observedAt);
            String repoRoot = workspace == null ? "" : safe(workspace.getRepoRoot());
            String worktreePath = workspace == null ? "" : safe(workspace.getWorktreePath());
            String snapshotHash = canonicalHash(
                workspaceId, repoRoot, worktreePath,
                "", "", "",
                unknown.status(), unknown.reasonCode(), unknown.detail(),
                unknown.status(), unknown.reasonCode(), unknown.detail(),
                unknown.status(), unknown.reasonCode(), unknown.detail(),
                "", "", observedAt
            );
            return new WorkspaceScmSnapshot(
                workspaceId,
                repoRoot,
                worktreePath,
                "", "", "",
                unknown, unknown, unknown,
                "", "", observedAt, snapshotHash
            );
        }
    }

    private WorkspacePaths requireWorkspacePaths(AgentTaskWorkspace workspace) {
        if (workspace == null || !hasText(workspace.getRepoRoot()) || !hasText(workspace.getWorktreePath())) {
            throw new IllegalArgumentException("Workspace repo/worktree paths are required");
        }
        Path repoRoot = pathPolicy.resolveRepositoryRoot(workspace.getRepoRoot());
        Path worktreeRoot = pathPolicy.existingWorktreeRoot(repoRoot);
        Path worktreePath = pathPolicy.resolveExistingWorktree(repoRoot, workspace.getWorktreePath());
        return new WorkspacePaths(repoRoot, worktreeRoot, worktreePath);
    }

    private boolean ensureManagedRootIgnored(Path repoRoot, Path worktreeRoot, List<String> warnings) {
        Path gitRoot = repoRoot.resolve(".git");
        if (!Files.isDirectory(gitRoot, LinkOption.NOFOLLOW_LINKS)) {
            warnings.add("Git common directory is not a local .git directory; managed root ignore was not changed.");
            return false;
        }
        try {
            gitRoot = pathPolicy.revalidateExistingWithin(repoRoot, gitRoot, "Git metadata directory");
            Path info = gitRoot.resolve("info");
            if (!Files.exists(info, LinkOption.NOFOLLOW_LINKS)) {
                Files.createDirectory(info);
            }
            info = pathPolicy.revalidateExistingWithin(gitRoot, info, "Git info directory");
            Path exclude = pathPolicy.safeFileTarget(gitRoot, info.resolve("exclude"), "Git exclude file");
            String existing = Files.exists(exclude, LinkOption.NOFOLLOW_LINKS)
                ? readStringNoFollow(exclude)
                : "";
            List<String> required = new ArrayList<>();
            if (worktreeRoot.startsWith(repoRoot)) {
                required.add(repoRoot.relativize(worktreeRoot).toString().replace('\\', '/') + "/");
            }
            required.add(".agent-task-workspace-liveness.json");
            required.add(".agent-task-workspace-include.json");
            StringBuilder updated = new StringBuilder(existing);
            for (String pattern : required) {
                if (!existing.lines().anyMatch(line -> line.trim().equals(pattern))) {
                    if (!updated.isEmpty() && updated.charAt(updated.length() - 1) != '\n') {
                        updated.append(System.lineSeparator());
                    }
                    updated.append(pattern).append(System.lineSeparator());
                }
            }
            if (!updated.toString().equals(existing)) {
                writeStringNoFollow(exclude, updated.toString());
            }
            String verified = readStringNoFollow(exclude);
            if (required.stream().anyMatch(pattern -> verified.lines().noneMatch(line -> line.trim().equals(pattern)))) {
                throw new IllegalStateException("Managed Git exclude verification failed");
            }
            return true;
        } catch (Exception error) {
            warnings.add("Managed Git exclude was not updated: "
                + ImprovementContractValues.safeErrorSummary(error));
            return false;
        }
    }

    private void writeWorkspaceMetadataFiles(
        Path worktreePath,
        UUID workspaceId,
        List<String> includeList
    ) {
        Path liveness = pathPolicy.safeFileTarget(
            worktreePath,
            worktreePath.resolve(".agent-task-workspace-liveness.json"),
            "Workspace liveness marker"
        );
        Path includes = pathPolicy.safeFileTarget(
            worktreePath,
            worktreePath.resolve(".agent-task-workspace-include.json"),
            "Workspace include-list"
        );
        String livenessJson = "{\"workspaceId\":\"" + workspaceId
            + "\",\"status\":\"alive\",\"source\":\"git-worktree\"}";
        String includesJson = "{\"includeList\":" + quotedJsonArray(includeList) + "}";
        try {
            Files.writeString(
                liveness,
                livenessJson,
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS
            );
            Files.writeString(
                includes,
                includesJson,
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS
            );
            pathPolicy.safeFileTarget(worktreePath, liveness, "Workspace liveness marker");
            pathPolicy.safeFileTarget(worktreePath, includes, "Workspace include-list");
            if (!livenessJson.equals(readStringNoFollow(liveness))
                || !includesJson.equals(readStringNoFollow(includes))) {
                throw new IllegalStateException("Workspace metadata verification failed");
            }
        } catch (IOException error) {
            throw new IllegalStateException("Unable to persist workspace liveness metadata", error);
        }
    }

    private String lockWorktree(Path repoRoot, Path worktreePath, UUID workspaceId, List<String> warnings) {
        String reason = "agent-task-workspace:" + workspaceId;
        try {
            runGit(repoRoot, repoRoot, "worktree", "lock", "--reason", reason, worktreePath.toString());
            return "LOCKED_WITH_REASON";
        } catch (RuntimeException withReasonError) {
            try {
                runGit(repoRoot, repoRoot, "worktree", "lock", worktreePath.toString());
                warnings.add("Git worktree lock was created without reason: "
                    + ImprovementContractValues.safeErrorSummary(withReasonError));
                return "LOCKED";
            } catch (RuntimeException lockError) {
                throw new IllegalStateException("Unable to lock managed Git worktree", lockError);
            }
        }
    }

    private void unlockWorktree(Path repoRoot, Path worktreePath) {
        try {
            runGit(repoRoot, repoRoot, "worktree", "unlock", worktreePath.toString());
        } catch (RuntimeException ignored) {
            // Cleanup may run for an old or already-unlocked worktree.
        }
    }

    private void bestEffortRemoveFailedWorktree(Path repoRoot, Path worktreeRoot, Path worktreePath) {
        try {
            Path verified = pathPolicy.revalidateExistingWithin(worktreeRoot, worktreePath, "Failed worktree cleanup");
            unlockWorktree(repoRoot, verified);
            runGit(repoRoot, repoRoot, "worktree", "remove", "--force", verified.toString());
            runGit(repoRoot, repoRoot, "worktree", "prune");
        } catch (RuntimeException ignored) {
            // Unsafe or ambiguous cleanup is deliberately not forced.
        }
    }

    private Map<String, Object> lifecycle(
        UUID workspaceId,
        Path repoRoot,
        Path worktreeRoot,
        Path worktreePath,
        String baseRef,
        String baseCommit,
        String headCommit,
        String branchName,
        boolean managedRootIgnored,
        List<String> includeList,
        String lockStatus,
        WorkspaceGitFact remoteFreshness,
        WorkspaceGitFact uncommitted,
        WorkspaceGitFact unpushed
    ) {
        Map<String, Object> localBase = new LinkedHashMap<>();
        localBase.put("status", "VERIFIED_LOCAL");
        localBase.put("baseRef", baseRef);
        localBase.put("baseCommit", baseCommit);
        localBase.put("headCommit", headCommit);
        localBase.put("matchesHead", baseCommit.equals(headCommit));

        Map<String, Object> baseSync = new LinkedHashMap<>();
        baseSync.put("verified", false);
        baseSync.put("verificationStatus", "LOCAL_ONLY");
        baseSync.put("localBase", Map.copyOf(localBase));
        baseSync.put("remoteFreshness", remoteFreshness.toMap());

        Map<String, Object> lifecycle = new LinkedHashMap<>();
        lifecycle.put("workspaceId", workspaceId.toString());
        lifecycle.put("repoRoot", repoRoot.toString());
        lifecycle.put("worktreeRoot", worktreeRoot.toString());
        lifecycle.put("worktreePath", worktreePath.toString());
        lifecycle.put("branchName", branchName);
        lifecycle.put("baseSync", Map.copyOf(baseSync));
        lifecycle.put("managedRootIgnored", managedRootIgnored);
        lifecycle.put("includeList", includeList);
        lifecycle.put("includeListPath", worktreePath.resolve(".agent-task-workspace-include.json").toString());
        lifecycle.put("lock", Map.of(
            "status", lockStatus,
            "verified", true,
            "reason", "agent-task-workspace:" + workspaceId
        ));
        lifecycle.put("liveness", Map.of(
            "status", "ALIVE",
            "verified", true,
            "markerPath", worktreePath.resolve(".agent-task-workspace-liveness.json").toString(),
            "source", "git-worktree-lock+verified-metadata-file"
        ));
        lifecycle.put("gitFacts", Map.of(
            "uncommittedChanges", uncommitted.toMap(),
            "unpushedCommits", unpushed.toMap()
        ));
        lifecycle.put("safeCleanupPolicy", Map.of(
            "requiresMergedOrAbandoned", true,
            "blocksUncommittedChanges", true,
            "blocksUnpushedCommits", true,
            "unknownGitFactsBlockCleanup", true,
            "blocksUnfinishedRouteRun", true
        ));
        return lifecycle;
    }

    private List<String> defaultIncludeList() {
        return List.of("docker-compose.yml", "src/test", "src/main/resources", "docs", "AGENTS.md");
    }

    private String quotedJsonArray(List<String> values) {
        return "[" + values.stream()
            .map(value -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
            .reduce((left, right) -> left + "," + right)
            .orElse("") + "]";
    }

    private String readStringNoFollow(Path path) throws IOException {
        try (var stream = Files.newInputStream(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void writeStringNoFollow(Path path, String value) throws IOException {
        Files.writeString(
            path,
            value,
            StandardCharsets.UTF_8,
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE,
            LinkOption.NOFOLLOW_LINKS
        );
    }

    private void ensureGitOperationsEnabled() {
        if (!properties.isTaskWorkspacesEnabled()) {
            throw new IllegalStateException("Task workspaces are disabled");
        }
        if (!properties.isTaskWorkspacesGitOperationsEnabled()) {
            throw new IllegalStateException("Task workspace Git operations are disabled");
        }
    }

    private void ensureCleanupEnabled() {
        ensureGitOperationsEnabled();
        if (!properties.isTaskWorkspacesCleanupEnabled()) {
            throw new IllegalStateException("Task workspace cleanup is disabled");
        }
    }

    private String runGitText(Path allowedRoot, Path workingDirectory, String... args) {
        return git.text(allowedRoot, workingDirectory, args);
    }

    private void runGit(Path allowedRoot, Path workingDirectory, String... args) {
        git.require(allowedRoot, workingDirectory, args);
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
            if (normalized.contains("migration")) warnings.add("Database migrations changed.");
            if (normalized.contains("security") || normalized.contains("auth")) {
                warnings.add("Security or authorization area changed.");
            }
            if (normalized.contains("application.yml") || normalized.contains("application.yaml")) {
                warnings.add("Application configuration changed.");
            }
            if (normalized.startsWith(".env") || normalized.contains("secret")) {
                warnings.add("Diff contains a path resembling a secret.");
            }
        }
        if (SECRET_PATTERN.matcher(unifiedDiff == null ? "" : unifiedDiff).find()) {
            warnings.add("Diff contained secret-like text; rendered output was redacted.");
        }
        return warnings.stream().distinct().toList();
    }

    private WorkspaceGitFact unknownFact(String reasonCode, Throwable error, Instant observedAt) {
        return WorkspaceGitFact.unknown(
            reasonCode,
            ImprovementContractValues.safeErrorSummary(error),
            observedAt
        );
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
        normalized = normalized.replaceAll("[^a-z0-9._-]+", "-");
        normalized = normalized.replaceAll("(^-+|-+$)", "");
        if (normalized.isBlank()) {
            return "task";
        }
        return normalized.length() > 48 ? normalized.substring(0, 48) : normalized;
    }

    private String validateBaseRef(String value) {
        String ref = value == null ? "" : value.trim();
        if (!SAFE_BASE_REF.matcher(ref).matches()
            || ref.startsWith("-")
            || ref.contains("..")
            || ref.contains("//")
            || ref.endsWith("/")
            || ref.endsWith(".")
            || ref.toLowerCase(Locale.ROOT).endsWith(".lock")) {
            throw new IllegalArgumentException("Base ref contains unsupported or unsafe syntax");
        }
        return ref;
    }

    private String shortId(UUID value) {
        return value.toString().replace("-", "").substring(0, 12);
    }

    private String firstNonBlank(String value, String fallback) {
        return hasText(value) ? value.trim() : fallback;
    }

    private String safe(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    private String canonicalHash(Object... values) {
        StringBuilder canonical = new StringBuilder();
        for (Object value : values) {
            String part = safe(value);
            canonical.append(part.length()).append(':').append(part).append(';');
        }
        return sha256(canonical.toString());
    }

    @Override
    @PreDestroy
    public void close() {
        if (ownsScheduler) {
            scmScheduler.close();
        }
    }

    private record WorkspacePaths(Path repoRoot, Path worktreeRoot, Path worktreePath) {
    }

}
