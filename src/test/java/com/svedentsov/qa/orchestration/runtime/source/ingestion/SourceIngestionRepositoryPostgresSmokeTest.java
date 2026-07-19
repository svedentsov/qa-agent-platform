package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class SourceIngestionRepositoryPostgresSmokeTest {

    private static final Instant GENERATED_AT = Instant.parse("2026-07-12T08:00:00Z");

    private static final String SOURCE_REGISTRY_MIGRATION =
            "/db/migration/V321__Create_agent_source_registry.sql";
    private static final String INGESTION_MIGRATION =
            "/db/migration/V322__Create_agent_source_ingestion_outbox.sql";
    private static final String VERSIONED_EVENTS_MIGRATION =
            "/db/migration/V354__Version_source_ingestion_events.sql";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    private DatabaseSourceIngestionRepository repository;
    private AtomicInteger idSequence;

    @BeforeAll
    static void migrate() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            execute(connection, """
                    CREATE TABLE IF NOT EXISTS chat_sessions
                    (
                        session_id UUID PRIMARY KEY
                    )
                    """);
            applyMigration(connection, SOURCE_REGISTRY_MIGRATION);
            applyMigration(connection, INGESTION_MIGRATION);
            applyMigration(connection, INGESTION_MIGRATION);
            applyMigration(connection, VERSIONED_EVENTS_MIGRATION);
        }
    }

    @BeforeEach
    void setUp() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "DELETE FROM agent_source_ingestion_outbox");
            execute(connection, "DELETE FROM agent_source_backfill_runs");
            execute(connection, "DELETE FROM agent_session_artifact_bindings");
            execute(connection, "UPDATE agent_sources SET current_version_id = NULL");
            execute(connection, "DELETE FROM agent_source_versions");
            execute(connection, "DELETE FROM agent_sources");
        }
        PostgresqlConnectionConfiguration configuration = PostgresqlConnectionConfiguration.builder()
                .host(postgres.getHost())
                .port(postgres.getFirstMappedPort())
                .database(postgres.getDatabaseName())
                .username(postgres.getUsername())
                .password(postgres.getPassword())
                .build();
        idSequence = new AtomicInteger();
        repository = new DatabaseSourceIngestionRepository(
                DatabaseClient.create(new PostgresqlConnectionFactory(configuration)),
                () -> GENERATED_AT,
                namespace -> deterministicId(namespace + ":" + idSequence.incrementAndGet())
        );
    }

    @Test
    void enqueueClaimRetryAndDeadLetterAreIdempotentAndCasProtected() throws SQLException {
        SourceIds ids = insertSourceVersion();
        Instant now = GENERATED_AT;

        SourceIngestionOutboxEvent first = repository.enqueue(
                ids.sourceId(), ids.versionId(), SourceIngestionStage.EXTRACTION,
                "{\"storage\":\"internal\"}", now, 2
        ).block();
        SourceIngestionOutboxEvent duplicate = repository.enqueue(
                ids.sourceId(), ids.versionId(), SourceIngestionStage.EXTRACTION,
                "{\"ignoredDuplicatePayload\":true}", now.plusSeconds(10), 9
        ).block();

        assertThat(first).isNotNull();
        assertThat(first.eventId()).isEqualTo(deterministicId("source-ingestion-event:1"));
        assertThat(first.createdAt()).isEqualTo(GENERATED_AT);
        assertThat(duplicate).isNotNull();
        assertThat(first.eventType()).isEqualTo(SourceIngestionEventType.EXTRACTION_REQUESTED);
        assertThat(first.eventSchemaVersion())
                .isEqualTo(SourceIngestionOutboxEvent.CURRENT_EVENT_SCHEMA_VERSION);
        assertThat(duplicate.eventId()).isEqualTo(first.eventId());
        assertThat(duplicate.payloadJson()).contains("storage").doesNotContain("ignoredDuplicatePayload");
        assertThat(rowCount("agent_source_ingestion_outbox")).isEqualTo(1);

        Instant firstClaimAt = now.plusSeconds(1);
        SourceIngestionOutboxEvent firstClaim = repository.claimNext(
                "worker-a", firstClaimAt, Duration.ofSeconds(30)
        ).block();
        assertThat(firstClaim).isNotNull();
        assertThat(firstClaim.status()).isEqualTo(SourceOutboxStatus.CLAIMED);
        assertThat(firstClaim.attemptCount()).isEqualTo(1);
        assertThat(firstClaim.claimToken()).isNotNull();
        assertThat(repository.claimNext("worker-b", firstClaimAt, Duration.ofSeconds(30)).blockOptional())
                .isEmpty();
        assertThat(repository.renewClaimLease(
                firstClaim.eventId(),
                firstClaim.claimToken(),
                firstClaim.optimisticVersion(),
                firstClaimAt.plusSeconds(5),
                firstClaimAt.plusSeconds(60)
        ).block()).isTrue();
        assertThat(repository.renewClaimLease(
                firstClaim.eventId(),
                UUID.randomUUID(),
                firstClaim.optimisticVersion(),
                firstClaimAt.plusSeconds(6),
                firstClaimAt.plusSeconds(60)
        ).block()).isFalse();
        assertThat(repository.completeClaim(
                firstClaim.eventId(), UUID.randomUUID(), firstClaim.optimisticVersion(), firstClaimAt.plusSeconds(1)
        ).blockOptional()).isEmpty();

        Instant firstFailureAt = firstClaimAt.plusSeconds(2);
        SourceIngestionOutboxEvent retry = repository.retryOrDeadLetter(
                firstClaim.eventId(),
                firstClaim.claimToken(),
                firstClaim.optimisticVersion(),
                firstFailureAt,
                "EXTRACTION_FAILED",
                "temporary parser failure",
                firstFailureAt
        ).block();
        assertThat(retry).isNotNull();
        assertThat(retry.status()).isEqualTo(SourceOutboxStatus.RETRY_WAIT);

        Instant secondClaimAt = firstFailureAt.plusSeconds(1);
        SourceIngestionOutboxEvent secondClaim = repository.claimNext(
                "worker-b", secondClaimAt, Duration.ofSeconds(30)
        ).block();
        assertThat(secondClaim).isNotNull();
        assertThat(secondClaim.attemptCount()).isEqualTo(2);
        assertThat(secondClaim.claimToken()).isNotEqualTo(firstClaim.claimToken());

        Instant finalFailureAt = secondClaimAt.plusSeconds(1);
        SourceIngestionOutboxEvent deadLetter = repository.retryOrDeadLetter(
                secondClaim.eventId(),
                secondClaim.claimToken(),
                secondClaim.optimisticVersion(),
                finalFailureAt,
                "EXTRACTION_FAILED",
                "permanent parser failure",
                finalFailureAt
        ).block();
        assertThat(deadLetter).isNotNull();
        assertThat(deadLetter.status()).isEqualTo(SourceOutboxStatus.DEAD_LETTER);
        assertThat(deadLetter.deadLetteredAt()).isNotNull();
        assertThat(deadLetter.claimToken()).isNull();
        assertThat(repository.claimNext("worker-c", finalFailureAt.plusSeconds(60), Duration.ofSeconds(30))
                .blockOptional()).isEmpty();
    }

    @Test
    void databaseRejectsUnknownEventVersionAndProtectsEnvelopeIdentity() throws SQLException {
        SourceIds unsupported = insertSourceVersion();
        UUID eventId = UUID.randomUUID();
        try (Connection connection = jdbcConnection()) {
            assertThatThrownBy(() -> execute(connection, """
                    INSERT INTO agent_source_ingestion_outbox(
                        event_id, source_id, version_id, stage, event_schema_version,
                        status, idempotency_key, payload
                    ) VALUES (
                        '%s', '%s', '%s', 'EXTRACTION', 2,
                        'PENDING', 'unsupported/%s', '{}'::jsonb
                    )
                    """.formatted(eventId, unsupported.sourceId(), unsupported.versionId(), eventId)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("chk_agent_source_ingestion_event_schema");
        }

        SourceIds supported = insertSourceVersion();
        SourceIngestionOutboxEvent event = repository.enqueue(
                supported.sourceId(), supported.versionId(), SourceIngestionStage.EXTRACTION,
                "{\"schemaVersion\":1}", GENERATED_AT, 2
        ).block();
        assertThat(event).isNotNull();
        assertThat(singleValue("SELECT event_type FROM agent_source_ingestion_outbox WHERE event_id = '"
                + event.eventId() + "'"))
                .isEqualTo("EXTRACTION_REQUESTED");

        try (Connection connection = jdbcConnection()) {
            assertThatThrownBy(() -> execute(connection, """
                    UPDATE agent_source_ingestion_outbox
                    SET payload = '{"schemaVersion":1,"tampered":true}'::jsonb
                    WHERE event_id = '%s'
                    """.formatted(event.eventId())))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("identity and payload are immutable");
        }
    }

    @Test
    void expiredOwnerCannotCompleteRetryOrDeadLetter() throws SQLException {
        SourceIds ids = insertSourceVersion();
        Instant now = GENERATED_AT;
        SourceIngestionOutboxEvent enqueued = repository.enqueue(
                ids.sourceId(), ids.versionId(), SourceIngestionStage.EXTRACTION,
                "{\"storage\":\"internal\"}", now, 3
        ).block();
        assertThat(enqueued).isNotNull();
        Instant claimAt = enqueued.createdAt().plusSeconds(1);
        SourceIngestionOutboxEvent claim = repository.claimNext(
                "worker-expiring", claimAt, Duration.ofSeconds(1)
        ).block();
        assertThat(claim).isNotNull();

        Instant expiry = claimAt.plusSeconds(1);
        assertThat(repository.completeClaim(
                claim.eventId(), claim.claimToken(), claim.optimisticVersion(), expiry
        ).blockOptional()).isEmpty();
        assertThat(repository.retryOrDeadLetter(
                claim.eventId(), claim.claimToken(), claim.optimisticVersion(), expiry,
                "EXPIRED_OWNER", "must not retry", expiry
        ).blockOptional()).isEmpty();
        assertThat(repository.deadLetterClaim(
                claim.eventId(), claim.claimToken(), claim.optimisticVersion(),
                "EXPIRED_OWNER", "must not isolate", expiry
        ).blockOptional()).isEmpty();
    }

    @Test
    void versionLifecycleAndBackfillCountersUseCompareAndSet() throws SQLException {
        SourceIds ids = insertSourceVersion();
        Instant now = GENERATED_AT;
        Instant createdAt = instantValue(
                "SELECT created_at FROM agent_source_versions WHERE version_id = '" + ids.versionId() + "'"
        );
        Instant staleApplicationTime = createdAt.minusSeconds(30);

        assertThat(repository.transitionVersion(
                ids.sourceId(), ids.versionId(),
                SourceLifecycleStatus.UPLOADED, SourceLifecycleStatus.EXTRACTING,
                null, null, staleApplicationTime
        ).block()).isTrue();
        assertThat(singleValue(
                "SELECT ready_at::text FROM agent_source_versions WHERE version_id = '" + ids.versionId() + "'"
        )).isNull();
        assertThat(repository.transitionVersion(
                ids.sourceId(), ids.versionId(),
                SourceLifecycleStatus.UPLOADED, SourceLifecycleStatus.EXTRACTING,
                null, null, staleApplicationTime
        ).block()).isFalse();
        assertThat(repository.transitionVersion(
                ids.sourceId(), ids.versionId(),
                SourceLifecycleStatus.EXTRACTING, SourceLifecycleStatus.INDEXING,
                null, null, staleApplicationTime.plusSeconds(1)
        ).block()).isTrue();
        assertThat(repository.transitionVersion(
                ids.sourceId(), ids.versionId(),
                SourceLifecycleStatus.INDEXING, SourceLifecycleStatus.READY,
                null, null, staleApplicationTime.plusSeconds(2)
        ).block()).isTrue();
        assertThat(repository.findVersionStatus(ids.sourceId(), ids.versionId()).block())
                .isEqualTo(SourceLifecycleStatus.READY);
        assertThat(instantValue(
                "SELECT updated_at FROM agent_source_versions WHERE version_id = '" + ids.versionId() + "'"
        )).isAfterOrEqualTo(createdAt);
        assertThat(instantValue(
                "SELECT ready_at FROM agent_source_versions WHERE version_id = '" + ids.versionId() + "'"
        )).isAfterOrEqualTo(createdAt);

        SourceIds deletedIds = insertSourceVersion();
        Instant deletedCreatedAt = instantValue(
                "SELECT created_at FROM agent_source_versions WHERE version_id = '" + deletedIds.versionId() + "'"
        );
        assertThat(repository.transitionVersion(
                deletedIds.sourceId(), deletedIds.versionId(),
                SourceLifecycleStatus.UPLOADED, SourceLifecycleStatus.DELETED,
                null, null, deletedCreatedAt.minusSeconds(30)
        ).block()).isTrue();
        assertThat(repository.findVersionStatus(deletedIds.sourceId(), deletedIds.versionId()).block())
                .isEqualTo(SourceLifecycleStatus.DELETED);
        assertThat(singleValue(
                "SELECT ready_at::text FROM agent_source_versions WHERE version_id = '" + deletedIds.versionId() + "'"
        )).isNull();
        assertThat(instantValue(
                "SELECT deleted_at FROM agent_source_versions WHERE version_id = '" + deletedIds.versionId() + "'"
        )).isAfterOrEqualTo(deletedCreatedAt);

        SourceBackfillRun first = repository.startBackfill(
                "file-metadata-v1", "{\"cursor\":0}", now
        ).block();
        SourceBackfillRun duplicate = repository.startBackfill(
                "file-metadata-v1", "{\"cursor\":999}", now.plusSeconds(1)
        ).block();
        assertThat(first).isNotNull();
        assertThat(duplicate).isNotNull();
        assertThat(duplicate.runId()).isEqualTo(first.runId());
        assertThat(duplicate.checkpointJson()).contains("cursor").contains("0");

        SourceBackfillCounters delta = new SourceBackfillCounters(100, 80, 10, 5, 5);
        SourceBackfillRun updated = repository.incrementBackfill(
                first.runId(), first.optimisticVersion(), delta, "{\"cursor\":100}", now.plusSeconds(2)
        ).block();
        assertThat(updated).isNotNull();
        assertThat(updated.counters()).isEqualTo(delta);
        assertThat(repository.incrementBackfill(
                first.runId(), first.optimisticVersion(), delta, "{\"cursor\":100}", now.plusSeconds(2)
        ).blockOptional()).isEmpty();

        SourceBackfillRun finished = repository.finishBackfill(
                updated.runId(),
                updated.optimisticVersion(),
                SourceBackfillStatus.COMPLETED_WITH_QUARANTINE,
                null,
                null,
                now.plusSeconds(3)
        ).block();
        assertThat(finished).isNotNull();
        assertThat(finished.status()).isEqualTo(SourceBackfillStatus.COMPLETED_WITH_QUARANTINE);
        assertThat(finished.finishedAt()).isNotNull();
        assertThat(repository.finishBackfill(
                updated.runId(),
                updated.optimisticVersion(),
                SourceBackfillStatus.COMPLETED,
                null,
                null,
                now.plusSeconds(4)
        ).blockOptional()).isEmpty();
    }

    @Test
    void exhaustedExtractionLeaseDeadLettersEventAndFailsSourceVersionAtomically() throws SQLException {
        assertExhaustedLeaseFailsVersion(
                SourceIngestionStage.EXTRACTION,
                SourceFailureCode.EXTRACTION_FAILED
        );
    }

    @Test
    void exhaustedIndexingLeaseUsesIndexingFailureCode() throws SQLException {
        assertExhaustedLeaseFailsVersion(
                SourceIngestionStage.INDEXING,
                SourceFailureCode.INDEXING_FAILED
        );
    }

    private void assertExhaustedLeaseFailsVersion(
            SourceIngestionStage stage,
            SourceFailureCode expectedFailureCode
    ) throws SQLException {
        SourceIds ids = insertSourceVersion();
        Instant now = GENERATED_AT;
        Instant createdAt = instantValue(
                "SELECT created_at FROM agent_source_versions WHERE version_id = '" + ids.versionId() + "'"
        );
        assertThat(repository.transitionVersion(
                ids.sourceId(), ids.versionId(),
                SourceLifecycleStatus.UPLOADED, SourceLifecycleStatus.EXTRACTING,
                null, null, now
        ).block()).isTrue();
        if (stage == SourceIngestionStage.INDEXING) {
            assertThat(repository.transitionVersion(
                    ids.sourceId(), ids.versionId(),
                    SourceLifecycleStatus.EXTRACTING, SourceLifecycleStatus.INDEXING,
                    null, null, now.plusSeconds(1)
            ).block()).isTrue();
        }
        SourceIngestionOutboxEvent event = repository.enqueue(
                ids.sourceId(), ids.versionId(), stage, "{}", now.plusSeconds(2), 1
        ).block();
        assertThat(event).isNotNull();
        SourceIngestionOutboxEvent claim = repository.claimNext(
                "crashing-worker", now.plusSeconds(3), Duration.ofSeconds(1)
        ).block();
        assertThat(claim).isNotNull();
        assertThat(claim.attemptCount()).isEqualTo(1);

        assertThat(repository.claimNext(
                "recovery-worker", now.plusSeconds(5), Duration.ofSeconds(30)
        ).blockOptional()).isEmpty();

        assertThat(repository.findVersionStatus(ids.sourceId(), ids.versionId()).block())
                .isEqualTo(SourceLifecycleStatus.FAILED);
        assertThat(singleValue(
                "SELECT failure_code FROM agent_source_versions WHERE version_id = '" + ids.versionId() + "'"
        )).isEqualTo(expectedFailureCode.name());
        assertThat(singleValue(
                "SELECT status FROM agent_source_ingestion_outbox WHERE event_id = '" + event.eventId() + "'"
        )).isEqualTo(SourceOutboxStatus.DEAD_LETTER.name());
        assertThat(instantValue(
                "SELECT updated_at FROM agent_source_versions WHERE version_id = '" + ids.versionId() + "'"
        )).isAfterOrEqualTo(createdAt);
    }

    private SourceIds insertSourceVersion() throws SQLException {
        UUID sourceId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    INSERT INTO agent_sources(
                        source_id, owner_id, access_scope, display_name, normalized_name
                    ) VALUES (
                        '%s', 'owner-a', 'OWNER', 'guide.pdf', 'guide.pdf'
                    )
                    """.formatted(sourceId));
            execute(connection, """
                    INSERT INTO agent_source_versions(
                        version_id, source_id, version_number, content_hash,
                        storage_uri, mime_type, content_size_bytes
                    ) VALUES (
                        '%s', '%s', 1, '%s', 'file:///uploads/guide.pdf', 'application/pdf', 42
                    )
                    """.formatted(versionId, sourceId, "a".repeat(64)));
        }
        return new SourceIds(sourceId, versionId);
    }

    private int rowCount(String relation) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM " + relation)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private String singleValue(String sql) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private Instant instantValue(String sql) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getObject(1, OffsetDateTime.class).toInstant();
        }
    }

    private static UUID deterministicId(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private static Connection jdbcConnection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()
        );
    }

    private static void applyMigration(Connection connection, String resource) throws SQLException {
        for (String statement : splitStatements(resource(resource))) {
            execute(connection, statement);
        }
    }

    private static void execute(Connection connection, String statementText) throws SQLException {
        String sql = statementText == null ? "" : statementText.trim();
        if (sql.isBlank()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean dollarQuoted = false;
        boolean singleQuoted = false;
        boolean lineComment = false;
        for (int index = 0; index < sql.length(); index++) {
            char currentChar = sql.charAt(index);
            if (lineComment) {
                current.append(currentChar);
                if (currentChar == '\n' || currentChar == '\r') {
                    lineComment = false;
                }
                continue;
            }
            if (!dollarQuoted && !singleQuoted
                    && currentChar == '-'
                    && index + 1 < sql.length()
                    && sql.charAt(index + 1) == '-') {
                lineComment = true;
                current.append("--");
                index++;
                continue;
            }
            if (!singleQuoted && index + 1 < sql.length()
                    && currentChar == '$' && sql.charAt(index + 1) == '$') {
                dollarQuoted = !dollarQuoted;
                current.append("$$");
                index++;
                continue;
            }
            if (!dollarQuoted && currentChar == '\'') {
                current.append(currentChar);
                if (singleQuoted && index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
                    current.append('\'');
                    index++;
                    continue;
                }
                singleQuoted = !singleQuoted;
                continue;
            }
            if (currentChar == ';' && !dollarQuoted && !singleQuoted) {
                statements.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(currentChar);
        }
        if (!current.isEmpty()) {
            statements.add(current.toString());
        }
        return statements;
    }

    private static String resource(String path) {
        try (InputStream stream = SourceIngestionRepositoryPostgresSmokeTest.class.getResourceAsStream(path)) {
            assertThat(stream).as("migration resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + path, error);
        }
    }

    private record SourceIds(UUID sourceId, UUID versionId) {
    }
}
