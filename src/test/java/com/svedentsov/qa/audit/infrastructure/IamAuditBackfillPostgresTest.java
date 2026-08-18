package com.svedentsov.qa.audit.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.AuditEventFactory;
import com.svedentsov.qa.audit.application.IamAuditBackfillRequest;
import com.svedentsov.qa.audit.application.IamAuditBackfillReport;
import com.svedentsov.qa.audit.application.IamAuditBackfillService;
import com.svedentsov.qa.audit.application.IamLegacyAuditEventMapper;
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
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;

class IamAuditBackfillPostgresTest {

    private static final Instant BASE_TIME = Instant.parse("2026-07-01T10:00:00Z");
    private static final UUID ACTOR_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");

    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_iam_audit_backfill")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient databaseClient;
    private static ObjectMapper objectMapper;
    private static AuditEventFactory eventFactory;
    private static PostgresAuditEventStore eventStore;
    private static IamAuditBackfillService service;

    @BeforeAll
    static void setUp() throws Exception {
        postgres.start();
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_query NOLOGIN");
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
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .baselineVersion("410")
                .target("430")
                .load();
        flyway.baseline();
        flyway.migrate();

        String r2dbcUrl = "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                postgres.getUsername(), postgres.getPassword(), postgres.getHost(),
                postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), postgres.getDatabaseName()
        );
        ConnectionFactory connectionFactory = ConnectionFactories.get(r2dbcUrl);
        databaseClient = DatabaseClient.create(connectionFactory);
        objectMapper = new ObjectMapper().findAndRegisterModules();
        eventFactory = new AuditEventFactory(objectMapper, "test");
        eventStore = new PostgresAuditEventStore(databaseClient, objectMapper, eventFactory);
        service = new IamAuditBackfillService(
                new IamAuditBackfillRepository(databaseClient, objectMapper),
                new IamLegacyAuditEventMapper(),
                eventFactory,
                eventStore
        );
    }

    @AfterAll
    static void tearDown() {
        postgres.stop();
    }

    @BeforeEach
    void clean() {
        databaseClient.sql("TRUNCATE TABLE audit_event_outbox, iam_security_audit_events")
                .then().block();
    }

    @Test
    void dryRunReconcilesBoundedBatchesWithoutWritingAndCountsUnmappableRows() {
        UUID approved = uuid(11);
        UUID unmappable = uuid(12);
        insertLegacy(
                approved, BASE_TIME, "USER_CREATED", "HUMAN", "USER", uuid(101),
                Map.of("after", Map.of("email", "private@example.test", "password", "do-not-copy"))
        );
        insertLegacy(
                unmappable, BASE_TIME.plusSeconds(1), "LEGACY_CUSTOM_EVENT", "HUMAN", "USER", uuid(102),
                Map.of("raw", "must-not-copy")
        );

        IamAuditBackfillReport report = service.run(new IamAuditBackfillRequest(
                true, 1, 10, null
        )).block();

        assertThat(report).isNotNull();
        assertThat(report.dryRun()).isTrue();
        assertThat(report.exhausted()).isTrue();
        assertThat(report.batches()).isEqualTo(2);
        assertThat(report.scannedRows()).isEqualTo(2);
        assertThat(report.mappedEvents()).isEqualTo(1);
        assertThat(report.eligibleEvents()).isEqualTo(1);
        assertThat(report.writtenEvents()).isZero();
        assertThat(report.unmappableRows()).isEqualTo(1);
        assertThat(report.unmappableByCode()).containsEntry("EVENT_TYPE_NOT_APPROVED", 1L);
        assertThat(report.expectedEvents()).isEqualTo(1);
        assertThat(report.actualEvents()).isZero();
        assertThat(report.missingEvents()).isEqualTo(1);
        assertThat(report.coverageKnown()).isFalse();
        assertThat(report.coverageComplete()).isFalse();
        assertThat(countCanonicalForSource(approved) + countCanonicalForSource(unmappable)).isZero();
    }

    @Test
    void resumesFrozenSnapshotPreservesHistorySkipsNativeAndRerunsWithoutDuplicates() {
        UUID created = uuid(21);
        UUID profile = uuid(22);
        UUID nativeSource = uuid(23);
        UUID lateUnmappable = uuid(24);
        UUID createdTarget = uuid(201);
        UUID profileTarget = uuid(202);
        UUID nativeTarget = uuid(203);

        insertLegacy(
                created, BASE_TIME, "USER_CREATED", "HUMAN", "USER", createdTarget,
                Map.of("after", Map.of(
                        "email", "created-private@example.test",
                        "temporaryCredentialExpiresAt", "2026-07-02T00:00:00Z"
                ))
        );
        insertLegacy(
                profile, BASE_TIME.plusSeconds(1), "USER_PROFILE_UPDATED", "HUMAN", "USER", profileTarget,
                Map.of(
                        "before", Map.of(
                                "displayName", "Private Before", "email", "before-private@example.test",
                                "status", "ACTIVE"
                        ),
                        "after", Map.of(
                                "displayName", "Private After", "email", "after-private@example.test",
                                "status", "DISABLED"
                        )
                )
        );
        insertLegacy(
                nativeSource, BASE_TIME.plusSeconds(2), "USER_CREATED", "HUMAN", "USER", nativeTarget,
                Map.of()
        );
        appendNativeUserCreated(nativeSource, nativeTarget, BASE_TIME.plusSeconds(2));

        IamAuditBackfillReport firstBatch = service.run(new IamAuditBackfillRequest(
                false, 1, 1, null
        )).block();
        assertThat(firstBatch).isNotNull();
        assertThat(firstBatch.exhausted()).isFalse();
        assertThat(firstBatch.writtenEvents()).isEqualTo(1);
        assertThat(firstBatch.nextCheckpoint()).isNotNull();
        assertThat(firstBatch.snapshotUpperBound().eventId()).isEqualTo(nativeSource);

        insertLegacy(
                lateUnmappable, BASE_TIME.plusSeconds(3), "LEGACY_AFTER_SNAPSHOT", "HUMAN", "USER", uuid(204),
                Map.of()
        );

        IamAuditBackfillReport resumed = service.run(new IamAuditBackfillRequest(
                false, 1, 10, firstBatch.nextCheckpoint()
        )).block();
        assertThat(resumed).isNotNull();
        assertThat(resumed.exhausted()).isTrue();
        assertThat(resumed.scannedRows()).isEqualTo(2);
        assertThat(resumed.mappedEvents()).isEqualTo(3);
        assertThat(resumed.writtenEvents()).isEqualTo(2);
        assertThat(resumed.skippedNativeEvents()).isEqualTo(1);
        assertThat(resumed.unmappableRows()).isZero();
        assertThat(resumed.expectedEvents()).isEqualTo(3);
        assertThat(resumed.actualEvents()).isEqualTo(3);
        assertThat(resumed.missingEvents()).isZero();
        assertThat(resumed.coverageKnown()).isTrue();
        assertThat(resumed.coverageComplete()).isTrue();

        assertThat(countCanonicalForSources(created, profile, nativeSource, lateUnmappable)).isEqualTo(4);
        assertThat(countCanonicalForSource(created)).isEqualTo(1);
        assertThat(countCanonicalForSource(profile)).isEqualTo(2);
        assertThat(countCanonicalForSource(nativeSource)).isEqualTo(1);
        assertThat(countCanonicalForSource(lateUnmappable)).isZero();

        Map<String, Object> persisted = canonicalHistory(profile, 1);
        assertThat(persisted)
                .containsEntry("provenance", "BACKFILLED_VERIFIED")
                .containsEntry("occurred_at", BASE_TIME.plusSeconds(1))
                .containsEntry("observed_at", BASE_TIME.plusSeconds(1))
                .containsEntry("recorded_at", BASE_TIME.plusSeconds(1));
        String corpus = canonicalCorpus(profile);
        assertThat(corpus)
                .doesNotContain(
                        "Private Before", "Private After", "before-private@example.test",
                        "after-private@example.test", "created-private@example.test",
                        "legacy-secret-reason", "actor-private@example.test"
                );

        IamAuditBackfillReport rerun = service.run(new IamAuditBackfillRequest(
                false, 2, 10, null
        )).block();
        assertThat(rerun).isNotNull();
        assertThat(rerun.exhausted()).isTrue();
        assertThat(rerun.writtenEvents()).isZero();
        assertThat(rerun.skippedExistingBackfillEvents()).isEqualTo(3);
        assertThat(rerun.skippedNativeEvents()).isEqualTo(1);
        assertThat(rerun.unmappableRows()).isEqualTo(1);
        assertThat(countCanonicalForSources(created, profile, nativeSource, lateUnmappable)).isEqualTo(4);
    }

    private void appendNativeUserCreated(UUID sourceId, UUID targetId, Instant occurredAt) {
        AuditEventDraft draft = new AuditEventDraft(
                "access.user.created", (short) 1, occurredAt, AuditOutcome.SUCCESS,
                null, null,
                new AuditTarget("USER", targetId.toString(), null),
                new AuditSource(
                        "iam", "iam_security_audit_events", sourceId.toString(), 0, AuditProvenance.NATIVE
                ),
                List.of(Map.of("field", "status", "after", "ACTIVE")),
                Map.of()
        );
        TrustedAuditContext context = new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.HUMAN, ACTOR_ID.toString(), null),
                null, null, null, "authenticated", null, "127.0.0.1", null,
                AuditResourceScope.instance(), AuditCorrelation.empty()
        );
        eventStore.append(eventFactory.materialize(draft, context)).block();
    }

    private void insertLegacy(
            UUID id,
            Instant occurredAt,
            String eventType,
            String actorType,
            String targetType,
            UUID targetId,
            Map<String, Object> metadata
    ) {
        String metadataJson;
        try {
            metadataJson = objectMapper.writeValueAsString(metadata);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
        databaseClient.sql("""
                        INSERT INTO iam_security_audit_events (
                            id, occurred_at, event_type, outcome,
                            actor_user_id, actor_username, actor_type,
                            target_type, target_id, target_identifier, reason,
                            correlation_id, remote_address, metadata
                        ) VALUES (
                            :id, :occurredAt, :eventType, 'SUCCESS',
                            :actorUserId, 'actor-private@example.test', :actorType,
                            :targetType, :targetId, 'target-private@example.test', 'legacy-secret-reason',
                            'backfill-test-correlation', '127.0.0.1', CAST(:metadata AS jsonb)
                        )
                        """)
                .bind("id", id)
                .bind("occurredAt", occurredAt.atOffset(ZoneOffset.UTC))
                .bind("eventType", eventType)
                .bind("actorUserId", ACTOR_ID)
                .bind("actorType", actorType)
                .bind("targetType", targetType)
                .bind("targetId", targetId)
                .bind("metadata", metadataJson)
                .then().block();
    }

    private long countCanonicalForSource(UUID sourceId) {
        return count("""
                SELECT count(*) AS value FROM audit_events
                 WHERE source_system = 'iam'
                   AND source_record_type = 'iam_security_audit_events'
                   AND source_record_id = '%s'
                """.formatted(sourceId));
    }

    private long countCanonicalForSources(UUID... sourceIds) {
        long total = 0;
        for (UUID sourceId : sourceIds) {
            total += countCanonicalForSource(sourceId);
        }
        return total;
    }

    private long count(String sql) {
        Long value = databaseClient.sql(sql)
                .map((row, metadata) -> row.get("value", Long.class))
                .one().block();
        return value == null ? 0L : value;
    }

    private Map<String, Object> canonicalHistory(UUID sourceId, long sequence) {
        return databaseClient.sql("""
                        SELECT provenance, occurred_at, observed_at, recorded_at
                          FROM audit_events
                         WHERE source_record_id = :sourceRecordId
                           AND source_sequence = :sourceSequence
                        """)
                .bind("sourceRecordId", sourceId.toString())
                .bind("sourceSequence", sequence)
                .map((row, metadata) -> Map.<String, Object>of(
                        "provenance", row.get("provenance", String.class),
                        "occurred_at", row.get("occurred_at", OffsetDateTime.class).toInstant(),
                        "observed_at", row.get("observed_at", OffsetDateTime.class).toInstant(),
                        "recorded_at", row.get("recorded_at", OffsetDateTime.class).toInstant()
                ))
                .one().block();
    }

    private String canonicalCorpus(UUID sourceId) {
        return databaseClient.sql("""
                        SELECT string_agg(canonical_payload || metadata::text || changes::text, '') AS corpus
                          FROM audit_events
                         WHERE source_record_id IN (:createdSource, :profileSource)
                        """)
                .bind("createdSource", uuid(21).toString())
                .bind("profileSource", sourceId.toString())
                .map((row, metadata) -> row.get("corpus", String.class))
                .one().block();
    }

    private static UUID uuid(long suffix) {
        return UUID.fromString("00000000-0000-0000-0000-%012d".formatted(suffix));
    }
}
