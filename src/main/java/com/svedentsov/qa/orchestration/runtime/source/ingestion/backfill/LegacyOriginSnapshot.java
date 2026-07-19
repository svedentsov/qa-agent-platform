package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;

import java.util.Objects;
import java.util.UUID;

public record LegacyOriginSnapshot(
        UUID sourceId,
        LegacyOriginState state,
        String lastObservedContentHash,
        UUID lastVersionId,
        SourceLifecycleStatus versionStatus,
        SourceFailureCode failureCode,
        boolean indexingCompleted
) {

    public LegacyOriginSnapshot {
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        state = Objects.requireNonNull(state, "state");
    }
}
