package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.assistant.contract.AssistantSafePathPolicy;
import com.svedentsov.qa.orchestration.runtime.source.SourceAccessScope;
import com.svedentsov.qa.web.application.storage.ArtifactWriteResult;
import com.svedentsov.qa.web.application.storage.LocalArtifactStorage;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SourceArtifactExtractionServiceTest {

    @TempDir
    Path root;

    private LocalArtifactStorage storage;
    private SourceArtifactExtractionService service;

    @BeforeEach
    void setUp() {
        FileManagerProperties properties = new FileManagerProperties();
        properties.setUploadDir(root.toString());
        storage = new LocalArtifactStorage(properties, new AssistantSafePathPolicy());
        storage.initialize();
        service = new SourceArtifactExtractionService(
                storage,
                new ContentExtractionService((path, mimeType) -> {
                    throw new AssertionError("Plain text must not be sent to the document parser");
                })
        );
    }

    @Test
    void extractsThroughCanonicalArtifactUriAndVerifiesRawBytes() {
        ArtifactWriteResult written = storage.createUtf8(
                storage.allocate("legacy uri файл.txt"),
                "exact legacy content",
                1_000
        ).block();
        assertThat(written).isNotNull();

        StepVerifier.create(service.extract(item(written)))
                .assertNext(result -> {
                    assertThat(result.content()).isEqualTo("exact legacy content");
                    assertThat(result.byteCount()).isEqualTo(20);
                    assertThat(result.parserId()).isEqualTo(SourceArtifactExtractionService.PARSER_ID);
                })
                .verifyComplete();
    }

    @Test
    void tamperedOrEmptyRawArtifactFailsExtractionClosed() throws Exception {
        ArtifactWriteResult tampered = storage.createUtf8(
                storage.allocate("tampered.txt"), "original", 100
        ).block();
        assertThat(tampered).isNotNull();
        Files.writeString(
                Path.of(java.net.URI.create(tampered.storageUri())),
                "modified",
                StandardCharsets.UTF_8
        );

        StepVerifier.create(service.extract(item(tampered)))
                .expectError(SourceIngestionPermanentException.class)
                .verify();

        ArtifactWriteResult empty = storage.createUtf8(
                storage.allocate("empty.txt"), "", 100
        ).block();
        assertThat(empty).isNotNull();
        StepVerifier.create(service.extract(item(empty)))
                .expectError(SourceIngestionPermanentException.class)
                .verify();
    }

    @Test
    void foreignStorageSchemeNeverFallsThroughToFilesystemPathParsing() {
        ArtifactWriteResult shape = new ArtifactWriteResult(
                storage.allocate("shape.txt"),
                "file:///shape.txt",
                1,
                "a".repeat(64)
        );
        SourceIngestionWorkItem item = new SourceIngestionWorkItem(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "shape.txt", "owner", null, null, null, SourceAccessScope.OWNER,
                shape.sha256(), "s3://foreign-bucket/shape.txt", "text/plain", shape.byteSize()
        );

        StepVerifier.create(service.extract(item))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(SourceIngestionPermanentException.class)
                        .hasMessageContaining("ArtifactStorage boundary"))
                .verify();
    }

    private SourceIngestionWorkItem item(ArtifactWriteResult written) {
        return new SourceIngestionWorkItem(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "legacy.txt", "owner", null, null, null, SourceAccessScope.OWNER,
                written.sha256(), written.storageUri(), "text/plain", written.byteSize()
        );
    }
}
