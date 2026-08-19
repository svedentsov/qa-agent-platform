package com.svedentsov.qa.iam.application;

import com.svedentsov.qa.audit.application.AuditEventWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
public class DefaultIamCanonicalAuditProducer implements IamCanonicalAuditProducer {

    private static final Set<String> PROFILE_CHANGED_FIELDS = Set.of(
            "displayName", "email", "status"
    );
    private static final String IAM_CODE = "[A-Z][A-Z0-9_.:-]{0,159}";

    private final AuditTrustedContextResolver trustedContextResolver;
    private final AuditEventWriter auditEventWriter;

    public DefaultIamCanonicalAuditProducer(
            AuditTrustedContextResolver trustedContextResolver,
            AuditEventWriter auditEventWriter
    ) {
        this.trustedContextResolver = trustedContextResolver;
        this.auditEventWriter = auditEventWriter;
    }

    @Override
    public Mono<Void> userCreated(UUID legacyAuditId, UUID userId, Instant occurredAt) {
        if (legacyAuditId == null || userId == null || occurredAt == null) {
            return Mono.error(new IllegalArgumentException("Stable IAM Audit source coordinates are required"));
        }
        AuditEventDraft draft = draft(
                "access.user.created",
                legacyAuditId,
                0,
                occurredAt,
                "USER",
                userId,
                List.of(
                        Map.of("field", "status", "after", "ACTIVE"),
                        Map.of("field", "accountType", "after", "HUMAN"),
                        Map.of("field", "identitySource", "after", "LOCAL"),
                        Map.of("field", "roles", "added", List.of("USER"), "removed", List.of())
                ),
                Map.of("roleCodes", List.of("USER"))
        );
        return appendAsCurrentHuman(draft);
    }

    @Override
    public Mono<Void> userProfileUpdated(
            UUID legacyAuditId,
            UUID userId,
            Instant occurredAt,
            Set<String> changedFields,
            String beforeStatus,
            String afterStatus
    ) {
        requireCoordinates(legacyAuditId, userId, occurredAt);
        Set<String> safeChangedFields = safeChangedFields(changedFields);
        String safeBeforeStatus = safeStatus(beforeStatus);
        String safeAfterStatus = safeStatus(afterStatus);
        AuditEventDraft profile = draft(
                "access.user.profile_updated", legacyAuditId, 0, occurredAt, "USER", userId,
                List.of(), Map.of("changedFields", safeChangedFields.stream().sorted().toList())
        );
        return trustedContextResolver.currentIdentity(
                        AuditActorType.HUMAN, AuditResourceScope.instance(), AuditCorrelation.empty(), null, null
                )
                .flatMap(context -> {
                    Mono<Void> write = auditEventWriter.append(profile, context);
                    if (safeBeforeStatus.equals(safeAfterStatus)) {
                        return write;
                    }
                    AuditEventDraft status = draft(
                            "access.user.status_changed", legacyAuditId, 1, occurredAt, "USER", userId,
                            List.of(Map.of(
                                    "field", "status", "before", safeBeforeStatus, "after", safeAfterStatus
                            )),
                            Map.of("changedFields", List.of("status"))
                    );
                    return write.then(auditEventWriter.append(status, context));
                });
    }

    @Override
    public Mono<Void> userAccessReplaced(
            UUID legacyAuditId,
            UUID userId,
            Instant occurredAt,
            Set<String> beforeRoles,
            Set<String> afterRoles,
            Set<String> beforePermissions,
            Set<String> afterPermissions
    ) {
        requireCoordinates(legacyAuditId, userId, occurredAt);
        List<Map<String, Object>> changes = List.of(
                collectionDiff("roles", beforeRoles, afterRoles),
                collectionDiff("permissions", beforePermissions, afterPermissions)
        );
        AuditEventDraft draft = draft(
                "access.user.permissions_replaced", legacyAuditId, 0, occurredAt, "USER", userId,
                changes,
                Map.of(
                        "roleCodes", sorted(afterRoles),
                        "permissionCodes", sorted(afterPermissions)
                )
        );
        return appendAsCurrentHuman(draft);
    }

