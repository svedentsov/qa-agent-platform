package com.svedentsov.qa.orchestration.runtime.contextpacket;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/** Canonical packet persistence envelope. It never contains HMAC key material. */
public record AgentDurableContextPacketSnapshot(
        String canonicalJson,
        String digest,
        String keyId,
        String schemaVersion,
        Instant expiresAt
) {
    public static final String METADATA_KEY = "signedContextPacket";
    public AgentDurableContextPacketSnapshot {
        canonicalJson = requireText(canonicalJson, "canonicalJson");
        digest = requireText(digest, "digest");
        keyId = requireText(keyId, "keyId");
        schemaVersion = requireText(schemaVersion, "schemaVersion");
        expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
    }

    public static AgentDurableContextPacketSnapshot from(Object raw) {
        if (raw instanceof AgentDurableContextPacketSnapshot snapshot) {
            return snapshot;
        }
        if (!(raw instanceof Map<?, ?> map)) {
            return null;
        }
        try {
            return new AgentDurableContextPacketSnapshot(
                    String.valueOf(map.get("canonicalJson")),
                    String.valueOf(map.get("digest")),
                    String.valueOf(map.get("keyId")),
                    String.valueOf(map.get("schemaVersion")),
                    instant(map.get("expiresAt"))
            );
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        return Instant.parse(String.valueOf(value));
    }

    private static String requireText(String value, String name) {
        String text = Objects.requireNonNull(value, name).trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return text;
    }
}
