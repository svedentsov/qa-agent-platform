package com.svedentsov.qa.orchestration.runtime.source;

import java.util.Objects;
import java.util.UUID;

public record SourceResolutionRequest(
        UUID sessionId,
        UUID activeBranchId,
        UUID acceptedTurnId,
        UUID explicitSourceId,
        UUID explicitVersionId,
        String exactNameOrAlias
) {

    public SourceResolutionRequest {
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        activeBranchId = Objects.requireNonNull(activeBranchId, "activeBranchId");
        exactNameOrAlias = exactNameOrAlias == null || exactNameOrAlias.isBlank()
                ? null
                : exactNameOrAlias.trim();
    }

    public SourceResolutionRequest(
            UUID sessionId,
            UUID activeBranchId,
            UUID explicitSourceId,
            UUID explicitVersionId,
            String exactNameOrAlias
    ) {
        this(sessionId, activeBranchId, null, explicitSourceId, explicitVersionId, exactNameOrAlias);
    }

    boolean hasExplicitTarget() {
        return explicitSourceId != null || explicitVersionId != null;
    }
}
