package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentArtifactStoreProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspace;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRepository;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.treewalk.TreeWalk;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.SimpleFileVisitor;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

/**
 * Trusted local CI for an isolated workspace. It runs the exact selected Gradle tests and stores
 * a checksummed immutable provider record that is read again by {@link #fetchAuthoritative}.
 */
public final class LocalGradleRegressionCiGateway implements RegressionCiGateway {

    private static final Pattern JVM_TEST_ID = Pattern.compile(
            "[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)+");
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern PINNED_GRADLE_DISTRIBUTION = Pattern.compile(
            "https://services\\.gradle\\.org/distributions/gradle-[0-9]+(?:\\.[0-9]+){1,3}-(?:bin|all)\\.zip");
    private static final String GRADLE_8_14_5_DISTRIBUTION_URL =
            "https://services.gradle.org/distributions/gradle-8.14.5-bin.zip";
    private static final String GRADLE_8_14_5_DISTRIBUTION_SHA256 =
            "6f74b601422d6d6fc4e1f9a1ab6522f642c2fdcbc15ae33ebd30ba3d7198e854";
    private static final String GRADLE_8_14_5_WRAPPER_JAR_SHA256 =
            "7d3a4ac4de1c32b59bc6a4eb8ecb8e612ccd0cf1ae1e99f66902da64df296172";
    private static final Map<String, String> SUPPORTED_GRADLE_DISTRIBUTIONS = Map.of(
            GRADLE_8_14_5_DISTRIBUTION_URL, GRADLE_8_14_5_DISTRIBUTION_SHA256);
    private static final Pattern DEPENDENCY_DECLARATION = Pattern.compile(
            "(?i)\\b(?:api|implementation|compileOnly|runtimeOnly|testImplementation|testRuntimeOnly"
                    + "|annotationProcessor|classpath|enforcedPlatform|platform|add)\\s*(?:\\(|\\s)");
    private static final Pattern PLUGIN_VERSION_DECLARATION = Pattern.compile(
            "(?i)\\bid\\s*(?:\\(|\\s)[^\\r\\n]*\\bversion\\s*(?:\\(|\\s)");
    private static final Pattern CHANGING_DEPENDENCY_POLICY = Pattern.compile(
            "(?i)(?:changing\\s*=\\s*true|isChanging\\s*=\\s*true"
                    + "|cacheChangingModulesFor\\s*\\()");
    private static final Pattern DYNAMIC_VERSION_TOKEN = Pattern.compile(
            "(?i)(?:latest\\.(?:release|integration|milestone)|"
                    + "(?:^|[:=,'\\\"\\s])[^'\\\"\\s:]*\\+|-SNAPSHOT\\b)");
    private static final String IMPLEMENTATION_VERSION = "local-docker-gradle-ci-v4";
    private static final String RECORD_FORMAT_VERSION = "j2-local-ci-record-v4";
    private static final String MANIFEST_POLICY_VERSION = "j2-gradle-input-manifest-v1";
    private static final Duration CONTROL_COMMAND_TIMEOUT = Duration.ofMinutes(2);
    private static final Duration CONTROL_OUTPUT_DRAIN_TIMEOUT = Duration.ofSeconds(10);
    private static final int MAX_OUTPUT_BYTES = 8 * 1024 * 1024;
    private static final int MAX_CONTROL_OUTPUT_BYTES = 1024 * 1024;
    private static final int MAX_REPORT_FILES = 20_000;
    private static final long MAX_REPORT_FILE_BYTES = 16L * 1024 * 1024;
    private static final long MAX_REPORT_TOTAL_BYTES = 512L * 1024 * 1024;
    private static final int MAX_CONFIGURATION_FILES = 10_000;
    private static final long MAX_CONFIGURATION_FILE_BYTES = 32L * 1024 * 1024;
    private static final long MAX_CONFIGURATION_TOTAL_BYTES = 256L * 1024 * 1024;
    private static final int MAX_SOURCE_FILES = 100_000;
    private static final long MAX_SOURCE_FILE_BYTES = 128L * 1024 * 1024;
    private static final long MAX_SOURCE_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;
    private static final List<String> CONFIGURATION_MANIFEST_POLICY = List.of(
            "gradlew", "gradlew.bat", "gradle/wrapper/gradle-wrapper.jar",
                "gradle/wrapper/gradle-wrapper.properties", "**/*.gradle", "**/*.gradle.kts",
                "**/gradle.properties", "**/gradle.lockfile", "gradle/dependency-locks/**",
                "gradle/verification-metadata.xml", "gradle/*.versions.toml", ".gitmodules",
                "dependency-locks=required", "dependency-verification=required");
    private static final ReentrantLock[] JVM_LOCKS = createJvmLocks(256);

    private final AgentTaskWorkspaceRepository workspaces;
    private final RegressionWorkspacePathPort paths;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;
    private final ObjectMapper mapper;
    private final Path recordsRoot;
    private final HostGitToolchain toolchain;
    private final J2DockerSandbox sandbox;

    public LocalGradleRegressionCiGateway(
            AgentTaskWorkspaceRepository workspaces,
            RegressionWorkspacePathPort paths,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource,
            ObjectMapper mapper,
            AgentArtifactStoreProperties artifactStore,
            J2DockerSandbox sandbox
    ) {
        this.workspaces = Objects.requireNonNull(workspaces, "workspaces");
        this.paths = Objects.requireNonNull(paths, "paths");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.recordsRoot = Path.of(Objects.requireNonNull(artifactStore, "artifactStore").path())
                .toAbsolutePath().normalize().resolve("j2-local-ci");
        this.toolchain = resolveHostGitToolchain();
        this.sandbox = Objects.requireNonNull(sandbox, "sandbox");
    }

    @Override
    public String configurationHash() {
        return sha256(canonical(
                IMPLEMENTATION_VERSION,
                "host-worktree=exact-detached-head-input-only",
                "host-gradle-execution=forbidden",
                "source-transfer=docker-cp-owned-volume-no-bind",
                "safe-cleanup=owned-marker-and-no-follow",
                "manifest-policy=" + MANIFEST_POLICY_VERSION + "\n"
                        + String.join("\n", CONFIGURATION_MANIFEST_POLICY),
                "gradle-distributions=" + SUPPORTED_GRADLE_DISTRIBUTIONS,
                "gradle-wrapper-jar-sha256=" + GRADLE_8_14_5_WRAPPER_JAR_SHA256,
                "dependency-policy=reject-detectable-dynamic-and-changing-selectors",
                "docker-sandbox=" + sandbox.configurationHash(),
                "git.path=" + toolchain.gitExecutable(),
                "git.sha256=" + toolchain.gitExecutableHash(),
                "max-output-bytes=" + MAX_OUTPUT_BYTES,
                "max-configuration-total-bytes=" + MAX_CONFIGURATION_TOTAL_BYTES,
                "reports=container:/run/workspace/project/build/test-results/test/TEST-*.xml"
        ));
    }

    @Override
    public Mono<CiRunHandle> start(CiRunRequest request) {
        Objects.requireNonNull(request, "request");
        return workspaces.findById(request.binding().workspaceId())
                .switchIfEmpty(Mono.error(new IllegalStateException("J2_WORKSPACE_NOT_FOUND")))
                .flatMap(workspace -> Mono.fromCallable(() -> startBlocking(workspace, request))
                        .subscribeOn(Schedulers.boundedElastic()));
    }

    @Override
    public Mono<AuthoritativeCiRun> fetchAuthoritative(CiRunHandle handle) {
        Objects.requireNonNull(handle, "handle");
        return Mono.fromCallable(() -> readAuthoritative(handle))
                .subscribeOn(Schedulers.boundedElastic());
    }

