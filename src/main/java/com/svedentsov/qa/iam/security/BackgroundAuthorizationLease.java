package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.shared.security.RequestIdentity;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

/**
 * In-memory authorization lease for detached user work.
 *
 * <p>Local session work retains a durable database-backed snapshot. External JWT
 * work retains only validated identity claims and token expiry; it is never
 * persisted as a local IAM user and never mixed with local grants.</p>
 */
public record BackgroundAuthorizationLease(
        BackgroundAuthorizationSnapshot localSnapshot,
        RequestIdentity externalIdentity,
        String requiredPermission,
        AuthorizationResourceScope resourceScope,
        Instant expiresAt,
        Instant capturedAt
) {

    public BackgroundAuthorizationLease {
        boolean local = localSnapshot != null;
        boolean external = externalIdentity != null;
        if (local == external) {
            throw new IllegalArgumentException("Exactly one background authorization source is required");
        }
        requiredPermission = normalizePermission(requiredPermission);
        resourceScope = Objects.requireNonNull(resourceScope, "resourceScope");
        capturedAt = Objects.requireNonNull(capturedAt, "capturedAt");
        if (local) {
            if (!localSnapshot.requiredPermission().equals(requiredPermission)
                    || !localSnapshot.resourceScope().equals(resourceScope)
                    || !localSnapshot.capturedAt().equals(capturedAt)) {
                throw new IllegalArgumentException("Local lease must mirror its durable snapshot");
            }
            if (expiresAt != null) {
                throw new IllegalArgumentException("Local lease expiry is controlled by the IAM stamp");
            }
        } else {
            if (!externalIdentity.trustedForWorkflow()
                    || externalIdentity.userId() == null
                    || externalIdentity.userId().isBlank()) {
                throw new IllegalArgumentException("Authenticated external identity is required");
            }
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(capturedAt)) {
                throw new IllegalArgumentException("External lease must expire after capture");
            }
        }
    }

    public static BackgroundAuthorizationLease local(BackgroundAuthorizationSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        return new BackgroundAuthorizationLease(
                snapshot,
                null,
                snapshot.requiredPermission(),
                snapshot.resourceScope(),
                null,
                snapshot.capturedAt()
        );
    }

    public static BackgroundAuthorizationLease external(
            RequestIdentity identity,
            String requiredPermission,
            AuthorizationResourceScope resourceScope,
            Instant expiresAt,
            Instant capturedAt
    ) {
        return new BackgroundAuthorizationLease(
                null,
                identity,
                requiredPermission,
                resourceScope,
                expiresAt,
                capturedAt
        );
    }

    public boolean local() {
        return localSnapshot != null;
    }

    private static String normalizePermission(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        IamPermissionCatalog.requireDefinition(normalized);
        return normalized;
    }
}
