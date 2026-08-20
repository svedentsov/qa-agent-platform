package com.svedentsov.qa.pushquality.evaluatorquality.application;

import java.time.Instant;
import java.util.UUID;

/** Authenticated opaque tokens for a fixed Matrix cohort and its cursors. */
public interface PushEvaluatorQualitySnapshotTokenPort {

    String VERSION = "push-evaluator-quality-snapshot-token-v1";

    record SnapshotToken(
        String version,
        UUID projectId,
        Instant asOf,
        Instant expiresAt,
        String filterHash,
        String cohortHash,
        int columnLimit,
        long readModelVersion
    ) {
    }

    record CursorToken(
        String version,
        String snapshotDigest,
        int offset
    ) {
    }

    String encode(SnapshotToken token);

    SnapshotToken decode(String rawToken);

    String encodeCursor(CursorToken cursor);

    CursorToken decodeCursor(String rawCursor);

    String digest(String rawToken);
}
