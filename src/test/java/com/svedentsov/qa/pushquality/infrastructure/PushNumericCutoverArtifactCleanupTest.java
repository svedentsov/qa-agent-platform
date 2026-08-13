package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushNumericCutoverArtifactCleanupTest {

    @TempDir
    Path root;

    @Test
    void deletesOnlyTheExactLedgerBoundRunDirectory() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID retainedRunId = UUID.randomUUID();
        Path target = root.resolve(projectId.toString())
            .resolve(runId.toString());
        Path semanticTarget = root.resolve("projects")
            .resolve(projectId.toString())
            .resolve("runs")
            .resolve(runId.toString());
        Path retained = root.resolve(projectId.toString())
            .resolve(retainedRunId.toString());
        Path retainedSemantic = root.resolve("projects")
            .resolve(projectId.toString())
            .resolve("runs")
            .resolve(retainedRunId.toString());
        Files.createDirectories(target.resolve("semantic/results"));
        Files.writeString(target.resolve("source.pqga"), "encrypted");
        Files.writeString(
            target.resolve("semantic/results/result.pqga"),
            "encrypted"
        );
        Files.createDirectories(semanticTarget.resolve("semantic/results"));
        Files.writeString(
            semanticTarget.resolve("semantic/results/result.bin"),
            "encrypted"
        );
        Files.createDirectories(retained);
        Files.writeString(retained.resolve("source.pqga"), "retained");
        Files.createDirectories(retainedSemantic);
        Files.writeString(
            retainedSemantic.resolve("result.bin"),
            "retained-semantic"
        );

        PushNumericCutoverArtifactCleanup.deleteRunDirectory(
            root,
            projectId,
            runId,
            locator(projectId, runId)
        );

        assertThat(target).doesNotExist();
        assertThat(semanticTarget).doesNotExist();
        assertThat(retained.resolve("source.pqga")).hasContent("retained");
        assertThat(retainedSemantic.resolve("result.bin"))
            .hasContent("retained-semantic");
    }

    @Test
    void refusesLocatorMismatchAndSymlinkTraversal() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();

        assertThatThrownBy(() ->
            PushNumericCutoverArtifactCleanup.deleteRunDirectory(
                root,
                projectId,
                runId,
                locator(projectId, UUID.randomUUID())
            )
        ).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("locator mismatch");

        Path project = root.resolve(projectId.toString());
        Path outside = root.resolve("outside");
        Files.createDirectories(project);
        Files.createDirectories(outside);
        try {
            Files.createSymbolicLink(project.resolve(runId.toString()), outside);
        } catch (UnsupportedOperationException | java.io.IOException error) {
            return;
        }
        assertThatThrownBy(() ->
            PushNumericCutoverArtifactCleanup.deleteRunDirectory(
                root,
                projectId,
                runId,
                locator(projectId, runId)
            )
        ).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("symbolic link");
    }

    private static String locator(UUID projectId, UUID runId) {
        return "pushquality://projects/" + projectId + "/runs/" + runId;
    }
}
