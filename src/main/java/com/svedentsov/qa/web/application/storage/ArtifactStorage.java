package com.svedentsov.qa.web.application.storage;

import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * Storage boundary for uploaded artifacts. A new immutable source version must use a newly
 * allocated locator and {@link #create}; {@link #replace} exists only for the legacy mutable
 * {@code FileMetadata} contract.
 */
public interface ArtifactStorage {

    void initialize();

    String allocate(String relativeKey);

    Mono<ArtifactWriteResult> create(
            String storageLocation,
            Publisher<DataBuffer> content,
            long maxBytes
    );

    Mono<ArtifactWriteResult> replace(
            String storageLocation,
            Publisher<DataBuffer> content,
            long maxBytes
    );

    /** Copies an authorized legacy object into a newly allocated immutable locator. */
    Mono<ArtifactWriteResult> snapshot(
            String sourceStorageLocation,
            String destinationStorageLocation,
            long maxBytes
    );

    default Mono<ArtifactWriteResult> replaceUtf8(
            String storageLocation,
            String content,
            long maxBytes
    ) {
        byte[] bytes = content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8);
        return Mono.defer(() -> replace(
                storageLocation,
                Mono.just(DefaultDataBufferFactory.sharedInstance.wrap(bytes)),
                maxBytes
        ));
    }

    default Mono<ArtifactWriteResult> createUtf8(
            String storageLocation,
            String content,
            long maxBytes
    ) {
        byte[] bytes = content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8);
        return Mono.defer(() -> create(
                storageLocation,
                Mono.just(DefaultDataBufferFactory.sharedInstance.wrap(bytes)),
                maxBytes
        ));
    }

    <T> Mono<T> read(String storageLocation, ArtifactReader<T> reader);

    /**
     * Reads an immutable internal URI previously returned by {@link ArtifactWriteResult#storageUri()}.
     * Implementations must validate the URI scheme and re-apply their normal storage-boundary and
     * symbolic-link checks after URI resolution. A URI must never be treated as a filesystem path
     * string implicitly.
     */
    <T> Mono<T> readUri(String storageUri, ArtifactReader<T> reader);

    Mono<Void> delete(String storageLocation);

    @FunctionalInterface
    interface ArtifactReader<T> {
        T read(Path localPath) throws Exception;
    }
}
