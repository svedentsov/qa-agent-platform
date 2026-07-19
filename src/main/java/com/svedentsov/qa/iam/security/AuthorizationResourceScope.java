package com.svedentsov.qa.iam.security;

import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;

/**
 * Resource coordinate that must be checked independently from a global IAM permission.
 *
 * <p>The IAM MVP only grants instance-wide roles. OWNER is still enforceable from the
 * durable actor UUID; PROJECT and TENANT remain fail-closed until a membership model is
 * introduced.</p>
 */
public record AuthorizationResourceScope(Kind kind, String identifier) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
    private static final int MAX_IDENTIFIER_LENGTH = 512;

    public AuthorizationResourceScope {
        kind = Objects.requireNonNull(kind, "kind");
        identifier = normalize(identifier);
    }

    public static AuthorizationResourceScope instance(String resourceCoordinate) {
        return new AuthorizationResourceScope(Kind.INSTANCE, resourceCoordinate);
    }

    public static AuthorizationResourceScope owner(String ownerUserId) {
        return new AuthorizationResourceScope(Kind.OWNER, ownerUserId);
    }

    public static AuthorizationResourceScope project(String projectId) {
        return new AuthorizationResourceScope(Kind.PROJECT, projectId);
    }

    public static AuthorizationResourceScope tenant(String tenantId) {
        return new AuthorizationResourceScope(Kind.TENANT, tenantId);
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("resource scope identifier is required");
        }
        String normalized = value.trim();
        if (normalized.length() > MAX_IDENTIFIER_LENGTH) {
            throw new IllegalArgumentException("resource scope identifier is too long");
        }
        if (normalized.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("resource scope identifier contains control characters");
        }
        return normalized;
    }

    public enum Kind {
        INSTANCE,
        OWNER,
        PROJECT,
        TENANT
    }
}
