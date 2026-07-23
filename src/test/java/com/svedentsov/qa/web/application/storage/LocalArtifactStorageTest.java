package com.svedentsov.qa.web.application.storage;

import com.svedentsov.qa.assistant.contract.AssistantSafePathPolicy;
import com.svedentsov.qa.shared.exception.PayloadTooLargeException;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalArtifactStorageTest {

    @TempDir
    private Path tempDir;

    private LocalArtifactStorage storage;

    @BeforeEach
    void setUp() {
        FileManagerProperties properties = new FileManagerProperties();
        properties.setUploadDir(tempDir.toString());
        storage = new LocalArtifactStorage(properties, new AssistantSafePathPolicy());
        storage.initialize();
    }

    @Test
    void streamsUnderLimitAndReturnsActualSizeAndSha256() throws Exception {
        byte[] content = "streamed-content-with-several-buffers".getBytes(StandardCharsets.UTF_8);
        String location = storage.allocate("source-v1.txt");
        String expectedHash = sha256(content);

        StepVerifier.create(storage.create(location, buffers(content, 5), 100))
                .assertNext(result -> {
                    assertThat(result.storageLocation()).isEqualTo(location);
                    assertThat(result.storageUri()).isEqualTo(Path.of(location).toUri().toASCIIString());
                    assertThat(result.byteSize()).isEqualTo(content.length);
                    assertThat(result.sha256()).isEqualTo(expectedHash);
                })
                .verifyComplete();

        assertThat(Files.readAllBytes(Path.of(location))).isEqualTo(content);
        assertNoTemporaryArtifacts();
    }

    @Test
    void oversizedCreateDeletesPartialAndDoesNotPublishDestination() throws Exception {
        String location = storage.allocate("oversized.txt");

        StepVerifier.create(storage.create(
                        location,
                        buffers("0123456789".getBytes(StandardCharsets.UTF_8), 3),
                        5
                ))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(PayloadTooLargeException.class)
                        .hasMessage("Размер файла превышает допустимый лимит."))
                .verify();

        assertThat(Files.exists(Path.of(location))).isFalse();
        assertNoTemporaryArtifacts();
    }

    @Test
    void enforcesInclusiveByteLimitAtLimitMinusOneLimitAndLimitPlusOne() throws Exception {
        int limit = 64;
        byte[] belowLimit = contentWithExactTail(limit - 1, "W5-LIMIT-MINUS-ONE");
        byte[] atLimit = contentWithExactTail(limit, "W5-LIMIT-EXACT");
        byte[] aboveLimit = contentWithExactTail(limit + 1, "W5-LIMIT-PLUS-ONE");
        String belowLocation = storage.allocate("limit-minus-one.txt");
        String exactLocation = storage.allocate("limit-exact.txt");
        String aboveLocation = storage.allocate("limit-plus-one.txt");

        StepVerifier.create(storage.create(belowLocation, buffers(belowLimit, 11), limit))
                .assertNext(result -> assertThat(result.byteSize()).isEqualTo(limit - 1))
                .verifyComplete();
        StepVerifier.create(storage.create(exactLocation, buffers(atLimit, 11), limit))
                .assertNext(result -> assertThat(result.byteSize()).isEqualTo(limit))
                .verifyComplete();
        StepVerifier.create(storage.create(aboveLocation, buffers(aboveLimit, 11), limit))
                .expectError(PayloadTooLargeException.class)
                .verify();

        assertThat(Files.readAllBytes(Path.of(belowLocation))).isEqualTo(belowLimit);
        assertThat(Files.readAllBytes(Path.of(exactLocation))).isEqualTo(atLimit);
        assertThat(Files.exists(Path.of(aboveLocation))).isFalse();
        assertNoTemporaryArtifacts();
    }

    @Test
    void oversizedLegacyReplacePreservesOldContentAndDeletesPartial() throws Exception {
        Path destination = Path.of(storage.allocate("existing.txt"));
        Files.writeString(destination, "old-content", StandardCharsets.UTF_8);

        StepVerifier.create(storage.replace(
                        destination.toString(),
                        buffers("new-content-that-is-too-large".getBytes(StandardCharsets.UTF_8), 4),
                        8
                ))
                .expectError(PayloadTooLargeException.class)
                .verify();

        assertThat(Files.readString(destination, StandardCharsets.UTF_8)).isEqualTo("old-content");
        assertNoTemporaryArtifacts();
    }

    @Test
    void immutableCreateNeverOverwritesExistingLocator() throws Exception {
        Path destination = Path.of(storage.allocate("immutable-version.txt"));
        Files.writeString(destination, "version-one", StandardCharsets.UTF_8);

        StepVerifier.create(storage.create(
                        destination.toString(),
                        buffers("version-two".getBytes(StandardCharsets.UTF_8), 4),
                        100
                ))
                .expectError(FileAlreadyExistsException.class)
                .verify();

        assertThat(Files.readString(destination, StandardCharsets.UTF_8)).isEqualTo("version-one");
        assertNoTemporaryArtifacts();
    }

    @Test
    void snapshotCopiesAuthorizedRawBytesIntoImmutableLocatorWithActualDigest() throws Exception {
        byte[] content = "legacy-raw-snapshot".getBytes(StandardCharsets.UTF_8);
        String source = storage.allocate("legacy-source.txt");
        String destination = storage.allocate("immutable-snapshot.bin");
        String expectedHash = sha256(content);
        Files.write(Path.of(source), content);

        StepVerifier.create(storage.snapshot(source, destination, 100))
                .assertNext(result -> {
                    assertThat(result.storageLocation()).isEqualTo(destination);
                    assertThat(result.byteSize()).isEqualTo(content.length);
                    assertThat(result.sha256()).isEqualTo(expectedHash);
                })
                .verifyComplete();

        Files.writeString(Path.of(source), "changed", StandardCharsets.UTF_8);
        assertThat(Files.readAllBytes(Path.of(destination))).isEqualTo(content);
        assertNoTemporaryArtifacts();
    }

    @Test
    void rejectsAllocatedOrPersistedPathsOutsideRoot() {
        assertThatThrownBy(() -> storage.allocate("../escape.txt"))
                .isInstanceOf(IllegalArgumentException.class);

        Path outside = tempDir.getParent().resolve("outside.txt");
        StepVerifier.create(storage.read(outside.toString(), Files::readString))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("за пределы каталога загрузок"))
                .verify();
    }

    @Test
    void readsTheCanonicalUriReturnedByCreateAcrossPlatformPathFormats() {
        String location = storage.allocate("uri round trip юникод.txt");

        StepVerifier.create(storage.createUtf8(location, "canonical-uri-content", 100)
                        .flatMap(result -> storage.readUri(
                                result.storageUri(),
                                path -> Files.readString(path, StandardCharsets.UTF_8)
                        )))
                .expectNext("canonical-uri-content")
                .verifyComplete();
    }

    @Test
    void readUriRejectsForeignSchemesAndFileUrisOutsideTheConfiguredRoot() {
        StepVerifier.create(storage.readUri("https://example.test/private.txt", Files::readString))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("file URI"))
                .verify();

        Path outside = tempDir.getParent().resolve("uri-outside.txt").toAbsolutePath().normalize();
        StepVerifier.create(storage.readUri(outside.toUri().toASCIIString(), Files::readString))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("за пределы каталога загрузок"))
                .verify();
    }

    private Flux<DataBuffer> buffers(byte[] content, int chunkSize) {
        return Flux.defer(() -> {
            DefaultDataBufferFactory factory = DefaultDataBufferFactory.sharedInstance;
            int chunks = (content.length + chunkSize - 1) / chunkSize;
            return Flux.range(0, chunks)
                    .map(index -> {
                        int start = index * chunkSize;
                        int end = Math.min(content.length, start + chunkSize);
                        return factory.wrap(Arrays.copyOfRange(content, start, end));
                    });
        });
    }

    private byte[] contentWithExactTail(int byteSize, String tail) {
        byte[] content = new byte[byteSize];
        Arrays.fill(content, (byte) 'x');
        byte[] tailBytes = tail.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(tailBytes, 0, content, content.length - tailBytes.length, tailBytes.length);
        return content;
    }

    private String sha256(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }

    private void assertNoTemporaryArtifacts() throws Exception {
        try (var files = Files.list(tempDir)) {
            assertThat(files.map(path -> path.getFileName().toString()))
                    .noneMatch(name -> name.startsWith(".artifact-upload-") && name.endsWith(".tmp"));
        }
    }
}
