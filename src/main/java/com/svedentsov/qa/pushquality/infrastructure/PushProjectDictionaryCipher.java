package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ReferenceType;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/** AES-256-GCM envelope for private project-owned dictionary payloads. */
@Component
public final class PushProjectDictionaryCipher {

    static final int MAX_PLAINTEXT_BYTES = 4_194_304;
    private static final byte[] MAGIC = {'P', 'Q', 'D', 'A', 1};
    private static final int IV_BYTES = 12;

    private final PushQualityStorageProperties properties;
    private final SecureRandom random = new SecureRandom();

    public PushProjectDictionaryCipher(
            PushQualityStorageProperties properties
    ) {
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    EncryptedDictionaryPayload encrypt(
            DictionaryArtifactCoordinate coordinate,
            byte[] plaintext
    ) {
        Objects.requireNonNull(coordinate, "coordinate");
        byte[] privateCopy = plaintext(plaintext);
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        byte[] ciphertext = null;
        try {
            ciphertext = crypt(
                    Cipher.ENCRYPT_MODE,
                    coordinate,
                    privateCopy,
                    iv
            );
            ByteBuffer envelope = ByteBuffer.allocate(
                    MAGIC.length + IV_BYTES + ciphertext.length
            );
            envelope.put(MAGIC).put(iv).put(ciphertext);
            return new EncryptedDictionaryPayload(
                    envelope.array(),
                    sha256(privateCopy),
                    privateCopy.length
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not encrypt project dictionary",
                    error
            );
        } finally {
            Arrays.fill(privateCopy, (byte) 0);
            Arrays.fill(iv, (byte) 0);
            if (ciphertext != null) {
                Arrays.fill(ciphertext, (byte) 0);
            }
        }
    }

    byte[] decrypt(
            DictionaryArtifactCoordinate coordinate,
            byte[] envelope,
            String expectedSha256,
            int expectedBytes
    ) {
        Objects.requireNonNull(coordinate, "coordinate");
        requireDigest(expectedSha256);
        if (expectedBytes < 2 || expectedBytes > MAX_PLAINTEXT_BYTES) {
            throw new IllegalArgumentException(
                    "Dictionary plaintext size is invalid"
            );
        }
        byte[] privateEnvelope = envelope(envelope);
        byte[] iv = null;
        byte[] ciphertext = null;
        try {
            ByteBuffer buffer = ByteBuffer.wrap(privateEnvelope);
            byte[] magic = new byte[MAGIC.length];
            buffer.get(magic);
            if (!Arrays.equals(magic, MAGIC)) {
                throw new IllegalStateException(
                        "Dictionary encryption envelope is invalid"
                );
            }
            iv = new byte[IV_BYTES];
            buffer.get(iv);
            ciphertext = new byte[buffer.remaining()];
            buffer.get(ciphertext);
            byte[] plaintext = crypt(
                    Cipher.DECRYPT_MODE,
                    coordinate,
                    ciphertext,
                    iv
            );
            if (plaintext.length != expectedBytes
                    || !expectedSha256.equals(sha256(plaintext))) {
                Arrays.fill(plaintext, (byte) 0);
                throw new IllegalStateException(
                        "Dictionary plaintext integrity mismatch"
                );
            }
            return plaintext;
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not decrypt project dictionary",
                    error
            );
        } finally {
            Arrays.fill(privateEnvelope, (byte) 0);
            if (iv != null) {
                Arrays.fill(iv, (byte) 0);
            }
            if (ciphertext != null) {
                Arrays.fill(ciphertext, (byte) 0);
            }
        }
    }

    private byte[] crypt(
            int mode,
            DictionaryArtifactCoordinate coordinate,
            byte[] input,
            byte[] iv
    ) throws Exception {
        byte[] key = properties.requireEncryptionKey();
        try {
            Cipher cipher = PushQualityAesGcmCipher.create(
                    mode,
                    key,
                    iv,
                    coordinate.aad()
            );
            return cipher.doFinal(input);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    private static byte[] plaintext(byte[] value) {
        if (value == null || value.length < 2
                || value.length > MAX_PLAINTEXT_BYTES) {
            throw new IllegalArgumentException(
                    "Dictionary plaintext size is invalid"
            );
        }
        return value.clone();
    }

    private static byte[] envelope(byte[] value) {
        if (value == null
                || value.length < MAGIC.length + IV_BYTES + 16
                || value.length > MAX_PLAINTEXT_BYTES
                + MAGIC.length + IV_BYTES + 16) {
            throw new IllegalArgumentException(
                    "Dictionary encryption envelope size is invalid"
            );
        }
        return value.clone();
    }

    private static String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
        );
    }

    private static void requireDigest(String value) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    "Dictionary plaintext digest is invalid"
            );
        }
    }

    record DictionaryArtifactCoordinate(
            UUID projectId,
            ReferenceType dictionaryType,
            String subjectKind,
            UUID subjectId,
            long revision,
            String contentDigest
    ) {

        DictionaryArtifactCoordinate {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(dictionaryType, "dictionaryType");
            if (!"DRAFT".equals(subjectKind)
                    && !"VERSION".equals(subjectKind)) {
                throw new IllegalArgumentException(
                        "Dictionary artifact subject kind is invalid"
                );
            }
            Objects.requireNonNull(subjectId, "subjectId");
            if (revision < 1) {
                throw new IllegalArgumentException(
                        "Dictionary artifact revision must be positive"
                );
            }
            requireDigest(contentDigest);
        }

        byte[] aad() {
            String value = "push-project-dictionary-artifact-v1"
                    + '|' + projectId
                    + '|' + dictionaryType
                    + '|' + subjectKind
                    + '|' + subjectId
                    + '|' + revision
                    + '|' + contentDigest;
            return value.getBytes(StandardCharsets.UTF_8);
        }
    }

    record EncryptedDictionaryPayload(
            byte[] ciphertext,
            String plaintextSha256,
            int plaintextBytes
    ) {

        EncryptedDictionaryPayload {
            ciphertext = envelope(ciphertext);
            requireDigest(plaintextSha256);
            if (plaintextBytes < 2
                    || plaintextBytes > MAX_PLAINTEXT_BYTES) {
                throw new IllegalArgumentException(
                        "Dictionary plaintext size is invalid"
                );
            }
        }

        @Override
        public byte[] ciphertext() {
            return ciphertext.clone();
        }
    }
}
