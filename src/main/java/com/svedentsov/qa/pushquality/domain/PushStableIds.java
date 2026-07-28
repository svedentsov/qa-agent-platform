package com.svedentsov.qa.pushquality.domain;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

/**
 * Stable, retry-safe identifiers for facts produced by a Push Quality run.
 */
public final class PushStableIds {

    private PushStableIds() {
    }

    public static UUID forRunRow(UUID runId, long rowNumber, String type) {
        if (runId == null || rowNumber < 1 || type == null || type.isBlank()) {
            throw new IllegalArgumentException("run, row number and identity type are required");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(type.getBytes(StandardCharsets.US_ASCII));
            digest.update(ByteBuffer.allocate(16)
                    .putLong(runId.getMostSignificantBits())
                    .putLong(runId.getLeastSignificantBits())
                    .array());
            return uuid(digest.digest(ByteBuffer.allocate(Long.BYTES)
                    .putLong(rowNumber)
                    .array()));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not derive Push Quality row identity", exception);
        }
    }

    public static UUID forFact(UUID namespace, String type, String discriminator) {
        if (namespace == null
                || type == null
                || type.isBlank()
                || discriminator == null
                || discriminator.isBlank()) {
            throw new IllegalArgumentException("fact identity inputs are required");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, namespace.toString());
            update(digest, type);
            update(digest, discriminator);
            return uuid(digest.digest());
        } catch (Exception exception) {
            throw new IllegalStateException("Could not derive Push Quality fact identity", exception);
        }
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    private static UUID uuid(byte[] bytes) {
        bytes[6] = (byte) ((bytes[6] & 0x0f) | 0x80);
        bytes[8] = (byte) ((bytes[8] & 0x3f) | 0x80);
        ByteBuffer uuid = ByteBuffer.wrap(bytes);
        return new UUID(uuid.getLong(), uuid.getLong());
    }
}
