package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushQualityProjectDeletionCleanupTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void deletesOnlyTheTwoDirectoryTreesOwnedByTheProject() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID neighbourId = UUID.randomUUID();
        Path sourceProject = temporaryDirectory.resolve(projectId.toString());
        Path semanticProject = temporaryDirectory.resolve("projects")
                .resolve(projectId.toString());
        Path sourceNeighbour = temporaryDirectory.resolve(neighbourId.toString());
        Path semanticNeighbour = temporaryDirectory.resolve("projects")
                .resolve(neighbourId.toString());

        Files.createDirectories(sourceProject.resolve("run/rows"));
        Files.writeString(sourceProject.resolve("run/source.pqga"), "source");
        Files.createDirectories(semanticProject.resolve("runs/run/semantic"));
        Files.writeString(
                semanticProject.resolve("runs/run/semantic/result.bin"),
                "semantic"
        );
        Files.createDirectories(sourceNeighbour);
        Files.writeString(sourceNeighbour.resolve("keep.pqga"), "keep");
        Files.createDirectories(semanticNeighbour);
        Files.writeString(semanticNeighbour.resolve("keep.bin"), "keep");

        PushQualityProjectDeletionCleanup cleanup =
                new PushQualityProjectDeletionCleanup(
                        new PushQualityStorageProperties(
                                temporaryDirectory.toString(),
                                ""
                        )
                );

        cleanup.deleteProjectStorage(projectId).block();

        assertThat(sourceProject).doesNotExist();
        assertThat(semanticProject).doesNotExist();
        assertThat(sourceNeighbour.resolve("keep.pqga")).exists();
        assertThat(semanticNeighbour.resolve("keep.bin")).exists();
    }

    @Test
    void cleanupIsIdempotentWhenStorageDoesNotExist() {
        PushQualityProjectDeletionCleanup cleanup =
                new PushQualityProjectDeletionCleanup(
                        new PushQualityStorageProperties(
                                temporaryDirectory.resolve("missing").toString(),
                                ""
                        )
                );

        cleanup.deleteProjectStorage(UUID.randomUUID()).block();
    }
}
