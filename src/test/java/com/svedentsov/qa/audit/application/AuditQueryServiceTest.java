package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.svedentsov.qa.audit.api.AuditApiDtos;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditCursorCodec;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryException;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
import com.svedentsov.qa.audit.security.AuditFieldPolicy;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuditQueryServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-16T10:00:00Z");
    private static final String FROM = "2026-07-15T10:00:00Z";
    private static final String TO = "2026-07-16T10:00:00Z";
    private static final AuditAuthorizedScope SCOPE = AuditAuthorizedScope.instanceAdmin(
            "admin-id", List.of("ROLE_ADMIN", "AUDIT_VIEW")
    );

    @Test
    void createsStableSnapshotCursorAndUsesKeysetForNextPage() {
        CapturingRepository repository = new CapturingRepository();
        repository.pages.add(List.of(
                event(NOW.minusSeconds(1), "INTERNAL"),
                event(NOW.minusSeconds(2), "INTERNAL"),
                event(NOW.minusSeconds(3), "INTERNAL")
        ));
        repository.pages.add(List.of());
        AuditQueryService service = service(repository);
        Map<String, List<String>> firstParams = Map.of(
                "from", List.of(FROM), "to", List.of(TO), "limit", List.of("2")
        );

        AuditApiDtos.EventPage first = service.list(firstParams, SCOPE).block();
        assertThat(first).isNotNull();
        assertThat(first.items()).hasSize(2);
        assertThat(first.hasMore()).isTrue();
        assertThat(first.nextCursor()).isNotBlank();
        assertThat(repository.requests.getFirst().snapshotAt()).isEqualTo(NOW);

        Map<String, List<String>> secondParams = Map.of(
                "from", List.of(FROM), "to", List.of(TO), "limit", List.of("2"),
                "cursor", List.of(first.nextCursor())
        );
        service.list(secondParams, SCOPE).block();
        AuditQueryRepository.PageRequest second = repository.requests.get(1);
        assertThat(second.snapshotAt()).isEqualTo(NOW);
        assertThat(second.afterOccurredAt()).isEqualTo(first.items().getLast().occurredAt());
        assertThat(second.afterEventId()).isEqualTo(first.items().getLast().eventId());
    }

    @Test
    void reusesImplicitDefaultWindowWhenClockAdvancesBetweenPages() {
        CapturingRepository repository = new CapturingRepository();
        repository.pages.add(List.of(
                event(NOW.minusSeconds(1), "INTERNAL"),
                event(NOW.minusSeconds(2), "INTERNAL")
        ));
        repository.pages.add(List.of());
        MutableClock clock = new MutableClock(NOW);
        AuditQueryService service = service(repository, clock);

        AuditApiDtos.EventPage first = service.list(Map.of("limit", List.of("1")), SCOPE).block();
        assertThat(first).isNotNull();
        clock.advance(Duration.ofSeconds(2));

        service.list(Map.of(
                "limit", List.of("1"),
                "cursor", List.of(first.nextCursor())
        ), SCOPE).block();

        assertThat(repository.requests).hasSize(2);
        assertThat(repository.requests.get(1).filter()).isEqualTo(repository.requests.getFirst().filter());
        assertThat(repository.requests.get(1).snapshotAt()).isEqualTo(NOW);
    }

    @Test
    void rejectsCursorWhenFilterOrAuthorizedScopeChanges() {
        CapturingRepository repository = new CapturingRepository();
        repository.pages.add(List.of(
                event(NOW.minusSeconds(1), "INTERNAL"),
                event(NOW.minusSeconds(2), "INTERNAL")
        ));
        AuditQueryService service = service(repository);
        AuditApiDtos.EventPage first = service.list(Map.of(
                "from", List.of(FROM), "to", List.of(TO), "limit", List.of("1")
        ), SCOPE).block();

        StepVerifier.create(service.list(Map.of(
                        "from", List.of(FROM), "to", List.of(TO), "limit", List.of("1"),
                        "actorId", List.of("another-user"), "cursor", List.of(first.nextCursor())
                ), SCOPE))
                .expectErrorSatisfies(error -> assertThat(((AuditQueryException) error).code())
                        .isEqualTo("AUDIT_CURSOR_INVALID"))
                .verify();

        StepVerifier.create(service.list(Map.of(
                        "from", List.of(FROM), "to", List.of(TO), "limit", List.of("1"),
                        "cursor", List.of(first.nextCursor())
                ), AuditAuthorizedScope.instanceAdmin("other-admin", List.of("ROLE_ADMIN"))))
                .expectErrorSatisfies(error -> assertThat(((AuditQueryException) error).code())
                        .isEqualTo("AUDIT_CURSOR_INVALID"))
                .verify();
    }

    @Test
    void ordinaryDetailOmitsSensitiveEvidenceAndCanonicalStorageFields() throws Exception {
        AuditQueryEvent sensitive = event(NOW, "SENSITIVE");
        AuditQueryRepository repository = new AuditQueryRepository() {
            @Override
            public Mono<List<AuditQueryEvent>> findPage(PageRequest request, AuditAuthorizedScope scope) {
                return Mono.just(List.of());
            }

            @Override
            public Mono<AuditQueryEvent> findById(UUID eventId, AuditAuthorizedScope scope) {
                return Mono.just(sensitive);
            }
        };
        AuditApiDtos.EventDetail detail = service(repository).detail(sensitive.eventId().toString(), SCOPE).block();
        String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(detail);

        assertThat(detail).isNotNull();
        assertThat(detail.restrictedFieldsOmitted()).isTrue();
        assertThat(json)
                .doesNotContain("failureCode", "canonicalPayload", "integrityHash", "remoteAddress", "userAgent")
                .doesNotContain("\"changes\"", "\"metadata\"");
    }

    private AuditQueryService service(AuditQueryRepository repository) {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        return service(repository, clock, mapper);
    }

    private AuditQueryService service(AuditQueryRepository repository, Clock clock) {
        return service(repository, clock, new ObjectMapper().findAndRegisterModules());
    }

    private AuditQueryService service(AuditQueryRepository repository, Clock clock, ObjectMapper mapper) {
        return new AuditQueryService(
                repository,
                new AuditCursorCodec(
                        mapper, "audit-query-service-test-secret-at-least-32-bytes",
                        Duration.ofMinutes(15), clock
                ),
                new AuditFieldPolicy(),
                clock
        );
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant current) {
            this.current = current;
        }

        private void advance(Duration duration) {
            current = current.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return zone.equals(ZoneOffset.UTC) ? this : Clock.fixed(current, zone);
        }

        @Override
        public Instant instant() {
            return current;
        }
    }

    private static AuditQueryEvent event(Instant occurredAt, String classification) {
        return new AuditQueryEvent(
                UUID.randomUUID(), "auth.login.failed", (short) 1, "SECURITY_ACCESS",
                occurredAt, occurredAt, occurredAt, "test", "failed", "FAILURE", "WARNING",
                "audit.auth.login.failed", "INVALID_CREDENTIALS", null,
                "HUMAN", "user-id", "Masked user", null, null, null,
                null, null, null, "USER_LOGIN", "masked:user", null,
                null, null, "INSTANCE", null,
                "request-1", "correlation-1", null, null,
                null, null, null, null, null, null, null,
                "auth", "login_attempt", UUID.randomUUID().toString(), 0, "NATIVE",
                classification, "NOT_REQUIRED", "SECURITY_ACCESS",
                JsonNodeFactory.instance.arrayNode(),
                JsonNodeFactory.instance.objectNode().put("failureCode", "INVALID_CREDENTIALS")
        );
    }

    private static final class CapturingRepository implements AuditQueryRepository {
        private final Deque<List<AuditQueryEvent>> pages = new ArrayDeque<>();
        private final List<PageRequest> requests = new ArrayList<>();

        @Override
        public Mono<List<AuditQueryEvent>> findPage(PageRequest request, AuditAuthorizedScope scope) {
            requests.add(request);
            return Mono.just(pages.isEmpty() ? List.of() : pages.removeFirst());
        }

        @Override
        public Mono<AuditQueryEvent> findById(UUID eventId, AuditAuthorizedScope scope) {
            return Mono.empty();
        }
    }
}
