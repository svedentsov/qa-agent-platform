package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.svedentsov.qa.audit.api.AuditApiDtos;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditCursorCodec;
import com.svedentsov.qa.audit.query.AuditFacetCount;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryException;
import com.svedentsov.qa.audit.query.AuditQueryFilter;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
import com.svedentsov.qa.audit.query.AuditRelatedEvent;
import com.svedentsov.qa.audit.query.AuditSummary;
import com.svedentsov.qa.audit.security.AuditFieldPolicy;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class AuditQueryServiceExtendedTest {

    private static final Instant NOW = Instant.parse("2026-07-16T10:00:00Z");
    private static final AuditAuthorizedScope SCOPE = AuditAuthorizedScope.instanceAdmin(
            "admin-id", List.of("ROLE_ADMIN", "AUDIT_VIEW")
    );

    @Test
    void mapsRelatedFacetsSummaryAndRecordedAtProbe() {
        AuditQueryEvent event = event();
        AuditQueryRepository repository = new StubRepository() {
            @Override
            public Mono<AuditQueryEvent> findById(UUID eventId, AuditAuthorizedScope scope) {
                return event.eventId().equals(eventId) ? Mono.just(event) : Mono.empty();
            }

            @Override
            public Mono<List<AuditRelatedEvent>> findRelated(UUID eventId, int limit, AuditAuthorizedScope scope) {
                return Mono.just(List.of(new AuditRelatedEvent(event, AuditRelatedEvent.Relation.CAUSED_BY)));
            }

            @Override
            public Mono<List<AuditFacetCount>> facets(AuditQueryFilter filter, AuditAuthorizedScope scope) {
                return Mono.just(List.of(
                        new AuditFacetCount("category", "SECURITY_ACCESS", 4),
                        new AuditFacetCount("outcome", "FAILURE", 3),
                        new AuditFacetCount("severity", "WARNING", 3),
                        new AuditFacetCount("eventType", "auth.login.failed", 3)
                ));
            }

            @Override
            public Mono<AuditSummary> summary(AuditQueryFilter filter, AuditAuthorizedScope scope) {
                return Mono.just(new AuditSummary(4, 1, 3, 0, 0, 2));
            }

            @Override
            public Mono<Instant> newestRecordedAfter(
                    AuditQueryFilter filter, Instant sinceSnapshot, Instant checkedAt,
                    AuditAuthorizedScope scope
            ) {
                return Mono.just(NOW.minusSeconds(1));
            }
        };
        AuditQueryService service = service(repository, Duration.ofSeconds(1));

        AuditApiDtos.RelatedEvents related = service.related(event.eventId().toString(), "10", SCOPE).block();
        assertThat(related.items()).singleElement()
                .extracting(AuditApiDtos.RelatedEvent::relation).isEqualTo("CAUSED_BY");

        Map<String, List<String>> filters = Map.of(
                "from", List.of("2026-07-15T10:00:00Z"),
                "to", List.of("2026-07-16T10:00:00Z")
        );
        AuditApiDtos.Facets facets = service.facets(filters, SCOPE).block();
        assertThat(facets.categories()).containsExactly(new AuditApiDtos.FacetValue("SECURITY_ACCESS", 4));
        assertThat(service.summary(filters, SCOPE).block().failures()).isEqualTo(3);

        AuditApiDtos.NewEventsProbe probe = service.newEvents(Map.of(
                "sinceSnapshot", List.of("2026-07-16T09:59:00Z")
        ), SCOPE).block();
        assertThat(probe.hasNewEvents()).isTrue();
        assertThat(probe.newestRecordedAt()).isEqualTo(NOW.minusSeconds(1));
    }

    @Test
    void rejectsUnboundedAggregateControlsAndMapsTimeoutWithoutLeakingCause() {
        AuditQueryService service = service(new StubRepository(), Duration.ofSeconds(1));
        assertFilterInvalid(service.facets(Map.of("limit", List.of("100")), SCOPE));
        assertFilterInvalid(service.newEvents(Map.of(), SCOPE));
        assertFilterInvalid(service.related(UUID.randomUUID().toString(), "101", SCOPE));

        AuditQueryRepository never = new StubRepository() {
            private final AuditQueryEvent anchor = event();

            @Override
            public Mono<AuditQueryEvent> findById(UUID eventId, AuditAuthorizedScope scope) {
                return Mono.just(anchor);
            }

            @Override
            public Mono<List<AuditRelatedEvent>> findRelated(UUID eventId, int limit, AuditAuthorizedScope scope) {
                return Mono.never();
            }
        };
        StepVerifier.create(service(never, Duration.ofMillis(10))
                        .related(UUID.randomUUID().toString(), "1", SCOPE))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AuditQueryException.class);
                    assertThat(((AuditQueryException) error).code()).isEqualTo("AUDIT_SOURCE_INCOMPLETE");
                    assertThat(error.getMessage()).doesNotContain("timed out");
                })
                .verify();
    }

    @Test
    void relatedRequiresAuthorizedAnchorBeforeTraversalAndDoesNotDiscloseExistence() {
        AtomicInteger traversalCalls = new AtomicInteger();
        AuditQueryRepository hiddenAnchor = new StubRepository() {
            @Override
            public Mono<AuditQueryEvent> findById(UUID eventId, AuditAuthorizedScope scope) {
                return Mono.empty();
            }

            @Override
            public Mono<List<AuditRelatedEvent>> findRelated(
                    UUID eventId,
                    int limit,
                    AuditAuthorizedScope scope
            ) {
                traversalCalls.incrementAndGet();
                return Mono.just(List.of(new AuditRelatedEvent(
                        event(), AuditRelatedEvent.Relation.SAME_TARGET
                )));
            }
        };

        StepVerifier.create(service(hiddenAnchor, Duration.ofSeconds(1))
                        .related(UUID.randomUUID().toString(), "10", SCOPE))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOfSatisfying(AuditQueryException.class,
                                queryError -> assertThat(queryError.code())
                                        .isEqualTo("AUDIT_EVENT_NOT_FOUND")))
                .verify();
        assertThat(traversalCalls).hasValue(0);
    }

    private void assertFilterInvalid(Mono<?> operation) {
        StepVerifier.create(operation)
                .expectErrorSatisfies(error -> assertThat(((AuditQueryException) error).code())
                        .isEqualTo("AUDIT_FILTER_INVALID"))
                .verify();
    }

    private AuditQueryService service(AuditQueryRepository repository, Duration timeout) {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        return new AuditQueryService(
                repository,
                new AuditCursorCodec(
                        mapper, "audit-query-extended-test-secret-at-least-32-bytes",
                        Duration.ofMinutes(15), clock
                ),
                new AuditFieldPolicy(), clock, timeout
        );
    }

    private AuditQueryEvent event() {
        return new AuditQueryEvent(
                UUID.randomUUID(), "auth.login.failed", (short) 1, "SECURITY_ACCESS",
                NOW.minusSeconds(1), NOW.minusSeconds(1), NOW.minusSeconds(1),
                "test", "failed", "FAILURE", "WARNING", "audit.auth.login.failed",
                "INVALID_CREDENTIALS", null,
                "HUMAN", "user-id", "Masked user", null, null, null,
                null, null, null, "USER_LOGIN", "masked:user", null,
                null, null, "INSTANCE", null,
                "request-1", "correlation-1", null, null,
                null, null, null, null, null, null, null,
                "auth", "login_attempt", UUID.randomUUID().toString(), 0, "NATIVE",
                "SENSITIVE", "NOT_REQUIRED", "SECURITY_ACCESS",
                JsonNodeFactory.instance.arrayNode(), JsonNodeFactory.instance.objectNode()
        );
    }

    private static class StubRepository implements AuditQueryRepository {
        @Override
        public Mono<List<AuditQueryEvent>> findPage(PageRequest request, AuditAuthorizedScope scope) {
            return Mono.just(List.of());
        }

        @Override
        public Mono<AuditQueryEvent> findById(UUID eventId, AuditAuthorizedScope scope) {
            return Mono.empty();
        }
    }
}
