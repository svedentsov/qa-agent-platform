package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushRecipientIdentityHasherTest {

    @TempDir
    Path tempDir;

    @Test
    void isStableWithinProjectAndSeparatedAcrossProjects() {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 3);
        var hasher = new PushRecipientIdentityHasher(new PushQualityStorageProperties(
                tempDir.toString(),
                Base64.getEncoder().encodeToString(key)
        ));
        UUID firstProject = UUID.randomUUID();
        UUID secondProject = UUID.randomUUID();

        String first = hasher.hash(firstProject, "recipient-42");

        assertThat(first).matches("[0-9a-f]{64}");
        assertThat(hasher.hash(firstProject, "recipient-42")).isEqualTo(first);
        assertThat(hasher.hash(secondProject, "recipient-42")).isNotEqualTo(first);
        assertThat(first).doesNotContain("recipient");
    }

    @Test
    void hashesExactUtf8IdentifierBytesWithoutUnicodeNormalization() {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 7);
        var hasher = new PushRecipientIdentityHasher(new PushQualityStorageProperties(
                tempDir.toString(),
                Base64.getEncoder().encodeToString(key)
        ));
        UUID projectId = UUID.randomUUID();

        String composed = hasher.hash(projectId, "caf\u00e9");
        String decomposed = hasher.hash(projectId, "cafe\u0301");

        assertThat(composed).isNotEqualTo(decomposed);
        assertThat(hasher.hash(projectId, "caf\u00e9")).isEqualTo(composed);
    }
}
