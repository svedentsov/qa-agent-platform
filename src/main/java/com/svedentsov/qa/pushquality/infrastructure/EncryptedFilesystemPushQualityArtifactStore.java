package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.*;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.shared.exception.PayloadTooLargeException;
import org.reactivestreams.Publisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

/**
 * Dedicated non-RAG AES-256-GCM storage for source CSV files.
 */
@Component
public final class EncryptedFilesystemPushQualityArtifactStore implements PushArtifactStorePort {

    private static final byte[] MAGIC = {'P', 'Q', 'G', 'A', 1};
    private static final byte[] NORMALIZED_PAYLOAD_MAGIC = {
        'P', 'Q', 'N', 'R', 2
    };
    private static final int IV_BYTES = 12;
    private static final int COPY_BUFFER_BYTES = 64 * 1024;
    private static final String SOURCE_CLASS = "SOURCE_CSV_V1";
    private static final String NORMALIZED_CLASS = "NORMALIZED_ROW_V2";
    private static final String GOLDEN_SOURCE_CLASS = "GOLDEN_SOURCE_V1";
    private static final String EXPORT_CLASS = "GENERATED_EXPORT_V1";
    private static final int MAX_EPHEMERAL_SCAVENGE = 500;

    private final PushQualityStorageProperties properties;
    private final ArtifactFileDeleter artifactFileDeleter;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public EncryptedFilesystemPushQualityArtifactStore(
        PushQualityStorageProperties properties
    ) {
        this(properties, Files::deleteIfExists);
    }

