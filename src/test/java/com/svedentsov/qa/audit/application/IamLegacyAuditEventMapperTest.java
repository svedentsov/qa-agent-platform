package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class IamLegacyAuditEventMapperTest {

    private static final Instant OCCURRED_AT = Instant.parse("2026-07-01T10:00:00Z");
    private static final UUID ACTOR_ID = UUID.fromString("00000000-0000-0000-0000-000000000701");

    @Test
    void mapsOnlyApprovedIamEventsIntoCatalogValidPrivacySafeProjections() {
        IamLegacyAuditEventMapper mapper = new IamLegacyAuditEventMapper();
        AuditEventFactory factory = new AuditEventFactory(
                new ObjectMapper().findAndRegisterModules(), "test"
        );
        Map<IamLegacyAuditRow, List<String>> approved = new LinkedHashMap<>();
        approved.put(row(1, "INITIAL_ADMIN_BOOTSTRAPPED", "SYSTEM", "USER", Map.of()),
                List.of("access.bootstrap.completed"));
        approved.put(row(2, "EMERGENCY_ADMIN_RECOVERED", "RECOVERY", "USER", Map.of()),
                List.of("access.recovery.completed"));
        approved.put(row(3, "USER_CREATED", "HUMAN", "USER", Map.of(
                "after", Map.of("email", "created-private@example.test")
        )), List.of("access.user.created"));
        approved.put(row(4, "USER_PROFILE_UPDATED", "HUMAN", "USER", Map.of(
                "before", Map.of("displayName", "Private Before", "email", "before-private@example.test",
                        "status", "ACTIVE"),
                "after", Map.of("displayName", "Private After", "email", "after-private@example.test",
                        "status", "LOCKED")
        )), List.of("access.user.profile_updated", "access.user.status_changed"));
        approved.put(row(5, "USER_ACCESS_REPLACED", "HUMAN", "USER", Map.of(
                "before", Map.of("roles", List.of("USER"), "directPermissions", List.of("PROJECT_VIEW")),
                "after", Map.of("roles", List.of("ADMIN"), "directPermissions", List.of("AUDIT_VIEW"))
        )), List.of("access.user.permissions_replaced"));
        approved.put(row(6, "USER_TEMPORARY_PASSWORD_RESET", "HUMAN", "USER", Map.of(
                "temporaryCredential", "must-never-copy"
        )), List.of("access.user.temporary_password_reset"));
        approved.put(row(7, "USER_PASSWORD_CHANGED", "HUMAN", "USER", Map.of(
                "password", "must-never-copy"
        )), List.of("access.user.password_changed"));
        approved.put(row(8, "USER_SESSIONS_REVOKED", "HUMAN", "USER", Map.of()),
                List.of("access.user.sessions_revoked"));
        approved.put(row(9, "ROLE_PERMISSIONS_REPLACED", "HUMAN", "ROLE", Map.of(
                "before", Map.of("permissions", List.of("PROJECT_VIEW")),
                "after", Map.of("permissions", List.of("AUDIT_VIEW"))
        )), List.of("access.role.permissions_replaced"));
        approved.put(row(10, "PROJECT_MEMBERSHIP_GRANTED", "HUMAN",
                "PROJECT_MEMBERSHIP", Map.of(
                        "projectId", uuid(210).toString(),
                        "userId", uuid(211).toString()
                )), List.of("access.project.membership_granted"));
        approved.put(row(11, "PROJECT_MEMBERSHIP_REVOKED", "HUMAN",
                "PROJECT_MEMBERSHIP", Map.of(
                        "projectId", uuid(210).toString(),
                        "userId", uuid(211).toString()
                )), List.of("access.project.membership_revoked"));

        approved.forEach((row, eventTypes) -> {
            IamLegacyAuditEventMapper.MappingResult result = mapper.map(row);
            assertThat(result.mapped()).isTrue();
            assertThat(result.projections())
                    .extracting(projection -> projection.draft().eventType())
                    .containsExactlyElementsOf(eventTypes);
            result.projections().forEach(projection -> {
                assertThat(projection.draft().source().provenance())
                        .isEqualTo(AuditProvenance.BACKFILLED_VERIFIED);
                String canonical = factory.serialize(factory.materializeBackfill(
                        projection.draft(), projection.trustedContext()
                ));
                assertThat(canonical).doesNotContain(
                        "created-private@example.test", "before-private@example.test",
                        "after-private@example.test", "Private Before", "Private After",
                        "must-never-copy", "operator-private@example.test"
                );
            });
        });

        IamLegacyAuditEventMapper.MappingResult unknown = mapper.map(row(
                12, "FUTURE_UNAPPROVED_EVENT", "HUMAN", "USER", Map.of("raw", "private")
        ));
        assertThat(unknown.mapped()).isFalse();
        assertThat(unknown.unmappableCode()).isEqualTo("EVENT_TYPE_NOT_APPROVED");
    }

    private IamLegacyAuditRow row(
            long suffix,
            String eventType,
            String actorType,
            String targetType,
            Map<String, Object> metadata
    ) {
        return new IamLegacyAuditRow(
                uuid(suffix), OCCURRED_AT.plusSeconds(suffix), eventType, "SUCCESS",
                ACTOR_ID, "operator-private@example.test", actorType,
                targetType, uuid(100 + suffix), "correlation-" + suffix, "127.0.0.1", metadata
        );
    }

    private static UUID uuid(long suffix) {
        return UUID.fromString("00000000-0000-0000-0000-%012d".formatted(suffix));
    }
}