    @Override
    public Mono<Void> temporaryPasswordReset(UUID legacyAuditId, UUID userId, Instant occurredAt) {
        requireCoordinates(legacyAuditId, userId, occurredAt);
        return appendAsCurrentHuman(draft(
                "access.user.temporary_password_reset", legacyAuditId, 0, occurredAt, "USER", userId,
                List.of(Map.of(
                        "field", "recoveryState", "before", "NORMAL", "after", "TEMPORARY_CREDENTIAL_ISSUED"
                )),
                Map.of()
        ));
    }

    @Override
    public Mono<Void> userPasswordChanged(UUID legacyAuditId, UUID userId, Instant occurredAt) {
        requireCoordinates(legacyAuditId, userId, occurredAt);
        return appendAsCurrentHuman(draft(
                "access.user.password_changed", legacyAuditId, 0, occurredAt, "USER", userId,
                List.of(), Map.of()
        ));
    }

    @Override
    public Mono<Void> userSessionsRevoked(UUID legacyAuditId, UUID userId, Instant occurredAt) {
        requireCoordinates(legacyAuditId, userId, occurredAt);
        return appendAsCurrentHuman(draft(
                "access.user.sessions_revoked", legacyAuditId, 0, occurredAt, "USER", userId,
                List.of(), Map.of()
        ));
    }

    @Override
    public Mono<Void> rolePermissionsReplaced(
            UUID legacyAuditId,
            UUID roleId,
            Instant occurredAt,
            Set<String> beforePermissions,
            Set<String> afterPermissions
    ) {
        requireCoordinates(legacyAuditId, roleId, occurredAt);
        AuditEventDraft draft = draft(
                "access.role.permissions_replaced", legacyAuditId, 0, occurredAt, "ROLE", roleId,
                List.of(collectionDiff("permissions", beforePermissions, afterPermissions)),
                Map.of("permissionCodes", sorted(afterPermissions))
        );
        return appendAsCurrentHuman(draft);
    }

    @Override
    public Mono<Void> projectMembershipGranted(
            UUID legacyAuditId,
            UUID membershipId,
            UUID projectId,
            UUID userId,
            Instant occurredAt
    ) {
        requireMembershipCoordinates(
                legacyAuditId, membershipId, projectId, userId, occurredAt);
        return appendAsCurrentHuman(draft(
                "access.project.membership_granted",
                legacyAuditId,
                0,
                occurredAt,
                "PROJECT_MEMBERSHIP",
                membershipId,
                List.of(Map.of(
                        "field", "projectMembership",
                        "after", "ACTIVE"
                )),
                Map.of(
                        "projectId", projectId.toString(),
                        "userId", userId.toString()
                )
        ));
    }

    @Override
    public Mono<Void> projectMembershipRevoked(
            UUID legacyAuditId,
            UUID membershipId,
            UUID projectId,
            UUID userId,
            Instant occurredAt
    ) {
        requireMembershipCoordinates(
                legacyAuditId, membershipId, projectId, userId, occurredAt);
        return appendAsCurrentHuman(draft(
                "access.project.membership_revoked",
                legacyAuditId,
                0,
                occurredAt,
                "PROJECT_MEMBERSHIP",
                membershipId,
                List.of(Map.of(
                        "field", "projectMembership",
                        "before", "ACTIVE",
                        "after", "REVOKED"
                )),
                Map.of(
                        "projectId", projectId.toString(),
                        "userId", userId.toString()
                )
        ));
    }

    @Override
    public Mono<Void> bootstrapCompleted(UUID legacyAuditId, UUID userId, Instant occurredAt) {
        requireCoordinates(legacyAuditId, userId, occurredAt);
        AuditEventDraft draft = draft(
                "access.bootstrap.completed", legacyAuditId, 0, occurredAt, "USER", userId,
                List.of(
                        Map.of("field", "accountType", "after", "HUMAN"),
                        Map.of("field", "roles", "added", List.of("ADMIN"), "removed", List.of())
                ),
                Map.of("roleCodes", List.of("ADMIN"))
        );
        return auditEventWriter.append(
                draft,
                trustedContextResolver.systemContext(
                        "iam-bootstrap", AuditResourceScope.instance(), AuditCorrelation.empty()
                )
        );
    }

