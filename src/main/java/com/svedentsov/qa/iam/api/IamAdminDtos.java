package com.svedentsov.qa.iam.api;

import com.svedentsov.qa.iam.domain.PermissionAudience;
import com.svedentsov.qa.iam.domain.PermissionGrantPolicy;
import com.svedentsov.qa.iam.domain.PermissionProvenance;
import com.svedentsov.qa.iam.domain.PermissionRiskLevel;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class IamAdminDtos {

    private IamAdminDtos() {
    }

    public record UserPage(List<UserSummary> items, int page, int size, long totalElements, int totalPages) {
    }

    public record UserSummary(
            UUID id,
            String username,
            String displayName,
            String email,
            String status,
            boolean mustChangePassword,
            List<String> roles,
            long directPermissionCount,
            long effectivePermissionCount,
            Instant lastLoginAt,
            Instant lastActivityAt,
            long version
    ) {
    }

    public record UserDetail(
            UUID id,
            String username,
            String displayName,
            String email,
            String status,
            boolean mustChangePassword,
            List<RoleRef> roles,
            Set<String> directPermissions,
            List<EffectivePermission> effectivePermissions,
            Instant lastLoginAt,
            Instant lastActivityAt,
            long version
    ) {
    }

    public record RoleRef(UUID id, String code, String name, String source) {
    }

    public record EffectivePermission(
            String code,
            List<PermissionSource> sources
    ) {
    }

    public record PermissionSource(
            PermissionProvenance.Source source,
            UUID sourceId,
            String sourceCode
    ) {
    }

    public record RoleSummary(
            UUID id,
            String code,
            String name,
            String description,
            boolean system,
            boolean defaultRole,
            boolean editable,
            boolean archived,
            Set<String> permissions,
            long userCount,
            long securityVersion,
            long version
    ) {
    }

    public record PermissionItem(
            UUID id,
            String code,
            String category,
            String name,
            String description,
            PermissionRiskLevel riskLevel,
            PermissionAudience audience,
            PermissionGrantPolicy grantPolicy,
            boolean directGrantAllowed,
            int displayOrder,
            boolean enabled,
            Set<String> dependencies
    ) {
    }

    public record CreatedUser(UserDetail user, String temporaryPassword, Instant expiresAt) {
    }

    public record TemporaryPassword(String temporaryPassword, Instant expiresAt) {
    }

    public record RoleImpact(RoleSummary role, long affectedUsers, boolean sessionsInvalidated) {
    }

    public record ProjectMembership(
            UUID id,
            UUID projectId,
            UUID userId,
            String username,
            String displayName,
            UUID grantedBy,
            String grantReason,
            Instant grantedAt,
            Instant revokedAt,
            UUID revokedBy,
            String revocationReason,
            long revision
    ) {
        public boolean active() {
            return revokedAt == null;
        }
    }

    public record ProjectMembershipMutation(
            ProjectMembership membership,
            boolean changed
    ) {
    }
}
