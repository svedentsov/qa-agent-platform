package com.svedentsov.qa.web.application.storage;

import com.svedentsov.qa.assistant.contract.AssistantSafePathPolicy;
import com.svedentsov.qa.shared.exception.PayloadTooLargeException;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.file.Files;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

@Component
@Slf4j
@RequiredArgsConstructor
public class LocalArtifactStorage implements ArtifactStorage {

    private final FileManagerProperties properties;
    private final AssistantSafePathPolicy safePathValidator;

    private volatile Path rootLocation;
    private volatile Path realRootLocation;

    @Override
    @PostConstruct
    public synchronized void initialize() {
        try {
            Path configuredRoot = Paths.get(properties.getUploadDir()).toAbsolutePath().normalize();
            Files.createDirectories(configuredRoot);
            rootLocation = configuredRoot;
            realRootLocation = configuredRoot.toRealPath();
            log.info("Директория ArtifactStorage инициализирована: {}", rootLocation);
        } catch (IOException error) {
            throw new IllegalStateException("Could not initialize artifact storage location", error);
        }
    }

    @Override
    public String allocate(String relativeKey) {
        ensureInitialized();
        AssistantSafePathPolicy.SafePathDecision decision =
                safePathValidator.resolveUnderRoot(rootLocation, relativeKey, "artifactStorageKey");
        decision.requireAccepted();
        return Path.of(decision.normalized()).toAbsolutePath().normalize().toString();
    }

    @Override
    public Mono<ArtifactWriteResult> create(
            String storageLocation,
            Publisher<DataBuffer> content,
            long maxBytes
    ) {
        return writeAtomically(storageLocation, content, maxBytes, false);
    }

    @Override
    public Mono<ArtifactWriteResult> replace(
            String storageLocation,
            Publisher<DataBuffer> content,
            long maxBytes
    ) {
        return writeAtomically(storageLocation, content, maxBytes, true);
    }

