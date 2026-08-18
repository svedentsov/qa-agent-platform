package com.svedentsov.qa.audit.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.AuditEventFactory;
import com.svedentsov.qa.audit.application.AuditQueryService;
import com.svedentsov.qa.audit.api.AuditApiDtos;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditEventEnvelope;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditCursorCodec;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryException;
import com.svedentsov.qa.audit.query.AuditQueryFilter;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
import com.svedentsov.qa.audit.security.AuditFieldPolicy;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.test.StepVerifier;

import java.sql.Connection;
import java.sql.Statement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresAuditQueryRepositoryTest {

    private static final String QUERY_PASSWORD = "audit-query-test-password";
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_query")
            .withUsername("qa")
            .withPassword("qa");
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final AuditAuthorizedScope SCOPE = AuditAuthorizedScope.instanceAdmin(
            "admin-id", List.of("ROLE_ADMIN", "AUDIT_VIEW")
    );

    private static PostgresAuditQueryRepository repository;
    private static PostgresAuditEventStore eventStore;
    private static AuditEventFactory eventFactory;
    private static DatabaseClient queryDatabase;

    @BeforeAll
    static void setUp() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_query LOGIN PASSWORD '" + QUERY_PASSWORD + "'");
            statement.execute("CREATE ROLE qa_audit_retention NOLOGIN");
            statement.execute("""
                    CREATE TABLE async_tasks (
                        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        session_id UUID,
                        status VARCHAR(50) NOT NULL,
                        error_message TEXT,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            createSchedulerSourceTables(statement);
        }
        Flyway flyway = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .baselineVersion("410")
                .target("430")
                .load();
        flyway.baseline();
        flyway.migrate();

        String ownerUrl = r2dbcUrl(POSTGRES.getUsername(), POSTGRES.getPassword());
        String queryUrl = r2dbcUrl("qa_audit_query", QUERY_PASSWORD);
        DatabaseClient ownerDatabase = DatabaseClient.create(ConnectionFactories.get(ownerUrl));
        queryDatabase = DatabaseClient.create(ConnectionFactories.get(queryUrl));
        eventFactory = new AuditEventFactory(MAPPER, "test");
        eventStore = new PostgresAuditEventStore(ownerDatabase, MAPPER, eventFactory);
        repository = new PostgresAuditQueryRepository(queryDatabase, MAPPER);
    }

    @AfterAll
    static void tearDown() {
        POSTGRES.stop();
    }

    @Test
    void appliesBoundedFiltersAndReadsSafeDetailThroughDedicatedRole() {
        Instant base = Instant.now().minusSeconds(60);
        AuditEventEnvelope alice = append("query-alice", "alice-id", base.plusSeconds(3), "INVALID_CREDENTIALS");
        append("query-bob", "bob-id", base.plusSeconds(2), "POLICY_DENIED");
        AuditQueryFilter filter = filter(base.minusSeconds(1), base.plusSeconds(10), Map.of(
                "actorId", List.of("alice-id"),
                "outcome", List.of("FAILURE"),
                "eventType", List.of("auth.login.failed")
        ));

        List<AuditQueryEvent> rows = repository.findPage(new AuditQueryRepository.PageRequest(
                filter, Instant.now().plusSeconds(5), null, null, 10
        ), SCOPE).block();
        assertThat(rows).extracting(AuditQueryEvent::eventId).containsExactly(alice.eventId());

        AuditQueryEvent detail = repository.findById(alice.eventId(), SCOPE).block();
        assertThat(detail).isNotNull();
        assertThat(detail.metadata().path("failureCode").asText()).isEqualTo("INVALID_CREDENTIALS");
        assertThat(detail.getClass().getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .doesNotContain("canonicalPayload", "integrityHash", "remoteAddress", "userAgent", "tokenFingerprint");

        assertThatThrownBy(() -> repository.findById(alice.eventId(), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void keysetPagesHaveNoDuplicatesAndSnapshotExcludesLaterRecordedRows() {
        Instant base = Instant.now().minusSeconds(30);
        List<AuditEventEnvelope> events = List.of(
                append("page-1", "page-user", base.plusSeconds(3), "FAILURE_ONE"),
                append("page-2", "page-user", base.plusSeconds(2), "FAILURE_TWO"),
                append("page-3", "page-user", base.plusSeconds(1), "FAILURE_THREE")
        );
        AuditQueryFilter filter = filter(base.minusSeconds(1), base.plusSeconds(10), Map.of(
                "actorId", List.of("page-user")
        ));
        Instant snapshot = Instant.now().plusSeconds(2);

        List<AuditQueryEvent> first = repository.findPage(new AuditQueryRepository.PageRequest(
                filter, snapshot, null, null, 2
        ), SCOPE).block();
        assertThat(first).hasSize(2);
        AuditQueryEvent last = first.getLast();
        List<AuditQueryEvent> second = repository.findPage(new AuditQueryRepository.PageRequest(
                filter, snapshot, last.occurredAt(), last.eventId(), 2
        ), SCOPE).block();

        List<UUID> ids = new ArrayList<>();
        first.forEach(event -> ids.add(event.eventId()));
        second.forEach(event -> ids.add(event.eventId()));
        assertThat(ids).containsExactly(
                events.get(0).eventId(), events.get(1).eventId(), events.get(2).eventId()
        );
        assertThat(new HashSet<>(ids)).hasSize(ids.size());
    }

    @Test
    void eventRecordedAfterSnapshotIsExcludedEvenWhenItsOccurredAtBelongsInsideTheOpenPage() {
        String actorId = "late-snapshot-user";
        Instant base = Instant.now().minusSeconds(600);
        AuditEventEnvelope newestSeed = append(
                "late-snapshot-seed-newest", actorId, base.plusSeconds(3), "SEED_NEWEST"
        );
        AuditEventEnvelope oldestSeed = append(
                "late-snapshot-seed-oldest", actorId, base.plusSeconds(1), "SEED_OLDEST"
        );
        AuditQueryFilter filter = filter(base.minusSeconds(1), base.plusSeconds(10), Map.of(
                "actorId", List.of(actorId)
        ));

        Instant snapshotAt = Instant.now().plusMillis(20);
        awaitAfter(snapshotAt);
        AuditEventEnvelope late = append(
                "late-snapshot-after-cutoff", actorId, base.plusSeconds(2), "LATE_RECORDED"
        );
        assertThat(late.recordedAt()).isAfter(snapshotAt);

        List<AuditQueryEvent> page = repository.findPage(new AuditQueryRepository.PageRequest(
                filter, snapshotAt, null, null, 10
        ), SCOPE).block();

        assertThat(page).extracting(AuditQueryEvent::eventId)
                .containsExactly(newestSeed.eventId(), oldestSeed.eventId())
                .doesNotContain(late.eventId());
    }

    @Test
    void fixedSnapshotKeysetHasNoDuplicatesOrGapsWhileOldOccurredAtEventsAreWrittenConcurrently() throws Exception {
        String actorId = "concurrent-snapshot-user";
        Instant base = Instant.now().minusSeconds(1_200);
        List<AuditEventEnvelope> seed = new ArrayList<>();
        for (int index = 0; index < 37; index++) {
            seed.add(append(
                    "concurrent-snapshot-seed-" + index,
                    actorId,
                    base.plusSeconds(index),
                    "SEED_" + index
            ));
        }
        AuditQueryFilter filter = filter(base.minusSeconds(1), base.plusSeconds(120), Map.of(
                "actorId", List.of(actorId)
        ));
        Instant snapshotAt = Instant.now().plusMillis(20);
        awaitAfter(snapshotAt);

        List<UUID> expected = repository.findPage(new AuditQueryRepository.PageRequest(
                        filter, snapshotAt, null, null, 100
                ), SCOPE).block().stream()
                .map(AuditQueryEvent::eventId)
                .toList();
        assertThat(expected).hasSize(seed.size());

        CountDownLatch firstConcurrentWrite = new CountDownLatch(1);
        CompletableFuture<List<AuditEventEnvelope>> concurrentWriter = CompletableFuture.supplyAsync(() -> {
            List<AuditEventEnvelope> written = new ArrayList<>();
            for (int index = 0; index < 24; index++) {
                written.add(append(
                        "concurrent-snapshot-late-" + index,
                        actorId,
                        base.plusSeconds(index).plusMillis(500),
                        "LATE_" + index
                ));
                if (index == 0) {
                    firstConcurrentWrite.countDown();
                }
                LockSupport.parkNanos(Duration.ofMillis(2).toNanos());
            }
            return List.copyOf(written);
        });
        assertThat(firstConcurrentWrite.await(10, TimeUnit.SECONDS)).isTrue();

        List<AuditQueryEvent> paged = readAll(filter, snapshotAt, 4);
        List<AuditEventEnvelope> lateWrites = concurrentWriter.get(30, TimeUnit.SECONDS);

        assertThat(lateWrites).allSatisfy(event -> assertThat(event.recordedAt()).isAfter(snapshotAt));
        assertThat(paged).extracting(AuditQueryEvent::eventId).containsExactlyElementsOf(expected);
        assertThat(paged).extracting(AuditQueryEvent::eventId).doesNotHaveDuplicates();
        assertThat(paged).extracting(AuditQueryEvent::eventId)
                .doesNotContainAnyElementsOf(lateWrites.stream().map(AuditEventEnvelope::eventId).toList());
    }

    @Test
    void sameOccurredAtUsesEventIdAsAStableKeysetTieBreaker() {
        String actorId = "same-timestamp-user";
        Instant occurredAt = Instant.now().minusSeconds(900);
        for (int index = 0; index < 9; index++) {
            append("same-timestamp-" + index, actorId, occurredAt, "TIE_" + index);
        }
        AuditQueryFilter filter = filter(occurredAt.minusSeconds(1), occurredAt.plusSeconds(1), Map.of(
                "actorId", List.of(actorId)
        ));
        Instant snapshotAt = Instant.now().plusMillis(20);

        List<AuditQueryEvent> databasePage = repository.findPage(new AuditQueryRepository.PageRequest(
                        filter, snapshotAt, null, null, 20
                ), SCOPE).block();
        assertThat(databasePage).hasSize(9);
        Instant persistedOccurredAt = databasePage.getFirst().occurredAt();
        List<UUID> databaseOrder = databasePage.stream()
                .map(AuditQueryEvent::eventId)
                .toList();
        List<AuditQueryEvent> oneAtATime = readAll(filter, snapshotAt, 1);

        assertThat(databaseOrder).hasSize(9);
        assertThat(oneAtATime).extracting(AuditQueryEvent::occurredAt)
                .containsOnly(persistedOccurredAt);
        assertThat(oneAtATime).extracting(AuditQueryEvent::eventId)
                .containsExactlyElementsOf(databaseOrder)
                .doesNotHaveDuplicates();
    }

    @Test
    void cursorCreatedFromPostgresPageCannotBeReusedAcrossFiltersOrAuthorizedScopes() {
        String actorId = "cursor-binding-user";
        Instant base = Instant.now().minusSeconds(300);
        append("cursor-binding-1", actorId, base.plusSeconds(1), "CURSOR_1");
        append("cursor-binding-2", actorId, base.plusSeconds(2), "CURSOR_2");
        append("cursor-binding-3", actorId, base.plusSeconds(3), "CURSOR_3");

        Instant now = Instant.now().plusSeconds(1);
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        AuditQueryService service = new AuditQueryService(
                repository,
                new AuditCursorCodec(
                        MAPPER,
                        "postgres-audit-cursor-acceptance-secret-at-least-32-bytes",
                        Duration.ofMinutes(15),
                        clock
                ),
                new AuditFieldPolicy(),
                clock
        );
        Map<String, List<String>> firstRequest = Map.of(
                "from", List.of(base.minusSeconds(1).toString()),
                "to", List.of(now.toString()),
                "actorId", List.of(actorId),
                "limit", List.of("1")
        );
        AuditApiDtos.EventPage first = service.list(firstRequest, SCOPE).block();
        assertThat(first).isNotNull();
        assertThat(first.nextCursor()).isNotBlank();

        StepVerifier.create(service.list(Map.of(
                        "from", List.of(base.minusSeconds(1).toString()),
                        "to", List.of(now.toString()),
                        "actorId", List.of("different-user"),
                        "limit", List.of("1"),
                        "cursor", List.of(first.nextCursor())
                ), SCOPE))
                .expectErrorSatisfies(PostgresAuditQueryRepositoryTest::assertInvalidCursor)
                .verify();

        StepVerifier.create(service.list(Map.of(
                        "from", List.of(base.minusSeconds(1).toString()),
                        "to", List.of(now.toString()),
                        "actorId", List.of(actorId),
                        "limit", List.of("1"),
                        "cursor", List.of(first.nextCursor())
                ), AuditAuthorizedScope.instanceAdmin("other-admin", List.of("ROLE_ADMIN", "AUDIT_VIEW"))))
                .expectErrorSatisfies(PostgresAuditQueryRepositoryTest::assertInvalidCursor)
                .verify();
    }

    @Test
    void dedicatedQueryRoleCannotMutateCanonicalStore() {
        StepVerifier.create(queryDatabase.sql("DELETE FROM audit_events").fetch().rowsUpdated())
                .expectErrorMatches(error -> error.getMessage() != null
                        && error.getMessage().toLowerCase().contains("permission denied"))
                .verify();
    }

    @Test
    void relatedFacetsSummaryAndNewEventProbeShareTheAuthorizedRepositoryBoundary() {
        Instant base = Instant.now().minusSeconds(20);
        UUID runId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AuditEventEnvelope anchor = append(
                "related-anchor", "related-user", base.plusSeconds(1), "RELATED_ANCHOR",
                "masked:related", runId, taskId, null
        );
        AuditEventEnvelope caused = append(
                "related-caused", "related-user", base.plusSeconds(2), "RELATED_CAUSED",
                "masked:related", runId, taskId, anchor.eventId()
        );
        AuditEventEnvelope sameRun = append(
                "related-run", "related-user", base.plusSeconds(3), "RELATED_RUN",
                "masked:other", runId, null, null
        );

        List<com.svedentsov.qa.audit.query.AuditRelatedEvent> related =
                repository.findRelated(anchor.eventId(), 10, SCOPE).block();
        assertThat(related).extracting(item -> item.event().eventId())
                .contains(caused.eventId(), sameRun.eventId());
        assertThat(related.stream()
                .filter(item -> item.event().eventId().equals(caused.eventId()))
                .findFirst().orElseThrow().relation().name()).isEqualTo("CAUSED_BY");

        AuditQueryFilter filter = filter(base.minusSeconds(1), base.plusSeconds(10), Map.of(
                "actorId", List.of("related-user")
        ));
        List<com.svedentsov.qa.audit.query.AuditFacetCount> facets = repository.facets(filter, SCOPE).block();
        assertThat(facets).anySatisfy(facet -> {
            assertThat(facet.dimension()).isEqualTo("outcome");
            assertThat(facet.value()).isEqualTo("FAILURE");
            assertThat(facet.count()).isEqualTo(3);
        });
        com.svedentsov.qa.audit.query.AuditSummary summary = repository.summary(filter, SCOPE).block();
        assertThat(summary.total()).isEqualTo(3);
        assertThat(summary.failures()).isEqualTo(3);

        Instant snapshotBeforeWrite = Instant.now().minusSeconds(1);
        append("probe-event", "probe-user", Instant.now(), "PROBE_FAILURE");
        AuditQueryFilter probeFilter = filter(
                Instant.now().minusSeconds(30), Instant.now().plusSeconds(30),
                Map.of("actorId", List.of("probe-user"))
        );
        Instant newest = repository.newestRecordedAfter(
                probeFilter, snapshotBeforeWrite, Instant.now().plusSeconds(2), SCOPE
        ).block();
        assertThat(newest).isAfter(snapshotBeforeWrite);
        assertThat(repository.latestRecordedAt(SCOPE).block()).isAfterOrEqualTo(newest);
    }

    @Test
    void relatedTraversalFollowsParentChildExecutionAndToolCoordinates() {
        Instant base = Instant.now().minusSeconds(10);
        UUID parentRunId = UUID.randomUUID();
        UUID childRunId = UUID.randomUUID();
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID toolCallId = UUID.randomUUID();
        AuditEventEnvelope anchor = appendCoordinates(
                "coordinate-anchor", base.plusSeconds(1), "masked:coordinate-anchor",
                childRunId, childExecutionId, toolCallId, parentRunId
        );
        AuditEventEnvelope parent = appendCoordinates(
                "coordinate-parent", base.plusSeconds(2), "masked:coordinate-parent",
                parentRunId, parentExecutionId, UUID.randomUUID(), null
        );
        AuditEventEnvelope sameExecution = appendCoordinates(
                "coordinate-execution", base.plusSeconds(3), "masked:coordinate-execution",
                UUID.randomUUID(), childExecutionId, UUID.randomUUID(), null
        );
        AuditEventEnvelope sameTool = appendCoordinates(
                "coordinate-tool", base.plusSeconds(4), "masked:coordinate-tool",
                UUID.randomUUID(), UUID.randomUUID(), toolCallId, null
        );
        AuditEventEnvelope sameRunAndTool = appendCoordinates(
                "coordinate-run-tool", base.plusSeconds(5), "masked:coordinate-run-tool",
                childRunId, UUID.randomUUID(), toolCallId, null
        );

        List<com.svedentsov.qa.audit.query.AuditRelatedEvent> related =
                repository.findRelated(anchor.eventId(), 10, SCOPE).block();

        assertThat(related).isNotNull();
        assertThat(related).extracting(item -> item.event().eventId()).doesNotHaveDuplicates();
        assertThat(related).anySatisfy(item -> {
            assertThat(item.event().eventId()).isEqualTo(parent.eventId());
            assertThat(item.relation()).isEqualTo(
                    com.svedentsov.qa.audit.query.AuditRelatedEvent.Relation.PARENT_CHILD_RUN
            );
        }).anySatisfy(item -> {
            assertThat(item.event().eventId()).isEqualTo(sameExecution.eventId());
            assertThat(item.relation()).isEqualTo(
                    com.svedentsov.qa.audit.query.AuditRelatedEvent.Relation.SAME_EXECUTION
            );
        }).anySatisfy(item -> {
            assertThat(item.event().eventId()).isEqualTo(sameTool.eventId());
            assertThat(item.relation()).isEqualTo(
                    com.svedentsov.qa.audit.query.AuditRelatedEvent.Relation.SAME_TOOL_CALL
            );
        }).anySatisfy(item -> {
            assertThat(item.event().eventId()).isEqualTo(sameRunAndTool.eventId());
            assertThat(item.relation()).isEqualTo(
                    com.svedentsov.qa.audit.query.AuditRelatedEvent.Relation.SAME_TOOL_CALL
            );
        });
    }

    @Test
    void relatedAgentCoordinatesHaveDedicatedOrderedIndexes() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet indexes = statement.executeQuery("""
                     SELECT indexname
                       FROM pg_indexes
                      WHERE schemaname = 'public'
                        AND tablename = 'audit_events'
                        AND indexname IN (
                            'ix_audit_events_tool_call',
                            'ix_audit_events_parent_run'
                        )
                      ORDER BY indexname
                     """)) {
            List<String> names = new ArrayList<>();
            while (indexes.next()) {
                names.add(indexes.getString(1));
            }
            assertThat(names).containsExactly(
                    "ix_audit_events_parent_run",
                    "ix_audit_events_tool_call"
            );
        }
    }

    @Test
    void relatedTraversalAppliesLimitAfterExcludingAnchorAndKeepsNewestCandidates() {
        Instant base = Instant.now().minusSeconds(10);
        UUID runId = UUID.randomUUID();
        AuditEventEnvelope anchor = append(
                "bounded-related-anchor", "bounded-user", base.plusSeconds(1), "BOUNDED_ANCHOR",
                "masked:bounded-anchor", runId, null, null
        );
        append(
                "bounded-related-oldest", "bounded-user", base.plusSeconds(2), "BOUNDED_OLDEST",
                "masked:bounded-oldest", runId, null, null
        );
        AuditEventEnvelope middle = append(
                "bounded-related-middle", "bounded-user", base.plusSeconds(3), "BOUNDED_MIDDLE",
                "masked:bounded-middle", runId, null, null
        );
        AuditEventEnvelope newest = append(
                "bounded-related-newest", "bounded-user", base.plusSeconds(4), "BOUNDED_NEWEST",
                "masked:bounded-newest", runId, null, null
        );

        List<com.svedentsov.qa.audit.query.AuditRelatedEvent> related =
                repository.findRelated(anchor.eventId(), 2, SCOPE).block();

        assertThat(related).extracting(item -> item.event().eventId())
                .containsExactly(newest.eventId(), middle.eventId());
    }

    @Test
    void listPlanUsesTheStableOccurredAtKeysetIndex() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("SET enable_seqscan = off");
            try (ResultSet result = statement.executeQuery("""
                    EXPLAIN (COSTS OFF)
                    SELECT event_id
                      FROM audit_events
                     WHERE occurred_at >= now() - interval '31 days'
                       AND occurred_at < now() + interval '1 day'
                     ORDER BY occurred_at DESC, event_id DESC
                     LIMIT 100
                    """)) {
                StringBuilder plan = new StringBuilder();
                while (result.next()) {
                    plan.append(result.getString(1)).append('\n');
                }
                assertThat(plan.toString()).contains("ix_audit_events_occurred");
            }

            try (ResultSet result = statement.executeQuery("""
                    EXPLAIN (COSTS OFF)
                    SELECT recorded_at
                      FROM audit_events
                     WHERE recorded_at > now() - interval '1 day'
                     ORDER BY recorded_at DESC, event_id DESC
                     LIMIT 1
                    """)) {
                StringBuilder plan = new StringBuilder();
                while (result.next()) {
                    plan.append(result.getString(1)).append('\n');
                }
                assertThat(plan.toString()).contains("ix_audit_events_recorded");
            }
        }
    }

    private static AuditEventEnvelope append(
            String sourceId,
            String actorId,
            Instant occurredAt,
            String failureCode
    ) {
        AuditEventDraft draft = new AuditEventDraft(
                "auth.login.failed", (short) 1, occurredAt, AuditOutcome.FAILURE,
                failureCode, null,
                new AuditTarget("USER_LOGIN", "masked:" + actorId, null),
                new AuditSource("auth", "login_attempt", sourceId, 0, AuditProvenance.NATIVE),
                List.of(), Map.of("failureCode", failureCode, "authMethod", "session")
        );
        TrustedAuditContext context = new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.HUMAN, actorId, "Masked user"),
                null, null, null, "authenticated", null, null, null,
                AuditResourceScope.instance(),
                new AuditCorrelation(
                        "request-" + sourceId, "correlation-" + sourceId, null,
                        null, null, null, null, null, null, null, null, null, null, null, null
                )
        );
        AuditEventEnvelope event = eventFactory.materialize(draft, context);
        eventStore.append(event).block();
        return event;
    }

    private static List<AuditQueryEvent> readAll(
            AuditQueryFilter filter,
            Instant snapshotAt,
            int pageSize
    ) {
        List<AuditQueryEvent> result = new ArrayList<>();
        Instant afterOccurredAt = null;
        UUID afterEventId = null;
        for (int pageNumber = 0; pageNumber < 1_000; pageNumber++) {
            List<AuditQueryEvent> page = repository.findPage(new AuditQueryRepository.PageRequest(
                    filter, snapshotAt, afterOccurredAt, afterEventId, pageSize
            ), SCOPE).block();
            if (page == null) {
                throw new AssertionError("PostgreSQL Audit page publisher completed without a value");
            }
            result.addAll(page);
            if (page.size() < pageSize) {
                return List.copyOf(result);
            }
            AuditQueryEvent last = page.getLast();
            afterOccurredAt = last.occurredAt();
            afterEventId = last.eventId();
        }
        throw new AssertionError("PostgreSQL Audit keyset pagination did not terminate");
    }

    private static void awaitAfter(Instant threshold) {
        while (!Instant.now().isAfter(threshold)) {
            LockSupport.parkNanos(Duration.ofMillis(1).toNanos());
        }
    }

    private static void assertInvalidCursor(Throwable error) {
        assertThat(error).isInstanceOf(AuditQueryException.class);
        assertThat(((AuditQueryException) error).code()).isEqualTo("AUDIT_CURSOR_INVALID");
    }

    private static AuditEventEnvelope appendCoordinates(
            String sourceId,
            Instant occurredAt,
            String targetId,
            UUID runId,
            UUID executionId,
            UUID toolCallId,
            UUID parentRunId
    ) {
        AuditEventDraft draft = new AuditEventDraft(
                "auth.login.failed", (short) 1, occurredAt, AuditOutcome.FAILURE,
                "COORDINATE_TEST", null,
                new AuditTarget("USER_LOGIN", targetId, null),
                new AuditSource("auth", "login_attempt", sourceId, 0, AuditProvenance.NATIVE),
                List.of(), Map.of("failureCode", "COORDINATE_TEST", "authMethod", "session")
        );
        TrustedAuditContext context = new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.HUMAN, "coordinate-user", "Masked user"),
                null, null, null, "authenticated", null, null, null,
                AuditResourceScope.instance(),
                new AuditCorrelation(
                        "request-" + sourceId, "correlation-" + sourceId, null,
                        null, null, null, null, null, null, null,
                        runId, executionId, null, toolCallId, parentRunId
                )
        );
        AuditEventEnvelope event = eventFactory.materialize(draft, context);
        eventStore.append(event).block();
        return event;
    }

    private static AuditEventEnvelope append(
            String sourceId,
            String actorId,
            Instant occurredAt,
            String failureCode,
            String targetId,
            UUID runId,
            UUID taskId,
            UUID causationEventId
    ) {
        AuditEventDraft draft = new AuditEventDraft(
                "auth.login.failed", (short) 1, occurredAt, AuditOutcome.FAILURE,
                failureCode, null,
                new AuditTarget("USER_LOGIN", targetId, null),
                new AuditSource("auth", "login_attempt", sourceId, 0, AuditProvenance.NATIVE),
                List.of(), Map.of("failureCode", failureCode, "authMethod", "session")
        );
        TrustedAuditContext context = new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.HUMAN, actorId, "Masked user"),
                null, null, null, "authenticated", null, null, null,
                AuditResourceScope.instance(),
                new AuditCorrelation(
                        "request-" + sourceId, "correlation-" + sourceId, causationEventId,
                        null, null, null, null, null, null, taskId, runId, null, null, null, null
                )
        );
        AuditEventEnvelope event = eventFactory.materialize(draft, context);
        eventStore.append(event).block();
        return event;
    }

    private static AuditQueryFilter filter(
            Instant from,
            Instant to,
            Map<String, List<String>> extra
    ) {
        java.util.LinkedHashMap<String, List<String>> params = new java.util.LinkedHashMap<>(extra);
        params.put("from", List.of(from.toString()));
        params.put("to", List.of(to.toString()));
        return AuditQueryFilter.parse(params, to);
    }

    private static String r2dbcUrl(String username, String password) {
        return "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                username, password, POSTGRES.getHost(),
                POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), POSTGRES.getDatabaseName()
        );
    }
}
