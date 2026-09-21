package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlPort.Control;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativePublicationPort.Publication;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWorkerPort.Work;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Isolated PostgreSQL contract for native Golden publication admission.
 *
 * <p>The fixture contains only identifiers, hashes, statuses, counts and
 * metric counters. It deliberately does not apply the production migrations:
 * the repository query is exercised against the smallest metadata-only schema
 * that can prove its admission and replay contract.</p>
 */
@Tag("push-quality-postgres")
class PostgresPushGoldenNativePublicationRepositoryRegressionTest {

    private static final String IMAGE = "postgres:16-alpine";
    private static final String EVALUATOR = "EVAL";
    private static final int ITEM_COUNT = 3;
    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "b".repeat(64);
    private static final String HASH_C = "c".repeat(64);
    private static final String HASH_D = "d".repeat(64);
    private static final String HASH_E = "e".repeat(64);

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(IMAGE)
            .withDatabaseName("qa_native_publication_regression")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient database;
    private static PostgresPushGoldenNativePublicationRepository repository;

    @BeforeAll
    static void setUp() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            for (String ddl : SCHEMA) {
                statement.execute(ddl);
            }
        }

        String r2dbcUrl = "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
            POSTGRES.getUsername(),
            POSTGRES.getPassword(),
            POSTGRES.getHost(),
            POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT),
            POSTGRES.getDatabaseName()
        );
        ConnectionFactory factory = ConnectionFactories.get(r2dbcUrl);
        database = DatabaseClient.create(factory);
        repository = new PostgresPushGoldenNativePublicationRepository(
            database,
            new R2dbcTransactionManager(factory)
        );
    }

    @AfterAll
    static void tearDown() {
        POSTGRES.stop();
    }

    @BeforeEach
    void cleanDatabase() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("TRUNCATE TABLE " + String.join(", ", TABLES));
        }
    }

    @Test
    void partialRunDoesNotCreateSuccessorOrReceiptEvenWithCompleteCounts() throws Exception {
        Fixture fixture = fixture("PARTIAL", ITEM_COUNT, 3, 0, 3, 3);
        seed(fixture);

        attemptAdmission(fixture);

        assertNoPublication(fixture);
    }

    @Test
    void completedRunWithIncompleteCountsOrMetricsDoesNotCreateSuccessorOrReceipt()
        throws Exception {
        Fixture fixture = fixture("COMPLETED", ITEM_COUNT, 2, 0, 2, 2);
        seed(fixture);

        attemptAdmission(fixture);

        assertNoPublication(fixture);
    }

    @Test
    void completeCompletedRunCreatesExactlyOneSuccessorAndIsolationReceiptOnReplay()
        throws Exception {
        Fixture fixture = fixture("COMPLETED", ITEM_COUNT, ITEM_COUNT, 0,
            ITEM_COUNT, ITEM_COUNT);
        seed(fixture);

        Publication first = repository.admit(fixture.work(), fixture.control())
            .block(Duration.ofSeconds(10));
        Publication replay = repository.admit(fixture.work(), fixture.control())
            .block(Duration.ofSeconds(10));

        assertThat(first).isNotNull();
        assertThat(first.state()).isEqualTo("CONTROL_RUNNING");
        assertThat(replay).isNotNull();
        assertThat(replay.state()).isEqualTo("CONTROL_RUNNING");
        assertThat(count("push_quality_golden_working_successors")).isOne();
        assertThat(count("push_quality_golden_working_control_isolation_receipts"))
            .isOne();
        assertThat(count("push_quality_golden_working_release_receipts")).isZero();
        assertThat(value("SELECT native_control_id FROM push_quality_golden_working_successors"))
            .isEqualTo(fixture.controlId());
        assertThat(value("SELECT control_run_id FROM push_quality_golden_working_successors"))
            .isEqualTo(fixture.testRunId());
        assertThat(valueInt("SELECT item_count FROM push_quality_golden_working_control_isolation_receipts"))
            .isEqualTo(ITEM_COUNT);
    }

    private static void attemptAdmission(Fixture fixture) {
        try {
            repository.admit(fixture.work(), fixture.control())
                .block(Duration.ofSeconds(10));
        } catch (PushQualityFailure expectedRejection) {
            // The contract permits a typed precondition rejection; the durable
            // assertion below is the required safety property.
        }
    }

    private static void assertNoPublication(Fixture fixture) throws SQLException {
        assertThat(count("push_quality_golden_working_successors")).isZero();
        assertThat(count("push_quality_golden_working_control_isolation_receipts"))
            .isZero();
        assertThat(count("push_quality_golden_working_release_receipts")).isZero();
        assertThat(count("push_quality_golden_working_successors WHERE native_control_id = '"
            + fixture.controlId() + "'")).isZero();
    }

    private static Fixture fixture(
        String runStatus,
        int itemCount,
        int completedItemCount,
        int failedItemCount,
        int evaluatedCount,
        int exactDecisionMatches
    ) {
        UUID projectId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        UUID goldenDatasetId = UUID.randomUUID();
        UUID candidateDatasetId = UUID.randomUUID();
        UUID candidateRevisionId = UUID.randomUUID();
        UUID controlDatasetId = UUID.randomUUID();
        UUID controlRevisionId = UUID.randomUUID();
        UUID profilePublicationId = UUID.randomUUID();
        UUID pipelineRunId = UUID.randomUUID();
        UUID testRunId = UUID.randomUUID();
        UUID candidateId = UUID.randomUUID();
        UUID controlId = UUID.randomUUID();
        UUID assessmentId = UUID.randomUUID();
        UUID waveId = UUID.randomUUID();
        UUID fencingToken = UUID.randomUUID();
        String metrics = "{\"completedItems\":" + completedItemCount
            + ",\"failedItems\":" + failedItemCount
            + ",\"evaluators\":{\"" + EVALUATOR
            + "\":{\"evaluated\":" + evaluatedCount
            + ",\"exactDecisionMatches\":" + exactDecisionMatches + "}}}";
        String runPlan = "{\"request\":{\"profilePublicationId\":\""
            + profilePublicationId + "\"}}";
        Work work = new Work(
            new Lease(projectId, programId, pipelineRunId, "native-regression-worker",
                fencingToken, 1L),
            goldenDatasetId,
            waveId
        );
        Control control = new Control(
            controlId,
            controlDatasetId,
            candidateId,
            controlRevisionId,
            testRunId,
            "RUNNING",
            itemCount,
            itemCount,
            1,
            null
        );
        return new Fixture(
            projectId, programId, goldenDatasetId, candidateDatasetId,
            candidateRevisionId, controlDatasetId, controlRevisionId,
            profilePublicationId, pipelineRunId, testRunId, candidateId,
            controlId, assessmentId, runStatus, itemCount, completedItemCount,
            failedItemCount, metrics, runPlan, work, control
        );
    }

    private static void seed(Fixture fixture) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("")) {
            insert(connection, """
                INSERT INTO push_quality_golden_datasets
                    (id, project_id, program_id, evaluator_code, readiness_hash, status)
                VALUES (?, ?, ?, ?, ?, ?)
                """, fixture.goldenDatasetId(), fixture.projectId(), fixture.programId(),
                EVALUATOR, HASH_A, "PUBLISHED");
            insert(connection, """
                INSERT INTO push_quality_golden_programs
                    (id, project_id, profile_publication_id)
                VALUES (?, ?, ?)
                """, fixture.programId(), fixture.projectId(), fixture.profilePublicationId());
            insert(connection, """
                INSERT INTO push_quality_golden_dataset_release_candidates
                    (id, project_id, golden_dataset_id, dataset_id, revision_id,
                     evaluator_code, anchor_evaluator_version_id, release_hash)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, fixture.candidateId(), fixture.projectId(), fixture.goldenDatasetId(),
                fixture.candidateDatasetId(), fixture.candidateRevisionId(), EVALUATOR,
                fixture.profilePublicationId(), HASH_B);
            insert(connection, """
                INSERT INTO push_quality_golden_dataset_readiness_assessments
                    (id, project_id, golden_dataset_id, evaluator_code, assessment_hash,
                     status, assessment_sequence)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, fixture.assessmentId(), fixture.projectId(), fixture.goldenDatasetId(),
                EVALUATOR, HASH_A, "READY", 1L);
            insert(connection, """
                INSERT INTO push_quality_dataset_test_runs
                    (id, project_id, dataset_id, dataset_revision_id,
                     profile_publication_id, run_plan, purpose, status, item_count,
                     completed_item_count, failed_item_count, metrics)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, CAST(? AS jsonb))
                """, fixture.testRunId(), fixture.projectId(), fixture.controlDatasetId(),
                fixture.controlRevisionId(), fixture.profilePublicationId(), fixture.runPlan(),
                "HELD_OUT", fixture.runStatus(), fixture.itemCount(), fixture.completedItemCount(),
                fixture.failedItemCount(), fixture.metrics());
            insert(connection, """
                INSERT INTO push_quality_dataset_test_run_bindings
                    (run_id, project_id, dataset_id, dataset_revision_id,
                     evaluator_code, evaluator_version_id)
                VALUES (?, ?, ?, ?, ?, ?)
                """, fixture.testRunId(), fixture.projectId(), fixture.controlDatasetId(),
                fixture.controlRevisionId(), EVALUATOR, fixture.profilePublicationId());
            insert(connection, """
                INSERT INTO push_quality_golden_native_controls
                    (id, run_id, golden_dataset_id, candidate_id, dataset_id,
                     revision_id, test_run_id, required_count, state)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, fixture.controlId(), fixture.pipelineRunId(), fixture.goldenDatasetId(),
                fixture.candidateId(), fixture.controlDatasetId(), fixture.controlRevisionId(),
                fixture.testRunId(), fixture.itemCount(), "RUNNING");
            insert(connection, """
                INSERT INTO push_quality_golden_control_isolation_receipts
                    (id, candidate_id, project_id, golden_dataset_id, evaluator_code,
                     anchor_evaluator_version_id, control_dataset_id, control_revision_id,
                     control_content_hash, item_count, binding_canonical_json, binding_hash,
                     evidence_canonical_json, evidence_hash, reference_scope_hash, request_hash,
                     audited_by, audited_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, clock_timestamp())
                """, UUID.randomUUID(), fixture.candidateId(), fixture.projectId(),
                fixture.goldenDatasetId(), EVALUATOR, fixture.profilePublicationId(),
                fixture.controlDatasetId(), fixture.controlRevisionId(), HASH_C, fixture.itemCount(),
                "{}", HASH_D, "{}", HASH_E, HASH_A, HASH_B, "SYSTEM");
        }
    }

    private static void insert(Connection connection, String sql, Object... values)
        throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + 1, values[index]);
            }
            statement.executeUpdate();
        }
    }

    private static long count(String relation) throws SQLException {
        return Long.parseLong(scalar("SELECT count(*) FROM " + relation));
    }

    private static UUID value(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            try (var result = statement.executeQuery(sql)) {
                assertThat(result.next()).isTrue();
                return result.getObject(1, UUID.class);
            }
        }
    }

    private static int valueInt(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            try (var result = statement.executeQuery(sql)) {
                assertThat(result.next()).isTrue();
                return result.getInt(1);
            }
        }
    }

    private static String scalar(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            try (var result = statement.executeQuery(sql)) {
                assertThat(result.next()).isTrue();
                return result.getString(1);
            }
        }
    }

    private static final String[] TABLES = {
        "push_quality_golden_working_control_isolation_receipts",
        "push_quality_golden_working_release_receipts",
        "push_quality_golden_working_successors",
        "push_quality_golden_control_isolation_receipts",
        "push_quality_golden_native_controls",
        "push_quality_dataset_test_run_bindings",
        "push_quality_dataset_test_runs",
        "push_quality_golden_dataset_readiness_assessments",
        "push_quality_golden_dataset_release_candidates",
        "push_quality_golden_programs",
        "push_quality_golden_datasets"
    };

    private static final String[] SCHEMA = {
        """
        CREATE FUNCTION public.push_quality_golden_source_intent_fidelity_passes_v870(
            project_id UUID,
            program_id UUID,
            golden_dataset_id UUID,
            profile_publication_id UUID
        ) RETURNS BOOLEAN
        LANGUAGE SQL
        IMMUTABLE
        AS $$ SELECT TRUE $$
        """,
        """
        CREATE TABLE push_quality_golden_datasets (
            id UUID PRIMARY KEY,
            project_id UUID NOT NULL,
            program_id UUID NOT NULL,
            evaluator_code TEXT NOT NULL,
            readiness_hash TEXT NOT NULL,
            status TEXT NOT NULL
        )
        """,
        """
        CREATE TABLE push_quality_golden_programs (
            id UUID PRIMARY KEY,
            project_id UUID NOT NULL,
            profile_publication_id UUID NOT NULL
        )
        """,
        """
        CREATE TABLE push_quality_golden_dataset_release_candidates (
            id UUID PRIMARY KEY,
            project_id UUID NOT NULL,
            golden_dataset_id UUID NOT NULL,
            dataset_id UUID NOT NULL,
            revision_id UUID NOT NULL,
            evaluator_code TEXT NOT NULL,
            anchor_evaluator_version_id UUID NOT NULL,
            release_hash TEXT NOT NULL
        )
        """,
        """
        CREATE TABLE push_quality_golden_dataset_readiness_assessments (
            id UUID PRIMARY KEY,
            project_id UUID NOT NULL,
            golden_dataset_id UUID NOT NULL,
            evaluator_code TEXT NOT NULL,
            assessment_hash TEXT NOT NULL,
            status TEXT NOT NULL,
            assessment_sequence BIGINT NOT NULL
        )
        """,
        """
        CREATE TABLE push_quality_dataset_test_runs (
            id UUID PRIMARY KEY,
            project_id UUID NOT NULL,
            dataset_id UUID NOT NULL,
            dataset_revision_id UUID NOT NULL,
            profile_publication_id UUID NOT NULL,
            run_plan JSONB NOT NULL,
            purpose TEXT NOT NULL,
            status TEXT NOT NULL,
            item_count INTEGER NOT NULL,
            completed_item_count INTEGER NOT NULL,
            failed_item_count INTEGER NOT NULL,
            metrics JSONB NOT NULL
        )
        """,
        """
        CREATE TABLE push_quality_dataset_test_run_bindings (
            run_id UUID NOT NULL,
            project_id UUID NOT NULL,
            dataset_id UUID NOT NULL,
            dataset_revision_id UUID NOT NULL,
            evaluator_code TEXT NOT NULL,
            evaluator_version_id UUID NOT NULL
        )
        """,
        """
        CREATE TABLE push_quality_golden_native_controls (
            id UUID PRIMARY KEY,
            run_id UUID NOT NULL,
            golden_dataset_id UUID NOT NULL,
            candidate_id UUID NOT NULL,
            dataset_id UUID NOT NULL,
            revision_id UUID NOT NULL,
            test_run_id UUID NOT NULL,
            required_count INTEGER NOT NULL,
            state TEXT NOT NULL
        )
        """,
        """
        CREATE TABLE push_quality_golden_control_isolation_receipts (
            id UUID PRIMARY KEY,
            candidate_id UUID NOT NULL,
            project_id UUID NOT NULL,
            golden_dataset_id UUID NOT NULL,
            evaluator_code TEXT NOT NULL,
            anchor_evaluator_version_id UUID NOT NULL,
            control_dataset_id UUID NOT NULL,
            control_revision_id UUID NOT NULL,
            control_content_hash TEXT NOT NULL,
            item_count INTEGER NOT NULL,
            binding_canonical_json TEXT NOT NULL,
            binding_hash TEXT NOT NULL,
            evidence_canonical_json TEXT NOT NULL,
            evidence_hash TEXT NOT NULL,
            reference_scope_hash TEXT NOT NULL,
            request_hash TEXT NOT NULL,
            audited_by TEXT NOT NULL,
            audited_at TIMESTAMPTZ NOT NULL
        )
        """,
        """
        CREATE TABLE push_quality_golden_working_successors (
            id UUID PRIMARY KEY,
            project_id UUID NOT NULL,
            program_id UUID NOT NULL,
            golden_dataset_id UUID NOT NULL,
            dataset_revision_id UUID NOT NULL,
            evaluator_code TEXT NOT NULL,
            evaluator_version_id UUID NOT NULL,
            profile_publication_id UUID NOT NULL,
            candidate_hash TEXT NOT NULL,
            state TEXT NOT NULL,
            control_dataset_id UUID,
            control_revision_id UUID,
            control_run_id UUID,
            isolation_evidence_hash TEXT,
            failure_code TEXT,
            native_control_id UUID NOT NULL UNIQUE,
            native_readiness_assessment_id UUID NOT NULL,
            candidate_dataset_id UUID NOT NULL,
            revision BIGINT NOT NULL DEFAULT 1,
            created_at TIMESTAMPTZ NOT NULL,
            updated_at TIMESTAMPTZ NOT NULL
        )
        """,
        """
        CREATE TABLE push_quality_golden_working_control_isolation_receipts (
            id UUID PRIMARY KEY,
            successor_id UUID NOT NULL UNIQUE,
            project_id UUID NOT NULL,
            golden_dataset_id UUID NOT NULL,
            evaluator_code TEXT NOT NULL,
            evaluator_version_id UUID NOT NULL,
            profile_publication_id UUID NOT NULL,
            control_dataset_id UUID NOT NULL,
            control_revision_id UUID NOT NULL,
            control_content_sha256 TEXT NOT NULL,
            item_count INTEGER NOT NULL,
            binding_canonical_json TEXT NOT NULL,
            binding_hash TEXT NOT NULL,
            evidence_canonical_json TEXT NOT NULL,
            evidence_hash TEXT NOT NULL,
            reference_scope_hash TEXT NOT NULL,
            request_hash TEXT NOT NULL,
            audited_by TEXT NOT NULL,
            audited_at TIMESTAMPTZ NOT NULL
        )
        """,
        """
        CREATE TABLE push_quality_golden_working_release_receipts (
            id UUID PRIMARY KEY,
            successor_id UUID NOT NULL
        )
        """
    };

    private record Fixture(
        UUID projectId,
        UUID programId,
        UUID goldenDatasetId,
        UUID candidateDatasetId,
        UUID candidateRevisionId,
        UUID controlDatasetId,
        UUID controlRevisionId,
        UUID profilePublicationId,
        UUID pipelineRunId,
        UUID testRunId,
        UUID candidateId,
        UUID controlId,
        UUID assessmentId,
        String runStatus,
        int itemCount,
        int completedItemCount,
        int failedItemCount,
        String metrics,
        String runPlan,
        Work work,
        Control control
    ) { }
}