    @Override
    public Mono<Void> recoveryCompleted(
            UUID legacyAuditId,
            UUID userId,
            Instant occurredAt,
            String stableOperatorId
    ) {
        requireCoordinates(legacyAuditId, userId, occurredAt);
        AuditEventDraft draft = draft(
                "access.recovery.completed", legacyAuditId, 0, occurredAt, "USER", userId,
                List.of(Map.of(
                        "field", "recoveryState", "before", "UNAVAILABLE", "after", "ADMIN_RECOVERED"
                )),
                Map.of("recoveryMethod", "EMERGENCY_ADMIN")
        );
        return auditEventWriter.append(
                draft,
                trustedContextResolver.recoveryContext(
                        stableOperatorId, AuditResourceScope.instance(), AuditCorrelation.empty()
                )
        );
    }

    private Mono<Void> appendAsCurrentHuman(AuditEventDraft draft) {
        return trustedContextResolver.currentIdentity(
                        AuditActorType.HUMAN, AuditResourceScope.instance(), AuditCorrelation.empty(), null, null
                )
                .flatMap(context -> auditEventWriter.append(draft, context));
    }

    private AuditEventDraft draft(
            String eventType,
            UUID legacyAuditId,
            long sequence,
            Instant occurredAt,
            String targetType,
            UUID targetId,
            Object changes,
            Map<String, Object> metadata
    ) {
        requireCoordinates(legacyAuditId, targetId, occurredAt);
        return new AuditEventDraft(
                eventType, (short) 1, occurredAt, AuditOutcome.SUCCESS, null, null,
                new AuditTarget(targetType, targetId.toString(), null),
                new AuditSource(
                        "iam", "iam_security_audit_events", legacyAuditId.toString(),
                        sequence, AuditProvenance.NATIVE
                ),
                changes,
                metadata
        );
    }

    private Map<String, Object> collectionDiff(String field, Set<String> before, Set<String> after) {
        Set<String> safeBefore = safeCodes(before, field);
        Set<String> safeAfter = safeCodes(after, field);
        List<String> added = safeAfter.stream().filter(value -> !safeBefore.contains(value)).sorted().toList();
        List<String> removed = safeBefore.stream().filter(value -> !safeAfter.contains(value)).sorted().toList();
        return Map.of("field", field, "added", added, "removed", removed);
    }

    private List<String> sorted(Set<String> values) {
        return safeCodes(values, "code").stream().sorted().toList();
    }

    private Set<String> safeChangedFields(Set<String> values) {
        Set<String> result = Set.copyOf(values == null ? Set.of() : values);
        Set<String> unsupported = new java.util.LinkedHashSet<>(result);
        unsupported.removeAll(PROFILE_CHANGED_FIELDS);
        if (!unsupported.isEmpty()) {
            throw new IllegalArgumentException("Unsupported IAM profile Audit fields: " + unsupported);
        }
        return result;
    }

    private Set<String> safeCodes(Set<String> values, String field) {
        Set<String> result = Set.copyOf(values == null ? Set.of() : values);
        if (result.stream().anyMatch(value -> value == null || !value.matches(IAM_CODE))) {
            throw new IllegalArgumentException("IAM Audit " + field + " values must be stable machine codes");
        }
        return result;
    }

    private String safeStatus(String value) {
        try {
            return IamUserStatus.valueOf(value == null ? "" : value.trim().toUpperCase()).name();
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("IAM Audit status must be a supported stable value", exception);
        }
    }

    private void requireCoordinates(UUID legacyAuditId, UUID targetId, Instant occurredAt) {
        if (legacyAuditId == null || targetId == null || occurredAt == null) {
            throw new IllegalArgumentException("Stable IAM Audit source coordinates are required");
        }
    }

    private void requireMembershipCoordinates(
            UUID legacyAuditId,
            UUID membershipId,
            UUID projectId,
            UUID userId,
            Instant occurredAt
    ) {
        requireCoordinates(legacyAuditId, membershipId, occurredAt);
        if (projectId == null || userId == null) {
            throw new IllegalArgumentException(
                    "Stable project membership Audit coordinates are required");
        }
    }
}
