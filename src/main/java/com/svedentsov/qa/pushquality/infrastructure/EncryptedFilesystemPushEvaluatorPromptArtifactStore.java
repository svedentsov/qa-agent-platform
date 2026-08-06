package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application
        .PushEvaluatorPromptArtifactPort;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorPromptArtifactPort.EvaluatorPromptArtifactCoordinate;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorPromptArtifactPort.StoredEvaluatorPromptArtifact;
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
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .MAX_PROMPT_BYTES;

/** AES-256-GCM storage for evaluator-owned prompts outside PostgreSQL. */
@Component
public final class EncryptedFilesystemPushEvaluatorPromptArtifactStore
        implements PushEvaluatorPromptArtifactPort {

    private static final byte[] MAGIC = {'P', 'Q', 'E', 'A', 1};
    private static final int IV_BYTES = 12;

    private final PushQualityStorageProperties properties;
    private final SecureRandom random = new SecureRandom();

    public EncryptedFilesystemPushEvaluatorPromptArtifactStore(
            PushQualityStorageProperties properties
    ) {
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    @Override
    public Mono<StoredEvaluatorPromptArtifact> store(
            EvaluatorPromptArtifactCoordinate coordinate,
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
            EvaluatorPromptArtifactCoordinate coordinate,
            StoredEvaluatorPromptArtifact stored
    ) {
        return Mono.fromCallable(() -> readBlocking(
                        Objects.requireNonNull(coordinate, "coordinate"),
                        Objects.requireNonNull(stored, "stored")
                ))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<Void> delete(
            EvaluatorPromptArtifactCoordinate coordinate,
            StoredEvaluatorPromptArtifact stored
    ) {
        return Mono.fromRunnable(() -> deleteBlocking(
                        Objects.requireNonNull(coordinate, "coordinate"),
                        Objects.requireNonNull(stored, "stored")
                ))
                .subscribeOn(Schedulers.boundedElastic())
                .then();
    }

    private StoredEvaluatorPromptArtifact storeBlocking(
            EvaluatorPromptArtifactCoordinate coordinate,
            byte[] plaintext
    ) throws Exception {
        Path target = path(coordinate);
        String digest = sha256(plaintext);
        StoredEvaluatorPromptArtifact expected =
                new StoredEvaluatorPromptArtifact(
                        coordinate.locator(),
                        digest,
                        plaintext.length
                );
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            byte[] existing = readBlocking(coordinate, expected);
            try {
                if (!MessageDigest.isEqual(existing, plaintext)) {
                    throw new IllegalStateException(
                            "Evaluator prompt artifact idempotency mismatch"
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
        ByteBuffer encoded = ByteBuffer.allocate(
                MAGIC.length + IV_BYTES + ciphertext.length
        );
        encoded.put(MAGIC).put(iv).put(ciphertext);
        Path temporary = directory.resolve(
                "." + target.getFileName() + "." + UUID.randomUUID()
                        + ".tmp"
        );
        try {
            Files.write(temporary, encoded.array());
            try {
                Files.move(
                        temporary,
                        target,
                        StandardCopyOption.ATOMIC_MOVE
                );
            } catch (AtomicMoveNotSupportedException error) {
                Files.move(temporary, target);
            }
        } catch (java.nio.file.FileAlreadyExistsException conflict) {
            Files.deleteIfExists(temporary);
            return storeBlocking(coordinate, plaintext);
        } finally {
            Files.deleteIfExists(temporary);
            Arrays.fill(iv, (byte) 0);
            Arrays.fill(ciphertext, (byte) 0);
            Arrays.fill(encoded.array(), (byte) 0);
        }
        return expected;
    }

    private byte[] readBlocking(
            EvaluatorPromptArtifactCoordinate coordinate,
            StoredEvaluatorPromptArtifact stored
    ) throws Exception {
        if (!coordinate.locator().equals(stored.locator())) {
            throw new IllegalArgumentException(
                    "Evaluator prompt artifact locator binding mismatch"
            );
        }
        Path target = path(coordinate);
        rejectSymlink(target.getParent());
        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException(
                    "Evaluator prompt artifact is unavailable"
            );
        }
        byte[] encoded = Files.readAllBytes(target);
        try {
            if (encoded.length < MAGIC.length + IV_BYTES + 16
                    || !Arrays.equals(
                    Arrays.copyOfRange(encoded, 0, MAGIC.length),
                    MAGIC
            )) {
                throw new IllegalStateException(
                        "Evaluator prompt artifact envelope is invalid"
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
                    || !stored.plaintextSha256().equals(sha256(plaintext))) {
                Arrays.fill(plaintext, (byte) 0);
                throw new IllegalStateException(
                        "Evaluator prompt artifact integrity mismatch"
                );
            }
            return plaintext;
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
    }

    private void deleteBlocking(
            EvaluatorPromptArtifactCoordinate coordinate,
            StoredEvaluatorPromptArtifact stored
    ) {
        if (!coordinate.locator().equals(stored.locator())) {
            throw new IllegalArgumentException(
                    "Evaluator prompt artifact locator binding mismatch"
            );
        }
        try {
            Path target = path(coordinate);
            rejectSymlink(target.getParent());
            if (Files.isSymbolicLink(target)) {
                throw new IllegalStateException(
                        "Evaluator prompt artifact symlink is forbidden"
                );
            }
            Files.deleteIfExists(target);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Evaluator prompt artifact cleanup failed",
                    error
            );
        }
    }

    private byte[] encrypt(
            EvaluatorPromptArtifactCoordinate coordinate,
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
            EvaluatorPromptArtifactCoordinate coordinate,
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

    private Path path(EvaluatorPromptArtifactCoordinate coordinate) {
        Path root = properties.root();
        Path target = root.resolve("projects")
                .resolve(coordinate.projectId().toString())
                .resolve("evaluator-prompts")
                .resolve(coordinate.evaluatorCode())
                .resolve(coordinate.artifactId() + ".bin")
                .toAbsolutePath()
                .normalize();
        return PushQualityFilesystemPath.confined(
                root,
                target,
                "Evaluator prompt artifact path"
        );
    }

    private static byte[] aad(
            EvaluatorPromptArtifactCoordinate coordinate
    ) {
        String value = "push-evaluator-prompt-artifact-v1"
                + "|" + coordinate.projectId()
                + "|" + coordinate.evaluatorCode()
                + "|" + coordinate.artifactId();
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static void rejectSymlink(Path directory) {
        PushQualityFilesystemPath.rejectSymlinkChain(
                directory,
                "Evaluator prompt artifact directory"
        );
    }

    private static byte[] payload(byte[] plaintext) {
        if (plaintext == null
                || plaintext.length < 1
                || plaintext.length > MAX_PROMPT_BYTES) {
            throw new IllegalArgumentException(
                    "Evaluator prompt artifact payload size is invalid"
            );
        }
        return plaintext.clone();
    }

    private static String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
        );
    }
}
