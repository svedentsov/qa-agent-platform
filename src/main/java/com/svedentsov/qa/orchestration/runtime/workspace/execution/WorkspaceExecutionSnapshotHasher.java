package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Calculates the exact UTF-8 digest used to bind a run to frozen route and profile JSON. */
public final class WorkspaceExecutionSnapshotHasher {

    private static final int MAX_SNAPSHOT_BYTES = 1_048_576;

    private WorkspaceExecutionSnapshotHasher() {
    }

    public static String sha256(String snapshotJson) {
        if (snapshotJson == null || snapshotJson.isBlank()) {
            throw new IllegalArgumentException("snapshot JSON is required");
        }
        byte[] bytes = snapshotJson.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_SNAPSHOT_BYTES) {
            throw new IllegalArgumentException("snapshot JSON exceeds 1048576 UTF-8 bytes");
        }
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
