package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Канонизирует разрешённые корни и запрещает переход через символическую ссылку или точку соединения Windows.
 */
@Component
public class WorkspaceCanonicalPathPolicy {

    private final AgentWorkflowProperties workflowProperties;

    public WorkspaceCanonicalPathPolicy(AgentWorkflowProperties workflowProperties) {
        this.workflowProperties = workflowProperties == null
            ? new AgentWorkflowProperties()
            : workflowProperties;
    }

    public Path resolveRepositoryRoot(String value) {
        Path requested = hasText(value)
            ? Path.of(value.trim()).toAbsolutePath().normalize()
            : Path.of("").toAbsolutePath().normalize();
        if (!Files.isDirectory(requested, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Repo root not found: " + requested);
        }
        for (ConfiguredRoot allowed : allowedRepositoryRoots()) {
            if (!sameOrDescendant(allowed.requested(), requested)) {
                continue;
            }
            rejectReparseSegments(allowed.requested(), requested, "Repository path");
            Path canonical = realDirectory(requested, "Repo root");
            if (sameOrDescendant(allowed.canonical(), canonical)) {
                return canonical;
            }
        }
        throw new IllegalArgumentException("Repo root is outside canonical allowed roots: " + requested);
    }

    public Path prepareWorktreeRoot(Path canonicalRepoRoot) {
        rejectReparsePoint(canonicalRepoRoot, "Repo root");
        Path repoRoot = realDirectory(canonicalRepoRoot, "Repo root");
        String configured = workflowProperties.getTaskWorkspacesRoot();
        Path requested = hasText(configured) ? Path.of(configured.trim()) : Path.of(".agent-worktrees");
        boolean relative = !requested.isAbsolute();
        if (relative) {
            requested = repoRoot.resolve(requested);
        }
        requested = requested.toAbsolutePath().normalize();
        if (relative && !sameOrDescendant(repoRoot, requested)) {
            throw new IllegalArgumentException("Relative worktree root escaped repository root");
        }
        createDirectoriesWithoutReparse(requested, "Managed worktree root");
        Path canonical = realDirectory(requested, "Managed worktree root");
        if (relative && !sameOrDescendant(repoRoot, canonical)) {
            throw new IllegalArgumentException("Relative worktree root escaped repository root");
        }
        return canonical;
    }

    public Path existingWorktreeRoot(Path canonicalRepoRoot) {
        rejectReparsePoint(canonicalRepoRoot, "Repo root");
        Path repoRoot = realDirectory(canonicalRepoRoot, "Repo root");
        String configured = workflowProperties.getTaskWorkspacesRoot();
        Path requested = hasText(configured) ? Path.of(configured.trim()) : Path.of(".agent-worktrees");
        boolean relative = !requested.isAbsolute();
        if (relative) {
            requested = repoRoot.resolve(requested);
        }
        requested = requested.toAbsolutePath().normalize();
        if (relative && !sameOrDescendant(repoRoot, requested)) {
            throw new IllegalArgumentException("Relative worktree root escaped repository root");
        }
        rejectReparseSegments(relative ? repoRoot : requested, requested, "Managed worktree root");
        Path canonical = realDirectory(requested, "Managed worktree root");
        if (relative && !sameOrDescendant(repoRoot, canonical)) {
            throw new IllegalArgumentException("Relative worktree root escaped repository root");
        }
        return canonical;
    }

    public Path worktreeCandidate(Path canonicalWorktreeRoot, String directoryName) {
        if (!hasText(directoryName) || directoryName.contains("/") || directoryName.contains("\\")) {
            throw new IllegalArgumentException("Worktree directory name is invalid");
        }
        rejectReparsePoint(canonicalWorktreeRoot, "Managed worktree root");
        Path root = realDirectory(canonicalWorktreeRoot, "Managed worktree root");
        Path candidate = root.resolve(directoryName).toAbsolutePath().normalize();
        if (!sameOrDescendant(root, candidate) || candidate.equals(root)) {
            throw new IllegalArgumentException("Worktree path escaped managed root");
        }
        if (Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
            rejectReparsePoint(candidate, "Worktree path");
            throw new IllegalArgumentException("Worktree path already exists: " + candidate);
        }
        revalidateExistingWithin(root, candidate.getParent(), "Worktree parent");
        return candidate;
    }

    public Path resolveExistingWorktree(Path canonicalRepoRoot, String value) {
        if (!hasText(value)) {
            throw new IllegalArgumentException("Worktree path is required");
        }
        Path root = existingWorktreeRoot(canonicalRepoRoot);
        return revalidateExistingWithin(root, Path.of(value), "Worktree path");
    }

    /** Повторная проверка непосредственно перед файловой или процессной операцией. */
    public Path revalidateExistingWithin(Path allowedRoot, Path candidate, String label) {
        rejectReparsePoint(allowedRoot, label + " root");
        Path root = realDirectory(allowedRoot, label + " root");
        Path requested = candidate.toAbsolutePath().normalize();
        if (!sameOrDescendant(root, requested)) {
            throw new IllegalArgumentException(label + " escaped canonical root");
        }
        rejectReparseSegments(root, requested, label);
        Path canonical = realDirectory(requested, label);
        if (!sameOrDescendant(root, canonical)) {
            throw new IllegalArgumentException(label + " resolved outside canonical root");
        }
        return canonical;
    }

    public Path safeFileTarget(Path allowedRoot, Path target, String label) {
        rejectReparsePoint(allowedRoot, label + " root");
        Path root = realDirectory(allowedRoot, label + " root");
        Path requested = target.toAbsolutePath().normalize();
        if (!sameOrDescendant(root, requested) || requested.equals(root)) {
            throw new IllegalArgumentException(label + " escaped canonical root");
        }
        revalidateExistingWithin(root, requested.getParent(), label + " parent");
        if (Files.exists(requested, LinkOption.NOFOLLOW_LINKS)) {
            rejectReparsePoint(requested, label);
            if (!Files.isRegularFile(requested, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalArgumentException(label + " is not a regular file");
            }
        }
        return requested;
    }

    private List<ConfiguredRoot> allowedRepositoryRoots() {
        String configured = workflowProperties.getTaskWorkspacesAllowedRepositoryRoots();
        List<Path> requestedRoots = new ArrayList<>();
        if (hasText(configured)) {
            Arrays.stream(configured.split("[,;]"))
                .map(String::trim)
                .filter(this::hasText)
                .map(Path::of)
                .map(Path::toAbsolutePath)
                .map(Path::normalize)
                .forEach(requestedRoots::add);
        } else {
            requestedRoots.add(Path.of("").toAbsolutePath().normalize());
        }
        if (requestedRoots.isEmpty()) {
            throw new IllegalArgumentException("At least one repository root must be configured");
        }
        return requestedRoots.stream()
            .map(root -> configuredRoot(root, "Allowed repository root"))
            .toList();
    }

    private ConfiguredRoot configuredRoot(Path requested, String label) {
        if (!Files.isDirectory(requested, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException(label + " not found: " + requested);
        }
        rejectReparsePoint(requested, label);
        return new ConfiguredRoot(requested, realDirectory(requested, label));
    }

    private void createDirectoriesWithoutReparse(Path directory, String label) {
        Deque<Path> missing = new ArrayDeque<>();
        Path cursor = directory;
        while (cursor != null && !Files.exists(cursor, LinkOption.NOFOLLOW_LINKS)) {
            missing.push(cursor);
            cursor = cursor.getParent();
        }
        if (cursor == null) {
            throw new IllegalArgumentException(label + " has no existing parent");
        }
        rejectReparsePoint(cursor, label + " parent");
        while (!missing.isEmpty()) {
            Path next = missing.pop();
            try {
                Files.createDirectory(next);
            } catch (FileAlreadyExistsException ignored) {
                // A concurrent creator is acceptable only after the same link check below.
            } catch (IOException error) {
                throw new IllegalStateException("Cannot create " + label + ": " + next, error);
            }
            rejectReparsePoint(next, label);
        }
    }

    private void rejectReparseSegments(Path root, Path candidate, String label) {
        rejectReparsePoint(root, label + " root");
        if (!sameOrDescendant(root, candidate)) {
            throw new IllegalArgumentException(label + " escaped canonical root");
        }
        Path relative;
        try {
            relative = root.relativize(candidate);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(label + " uses another filesystem provider", error);
        }
        Path cursor = root;
        for (Path part : relative) {
            cursor = cursor.resolve(part);
            if (Files.exists(cursor, LinkOption.NOFOLLOW_LINKS)) {
                rejectReparsePoint(cursor, label);
            }
        }
    }

    private void rejectReparsePoint(Path path, String label) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(
                path,
                BasicFileAttributes.class,
                LinkOption.NOFOLLOW_LINKS
            );
            if (attributes.isSymbolicLink() || attributes.isOther() || Files.isSymbolicLink(path)) {
                throw new IllegalArgumentException(label + " contains a symbolic link or junction: " + path);
            }
            Path noFollow = path.toRealPath(LinkOption.NOFOLLOW_LINKS);
            Path followed = path.toRealPath();
            if (!samePath(noFollow, followed)) {
                throw new IllegalArgumentException(label + " resolves through a symbolic link or junction: " + path);
            }
        } catch (IOException error) {
            throw new IllegalArgumentException(label + " cannot be verified: " + path, error);
        }
    }

    private Path realDirectory(Path path, String label) {
        try {
            Path canonical = path.toAbsolutePath().normalize().toRealPath();
            if (!Files.isDirectory(canonical, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalArgumentException(label + " is not a directory: " + path);
            }
            return canonical;
        } catch (IOException error) {
            throw new IllegalArgumentException(label + " not found: " + path, error);
        }
    }

    private boolean sameOrDescendant(Path root, Path candidate) {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path normalizedCandidate = candidate.toAbsolutePath().normalize();
        if (normalizedCandidate.startsWith(normalizedRoot)) {
            return true;
        }
        if (!isWindows()) {
            return false;
        }
        String rootText = normalizedRoot.toString().toLowerCase(Locale.ROOT);
        String candidateText = normalizedCandidate.toString().toLowerCase(Locale.ROOT);
        return candidateText.equals(rootText)
            || candidateText.startsWith(rootText.endsWith("\\") ? rootText : rootText + "\\");
    }

    private boolean samePath(Path first, Path second) {
        String left = first.toAbsolutePath().normalize().toString();
        String right = second.toAbsolutePath().normalize().toString();
        return isWindows() ? left.equalsIgnoreCase(right) : left.equals(right);
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record ConfiguredRoot(Path requested, Path canonical) {
    }
}