    EncryptedFilesystemPushQualityArtifactStore(
        PushQualityStorageProperties properties,
        ArtifactFileDeleter artifactFileDeleter
    ) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.artifactFileDeleter = Objects.requireNonNull(
            artifactFileDeleter,
            "artifactFileDeleter"
        );
    }

    @Override
    public Mono<StoredArtifact> storeSource(
        UUID projectId,
        UUID runId,
        Publisher<DataBuffer> content
    ) {
        Objects.requireNonNull(content, "content");
        return Mono.usingWhen(
            Mono.fromCallable(() -> openSink(projectId, runId))
                .subscribeOn(Schedulers.boundedElastic()),
            sink -> Flux.from(content)
                .concatMap(buffer -> Mono.fromRunnable(() -> sink.write(buffer))
                    .subscribeOn(Schedulers.boundedElastic()), 1)
                .then(Mono.fromCallable(sink::finish)
                    .subscribeOn(Schedulers.boundedElastic())),
            sink -> Mono.fromRunnable(sink::closeQuietly)
                .subscribeOn(Schedulers.boundedElastic()),
            (sink, ignored) -> Mono.fromRunnable(sink::abort)
                .subscribeOn(Schedulers.boundedElastic()),
            sink -> Mono.fromRunnable(sink::abort)
                .subscribeOn(Schedulers.boundedElastic())
        );
    }

    @Override
    public <T> Mono<T> readSource(
        UUID projectId,
        UUID runId,
        ArtifactReader<T> reader
    ) {
        Objects.requireNonNull(reader, "reader");
        return Mono.fromCallable(() -> readBlocking(projectId, runId, reader))
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Flux<DataBuffer> streamSource(
        UUID projectId,
        UUID runId,
        DataBufferFactory buffers
    ) {
        Objects.requireNonNull(buffers, "buffers");
        return DataBufferUtils.readInputStream(
                () -> openSourcePlaintext(projectId, runId),
                buffers,
                COPY_BUFFER_BYTES
            )
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<Void> deleteSource(UUID projectId, UUID runId) {
        return Mono.fromRunnable(() -> {
                try {
                    Files.deleteIfExists(resolveSource(projectId, runId));
                } catch (Exception exception) {
                    throw new IllegalStateException("Push Quality artifact cleanup failed", exception);
                }
            })
            .subscribeOn(Schedulers.boundedElastic())
            .then();
    }

    @Override
    public Mono<StoredArtifact> cloneSource(
        UUID projectId,
        UUID sourceRunId,
        UUID targetRunId
    ) {
        if (Objects.equals(sourceRunId, targetRunId)) {
            return Mono.error(new IllegalArgumentException(
                "Source and target Push Quality runs must differ"
            ));
        }
        return Mono.fromCallable(() -> {
                byte[] plaintext = readBlocking(
                    projectId,
                    sourceRunId,
                    InputStream::readAllBytes
                );
                EncryptedSink sink = openSink(projectId, targetRunId);
                try {
                    sink.write(
                        new DefaultDataBufferFactory()
                            .wrap(plaintext)
                    );
                    return sink.finish();
                } catch (Exception error) {
                    sink.abort();
                    throw error;
                }
            })
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<StoredArtifact> storeNormalizedRow(
        UUID projectId,
        UUID runId,
        UUID rowId,
        NormalizedContent content
    ) {
        Objects.requireNonNull(content, "content");
        return Mono.fromCallable(() -> storeNormalizedBlocking(
                projectId,
                runId,
                rowId,
                content
            ))
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<StoredArtifact> stageNormalizedRow(
        UUID projectId,
        UUID runId,
        UUID leaseToken,
        UUID rowId,
        NormalizedContent content
    ) {
        Objects.requireNonNull(content, "content");
        return Mono.fromCallable(() -> storeNormalizedBlockingAt(
                projectId,
                runId,
                rowId,
                content,
                resolveNormalizedStaging(
                    projectId,
                    runId,
                    leaseToken,
                    rowId
                )
            ))
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<Set<UUID>> promoteStagedNormalizedRows(
        UUID projectId,
        UUID runId,
        UUID leaseToken,
        List<UUID> rowIds
    ) {
        return Mono.fromCallable(() -> promoteStagedNormalizedRowsBlocking(
                projectId,
                runId,
                leaseToken,
                boundedRowIds(rowIds)
            ))
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<Void> deleteNormalizedRows(
        UUID projectId,
        UUID runId,
        List<UUID> rowIds
    ) {
        return Mono.fromRunnable(() -> {
                try {
                    for (UUID rowId : boundedRowIds(rowIds)) {
                        Files.deleteIfExists(resolveNormalized(
                            projectId,
                            runId,
                            rowId
                        ));
                    }
                } catch (Exception exception) {
                    throw new IllegalStateException(
                        "Push Quality normalized artifact cleanup failed",
                        exception
                    );
                }
            })
            .subscribeOn(Schedulers.boundedElastic())
            .then();
    }

    @Override
    public Mono<Void> deleteStagedNormalizedRows(
        UUID projectId,
        UUID runId,
        UUID leaseToken,
        List<UUID> rowIds
    ) {
        return Mono.fromRunnable(() -> {
                try {
                    for (UUID rowId : boundedRowIds(rowIds)) {
                        Files.deleteIfExists(resolveNormalizedStaging(
                            projectId,
                            runId,
                            leaseToken,
                            rowId
                        ));
                    }
                    deleteEmptyStagingDirectories(
                        projectId,
                        runId,
                        leaseToken
                    );
                } catch (Exception exception) {
                    throw new IllegalStateException(
                        "Push Quality staged artifact cleanup failed",
                        exception
                    );
                }
            })
            .subscribeOn(Schedulers.boundedElastic())
            .then();
    }

    @Override
    public Mono<ArtifactCleanupPage> deleteNormalizedArtifactPage(
        ArtifactRunCoordinate run,
        int limit,
        DatabaseCleanupConfirmation confirmation
    ) {
        return Mono.fromCallable(() -> {
                requireConfirmation(confirmation);
                return deleteNormalizedArtifactPageBlocking(
                    Objects.requireNonNull(run, "run"),
                    cleanupLimit(limit)
                );
            })
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<ArtifactCleanupPage> deleteRunStaging(
        StagedLeaseCoordinate lease,
        int limit,
        DatabaseCleanupConfirmation confirmation
    ) {
        return Mono.fromCallable(() -> {
                requireConfirmation(confirmation);
                return deleteRunStagingBlocking(
                    Objects.requireNonNull(lease, "lease"),
                    cleanupLimit(limit)
                );
            })
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<Void> deleteSourceArtifact(
        ArtifactRunCoordinate run,
        SourceArtifactKind kind,
        DatabaseCleanupConfirmation confirmation
    ) {
        return Mono.fromRunnable(() -> {
                requireConfirmation(confirmation);
                try {
                    deleteSourceArtifactBlocking(
                        Objects.requireNonNull(run, "run"),
                        Objects.requireNonNull(kind, "kind")
                    );
                } catch (Exception exception) {
                    throw new IllegalStateException(
                        "Push Quality source artifact cleanup failed",
                        exception
                    );
                }
            })
            .subscribeOn(Schedulers.boundedElastic())
            .then();
    }

    @Override
    public Mono<List<ArtifactOrphanCandidate>> findOrphanCandidates(
        ArtifactOrphanCutoff cutoff
    ) {
        return Mono.fromCallable(() -> findOrphanCandidatesBlocking(
                Objects.requireNonNull(cutoff, "cutoff")
            ))
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<Boolean> deleteEmptyRunDirectories(
        ArtifactRunCoordinate run,
        DatabaseCleanupConfirmation confirmation
    ) {
        return Mono.fromCallable(() -> {
                requireConfirmation(confirmation);
                return deleteEmptyRunDirectoriesBlocking(
                    Objects.requireNonNull(run, "run")
                );
            })
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<NormalizedContent> readNormalizedRow(
        UUID projectId,
        UUID runId,
        UUID rowId
    ) {
        return Mono.fromCallable(() -> readNormalizedBlocking(projectId, runId, rowId))
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<NormalizedContent> readContentRevision(
        UUID projectId,
        UUID runId,
        String encryptedArtifactLocator
    ) {
        UUID artifactId = normalizedArtifactId(
            projectId,
            runId,
            encryptedArtifactLocator
        );
        return readNormalizedRow(projectId, runId, artifactId);
    }

    @Override
    public Mono<StoredArtifact> storeGoldenSource(
        UUID projectId,
        UUID programId,
        UUID sourceItemId,
        NormalizedContent content
    ) {
        Objects.requireNonNull(content, "content");
        return Mono.fromCallable(() -> storeGoldenSourceBlocking(
                projectId, programId, sourceItemId, content
            ))
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<NormalizedContent> readGoldenSource(
        UUID projectId,
        UUID programId,
        UUID sourceItemId,
        String encryptedArtifactLocator
    ) {
        String expected = goldenSourceLocator(
            projectId, programId, sourceItemId
        );
        if (!expected.equals(encryptedArtifactLocator)) {
            return Mono.error(new IllegalArgumentException(
                "Golden source locator does not match its project/program/item"
            ));
        }
        return Mono.fromCallable(() -> readGoldenSourceBlocking(
                projectId, programId, sourceItemId
            ))
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<Void> deleteGoldenSource(
        UUID projectId,
        UUID programId,
        UUID sourceItemId
    ) {
        return Mono.fromRunnable(() -> {
                try {
                    Files.deleteIfExists(resolveGoldenSource(
                        projectId, programId, sourceItemId
                    ));
                } catch (Exception exception) {
                    throw new IllegalStateException(
                        "Golden source artifact cleanup failed", exception
                    );
                }
            })
            .subscribeOn(Schedulers.boundedElastic())
            .then();
    }

    @Override
    public Mono<StoredArtifact> writeExport(
        UUID projectId,
        UUID runId,
        UUID exportId,
        ArtifactWriter writer
    ) {
        Objects.requireNonNull(writer, "writer");
        return Mono.fromCallable(() -> writeExportBlocking(
                projectId,
                runId,
                exportId,
                writer
            ))
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<StoredArtifact> writeExportReactive(
        UUID projectId,
        UUID runId,
        UUID exportId,
        ReactiveArtifactWriter writer
    ) {
        Objects.requireNonNull(writer, "writer");
        return Mono.defer(() -> {
            try {
                return writeGeneratedArtifactReactive(
                    projectId,
                    runId,
                    exportId,
                    writer,
                    resolveExport(projectId, runId, exportId),
                    "pushquality://projects/" + projectId + "/runs/"
                        + runId + "/exports/" + exportId
                );
            } catch (Exception error) {
                return Mono.error(error);
            }
        });
    }

    @Override
    public Flux<DataBuffer> streamExport(
        UUID projectId,
        UUID runId,
        UUID exportId,
        DataBufferFactory buffers
    ) {
        Objects.requireNonNull(buffers, "buffers");
        return DataBufferUtils.readInputStream(
                () -> openExportPlaintext(projectId, runId, exportId),
                buffers,
                COPY_BUFFER_BYTES
            )
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<Void> deleteExport(UUID projectId, UUID runId, UUID exportId) {
        return Mono.fromRunnable(() -> {
                try {
                    Path export = resolveExport(projectId, runId, exportId);
                    Files.deleteIfExists(export);
                    deleteExportPartials(export);
                } catch (Exception exception) {
                    throw new IllegalStateException(
                        "Push Quality export cleanup failed",
                        exception
                    );
                }
            })
            .subscribeOn(Schedulers.boundedElastic())
            .then();
    }

    @Override
    public Mono<StoredArtifact> writeEphemeralExport(
        UUID projectId,
        UUID runId,
        UUID spoolId,
        ArtifactWriter writer
    ) {
        Objects.requireNonNull(writer, "writer");
        return Mono.fromCallable(() -> writeEphemeralExportBlocking(
                projectId,
                runId,
                spoolId,
                writer
            ))
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<StoredArtifact> writeEphemeralExportReactive(
        UUID projectId,
        UUID runId,
        UUID spoolId,
        ReactiveArtifactWriter writer
    ) {
        Objects.requireNonNull(writer, "writer");
        return Mono.defer(() -> {
            try {
                return writeGeneratedArtifactReactive(
                    projectId,
                    runId,
                    spoolId,
                    writer,
                    resolveEphemeralExport(projectId, runId, spoolId),
                    "pushquality://projects/" + projectId + "/runs/"
                        + runId + "/ephemeral-exports/" + spoolId
                );
            } catch (Exception error) {
                return Mono.error(error);
            }
        });
    }

    @Override
    public Flux<DataBuffer> streamEphemeralExport(
        UUID projectId,
        UUID runId,
        UUID spoolId,
        DataBufferFactory buffers
    ) {
        Objects.requireNonNull(buffers, "buffers");
        return DataBufferUtils.readInputStream(
                () -> openEphemeralExportPlaintext(
                    projectId,
                    runId,
                    spoolId
                ),
                buffers,
                COPY_BUFFER_BYTES
            )
            .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<Void> deleteEphemeralExport(
        UUID projectId,
        UUID runId,
        UUID spoolId
    ) {
        return Mono.fromRunnable(() -> {
                try {
                    Path export = resolveEphemeralExport(
                        projectId,
                        runId,
                        spoolId
                    );
                    Files.deleteIfExists(export);
                    deleteExportPartials(export);
                } catch (Exception exception) {
                    throw new IllegalStateException(
                        "Push Quality ephemeral export cleanup failed",
                        exception
                    );
                }
            })
            .subscribeOn(Schedulers.boundedElastic())
            .then();
    }

    @Override
    public Mono<Integer> deleteExpiredEphemeralExports(
        Instant createdBefore,
        int limit
    ) {
        return Mono.fromCallable(() -> deleteExpiredEphemeralExportsBlocking(
                createdBefore,
                limit
            ))
            .subscribeOn(Schedulers.boundedElastic());
    }

    private EncryptedSink openSink(UUID projectId, UUID runId) throws Exception {
        byte[] key = properties.requireEncryptionKey();
        Path completed = resolveSource(projectId, runId);
        Path partial = completed.resolveSibling(completed.getFileName() + ".part");
        Files.createDirectories(completed.getParent());
        Files.deleteIfExists(partial);
        Files.deleteIfExists(completed);
        return new EncryptedSink(projectId, runId, key, partial, completed);
    }

    private <T> T readBlocking(
        UUID projectId,
        UUID runId,
        ArtifactReader<T> reader
    ) throws Exception {
        try (InputStream plaintext = openSourcePlaintext(projectId, runId)) {
            return reader.read(plaintext);
        }
    }

    private InputStream openSourcePlaintext(
        UUID projectId,
        UUID runId
    ) throws Exception {
        byte[] key = properties.requireEncryptionKey();
        Path path = resolveSource(projectId, runId);
        InputStream file = Files.newInputStream(path);
        try {
            byte[] magic = file.readNBytes(MAGIC.length);
            if (!MessageDigest.isEqual(MAGIC, magic)) {
                throw new IllegalStateException("Push Quality artifact header is invalid");
            }
            byte[] iv = file.readNBytes(IV_BYTES);
            if (iv.length != IV_BYTES) {
                throw new IllegalStateException("Push Quality artifact IV is missing");
            }
            return new CipherInputStream(
                file,
                cipher(
                    Cipher.DECRYPT_MODE,
                    key,
                    iv,
                    projectId,
                    runId,
                    SOURCE_CLASS,
                    null
                )
            );
        } catch (Exception error) {
            file.close();
            throw error;
        }
    }

    private StoredArtifact storeNormalizedBlocking(
        UUID projectId,
        UUID runId,
        UUID rowId,
        NormalizedContent content
    ) throws Exception {
        return storeNormalizedBlockingAt(
            projectId,
            runId,
            rowId,
            content,
            resolveNormalized(projectId, runId, rowId)
        );
    }

    private StoredArtifact storeNormalizedBlockingAt(
        UUID projectId,
        UUID runId,
        UUID rowId,
        NormalizedContent content,
        Path completed
    ) throws Exception {
        byte[] plaintext = encodeNormalizedV2(content);
        byte[] key = properties.requireEncryptionKey();
        if (Files.exists(completed, LinkOption.NOFOLLOW_LINKS)) {
            NormalizedContent existing = readNormalizedPath(
                projectId,
                runId,
                rowId,
                completed
            );
            if (!existing.equals(content)) {
                throw new IllegalStateException("Normalized row artifact is immutable");
            }
            return normalizedArtifact(projectId, runId, rowId, plaintext);
        }
        Path partial = Files.createTempFile(
            completed.getParent(),
            rowId + "-",
            ".part"
        );
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try (OutputStream file = Files.newOutputStream(partial)) {
            file.write(MAGIC);
            file.write(iv);
            try (OutputStream encrypted = new CipherOutputStream(
                file,
                cipher(
                    Cipher.ENCRYPT_MODE,
                    key,
                    iv,
                    projectId,
                    runId,
                    NORMALIZED_CLASS,
                    rowId
                )
            )) {
                encrypted.write(plaintext);
            }
            moveAtomicallyNew(partial, completed);
        } catch (Exception exception) {
            Files.deleteIfExists(partial);
            if (Files.exists(completed, LinkOption.NOFOLLOW_LINKS)
                && readNormalizedPath(
                projectId,
                runId,
                rowId,
                completed
            ).equals(content)) {
                return normalizedArtifact(projectId, runId, rowId, plaintext);
            }
            throw exception;
        }
        return normalizedArtifact(projectId, runId, rowId, plaintext);
    }

    private StoredArtifact storeGoldenSourceBlocking(
        UUID projectId,
        UUID programId,
        UUID sourceItemId,
        NormalizedContent content
    ) throws Exception {
        byte[] plaintext = encodeNormalizedV2(content);
        Path completed = resolveGoldenSource(
            projectId, programId, sourceItemId
        );
        byte[] key = properties.requireEncryptionKey();
        if (Files.exists(completed, LinkOption.NOFOLLOW_LINKS)) {
            NormalizedContent existing = readGoldenSourceBlocking(
                projectId, programId, sourceItemId
            );
            if (!existing.equals(content)) {
                throw new IllegalStateException(
                    "Golden source artifact is immutable"
                );
            }
            return goldenSourceArtifact(
                projectId, programId, sourceItemId, plaintext
            );
        }
        Path partial = Files.createTempFile(
            completed.getParent(), sourceItemId + "-", ".part"
        );
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try (OutputStream file = Files.newOutputStream(partial)) {
            file.write(MAGIC);
            file.write(iv);
            try (OutputStream encrypted = new CipherOutputStream(
                file,
                cipher(
                    Cipher.ENCRYPT_MODE, key, iv, projectId, programId,
                    GOLDEN_SOURCE_CLASS, sourceItemId
                )
            )) {
                encrypted.write(plaintext);
            }
            moveAtomicallyNew(partial, completed);
        } catch (Exception exception) {
            Files.deleteIfExists(partial);
            if (Files.exists(completed, LinkOption.NOFOLLOW_LINKS)
                && readGoldenSourceBlocking(
                    projectId, programId, sourceItemId
                ).equals(content)) {
                return goldenSourceArtifact(
                    projectId, programId, sourceItemId, plaintext
                );
            }
            throw exception;
        }
        return goldenSourceArtifact(
            projectId, programId, sourceItemId, plaintext
        );
    }

    private NormalizedContent readGoldenSourceBlocking(
        UUID projectId,
        UUID programId,
        UUID sourceItemId
    ) throws Exception {
        byte[] key = properties.requireEncryptionKey();
        Path path = resolveGoldenSource(projectId, programId, sourceItemId);
        try (InputStream file = Files.newInputStream(path)) {
            byte[] magic = file.readNBytes(MAGIC.length);
            if (!MessageDigest.isEqual(MAGIC, magic)) {
                throw new IllegalStateException(
                    "Golden source artifact header is invalid"
                );
            }
            byte[] iv = file.readNBytes(IV_BYTES);
            if (iv.length != IV_BYTES) {
                throw new IllegalStateException(
                    "Golden source artifact IV is missing"
                );
            }
            try (DataInputStream plaintext = new DataInputStream(
                new CipherInputStream(
                    file,
                    cipher(
                        Cipher.DECRYPT_MODE, key, iv, projectId, programId,
                        GOLDEN_SOURCE_CLASS, sourceItemId
                    )
                )
            )) {
                return decodeNormalizedV2(plaintext);
            }
        }
    }

    private static StoredArtifact goldenSourceArtifact(
        UUID projectId,
        UUID programId,
        UUID sourceItemId,
        byte[] plaintext
    ) throws Exception {
        return new StoredArtifact(
            goldenSourceLocator(projectId, programId, sourceItemId),
            sha256(plaintext), plaintext.length
        );
    }

    private static String goldenSourceLocator(
        UUID projectId,
        UUID programId,
        UUID sourceItemId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(programId, "programId");
        Objects.requireNonNull(sourceItemId, "sourceItemId");
        return "pushquality://projects/" + projectId + "/golden/"
            + programId + "/source/" + sourceItemId;
    }

    private static StoredArtifact normalizedArtifact(
        UUID projectId,
        UUID runId,
        UUID rowId,
        byte[] plaintext
    ) throws Exception {
        return new StoredArtifact(
            "pushquality://projects/" + projectId + "/runs/" + runId
                + "/normalized/" + rowId,
            sha256(plaintext),
            plaintext.length
        );
    }

    private static UUID normalizedArtifactId(
        UUID projectId,
        UUID runId,
        String locator
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        String prefix = "pushquality://projects/" + projectId
            + "/runs/" + runId + "/normalized/";
        if (locator == null
            || !locator.startsWith(prefix)
            || locator.length() <= prefix.length()) {
            throw new IllegalArgumentException(
                "Content revision locator does not match its project/run"
            );
        }
        String coordinate = locator.substring(prefix.length());
        if (coordinate.contains("/") || coordinate.contains("\\")) {
            throw new IllegalArgumentException(
                "Content revision locator is invalid"
            );
        }
        try {
            return UUID.fromString(coordinate);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(
                "Content revision locator is invalid"
            );
        }
    }

    private NormalizedContent readNormalizedBlocking(
        UUID projectId,
        UUID runId,
        UUID rowId
    ) throws Exception {
        return readNormalizedPath(
            projectId,
            runId,
            rowId,
            resolveNormalized(projectId, runId, rowId)
        );
    }

    private NormalizedContent readNormalizedPath(
        UUID projectId,
        UUID runId,
        UUID rowId,
        Path path
    ) throws Exception {
        byte[] key = properties.requireEncryptionKey();
        try (InputStream file = Files.newInputStream(path)) {
            byte[] magic = file.readNBytes(MAGIC.length);
            if (!MessageDigest.isEqual(MAGIC, magic)) {
                throw new IllegalStateException("Push Quality artifact header is invalid");
            }
            byte[] iv = file.readNBytes(IV_BYTES);
            if (iv.length != IV_BYTES) {
                throw new IllegalStateException("Push Quality artifact IV is missing");
            }
            try (DataInputStream plaintext = new DataInputStream(new CipherInputStream(
                file,
                cipher(
                    Cipher.DECRYPT_MODE,
                    key,
                    iv,
                    projectId,
                    runId,
                    NORMALIZED_CLASS,
                    rowId
                )
            ))) {
                return decodeNormalizedV2(plaintext);
            }
        }
    }

    private Set<UUID> promoteStagedNormalizedRowsBlocking(
        UUID projectId,
        UUID runId,
        UUID leaseToken,
        List<UUID> rowIds
    ) throws Exception {
        Set<UUID> promoted = new LinkedHashSet<>();
        try {
            for (UUID rowId : rowIds) {
                Path staged = resolveNormalizedStaging(
                    projectId,
                    runId,
                    leaseToken,
                    rowId
                );
                Path completed = resolveNormalized(projectId, runId, rowId);
                if (!Files.exists(staged, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IllegalStateException(
                        "Staged normalized row artifact is missing"
                    );
                }
                if (Files.exists(completed, LinkOption.NOFOLLOW_LINKS)) {
                    NormalizedContent stagedContent = readNormalizedPath(
                        projectId,
                        runId,
                        rowId,
                        staged
                    );
                    NormalizedContent completedContent = readNormalizedPath(
                        projectId,
                        runId,
                        rowId,
                        completed
                    );
                    if (!completedContent.equals(stagedContent)) {
                        throw new IllegalStateException(
                            "Normalized row artifact is immutable"
                        );
                    }
                    Files.deleteIfExists(staged);
                    continue;
                }
                moveAtomicallyNew(staged, completed);
                promoted.add(rowId);
            }
            deleteEmptyStagingDirectories(projectId, runId, leaseToken);
            return Set.copyOf(promoted);
        } catch (Exception exception) {
            for (UUID rowId : promoted) {
                try {
                    Files.deleteIfExists(resolveNormalized(
                        projectId,
                        runId,
                        rowId
                    ));
                } catch (Exception cleanupFailure) {
                    exception.addSuppressed(cleanupFailure);
                }
            }
            throw exception;
        }
    }

    private static List<UUID> boundedRowIds(List<UUID> rowIds) {
        if (rowIds == null || rowIds.size() > 500) {
            throw new IllegalArgumentException(
                "Normalized row artifact batch must contain at most 500 rows"
            );
        }
        List<UUID> copy = new ArrayList<>(rowIds.size());
        Set<UUID> unique = new LinkedHashSet<>();
        for (UUID rowId : rowIds) {
            if (rowId == null || !unique.add(rowId)) {
                throw new IllegalArgumentException(
                    "Normalized row artifact ids must be non-null and unique"
                );
            }
            copy.add(rowId);
        }
        return List.copyOf(copy);
    }

    private ArtifactCleanupPage deleteNormalizedArtifactPageBlocking(
        ArtifactRunCoordinate run,
        int limit
    ) throws Exception {
        Path runDirectory = resolveExistingRunDirectory(run);
        if (runDirectory == null) {
            return new ArtifactCleanupPage(0, true);
        }
        Path rows = resolveExistingChildDirectory(
            runDirectory,
            "rows",
            "Push Quality row storage"
        );
        if (rows == null) {
            return new ArtifactCleanupPage(0, true);
        }
        return deleteArtifactDirectoryPage(
            rows,
            limit,
            "Push Quality normalized artifact cleanup"
        );
    }

    private ArtifactCleanupPage deleteRunStagingBlocking(
        StagedLeaseCoordinate lease,
        int limit
    ) throws Exception {
        Path runDirectory = resolveExistingRunDirectory(lease.run());
        if (runDirectory == null) {
            return new ArtifactCleanupPage(0, true);
        }
        Path stagingRoot = resolveExistingChildDirectory(
            runDirectory,
            "rows-staging",
            "Push Quality row staging"
        );
        if (stagingRoot == null) {
            return new ArtifactCleanupPage(0, true);
        }
        Path leaseDirectory = resolveExistingUuidDirectory(
            stagingRoot,
            lease.leaseToken(),
            "Push Quality lease staging"
        );
        if (leaseDirectory == null) {
            deleteDirectoryWhenEmpty(stagingRoot);
            return new ArtifactCleanupPage(0, true);
        }
        ArtifactCleanupPage page = deleteArtifactDirectoryPage(
            leaseDirectory,
            limit,
            "Push Quality staged artifact cleanup"
        );
        if (page.complete()) {
            deleteDirectoryWhenEmpty(stagingRoot);
        }
        return page;
    }

    private void deleteSourceArtifactBlocking(
        ArtifactRunCoordinate run,
        SourceArtifactKind kind
    ) throws Exception {
        Path runDirectory = resolveExistingRunDirectory(run);
        if (runDirectory == null) {
            return;
        }
        String filename = switch (kind) {
            case COMMITTED_SOURCE -> "source.pqga";
            case UPLOAD_PARTIAL -> "source.pqga.part";
        };
        Path candidate = runDirectory.resolve(filename).normalize();
        requireDirectChild(candidate, runDirectory, "source artifact");
        if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (Files.isSymbolicLink(candidate)
            || !Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException(
                "Push Quality source artifact must be a regular file"
            );
        }
        artifactFileDeleter.delete(candidate);
    }

    private ArtifactCleanupPage deleteArtifactDirectoryPage(
        Path directory,
        int limit,
        String operation
    ) throws Exception {
        int attempted = 0;
        int deleted = 0;
        boolean more = false;
        Exception firstFailure = null;
        try (var entries = Files.newDirectoryStream(directory)) {
            for (Path entry : entries) {
                if (attempted == limit) {
                    more = true;
                    break;
                }
                attempted++;
                try {
                    requireDirectChild(entry.normalize(), directory, "artifact");
                    if (!isNormalizedArtifactFilename(
                        entry.getFileName().toString()
                    )) {
                        throw new IllegalStateException(
                            "Unexpected entry in normalized artifact namespace"
                        );
                    }
                    if (Files.isSymbolicLink(entry)
                        || !Files.isRegularFile(
                        entry,
                        LinkOption.NOFOLLOW_LINKS
                    )) {
                        throw new IllegalStateException(
                            "Normalized artifact must be a regular file"
                        );
                    }
                    if (artifactFileDeleter.delete(entry)) {
                        deleted++;
                    }
                } catch (java.io.IOException
                         | SecurityException
                         | IllegalStateException exception) {
                    if (firstFailure == null) {
                        firstFailure = exception;
                    } else {
                        firstFailure.addSuppressed(exception);
                    }
                }
            }
        }
        if (firstFailure != null) {
            throw new IllegalStateException(
                operation + " failed for one or more artifacts; "
                    + "remaining page entries were still processed",
                firstFailure
            );
        }
        if (!more) {
            more = !deleteDirectoryWhenEmpty(directory);
        }
        return new ArtifactCleanupPage(deleted, !more);
    }

    private List<ArtifactOrphanCandidate> findOrphanCandidatesBlocking(
        ArtifactOrphanCutoff cutoff
    ) throws Exception {
        Path root = resolveExistingStorageRoot();
        if (root == null) {
            return List.of();
        }
        Comparator<ArtifactOrphanCandidate> order = Comparator.comparing(
            ArtifactOrphanCandidate::cursor
        );
        PriorityQueue<ArtifactOrphanCandidate> candidates =
            new PriorityQueue<>(
                cutoff.limit(),
                order.reversed()
            );
        try (var projects = Files.newDirectoryStream(root)) {
            for (Path projectEntry : projects) {
                UUID projectId = exactUuid(projectEntry.getFileName().toString());
                Path projectDirectory = discoveryDirectory(
                    root,
                    projectEntry,
                    projectId
                );
                if (projectDirectory == null) {
                    continue;
                }
                discoverRunCandidates(
                    projectId,
                    projectDirectory,
                    cutoff,
                    candidates
                );
            }
        }
        return candidates.stream()
            .sorted(order)
            .toList();
    }

    private void discoverRunCandidates(
        UUID projectId,
        Path projectDirectory,
        ArtifactOrphanCutoff cutoff,
        PriorityQueue<ArtifactOrphanCandidate> candidates
    ) throws Exception {
        try (var runs = Files.newDirectoryStream(projectDirectory)) {
            for (Path runEntry : runs) {
                UUID runId = exactUuid(runEntry.getFileName().toString());
                Path runDirectory = discoveryDirectory(
                    projectDirectory,
                    runEntry,
                    runId
                );
                if (runDirectory == null) {
                    continue;
                }
                ArtifactRunCoordinate run = new ArtifactRunCoordinate(
                    projectId,
                    runId
                );
                discoverSourceCandidate(
                    run,
                    runDirectory.resolve("source.pqga"),
                    SourceArtifactKind.COMMITTED_SOURCE,
                    cutoff,
                    candidates
                );
                discoverSourceCandidate(
                    run,
                    runDirectory.resolve("source.pqga.part"),
                    SourceArtifactKind.UPLOAD_PARTIAL,
                    cutoff,
                    candidates
                );
                discoverStagingCandidates(
                    run,
                    runDirectory,
                    cutoff,
                    candidates
                );
            }
        }
    }

    private static void discoverSourceCandidate(
        ArtifactRunCoordinate run,
        Path candidate,
        SourceArtifactKind kind,
        ArtifactOrphanCutoff cutoff,
        PriorityQueue<ArtifactOrphanCandidate> candidates
    ) throws Exception {
        if (Files.isSymbolicLink(candidate)
            || !Files.isRegularFile(
            candidate,
            LinkOption.NOFOLLOW_LINKS
        )) {
            return;
        }
        Instant lastModifiedAt = Files.getLastModifiedTime(
            candidate,
            LinkOption.NOFOLLOW_LINKS
        ).toInstant();
        if (!lastModifiedAt.isAfter(cutoff.lastModifiedAtOrBefore())) {
            considerOrphanCandidate(
                new SourceArtifactCandidate(
                    run,
                    kind,
                    lastModifiedAt
                ),
                cutoff,
                candidates
            );
        }
    }

    private static void considerOrphanCandidate(
        ArtifactOrphanCandidate candidate,
        ArtifactOrphanCutoff cutoff,
        PriorityQueue<ArtifactOrphanCandidate> candidates
    ) {
        if (cutoff.afterExclusive() != null
            && candidate.cursor().compareTo(
            cutoff.afterExclusive()
        ) <= 0) {
            return;
        }
        if (candidates.size() < cutoff.limit()) {
            candidates.add(candidate);
            return;
        }
        ArtifactOrphanCandidate greatest = candidates.peek();
        if (greatest != null
            && candidate.cursor().compareTo(greatest.cursor()) < 0) {
            candidates.remove();
            candidates.add(candidate);
        }
    }

    private static void discoverStagingCandidates(
        ArtifactRunCoordinate run,
        Path runDirectory,
        ArtifactOrphanCutoff cutoff,
        PriorityQueue<ArtifactOrphanCandidate> candidates
    ) throws Exception {
        Path stagingEntry = runDirectory.resolve("rows-staging").normalize();
        Path stagingRoot = discoveryDirectory(
            runDirectory,
            stagingEntry,
            "rows-staging"
        );
        if (stagingRoot == null) {
            return;
        }
        try (var leases = Files.newDirectoryStream(stagingRoot)) {
            for (Path leaseEntry : leases) {
                UUID leaseToken = exactUuid(
                    leaseEntry.getFileName().toString()
                );
                Path leaseDirectory = discoveryDirectory(
                    stagingRoot,
                    leaseEntry,
                    leaseToken
                );
                if (leaseDirectory == null) {
                    continue;
                }
                Instant lastModifiedAt = Files.getLastModifiedTime(
                    leaseDirectory,
                    LinkOption.NOFOLLOW_LINKS
                ).toInstant();
                if (!lastModifiedAt.isAfter(
                    cutoff.lastModifiedAtOrBefore()
                )) {
                    considerOrphanCandidate(
                        new StagedLeaseArtifactCandidate(
                            new StagedLeaseCoordinate(
                                run,
                                leaseToken
                            ),
                            lastModifiedAt
                        ),
                        cutoff,
                        candidates
                    );
                }
            }
        }
    }

    private boolean deleteEmptyRunDirectoriesBlocking(
        ArtifactRunCoordinate run
    ) throws Exception {
        Path runDirectory = resolveExistingRunDirectory(run);
        if (runDirectory == null) {
            return true;
        }
        Path projectDirectory = runDirectory.getParent();
        for (String namespace : List.of("rows", "rows-staging", "exports")) {
            Path child = resolveExistingChildDirectory(
                runDirectory,
                namespace,
                "Push Quality " + namespace + " storage"
            );
            if (child != null) {
                deleteDirectoryWhenEmpty(child);
            }
        }
        if (!deleteDirectoryWhenEmpty(runDirectory)) {
            return false;
        }
        deleteDirectoryWhenEmpty(projectDirectory);
        return true;
    }

    private Path resolveExistingStorageRoot() throws Exception {
        Path root = properties.root();
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (Files.isSymbolicLink(root)
            || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException(
                "Push Quality storage root must be a real directory"
            );
        }
        return root.toRealPath();
    }

    private Path resolveExistingRunDirectory(ArtifactRunCoordinate run)
        throws Exception {
        Path root = resolveExistingStorageRoot();
        if (root == null) {
            return null;
        }
        Path projectDirectory = resolveExistingUuidDirectory(
            root,
            run.projectId(),
            "Push Quality project storage"
        );
        if (projectDirectory == null) {
            return null;
        }
        return resolveExistingUuidDirectory(
            projectDirectory,
            run.runId(),
            "Push Quality run storage"
        );
    }

    private static Path resolveExistingChildDirectory(
        Path parent,
        String childName,
        String label
    ) throws Exception {
        Path child = parent.resolve(childName).normalize();
        requireDirectChild(child, parent, label);
        if (!Files.exists(child, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (Files.isSymbolicLink(child)
            || !Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException(label + " must be a real directory");
        }
        Path realChild = child.toRealPath();
        if (!realChild.getParent().equals(parent)) {
            throw new IllegalArgumentException(label + " escaped its boundary");
        }
        return realChild;
    }

    private static Path resolveExistingUuidDirectory(
        Path parent,
        UUID id,
        String label
    ) throws Exception {
        Objects.requireNonNull(id, "id");
        return resolveExistingChildDirectory(parent, id.toString(), label);
    }

    private static Path discoveryDirectory(
        Path parent,
        Path candidate,
        Object expectedName
    ) throws Exception {
        if (expectedName == null
            || !candidate.getFileName().toString()
            .equals(expectedName.toString())) {
            return null;
        }
        Path normalized = candidate.normalize();
        if (!normalized.getParent().equals(parent)
            || Files.isSymbolicLink(normalized)
            || !Files.isDirectory(
            normalized,
            LinkOption.NOFOLLOW_LINKS
        )) {
            return null;
        }
        Path realCandidate = normalized.toRealPath();
        return realCandidate.getParent().equals(parent)
            ? realCandidate
            : null;
    }

    private static UUID exactUuid(String value) {
        if (!isUuid(value)) {
            return null;
        }
        return UUID.fromString(value);
    }

    private static boolean isNormalizedArtifactFilename(String filename) {
        if (filename.endsWith(".pqga")) {
            return isUuid(filename.substring(
                0,
                filename.length() - ".pqga".length()
            ));
        }
        return filename.endsWith(".part")
            && filename.length() > 42
            && isUuid(filename.substring(0, 36))
            && filename.charAt(36) == '-';
    }

    private static boolean deleteDirectoryWhenEmpty(Path directory)
        throws Exception {
        try {
            Files.deleteIfExists(directory);
            return true;
        } catch (DirectoryNotEmptyException ignored) {
            return false;
        }
    }

    private static void requireDirectChild(
        Path candidate,
        Path parent,
        String label
    ) {
        PushQualityFilesystemPath.requireDirectChild(
            candidate,
            parent,
            "Push Quality " + label
        );
    }

    private static int cleanupLimit(int limit) {
        if (limit < 1 || limit > 500) {
            throw new IllegalArgumentException(
                "Artifact cleanup limit must be within [1, 500]"
            );
        }
        return limit;
    }

    private static void requireConfirmation(
        DatabaseCleanupConfirmation confirmation
    ) {
        Objects.requireNonNull(confirmation, "confirmation");
        if (!confirmation.databaseConfirmed()) {
            throw new IllegalArgumentException(
                "Artifact cleanup requires database confirmation"
            );
        }
        Objects.requireNonNull(
            confirmation.databaseObservedAt(),
            "databaseObservedAt"
        );
    }

    private StoredArtifact writeExportBlocking(
        UUID projectId,
        UUID runId,
        UUID exportId,
        ArtifactWriter writer
    ) throws Exception {
        byte[] key = properties.requireEncryptionKey();
        return writeGeneratedArtifactBlocking(
            projectId,
            runId,
            exportId,
            writer,
            key,
            resolveExport(projectId, runId, exportId),
            "pushquality://projects/" + projectId + "/runs/" + runId
                + "/exports/" + exportId
        );
    }

    private StoredArtifact writeEphemeralExportBlocking(
        UUID projectId,
        UUID runId,
        UUID spoolId,
        ArtifactWriter writer
    ) throws Exception {
        byte[] key = properties.requireEncryptionKey();
        return writeGeneratedArtifactBlocking(
            projectId,
            runId,
            spoolId,
            writer,
            key,
            resolveEphemeralExport(projectId, runId, spoolId),
            "pushquality://projects/" + projectId + "/runs/" + runId
                + "/ephemeral-exports/" + spoolId
        );
    }

    private StoredArtifact writeGeneratedArtifactBlocking(
        UUID projectId,
        UUID runId,
        UUID artifactId,
        ArtifactWriter writer,
        byte[] key,
        Path completed,
        String locator
    ) throws Exception {
        deleteExportPartials(completed);
        Path partial = Files.createTempFile(
            completed.getParent(),
            artifactId + "-",
            ".part"
        );
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        DigestCountingOutputStream plaintext = null;
        try {
            OutputStream file = Files.newOutputStream(partial);
            file.write(MAGIC);
            file.write(iv);
            OutputStream encrypted = new CipherOutputStream(
                file,
                cipher(
                    Cipher.ENCRYPT_MODE,
                    key,
                    iv,
                    projectId,
                    runId,
                    EXPORT_CLASS,
                    artifactId
                )
            );
            plaintext = new DigestCountingOutputStream(
                encrypted,
                digest
            );
            writer.write(plaintext);
            plaintext.flush();
            if (plaintext.byteCount() == 0) {
                throw new IllegalArgumentException(
                    "Push Quality export must not be empty"
                );
            }
            long byteCount = plaintext.byteCount();
            plaintext.close();
            plaintext = null;
            moveAtomically(partial, completed);
            return new StoredArtifact(
                locator,
                HexFormat.of().formatHex(digest.digest()),
                byteCount
            );
        } catch (Exception exception) {
            if (plaintext != null) {
                try {
                    plaintext.close();
                } catch (Exception ignored) {
                    // Preserve the original failure.
                }
            }
            Files.deleteIfExists(partial);
            throw exception;
        }
    }

    private Mono<StoredArtifact> writeGeneratedArtifactReactive(
        UUID projectId,
        UUID runId,
        UUID artifactId,
        ReactiveArtifactWriter writer,
        Path completed,
        String locator
    ) {
        return Mono.usingWhen(
            Mono.fromCallable(() -> new ReactiveGeneratedArtifact(
                    projectId,
                    runId,
                    artifactId,
                    properties.requireEncryptionKey(),
                    completed,
                    locator
                ))
                .subscribeOn(Schedulers.boundedElastic()),
            artifact -> Mono.defer(() -> {
                    Mono<Void> write = writer.write(
                        artifact.plaintext()
                    );
                    return Objects.requireNonNull(
                        write,
                        "Reactive artifact writer returned null"
                    );
                })
                .then(Mono.fromCallable(artifact::finish)
                    .subscribeOn(Schedulers.boundedElastic())),
            artifact -> Mono.fromRunnable(artifact::closeQuietly)
                .subscribeOn(Schedulers.boundedElastic()),
            (artifact, ignored) -> Mono.fromRunnable(artifact::abort)
                .subscribeOn(Schedulers.boundedElastic()),
            artifact -> Mono.fromRunnable(artifact::abort)
                .subscribeOn(Schedulers.boundedElastic())
        );
    }

    private final class ReactiveGeneratedArtifact {

        private final Path partial;
        private final Path completed;
        private final String locator;
        private final MessageDigest digest;
        private DigestCountingOutputStream plaintext;
        private boolean terminal;

        private ReactiveGeneratedArtifact(
            UUID projectId,
            UUID runId,
            UUID artifactId,
            byte[] key,
            Path completed,
            String locator
        ) throws Exception {
            deleteExportPartials(completed);
            Files.createDirectories(completed.getParent());
            this.partial = Files.createTempFile(
                completed.getParent(),
                artifactId + "-",
                ".part"
            );
            this.completed = completed;
            this.locator = locator;
            this.digest = MessageDigest.getInstance("SHA-256");
            OutputStream file = null;
            try {
                byte[] iv = new byte[IV_BYTES];
                random.nextBytes(iv);
                var exportCipher = cipher(
                    Cipher.ENCRYPT_MODE,
                    key,
                    iv,
                    projectId,
                    runId,
                    EXPORT_CLASS,
                    artifactId
                );
                file = Files.newOutputStream(partial);
                file.write(MAGIC);
                file.write(iv);
                OutputStream encrypted = new CipherOutputStream(
                    file,
                    exportCipher
                );
                this.plaintext = new DigestCountingOutputStream(
                    encrypted,
                    digest
                );
                file = null;
            } catch (Exception error) {
                if (file != null) {
                    try {
                        file.close();
                    } catch (Exception closeFailure) {
                        error.addSuppressed(closeFailure);
                    }
                }
                Files.deleteIfExists(partial);
                throw error;
            }
        }

        private OutputStream plaintext() {
            if (terminal || plaintext == null) {
                throw new IllegalStateException(
                    "Reactive export artifact is already closed"
                );
            }
            return plaintext;
        }

        private synchronized StoredArtifact finish() throws Exception {
            if (terminal || plaintext == null) {
                throw new IllegalStateException(
                    "Reactive export artifact is already closed"
                );
            }
            plaintext.flush();
            if (plaintext.byteCount() == 0) {
                throw new IllegalArgumentException(
                    "Push Quality export must not be empty"
                );
            }
            long byteCount = plaintext.byteCount();
            plaintext.close();
            plaintext = null;
            moveAtomically(partial, completed);
            terminal = true;
            return new StoredArtifact(
                locator,
                HexFormat.of().formatHex(digest.digest()),
                byteCount
            );
        }

        private synchronized void closeQuietly() {
            if (!terminal) {
                abort();
            }
        }

        private synchronized void abort() {
            if (terminal) {
                return;
            }
            terminal = true;
            if (plaintext != null) {
                try {
                    plaintext.close();
                } catch (Exception ignored) {
                    // Cleanup remains best-effort after the primary signal.
                }
                plaintext = null;
            }
            try {
                Files.deleteIfExists(partial);
            } catch (Exception ignored) {
                // Cleanup remains best-effort after the primary signal.
            }
        }
    }

    private static void deleteExportPartials(Path completed) throws Exception {
        Path parent = completed.getParent();
        String prefix = completed.getFileName().toString()
            .replaceFirst("\\.pqga$", "") + "-";
        try (java.nio.file.DirectoryStream<Path> candidates =
                 Files.newDirectoryStream(parent, prefix + "*.part")) {
            for (Path candidate : candidates) {
                Path normalized = candidate.normalize();
                if (!normalized.getParent().equals(parent)
                    || !normalized.getFileName().toString()
                    .startsWith(prefix)
                    || !normalized.getFileName().toString()
                    .endsWith(".part")) {
                    throw new IllegalStateException(
                        "Push Quality export partial escaped its boundary"
                    );
                }
                Files.deleteIfExists(normalized);
            }
        }
    }

    private InputStream openExportPlaintext(
        UUID projectId,
        UUID runId,
        UUID exportId
    ) throws Exception {
        byte[] key = properties.requireEncryptionKey();
        return openGeneratedArtifactPlaintext(
            projectId,
            runId,
            exportId,
            key,
            resolveExport(projectId, runId, exportId)
        );
    }

    private InputStream openEphemeralExportPlaintext(
        UUID projectId,
        UUID runId,
        UUID spoolId
    ) throws Exception {
        byte[] key = properties.requireEncryptionKey();
        return openGeneratedArtifactPlaintext(
            projectId,
            runId,
            spoolId,
            key,
            resolveEphemeralExport(projectId, runId, spoolId)
        );
    }

    private InputStream openGeneratedArtifactPlaintext(
        UUID projectId,
        UUID runId,
        UUID artifactId,
        byte[] key,
        Path path
    ) throws Exception {
        InputStream file = Files.newInputStream(path);
        try {
            byte[] magic = file.readNBytes(MAGIC.length);
            if (!MessageDigest.isEqual(MAGIC, magic)) {
                throw new IllegalStateException(
                    "Push Quality export header is invalid"
                );
            }
            byte[] iv = file.readNBytes(IV_BYTES);
            if (iv.length != IV_BYTES) {
                throw new IllegalStateException("Push Quality export IV is missing");
            }
            return new CipherInputStream(
                file,
                cipher(
                    Cipher.DECRYPT_MODE,
                    key,
                    iv,
                    projectId,
                    runId,
                    EXPORT_CLASS,
                    artifactId
                )
            );
        } catch (Exception exception) {
            file.close();
            throw exception;
        }
    }

    private int deleteExpiredEphemeralExportsBlocking(
        Instant createdBefore,
        int limit
    ) throws Exception {
        Objects.requireNonNull(createdBefore, "createdBefore");
        if (limit < 1 || limit > MAX_EPHEMERAL_SCAVENGE) {
            throw new IllegalArgumentException(
                "Ephemeral export cleanup limit must be within [1, 500]"
            );
        }
        Path root = properties.root();
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        if (Files.isSymbolicLink(root)) {
            throw new IllegalArgumentException(
                "Push Quality storage root cannot be a symbolic link"
            );
        }
        Path spoolRoot = root.toRealPath()
            .resolve("ephemeral-exports")
            .normalize();
        if (!Files.exists(spoolRoot, LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        if (Files.isSymbolicLink(spoolRoot)) {
            throw new IllegalArgumentException(
                "Push Quality ephemeral export storage cannot be a symbolic link"
            );
        }
        Path realSpoolRoot = spoolRoot.toRealPath();
        int deleted = 0;
        int attempted = 0;
        Exception firstFailure = null;
        try (Stream<Path> paths = Files.walk(realSpoolRoot, 3)) {
            var candidates = paths.iterator();
            while (candidates.hasNext() && attempted < limit) {
                Path candidate = candidates.next();
                boolean counted = false;
                try {
                    if (!isExpiredEphemeralCandidate(
                        realSpoolRoot,
                        candidate,
                        createdBefore
                    )) {
                        continue;
                    }
                    attempted++;
                    counted = true;
                    if (artifactFileDeleter.delete(candidate)) {
                        deleted++;
                    }
                } catch (java.io.IOException | SecurityException exception) {
                    if (!counted) {
                        attempted++;
                    }
                    if (firstFailure == null) {
                        firstFailure = exception;
                    } else {
                        firstFailure.addSuppressed(exception);
                    }
                }
            }
        }
        if (firstFailure != null) {
            throw new IllegalStateException(
                "One or more Push Quality ephemeral exports could not be "
                    + "deleted; remaining candidates were still processed",
                firstFailure
            );
        }
        return deleted;
    }

    private static boolean isExpiredEphemeralCandidate(
        Path spoolRoot,
        Path candidate,
        Instant createdBefore
    ) throws java.io.IOException {
        if (Files.isSymbolicLink(candidate)
            || !Files.isRegularFile(
            candidate,
            LinkOption.NOFOLLOW_LINKS
        )) {
            return false;
        }
        Path relative = spoolRoot.relativize(candidate);
        if (relative.getNameCount() != 3
            || !isUuid(relative.getName(0).toString())
            || !isUuid(relative.getName(1).toString())
            || !isEphemeralFilename(relative.getName(2).toString())) {
            return false;
        }
        Instant modifiedAt = Files.getLastModifiedTime(
            candidate,
            LinkOption.NOFOLLOW_LINKS
        ).toInstant();
        return !modifiedAt.isAfter(createdBefore);
    }

    private static boolean isEphemeralFilename(String filename) {
        if (filename.endsWith(".pqga")) {
            return isUuid(filename.substring(
                0,
                filename.length() - ".pqga".length()
            ));
        }
        if (!filename.endsWith(".part") || filename.length() < 42) {
            return false;
        }
        return isUuid(filename.substring(0, 36))
            && filename.charAt(36) == '-';
    }

    private static boolean isUuid(String value) {
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    @FunctionalInterface
    interface ArtifactFileDeleter {

        boolean delete(Path path) throws java.io.IOException;
    }

    private Path resolveSource(UUID projectId, UUID runId) throws Exception {
        Path source = resolveRunDirectory(projectId, runId).resolve("source.pqga");
        if (Files.exists(source, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(source)) {
            throw new IllegalArgumentException("Push Quality source artifact cannot be a symbolic link");
        }
        return source;
    }

    private Path resolveNormalized(UUID projectId, UUID runId, UUID rowId) throws Exception {
        Objects.requireNonNull(rowId, "rowId");
        Path rows = resolveRunDirectory(projectId, runId).resolve("rows").normalize();
        if (Files.exists(rows, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(rows)) {
            throw new IllegalArgumentException("Push Quality row storage cannot be a symbolic link");
        }
        Files.createDirectories(rows);
        Path realRows = rows.toRealPath();
        Path expectedParent = resolveRunDirectory(projectId, runId);
        if (!realRows.getParent().equals(expectedParent)) {
            throw new IllegalArgumentException("Push Quality row artifact escaped its run boundary");
        }
        Path resolved = realRows.resolve(rowId + ".pqga").normalize();
        if (!resolved.getParent().equals(realRows)) {
            throw new IllegalArgumentException("Push Quality row artifact escaped its row boundary");
        }
        if (Files.exists(resolved, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(resolved)) {
            throw new IllegalArgumentException("Push Quality row artifact cannot be a symbolic link");
        }
        return resolved;
    }

    private Path resolveNormalizedStaging(
        UUID projectId,
        UUID runId,
        UUID leaseToken,
        UUID rowId
    ) throws Exception {
        Objects.requireNonNull(leaseToken, "leaseToken");
        Objects.requireNonNull(rowId, "rowId");
        Path runDirectory = resolveRunDirectory(projectId, runId);
        Path stagingRoot = runDirectory.resolve("rows-staging").normalize();
        if (Files.exists(stagingRoot, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(stagingRoot)) {
            throw new IllegalArgumentException(
                "Push Quality row staging cannot be a symbolic link"
            );
        }
        Files.createDirectories(stagingRoot);
        Path realStagingRoot = stagingRoot.toRealPath();
        if (!realStagingRoot.getParent().equals(runDirectory)) {
            throw new IllegalArgumentException(
                "Push Quality row staging escaped its run boundary"
            );
        }
        Path leaseDirectory = realStagingRoot.resolve(leaseToken.toString())
            .normalize();
        if (Files.exists(leaseDirectory, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(leaseDirectory)) {
            throw new IllegalArgumentException(
                "Push Quality lease staging cannot be a symbolic link"
            );
        }
        Files.createDirectories(leaseDirectory);
        Path realLeaseDirectory = leaseDirectory.toRealPath();
        if (!realLeaseDirectory.getParent().equals(realStagingRoot)) {
            throw new IllegalArgumentException(
                "Push Quality lease staging escaped its boundary"
            );
        }
        Path resolved = realLeaseDirectory.resolve(rowId + ".pqga").normalize();
        if (!resolved.getParent().equals(realLeaseDirectory)) {
            throw new IllegalArgumentException(
                "Push Quality staged row escaped its lease boundary"
            );
        }
        if (Files.exists(resolved, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(resolved)) {
            throw new IllegalArgumentException(
                "Push Quality staged row cannot be a symbolic link"
            );
        }
        return resolved;
    }

    private void deleteEmptyStagingDirectories(
        UUID projectId,
        UUID runId,
        UUID leaseToken
    ) throws Exception {
        Path sample = resolveNormalizedStaging(
            projectId,
            runId,
            leaseToken,
            UUID.fromString("00000000-0000-0000-0000-000000000000")
        );
        Path leaseDirectory = sample.getParent();
        Path stagingRoot = leaseDirectory.getParent();
        try {
            Files.deleteIfExists(leaseDirectory);
        } catch (DirectoryNotEmptyException ignored) {
            return;
        }
        try {
            Files.deleteIfExists(stagingRoot);
        } catch (DirectoryNotEmptyException ignored) {
            // Another lease still owns quarantined rows.
        }
    }

    private Path resolveExport(UUID projectId, UUID runId, UUID exportId)
        throws Exception {
        Objects.requireNonNull(exportId, "exportId");
        Path exports = resolveRunDirectory(projectId, runId)
            .resolve("exports")
            .normalize();
        if (Files.exists(exports, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(exports)) {
            throw new IllegalArgumentException(
                "Push Quality export storage cannot be a symbolic link"
            );
        }
        Files.createDirectories(exports);
        Path realExports = exports.toRealPath();
        Path expectedParent = resolveRunDirectory(projectId, runId);
        if (!realExports.getParent().equals(expectedParent)) {
            throw new IllegalArgumentException(
                "Push Quality export escaped its run boundary"
            );
        }
        Path resolved = realExports.resolve(exportId + ".pqga").normalize();
        if (!resolved.getParent().equals(realExports)) {
            throw new IllegalArgumentException(
                "Push Quality export escaped its storage boundary"
            );
        }
        if (Files.exists(resolved, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(resolved)) {
            throw new IllegalArgumentException(
                "Push Quality export cannot be a symbolic link"
            );
        }
        return resolved;
    }

    private Path resolveEphemeralExport(
        UUID projectId,
        UUID runId,
        UUID spoolId
    ) throws Exception {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(spoolId, "spoolId");
        Path root = properties.root();
        if (Files.exists(root, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(root)) {
            throw new IllegalArgumentException(
                "Push Quality storage root cannot be a symbolic link"
            );
        }
        Files.createDirectories(root);
        Path realRoot = root.toRealPath();
        Path spoolRoot = realRoot.resolve("ephemeral-exports").normalize();
        if (Files.exists(spoolRoot, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(spoolRoot)) {
            throw new IllegalArgumentException(
                "Push Quality ephemeral export storage cannot be a symbolic link"
            );
        }
        Files.createDirectories(spoolRoot);
        Path realSpoolRoot = spoolRoot.toRealPath();
        if (!realSpoolRoot.getParent().equals(realRoot)) {
            throw new IllegalArgumentException(
                "Push Quality ephemeral export escaped its storage boundary"
            );
        }
        Path projectDirectory = realSpoolRoot.resolve(
            projectId.toString()
        ).normalize();
        if (Files.exists(projectDirectory, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(projectDirectory)) {
            throw new IllegalArgumentException(
                "Push Quality ephemeral project storage cannot be a symbolic link"
            );
        }
        Files.createDirectories(projectDirectory);
        Path realProjectDirectory = projectDirectory.toRealPath();
        if (!realProjectDirectory.getParent().equals(realSpoolRoot)) {
            throw new IllegalArgumentException(
                "Push Quality ephemeral export escaped its project boundary"
            );
        }
        Path runDirectory = realProjectDirectory.resolve(
            runId.toString()
        ).normalize();
        if (Files.exists(runDirectory, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(runDirectory)) {
            throw new IllegalArgumentException(
                "Push Quality ephemeral run storage cannot be a symbolic link"
            );
        }
        Files.createDirectories(runDirectory);
        Path realRunDirectory = runDirectory.toRealPath();
        if (!realRunDirectory.getParent().equals(realProjectDirectory)) {
            throw new IllegalArgumentException(
                "Push Quality ephemeral export escaped its run boundary"
            );
        }
        Path resolved = realRunDirectory.resolve(
            spoolId + ".pqga"
        ).normalize();
        if (!resolved.getParent().equals(realRunDirectory)) {
            throw new IllegalArgumentException(
                "Push Quality ephemeral export escaped its storage boundary"
            );
        }
        if (Files.exists(resolved, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(resolved)) {
            throw new IllegalArgumentException(
                "Push Quality ephemeral export cannot be a symbolic link"
            );
        }
        return resolved;
    }

    private Path resolveRunDirectory(UUID projectId, UUID runId) throws Exception {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        Path root = properties.root();
        if (Files.exists(root, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(root)) {
            throw new IllegalArgumentException(
                "Push Quality storage root cannot be a symbolic link"
            );
        }
        Files.createDirectories(root);
        if (Files.isSymbolicLink(root)) {
            throw new IllegalArgumentException(
                "Push Quality storage root cannot be a symbolic link"
            );
        }
        Path realRoot = root.toRealPath();
        Path projectDirectory = realRoot.resolve(projectId.toString()).normalize();
        if (Files.exists(projectDirectory, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(projectDirectory)) {
            throw new IllegalArgumentException("Push Quality project storage cannot be a symbolic link");
        }
        Files.createDirectories(projectDirectory);
        Path realProjectDirectory = projectDirectory.toRealPath();
        if (!realProjectDirectory.getParent().equals(realRoot)) {
            throw new IllegalArgumentException("Push Quality artifact escaped its project boundary");
        }
        Path runDirectory = realProjectDirectory.resolve(runId.toString()).normalize();
        if (Files.exists(runDirectory, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(runDirectory)) {
            throw new IllegalArgumentException("Push Quality run storage cannot be a symbolic link");
        }
        Files.createDirectories(runDirectory);
        Path realRunDirectory = runDirectory.toRealPath();
        if (!realRunDirectory.getParent().equals(realProjectDirectory)) {
            throw new IllegalArgumentException("Push Quality artifact escaped its project boundary");
        }
        return realRunDirectory;
    }

    private Path resolveGoldenSource(
        UUID projectId,
        UUID programId,
        UUID sourceItemId
    ) throws Exception {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(programId, "programId");
        Objects.requireNonNull(sourceItemId, "sourceItemId");
        Path root = properties.root();
        if (Files.exists(root, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(root)) {
            throw new IllegalArgumentException(
                "Push Quality storage root cannot be a symbolic link"
            );
        }
        Files.createDirectories(root);
        Path realRoot = root.toRealPath();
        Path projectDirectory = realRoot.resolve(projectId.toString()).normalize();
        rejectSymbolicLink(projectDirectory, "Golden project storage");
        Files.createDirectories(projectDirectory);
        Path realProject = projectDirectory.toRealPath();
        if (!realProject.getParent().equals(realRoot)) {
            throw new IllegalArgumentException(
                "Golden source artifact escaped its project boundary"
            );
        }
        Path goldenDirectory = realProject.resolve("golden").normalize();
        rejectSymbolicLink(goldenDirectory, "Golden storage");
        Files.createDirectories(goldenDirectory);
        Path realGolden = goldenDirectory.toRealPath();
        if (!realGolden.getParent().equals(realProject)) {
            throw new IllegalArgumentException(
                "Golden source artifact escaped its project boundary"
            );
        }
        Path programDirectory = realGolden.resolve(programId.toString()).normalize();
        rejectSymbolicLink(programDirectory, "Golden program storage");
        Files.createDirectories(programDirectory);
        Path realProgram = programDirectory.toRealPath();
        if (!realProgram.getParent().equals(realGolden)) {
            throw new IllegalArgumentException(
                "Golden source artifact escaped its program boundary"
            );
        }
        Path sourceDirectory = realProgram.resolve("source").normalize();
        rejectSymbolicLink(sourceDirectory, "Golden source storage");
        Files.createDirectories(sourceDirectory);
        Path realSource = sourceDirectory.toRealPath();
        if (!realSource.getParent().equals(realProgram)) {
            throw new IllegalArgumentException(
                "Golden source artifact escaped its source boundary"
            );
        }
        Path artifact = realSource.resolve(sourceItemId + ".pqga").normalize();
        if (!artifact.getParent().equals(realSource)) {
            throw new IllegalArgumentException(
                "Golden source artifact escaped its source boundary"
            );
        }
        rejectSymbolicLink(artifact, "Golden source artifact");
        return artifact;
    }

    private static void rejectSymbolicLink(Path value, String label) {
        if (Files.exists(value, LinkOption.NOFOLLOW_LINKS)
            && Files.isSymbolicLink(value)) {
            throw new IllegalArgumentException(
                label + " cannot be a symbolic link"
            );
        }
    }

    private static Cipher cipher(
        int mode,
        byte[] key,
        byte[] iv,
        UUID projectId,
        UUID runId,
        String artifactClass,
        UUID rowId
    ) throws Exception {
        Cipher cipher = PushQualityAesGcmCipher.create(
            mode,
            key,
            iv,
            MAGIC,
            uuidBytes(projectId),
            uuidBytes(runId),
            artifactClass.getBytes(StandardCharsets.US_ASCII)
        );
        if (rowId != null) {
            cipher.updateAAD(uuidBytes(rowId));
        }
        return cipher;
    }

    private static byte[] uuidBytes(UUID value) {
        return ByteBuffer.allocate(16)
            .putLong(value.getMostSignificantBits())
            .putLong(value.getLeastSignificantBits())
            .array();
    }

    private final class EncryptedSink {

        private final UUID projectId;
        private final UUID runId;
        private final Path partial;
        private final Path completed;
        private final MessageDigest digest;
        private final OutputStream encrypted;
        private long byteCount;
        private boolean finished;

        private EncryptedSink(
            UUID projectId,
            UUID runId,
            byte[] key,
            Path partial,
            Path completed
        ) throws Exception {
            this.projectId = projectId;
            this.runId = runId;
            this.partial = partial;
            this.completed = completed;
            this.digest = MessageDigest.getInstance("SHA-256");
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            OutputStream file = Files.newOutputStream(partial);
            try {
                file.write(MAGIC);
                file.write(iv);
                this.encrypted = new CipherOutputStream(
                    file,
                    cipher(
                        Cipher.ENCRYPT_MODE,
                        key,
                        iv,
                        projectId,
                        runId,
                        SOURCE_CLASS,
                        null
                    )
                );
            } catch (Exception exception) {
                file.close();
                Files.deleteIfExists(partial);
                throw exception;
            }
        }

        private void write(DataBuffer buffer) {
            try {
                int readable = buffer.readableByteCount();
                if (readable > PushQualityStorageProperties.MAX_UPLOAD_BYTES - byteCount) {
                    throw new PayloadTooLargeException(PushQualityStorageProperties.MAX_UPLOAD_BYTES);
                }
                byte[] bytes = new byte[readable];
                buffer.read(bytes);
                encrypted.write(bytes);
                digest.update(bytes);
                byteCount += readable;
            } catch (RuntimeException runtimeException) {
                throw runtimeException;
            } catch (Exception exception) {
                throw new IllegalStateException("Push Quality artifact write failed", exception);
            } finally {
                DataBufferUtils.release(buffer);
            }
        }

        private StoredArtifact finish() throws Exception {
            if (byteCount == 0) {
                throw new IllegalArgumentException("CSV file must not be empty");
            }
            encrypted.close();
            moveAtomically(partial, completed);
            finished = true;
            return new StoredArtifact(
                "pushquality://projects/" + projectId + "/runs/" + runId + "/source",
                HexFormat.of().formatHex(digest.digest()),
                byteCount
            );
        }

        private void closeQuietly() {
            if (!finished) {
                abort();
            }
        }

        private void abort() {
            try {
                encrypted.close();
            } catch (Exception ignored) {
                // The original failure is preserved.
            }
            try {
                Files.deleteIfExists(partial);
                if (!finished) {
                    Files.deleteIfExists(completed);
                }
            } catch (Exception ignored) {
                // Cleanup is best effort; retention reconciliation will retry.
            }
        }
    }

    private static void moveAtomically(Path source, Path target) throws Exception {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void moveAtomicallyNew(Path source, Path target) throws Exception {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target);
        }
    }

    static byte[] encodeNormalizedV2(NormalizedContent content)
        throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.write(NORMALIZED_PAYLOAD_MAGIC);
            writeString(output, content.title());
            writeString(output, content.description());
            writeString(output, optionalText(content.insightTitle()));
            writeString(output, optionalText(content.insightDescription()));
        }
        return bytes.toByteArray();
    }

    static NormalizedContent decodeNormalizedV2(InputStream source)
        throws Exception {
        DataInputStream input = source instanceof DataInputStream dataInput
            ? dataInput
            : new DataInputStream(source);
        byte[] payloadMagic = input.readNBytes(NORMALIZED_PAYLOAD_MAGIC.length);
        if (!MessageDigest.isEqual(NORMALIZED_PAYLOAD_MAGIC, payloadMagic)) {
            throw new IllegalStateException(
                "Normalized row artifact schema is not v2"
            );
        }
        NormalizedContent content = new NormalizedContent(
            readString(input),
            readString(input),
            readString(input),
            readString(input)
        );
        if (input.read() != -1) {
            throw new IllegalStateException(
                "Normalized row artifact has trailing data"
            );
        }
        return content;
    }

    private static void writeString(DataOutputStream output, String value) throws Exception {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > ApacheCommonsPushCsvParser.MAX_FIELD_BYTES) {
            throw new IllegalArgumentException("Normalized content field exceeds the CSV contract");
        }
        output.writeInt(bytes.length);
        output.write(bytes);
    }

    private static String optionalText(String value) {
        return value == null ? "" : value;
    }

    private static String readString(DataInputStream input) throws Exception {
        int length = input.readInt();
        if (length < 0 || length > ApacheCommonsPushCsvParser.MAX_FIELD_BYTES) {
            throw new IllegalStateException("Normalized row field length is invalid");
        }
        byte[] bytes = input.readNBytes(length);
        if (bytes.length != length) {
            throw new IllegalStateException("Normalized row field is truncated");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
    }

    private static final class DigestCountingOutputStream extends OutputStream {

        private final OutputStream delegate;
        private final MessageDigest digest;
        private long byteCount;

        private DigestCountingOutputStream(
            OutputStream delegate,
            MessageDigest digest
        ) {
            this.delegate = delegate;
            this.digest = digest;
        }

        @Override
        public void write(int value) throws java.io.IOException {
            delegate.write(value);
            digest.update((byte) value);
            byteCount++;
        }

        @Override
        public void write(byte[] bytes, int offset, int length)
            throws java.io.IOException {
            Objects.checkFromIndexSize(offset, length, bytes.length);
            delegate.write(bytes, offset, length);
            digest.update(bytes, offset, length);
            byteCount += length;
        }

        @Override
        public void flush() throws java.io.IOException {
            delegate.flush();
        }

        @Override
        public void close() throws java.io.IOException {
            delegate.close();
        }

        private long byteCount() {
            return byteCount;
        }
    }
}
