package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactCoordinate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactKind;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactCleanupConfirmation;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactOrphanCandidate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactOrphanCutoff;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactOrphanCursor;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactPathCoordinate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .StoredSemanticArtifact;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import javax.crypto.Cipher;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.UUID;

/**
 * Dedicated AES-256-GCM store for bounded semantic inputs/results. Locators are
 * opaque and never expose source text.
 */
@Component
public final class EncryptedFilesystemPushSemanticArtifactStore
        implements PushSemanticPrivateArtifactPort {

    private static final byte[] MAGIC = {'P', 'Q', 'S', 'A', 1};
    private static final int IV_BYTES = 12;
    private static final int MAX_PARTIAL_FILES_PER_ARTIFACT = 64;

    private final PushQualityStorageProperties properties;
    private final SecureRandom random = new SecureRandom();

    public EncryptedFilesystemPushSemanticArtifactStore(
            PushQualityStorageProperties properties
    ) {
        this.properties = Objects.requireNonNull(
                properties,
                "properties"
        );
    }

    @Override
    public Mono<StoredSemanticArtifact> store(
            SemanticArtifactCoordinate coordinate,
            byte[] plaintext
    ) {
        byte[] privateCopy = payload(plaintext);
        return Mono.fromCallable(() -> storeBlocking(
                        Objects.requireNonNull(coordinate, "coordinate"),
                        privateCopy
                ))
                .subscribeOn(Schedulers.boundedElastic())
                .doFinally(ignored -> Arrays.fill(privateCopy, (byte) 0));
    }

    @Override
    public Mono<byte[]> read(
            SemanticArtifactCoordinate coordinate,
            StoredSemanticArtifact stored
    ) {
        return Mono.fromCallable(() -> readBlocking(
                        Objects.requireNonNull(coordinate, "coordinate"),
                        Objects.requireNonNull(stored, "stored")
                ))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<Void> delete(
            SemanticArtifactCoordinate coordinate,
            StoredSemanticArtifact stored
    ) {
        return Mono.fromRunnable(() -> deleteBlocking(
                        Objects.requireNonNull(coordinate, "coordinate"),
                        Objects.requireNonNull(stored, "stored")
                ))
                .subscribeOn(Schedulers.boundedElastic())
                .then();
    }

    @Override
    public Mono<Void> deleteRetained(
            SemanticArtifactPathCoordinate coordinate,
            SemanticArtifactCleanupConfirmation confirmation
    ) {
        Objects.requireNonNull(coordinate, "coordinate");
        Objects.requireNonNull(confirmation, "confirmation");
        if (!coordinate.artifactId().equals(confirmation.artifactId())) {
            return Mono.error(new IllegalArgumentException(
                    "Semantic cleanup confirmation binding mismatch"
            ));
        }
        return Mono.fromRunnable(() -> deletePathBlocking(coordinate))
                .subscribeOn(Schedulers.boundedElastic())
                .then();
    }

    @Override
    public Mono<List<SemanticArtifactOrphanCandidate>> findOrphanCandidates(
            SemanticArtifactOrphanCutoff cutoff
    ) {
        Objects.requireNonNull(cutoff, "cutoff");
        return Mono.fromCallable(() -> findOrphanCandidatesBlocking(cutoff))
                .subscribeOn(Schedulers.boundedElastic());
    }

    private StoredSemanticArtifact storeBlocking(
            SemanticArtifactCoordinate coordinate,
            byte[] plaintext
    ) throws Exception {
        Path target = path(coordinate);
        String digest = sha256(plaintext);
        String locator = locator(coordinate);
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            StoredSemanticArtifact expected = new StoredSemanticArtifact(
                    locator,
                    digest,
                    plaintext.length
            );
            byte[] existing;
            try {
                existing = readBlocking(coordinate, expected);
            } catch (IllegalStateException mismatch) {
                throw new IllegalStateException(
                        "semantic artifact idempotency mismatch",
                        mismatch
                );
            }
            try {
                if (!MessageDigest.isEqual(existing, plaintext)) {
                    throw new IllegalStateException(
                            "semantic artifact idempotency mismatch"
                    );
                }
            } finally {
                Arrays.fill(existing, (byte) 0);
            }
            return expected;
        }
        Path directory = target.getParent();
        Files.createDirectories(directory);
        rejectSymlink(directory);
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        byte[] ciphertext = encrypt(coordinate, plaintext, iv);
        ByteBuffer file = ByteBuffer.allocate(
                MAGIC.length + IV_BYTES + ciphertext.length
        );
        file.put(MAGIC).put(iv).put(ciphertext);
        Path temporary = directory.resolve(
                "." + target.getFileName() + "." + UUID.randomUUID() + ".tmp"
        );
        try {
            Files.write(temporary, file.array());
            try {
                Files.move(
                        temporary,
                        target,
                        StandardCopyOption.ATOMIC_MOVE
                );
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, target);
            }
        } catch (java.nio.file.FileAlreadyExistsException conflict) {
            Files.deleteIfExists(temporary);
            return storeBlocking(coordinate, plaintext);
        } finally {
            Files.deleteIfExists(temporary);
            Arrays.fill(iv, (byte) 0);
            Arrays.fill(ciphertext, (byte) 0);
            Arrays.fill(file.array(), (byte) 0);
        }
        return new StoredSemanticArtifact(
                locator,
                digest,
                plaintext.length
        );
    }

    private byte[] readBlocking(
            SemanticArtifactCoordinate coordinate,
            StoredSemanticArtifact stored
    ) throws Exception {
        if (!stored.locator().equals(locator(coordinate))) {
            throw new IllegalArgumentException(
                    "semantic artifact locator binding mismatch"
            );
        }
        Path path = path(coordinate);
        rejectSymlink(path.getParent());
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException(
                    "semantic artifact is unavailable"
            );
        }
        byte[] encoded = Files.readAllBytes(path);
        try {
            if (encoded.length < MAGIC.length + IV_BYTES + 16
                    || !Arrays.equals(
                    Arrays.copyOfRange(encoded, 0, MAGIC.length),
                    MAGIC
            )) {
                throw new IllegalStateException(
                        "semantic artifact envelope is invalid"
                );
            }
            byte[] iv = Arrays.copyOfRange(
                    encoded,
                    MAGIC.length,
                    MAGIC.length + IV_BYTES
            );
            byte[] ciphertext = Arrays.copyOfRange(
                    encoded,
                    MAGIC.length + IV_BYTES,
                    encoded.length
            );
            byte[] plaintext;
            try {
                plaintext = decrypt(coordinate, ciphertext, iv);
            } finally {
                Arrays.fill(iv, (byte) 0);
                Arrays.fill(ciphertext, (byte) 0);
            }
            if (plaintext.length != stored.plaintextBytes()
                    || !stored.plaintextSha256().equals(
                    sha256(plaintext)
            )) {
                Arrays.fill(plaintext, (byte) 0);
                throw new IllegalStateException(
                        "semantic artifact integrity mismatch"
                );
            }
            return plaintext;
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
    }

    private void deleteBlocking(
            SemanticArtifactCoordinate coordinate,
            StoredSemanticArtifact stored
    ) {
        if (!stored.locator().equals(locator(coordinate))) {
            throw new IllegalArgumentException(
                    "semantic artifact locator binding mismatch"
            );
        }
        deletePathBlocking(coordinate.pathCoordinate());
    }

    private void deletePathBlocking(
            SemanticArtifactPathCoordinate coordinate
    ) {
        try {
            Path path = path(coordinate);
            Path directory = path.getParent();
            rejectSymlink(directory);
            if (Files.isSymbolicLink(path)) {
                throw new IllegalStateException(
                        "semantic artifact symlink is forbidden"
                );
            }
            List<Path> partials = partialFiles(
                    directory,
                    coordinate.artifactId()
            );
            Files.deleteIfExists(path);
            for (Path partial : partials) {
                Files.deleteIfExists(partial);
            }
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "semantic artifact cleanup failed",
                    exception
            );
        }
    }

    private List<SemanticArtifactOrphanCandidate>
            findOrphanCandidatesBlocking(
                    SemanticArtifactOrphanCutoff cutoff
            ) throws Exception {
        Path storageRoot = properties.root();
        if (!Files.exists(storageRoot, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        rejectSymlink(storageRoot);
        Path projectsRoot = storageRoot.resolve("projects").normalize();
        if (!Files.exists(projectsRoot, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        requireDirectory(projectsRoot, storageRoot, "projects");
        Comparator<SemanticArtifactOrphanCandidate> order =
                Comparator.comparing(SemanticArtifactOrphanCandidate::cursor);
        PriorityQueue<SemanticArtifactOrphanCandidate> candidates =
                new PriorityQueue<>(cutoff.limit(), order.reversed());
        try (var projects = Files.newDirectoryStream(projectsRoot)) {
            for (Path projectEntry : projects) {
                UUID projectId = exactUuid(projectEntry);
                requireDirectory(projectEntry, projectsRoot, "project");
                Path runsRoot = projectEntry.resolve("runs").normalize();
                if (!Files.exists(runsRoot, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                requireDirectory(runsRoot, projectEntry, "runs");
                discoverRuns(
                        projectId,
                        runsRoot,
                        cutoff,
                        candidates
                );
            }
        }
        return candidates.stream().sorted(order).toList();
    }

    private void discoverRuns(
            UUID projectId,
            Path runsRoot,
            SemanticArtifactOrphanCutoff cutoff,
            PriorityQueue<SemanticArtifactOrphanCandidate> candidates
    ) throws Exception {
        try (var runs = Files.newDirectoryStream(runsRoot)) {
            for (Path runEntry : runs) {
                UUID runId = exactUuid(runEntry);
                requireDirectory(runEntry, runsRoot, "run");
                Path semanticRoot = runEntry.resolve("semantic").normalize();
                if (!Files.exists(semanticRoot, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                requireDirectory(semanticRoot, runEntry, "semantic");
                discoverKind(
                        projectId,
                        runId,
                        semanticRoot,
                        SemanticArtifactKind.BATCH_INPUT,
                        cutoff,
                        candidates
                );
                discoverKind(
                        projectId,
                        runId,
                        semanticRoot,
                        SemanticArtifactKind.STAGE_RESULT,
                        cutoff,
                        candidates
                );
            }
        }
    }

    private static void discoverKind(
            UUID projectId,
            UUID runId,
            Path semanticRoot,
            SemanticArtifactKind kind,
            SemanticArtifactOrphanCutoff cutoff,
            PriorityQueue<SemanticArtifactOrphanCandidate> candidates
    ) throws Exception {
        Path directory = semanticRoot.resolve(directory(kind)).normalize();
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        requireDirectory(directory, semanticRoot, directory(kind));
        Map<UUID, Instant> newestByArtifact = new HashMap<>();
        try (var artifacts = Files.newDirectoryStream(directory)) {
            for (Path artifact : artifacts) {
                if (Files.isSymbolicLink(artifact)
                        || !Files.isRegularFile(
                        artifact,
                        LinkOption.NOFOLLOW_LINKS
                )) {
                    throw new IllegalStateException(
                            "Semantic artifact candidate must be a regular file"
                    );
                }
                String filename = artifact.getFileName().toString();
                UUID artifactId = artifactId(filename);
                Instant lastModifiedAt = Files.getLastModifiedTime(
                        artifact,
                        LinkOption.NOFOLLOW_LINKS
                ).toInstant();
                newestByArtifact.merge(
                        artifactId,
                        lastModifiedAt,
                        (left, right) -> left.isAfter(right) ? left : right
                );
            }
        }
        for (Map.Entry<UUID, Instant> entry : newestByArtifact.entrySet()) {
            if (entry.getValue().isAfter(cutoff.lastModifiedAtOrBefore())) {
                continue;
            }
                considerCandidate(
                        new SemanticArtifactOrphanCandidate(
                                new SemanticArtifactPathCoordinate(
                                        projectId,
                                        runId,
                                        kind,
                                        entry.getKey()
                                ),
                                entry.getValue()
                        ),
                        cutoff,
                        candidates
                );
        }
    }

    private static List<Path> partialFiles(
            Path directory,
            UUID artifactId
    ) throws Exception {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        requireDirectory(
                directory,
                directory.getParent(),
                "artifact"
        );
        List<Path> result = new ArrayList<>();
        String glob = "." + artifactId + ".*.tmp";
        try (var partials = Files.newDirectoryStream(directory, glob)) {
            for (Path partial : partials) {
                if (Files.isSymbolicLink(partial)
                        || !Files.isRegularFile(
                        partial,
                        LinkOption.NOFOLLOW_LINKS
                )
                        || !artifactId.equals(artifactId(
                        partial.getFileName().toString()
                ))) {
                    throw new IllegalStateException(
                            "Semantic partial artifact is invalid"
                    );
                }
                if (result.size() == MAX_PARTIAL_FILES_PER_ARTIFACT) {
                    throw new IllegalStateException(
                            "Semantic partial artifact cleanup is unbounded"
                    );
                }
                result.add(partial);
            }
        }
        return List.copyOf(result);
    }

    private static UUID artifactId(String filename) {
        if (filename.endsWith(".bin")) {
            return canonicalUuid(filename.substring(
                    0,
                    filename.length() - ".bin".length()
            ));
        }
        if (filename.startsWith(".") && filename.endsWith(".tmp")) {
            String coordinate = filename.substring(
                    1,
                    filename.length() - ".tmp".length()
            );
            int separator = coordinate.indexOf('.');
            if (separator > 0
                    && separator == coordinate.lastIndexOf('.')) {
                UUID artifactId = canonicalUuid(
                        coordinate.substring(0, separator)
                );
                canonicalUuid(coordinate.substring(separator + 1));
                return artifactId;
            }
        }
        throw new IllegalStateException(
                "Semantic artifact namespace contains an unknown file"
        );
    }

    private static void considerCandidate(
            SemanticArtifactOrphanCandidate candidate,
            SemanticArtifactOrphanCutoff cutoff,
            PriorityQueue<SemanticArtifactOrphanCandidate> candidates
    ) {
        SemanticArtifactOrphanCursor cursor = candidate.cursor();
        if (cutoff.afterExclusive() != null
                && cursor.compareTo(cutoff.afterExclusive()) <= 0) {
            return;
        }
        if (candidates.size() < cutoff.limit()) {
            candidates.add(candidate);
            return;
        }
        SemanticArtifactOrphanCandidate greatest = candidates.peek();
        if (greatest != null
                && cursor.compareTo(greatest.cursor()) < 0) {
            candidates.remove();
            candidates.add(candidate);
        }
    }

    private byte[] encrypt(
            SemanticArtifactCoordinate coordinate,
            byte[] plaintext,
            byte[] iv
    ) throws Exception {
        byte[] key = properties.requireEncryptionKey();
        try {
            Cipher cipher = PushQualityAesGcmCipher.create(
                    Cipher.ENCRYPT_MODE,
                    key,
                    iv,
                    aad(coordinate)
            );
            return cipher.doFinal(plaintext);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    private byte[] decrypt(
            SemanticArtifactCoordinate coordinate,
            byte[] ciphertext,
            byte[] iv
    ) throws Exception {
        byte[] key = properties.requireEncryptionKey();
        try {
            Cipher cipher = PushQualityAesGcmCipher.create(
                    Cipher.DECRYPT_MODE,
                    key,
                    iv,
                    aad(coordinate)
            );
            return cipher.doFinal(ciphertext);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    private Path path(SemanticArtifactCoordinate coordinate) {
        return path(coordinate.pathCoordinate());
    }

    private Path path(SemanticArtifactPathCoordinate coordinate) {
        Path root = properties.root();
        Path result = root.resolve("projects")
                .resolve(coordinate.projectId().toString())
                .resolve("runs")
                .resolve(coordinate.runId().toString())
                .resolve("semantic")
                .resolve(directory(coordinate.kind()))
                .resolve(coordinate.artifactId() + ".bin")
                .toAbsolutePath()
                .normalize();
        return PushQualityFilesystemPath.confined(
                root,
                result,
                "Semantic artifact path"
        );
    }

    private static String locator(
            SemanticArtifactCoordinate coordinate
    ) {
        return coordinate.pathCoordinate().locator();
    }

    private static String directory(SemanticArtifactKind kind) {
        return kind == SemanticArtifactKind.BATCH_INPUT
                ? "batches"
                : "results";
    }

    private static byte[] aad(
            SemanticArtifactCoordinate coordinate
    ) {
        String value = "push-semantic-artifact-v1"
                + "|" + coordinate.projectId()
                + "|" + coordinate.runId()
                + "|" + coordinate.semanticBatchId()
                + "|" + coordinate.taskType()
                + "|" + coordinate.kind()
                + "|" + coordinate.artifactId()
                + "|" + Objects.toString(
                coordinate.stageAttemptId(),
                "-"
        );
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static void rejectSymlink(Path directory) throws Exception {
        PushQualityFilesystemPath.rejectSymlinkChain(
                directory,
                "Semantic artifact directory"
        );
    }

    private static void requireDirectory(
            Path directory,
            Path parent,
            String label
    ) throws Exception {
        Path normalized = directory.toAbsolutePath().normalize();
        Path normalizedParent = parent.toAbsolutePath().normalize();
        if (!normalized.getParent().equals(normalizedParent)
                || Files.isSymbolicLink(normalized)
                || !Files.isDirectory(
                normalized,
                LinkOption.NOFOLLOW_LINKS
        )) {
            throw new IllegalStateException(
                    "Semantic " + label + " namespace is invalid"
            );
        }
    }

    private static UUID exactUuid(Path entry) {
        return canonicalUuid(entry.getFileName().toString());
    }

    private static UUID canonicalUuid(String candidate) {
        try {
            UUID value = UUID.fromString(candidate);
            if (!value.toString().equals(candidate)) {
                throw new IllegalArgumentException();
            }
            return value;
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Semantic artifact namespace contains a non-canonical UUID",
                    exception
            );
        }
    }

    private static byte[] payload(byte[] value) {
        if (value == null
                || value.length < 1
                || value.length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException(
                    "semantic artifact payload size is invalid"
            );
        }
        return value.clone();
    }

    private static String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
        );
    }
}
