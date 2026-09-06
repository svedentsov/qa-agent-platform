package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/**
 * Versioned plaintext envelope for project-owned dictionaries. Historical
 * PQDA v1 envelopes are rejected. Recovery belongs to the standalone DB migration,
 * not this runtime component; there is no encryption key or decrypt mode here.
 */
@Component
public final class PushProjectDictionaryCodec {

    static final int MAX_PLAINTEXT_BYTES = 4_194_304;
    private static final byte[] PLAINTEXT_MAGIC = {'P', 'Q', 'D', 'A', 2};
    private static final int HASH_BYTES = 32;
    private static final int PLAINTEXT_HEADER_BYTES =
        PLAINTEXT_MAGIC.length + HASH_BYTES + HASH_BYTES + Integer.BYTES;

    DictionaryPayload encode(
        DictionaryArtifactCoordinate coordinate,
        byte[] plaintext
    ) {
        Objects.requireNonNull(coordinate, "coordinate");
        byte[] privateCopy = plaintext(plaintext);
        try {
            byte[] payloadHash = digest(privateCopy);
            ByteBuffer envelope = ByteBuffer.allocate(
                PLAINTEXT_HEADER_BYTES + privateCopy.length
            );
            envelope.put(PLAINTEXT_MAGIC)
                .put(digest(coordinate.aad()))
                .put(payloadHash)
                .putInt(privateCopy.length)
                .put(privateCopy);
            return new DictionaryPayload(
                envelope.array(),
                HexFormat.of().formatHex(payloadHash),
                privateCopy.length
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not encode project dictionary",
                error
            );
        } finally {
            Arrays.fill(privateCopy, (byte) 0);
        }
    }

    byte[] decode(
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
        try {
            if (startsWith(privateEnvelope, PLAINTEXT_MAGIC)) {
                return decodePlaintext(
                    coordinate,
                    privateEnvelope,
                    expectedSha256,
                    expectedBytes
                );
            }
            throw new IllegalStateException(
                "Dictionary artifact envelope is invalid"
            );
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not decode project dictionary",
                error
            );
        } finally {
            Arrays.fill(privateEnvelope, (byte) 0);
        }
    }

    private static byte[] decodePlaintext(
        DictionaryArtifactCoordinate coordinate,
        byte[] envelope,
        String expectedSha256,
        int expectedBytes
    ) throws Exception {
        if (envelope.length < PLAINTEXT_HEADER_BYTES + 2) {
            throw new IllegalStateException(
                "Dictionary plaintext envelope is truncated"
            );
        }
        ByteBuffer buffer = ByteBuffer.wrap(envelope);
        byte[] magic = new byte[PLAINTEXT_MAGIC.length];
        byte[] binding = new byte[HASH_BYTES];
        byte[] payloadHash = new byte[HASH_BYTES];
        buffer.get(magic).get(binding).get(payloadHash);
        int payloadBytes = buffer.getInt();
        if (!MessageDigest.isEqual(binding, digest(coordinate.aad()))) {
            throw new IllegalStateException(
                "Dictionary artifact coordinate binding mismatch"
            );
        }
        if (payloadBytes != expectedBytes
            || payloadBytes != buffer.remaining()) {
            throw new IllegalStateException(
                "Dictionary plaintext integrity mismatch"
            );
        }
        byte[] plaintext = new byte[payloadBytes];
        buffer.get(plaintext);
        String actualSha256 = sha256(plaintext);
        if (!MessageDigest.isEqual(payloadHash, digest(plaintext))
            || !expectedSha256.equals(actualSha256)) {
            Arrays.fill(plaintext, (byte) 0);
            throw new IllegalStateException(
                "Dictionary plaintext integrity mismatch"
            );
        }
        return plaintext;
    }

    private static boolean startsWith(byte[] value, byte[] prefix) {
        return value.length >= prefix.length && MessageDigest.isEqual(
            Arrays.copyOf(value, prefix.length),
            prefix
        );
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
        int maximumBytes = MAX_PLAINTEXT_BYTES
            + PLAINTEXT_HEADER_BYTES;
        if (value == null || value.length < PLAINTEXT_MAGIC.length
            || value.length > maximumBytes) {
            throw new IllegalArgumentException(
                "Dictionary artifact envelope size is invalid"
            );
        }
        return value.clone();
    }

    private static byte[] digest(byte[] value) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(value);
    }

    private static String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(digest(value));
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

    record DictionaryPayload(
        byte[] envelope,
        String plaintextSha256,
        int plaintextBytes
    ) {

        DictionaryPayload {
            envelope = PushProjectDictionaryCodec.envelope(envelope);
            requireDigest(plaintextSha256);
            if (plaintextBytes < 2
                || plaintextBytes > MAX_PLAINTEXT_BYTES) {
                throw new IllegalArgumentException(
                    "Dictionary plaintext size is invalid"
                );
            }
        }

        @Override
        public byte[] envelope() {
            return envelope.clone();
        }
    }
}
