package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort;

import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactCleanupConfirmation;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactCoordinate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactKind;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .StoredSemanticArtifact;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EncryptedFilesystemPushSemanticArtifactStoreTest {

    @TempDir
    Path temporary;

    @Test
    void encryptsReadsIdempotentlyAndDeletesPrivatePayload() throws Exception {
        EncryptedFilesystemPushSemanticArtifactStore store = store();
        SemanticArtifactCoordinate coordinate = coordinate();
        byte[] plaintext =
                "{\"title\":\"Приватный текст\"}"
                        .getBytes(StandardCharsets.UTF_8);

        StoredSemanticArtifact first =
                store.store(coordinate, plaintext).block();
        StoredSemanticArtifact replay =
                store.store(coordinate, plaintext).block();
        byte[] restored = store.read(coordinate, first).block();
        Path file = file(coordinate);

        assertThat(replay).isEqualTo(first);
        assertThat(restored).isEqualTo(plaintext);
        assertThat(new String(
                Files.readAllBytes(file),
                StandardCharsets.UTF_8
        )).doesNotContain("Приватный текст");
        assertThat(first.locator())
                .doesNotContain("Приватный");

        store.delete(coordinate, first).block();
        assertThat(file).doesNotExist();
    }

    @Test
    void rejectsCoordinateSubstitutionAndPayloadMismatch() {
        EncryptedFilesystemPushSemanticArtifactStore store = store();
        SemanticArtifactCoordinate coordinate = coordinate();
        StoredSemanticArtifact stored = store.store(
                coordinate,
                "one".getBytes(StandardCharsets.UTF_8)
        ).block();
        SemanticArtifactCoordinate substituted =
                new SemanticArtifactCoordinate(
                        UUID.randomUUID(),
                        coordinate.runId(),
                        coordinate.semanticBatchId(),
                        coordinate.taskType(),
                        coordinate.kind(),
                        coordinate.artifactId(),
                        null,
                        coordinate.retentionDeadline()
                );

        assertThatThrownBy(() -> store.read(
                substituted,
                stored
        ).block()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("locator binding");
        assertThatThrownBy(() -> store.store(
                coordinate,
                "different".getBytes(StandardCharsets.UTF_8)
        ).block()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("idempotency mismatch");
    }

    @Test
    void discoversSemanticNamespacesWithBoundedStableContinuation()
            throws Exception {
        EncryptedFilesystemPushSemanticArtifactStore store = store();
        SemanticArtifactCoordinate batch = coordinate();
        SemanticArtifactCoordinate result = new SemanticArtifactCoordinate(
                batch.projectId(),
                batch.runId(),
                batch.semanticBatchId(),
                batch.taskType(),
                SemanticArtifactKind.STAGE_RESULT,
                UUID.fromString(
                        "40000000-0000-0000-0000-000000000002"
                ),
                UUID.fromString(
                        "50000000-0000-0000-0000-000000000001"
                ),
                batch.retentionDeadline()
        );
        var batchStored = store.store(
                batch,
                "batch".getBytes(StandardCharsets.UTF_8)
        ).block();
        store.store(
                result,
                "result".getBytes(StandardCharsets.UTF_8)
        ).block();
        Instant old = Instant.parse("2026-07-01T00:00:00Z");
        Files.setLastModifiedTime(file(batch), FileTime.from(old));
        Files.setLastModifiedTime(file(result), FileTime.from(old));

        var first = store.findOrphanCandidates(
                new PushSemanticPrivateArtifactPort
                        .SemanticArtifactOrphanCutoff(
                        old.plusSeconds(1),
                        1
                )
        ).block();
        var second = store.findOrphanCandidates(
                new PushSemanticPrivateArtifactPort
                        .SemanticArtifactOrphanCutoff(
                        old.plusSeconds(1),
                        1,
                        first.getFirst().cursor()
                )
        ).block();

        assertThat(first).singleElement().satisfies(candidate ->
                assertThat(candidate.coordinate())
                        .isEqualTo(batch.pathCoordinate()));
        assertThat(second).singleElement().satisfies(candidate ->
                assertThat(candidate.coordinate())
                        .isEqualTo(result.pathCoordinate()));

        store.deleteRetained(
                batch.pathCoordinate(),
                new SemanticArtifactCleanupConfirmation(
                        batch.artifactId(),
                        UUID.randomUUID(),
                        old.plusSeconds(2)
                )
        ).block();
        assertThat(file(batch)).doesNotExist();
        assertThat(file(result)).exists();
        assertThat(batchStored).isNotNull();
    }

    @Test
    void discoversAndDeletesInterruptedWritePartials() throws Exception {
        EncryptedFilesystemPushSemanticArtifactStore store = store();
        SemanticArtifactCoordinate coordinate = coordinate();
        Path partial = file(coordinate).getParent().resolve(
                "." + coordinate.artifactId() + "."
                        + UUID.fromString(
                        "60000000-0000-0000-0000-000000000001"
                ) + ".tmp"
        );
        Files.createDirectories(partial.getParent());
        Files.write(partial, new byte[]{1, 2, 3});
        Instant old = Instant.parse("2026-07-01T00:00:00Z");
        Files.setLastModifiedTime(partial, FileTime.from(old));

        var candidates = store.findOrphanCandidates(
                new PushSemanticPrivateArtifactPort
                        .SemanticArtifactOrphanCutoff(
                        old.plusSeconds(1),
                        10
                )
        ).block();

        assertThat(candidates).singleElement().satisfies(candidate ->
                assertThat(candidate.coordinate())
                        .isEqualTo(coordinate.pathCoordinate()));
        store.deleteRetained(
                coordinate.pathCoordinate(),
                new SemanticArtifactCleanupConfirmation(
                        coordinate.artifactId(),
                        UUID.randomUUID(),
                        old.plusSeconds(2)
                )
        ).block();
        assertThat(partial).doesNotExist();
    }

    private EncryptedFilesystemPushSemanticArtifactStore store() {
        String key = Base64.getEncoder().encodeToString(new byte[32]);
        return new EncryptedFilesystemPushSemanticArtifactStore(
                new PushQualityStorageProperties(
                        temporary.toString(),
                        key
                )
        );
    }

    private static SemanticArtifactCoordinate coordinate() {
        return new SemanticArtifactCoordinate(
                UUID.fromString(
                        "10000000-0000-0000-0000-000000000001"
                ),
                UUID.fromString(
                        "20000000-0000-0000-0000-000000000001"
                ),
                UUID.fromString(
                        "30000000-0000-0000-0000-000000000001"
                ),
                SemanticTaskType.CLAIM_EXTRACT,
                SemanticArtifactKind.BATCH_INPUT,
                UUID.fromString(
                        "40000000-0000-0000-0000-000000000001"
                ),
                null,
                Instant.parse("2026-08-01T00:00:00Z")
        );
    }

    private Path file(SemanticArtifactCoordinate coordinate) {
        return temporary.toAbsolutePath().normalize()
                .resolve("projects")
                .resolve(coordinate.projectId().toString())
                .resolve("runs")
                .resolve(coordinate.runId().toString())
                .resolve("semantic")
                .resolve(coordinate.kind() == SemanticArtifactKind.BATCH_INPUT
                        ? "batches"
                        : "results")
                .resolve(coordinate.artifactId() + ".bin");
    }
}
