package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application
        .PushProfilePreviewArtifactPort.PreviewArtifactCoordinate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class EncryptedFilesystemPushProfilePreviewArtifactStoreTest {

    @TempDir
    Path directory;

    @Test
    void encryptsReadsAndImmediatelyDeletesTheBoundPreviewArtifact()
            throws Exception {
        byte[] key = new byte[32];
        Arrays.fill(key, (byte) 7);
        var properties = new PushQualityStorageProperties(
                directory.toString(),
                Base64.getEncoder().encodeToString(key)
        );
        var store = new EncryptedFilesystemPushProfilePreviewArtifactStore(
                properties
        );
        var coordinate = new PreviewArtifactCoordinate(
                UUID.fromString(
                        "10000000-0000-0000-0000-000000000001"
                ),
                UUID.fromString(
                        "20000000-0000-0000-0000-000000000001"
                ),
                UUID.fromString(
                        "30000000-0000-0000-0000-000000000001"
                ),
                UUID.fromString(
                        "40000000-0000-0000-0000-000000000001"
                )
        );
        byte[] plaintext = "Очень приватный push"
                .getBytes(StandardCharsets.UTF_8);

        var stored = store.store(coordinate, plaintext).block();

        assertThat(stored).isNotNull();
        Path file = directory.resolve("projects")
                .resolve(coordinate.projectId().toString())
                .resolve("profile-previews")
                .resolve(coordinate.previewId().toString())
                .resolve(coordinate.artifactId() + ".bin");
        assertThat(file).isRegularFile();
        assertThat(new String(
                Files.readAllBytes(file),
                StandardCharsets.UTF_8
        )).doesNotContain("Очень приватный push");
        assertThat(store.read(coordinate, stored).block())
                .containsExactly(plaintext);

        store.delete(coordinate, stored).block();

        assertThat(file).doesNotExist();
    }
}
