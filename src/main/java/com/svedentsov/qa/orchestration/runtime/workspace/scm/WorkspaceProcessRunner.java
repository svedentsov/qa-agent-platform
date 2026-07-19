package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Запускает процесс с очищенной средой, ограниченным выводом и гарантированным завершением дерева.
 */
@Component
public class WorkspaceProcessRunner {

    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(20);
    private static final Duration DEFAULT_GRACE = Duration.ofSeconds(2);
    private static final Duration MIN_DURATION = Duration.ofMillis(1);
    private static final Duration MAX_TIMEOUT = Duration.ofMinutes(10);
    private static final Duration MAX_GRACE = Duration.ofSeconds(30);
    private static final int DEFAULT_STDOUT_LIMIT = 4 * 1024 * 1024;
    private static final int DEFAULT_STDERR_LIMIT = 1024 * 1024;
    private static final int MAX_STDOUT_LIMIT = 64 * 1024 * 1024;
    private static final int MAX_STDERR_LIMIT = 16 * 1024 * 1024;

    private final AgentTaskWorkspaceScmProperties properties;
    private final Map<String, String> inheritedEnvironment;

    @Autowired
    public WorkspaceProcessRunner(AgentTaskWorkspaceScmProperties properties) {
        this(properties, System.getenv());
    }

    WorkspaceProcessRunner(
        AgentTaskWorkspaceScmProperties properties,
        Map<String, String> inheritedEnvironment
    ) {
        this.properties = properties == null ? new AgentTaskWorkspaceScmProperties() : properties;
        this.inheritedEnvironment = Map.copyOf(inheritedEnvironment == null ? Map.of() : inheritedEnvironment);
    }

    public WorkspaceProcessResult execute(WorkspaceProcessRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Workspace process request is required");
        }
        Path workingDirectory = requireRealDirectory(request.workingDirectory());
        Duration configuredTimeout = bounded(properties.getCommandTimeout(), MAX_TIMEOUT, DEFAULT_TIMEOUT);
        Duration timeout = bounded(request.timeout(), MAX_TIMEOUT, configuredTimeout);
        Duration grace = bounded(properties.getTerminationGrace(), MAX_GRACE, DEFAULT_GRACE);
        Duration drainTimeout = bounded(properties.getOutputDrainTimeout(), MAX_GRACE, DEFAULT_GRACE);
        int stdoutLimit = boundedLimit(properties.getMaxStdoutBytes(), MAX_STDOUT_LIMIT, DEFAULT_STDOUT_LIMIT);
        int stderrLimit = boundedLimit(properties.getMaxStderrBytes(), MAX_STDERR_LIMIT, DEFAULT_STDERR_LIMIT);

        ProcessBuilder builder = new ProcessBuilder(request.command());
        builder.directory(workingDirectory.toFile());
        replaceEnvironment(builder.environment());
        Instant startedAt = Instant.now();

