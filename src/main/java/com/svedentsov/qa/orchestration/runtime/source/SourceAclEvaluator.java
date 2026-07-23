package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.shared.security.RequestIdentity;

import java.util.Objects;
import java.util.UUID;

/** Evaluates the current logical source ACL. Binding snapshots are deliberately not accepted. */
final class SourceAclEvaluator {

    boolean canRead(RequestIdentity identity, AgentSourceRecord source) {
        if (identity == null || source == null) {
            return false;
        }
        if (samePrincipal(source.ownerId(), identity.userId())
                || samePrincipal(source.ownerId(), identity.username())) {
            return true;
        }
        if (identity.userId() != null
                && source.readerIds().stream().anyMatch(value -> samePrincipal(value, identity.userId()))) {
            return true;
        }

        return switch (source.accessScope()) {
            case OWNER -> false;
            case TENANT -> source.tenantId() != null
                    && identity.tenantIds().stream().anyMatch(source.tenantId()::equals);
            case PROJECT -> source.projectId() != null
                    && identity.projectIds().stream().anyMatch(value -> sameUuid(source.projectId(), value));
            // RequestIdentity does not currently carry authorized space ids. Fail closed for a
            // non-owner until that authority is explicitly represented instead of inferring it.
            case SPACE -> false;
        };
    }

    private static boolean samePrincipal(String ownerId, String principal) {
        return ownerId != null && principal != null && Objects.equals(ownerId, principal.trim());
    }

    private static boolean sameUuid(UUID expected, String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        try {
            return expected.equals(UUID.fromString(candidate.trim()));
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }
}
