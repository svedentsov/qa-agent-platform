package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.shared.privacy.SensitiveValueRedactor;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Explicit allowlist from the legacy IAM append-only stream to the canonical
 * Audit catalog. Free-form reason, usernames, email and credential metadata
 * are intentionally never copied.
 */
@Component
public class IamLegacyAuditEventMapper {

    private static final Pattern SAFE_CODE = Pattern.compile("[A-Z][A-Z0-9_.:-]{0,99}");
    private static final Pattern SAFE_CORRELATION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,99}");
    private static final Pattern SAFE_REMOTE_ADDRESS = Pattern.compile("(?:[0-9a-fA-F:.]{2,64}|unknown)");
    private static final Set<String> USER_STATUSES = Set.of("ACTIVE", "DISABLED", "LOCKED");

    public MappingResult map(IamLegacyAuditRow row) {
        try {
            requireSource(row);
            return switch (row.eventType()) {
                case "INITIAL_ADMIN_BOOTSTRAPPED" -> mapped(bootstrap(row));
                case "EMERGENCY_ADMIN_RECOVERED" -> mapped(recovery(row));
                case "USER_CREATED" -> mapped(userCreated(row));
                case "USER_PROFILE_UPDATED" -> mapped(userProfileUpdated(row));
                case "USER_ACCESS_REPLACED" -> mapped(userAccessReplaced(row));
                case "USER_TEMPORARY_PASSWORD_RESET" -> mapped(temporaryPasswordReset(row));
                case "USER_PASSWORD_CHANGED" -> mapped(userPasswordChanged(row));
                case "USER_SESSIONS_REVOKED" -> mapped(userSessionsRevoked(row));
                case "ROLE_PERMISSIONS_REPLACED" -> mapped(rolePermissionsReplaced(row));
                case "PROJECT_MEMBERSHIP_GRANTED" -> mapped(projectMembership(row, true));
                case "PROJECT_MEMBERSHIP_REVOKED" -> mapped(projectMembership(row, false));
                default -> MappingResult.unmappable("EVENT_TYPE_NOT_APPROVED");
            };
        } catch (UnmappableRow exception) {
            return MappingResult.unmappable(exception.code);
        }
    }

    private List<IamAuditBackfillProjection> bootstrap(IamLegacyAuditRow row) {
        requireActorType(row, "SYSTEM");
        requireTarget(row, "USER");
        return List.of(projection(
                row, "access.bootstrap.completed", 0,
                List.of(
                        Map.of("field", "accountType", "after", "HUMAN"),
                        Map.of("field", "roles", "added", List.of("ADMIN"), "removed", List.of())
                ),
                Map.of("roleCodes", List.of("ADMIN")),
                systemContext(row, "iam-bootstrap")
        ));
    }

    private List<IamAuditBackfillProjection> recovery(IamLegacyAuditRow row) {
        requireActorType(row, "RECOVERY");
        requireTarget(row, "USER");
        if (row.actorUsername() == null || row.actorUsername().isBlank()) {
            throw unmappable("LEGACY_IDENTITY_UNVERIFIABLE");
        }
        String stableOperatorId = "legacy-recovery:" + fingerprint(row.actorUsername());
        return List.of(projection(
                row, "access.recovery.completed", 0,
                List.of(Map.of(
                        "field", "recoveryState", "before", "UNAVAILABLE", "after", "ADMIN_RECOVERED"
                )),
                Map.of("recoveryMethod", "EMERGENCY_ADMIN"),
                recoveryContext(row, stableOperatorId)
        ));
    }

    private List<IamAuditBackfillProjection> userCreated(IamLegacyAuditRow row) {
        requireTarget(row, "USER");
        return List.of(projection(
                row, "access.user.created", 0,
                List.of(
                        Map.of("field", "status", "after", "ACTIVE"),
                        Map.of("field", "accountType", "after", "HUMAN"),
                        Map.of("field", "identitySource", "after", "LOCAL"),
                        Map.of("field", "roles", "added", List.of("USER"), "removed", List.of())
                ),
                Map.of("roleCodes", List.of("USER")),
                humanContext(row)
        ));
    }

    private List<IamAuditBackfillProjection> userProfileUpdated(IamLegacyAuditRow row) {
        requireTarget(row, "USER");
        Map<String, Object> before = objectMap(row.metadata().get("before"));
        Map<String, Object> after = objectMap(row.metadata().get("after"));
        Set<String> changedFields = new LinkedHashSet<>();
        for (String field : List.of("displayName", "email", "status")) {
            if (!Objects.equals(before.get(field), after.get(field))) {
                changedFields.add(field);
            }
        }
        TrustedAuditContext context = humanContext(row);
        List<IamAuditBackfillProjection> projections = new ArrayList<>();
        projections.add(projection(
                row, "access.user.profile_updated", 0, List.of(),
                Map.of("changedFields", changedFields.stream().sorted().toList()), context
        ));

        if (changedFields.contains("status")) {
            String beforeStatus = verifiedStatus(before.get("status"));
            String afterStatus = verifiedStatus(after.get("status"));
            projections.add(projection(
                    row, "access.user.status_changed", 1,
                    List.of(Map.of(
                            "field", "status", "before", beforeStatus, "after", afterStatus
                    )),
                    Map.of("changedFields", List.of("status")), context
            ));
        }
        return List.copyOf(projections);
    }

    private List<IamAuditBackfillProjection> userAccessReplaced(IamLegacyAuditRow row) {
        requireTarget(row, "USER");
        Map<String, Object> before = objectMap(row.metadata().get("before"));
        Map<String, Object> after = objectMap(row.metadata().get("after"));
        List<String> beforeRoles = codeList(before.get("roles"));
        List<String> afterRoles = codeList(after.get("roles"));
        List<String> beforePermissions = codeList(before.get("directPermissions"));
        List<String> afterPermissions = codeList(after.get("directPermissions"));
        return List.of(projection(
                row, "access.user.permissions_replaced", 0,
                List.of(
                        collectionDiff("roles", beforeRoles, afterRoles),
                        collectionDiff("permissions", beforePermissions, afterPermissions)
                ),
                Map.of("roleCodes", afterRoles, "permissionCodes", afterPermissions),
                humanContext(row)
        ));
    }

    private List<IamAuditBackfillProjection> temporaryPasswordReset(IamLegacyAuditRow row) {
        requireTarget(row, "USER");
        return List.of(projection(
                row, "access.user.temporary_password_reset", 0,
                List.of(Map.of(
                        "field", "recoveryState", "before", "NORMAL", "after", "TEMPORARY_CREDENTIAL_ISSUED"
                )),
                Map.of(), humanContext(row)
        ));
    }

    private List<IamAuditBackfillProjection> userPasswordChanged(IamLegacyAuditRow row) {
        requireTarget(row, "USER");
        return List.of(projection(
                row, "access.user.password_changed", 0, List.of(), Map.of(), humanContext(row)
        ));
    }

    private List<IamAuditBackfillProjection> userSessionsRevoked(IamLegacyAuditRow row) {
        requireTarget(row, "USER");
        return List.of(projection(
                row, "access.user.sessions_revoked", 0, List.of(), Map.of(), humanContext(row)
        ));
    }

    private List<IamAuditBackfillProjection> rolePermissionsReplaced(IamLegacyAuditRow row) {
        requireTarget(row, "ROLE");
        Map<String, Object> before = objectMap(row.metadata().get("before"));
        Map<String, Object> after = objectMap(row.metadata().get("after"));
        List<String> beforePermissions = codeList(before.get("permissions"));
        List<String> afterPermissions = codeList(after.get("permissions"));
        return List.of(projection(
                row, "access.role.permissions_replaced", 0,
                List.of(collectionDiff("permissions", beforePermissions, afterPermissions)),
                Map.of("permissionCodes", afterPermissions), humanContext(row)
        ));
    }

    private List<IamAuditBackfillProjection> projectMembership(
            IamLegacyAuditRow row,
            boolean granted
    ) {
        requireTarget(row, "PROJECT_MEMBERSHIP");
        UUID projectId = verifiedUuid(row.metadata().get("projectId"));
        UUID userId = verifiedUuid(row.metadata().get("userId"));
        String eventType = granted
                ? "access.project.membership_granted"
                : "access.project.membership_revoked";
        Map<String, Object> change = granted
                ? Map.of(
                        "field", "projectMembership",
                        "after", "ACTIVE"
                )
                : Map.of(
                        "field", "projectMembership",
                        "before", "ACTIVE",
                        "after", "REVOKED"
                );
        return List.of(projection(
                row,
                eventType,
                0,
                List.of(change),
                Map.of(
                        "projectId", projectId.toString(),
                        "userId", userId.toString()
                ),
                humanContext(row)
        ));
    }

    private IamAuditBackfillProjection projection(
            IamLegacyAuditRow row,
            String eventType,
            long sequence,
            Object changes,
            Map<String, Object> metadata,
            TrustedAuditContext context
    ) {
        AuditEventDraft draft = new AuditEventDraft(
                eventType,
                (short) 1,
                row.occurredAt(),
                outcome(row.outcome()),
                null,
                null,
                new AuditTarget(canonicalTargetType(eventType), row.targetId().toString(), null),
                new AuditSource(
                        "iam", "iam_security_audit_events", row.id().toString(), sequence,
                        AuditProvenance.BACKFILLED_VERIFIED
                ),
                changes,
                metadata
        );
        return new IamAuditBackfillProjection(draft, context);
    }

    private TrustedAuditContext humanContext(IamLegacyAuditRow row) {
        requireActorType(row, "HUMAN");
        if (row.actorUserId() == null) {
            throw unmappable("LEGACY_IDENTITY_UNVERIFIABLE");
        }
        AuditPrincipal actor = new AuditPrincipal(AuditActorType.HUMAN, row.actorUserId().toString(), null);
        return context(row, actor, actor, "legacy");
    }

    private TrustedAuditContext systemContext(IamLegacyAuditRow row, String systemId) {
        return context(row, new AuditPrincipal(AuditActorType.SYSTEM, systemId, null), null, null);
    }

    private TrustedAuditContext recoveryContext(IamLegacyAuditRow row, String operatorId) {
        return context(row, new AuditPrincipal(AuditActorType.RECOVERY, operatorId, null), null, "recovery");
    }

    private TrustedAuditContext context(
            IamLegacyAuditRow row,
            AuditPrincipal actor,
            AuditPrincipal initiator,
            String authType
    ) {
        String correlationId = safeCorrelation(row.correlationId());
        AuditCorrelation correlation = new AuditCorrelation(
                null, correlationId, null, null, null, null,
                null, null, null, null, null, null, null, null, null
        );
        return new TrustedAuditContext(
                actor, initiator, null, null, authType, null,
                safeRemoteAddress(row.remoteAddress()), null,
                AuditResourceScope.instance(), correlation
        );
    }

    private String canonicalTargetType(String eventType) {
        if (eventType.startsWith("access.role.")) {
            return "ROLE";
        }
        if (eventType.startsWith("access.project.membership_")) {
            return "PROJECT_MEMBERSHIP";
        }
        return "USER";
    }

    private AuditOutcome outcome(String value) {
        try {
            return AuditOutcome.valueOf(value == null ? "" : value);
        } catch (IllegalArgumentException exception) {
            throw unmappable("LEGACY_OUTCOME_UNVERIFIABLE");
        }
    }

    private void requireSource(IamLegacyAuditRow row) {
        if (row == null || row.id() == null || row.occurredAt() == null
                || row.eventType() == null || row.eventType().isBlank()) {
            throw unmappable("LEGACY_SOURCE_UNVERIFIABLE");
        }
    }

    private void requireActorType(IamLegacyAuditRow row, String expected) {
        if (!expected.equals(row.actorType())) {
            throw unmappable("LEGACY_IDENTITY_UNVERIFIABLE");
        }
    }

    private void requireTarget(IamLegacyAuditRow row, String expectedType) {
        if (row.targetId() == null || !expectedType.equals(row.targetType())) {
            throw unmappable("LEGACY_TARGET_UNVERIFIABLE");
        }
    }

    private Map<String, Object> objectMap(Object value) {
        if (!(value instanceof Map<?, ?> source)) {
            throw unmappable("LEGACY_METADATA_UNVERIFIABLE");
        }
        java.util.LinkedHashMap<String, Object> result = new java.util.LinkedHashMap<>();
        source.forEach((key, item) -> {
            if (!(key instanceof String textKey)) {
                throw unmappable("LEGACY_METADATA_UNVERIFIABLE");
            }
            result.put(textKey, item);
        });
        return Collections.unmodifiableMap(result);
    }

    private List<String> codeList(Object value) {
        if (!(value instanceof Collection<?> collection)) {
            throw unmappable("LEGACY_METADATA_UNVERIFIABLE");
        }
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        for (Object item : collection) {
            if (!(item instanceof String code) || !SAFE_CODE.matcher(code).matches()) {
                throw unmappable("LEGACY_METADATA_UNVERIFIABLE");
            }
            codes.add(code);
        }
        return codes.stream().sorted().toList();
    }

    private String verifiedStatus(Object value) {
        if (!(value instanceof String status) || !USER_STATUSES.contains(status)) {
            throw unmappable("LEGACY_METADATA_UNVERIFIABLE");
        }
        return status;
    }

    private UUID verifiedUuid(Object value) {
        if (!(value instanceof String text)) {
            throw unmappable("LEGACY_METADATA_UNVERIFIABLE");
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException invalidUuid) {
            throw unmappable("LEGACY_METADATA_UNVERIFIABLE");
        }
    }

    private Map<String, Object> collectionDiff(String field, List<String> before, List<String> after) {
        List<String> added = after.stream().filter(value -> !before.contains(value)).toList();
        List<String> removed = before.stream().filter(value -> !after.contains(value)).toList();
        return Map.of("field", field, "added", added, "removed", removed);
    }

    private String safeCorrelation(String value) {
        if (value == null || !SAFE_CORRELATION.matcher(value).matches()) {
            return null;
        }
        return SensitiveValueRedactor.redactText(value).equals(value) ? value : null;
    }

    private String safeRemoteAddress(String value) {
        return value != null && SAFE_REMOTE_ADDRESS.matcher(value).matches() ? value : null;
    }

    private String fingerprint(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 12);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required for IAM backfill identity protection", exception);
        }
    }

    private MappingResult mapped(List<IamAuditBackfillProjection> projections) {
        return MappingResult.mapped(projections);
    }

    private UnmappableRow unmappable(String code) {
        return new UnmappableRow(code);
    }

    public record MappingResult(List<IamAuditBackfillProjection> projections, String unmappableCode) {

        public MappingResult {
            projections = List.copyOf(projections == null ? List.of() : projections);
            if (projections.isEmpty() == (unmappableCode == null)) {
                throw new IllegalArgumentException("Mapping result must be either mapped or unmappable");
            }
        }

        static MappingResult mapped(List<IamAuditBackfillProjection> projections) {
            return new MappingResult(projections, null);
        }

        static MappingResult unmappable(String code) {
            return new MappingResult(List.of(), code);
        }

        public boolean mapped() {
            return !projections.isEmpty();
        }
    }

    private static final class UnmappableRow extends RuntimeException {

        private final String code;

        private UnmappableRow(String code) {
            super(code, null, false, false);
            this.code = code;
        }
    }
}
