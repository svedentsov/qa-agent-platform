package com.svedentsov.qa.orchestration.runtime.source.ingestion.upload;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileSourceUploadRegistrationTest {

    @Test
    void acceptsVerifiedImmutableArtifactMetadata() {
        FileSourceUploadRegistration registration = registration(
                "file:///uploads/immutable-guide.txt",
                "a".repeat(64),
                42
        );

        assertThat(registration.storageUri()).startsWith("file:");
        assertThat(registration.contentHash()).hasSize(64);
        assertThat(registration.contentSizeBytes()).isEqualTo(42);
    }

    @Test
    void rejectsFakeHashNegativeSizeAndMutablePathWithoutUriScheme() {
        assertThatThrownBy(() -> registration("uploads/guide.txt", "a".repeat(64), 42))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("scheme");
        assertThatThrownBy(() -> registration("file:///uploads/guide.txt", "not-a-hash", 42))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("SHA-256");
        assertThatThrownBy(() -> registration("file:///uploads/guide.txt", "a".repeat(64), -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("non-negative");
    }

    private FileSourceUploadRegistration registration(String storageUri, String hash, long size) {
        return new FileSourceUploadRegistration(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "owner-a",
                "guide.txt",
                "text/plain",
                null,
                null,
                storageUri,
                size,
                hash,
                Instant.parse("2026-07-10T00:00:00Z")
        );
    }
}
