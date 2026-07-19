package com.svedentsov.qa.audit.query;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditQueryFilterTest {

    private static final Instant NOW = Instant.parse("2026-07-16T10:00:00Z");

    @Test
    void normalizesBoundedCatalogFiltersAndExactIdentifiers() {
        UUID projectId = UUID.randomUUID();
        AuditQueryFilter filter = AuditQueryFilter.parse(Map.of(
                "from", List.of("2026-07-15T10:00:00Z"),
                "to", List.of("2026-07-16T10:00:00Z"),
                "category", List.of("security_access,agent_lifecycle"),
                "eventType", List.of("auth.login.failed"),
                "outcome", List.of("failure"),
                "actorType", List.of("human"),
                "actorId", List.of("user:123"),
                "projectId", List.of(projectId.toString()),
                "limit", List.of("50")
        ), NOW);

        assertThat(filter.categories()).containsExactly("AGENT_LIFECYCLE", "SECURITY_ACCESS");
        assertThat(filter.outcomes()).containsExactly("FAILURE");
        assertThat(filter.actorType()).isEqualTo("HUMAN");
        assertThat(filter.projectId()).isEqualTo(projectId);
        assertThat(filter.canonical()).contains("auth.login.failed", projectId.toString());
    }

    @Test
    void defaultsToLastDayAndRejectsUnboundedOrUnindexedInput() {
        AuditQueryFilter defaults = AuditQueryFilter.parse(Map.of(), NOW);
        assertThat(Duration.between(defaults.from(), defaults.to())).isEqualTo(Duration.ofHours(24));

        assertInvalid(Map.of(
                "from", List.of("2026-06-01T00:00:00Z"),
                "to", List.of("2026-07-16T00:00:00Z")
        ));
        assertInvalid(Map.of("eventType", List.of("unknown.event.type")));
        assertInvalid(Map.of("actorId", List.of("value\nforged")));
        assertInvalid(Map.of("actorId", List.of(" ")));
        assertInvalid(Map.of("category", List.of("SECURITY_ACCESS,")));
        assertInvalid(Map.of("arbitraryGroupBy", List.of("actorId")));
        assertInvalid(Map.of("from", List.of("2026-07-15T10:00:00+03:00")));
    }

    private void assertInvalid(Map<String, List<String>> params) {
        assertThatThrownBy(() -> AuditQueryFilter.parse(params, NOW))
                .isInstanceOfSatisfying(AuditQueryException.class,
                        error -> assertThat(error.code()).isEqualTo("AUDIT_FILTER_INVALID"));
    }
}
