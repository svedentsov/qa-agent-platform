package com.svedentsov.qa.audit.export;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.DigestOutputStream;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

@Component
public final class EncryptedFilesystemAuditExportArtifactStore implements AuditExportArtifactStore {

    private static final byte[] MAGIC = {'A', 'U', 'D', 'X', 1};
    private static final int IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;

    private final AuditExportProperties properties;
    private final SecureRandom random = new SecureRandom();

    public EncryptedFilesystemAuditExportArtifactStore(AuditExportProperties properties) {
        this.properties = properties;
    }

    @Override
    public Mono<StoredArtifact> write(UUID jobId, ArtifactWriter writer) {
        return Mono.fromCallable(() -> writeBlocking(jobId, writer))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<byte[]> read(UUID jobId, String artifactRef) {
        return Mono.fromCallable(() -> readBlocking(jobId, artifactRef))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<Void> delete(UUID jobId, String artifactRef) {
        return Mono.fromRunnable(() -> {
                    try {
                        Files.deleteIfExists(resolve(jobId, artifactRef));
                    } catch (Exception exception) {
                        throw new IllegalStateException("Audit export artifact cleanup failed", exception);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic())
                .then();
    }

    @Override
    public Mono<Long> cleanupPartialsBefore(Instant cutoff) {
        return Mono.fromCallable(() -> {
                    Path root = properties.artifactRoot();
                    if (!Files.exists(root)) {
                        return 0L;
                    }
                    long deleted = 0;
                    try (var paths = Files.list(root)) {
                        for (Path path : paths.filter(candidate -> candidate.getFileName().toString().endsWith(".part"))
                                .toList()) {
                            FileTime modified = Files.getLastModifiedTime(path);
                            if (modified.toInstant().isBefore(cutoff) && Files.deleteIfExists(path)) {
                                deleted++;
                            }
                        }
                    }
                    return deleted;
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    private StoredArtifact writeBlocking(UUID jobId, ArtifactWriter writer) throws Exception {
        properties.requireEnabled();
        Files.createDirectories(properties.artifactRoot());
        String artifactRef = jobId + ".audx";
        Path completed = resolve(jobId, artifactRef);
        Path partial = resolvePartial(jobId);
        Files.deleteIfExists(partial);
        Files.deleteIfExists(completed);

        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try {
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, iv);
            ContentSummary summary;
            try (OutputStream file = Files.newOutputStream(partial)) {
                file.write(MAGIC);
                file.write(iv);
                try (OutputStream encrypted = new CipherOutputStream(file, cipher);
                     DigestOutputStream plaintext = new DigestOutputStream(encrypted, digest)) {
                    summary = writer.write(plaintext);
                }
            }
            moveAtomically(partial, completed);
            return new StoredArtifact(
                    artifactRef,
                    HexFormat.of().formatHex(digest.digest()),
                    summary.rowCount(),
                    summary.byteCount()
            );
        } catch (Exception exception) {
            Files.deleteIfExists(partial);
            Files.deleteIfExists(completed);
            throw exception;
        }
    }

    private byte[] readBlocking(UUID jobId, String artifactRef) throws Exception {
        properties.requireEnabled();
        Path path = resolve(jobId, artifactRef);
        try (InputStream file = Files.newInputStream(path)) {
            byte[] magic = file.readNBytes(MAGIC.length);
            if (!MessageDigest.isEqual(MAGIC, magic)) {
                throw new IllegalStateException("Audit export artifact header is invalid");
            }
            byte[] iv = file.readNBytes(IV_BYTES);
            if (iv.length != IV_BYTES) {
                throw new IllegalStateException("Audit export artifact IV is missing");
            }
            try (InputStream plaintext = new CipherInputStream(file, cipher(Cipher.DECRYPT_MODE, iv));
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                long count = 0;
                int read;
                while ((read = plaintext.read(buffer)) >= 0) {
                    count += read;
                    if (count > properties.maxBytes()) {
                        throw AuditExportException.limitExceeded();
                    }
                    output.write(buffer, 0, read);
                }
                return output.toByteArray();
            }
        }
    }

    private Cipher cipher(int mode, byte[] iv) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(properties.encryptionKey(), "AES"),
                new GCMParameterSpec(GCM_TAG_BITS, iv));
        cipher.updateAAD(MAGIC);
        return cipher;
    }

    private Path resolve(UUID jobId, String artifactRef) {
        String expected = jobId + ".audx";
        if (!expected.equals(artifactRef)) {
            throw new IllegalArgumentException("Invalid Audit export artifact reference");
        }
        Path resolved = properties.artifactRoot().resolve(expected).normalize();
        if (!resolved.getParent().equals(properties.artifactRoot())) {
            throw new IllegalArgumentException("Audit export artifact escaped its root");
        }
        return resolved;
    }

    private Path resolvePartial(UUID jobId) {
        Path resolved = properties.artifactRoot().resolve(jobId + ".part").normalize();
        if (!resolved.getParent().equals(properties.artifactRoot())) {
            throw new IllegalArgumentException("Audit export partial escaped its root");
        }
        return resolved;
    }

    private static void moveAtomically(Path source, Path target) throws Exception {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