    private CiRunHandle startBlocking(
            AgentTaskWorkspace workspace,
            CiRunRequest request
    ) throws Exception {
        validateTestIds(request.orderedTestIds());
        if (!configurationHash().equals(request.binding().ciConfigurationHash())) {
            throw new SecurityException("J2_CI_CONFIGURATION_MISMATCH");
        }
        Files.createDirectories(recordsRoot);
        Path recordPath = recordPath(request.requestId().toString());
        Path lockPath = lockPath(request.requestId().toString());
        ReentrantLock jvmLock = JVM_LOCKS[Math.floorMod(lockPath.hashCode(), JVM_LOCKS.length)];
        jvmLock.lockInterruptibly();
        try (FileChannel channel = FileChannel.open(lockPath,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                FileLock ignored = channel.lock()) {
            StoredRun reservation = null;
            if (Files.exists(recordPath)) {
                StoredRun existing = readStored(recordPath);
                requireReplayMatch(existing, request);
                if (existing.state() == RunState.COMPLETED) {
                    return existing.handle();
                }
                reservation = existing;
            }

            Path workspaceLockPath = workspaceLockPath(workspace.getId());
            ReentrantLock workspaceJvmLock = JVM_LOCKS[
                    Math.floorMod(workspaceLockPath.hashCode(), JVM_LOCKS.length)];
            workspaceJvmLock.lockInterruptibly();
            try (FileChannel workspaceChannel = FileChannel.open(workspaceLockPath,
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                    FileLock workspaceLock = workspaceChannel.lock()) {
                Path repositoryRoot = paths.resolveRepositoryRoot(workspace.getRepoRoot());
                Path sourceWorktree = paths.resolveExistingWorktree(
                        repositoryRoot, workspace.getWorktreePath());
                requireCommitExists(sourceWorktree, request.binding().headCommit());

                CiRunHandle handle;
                Instant acceptedAt;
                if (reservation == null) {
                    acceptedAt = notBefore(timeSource.now(), request.requestedAt());
                    handle = new CiRunHandle(
                            "local-gradle", safeProject(workspace), "selected-regression",
                            request.requestId().toString(), 1,
                            request.binding().bindingHash(), acceptedAt);
                    StoredRun newReservation = StoredRun.reserved(
                            request.idempotencyKey(), handle,
                            request.binding(), request.orderedTestIds());
                    writeStored(recordPath,
                            newReservation.withRecordHash(recordHash(newReservation)));
                } else {
                    handle = reservation.handle();
                    acceptedAt = handle.acceptedAt();
                    cleanupReservedRunIfPresent(sourceWorktree, request);
                }

                RunLayout layout = createRunLayout(request);
                CompletedRun completed;
                try {
                    addExactDetachedWorktree(sourceWorktree, layout, request.binding().headCommit());
                    requireExactCleanHead(layout.worktree(), request.binding().headCommit());
                    ConfigurationManifest manifest = readConfigurationManifest(
                            layout.worktree(), request.binding().headCommit());
                    requireGradleWrapper(layout.worktree());
                    exportExactCommitForDocker(layout.worktree(), request.binding().headCommit(),
                            layout.sourceExport());
                    String sourceHash = sourceTreeHash(layout.sourceExport());
                    ConfigurationManifest exportedManifest = readConfigurationManifest(
                            layout.sourceExport(), request.binding().headCommit());
                    if (!manifest.equals(exportedManifest)) {
                        throw new SecurityException("J2_CI_EXPORTED_CONFIGURATION_MISMATCH");
                    }
                    requireExactCleanHead(layout.worktree(), request.binding().headCommit());

                    Instant startedAt = notBefore(timeSource.now(), acceptedAt);
                    J2DockerSandboxRun sandboxRun = sandbox.execute(new J2DockerSandboxRequest(
                            request.requestId(), request.binding().bindingHash(),
                            request.orderedTestIds(), layout.sourceExport(), layout.marker(),
                            layout.transferValidationRoot(), layout.reportsRoot()));
                    Instant finishedAt = notBefore(timeSource.now(), startedAt);
                    if (!sourceHash.equals(sourceTreeHash(layout.sourceExport()))
                            || sandboxRun.receipt() == null
                            || !sourceHash.equals(sandboxRun.receipt().sourceTransferHash())
                            || !sha256File(layout.marker()).equals(
                                    sandboxRun.receipt().ownerMarkerHash())) {
                        throw new SecurityException("J2_CI_SOURCE_TRANSFER_RECEIPT_MISMATCH");
                    }
                    ProcessExecution process = processExecution(sandboxRun);
                    ReportEvidence reports = readReports(
                            layout.reportsRoot(), request.orderedTestIds());
                    requireExactCleanHead(layout.worktree(), request.binding().headCommit());
                    ConfigurationManifest postManifest = readConfigurationManifest(
                            layout.worktree(), request.binding().headCommit());
                    if (!manifest.equals(postManifest)) {
                        throw new SecurityException("J2_CI_CONFIGURATION_CHANGED_DURING_RUN");
                    }
                    CompletedExecution execution = completeExecution(
                            process, reports, sandboxRun.validation());
                    completed = new CompletedRun(startedAt, finishedAt, execution, manifest,
                            sandboxRun.receipt());
                } finally {
                    cleanupRunLayout(sourceWorktree, layout);
                }

                CompletedExecution execution = completed.execution();
                String resultDigest = digestResult(request, completed);
                StoredRun unsigned = StoredRun.completed(
                        request.idempotencyKey(), handle, request.binding(), request.orderedTestIds(),
                        execution.executedTestIds(), execution.outcome(), execution.exitCode(),
                        completed.startedAt(), completed.finishedAt(), resultDigest,
                        execution.output().fullHash(),
                        execution.output().truncated(), execution.output().totalBytes(),
                        execution.reportHash(), execution.reportValidation(),
                        completed.configurationManifest().manifestHash(),
                        completed.configurationManifest().files(), completed.sandboxReceipt());
                StoredRun stored = unsigned.withRecordHash(recordHash(unsigned));
                writeStored(recordPath, stored);
                return handle;
            } finally {
                workspaceJvmLock.unlock();
            }
        } finally {
            jvmLock.unlock();
        }
    }

    private AuthoritativeCiRun readAuthoritative(CiRunHandle handle) throws Exception {
        Path path = recordPath(handle.externalRunId());
        StoredRun stored = readStored(path);
        if (stored.state() != RunState.COMPLETED) {
            throw new IllegalStateException("J2_CI_RUN_INCOMPLETE");
        }
        if (!stored.handle().equals(handle)) {
            throw new SecurityException("J2_CI_HANDLE_RECORD_MISMATCH");
        }
        Instant fetchedAt = stored.finishedAt();
        EvidenceRef evidence = new EvidenceRef(
                UUID.nameUUIDFromBytes(("j2-local-ci-evidence\n" + stored.resultDigest())
                        .getBytes(StandardCharsets.UTF_8)), EvidenceKind.CI_RUN,
                stored.resultDigest(), EvidenceIntegrity.VERIFIED,
                "local-gradle-ci-record", handle.externalRunId(), fetchedAt);
        return new AuthoritativeCiRun(
                handle, stored.binding(), stored.executedTestIds(), stored.outcome(),
                stored.exitCode(), stored.startedAt(), stored.finishedAt(),
                stored.resultDigest(), List.of(evidence), fetchedAt);
    }

    private ProcessExecution processExecution(J2DockerSandboxRun run) {
        CiOutcome outcome = run.timedOut() ? CiOutcome.TIMED_OUT
                : run.exitCode() == 0 ? CiOutcome.SUCCEEDED : CiOutcome.FAILED;
        int exitCode = run.timedOut() ? -1 : run.exitCode();
        return new ProcessExecution(outcome, exitCode,
                new OutputEvidence(run.outputHash(), run.outputBytes(),
                        run.outputTruncated(), run.outputComplete()));
    }

    private RunLayout createRunLayout(CiRunRequest request) throws Exception {
        Path requestedRunsRoot = recordsRoot.resolve("isolated-runs").normalize();
        if (!requestedRunsRoot.startsWith(recordsRoot)) {
            throw new SecurityException("J2_CI_ISOLATED_ROOT_ESCAPE");
        }
        Files.createDirectories(requestedRunsRoot);
        Path runsRoot = requestedRunsRoot.toRealPath();
        RunLayout layout = runLayout(request, runsRoot);
        Files.createDirectory(layout.runRoot());
        boolean markerWritten = false;
        try {
            Files.writeString(layout.marker(), layout.markerValue(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            markerWritten = true;
            Files.createDirectory(layout.emptyHooks());
            Files.createDirectory(layout.sourceExport());
            Files.createDirectory(layout.transferValidationRoot());
            Files.createDirectory(layout.reportsRoot());
            return layout;
        } catch (Exception error) {
            try {
                if (markerWritten) {
                    requireOwnedRunLayout(layout);
                    safeDeleteTree(layout.runRoot(), runsRoot);
                } else {
                    Files.delete(layout.runRoot());
                }
            } catch (Exception cleanupError) {
                error.addSuppressed(cleanupError);
            }
            throw error;
        }
    }

    private RunLayout runLayout(CiRunRequest request, Path runsRoot) {
        String directoryName = "r-" + request.requestId().toString().replace("-", "") + "-"
                + request.binding().bindingHash().substring(0, 8);
        Path runRoot = runsRoot.resolve(directoryName).normalize();
        if (!runRoot.startsWith(runsRoot) || runRoot.equals(runsRoot)) {
            throw new SecurityException("J2_CI_ISOLATED_RUN_PATH_ESCAPE");
        }
        String markerValue = canonicalText(
                "j2-local-ci-owned-run-v1", request.requestId(), request.binding().bindingHash());
        return new RunLayout(runsRoot, runRoot, runRoot.resolve("w"),
                runRoot.resolve("owner.marker"), markerValue,
                runRoot.resolve("hooks"), runRoot.resolve("source"),
                runRoot.resolve("transfer-validation"), runRoot.resolve("reports"));
    }

    private void cleanupReservedRunIfPresent(Path sourceWorktree, CiRunRequest request)
            throws Exception {
        Path requestedRunsRoot = recordsRoot.resolve("isolated-runs").normalize();
        if (!Files.exists(requestedRunsRoot, LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isDirectory(requestedRunsRoot, LinkOption.NOFOLLOW_LINKS)) {
            throw new SecurityException("J2_CI_ISOLATED_ROOT_INVALID");
        }
        Path runsRoot = requestedRunsRoot.toRealPath();
        RunLayout existing = runLayout(request, runsRoot);
        if (!Files.exists(existing.runRoot(), LinkOption.NOFOLLOW_LINKS)) return;
        cleanupRunLayout(sourceWorktree, existing);
    }

    private void addExactDetachedWorktree(
            Path sourceWorktree,
            RunLayout layout,
            String expectedHead
    ) throws Exception {
        if (Files.exists(layout.worktree(), LinkOption.NOFOLLOW_LINKS)) {
            throw new SecurityException("J2_CI_ISOLATED_WORKTREE_ALREADY_EXISTS");
        }
        runGitControl(sourceWorktree, layout, List.of(
                "-c", "core.hooksPath=" + layout.emptyHooks(),
                "-c", "core.fsmonitor=false",
                "-c", "submodule.recurse=false",
                "worktree", "add", "--detach", "--force", "--force",
                layout.worktree().toString(), expectedHead));
        if (!Files.isDirectory(layout.worktree(), LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("J2_CI_ISOLATED_WORKTREE_NOT_CREATED");
        }
    }

    private void cleanupRunLayout(Path sourceWorktree, RunLayout layout) throws Exception {
        requireOwnedRunLayout(layout);
        Exception failure = null;
        if (Files.exists(layout.worktree(), LinkOption.NOFOLLOW_LINKS)) {
            try {
                requireNoReparseDirectories(layout.worktree(), layout.runRoot());
                Path dotGit = layout.worktree().resolve(".git");
                if (Files.exists(dotGit, LinkOption.NOFOLLOW_LINKS)) {
                    runGitControl(sourceWorktree, layout, List.of(
                            "-c", "core.hooksPath=" + layout.emptyHooks(),
                            "-c", "core.fsmonitor=false",
                            "worktree", "remove", "--force", layout.worktree().toString()));
                }
            } catch (Exception error) {
                failure = error;
            }
        }
        if (failure == null) {
            try {
                safeDeleteTree(layout.runRoot(), layout.runsRoot());
            } catch (Exception error) {
                failure = error;
            }
        }
        if (failure != null) {
            throw new IllegalStateException("J2_CI_ISOLATED_CLEANUP_FAILED", failure);
        }
    }

    private void requireNoReparseDirectories(Path root, Path allowedRoot) throws Exception {
        Path normalizedAllowed = allowedRoot.toAbsolutePath().normalize().toRealPath();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
                    throws java.io.IOException {
                Path noFollow = directory.toRealPath(LinkOption.NOFOLLOW_LINKS);
                Path followed = directory.toRealPath();
                if (attributes.isSymbolicLink() || attributes.isOther() || !noFollow.equals(followed)
                        || !followed.startsWith(normalizedAllowed)) {
                    throw new java.io.IOException("J2_CI_CLEANUP_REPARSE_POINT_REJECTED");
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void requireOwnedRunLayout(RunLayout layout) throws Exception {
        if (!Files.isDirectory(layout.runRoot(), LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(layout.marker(), LinkOption.NOFOLLOW_LINKS)
                || !Files.readString(layout.marker(), StandardCharsets.UTF_8)
                        .equals(layout.markerValue())) {
            throw new SecurityException("J2_CI_ISOLATED_OWNERSHIP_INVALID");
        }
        Path noFollow = layout.runRoot().toRealPath(LinkOption.NOFOLLOW_LINKS);
        Path followed = layout.runRoot().toRealPath();
        if (!noFollow.equals(followed) || !followed.startsWith(layout.runsRoot())) {
            throw new SecurityException("J2_CI_ISOLATED_OWNERSHIP_ESCAPE");
        }
    }

    private void safeDeleteTree(Path root, Path allowedRoot) throws Exception {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path normalizedAllowed = allowedRoot.toAbsolutePath().normalize();
        if (!normalizedRoot.startsWith(normalizedAllowed) || normalizedRoot.equals(normalizedAllowed)) {
            throw new SecurityException("J2_CI_CLEANUP_PATH_ESCAPE");
        }
        if (!Files.exists(normalizedRoot, LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(normalizedRoot, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
                    throws java.io.IOException {
                Path noFollow = directory.toRealPath(LinkOption.NOFOLLOW_LINKS);
                Path followed = directory.toRealPath();
                if (attributes.isSymbolicLink() || attributes.isOther() || !noFollow.equals(followed)
                        || !followed.startsWith(normalizedAllowed)) {
                    throw new java.io.IOException("J2_CI_CLEANUP_REPARSE_POINT_REJECTED");
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
                    throws java.io.IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, java.io.IOException error)
                    throws java.io.IOException {
                if (error != null) throw error;
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void runGitControl(Path sourceWorktree, RunLayout layout, List<String> arguments)
            throws Exception {
        List<String> command = new ArrayList<>();
        command.add(toolchain.gitExecutable().toString());
        command.addAll(arguments);
        ProcessBuilder processBuilder = new ProcessBuilder(command)
                .directory(sourceWorktree.toFile())
                .redirectErrorStream(true);
        processBuilder.environment().clear();
        processBuilder.environment().putAll(toolchain.fixedEnvironment());
        Process process = processBuilder.start();
        OutputCapture capture = new OutputCapture(MAX_CONTROL_OUTPUT_BYTES);
        Thread reader = Thread.ofVirtual().start(() -> capture.read(process.getInputStream()));
        boolean completed = process.waitFor(
                CONTROL_COMMAND_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        if (!completed) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
        }
        reader.join(CONTROL_OUTPUT_DRAIN_TIMEOUT.toMillis());
        if (reader.isAlive()) {
            capture.markIncomplete();
            reader.interrupt();
        }
        OutputEvidence output = capture.finish();
        int exitCode = completed && !process.isAlive() ? process.exitValue() : -1;
        if (!completed || !output.complete() || exitCode != 0) {
            String reason = !completed ? "TIMED_OUT" : !output.complete()
                    ? "OUTPUT_INCOMPLETE" : "EXIT_" + exitCode;
            throw new IllegalStateException(
                    "J2_GIT_CONTROL_COMMAND_FAILED_" + reason + "_" + output.fullHash());
        }
    }

    private Path requireGradleWrapper(Path worktree) {
        Path wrapper = worktree.resolve(isWindows() ? "gradlew.bat" : "gradlew").normalize();
        if (!wrapper.startsWith(worktree)
                || !Files.isRegularFile(wrapper, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("J2_GRADLE_WRAPPER_MISSING");
        }
        return wrapper;
    }

    private void exportExactCommitForDocker(
            Path worktree,
            String expectedCommit,
            Path destination
    ) throws Exception {
        try (Stream<Path> existing = Files.list(destination)) {
            if (existing.findAny().isPresent()) {
                throw new SecurityException("J2_CI_SOURCE_EXPORT_NOT_EMPTY");
            }
        }
        int fileCount = 0;
        long totalBytes = 0;
        try (Repository repository = new FileRepositoryBuilder()
                .setWorkTree(worktree.toFile()).findGitDir(worktree.toFile()).build();
             RevWalk revisions = new RevWalk(repository)) {
            ObjectId commitId = repository.resolve(expectedCommit + "^{commit}");
            if (commitId == null || !commitId.name().equals(expectedCommit)) {
                throw new SecurityException("J2_CI_SOURCE_EXPORT_COMMIT_MISMATCH");
            }
            RevCommit commit = revisions.parseCommit(commitId);
            try (TreeWalk tree = new TreeWalk(repository)) {
                tree.addTree(commit.getTree());
                tree.setRecursive(true);
                while (tree.next()) {
                    fileCount++;
                    if (fileCount > MAX_SOURCE_FILES) {
                        throw new SecurityException("J2_CI_SOURCE_EXPORT_FILE_LIMIT_EXCEEDED");
                    }
                    FileMode mode = tree.getFileMode(0);
                    if (!FileMode.REGULAR_FILE.equals(mode)
                            && !FileMode.EXECUTABLE_FILE.equals(mode)) {
                        throw new SecurityException("J2_CI_SOURCE_EXPORT_MODE_UNSUPPORTED");
                    }
                    String relative = tree.getPathString();
                    Path target = destination.resolve(relative).normalize();
                    if (!target.startsWith(destination) || target.equals(destination)) {
                        throw new SecurityException("J2_CI_SOURCE_EXPORT_PATH_ESCAPE");
                    }
                    var loader = repository.open(tree.getObjectId(0));
                    long size = loader.getSize();
                    if (size < 0 || size > MAX_SOURCE_FILE_BYTES) {
                        throw new SecurityException("J2_CI_SOURCE_EXPORT_FILE_SIZE_INVALID");
                    }
                    totalBytes = Math.addExact(totalBytes, size);
                    if (totalBytes > MAX_SOURCE_TOTAL_BYTES) {
                        throw new SecurityException("J2_CI_SOURCE_EXPORT_TOTAL_SIZE_EXCEEDED");
                    }
                    Files.createDirectories(target.getParent());
                    try (var output = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
                        loader.copyTo(output);
                    }
                    if (FileMode.EXECUTABLE_FILE.equals(mode) && !isWindows()
                            && !target.toFile().setExecutable(true, true)) {
                        throw new SecurityException("J2_CI_SOURCE_EXPORT_EXECUTABLE_MODE_FAILED");
                    }
                }
            }
        }
    }

    private String sourceTreeHash(Path root) throws Exception {
        List<Path> files;
        try (Stream<Path> stream = Files.walk(root)) {
            files = stream.filter(path -> !path.equals(root))
                    .sorted(Comparator.comparing(path -> normalizedRelative(root, path)))
                    .limit(MAX_SOURCE_FILES + 1L)
                    .toList();
        }
        if (files.size() > MAX_SOURCE_FILES) {
            throw new SecurityException("J2_CI_SOURCE_HASH_FILE_LIMIT_EXCEEDED");
        }
        MessageDigest digest = messageDigest();
        long totalBytes = 0;
        for (Path file : files) {
            if (Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) continue;
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new SecurityException("J2_CI_SOURCE_HASH_LINK_UNSUPPORTED");
            }
            long size = Files.size(file);
            if (size < 0 || size > MAX_SOURCE_FILE_BYTES) {
                throw new SecurityException("J2_CI_SOURCE_HASH_FILE_SIZE_INVALID");
            }
            totalBytes = Math.addExact(totalBytes, size);
            if (totalBytes > MAX_SOURCE_TOTAL_BYTES) {
                throw new SecurityException("J2_CI_SOURCE_HASH_TOTAL_SIZE_EXCEEDED");
            }
            updateDigest(digest, normalizedRelative(root, file));
            updateDigest(digest, Long.toString(size));
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[16 * 1024];
                for (int read; (read = input.read(buffer)) >= 0;) {
                    digest.update(buffer, 0, read);
                }
            }
        }
        return hex(digest);
    }

    private ConfigurationManifest readConfigurationManifest(Path worktree, String headCommit)
            throws Exception {
        List<Path> candidates;
        try (Stream<Path> stream = Files.walk(worktree)) {
            candidates = stream.filter(path -> !path.equals(worktree))
                    .filter(path -> isConfigurationInput(worktree.relativize(path)))
                    .sorted(Comparator.comparing(path -> normalizedRelative(worktree, path)))
                    .limit(MAX_CONFIGURATION_FILES + 1L)
                    .toList();
        }
        if (candidates.size() > MAX_CONFIGURATION_FILES) {
            throw new SecurityException("J2_CI_CONFIGURATION_FILE_LIMIT_EXCEEDED");
        }
        Set<String> paths = new LinkedHashSet<>();
        List<ConfigurationFileDigest> files = new ArrayList<>();
        long totalBytes = 0;
        for (Path candidate : candidates) {
            if (!Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) {
                throw new SecurityException("J2_CI_CONFIGURATION_INPUT_NOT_REGULAR");
            }
            long size = Files.size(candidate);
            if (size < 0 || size > MAX_CONFIGURATION_FILE_BYTES) {
                throw new SecurityException("J2_CI_CONFIGURATION_INPUT_SIZE_INVALID");
            }
            totalBytes = Math.addExact(totalBytes, size);
            if (totalBytes > MAX_CONFIGURATION_TOTAL_BYTES) {
                throw new SecurityException("J2_CI_CONFIGURATION_TOTAL_SIZE_EXCEEDED");
            }
            String relative = normalizedRelative(worktree, candidate);
            paths.add(relative);
            files.add(new ConfigurationFileDigest(relative, size, sha256File(candidate)));
        }
        requireManifestInputs(paths);
        ConfigurationFileDigest wrapperJar = files.stream()
                .filter(file -> file.path().equals("gradle/wrapper/gradle-wrapper.jar"))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "J2_CI_GRADLE_WRAPPER_MISSING"));
        if (!GRADLE_8_14_5_WRAPPER_JAR_SHA256.equals(wrapperJar.sha256())) {
            throw new SecurityException("J2_CI_GRADLE_WRAPPER_CHECKSUM_MISMATCH");
        }
        validateWrapperPolicy(worktree.resolve("gradle/wrapper/gradle-wrapper.properties"));
        validateDependencyPolicy(worktree, files);
        String manifestHash = sha256(canonical(
                MANIFEST_POLICY_VERSION, headCommit, canonicalManifest(files)));
        return new ConfigurationManifest(manifestHash, List.copyOf(files));
    }

    private boolean isConfigurationInput(Path relativePath) {
        String relative = relativePath.toString().replace('\\', '/');
        String fileName = relativePath.getFileName().toString();
        return relative.equals("gradlew") || relative.equals("gradlew.bat")
                || relative.equals("gradle/wrapper/gradle-wrapper.jar")
                || relative.equals("gradle/wrapper/gradle-wrapper.properties")
                || relative.endsWith(".gradle") || relative.endsWith(".gradle.kts")
                || fileName.equals("gradle.properties") || fileName.equals("gradle.lockfile")
                || relative.startsWith("gradle/dependency-locks/")
                || relative.equals("gradle/verification-metadata.xml")
                || (relative.startsWith("gradle/") && relative.endsWith(".versions.toml"))
                || relative.equals(".gitmodules");
    }

    private void requireManifestInputs(Set<String> paths) {
        String activeWrapper = isWindows() ? "gradlew.bat" : "gradlew";
        if (!paths.contains(activeWrapper)
                || !paths.contains("gradle/wrapper/gradle-wrapper.jar")
                || !paths.contains("gradle/wrapper/gradle-wrapper.properties")
                || !(paths.contains("settings.gradle") || paths.contains("settings.gradle.kts"))
                || !(paths.contains("build.gradle") || paths.contains("build.gradle.kts"))) {
            throw new IllegalStateException("J2_CI_CONFIGURATION_MANIFEST_INCOMPLETE");
        }
        if (paths.contains(".gitmodules")) {
            throw new SecurityException("J2_CI_SUBMODULES_UNSUPPORTED");
        }
        boolean dependencyLocksPresent = paths.stream().anyMatch(path ->
                path.endsWith("/gradle.lockfile") || path.equals("gradle.lockfile")
                        || path.startsWith("gradle/dependency-locks/"));
        if (!dependencyLocksPresent) {
            throw new IllegalStateException("J2_CI_DEPENDENCY_LOCKS_MISSING");
        }
        boolean projectLockMissing = paths.stream()
                .filter(path -> path.equals("build.gradle") || path.equals("build.gradle.kts")
                        || path.endsWith("/build.gradle") || path.endsWith("/build.gradle.kts"))
                .map(path -> path.substring(0, Math.max(0, path.lastIndexOf('/') + 1))
                        + "gradle.lockfile")
                .anyMatch(lock -> !paths.contains(lock));
        if (projectLockMissing) {
            throw new IllegalStateException("J2_CI_PROJECT_DEPENDENCY_LOCK_MISSING");
        }
        if (!paths.contains("gradle/verification-metadata.xml")) {
            throw new IllegalStateException("J2_CI_DEPENDENCY_VERIFICATION_MISSING");
        }
    }

    private void validateWrapperPolicy(Path wrapperProperties) throws Exception {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(wrapperProperties)) {
            properties.load(new InputStreamReader(input, StandardCharsets.ISO_8859_1));
        }
        String distributionUrl = properties.getProperty("distributionUrl", "").trim();
        if (!PINNED_GRADLE_DISTRIBUTION.matcher(distributionUrl).matches()
                || !"true".equalsIgnoreCase(
                        properties.getProperty("validateDistributionUrl", "").trim())) {
            throw new SecurityException("J2_CI_GRADLE_DISTRIBUTION_NOT_PINNED");
        }
        String expectedChecksum = SUPPORTED_GRADLE_DISTRIBUTIONS.get(distributionUrl);
        if (expectedChecksum == null) {
            throw new SecurityException("J2_CI_GRADLE_DISTRIBUTION_UNSUPPORTED");
        }
        String distributionChecksum = properties.getProperty("distributionSha256Sum", "")
                .trim().toLowerCase(Locale.ROOT);
        if (distributionChecksum.isEmpty()) {
            throw new SecurityException("J2_CI_GRADLE_DISTRIBUTION_CHECKSUM_MISSING");
        }
        if (!isHash(distributionChecksum) || !expectedChecksum.equals(distributionChecksum)) {
            throw new SecurityException("J2_CI_GRADLE_DISTRIBUTION_CHECKSUM_MISMATCH");
        }
    }

    private void validateDependencyPolicy(
            Path worktree,
            List<ConfigurationFileDigest> manifest
    ) throws Exception {
        boolean lockedDependencyFound = false;
        for (ConfigurationFileDigest file : manifest) {
            if (!(file.path().equals("gradle.lockfile")
                    || file.path().endsWith("/gradle.lockfile")
                    || file.path().startsWith("gradle/dependency-locks/"))) {
                continue;
            }
            for (String line : Files.readAllLines(
                    worktree.resolve(file.path()), StandardCharsets.UTF_8)) {
                String value = line.trim();
                if (!value.isEmpty() && !value.startsWith("#") && value.contains("=")
                        && !value.equals("empty=")) {
                    lockedDependencyFound = true;
                    break;
                }
            }
        }
        if (!lockedDependencyFound) {
            throw new SecurityException("J2_CI_DEPENDENCY_LOCKS_EMPTY");
        }
        requireDependencyVerificationChecksums(
                worktree.resolve("gradle/verification-metadata.xml"));

        boolean dependencyLockingBlockFound = false;
        boolean lockAllConfigurationsFound = false;
        for (ConfigurationFileDigest file : manifest) {
            if (!(file.path().endsWith(".gradle") || file.path().endsWith(".gradle.kts")
                    || file.path().endsWith(".versions.toml"))) {
                continue;
            }
            String content = Files.readString(worktree.resolve(file.path()), StandardCharsets.UTF_8);
            if (file.path().endsWith(".gradle") || file.path().endsWith(".gradle.kts")) {
                dependencyLockingBlockFound = dependencyLockingBlockFound
                        || content.contains("dependencyLocking");
                lockAllConfigurationsFound = lockAllConfigurationsFound
                        || content.contains("lockAllConfigurations");
            }
            if (CHANGING_DEPENDENCY_POLICY.matcher(content).find()) {
                throw new SecurityException("J2_CI_CHANGING_DEPENDENCY_REJECTED");
            }
            boolean versionCatalog = file.path().endsWith(".versions.toml");
            for (String line : content.split("\\R", -1)) {
                boolean dependencyContext = versionCatalog
                        || DEPENDENCY_DECLARATION.matcher(line).find()
                        || PLUGIN_VERSION_DECLARATION.matcher(line).find();
                if (dependencyContext && DYNAMIC_VERSION_TOKEN.matcher(line).find()) {
                    throw new SecurityException("J2_CI_DYNAMIC_DEPENDENCY_REJECTED");
                }
            }
        }
        if (!dependencyLockingBlockFound || !lockAllConfigurationsFound) {
            throw new IllegalStateException("J2_CI_DEPENDENCY_LOCKING_NOT_ENABLED");
        }
    }

    private void requireDependencyVerificationChecksums(Path metadata) throws Exception {
        var document = secureDocumentBuilderFactory().newDocumentBuilder().parse(metadata.toFile());
        var checksums = document.getElementsByTagName("sha256");
        boolean verifiedChecksumFound = false;
        for (int index = 0; index < checksums.getLength(); index++) {
            if (!(checksums.item(index) instanceof org.w3c.dom.Element checksum)) continue;
            String value = checksum.getAttribute("value").trim().toLowerCase(Locale.ROOT);
            if (isHash(value)) {
                verifiedChecksumFound = true;
                break;
            }
        }
        if (!verifiedChecksumFound) {
            throw new SecurityException("J2_CI_DEPENDENCY_VERIFICATION_EMPTY");
        }
    }

    private CompletedExecution completeExecution(
            ProcessExecution process,
            ReportEvidence reports,
            String sandboxValidation
    ) {
        CiOutcome outcome = process.outcome();
        int exitCode = process.exitCode();
        String validation = Objects.requireNonNull(sandboxValidation, "sandboxValidation")
                + ";" + reports.validation();
        if (!process.output().complete()) {
            validation = sandboxValidation + ";OUTPUT_CAPTURE_INCOMPLETE";
            if (outcome == CiOutcome.SUCCEEDED) {
                outcome = CiOutcome.FAILED;
                exitCode = -3;
            }
        } else if (outcome == CiOutcome.SUCCEEDED && !reports.verified()) {
            outcome = CiOutcome.FAILED;
            exitCode = -2;
        }
        return new CompletedExecution(outcome, exitCode, reports.executedTestIds(),
                process.output(), reports.reportHash(), validation);
    }

    private ReportEvidence readReports(Path reportsRoot, List<String> requestedTestIds) {
        List<Path> reportFiles;
        try {
            requireNoReparseDirectories(reportsRoot, reportsRoot);
            try (Stream<Path> all = Files.walk(reportsRoot)) {
                List<Path> items = all.filter(path -> !path.equals(reportsRoot))
                        .limit(MAX_REPORT_FILES + 1L).toList();
                if (items.size() > MAX_REPORT_FILES
                        || items.stream().anyMatch(path ->
                        !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                                && !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))) {
                    return ReportEvidence.invalid(
                            List.of(), sha256(new byte[0]), "REPORT_PATH_POLICY_VIOLATION");
                }
            }
            try (Stream<Path> paths = Files.walk(reportsRoot)) {
                reportFiles = paths.filter(path ->
                                Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> path.getFileName().toString().startsWith("TEST-")
                            && path.getFileName().toString().endsWith(".xml"))
                    .sorted(Comparator.comparing(path -> reportsRoot.relativize(path).toString()))
                    .limit(MAX_REPORT_FILES + 1L)
                    .toList();
            }
        } catch (Exception error) {
            return ReportEvidence.invalid(List.of(), sha256(new byte[0]), "REPORT_READ_FAILED");
        }
        if (reportFiles.isEmpty()) {
            return ReportEvidence.invalid(List.of(), sha256(new byte[0]), "REPORTS_MISSING");
        }
        if (reportFiles.size() > MAX_REPORT_FILES) {
            return ReportEvidence.invalid(List.of(), sha256(new byte[0]), "REPORT_FILE_LIMIT_EXCEEDED");
        }

        MessageDigest digest = messageDigest();
        Set<String> reportedClasses = new LinkedHashSet<>();
        Set<String> executedClasses = new LinkedHashSet<>();
        boolean failures = false;
        long totalReportBytes = 0;
        try {
            DocumentBuilderFactory factory = secureDocumentBuilderFactory();
            for (Path report : reportFiles) {
                long size = Files.size(report);
                if (size <= 0 || size > MAX_REPORT_FILE_BYTES) {
                    return ReportEvidence.invalid(sorted(executedClasses), hex(digest),
                            "REPORT_SIZE_INVALID");
                }
                totalReportBytes = Math.addExact(totalReportBytes, size);
                if (totalReportBytes > MAX_REPORT_TOTAL_BYTES) {
                    return ReportEvidence.invalid(sorted(executedClasses), hex(digest),
                            "REPORT_TOTAL_SIZE_EXCEEDED");
                }
                byte[] bytes = Files.readAllBytes(report);
                updateDigest(digest, reportsRoot.relativize(report).toString().replace('\\', '/'));
                updateDigest(digest, bytes);
                var document = factory.newDocumentBuilder()
                        .parse(new java.io.ByteArrayInputStream(bytes));
                var cases = document.getElementsByTagName("testcase");
                for (int index = 0; index < cases.getLength(); index++) {
                    if (!(cases.item(index) instanceof org.w3c.dom.Element testCase)) continue;
                    String className = testCase.getAttribute("classname").trim();
                    if (!JVM_TEST_ID.matcher(className).matches()) {
                        return ReportEvidence.invalid(sorted(executedClasses), hex(digest),
                                "REPORT_TEST_ID_INVALID");
                    }
                    reportedClasses.add(className);
                    boolean skipped = testCase.getElementsByTagName("skipped").getLength() > 0;
                    if (!skipped) executedClasses.add(className);
                    failures = failures
                            || testCase.getElementsByTagName("failure").getLength() > 0
                            || testCase.getElementsByTagName("error").getLength() > 0;
                }
            }
        } catch (Exception error) {
            return ReportEvidence.invalid(sorted(executedClasses), hex(digest),
                    "REPORT_XML_INVALID_" + error.getClass().getSimpleName());
        }

        Set<String> requested = new LinkedHashSet<>(requestedTestIds);
        String reportHash = hex(digest);
        if (!reportedClasses.equals(requested)) {
            return ReportEvidence.invalid(sorted(executedClasses), reportHash, "REPORT_TEST_SET_MISMATCH");
        }
        if (!executedClasses.equals(requested)) {
            return ReportEvidence.invalid(sorted(executedClasses), reportHash, "REPORT_TESTS_NOT_EXECUTED");
        }
        if (failures) {
            return ReportEvidence.invalid(sorted(executedClasses), reportHash, "REPORT_FAILURES_PRESENT");
        }
        return new ReportEvidence(sorted(executedClasses), reportHash, "VERIFIED", true);
    }

    private DocumentBuilderFactory secureDocumentBuilderFactory() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        setExternalAccessRestriction(factory, XMLConstants.ACCESS_EXTERNAL_DTD);
        setExternalAccessRestriction(factory, XMLConstants.ACCESS_EXTERNAL_SCHEMA);
        return factory;
    }

    private void setExternalAccessRestriction(DocumentBuilderFactory factory, String attribute) {
        try {
            factory.setAttribute(attribute, "");
        } catch (IllegalArgumentException ignored) {
            // The mandatory parser features above already reject DTDs and external entities.
        }
    }

    private void requireExactCleanHead(Path worktree, String expectedHead) throws Exception {
        try (Repository repository = new FileRepositoryBuilder()
                .setWorkTree(worktree.toFile()).findGitDir(worktree.toFile()).build();
             Git git = new Git(repository)) {
            ObjectId head = repository.resolve("HEAD^{commit}");
            if (head == null || !head.name().equals(expectedHead)) {
                throw new SecurityException("J2_CI_HEAD_COMMIT_MISMATCH");
            }
            if (!git.status().call().isClean()) {
                throw new SecurityException("J2_CI_WORKTREE_NOT_CLEAN");
            }
        }
    }

    private void requireCommitExists(Path sourceWorktree, String expectedCommit) throws Exception {
        try (Repository repository = new FileRepositoryBuilder()
                .setWorkTree(sourceWorktree.toFile()).findGitDir(sourceWorktree.toFile()).build()) {
            ObjectId commit = repository.resolve(expectedCommit + "^{commit}");
            if (commit == null || !commit.name().equals(expectedCommit)) {
                throw new SecurityException("J2_CI_HEAD_COMMIT_NOT_FOUND");
            }
        }
    }

    private void validateTestIds(List<String> testIds) {
        if (testIds.isEmpty() || testIds.stream().anyMatch(id -> !JVM_TEST_ID.matcher(id).matches())) {
            throw new IllegalArgumentException("J2_LOCAL_CI_UNSUPPORTED_TEST_ID");
        }
    }

    private String digestResult(CiRunRequest request, CompletedRun completed) {
        CompletedExecution execution = completed.execution();
        return sha256(canonical(
                IMPLEMENTATION_VERSION,
                request.binding().bindingHash(),
                String.join("\n", request.orderedTestIds()),
                String.join("\n", execution.executedTestIds()),
                execution.outcome(), execution.exitCode(),
                execution.output().fullHash(), execution.output().totalBytes(),
                execution.output().truncated(), execution.output().complete(),
                execution.reportHash(), execution.reportValidation(),
                completed.configurationManifest().manifestHash(),
                canonicalManifest(completed.configurationManifest().files()),
                canonicalSandboxReceipt(completed.sandboxReceipt())
        ));
    }

    private void writeStored(Path path, StoredRun stored) throws Exception {
        byte[] bytes = mapper.writeValueAsBytes(stored);
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp-" + UUID.randomUUID());
        try {
            Files.write(temporary, bytes);
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private StoredRun readStored(Path path) throws Exception {
        if (!Files.isRegularFile(path)) {
            throw new IllegalStateException("J2_CI_AUTHORITATIVE_RECORD_MISSING");
        }
        byte[] bytes = Files.readAllBytes(path);
        StoredRun stored = mapper.readValue(bytes, StoredRun.class);
        if (!recordHash(stored).equals(stored.recordHash())) {
            throw new SecurityException("J2_CI_AUTHORITATIVE_RECORD_CORRUPT");
        }
        requireStoredShape(stored);
        return stored;
    }

    private void requireReplayMatch(StoredRun stored, CiRunRequest request) {
        if (!stored.idempotencyKey().equals(request.idempotencyKey())
                || !stored.binding().equals(request.binding())
                || !stored.requestedTestIds().equals(request.orderedTestIds())) {
            throw new SecurityException("J2_CI_IDEMPOTENCY_MISMATCH");
        }
    }

    private void requireStoredShape(StoredRun stored) {
        if (stored.state() == null || stored.handle() == null || stored.binding() == null
                || stored.requestedTestIds() == null || stored.executedTestIds() == null
                || stored.configurationManifest() == null) {
            throw new SecurityException("J2_CI_AUTHORITATIVE_RECORD_SHAPE_INVALID");
        }
        if (stored.state() == RunState.RESERVED) {
            if (!stored.executedTestIds().isEmpty() || stored.outcome() != null
                    || stored.exitCode() != null || stored.startedAt() != null
                    || stored.finishedAt() != null || stored.resultDigest() != null
                    || stored.outputHash() != null || stored.reportHash() != null
                    || stored.reportValidation() != null
                    || stored.configurationManifestHash() != null
                    || !stored.configurationManifest().isEmpty()
                    || stored.sandboxReceipt() != null) {
                throw new SecurityException("J2_CI_RESERVATION_SHAPE_INVALID");
            }
            return;
        }
        if (stored.outcome() == null || stored.exitCode() == null || stored.startedAt() == null
                || stored.finishedAt() == null || !isHash(stored.resultDigest())
                || !isHash(stored.outputHash()) || !isHash(stored.reportHash())
                || stored.reportValidation() == null || stored.reportValidation().isBlank()
                || stored.outputBytes() < 0
                || stored.outputTruncated() != (stored.outputBytes() > MAX_OUTPUT_BYTES)
                || !isHash(stored.configurationManifestHash())
                || stored.configurationManifest().isEmpty()
                || !validSandboxReceipt(stored.sandboxReceipt())
                || !stored.configurationManifestHash().equals(sha256(canonical(
                        MANIFEST_POLICY_VERSION, stored.binding().headCommit(),
                        canonicalManifest(stored.configurationManifest()))))) {
            throw new SecurityException("J2_CI_COMPLETED_RECORD_SHAPE_INVALID");
        }
    }

    private Path recordPath(String externalRunId) {
        UUID parsed;
        try {
            parsed = UUID.fromString(externalRunId);
        } catch (RuntimeException error) {
            throw new SecurityException("J2_CI_EXTERNAL_RUN_ID_INVALID");
        }
        Path path = recordsRoot.resolve(parsed + ".json").normalize();
        if (!path.startsWith(recordsRoot)) throw new SecurityException("J2_CI_RECORD_PATH_ESCAPE");
        return path;
    }

    private Path lockPath(String externalRunId) {
        return recordPath(externalRunId).resolveSibling(externalRunId + ".lock");
    }

    private Path workspaceLockPath(UUID workspaceId) {
        UUID safe = Objects.requireNonNull(workspaceId, "workspaceId");
        Path path = recordsRoot.resolve("workspace-" + safe + ".lock").normalize();
        if (!path.startsWith(recordsRoot)) throw new SecurityException("J2_CI_WORKSPACE_LOCK_PATH_ESCAPE");
        return path;
    }

    private String recordHash(StoredRun stored) {
        return sha256(canonical(
                RECORD_FORMAT_VERSION, stored.idempotencyKey(), stored.state(),
                stored.handle() == null ? null : stored.handle().provider(),
                stored.handle() == null ? null : stored.handle().project(),
                stored.handle() == null ? null : stored.handle().pipeline(),
                stored.handle() == null ? null : stored.handle().externalRunId(),
                stored.handle() == null ? null : stored.handle().attempt(),
                stored.handle() == null ? null : stored.handle().requestBindingHash(),
                stored.handle() == null ? null : stored.handle().acceptedAt(),
                stored.binding() == null ? null : stored.binding().bindingHash(),
                stored.requestedTestIds() == null ? null : String.join("\n", stored.requestedTestIds()),
                stored.executedTestIds() == null ? null : String.join("\n", stored.executedTestIds()),
                stored.outcome(), stored.exitCode(), stored.startedAt(), stored.finishedAt(),
                stored.resultDigest(), stored.outputHash(), stored.outputTruncated(), stored.outputBytes(),
                stored.reportHash(), stored.reportValidation(), stored.configurationManifestHash(),
                stored.configurationManifest() == null
                        ? null : canonicalManifest(stored.configurationManifest()),
                canonicalSandboxReceipt(stored.sandboxReceipt())
        ));
    }

    private String safeProject(AgentTaskWorkspace workspace) {
        String value = workspace.getTaskTitle() == null ? "workspace" : workspace.getTaskTitle();
        value = value.replaceAll("[^A-Za-z0-9._-]", "-").replaceAll("-+", "-");
        return value.isBlank() ? "workspace" : value.substring(0, Math.min(value.length(), 256));
    }

    private Instant notBefore(Instant value, Instant floor) {
        return value.isBefore(floor) ? floor : value;
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private static ReentrantLock[] createJvmLocks(int count) {
        ReentrantLock[] locks = new ReentrantLock[count];
        java.util.Arrays.setAll(locks, ignored -> new ReentrantLock());
        return locks;
    }

    private String sha256(byte[] bytes) {
        return HexFormat.of().formatHex(messageDigest().digest(bytes));
    }

    private MessageDigest messageDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private String hex(MessageDigest digest) {
        return HexFormat.of().formatHex(digest.digest());
    }

    private byte[] canonical(Object... values) {
        StringBuilder canonical = new StringBuilder();
        for (Object value : values) {
            String text = value == null ? "<null>" : value.toString();
            canonical.append(text.length()).append(':').append(text).append(';');
        }
        return canonical.toString().getBytes(StandardCharsets.UTF_8);
    }

    private HostGitToolchain resolveHostGitToolchain() {
        try {
            Path gitExecutable = resolveGitExecutable();
            Map<String, String> fixedEnvironment = new LinkedHashMap<>();
            fixedEnvironment.put("GIT_CONFIG_NOSYSTEM", "1");
            fixedEnvironment.put("GIT_CONFIG_GLOBAL", isWindows() ? "NUL" : "/dev/null");
            fixedEnvironment.put("GIT_TERMINAL_PROMPT", "0");
            fixedEnvironment.put("GIT_LFS_SKIP_SMUDGE", "1");
            fixedEnvironment.put("LANG", "C.UTF-8");
            fixedEnvironment.put("LC_ALL", "C.UTF-8");
            fixedEnvironment.putAll(platformEnvironment(gitExecutable));
            return new HostGitToolchain(
                    gitExecutable, sha256File(gitExecutable),
                    Collections.unmodifiableMap(new LinkedHashMap<>(fixedEnvironment)));
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("J2_CI_TOOLCHAIN_NOT_VERIFIABLE", error);
        }
    }

    private Path resolveGitExecutable() throws Exception {
        List<Path> candidates = new ArrayList<>();
        String configuredPath = System.getenv("PATH");
        if (configuredPath != null) {
            for (String item : configuredPath.split(Pattern.quote(File.pathSeparator))) {
                String value = item.trim();
                if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                    value = value.substring(1, value.length() - 1);
                }
                if (value.isBlank()) continue;
                Path directory;
                try {
                    directory = Path.of(value);
                } catch (RuntimeException ignored) {
                    continue;
                }
                candidates.add(directory.resolve(isWindows() ? "git.exe" : "git"));
            }
        }
        if (isWindows()) {
            addWindowsGitCandidate(candidates, System.getenv("ProgramFiles"));
            addWindowsGitCandidate(candidates, System.getenv("ProgramFiles(x86)"));
        } else {
            candidates.add(Path.of("/usr/bin/git"));
            candidates.add(Path.of("/usr/local/bin/git"));
            candidates.add(Path.of("/bin/git"));
        }
        for (Path candidate : candidates) {
            try {
                Path resolved = candidate.toAbsolutePath().normalize().toRealPath();
                if (Files.isRegularFile(resolved, LinkOption.NOFOLLOW_LINKS)) return resolved;
            } catch (Exception ignored) {
                // Try the next deterministic candidate.
            }
        }
        throw new IllegalStateException("J2_CI_GIT_EXECUTABLE_MISSING");
    }

    private void addWindowsGitCandidate(List<Path> candidates, String programFiles) {
        if (programFiles == null || programFiles.isBlank()) return;
        Path root = Path.of(programFiles);
        candidates.add(root.resolve("Git/cmd/git.exe"));
        candidates.add(root.resolve("Git/bin/git.exe"));
    }

    private Map<String, String> platformEnvironment(Path gitExecutable) throws Exception {
        Map<String, String> values = new LinkedHashMap<>();
        LinkedHashSet<String> pathEntries = new LinkedHashSet<>();
        pathEntries.add(gitExecutable.getParent().toString());
        if (isWindows()) {
            String configuredSystemRoot = System.getenv("SystemRoot");
            if (configuredSystemRoot == null || configuredSystemRoot.isBlank()) {
                throw new IllegalStateException("J2_CI_SYSTEM_ROOT_MISSING");
            }
            Path systemRoot = Path.of(configuredSystemRoot).toAbsolutePath().normalize().toRealPath();
            Path commandProcessor = systemRoot.resolve("System32/cmd.exe").toRealPath();
            if (!Files.isRegularFile(commandProcessor, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalStateException("J2_CI_COMMAND_PROCESSOR_MISSING");
            }
            values.put("SystemRoot", systemRoot.toString());
            values.put("ComSpec", commandProcessor.toString());
            values.put("PATHEXT", ".COM;.EXE;.BAT;.CMD");
            pathEntries.add(systemRoot.resolve("System32").toString());
            pathEntries.add(systemRoot.toString());
            pathEntries.add(systemRoot.resolve("System32/Wbem").toString());
            Path powerShell = systemRoot.resolve("System32/WindowsPowerShell/v1.0");
            if (Files.isDirectory(powerShell, LinkOption.NOFOLLOW_LINKS)) {
                pathEntries.add(powerShell.toString());
            }
        } else {
            pathEntries.add("/usr/bin");
            pathEntries.add("/bin");
        }
        values.put("PATH", String.join(File.pathSeparator, pathEntries));
        return values;
    }

    private String normalizedRelative(Path root, Path path) {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path normalizedPath = path.toAbsolutePath().normalize();
        if (!normalizedPath.startsWith(normalizedRoot)) {
            throw new SecurityException("J2_CI_CONFIGURATION_PATH_ESCAPE");
        }
        return normalizedRoot.relativize(normalizedPath).toString().replace('\\', '/');
    }

    private String canonicalManifest(List<ConfigurationFileDigest> files) {
        return files.stream()
                .sorted(Comparator.comparing(ConfigurationFileDigest::path))
                .map(file -> canonicalText(file.path(), file.size(), file.sha256()))
                .reduce("", String::concat);
    }

    private String canonicalSandboxReceipt(DockerSandboxReceipt receipt) {
        if (receipt == null) return "<null>";
        return canonicalText(
                receipt.imageReference(), receipt.imageId(), receipt.imageInspectionHash(),
                receipt.securityPolicyHash(), receipt.cacheManifestHash(),
                receipt.cacheVerificationHash(), receipt.preflightOutputHash(),
                receipt.sourceTransferHash(), receipt.ownershipHelperContainerId(),
                receipt.ownershipHelperContainerName(), receipt.ownershipInspectionHash(),
                receipt.containerId(), receipt.containerName(), receipt.sourceVolumeName(),
                receipt.volumeInspectionHash(), receipt.ownerMarkerHash(),
                receipt.ownershipLabelsHash(), receipt.securityInspectionHash(),
                receipt.securityPolicy() == null ? null : String.join("\n", receipt.securityPolicy()));
    }

    private boolean validSandboxReceipt(DockerSandboxReceipt receipt) {
        if (receipt == null || receipt.securityPolicy() == null
                || receipt.securityPolicy().isEmpty()) {
            return false;
        }
        return receipt.imageReference() != null
                && receipt.imageReference().matches("[a-z0-9][a-z0-9._/:\\-]*@sha256:[0-9a-f]{64}")
                && receipt.imageId() != null
                && receipt.imageId().matches("sha256:[0-9a-f]{64}")
                && isHash(receipt.imageInspectionHash())
                && isHash(receipt.securityPolicyHash())
                && isHash(receipt.cacheManifestHash())
                && isHash(receipt.cacheVerificationHash())
                && isHash(receipt.preflightOutputHash())
                && isHash(receipt.sourceTransferHash())
                && isHash(receipt.ownershipHelperContainerId())
                && receipt.ownershipHelperContainerName() != null
                && !receipt.ownershipHelperContainerName().isBlank()
                && isHash(receipt.ownershipInspectionHash())
                && isHash(receipt.containerId())
                && receipt.containerName() != null && !receipt.containerName().isBlank()
                && receipt.sourceVolumeName() != null && !receipt.sourceVolumeName().isBlank()
                && isHash(receipt.volumeInspectionHash())
                && isHash(receipt.ownerMarkerHash())
                && isHash(receipt.ownershipLabelsHash())
                && isHash(receipt.securityInspectionHash())
                && receipt.securityPolicy().stream().allMatch(value ->
                        value != null && !value.isBlank());
    }

    private String canonicalText(Object... values) {
        return new String(canonical(values), StandardCharsets.UTF_8);
    }

    private String sha256File(Path path) throws Exception {
        MessageDigest digest = messageDigest();
        try (InputStream input = Files.newInputStream(path)) {
            byte[] buffer = new byte[16 * 1024];
            for (int read; (read = input.read(buffer)) >= 0;) {
                digest.update(buffer, 0, read);
            }
        }
        return hex(digest);
    }

    private void updateDigest(MessageDigest digest, String value) {
        updateDigest(digest, value.getBytes(StandardCharsets.UTF_8));
    }

    private void updateDigest(MessageDigest digest, byte[] value) {
        digest.update(java.nio.ByteBuffer.allocate(Integer.BYTES).putInt(value.length).array());
        digest.update(value);
    }

    private boolean isHash(String value) {
        return value != null && SHA_256.matcher(value).matches();
    }

    private List<String> sorted(Set<String> values) {
        return values.stream().sorted().toList();
    }

    private enum RunState { RESERVED, COMPLETED }

    private record ProcessExecution(CiOutcome outcome, int exitCode, OutputEvidence output) { }

    private record CompletedExecution(
            CiOutcome outcome,
            int exitCode,
            List<String> executedTestIds,
            OutputEvidence output,
            String reportHash,
            String reportValidation
    ) { }

    private record CompletedRun(
            Instant startedAt,
            Instant finishedAt,
            CompletedExecution execution,
            ConfigurationManifest configurationManifest,
            DockerSandboxReceipt sandboxReceipt
    ) { }

    private record RunLayout(
            Path runsRoot,
            Path runRoot,
            Path worktree,
            Path marker,
            String markerValue,
            Path emptyHooks,
            Path sourceExport,
            Path transferValidationRoot,
            Path reportsRoot
    ) { }

    private record HostGitToolchain(
            Path gitExecutable,
            String gitExecutableHash,
            Map<String, String> fixedEnvironment
    ) { }

    private record ConfigurationManifest(
            String manifestHash,
            List<ConfigurationFileDigest> files
    ) { }

    private record ConfigurationFileDigest(String path, long size, String sha256) { }

    private record OutputEvidence(
            String fullHash,
            long totalBytes,
            boolean truncated,
            boolean complete
    ) { }

    private record ReportEvidence(
            List<String> executedTestIds,
            String reportHash,
            String validation,
            boolean verified
    ) {
        static ReportEvidence invalid(List<String> ids, String hash, String reason) {
            return new ReportEvidence(List.copyOf(ids), hash, reason, false);
        }
    }

    private final class OutputCapture {
        private final int retainedLimit;
        private final ByteArrayOutputStream retained = new ByteArrayOutputStream();
        private final MessageDigest digest = messageDigest();
        private long totalBytes;
        private boolean truncated;
        private boolean complete = true;

        OutputCapture() {
            this(MAX_OUTPUT_BYTES);
        }

        OutputCapture(int retainedLimit) {
            this.retainedLimit = retainedLimit;
        }

        void read(InputStream source) {
            try (InputStream input = source) {
                byte[] buffer = new byte[8_192];
                for (int read; (read = input.read(buffer)) >= 0;) {
                    accept(buffer, read);
                }
            } catch (Exception error) {
                markIncomplete();
            }
        }

        private synchronized void accept(byte[] buffer, int length) {
            digest.update(buffer, 0, length);
            totalBytes += length;
            int accepted = Math.min(length, Math.max(0, retainedLimit - retained.size()));
            if (accepted > 0) retained.write(buffer, 0, accepted);
            if (accepted < length) truncated = true;
        }

        synchronized void markIncomplete() {
            complete = false;
        }

        synchronized OutputEvidence finish() {
            return new OutputEvidence(hex(digest), totalBytes, truncated, complete);
        }
    }

    private record StoredRun(
            String idempotencyKey,
            RunState state,
            CiRunHandle handle,
            CiRunBinding binding,
            List<String> requestedTestIds,
            List<String> executedTestIds,
            CiOutcome outcome,
            Integer exitCode,
            Instant startedAt,
            Instant finishedAt,
            String resultDigest,
            String outputHash,
            boolean outputTruncated,
            long outputBytes,
            String reportHash,
            String reportValidation,
            String configurationManifestHash,
            List<ConfigurationFileDigest> configurationManifest,
            DockerSandboxReceipt sandboxReceipt,
            String recordHash
    ) {
        static StoredRun reserved(
                String idempotencyKey,
                CiRunHandle handle,
                CiRunBinding binding,
                List<String> requestedTestIds
        ) {
            return new StoredRun(idempotencyKey, RunState.RESERVED, handle, binding,
                    List.copyOf(requestedTestIds), List.of(), null, null, null, null,
                    null, null, false, 0, null, null,
                    null, List.of(), null, "0".repeat(64));
        }

        static StoredRun completed(
                String idempotencyKey,
                CiRunHandle handle,
                CiRunBinding binding,
                List<String> requestedTestIds,
                List<String> executedTestIds,
                CiOutcome outcome,
                int exitCode,
                Instant startedAt,
                Instant finishedAt,
                String resultDigest,
                String outputHash,
                boolean outputTruncated,
                long outputBytes,
                String reportHash,
                String reportValidation,
                String configurationManifestHash,
                List<ConfigurationFileDigest> configurationManifest,
                DockerSandboxReceipt sandboxReceipt
        ) {
            return new StoredRun(idempotencyKey, RunState.COMPLETED, handle, binding,
                    List.copyOf(requestedTestIds), List.copyOf(executedTestIds), outcome, exitCode,
                    startedAt, finishedAt, resultDigest, outputHash, outputTruncated, outputBytes,
                    reportHash, reportValidation, configurationManifestHash,
                    List.copyOf(configurationManifest), sandboxReceipt, "0".repeat(64));
        }

        StoredRun withRecordHash(String value) {
            return new StoredRun(idempotencyKey, state, handle, binding, requestedTestIds,
                    executedTestIds, outcome, exitCode, startedAt, finishedAt, resultDigest,
                    outputHash, outputTruncated, outputBytes, reportHash, reportValidation,
                    configurationManifestHash, configurationManifest, sandboxReceipt, value);
        }
    }
}
