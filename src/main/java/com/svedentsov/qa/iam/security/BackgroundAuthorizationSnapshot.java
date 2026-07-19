package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** Durable, non-authoritative authorization input for a queued human operation. */
public record BackgroundAuthorizationSnapshot(
        UUID actorUserId,
        String authorizationStamp,
        String requiredPermission,
        AuthorizationResourceScope resourceScope,
        Instant capturedAt
) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public BackgroundAuthorizationSnapshot {
        actorUserId = Objects.requireNonNull(actorUserId, "actorUserId");
        authorizationStamp = normalizeStamp(authorizationStamp);
        requiredPermission = normalizePermission(requiredPermission);
        resourceScope = Objects.requireNonNull(resourceScope, "resourceScope");
        capturedAt = Objects.requireNonNull(capturedAt, "capturedAt");
    }

    private static String normalizeStamp(String value) {
        if (value == null || value.isBlank() || value.length() > 128) {
            throw new IllegalArgumentException("authorization stamp is required and must not exceed 128 characters");
        }
        return value.trim();
    }

    private static String normalizePermission(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        IamPermissionCatalog.requireDefinition(normalized);
        return normalized;
    }
}
