package com.svedentsov.qa.audit.export;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EncryptedFilesystemAuditExportArtifactStoreTest {

    @TempDir
    Path directory;

    @Test
    void artifactIsAesGcmEncryptedRoundTripsAndIsDeletedAfterUse() throws Exception {
        byte[] key = new byte[32];
        Arrays.fill(key, (byte) 7);
        AuditExportProperties properties = new AuditExportProperties(
                true, directory, key, 100, 100_000, 100,
                Duration.ofMinutes(15), Duration.ofMinutes(2)
        );
        EncryptedFilesystemAuditExportArtifactStore store =
                new EncryptedFilesystemAuditExportArtifactStore(properties);
        UUID jobId = UUID.randomUUID();
        byte[] secret = "safe-export-row".getBytes(StandardCharsets.UTF_8);

        AuditExportArtifactStore.StoredArtifact stored = store.write(jobId, output -> {
            output.write(secret);
            return new AuditExportArtifactStore.ContentSummary(1, secret.length);
        }).block();

        assertThat(stored).isNotNull();
        byte[] encrypted = Files.readAllBytes(directory.resolve(stored.artifactRef()));
        assertThat(new String(encrypted, StandardCharsets.UTF_8)).doesNotContain("safe-export-row");
        assertThat(store.read(jobId, stored.artifactRef()).block()).isEqualTo(secret);
        store.delete(jobId, stored.artifactRef()).block();
        assertThat(directory.resolve(stored.artifactRef())).doesNotExist();
    }

    @Test
    void failedWriterRemovesPartialAndCompletedArtifacts() {
        byte[] key = new byte[32];
        AuditExportProperties properties = new AuditExportProperties(
                true, directory, key, 100, 100_000, 100,
                Duration.ofMinutes(15), Duration.ofMinutes(2)
        );
        EncryptedFilesystemAuditExportArtifactStore store =
                new EncryptedFilesystemAuditExportArtifactStore(properties);
        UUID jobId = UUID.randomUUID();

        assertThatThrownBy(() -> store.write(jobId, output -> {
            output.write("partial".getBytes(StandardCharsets.UTF_8));
            throw new IllegalStateException("storage failed");
        }).block()).isInstanceOf(IllegalStateException.class).hasMessage("storage failed");

        assertThat(directory.resolve(jobId + ".part")).doesNotExist();
        assertThat(directory.resolve(jobId + ".audx")).doesNotExist();
    }
}
