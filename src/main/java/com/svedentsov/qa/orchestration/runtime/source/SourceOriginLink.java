package com.svedentsov.qa.orchestration.runtime.source;

import java.util.Objects;
import java.util.UUID;

record SourceOriginLink(
        SourceOriginType originType,
        UUID originId,
        UUID sourceId,
        UUID versionId,
        String state
) {
    SourceOriginLink {
        originType = Objects.requireNonNull(originType, "originType");
        originId = Objects.requireNonNull(originId, "originId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        state = Objects.requireNonNull(state, "state");
    }
}
