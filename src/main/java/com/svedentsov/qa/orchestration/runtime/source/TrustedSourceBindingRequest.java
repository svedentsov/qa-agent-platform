package com.svedentsov.qa.orchestration.runtime.source;

import java.util.Objects;
import java.util.UUID;

/** Package-private command for trusted system/tool binding paths. Never deserialize from users. */
record TrustedSourceBindingRequest(
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID sourceId,
        UUID versionId,
        SourceBindingType bindingType,
        String alias,
        SourceBindingActor boundBy,
        String boundByActorId
) {

    TrustedSourceBindingRequest {
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        branchId = Objects.requireNonNull(branchId, "branchId");
        turnId = Objects.requireNonNull(turnId, "turnId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        bindingType = Objects.requireNonNull(bindingType, "bindingType");
        if (alias != null) {
            alias = SourceNameNormalizer.normalizeForStorage(alias);
            if (alias == null) {
                throw new SourceBindingValidationException(SourceBindingValidationException.Code.ALIAS_BLANK);
            }
            if (alias.length() > 1024) {
                throw new SourceBindingValidationException(SourceBindingValidationException.Code.ALIAS_TOO_LONG);
            }
        }
        boundBy = Objects.requireNonNull(boundBy, "boundBy");
        boundByActorId = trimToNull(boundByActorId);
        if (boundByActorId != null && boundByActorId.length() > 255) {
            throw new SourceBindingValidationException(SourceBindingValidationException.Code.ACTOR_ID_TOO_LONG);
        }
    }

    static TrustedSourceBindingRequest fromUser(SourceBindingRequest request, String actorId) {
        return new TrustedSourceBindingRequest(
                request.sessionId(),
                request.branchId(),
                request.turnId(),
                request.sourceId(),
                request.versionId(),
                SourceBindingType.EXPLICIT,
                request.alias(),
                SourceBindingActor.USER,
                actorId
        );
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
