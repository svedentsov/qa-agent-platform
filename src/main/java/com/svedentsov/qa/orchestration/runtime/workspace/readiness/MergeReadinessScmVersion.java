package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

import java.time.Instant;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.readiness.ReadinessContracts.*;

/** Точный неизменяемый снимок Git, использованный решением. */
public record MergeReadinessScmVersion(
    long sequenceNo,
    UUID snapshotId,
    String snapshotHash,
    String headCommit,
    String diffHash,
    Instant observedAt
) {
    public MergeReadinessScmVersion {
        sequenceNo = positive(sequenceNo, "sequenceNo");
        snapshotId = uuid(snapshotId, "snapshotId");
        snapshotHash = hash(snapshotHash, "snapshotHash");
        headCommit = optionalCommit(headCommit, "headCommit");
        diffHash = optionalHash(diffHash, "diffHash");
        observedAt = instant(observedAt, "observedAt");
    }
}
