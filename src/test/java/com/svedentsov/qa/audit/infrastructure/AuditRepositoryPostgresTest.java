package com.svedentsov.qa.audit.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.AuditEventFactory;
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
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;

class AuditRepositoryPostgresTest {

    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_repository")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient databaseClient;
    private static AuditEventFactory eventFactory;
    private static PostgresAuditEventStore eventStore;
    private static AuditOutboxRepository outboxRepository;
    private static TransactionalOperator transactions;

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
        transactions = TransactionalOperator.create(new R2dbcTransactionManager(connectionFactory));
        databaseClient.sql("""
                        CREATE TABLE audit_test_business_mutations (
                            id UUID PRIMARY KEY,
                            description VARCHAR(100) NOT NULL
                        )
                        """).then().block();
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        eventFactory = new AuditEventFactory(objectMapper, "test");
        eventStore = new PostgresAuditEventStore(databaseClient, objectMapper, eventFactory);
        outboxRepository = new AuditOutboxRepository(databaseClient, eventFactory);
    }

    @AfterAll
    static void tearDown() {
        postgres.stop();
    }

    @Test
    void canonicalStoreAcceptsIdenticalReplayAndRejectsSourceContentConflict() {
        AuditEventEnvelope original = event("store-source", "masked:alice");

        eventStore.append(original).block();
        eventStore.append(original).block();

        assertThat(count("audit_events", "source_record_id = 'store-source'"))
                .isEqualTo(1L);
        AuditEventEnvelope conflicting = event("store-source", "masked:bob");
        StepVerifier.create(eventStore.append(conflicting))
                .expectError(AuditSourceConflictException.class)
                .verify();
    }

    @Test
    void outboxAcceptsIdenticalReplayAndRejectsEventIdContentConflict() {
        AuditEventEnvelope event = event("outbox-idempotency-source", "masked:carol");

        outboxRepository.enqueue(event).block();
        outboxRepository.enqueue(event).block();
        assertThat(count("audit_event_outbox", "event_id = '%s'".formatted(event.eventId())))
                .isEqualTo(1L);

        databaseClient.sql("""
                        UPDATE audit_event_outbox
                           SET payload_json = payload_json || '{"tampered":true}'::jsonb
                         WHERE event_id = :eventId
                        """)
                .bind("eventId", event.eventId())
                .then()
                .block();

        StepVerifier.create(outboxRepository.enqueue(event))
                .expectError(AuditOutboxConflictException.class)
                .verify();
    }

    @Test
    void claimTokenFencesCompletionByAnotherWorker() {
        AuditEventEnvelope event = event("outbox-fencing-source", "masked:dave");
        outboxRepository.enqueue(event).block();

        AuditOutboxRecord claimed = outboxRepository
                .claimBatch("worker-one", 10, Duration.ofSeconds(30))
                .filter(record -> record.eventId().equals(event.eventId()))
                .single()
                .block();
        assertThat(claimed).isNotNull();

        AuditOutboxRecord stale = new AuditOutboxRecord(
                claimed.outboxId(), claimed.eventId(), claimed.eventType(), claimed.payloadJson(),
                claimed.attemptCount(), UUID.randomUUID()
        );
        assertThat(outboxRepository.markPublished(stale).block()).isFalse();
        assertThat(outboxRepository.markPublished(claimed).block()).isTrue();
        assertThat(count("audit_event_outbox", "event_id = '%s' AND status = 'PUBLISHED'"
                .formatted(event.eventId()))).isEqualTo(1L);
    }

    @Test
    void operatorReplayIsBoundedAndOnlyTransitionsQuarantinedRows() {
        AuditEventEnvelope event = event("outbox-replay-source", "masked:erin");
        outboxRepository.enqueue(event).block();
        databaseClient.sql("""
                        UPDATE audit_event_outbox
                           SET status = 'QUARANTINED', attempt_count = 5, quarantined_at = now()
                         WHERE event_id = :eventId
                        """)
                .bind("eventId", event.eventId()).then().block();
        UUID outboxId = databaseClient.sql("""
                        SELECT outbox_id FROM audit_event_outbox WHERE event_id = :eventId
                        """)
                .bind("eventId", event.eventId())
                .map((row, metadata) -> row.get("outbox_id", UUID.class))
                .one().block();

        assertThat(outboxRepository.replayQuarantined(outboxId, "operator-1").block()).isTrue();
        assertThat(outboxRepository.replayQuarantined(outboxId, "operator-1").block()).isFalse();
        assertThat(count(
                "audit_event_outbox",
                "outbox_id = '%s' AND status = 'RETRY' AND replay_count = 1 "
                        .formatted(outboxId) + "AND last_replayed_by = 'operator-1'"
        )).isEqualTo(1L);
    }

    @Test
    void projectorRestartAfterCanonicalInsertStillPublishesExactlyOnce() {
        AuditEventEnvelope event = event("outbox-restart-source", "masked:frank");
        outboxRepository.enqueue(event).block();

        AuditOutboxRecord firstClaim = outboxRepository
                .claimBatch("worker-before-crash", 10, Duration.ofSeconds(30))
                .filter(record -> record.eventId().equals(event.eventId()))
                .single().block();
        assertThat(firstClaim).isNotNull();
        eventStore.append(event).block();
        databaseClient.sql("""
                        UPDATE audit_event_outbox SET lease_until = now() - interval '1 second'
                         WHERE outbox_id = :outboxId
                        """)
                .bind("outboxId", firstClaim.outboxId()).then().block();

        AuditOutboxRecord recoveredClaim = outboxRepository
                .claimBatch("worker-after-crash", 10, Duration.ofSeconds(30))
                .filter(record -> record.eventId().equals(event.eventId()))
                .single().block();
        assertThat(recoveredClaim).isNotNull();
        eventStore.append(event).block();
        assertThat(outboxRepository.markPublished(recoveredClaim).block()).isTrue();

        assertThat(count("audit_events", "source_record_id = 'outbox-restart-source'"))
                .isEqualTo(1L);
        assertThat(count(
                "audit_event_outbox",
                "event_id = '%s' AND status = 'PUBLISHED' AND attempt_count = 2".formatted(event.eventId())
        )).isEqualTo(1L);
    }

    @Test
    void persistedEnvelopeContainsNoSecretFromMetadataOrUserAgentCorpus() {
        String secret = "sk-LiveSecretValue12345678";
        AuditEventDraft draft = new AuditEventDraft(
                "auth.login.failed", (short) 1, Instant.now(), AuditOutcome.FAILURE,
                "INVALID_CREDENTIALS", null,
                new AuditTarget("USER_LOGIN", "masked:privacy", null),
                new AuditSource(
                        "auth", "login_attempt", "privacy-corpus-source", 0, AuditProvenance.NATIVE
                ),
                List.of(),
                Map.of("failureCode", "authorization=Bearer " + secret)
        );
        TrustedAuditContext context = new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.HUMAN, "user-privacy", "Privacy Tester"),
                null, null, null, "authenticated", null, "127.0.0.1",
                "client/1.0?access_token=" + secret,
                AuditResourceScope.instance(), AuditCorrelation.empty()
        );
        AuditEventEnvelope event = eventFactory.materialize(draft, context);

        eventStore.append(event).block();

        String persisted = databaseClient.sql("""
                        SELECT canonical_payload || metadata::text || changes::text AS corpus
                          FROM audit_events
                         WHERE event_id = :eventId
                        """)
                .bind("eventId", event.eventId())
                .map((row, metadata) -> row.get("corpus", String.class))
                .one().block();
        assertThat(persisted)
                .isNotNull()
                .doesNotContain(secret, "LiveSecretValue", "access_token=" + secret);
        assertThat(event.redactionStatus().name()).isEqualTo("REDACTED");
    }

    @Test
    void businessMutationAndOutboxAppendCommitOrRollbackTogether() {
        AuditEventEnvelope rejected = event("atomic-outbox-rejected", "masked:grace");
        databaseClient.sql("""
                        CREATE OR REPLACE FUNCTION audit_test_reject_outbox()
                        RETURNS TRIGGER LANGUAGE plpgsql AS $$
                        BEGIN
                            RAISE EXCEPTION 'test outbox rejection';
                        END;
                        $$
                        """).then().block();
        databaseClient.sql("""
                        CREATE TRIGGER trg_audit_test_reject_outbox
                        BEFORE INSERT ON audit_event_outbox
                        FOR EACH ROW EXECUTE FUNCTION audit_test_reject_outbox()
                        """).then().block();

        Mono<Void> rejectedOperation = databaseClient.sql("""
                        INSERT INTO audit_test_business_mutations (id, description)
                        VALUES (:id, 'must roll back')
                        """)
                .bind("id", rejected.eventId())
                .then()
                .then(outboxRepository.enqueue(rejected))
                .as(transactions::transactional);
        StepVerifier.create(rejectedOperation).expectErrorMatches(error ->
                error.getMessage() != null && error.getMessage().contains("test outbox rejection")
        ).verify();
        databaseClient.sql("DROP TRIGGER trg_audit_test_reject_outbox ON audit_event_outbox").then().block();
        databaseClient.sql("DROP FUNCTION audit_test_reject_outbox()").then().block();

        assertThat(count(
                "audit_test_business_mutations", "id = '%s'".formatted(rejected.eventId())
        )).isZero();
        assertThat(count("audit_event_outbox", "event_id = '%s'".formatted(rejected.eventId())))
                .isZero();

        AuditEventEnvelope committed = event("atomic-outbox-committed", "masked:heidi");
        databaseClient.sql("""
                        INSERT INTO audit_test_business_mutations (id, description)
                        VALUES (:id, 'must commit')
                        """)
                .bind("id", committed.eventId())
                .then()
                .then(outboxRepository.enqueue(committed))
                .as(transactions::transactional)
                .block();
        assertThat(count(
                "audit_test_business_mutations", "id = '%s'".formatted(committed.eventId())
        )).isEqualTo(1L);
        assertThat(count("audit_event_outbox", "event_id = '%s'".formatted(committed.eventId())))
                .isEqualTo(1L);
    }

    private static AuditEventEnvelope event(String sourceRecordId, String targetId) {
        AuditEventDraft draft = new AuditEventDraft(
                "auth.login.failed",
                (short) 1,
                Instant.now().minusSeconds(1),
                AuditOutcome.FAILURE,
                "INVALID_CREDENTIALS",
                null,
                new AuditTarget("USER_LOGIN", targetId, null),
                new AuditSource("auth", "login_attempt", sourceRecordId, 0, AuditProvenance.NATIVE),
                List.of(),
                Map.of("failureCode", "INVALID_CREDENTIALS", "authMethod", "session")
        );
        TrustedAuditContext context = new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.HUMAN, "user-1", "Alice"),
                null, null, null, "authenticated", null, "127.0.0.1", "audit-test",
                AuditResourceScope.instance(),
                new AuditCorrelation(
                        "request-1", "correlation-1", null,
                        null, null, null, null, null, null, null, null, null, null, null, null
                )
        );
        return eventFactory.materialize(draft, context);
    }

    private static long count(String table, String predicate) {
        Long value = databaseClient.sql("SELECT count(*) AS value FROM " + table + " WHERE " + predicate)
                .map((row, metadata) -> row.get("value", Long.class))
                .one()
                .block();
        return value == null ? 0L : value;
    }
}
