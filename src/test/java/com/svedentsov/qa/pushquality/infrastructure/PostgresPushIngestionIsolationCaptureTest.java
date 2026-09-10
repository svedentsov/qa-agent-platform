package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.IngestionArtifactBatch;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestedRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestionContext;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidence;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidenceBuilder;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidencePort;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenIsolationEvidenceRepository;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Real PostgreSQL transaction test, using a narrow SQL fixture rather than the full platform schema.
 * Migration/trigger contracts are covered by the separate isolation repository suite.
 */
@Tag("push-quality-postgres")
class PostgresPushIngestionIsolationCaptureTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static DatabaseClient database;
    private static R2dbcTransactionManager transactions;
    private static PostgresPushGoldenIsolationEvidenceRepository evidenceRepository;

    @BeforeAll
    static void start() {
        POSTGRES.start();
        var connectionFactory = ConnectionFactories.get("r2dbc:postgresql://" + POSTGRES.getUsername()
            + ":" + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
            + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName());
        database = DatabaseClient.create(connectionFactory);
        transactions = new R2dbcTransactionManager(connectionFactory);
        evidenceRepository = new PostgresPushGoldenIsolationEvidenceRepository(database, new ObjectMapper(), transactions);
        for (String ddl : List.of(
            """
            CREATE TABLE push_quality_golden_programs(project_id uuid PRIMARY KEY)
            """,
            """
            CREATE TABLE push_evaluation_runs(id uuid PRIMARY KEY, project_id uuid NOT NULL,
                owner_id text, status text, started_at timestamptz, total_rows integer,
                profile_version bigint, config_fingerprint text)
            """,
            """
            CREATE TABLE push_evaluation_jobs(run_id uuid PRIMARY KEY, project_id uuid,
                status text, lease_owner text, lease_token uuid, lease_expires_at timestamptz,
                checkpoint_row_number integer, updated_at timestamptz)
            """,
            """
            CREATE TABLE push_content_revisions(id uuid PRIMARY KEY, project_id uuid, origin_row_id uuid,
                content_hash text, insight_hash text, artifact_locator text, content_visibility text,
                created_by text, created_at timestamptz, retention_deadline timestamptz)
            """,
            """
            CREATE TABLE push_evaluation_rows(id uuid PRIMARY KEY, project_id uuid, run_id uuid,
                row_number integer, origin_row_id uuid, user_id text, user_id_hmac text, content_hash text,
                insight_hash text, source_state text, content_visibility text,
                created_at timestamptz, updated_at timestamptz)
            """,
            """
            CREATE TABLE push_quality_golden_isolation_evidence(project_id uuid, full_content_hash text,
                algorithm_bundle_version text, evidence_hash text, evidence_json jsonb, provenance_kind text NOT NULL,
                PRIMARY KEY(project_id,full_content_hash,algorithm_bundle_version))
            """)) database.sql(ddl).fetch().rowsUpdated().block();
    }

    @AfterAll
    static void stop() { POSTGRES.stop(); }

    @Test
    void capturesAfterUncommittedRevisionAndReplaysIdempotentlyBeforeCheckpoint() {
        Fixture fixture = fixture(true);
        var repository = repository(evidenceRepository);
        assertThat(repository.requiresIsolationEvidence(fixture.context.projectId()).block()).isTrue();
        persist(repository, fixture).block();
        persist(repository, fixture).block();
        assertThat(count("push_content_revisions", fixture)).isEqualTo(1);
        assertThat(count("push_evaluation_rows", fixture)).isEqualTo(1);
        assertThat(count("push_quality_golden_isolation_evidence", fixture)).isEqualTo(1);
        assertThat(checkpoint(fixture)).isEqualTo(1);
        assertThat(evidenceRepository.find(fixture.context.projectId(), fixture.evidence.fullContentHash(),
            fixture.evidence.algorithmBundleVersion()).block()).isEqualTo(fixture.evidence);
    }

    @Test
    void failureAfterEvidenceInsertRollsBackEvidenceRevisionAndCheckpointThenRetrySucceeds() {
        Fixture fixture = fixture(true);
        PushGoldenIsolationEvidencePort failing = mock(PushGoldenIsolationEvidencePort.class);
        AtomicBoolean insertedInSameTransaction = new AtomicBoolean();
        when(failing.store(any())).thenAnswer(invocation -> evidenceRepository.store(invocation.getArgument(0))
            .flatMap(stored -> {
                insertedInSameTransaction.set(true);
                return Mono.error(new IllegalStateException("TEST_CAPTURE_FAILURE"));
            }));
        assertThatThrownBy(() -> persist(repository(failing), fixture).block())
            .hasMessageContaining("TEST_CAPTURE_FAILURE");
        assertThat(insertedInSameTransaction).isTrue();
        assertThat(count("push_content_revisions", fixture)).isZero();
        assertThat(count("push_evaluation_rows", fixture)).isZero();
        assertThat(count("push_quality_golden_isolation_evidence", fixture)).isZero();
        assertThat(checkpoint(fixture)).isZero();
        persist(repository(evidenceRepository), fixture).block();
        assertThat(checkpoint(fixture)).isEqualTo(1);
    }

    @Test
    void doesNotCaptureOtherProjectsAndRejectsMissingEvidenceForGoldenProjects() {
        Fixture ordinary = fixture(false);
        var repository = repository(evidenceRepository);
        assertThat(repository.requiresIsolationEvidence(ordinary.context.projectId()).block()).isFalse();
        assertThatThrownBy(() -> persist(repository, ordinary).block())
            .hasMessageContaining("INGESTION_ISOLATION_CAPTURE_SCOPE_CHANGED");
        repository.persistRows(ordinary.job, ordinary.context, List.of(ordinary.row), IngestionArtifactBatch.none()).block();
        assertThat(count("push_quality_golden_isolation_evidence", ordinary)).isZero();
        assertThat(checkpoint(ordinary)).isEqualTo(1);
        Fixture golden = fixture(true);
        assertThatThrownBy(() -> repository.persistRows(golden.job, golden.context,
            List.of(golden.row), IngestionArtifactBatch.none()).block())
            .hasMessageContaining("INGESTION_ISOLATION_EVIDENCE_BINDING_MISMATCH");
        assertThat(checkpoint(golden)).isZero();
        assertThat(count("push_content_revisions", golden)).isZero();
    }

    private static PostgresPushCsvIngestionRepository repository(PushGoldenIsolationEvidencePort port) {
        return new PostgresPushCsvIngestionRepository(database, transactions, new ObjectMapper(), port);
    }

    private static Mono<Void> persist(PostgresPushCsvIngestionRepository repository, Fixture fixture) {
        return repository.persistRows(fixture.job, fixture.context, List.of(fixture.row),
            IngestionArtifactBatch.none(), Map.of(fixture.row.contentRevisionId(), fixture.evidence));
    }

    private static Fixture fixture(boolean golden) {
        UUID project = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        Instant started = Instant.parse("2026-09-08T10:00:00Z");
        var context = new IngestionContext(run, project, "test-owner", "pushquality://source",
            InputSchemaSnapshot.v2(), 1, 1, "a".repeat(64), started);
        var job = new ClaimedJob(run, project, RunStatus.VALIDATING, 0, 1, "test-worker",
            UUID.randomUUID(), Instant.now().plusSeconds(600));
        var content = new NormalizedContent("Test title", "Test body", "Test insight", "Test reason");
        var evidence = PushGoldenIsolationEvidenceBuilder.build(project, content);
        var row = new IngestedRow(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1,
            null, null, evidence.fullContentHash(), PushContentFingerprints.insightHash(content),
            "pushquality://test/row", "test-owner", started, null);
        if (golden) database.sql("INSERT INTO push_quality_golden_programs VALUES(:project)")
            .bind("project", project).fetch().rowsUpdated().block();
        database.sql("""
            INSERT INTO push_evaluation_runs VALUES(:run,:project,'test-owner','VALIDATING',:started,1,1,:config)
            """).bind("run", run).bind("project", project).bind("started", started.atOffset(ZoneOffset.UTC))
            .bind("config", context.configFingerprint()).fetch().rowsUpdated().block();
        database.sql("""
            INSERT INTO push_evaluation_jobs VALUES(:run,:project,'CLAIMED','test-worker',:lease,
                clock_timestamp()+interval '10 minutes',0,clock_timestamp())
            """).bind("run", run).bind("project", project).bind("lease", job.leaseToken()).fetch().rowsUpdated().block();
        return new Fixture(context, job, row, evidence);
    }

    private static long count(String table, Fixture fixture) {
        return database.sql("SELECT count(*) AS count FROM " + table + " WHERE project_id=:project")
            .bind("project", fixture.context.projectId())
            .map((row, metadata) -> ((Number) row.get("count")).longValue()).one().block();
    }

    private static int checkpoint(Fixture fixture) {
        return database.sql("SELECT checkpoint_row_number FROM push_evaluation_jobs WHERE run_id=:run")
            .bind("run", fixture.context.runId())
            .map((row, metadata) -> row.get("checkpoint_row_number", Integer.class)).one().block();
    }

    private record Fixture(IngestionContext context, ClaimedJob job, IngestedRow row,
        PushGoldenIsolationEvidence evidence) { }
}
