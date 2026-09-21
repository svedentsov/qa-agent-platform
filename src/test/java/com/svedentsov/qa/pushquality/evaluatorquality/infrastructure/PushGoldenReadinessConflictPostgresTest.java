package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetAnnotationPort.AssessReadiness;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Metadata-only fixture: no source inputs, labels or model responses are persisted to files. */
@Tag("push-quality-postgres")
class PushGoldenReadinessConflictPostgresTest {
    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static DatabaseClient database;
    private static PostgresPushGoldenDatasetAnnotationRepository repository;
    private final UUID project = UUID.randomUUID();
    private final UUID dataset = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private final UUID wave = UUID.randomUUID();

    @BeforeAll
    static void start() throws Exception {
        PG.start();
        try (var connection = PG.createConnection(""); var sql = connection.createStatement()) {
            sql.execute("""
                CREATE TABLE push_quality_golden_datasets (
                    id UUID PRIMARY KEY, project_id UUID, evaluator_code TEXT, authority_model TEXT,
                    status TEXT, aggregate_revision BIGINT, required_target INT);
                CREATE TABLE push_quality_golden_dataset_participants (
                    golden_dataset_id UUID, project_id UUID, evaluator_code TEXT,
                    participant_role TEXT, participant_user_id UUID, revoked_at TIMESTAMPTZ);
                CREATE TABLE push_quality_golden_dataset_readiness_assessments (
                    id UUID PRIMARY KEY, golden_dataset_id UUID, assessed_by TEXT,
                    idempotency_key_hash TEXT, request_fingerprint TEXT);
                CREATE TABLE push_quality_golden_dataset_waves (
                    id UUID PRIMARY KEY, golden_dataset_id UUID, project_id UUID, evaluator_code TEXT,
                    status TEXT, source_purpose TEXT, aggregate_revision BIGINT);
                CREATE TABLE push_quality_golden_dataset_annotation_units (
                    wave_id UUID, golden_dataset_id UUID, assignment_state TEXT);
                """);
        }
        var factory = ConnectionFactories.get("r2dbc:postgresql://" + PG.getUsername() + ":"
            + PG.getPassword() + "@" + PG.getHost() + ":" + PG.getMappedPort(5432) + "/" + PG.getDatabaseName());
        database = DatabaseClient.create(factory);
        repository = new PostgresPushGoldenDatasetAnnotationRepository(database, new ObjectMapper(),
            new R2dbcTransactionManager(factory));
    }

    @AfterAll
    static void stop() { PG.stop(); }

    @BeforeEach
    void seedMetadata() {
        database.sql("""
            TRUNCATE push_quality_golden_datasets, push_quality_golden_dataset_participants,
                push_quality_golden_dataset_readiness_assessments, push_quality_golden_dataset_waves
            """).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_quality_golden_datasets
            VALUES (:dataset, :project, 'RULE', 'HUMAN_INDEPENDENT', 'LABELING', 2, 120)
            """).bind("dataset", dataset).bind("project", project).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_quality_golden_dataset_participants
            VALUES (:dataset, :project, 'RULE', 'CURATOR', :actor, NULL)
            """).bind("dataset", dataset).bind("project", project).bind("actor", actor)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_quality_golden_dataset_waves
            VALUES (:wave, :dataset, :project, 'RULE', 'LABELING', 'INDEPENDENT_SOURCE', 2)
            """).bind("wave", wave).bind("dataset", dataset).bind("project", project)
            .fetch().rowsUpdated().block(TIMEOUT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STALE_DATASET", "WRONG_TARGET", "CANCELLED", "NO_CURATOR", "REVOKED_CURATOR", "STALE_WAVE"})
    void rejectsConflictInsideTransactionBeforeWritingAssessment(String condition) {
        String mutation = switch (condition) {
            case "CANCELLED" -> "UPDATE push_quality_golden_datasets SET status='CANCELLED'";
            case "NO_CURATOR" -> "DELETE FROM push_quality_golden_dataset_participants";
            case "REVOKED_CURATOR" -> "UPDATE push_quality_golden_dataset_participants SET revoked_at=clock_timestamp()";
            default -> null;
        };
        if (mutation != null) database.sql(mutation).fetch().rowsUpdated().block(TIMEOUT);
        var mapper = new ObjectMapper();
        var command = new AssessReadiness(UUID.randomUUID(), UUID.randomUUID(), project, dataset, "RULE", wave,
            condition.equals("STALE_DATASET") ? 1 : 2, condition.equals("STALE_WAVE") ? 1 : 2,
            "INSUFFICIENT_EVIDENCE", condition.equals("WRONG_TARGET") ? 180 : 120,
            0, 0, 0, 0, null, null, null, mapper.createArrayNode(), mapper.createObjectNode(),
            "a".repeat(64), "b".repeat(64), "c".repeat(64), actor.toString(), actor,
            UUID.randomUUID(), Instant.now(), null);

        StepVerifier.create(repository.assessReadiness(command))
            .expectErrorSatisfies(failure -> {
                assertThat(failure).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) failure).code())
                    .isEqualTo("GOLDEN_DATASET_READINESS_CONFLICT_OR_STALE");
            }).verify(TIMEOUT);
        assertThat(database.sql("SELECT count(*) AS n FROM push_quality_golden_dataset_readiness_assessments")
            .map((row, ignored) -> row.get("n", Long.class)).one().block(TIMEOUT)).isZero();
        assertThat(database.sql("SELECT aggregate_revision FROM push_quality_golden_datasets WHERE id=:id")
            .bind("id", dataset).map((row, ignored) -> row.get("aggregate_revision", Long.class))
            .one().block(TIMEOUT)).isEqualTo(2L);
        assertThat(database.sql("SELECT status FROM push_quality_golden_dataset_waves WHERE id=:id")
            .bind("id", wave).map((row, ignored) -> row.get("status", String.class))
            .one().block(TIMEOUT)).isEqualTo("LABELING");
    }
}