        try {
            Process process = builder.start();
            try (ExecutorService drains = Executors.newVirtualThreadPerTaskExecutor()) {
                Future<CapturedOutput> stdout = drains.submit(() -> capture(process.getInputStream(), stdoutLimit));
                Future<CapturedOutput> stderr = drains.submit(() -> capture(process.getErrorStream(), stderrLimit));
                Map<Long, ProcessHandle> tracked = new LinkedHashMap<>();
                try {
                    boolean finished = waitForProcess(process, timeout, tracked);
                    boolean treeTerminated = true;
                    if (!finished || tracked.values().stream().anyMatch(ProcessHandle::isAlive)) {
                        treeTerminated = terminateTree(process, grace, tracked);
                    }
                    CapturedOutput capturedOut = finishCapture(stdout, process.getInputStream(), drainTimeout);
                    CapturedOutput capturedErr = finishCapture(stderr, process.getErrorStream(), drainTimeout);
                    int exitCode = process.isAlive() ? -1 : process.exitValue();
                    return new WorkspaceProcessResult(
                        exitCode,
                        capturedOut.text(),
                        capturedErr.text(),
                        capturedOut.truncated(),
                        capturedErr.truncated(),
                        !finished,
                        treeTerminated,
                        Duration.between(startedAt, Instant.now())
                    );
                } catch (InterruptedException error) {
                    terminateAfterInterruption(process, stdout, stderr, grace, tracked);
                    throw error;
                }
            }
        } catch (IOException error) {
            throw new IllegalStateException("Unable to start workspace process", error);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Workspace process was interrupted", error);
        }
    }

    private void replaceEnvironment(Map<String, String> target) {
        Map<String, String> clean = new LinkedHashMap<>();
        List<String> allowList = properties.getInheritedEnvironmentAllowList() == null
            ? List.of()
            : properties.getInheritedEnvironmentAllowList();
        for (String allowed : allowList) {
            findEnvironmentValue(allowed).ifPresent(entry -> clean.put(entry.getKey(), entry.getValue()));
        }
        clean.put("GIT_TERMINAL_PROMPT", "0");
        clean.put("GCM_INTERACTIVE", "Never");
        clean.put("GIT_CONFIG_NOSYSTEM", "1");
        clean.put("GIT_CONFIG_GLOBAL", isWindows() ? "NUL" : "/dev/null");
        clean.put("GIT_LFS_SKIP_SMUDGE", "1");
        clean.put("SSH_ASKPASS_REQUIRE", "never");
        clean.put("LC_ALL", "C");
        clean.put("LANG", "C");
        target.clear();
        target.putAll(clean);
    }

    private java.util.Optional<Map.Entry<String, String>> findEnvironmentValue(String requestedName) {
        if (requestedName == null || requestedName.isBlank()) {
            return java.util.Optional.empty();
        }
        return inheritedEnvironment.entrySet().stream()
            .filter(entry -> isWindows()
                ? entry.getKey().equalsIgnoreCase(requestedName.trim())
                : entry.getKey().equals(requestedName.trim()))
            .findFirst();
    }

    private CapturedOutput capture(InputStream stream, int limit) throws IOException {
        ByteArrayOutputStream retained = new ByteArrayOutputStream(Math.min(limit, 16 * 1024));
        byte[] buffer = new byte[8 * 1024];
        long total = 0;
        int read;
        while ((read = stream.read(buffer)) >= 0) {
            if (read == 0) {
                continue;
            }
            int remaining = Math.max(0, limit - retained.size());
            if (remaining > 0) {
                retained.write(buffer, 0, Math.min(read, remaining));
            }
            total += read;
        }
        return new CapturedOutput(retained.toString(StandardCharsets.UTF_8), total > limit);
    }

    private CapturedOutput finishCapture(
        Future<CapturedOutput> capture,
        InputStream stream,
        Duration timeout
    ) throws InterruptedException {
        try {
            return capture.get(Math.max(1, timeout.toMillis()), TimeUnit.MILLISECONDS);
        } catch (ExecutionException error) {
            return new CapturedOutput("", true);
        } catch (TimeoutException error) {
            try {
                stream.close();
            } catch (IOException ignored) {
                // Closing the pipe is the final bounded-unblock mechanism.
            }
            capture.cancel(true);
            return new CapturedOutput("", true);
        }
    }

    private boolean terminateTree(
        Process process,
        Duration grace,
        Map<Long, ProcessHandle> tracked
    ) throws InterruptedException {
        remember(tracked, processHandles(process));
        destroy(ordered(tracked), false);
        waitForExit(ordered(tracked), grace);

        // Keep the original handles: once the parent exits, descendants may be
        // re-parented and disappear from a fresh descendants() query.
        remember(tracked, processHandles(process));
        destroy(ordered(tracked), true);
        waitForExit(ordered(tracked), grace);

        remember(tracked, processHandles(process));
        destroy(ordered(tracked), true);
        waitForExit(ordered(tracked), grace);
        return tracked.values().stream().noneMatch(ProcessHandle::isAlive);
    }

    private void terminateAfterInterruption(
        Process process,
        Future<CapturedOutput> stdout,
        Future<CapturedOutput> stderr,
        Duration grace,
        Map<Long, ProcessHandle> tracked
    ) {
        try {
            terminateTree(process, grace, tracked);
        } catch (InterruptedException secondInterruption) {
            remember(tracked, processHandles(process));
            destroy(ordered(tracked), true);
        } finally {
            closeQuietly(process.getInputStream());
            closeQuietly(process.getErrorStream());
            stdout.cancel(true);
            stderr.cancel(true);
        }
    }

    private boolean waitForProcess(
        Process process,
        Duration timeout,
        Map<Long, ProcessHandle> tracked
    ) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        remember(tracked, processHandles(process));
        while (process.isAlive()) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                return false;
            }
            process.waitFor(Math.max(1, Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(20))), TimeUnit.NANOSECONDS);
            remember(tracked, processHandles(process));
        }
        remember(tracked, processHandles(process));
        return true;
    }

    private List<ProcessHandle> processHandles(Process process) {
        List<ProcessHandle> handles = new ArrayList<>(process.toHandle().descendants().toList());
        handles.sort(Comparator.comparingInt(this::depth).reversed());
        handles.add(process.toHandle());
        return handles;
    }

    private int depth(ProcessHandle handle) {
        int result = 0;
        ProcessHandle current = handle;
        while (result < 128) {
            ProcessHandle parent = current.parent().orElse(null);
            if (parent == null) {
                break;
            }
            current = parent;
            result++;
        }
        return result;
    }

    private void destroy(List<ProcessHandle> handles, boolean forcibly) {
        for (ProcessHandle handle : handles) {
            if (handle.isAlive()) {
                if (forcibly) {
                    handle.destroyForcibly();
                } else {
                    handle.destroy();
                }
            }
        }
    }

    private void remember(Map<Long, ProcessHandle> tracked, List<ProcessHandle> handles) {
        for (ProcessHandle handle : handles) {
            tracked.putIfAbsent(handle.pid(), handle);
        }
    }

    private List<ProcessHandle> ordered(Map<Long, ProcessHandle> tracked) {
        List<ProcessHandle> handles = new ArrayList<>(tracked.values());
        handles.sort(Comparator.comparingInt(this::depth).reversed());
        return handles;
    }

    private void waitForExit(List<ProcessHandle> handles, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        for (ProcessHandle handle : handles) {
            if (!handle.isAlive()) {
                continue;
            }
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                return;
            }
            try {
                handle.onExit().get(remaining, TimeUnit.NANOSECONDS);
            } catch (ExecutionException | TimeoutException ignored) {
                return;
            }
        }
    }

    private Path requireRealDirectory(Path path) {
        try {
            Path requested = path.toAbsolutePath().normalize();
            BasicFileAttributes attributes = Files.readAttributes(
                requested,
                BasicFileAttributes.class,
                LinkOption.NOFOLLOW_LINKS
            );
            if (attributes.isSymbolicLink() || attributes.isOther() || Files.isSymbolicLink(requested)) {
                throw new IllegalArgumentException("Process working directory must not be a symbolic link or junction");
            }
            Path noFollow = requested.toRealPath(LinkOption.NOFOLLOW_LINKS);
            Path real = requested.toRealPath();
            if (!samePath(noFollow, real)) {
                throw new IllegalArgumentException("Process working directory resolves through a link");
            }
            if (!Files.isDirectory(real)) {
                throw new IllegalArgumentException("Process working directory does not exist");
            }
            return real;
        } catch (IOException error) {
            throw new IllegalArgumentException("Process working directory does not exist", error);
        }
    }

    private void closeQuietly(InputStream stream) {
        try {
            stream.close();
        } catch (IOException ignored) {
            // Best effort while preserving the original interruption.
        }
    }

    private Duration bounded(Duration value, Duration maximum, Duration fallback) {
        return value == null
            || value.compareTo(MIN_DURATION) < 0
            || value.compareTo(maximum) > 0
            ? fallback
            : value;
    }

    private int boundedLimit(int value, int maximum, int fallback) {
        return value <= 0 || value > maximum ? fallback : value;
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private boolean samePath(Path first, Path second) {
        String left = first.toAbsolutePath().normalize().toString();
        String right = second.toAbsolutePath().normalize().toString();
        return isWindows() ? left.equalsIgnoreCase(right) : left.equals(right);
    }

    private record CapturedOutput(String text, boolean truncated) {
    }
}
