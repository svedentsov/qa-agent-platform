package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.tms.application.port.ProjectDeletionCleanup;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import java.util.UUID;

/**
 * Removes the two encrypted Push Quality directory trees owned by a project.
 */
@Component
public final class PushQualityProjectDeletionCleanup
        implements ProjectDeletionCleanup {

    private final PushQualityStorageProperties properties;

    public PushQualityProjectDeletionCleanup(
            PushQualityStorageProperties properties
    ) {
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    @Override
    public Mono<Void> deleteProjectStorage(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return Mono.fromRunnable(() -> deleteProjectStorageBlocking(projectId))
                .subscribeOn(Schedulers.boundedElastic())
                .then();
    }

    private void deleteProjectStorageBlocking(UUID projectId) {
        try {
            Path configuredRoot = properties.root();
            if (!Files.exists(configuredRoot, LinkOption.NOFOLLOW_LINKS)) {
                return;
            }
            requireRealDirectory(configuredRoot, "Push Quality storage root");
            Path realRoot = configuredRoot.toRealPath();

            deleteDirectChild(realRoot, projectId.toString());

            Path projectsRoot = realRoot.resolve("projects").normalize();
            if (Files.exists(projectsRoot, LinkOption.NOFOLLOW_LINKS)) {
                requireDirectChild(projectsRoot, realRoot, "semantic projects root");
                requireRealDirectory(projectsRoot, "semantic projects root");
                deleteDirectChild(projectsRoot.toRealPath(), projectId.toString());
            }
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Push Quality project storage cleanup failed",
                    exception
            );
        }
    }

    private static void deleteDirectChild(Path parent, String childName)
            throws IOException {
        Path child = parent.resolve(childName).normalize();
        requireDirectChild(child, parent, "project storage");
        if (!Files.exists(child, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (!Files.isSymbolicLink(child)) {
            requireRealDirectory(child, "project storage");
            Path realChild = child.toRealPath();
            requireDirectChild(realChild, parent, "project storage");
        }
        Files.walkFileTree(child, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(
                    Path file,
                    BasicFileAttributes attributes
            ) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(
                    Path directory,
                    IOException error
            ) throws IOException {
                if (error != null) {
                    throw error;
                }
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void requireDirectChild(
            Path child,
            Path parent,
            String label
    ) {
        if (!parent.equals(child.getParent())) {
            throw new IllegalArgumentException(label + " escaped its boundary");
        }
    }

    private static void requireRealDirectory(Path path, String label) {
        if (Files.isSymbolicLink(path)
                || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException(label + " must be a real directory");
        }
    }
}
