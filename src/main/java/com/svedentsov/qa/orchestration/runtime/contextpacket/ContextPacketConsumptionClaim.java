package com.svedentsov.qa.orchestration.runtime.contextpacket;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** Exact immutable identity of one logical process-boundary consumer. */
record ContextPacketConsumptionClaim(
        UUID packetId,
        String packetDigest,
        String keyId,
        String schemaVersion,
        String purpose,
        String consumerType,
        UUID consumerId,
        UUID handleId,
        String operation,
        Instant issuedAt,
        Instant expiresAt
) {
    ContextPacketConsumptionClaim {
        Objects.requireNonNull(packetId, "packetId");
        packetDigest = sha256(packetDigest, "packetDigest");
        keyId = text(keyId, "keyId", 160);
        schemaVersion = text(schemaVersion, "schemaVersion", 32);
        purpose = token(purpose, "purpose", 32);
        consumerType = token(consumerType, "consumerType", 64);
        Objects.requireNonNull(consumerId, "consumerId");
        Objects.requireNonNull(handleId, "handleId");
        operation = text(operation, "operation", 255);
        Objects.requireNonNull(issuedAt, "issuedAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
        if (!expiresAt.isAfter(issuedAt)) {
            throw new IllegalArgumentException("expiresAt must be after issuedAt");
        }
    }

    private static String sha256(String value, String name) {
        String normalized = text(value, name, 64).toLowerCase(Locale.ROOT);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be a SHA-256 digest");
        }
        return normalized;
    }

    private static String token(String value, String name, int max) {
        String normalized = text(value, name, max).toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z0-9_:-]+")) {
            throw new IllegalArgumentException(name + " contains unsupported characters");
        }
        return normalized;
    }

    private static String text(String value, String name, int max) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty() || normalized.length() > max) {
            throw new IllegalArgumentException(name + " must contain 1.." + max + " characters");
        }
        return normalized;
    }
}
