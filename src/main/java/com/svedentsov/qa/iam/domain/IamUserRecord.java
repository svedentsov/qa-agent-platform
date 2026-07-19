package com.svedentsov.qa.iam.domain;

import java.time.Instant;
import java.util.UUID;

public record IamUserRecord(
        UUID id,
        IamAccountType accountType,
        IamIdentitySource identitySource,
        String username,
        String normalizedUsername,
        String email,
        String normalizedEmail,
        String displayName,
        String passwordHash,
        IamUserStatus status,
        boolean interactiveLoginAllowed,
        boolean mustChangePassword,
        Instant temporaryCredentialExpiresAt,
        Instant temporaryCredentialUsedAt,
        long securityVersion,
        Instant credentialChangedAt,
        Instant lastLoginAt,
        Instant lastActivityAt,
        Instant createdAt,
        Instant updatedAt,
        long version
) {
}
