package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application
        .PushProfilePromptArtifactPort.PromptArtifactCoordinate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EncryptedFilesystemPushProfilePromptArtifactStoreTest {

    @TempDir
    private Path directory;

    @Test
    void storesRawPromptEncryptedAndAuthenticatesItsCoordinates()
            throws Exception {
        var store = store();
        PromptArtifactCoordinate coordinate = coordinate(
                "40000000-0000-0000-0000-000000000001"
        );
        byte[] plaintext = "Секретный текст промпта"
                .getBytes(StandardCharsets.UTF_8);

        var stored = store.store(coordinate, plaintext).block();

        assertThat(stored).isNotNull();
        Path encrypted = directory.resolve("projects")
                .resolve(coordinate.projectId().toString())
                .resolve("profile-prompts")
                .resolve(coordinate.artifactId() + ".bin");
        assertThat(Files.readString(encrypted, StandardCharsets.ISO_8859_1))
                .doesNotContain("Секретный текст промпта");
        assertThat(store.read(coordinate, stored).block())
                .isEqualTo(plaintext);

        PromptArtifactCoordinate wrongFamily = new PromptArtifactCoordinate(
                coordinate.projectId(),
                UUID.fromString(
                        "20000000-0000-0000-0000-000000000099"
                ),
                coordinate.taskProfileFamilyId(),
                coordinate.taskType(),
                coordinate.artifactId()
        );
        assertThatThrownBy(() -> store.read(wrongFamily, stored).block())
                .hasMessageContaining("Tag mismatch");

        store.delete(coordinate, stored).block();
        assertThat(encrypted).doesNotExist();
        Arrays.fill(plaintext, (byte) 0);
    }

    private EncryptedFilesystemPushProfilePromptArtifactStore store() {
        byte[] key = new byte[32];
        Arrays.fill(key, (byte) 7);
        String encoded = Base64.getEncoder().encodeToString(key);
        Arrays.fill(key, (byte) 0);
        return new EncryptedFilesystemPushProfilePromptArtifactStore(
                new PushQualityStorageProperties(
                        directory.toString(),
                        encoded
                )
        );
    }

    private static PromptArtifactCoordinate coordinate(String artifactId) {
        return new PromptArtifactCoordinate(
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
                UUID.fromString(artifactId)
        );
    }
}
