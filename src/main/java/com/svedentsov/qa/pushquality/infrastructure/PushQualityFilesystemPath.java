package com.svedentsov.qa.pushquality.infrastructure;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** Shared lexical-confinement and symlink checks for private stores. */
final class PushQualityFilesystemPath {

    private PushQualityFilesystemPath() {
    }

    static Path confined(
            Path root,
            Path candidate,
            String label
    ) {
        Path boundary = Objects.requireNonNull(root, "root")
                .toAbsolutePath()
                .normalize();
        Path resolved = Objects.requireNonNull(candidate, "candidate")
                .toAbsolutePath()
                .normalize();
        if (!resolved.startsWith(boundary)) {
            throw new IllegalArgumentException(
                    Objects.requireNonNull(label, "label")
                            + " escapes its storage boundary"
            );
        }
        return resolved;
    }

    static void requireDirectChild(
            Path candidate,
            Path parent,
            String label
    ) {
        Path normalized = Objects.requireNonNull(candidate, "candidate")
                .toAbsolutePath()
                .normalize();
        Path boundary = Objects.requireNonNull(parent, "parent")
                .toAbsolutePath()
                .normalize();
        if (!Objects.equals(normalized.getParent(), boundary)) {
            throw new IllegalArgumentException(
                    Objects.requireNonNull(label, "label")
                            + " escaped its storage boundary"
            );
        }
    }

    static void rejectSymlinkChain(Path path, String label) {
        Path current = Objects.requireNonNull(path, "path")
                .toAbsolutePath()
                .normalize();
        while (current != null) {
            if (Files.isSymbolicLink(current)) {
                throw new IllegalStateException(
                        Objects.requireNonNull(label, "label")
                                + " symlink is forbidden"
                );
            }
            current = current.getParent();
        }
    }
}
