package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application
        .PushEvaluatorPromptArtifactPort.EvaluatorPromptArtifactCoordinate;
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

class EncryptedFilesystemPushEvaluatorPromptArtifactStoreTest {

    @TempDir
    private Path directory;

    @Test
    void storesRawPromptEncryptedAndBindsEvaluatorCoordinates()
            throws Exception {
        var store = store();
        EvaluatorPromptArtifactCoordinate coordinate = coordinate(
                "TOV_FRIENDLY_TONE"
        );
        byte[] plaintext = "Секретный evaluator prompt"
                .getBytes(StandardCharsets.UTF_8);

        var stored = store.store(coordinate, plaintext).block();

        assertThat(stored).isNotNull();
        Path encrypted = directory.resolve("projects")
                .resolve(coordinate.projectId().toString())
                .resolve("evaluator-prompts")
                .resolve(coordinate.evaluatorCode())
                .resolve(coordinate.artifactId() + ".bin");
        assertThat(Files.readString(
                encrypted,
                StandardCharsets.ISO_8859_1
        )).doesNotContain("Секретный evaluator prompt");
        assertThat(store.read(coordinate, stored).block())
                .isEqualTo(plaintext);

        EvaluatorPromptArtifactCoordinate wrongEvaluator = coordinate(
                "TOV_FORMAL_TONE"
        );
        assertThatThrownBy(() -> store.read(
                wrongEvaluator,
                stored
        ).block()).hasMessageContaining("locator binding mismatch");

        store.delete(coordinate, stored).block();
        assertThat(encrypted).doesNotExist();
        Arrays.fill(plaintext, (byte) 0);
    }

    private EncryptedFilesystemPushEvaluatorPromptArtifactStore store() {
        byte[] key = new byte[32];
        Arrays.fill(key, (byte) 11);
        String encoded = Base64.getEncoder().encodeToString(key);
        Arrays.fill(key, (byte) 0);
        return new EncryptedFilesystemPushEvaluatorPromptArtifactStore(
                new PushQualityStorageProperties(
                        directory.toString(),
                        encoded
                )
        );
    }

    private static EvaluatorPromptArtifactCoordinate coordinate(
            String evaluatorCode
    ) {
        return new EvaluatorPromptArtifactCoordinate(
                UUID.fromString(
                        "10000000-0000-0000-0000-000000000001"
                ),
                evaluatorCode,
                UUID.fromString(
                        "40000000-0000-0000-0000-000000000001"
                )
        );
    }
}
