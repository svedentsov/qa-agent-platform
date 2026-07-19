package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import java.util.UUID;

/** Owns and removes only J4 run trees carrying an exact immutable marker. */
final class LocalExploratoryRunStorage {

    static final String MARKER_FILE = "owner.marker";
    static final String MARKER_VERSION = "j4-local-browser-owned-run-v1";

    private final Path storageRoot;
    private final Path runsRoot;

    LocalExploratoryRunStorage(Path configuredStorageRoot) {
        this.storageRoot = Objects.requireNonNull(configuredStorageRoot, "configuredStorageRoot")
                .toAbsolutePath().normalize();
        if (storageRoot.getParent() == null) {
            throw new SecurityException("J4_LOCAL_STORAGE_FILESYSTEM_ROOT_REJECTED");
        }
        this.runsRoot = storageRoot.resolve("runs").normalize();
        requireSafeRoots();
    }

    RunLayout create(UUID sessionId) {
        UUID id = Objects.requireNonNull(sessionId, "sessionId");
        requireSafeRoots();
        RunLayout layout = layout(id);
        boolean directoryCreated = false;
        boolean markerWritten = false;
        try {
            Files.createDirectory(layout.runRoot());
            directoryCreated = true;
            byte[] marker = layout.markerValue().getBytes(StandardCharsets.UTF_8);
            Files.write(layout.marker(), marker, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            try (var channel = java.nio.channels.FileChannel.open(
                    layout.marker(), StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            markerWritten = true;
            Files.createDirectory(layout.profileRoot());
            Files.createDirectory(layout.temporaryRoot());
            Files.createDirectory(layout.downloadRoot());
            requireOwned(layout);
            requireTreeSafe(layout.runRoot());
            return layout;
        } catch (Exception error) {
            try {
                if (markerWritten) {
                    deleteOwned(layout.sessionId());
                } else if (directoryCreated) {
                    Files.delete(layout.runRoot());
                }
            } catch (Exception cleanupError) {
                error.addSuppressed(cleanupError);
            }
            throw storageFailure("J4_LOCAL_RUN_STORAGE_CREATE_FAILED", error);
        }
    }

    boolean deleteOwned(UUID sessionId) {
        RunLayout layout = layout(Objects.requireNonNull(sessionId, "sessionId"));
        if (!Files.exists(layout.runRoot(), LinkOption.NOFOLLOW_LINKS)) return true;
        try {
            requireSafeRoots();
            requireOwned(layout);
            requireTreeSafe(layout.runRoot());
            deleteTreeAfterPreflight(layout.runRoot());
            return !Files.exists(layout.runRoot(), LinkOption.NOFOLLOW_LINKS);
        } catch (Exception error) {
            return false;
        }
    }

    void scrubOwnedOrphans() {
        requireSafeRoots();
        try (var children = Files.list(runsRoot)) {
            for (Path child : children.toList()) {
                BasicFileAttributes attributes = Files.readAttributes(
                        child, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attributes.isSymbolicLink() || attributes.isOther()) {
                    throw new SecurityException("J4_LOCAL_ORPHAN_REPARSE_POINT_REJECTED");
                }
                if (!attributes.isDirectory()) continue;
                UUID sessionId = sessionId(child.getFileName().toString());
                if (sessionId == null) continue;
                RunLayout layout = layout(sessionId);
                if (!hasExactMarker(layout)) continue;
                requireOwned(layout);
                requireTreeSafe(layout.runRoot());
                deleteTreeAfterPreflight(layout.runRoot());
            }
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw storageFailure("J4_LOCAL_ORPHAN_PROFILE_CLEANUP_FAILED", error);
        }
    }

    RunLayout layout(UUID sessionId) {
        Path runRoot = runsRoot.resolve(sessionId.toString()).toAbsolutePath().normalize();
        if (!runRoot.startsWith(runsRoot) || runRoot.equals(runsRoot)
                || !runRoot.getParent().equals(runsRoot)) {
            throw new SecurityException("J4_LOCAL_RUN_PATH_ESCAPE_REJECTED");
        }
        return new RunLayout(sessionId, runRoot, runRoot.resolve(MARKER_FILE),
                markerValue(sessionId), runRoot.resolve("profile"),
                runRoot.resolve("temporary"), runRoot.resolve("downloads"));
    }

    static String markerValue(UUID sessionId) {
        UUID id = Objects.requireNonNull(sessionId, "sessionId");
        String ownerHash = LocalBrowserReceiptCodec.sha256(
                MARKER_VERSION + "\n" + id + "\nqa-agent-platform-j4");
        return MARKER_VERSION + "\n" + id + "\n" + ownerHash + "\n";
    }

    private boolean hasExactMarker(RunLayout layout) throws IOException {
        if (!Files.isRegularFile(layout.marker(), LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(layout.marker())) {
            return false;
        }
        byte[] expected = layout.markerValue().getBytes(StandardCharsets.UTF_8);
        return Files.size(layout.marker()) == expected.length
                && java.util.Arrays.equals(Files.readAllBytes(layout.marker()), expected);
    }

    private void requireOwned(RunLayout layout) throws IOException {
        if (!Files.isDirectory(layout.runRoot(), LinkOption.NOFOLLOW_LINKS)
                || !hasExactMarker(layout)) {
            throw new SecurityException("J4_LOCAL_RUN_OWNERSHIP_INVALID");
        }
        Path noFollow = layout.runRoot().toRealPath(LinkOption.NOFOLLOW_LINKS);
        Path followed = layout.runRoot().toRealPath();
        Path realRunsRoot = runsRoot.toRealPath();
        if (!noFollow.equals(followed) || !followed.startsWith(realRunsRoot)
                || followed.equals(realRunsRoot) || !followed.getParent().equals(realRunsRoot)) {
            throw new SecurityException("J4_LOCAL_RUN_OWNERSHIP_ESCAPE");
        }
    }

    private void requireSafeRoots() {
        try {
            requireNoReparseInExistingChain(storageRoot);
            if (!Files.isDirectory(storageRoot, LinkOption.NOFOLLOW_LINKS)
                    || !Files.isDirectory(runsRoot, LinkOption.NOFOLLOW_LINKS)) {
                throw new SecurityException("J4_LOCAL_RUN_ROOT_INVALID");
            }
            requireNoReparseInExistingChain(runsRoot);
            Path realStorage = storageRoot.toRealPath();
            Path realRuns = runsRoot.toRealPath();
            if (!realRuns.startsWith(realStorage) || realRuns.equals(realStorage)) {
                throw new SecurityException("J4_LOCAL_RUN_ROOT_ESCAPE");
            }
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw storageFailure("J4_LOCAL_RUN_ROOT_VALIDATION_FAILED", error);
        }
    }

    static void requireNoReparseInExistingChain(Path path) throws IOException {
        Path absolute = path.toAbsolutePath().normalize();
        Path current = absolute.getRoot();
        if (current == null) throw new SecurityException("J4_LOCAL_STORAGE_ROOTLESS_PATH");
        for (Path part : absolute) {
            current = current.resolve(part);
            if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) continue;
            BasicFileAttributes attributes = Files.readAttributes(
                    current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            Path noFollow = current.toRealPath(LinkOption.NOFOLLOW_LINKS);
            Path followed = current.toRealPath();
            if (attributes.isSymbolicLink() || attributes.isOther() || !noFollow.equals(followed)) {
                throw new SecurityException("J4_LOCAL_STORAGE_REPARSE_POINT_REJECTED");
            }
        }
    }

    private void requireTreeSafe(Path root) throws IOException {
        Path realRunsRoot = runsRoot.toRealPath();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(
                    Path directory,
                    BasicFileAttributes attributes
            ) throws IOException {
                requireSafeEntry(directory, attributes, true, realRunsRoot);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
                    throws IOException {
                requireSafeEntry(file, attributes, false, realRunsRoot);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void deleteTreeAfterPreflight(Path root) throws IOException {
        Path realRunsRoot = runsRoot.toRealPath();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(
                    Path directory,
                    BasicFileAttributes attributes
            ) throws IOException {
                requireSafeEntry(directory, attributes, true, realRunsRoot);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
                    throws IOException {
                requireSafeEntry(file, attributes, false, realRunsRoot);
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, IOException error)
                    throws IOException {
                if (error != null) throw error;
                BasicFileAttributes current = Files.readAttributes(
                        directory, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                requireSafeEntry(directory, current, true, realRunsRoot);
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void requireSafeEntry(
            Path entry,
            BasicFileAttributes attributes,
            boolean directory,
            Path realRunsRoot
    ) throws IOException {
        if (attributes.isSymbolicLink() || attributes.isOther()
                || directory != attributes.isDirectory()
                || !directory && !attributes.isRegularFile()) {
            throw new IOException("J4_LOCAL_RUN_REPARSE_POINT_REJECTED");
        }
        Path noFollow = entry.toRealPath(LinkOption.NOFOLLOW_LINKS);
        Path followed = entry.toRealPath();
        if (!noFollow.equals(followed) || !followed.startsWith(realRunsRoot)
                || followed.equals(realRunsRoot)) {
            throw new IOException("J4_LOCAL_RUN_ENTRY_ESCAPE_REJECTED");
        }
    }

    private UUID sessionId(String directoryName) {
        try {
            UUID value = UUID.fromString(directoryName);
            return value.toString().equals(directoryName) ? value : null;
        } catch (RuntimeException error) {
            return null;
        }
    }

    private IllegalStateException storageFailure(String code, Exception error) {
        return new IllegalStateException(code, error);
    }

    record RunLayout(
            UUID sessionId,
            Path runRoot,
            Path marker,
            String markerValue,
            Path profileRoot,
            Path temporaryRoot,
            Path downloadRoot
    ) { }
}