    @Override
    public Mono<ArtifactWriteResult> snapshot(
            String sourceStorageLocation,
            String destinationStorageLocation,
            long maxBytes
    ) {
        return Mono.defer(() -> {
            Path source = requireStoredPathUnderRoot(sourceStorageLocation);
            if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) {
                return Mono.error(new java.nio.file.NoSuchFileException(source.toString()));
            }
            rejectSymbolicLink(source);
            Flux<DataBuffer> content = DataBufferUtils.read(
                    source,
                    DefaultDataBufferFactory.sharedInstance,
                    64 * 1024,
                    StandardOpenOption.READ,
                    LinkOption.NOFOLLOW_LINKS
            );
            return writeAtomically(destinationStorageLocation, content, maxBytes, false);
        });
    }

    @Override
    public <T> Mono<T> read(String storageLocation, ArtifactReader<T> reader) {
        Objects.requireNonNull(reader, "reader");
        return Mono.defer(() -> readStoredPath(requireStoredPathUnderRoot(storageLocation), reader));
    }

    @Override
    public <T> Mono<T> readUri(String storageUri, ArtifactReader<T> reader) {
        Objects.requireNonNull(reader, "reader");
        return Mono.defer(() -> {
            Path resolved = resolveFileStorageUri(storageUri);
            return readStoredPath(requireStoredPathUnderRoot(resolved.toString()), reader);
        });
    }

    private <T> Mono<T> readStoredPath(Path storedPath, ArtifactReader<T> reader) {
        return Mono.fromCallable(() -> {
                    if (!Files.exists(storedPath, LinkOption.NOFOLLOW_LINKS)) {
                        throw new java.nio.file.NoSuchFileException(storedPath.toString());
                    }
                    rejectSymbolicLink(storedPath);
                    return reader.read(storedPath);
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    private Path resolveFileStorageUri(String storageUri) {
        if (storageUri == null || storageUri.isBlank()) {
            throw new IllegalArgumentException("URI сохраненного файла не задан");
        }
        final URI uri;
        try {
            uri = new URI(storageUri.trim());
        } catch (URISyntaxException error) {
            throw new IllegalArgumentException("Некорректный URI сохраненного файла", error);
        }
        if (!"file".equalsIgnoreCase(uri.getScheme())
                || uri.isOpaque()
                || uri.getQuery() != null
                || uri.getFragment() != null
                || uri.getUserInfo() != null
                || uri.getPort() != -1
                || uri.getHost() != null) {
            throw new IllegalArgumentException("ArtifactStorage поддерживает только локальные canonical file URI");
        }
        try {
            return Path.of(uri).toAbsolutePath().normalize();
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("URI сохраненного файла нельзя преобразовать в локальный путь", error);
        }
    }

    @Override
    public Mono<Void> delete(String storageLocation) {
        return Mono.fromRunnable(() -> {
                    Path storedPath = requireStoredPathUnderRoot(storageLocation);
                    try {
                        rejectSymbolicLink(storedPath);
                        Files.deleteIfExists(storedPath);
                    } catch (IOException error) {
                        throw new IllegalStateException("Could not delete stored artifact", error);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic())
                .then();
    }

    private Mono<ArtifactWriteResult> writeAtomically(
            String storageLocation,
            Publisher<DataBuffer> content,
            long maxBytes,
            boolean replaceExisting
    ) {
        if (maxBytes <= 0) {
            return Mono.error(new IllegalArgumentException("maxBytes must be greater than zero"));
        }

        return Mono.defer(() -> {
            Path destination = requireStoredPathUnderRoot(storageLocation);
            Objects.requireNonNull(content, "content");
            AtomicLong byteCount = new AtomicLong();
            MessageDigest digest = sha256Digest();

            Flux<DataBuffer> limitedContent = Flux.from(content)
                    .handle((buffer, sink) -> {
                        int readableBytes = buffer.readableByteCount();
                        long written = byteCount.get();
                        if (readableBytes > maxBytes - written) {
                            DataBufferUtils.release(buffer);
                            sink.error(new PayloadTooLargeException(maxBytes));
                            return;
                        }

                        updateDigest(digest, buffer);
                        byteCount.addAndGet(readableBytes);
                        sink.next(buffer);
                    })
                    .cast(DataBuffer.class)
                    .doOnDiscard(DataBuffer.class, DataBufferUtils::release);

            return Mono.usingWhen(
                    createTemporaryFile(destination),
                    temporaryFile -> writeTemporaryFile(temporaryFile, limitedContent)
                            .then(commitTemporaryFile(
                                    temporaryFile,
                                    destination,
                                    replaceExisting,
                                    byteCount,
                                    digest
                            )),
                    this::deleteTemporaryFile,
                    (temporaryFile, error) -> deleteTemporaryFile(temporaryFile),
                    this::deleteTemporaryFile
            );
        });
    }

    private Mono<Void> writeTemporaryFile(Path temporaryFile, Flux<DataBuffer> content) {
        return Mono.usingWhen(
                Mono.fromCallable(() -> AsynchronousFileChannel.open(
                                temporaryFile,
                                StandardOpenOption.WRITE,
                                StandardOpenOption.TRUNCATE_EXISTING
                        ))
                        .subscribeOn(Schedulers.boundedElastic()),
                channel -> DataBufferUtils.write(content, channel)
                        .doOnNext(DataBufferUtils::release)
                        .doOnDiscard(DataBuffer.class, DataBufferUtils::release)
                        .then(),
                this::closeChannel,
                (channel, error) -> closeChannel(channel),
                this::closeChannel
        );
    }

    private Mono<Void> closeChannel(AsynchronousFileChannel channel) {
        return Mono.fromRunnable(() -> {
                    try {
                        channel.close();
                    } catch (IOException error) {
                        throw new IllegalStateException("Could not close artifact write channel", error);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic())
                .then();
    }

    private Mono<Path> createTemporaryFile(Path destination) {
        return Mono.fromCallable(() -> {
                    Path parent = destination.getParent();
                    if (parent == null) {
                        throw new IllegalArgumentException("Artifact destination has no parent directory");
                    }
                    verifyRealParentUnderRoot(parent);
                    rejectSymbolicLink(destination);
                    return Files.createTempFile(parent, ".artifact-upload-", ".tmp");
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    private Mono<ArtifactWriteResult> commitTemporaryFile(
            Path temporaryFile,
            Path destination,
            boolean replaceExisting,
            AtomicLong byteCount,
            MessageDigest digest
    ) {
        return Mono.fromCallable(() -> {
                    if (replaceExisting) {
                        Files.move(
                                temporaryFile,
                                destination,
                                StandardCopyOption.ATOMIC_MOVE,
                                StandardCopyOption.REPLACE_EXISTING
                        );
                    } else {
                        publishNewArtifact(temporaryFile, destination);
                    }
                    return new ArtifactWriteResult(
                            destination.toString(),
                            destination.toUri().toASCIIString(),
                            byteCount.get(),
                            HexFormat.of().formatHex(digest.digest())
                    );
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    private void publishNewArtifact(Path temporaryFile, Path destination) throws IOException {
        try {
            // A hard link publishes the fully written inode atomically and CREATE_NEW-style.
            Files.createLink(destination, temporaryFile);
            try {
                Files.deleteIfExists(temporaryFile);
            } catch (IOException cleanupError) {
                log.warn("Новый artifact опубликован, но временную hard-link запись не удалось удалить", cleanupError);
            }
        } catch (FileAlreadyExistsException error) {
            throw error;
        } catch (UnsupportedOperationException | IOException hardLinkError) {
            try {
                // Safe fallback for filesystems without hard links. No REPLACE_EXISTING means an
                // immutable version locator can never be overwritten; the temp remains on failure.
                Files.move(temporaryFile, destination);
            } catch (IOException moveError) {
                moveError.addSuppressed(hardLinkError);
                throw moveError;
            }
        }
    }

    private Mono<Void> deleteTemporaryFile(Path temporaryFile) {
        return Mono.fromRunnable(() -> {
                    try {
                        Files.deleteIfExists(temporaryFile);
                    } catch (IOException error) {
                        log.warn("Не удалось удалить временный artifact {}", temporaryFile.getFileName(), error);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic())
                .then();
    }

    private Path requireStoredPathUnderRoot(String storageLocation) {
        ensureInitialized();
        if (storageLocation == null || storageLocation.isBlank()) {
            throw new IllegalArgumentException("Путь сохраненного файла не задан");
        }
        Path candidate = Paths.get(storageLocation).toAbsolutePath().normalize();
        if (!candidate.startsWith(rootLocation)) {
            throw new IllegalArgumentException("Сохраненный путь файла выходит за пределы каталога загрузок");
        }
        verifyRealParentUnderRoot(candidate.getParent());
        return candidate;
    }

    private void verifyRealParentUnderRoot(Path parent) {
        if (parent == null) {
            throw new IllegalArgumentException("Сохраненный путь файла выходит за пределы каталога загрузок");
        }
        try {
            Path realParent = parent.toRealPath();
            if (!realParent.startsWith(realRootLocation)) {
                throw new IllegalArgumentException("Сохраненный путь файла выходит за пределы каталога загрузок");
            }
        } catch (IOException error) {
            throw new IllegalArgumentException("Родительский каталог сохраненного файла недоступен", error);
        }
    }

    private void rejectSymbolicLink(Path path) {
        if (path != null && Files.isSymbolicLink(path)) {
            throw new IllegalArgumentException("Символические ссылки запрещены для сохраненных файлов");
        }
    }

    private void ensureInitialized() {
        if (rootLocation == null || realRootLocation == null) {
            initialize();
        }
    }

    private MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 digest is unavailable", error);
        }
    }

    private void updateDigest(MessageDigest digest, DataBuffer buffer) {
        try (DataBuffer.ByteBufferIterator byteBuffers = buffer.readableByteBuffers()) {
            byteBuffers.forEachRemaining(bytes -> digest.update(bytes.asReadOnlyBuffer()));
        }
    }
}
