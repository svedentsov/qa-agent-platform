package com.svedentsov.qa.orchestration.runtime.source;

import java.util.Objects;
import java.util.UUID;

/** Public command for creating or refreshing a durable session binding. */
public record SourceBindingRequest(
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID sourceId,
        UUID versionId,
        String alias
) {

    public SourceBindingRequest {
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        branchId = Objects.requireNonNull(branchId, "branchId");
        turnId = Objects.requireNonNull(turnId, "turnId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        if (alias != null) {
            alias = SourceNameNormalizer.normalizeForStorage(alias);
            if (alias == null) {
                throw new SourceBindingValidationException(SourceBindingValidationException.Code.ALIAS_BLANK);
            }
            if (alias.length() > 1024) {
                throw new SourceBindingValidationException(SourceBindingValidationException.Code.ALIAS_TOO_LONG);
            }
        }
    }
}
