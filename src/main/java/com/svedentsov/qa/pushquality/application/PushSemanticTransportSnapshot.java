package com.svedentsov.qa.pushquality.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;

/** Prompt/endpoint/credential-free settings of the concrete adapter at dispatch. */
public record PushSemanticTransportSnapshot(
    String snapshotVersion,
    String configurationVersion,
    long responseTimeoutNanos,
    int connectTimeoutMillis,
    int maxResponseBytes,
    String snapshotDigest
) {
    public static final String VERSION = "push-semantic-transport-snapshot-v1";
    public static final long MAX_RESPONSE_TIMEOUT_NANOS = Duration.ofMinutes(30).toNanos();

    public PushSemanticTransportSnapshot {
        if (!VERSION.equals(snapshotVersion)
            || configurationVersion == null
            || !configurationVersion.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")
            || responseTimeoutNanos <= 0 || responseTimeoutNanos > MAX_RESPONSE_TIMEOUT_NANOS
            || connectTimeoutMillis <= 0 || maxResponseBytes <= 0) {
            throw new IllegalArgumentException("Invalid semantic transport snapshot");
        }
        // Named, newline-delimited ASCII fields, also verified by the migration.
        String canonical = "snapshotVersion=" + snapshotVersion
            + "\nconfigurationVersion=" + configurationVersion
            + "\nresponseTimeoutNanos=" + responseTimeoutNanos
            + "\nconnectTimeoutMillis=" + connectTimeoutMillis
            + "\nmaxResponseBytes=" + maxResponseBytes;
        String calculated;
        try {
            calculated = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 unavailable", unavailable);
        }
        if (snapshotDigest != null && !calculated.equals(snapshotDigest)) {
            throw new IllegalArgumentException("Semantic transport snapshot digest mismatch");
        }
        snapshotDigest = calculated;
    }
}
