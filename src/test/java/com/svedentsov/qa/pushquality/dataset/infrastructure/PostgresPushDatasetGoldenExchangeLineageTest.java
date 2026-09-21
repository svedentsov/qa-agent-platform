package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.GoldenEvaluatorTraceBinding;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushDatasetGoldenExchangeLineageTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine");
    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID DATASET_ID = UUID.randomUUID();
    private static final UUID TEST_RUN_ID = UUID.randomUUID();
    private static final UUID REVISION_ID = UUID.randomUUID();
    private static final UUID ITEM_ID = UUID.randomUUID();
    private static final UUID OPERATIONAL_RUN_ID = UUID.randomUUID();
    private static final UUID ROW_ID = UUID.randomUUID();
    private static final UUID ROW_EVALUATION_ID = UUID.randomUUID();
    private static final UUID EVALUATOR_VERSION_ID = UUID.randomUUID();
    private static final UUID FIRST_ATTEMPT_ID = UUID.randomUUID();
    private static final UUID SECOND_ATTEMPT_ID = UUID.randomUUID();
    private static final UUID FIRST_BATCH_ID = UUID.randomUUID();
    private static final UUID SECOND_BATCH_ID = UUID.randomUUID();
    private static DatabaseClient database;
    private static PostgresPushDatasetTestRunRepository repository;

    @BeforeAll
    static void startDatabase() throws Exception {
        POSTGRES.start();
        try (var connection = POSTGRES.createConnection("");
             var sql = connection.createStatement()) {
            sql.execute("""
                CREATE TABLE push_quality_golden_datasets(
                    id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    evaluator_code TEXT NOT NULL,
                    anchor_evaluator_version_id UUID NOT NULL,
                    anchor_evaluator_version_number INTEGER NOT NULL
                );
                CREATE TABLE push_quality_dataset_test_runs(
                    id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    dataset_id UUID NOT NULL, dataset_revision_id UUID NOT NULL,
                    operational_run_id UUID NOT NULL, run_plan JSONB NOT NULL,
                    purpose TEXT NOT NULL
                );
                CREATE TABLE push_evaluation_runs(
                    id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    deleted_at TIMESTAMPTZ, dataset_test_run_id UUID,
                    evaluator_test_run_id UUID
                );
                CREATE TABLE push_quality_dataset_test_run_bindings(
                    run_id UUID NOT NULL, project_id UUID NOT NULL,
                    dataset_id UUID NOT NULL, dataset_revision_id UUID NOT NULL,
                    evaluator_code TEXT NOT NULL, evaluator_version_id UUID NOT NULL,
                    evaluator_version_number INTEGER NOT NULL
                );
                CREATE TABLE push_quality_dataset_test_run_items(
                    run_id UUID NOT NULL, project_id UUID NOT NULL,
                    dataset_id UUID NOT NULL, dataset_revision_id UUID NOT NULL,
                    revision_item_id UUID NOT NULL, ordinal INTEGER NOT NULL
                );
                CREATE TABLE push_evaluation_rows(
                    id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    run_id UUID NOT NULL, row_number INTEGER NOT NULL,
                    initial_row_evaluation_id UUID NOT NULL
                );
                CREATE TABLE push_row_evaluations(
                    id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    source_run_id UUID NOT NULL, source_row_id UUID NOT NULL,
                    contributes_to_batch_verdict BOOLEAN NOT NULL
                );
                CREATE TABLE push_evaluator_template_versions(
                    id UUID PRIMARY KEY, evaluator_code TEXT NOT NULL,
                    version_number INTEGER NOT NULL
                );
                CREATE TABLE push_evaluator_quality_attempt_members(
                    project_id UUID NOT NULL, run_id UUID NOT NULL,
                    attempt_id UUID NOT NULL, evaluator_version_id UUID NOT NULL
                );
                CREATE TABLE push_semantic_stage_attempts(
                    id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    run_id UUID NOT NULL, semantic_batch_id UUID NOT NULL,
                    row_evaluation_id UUID NOT NULL, semantic_task_type TEXT NOT NULL,
                    attempt_number INTEGER NOT NULL, semantic_execution_id UUID NOT NULL
                );
                CREATE TABLE push_evaluator_quality_attempt_subjects(
                    project_id UUID NOT NULL, run_id UUID NOT NULL,
                    attempt_id UUID NOT NULL, semantic_batch_id UUID NOT NULL,
                    subjects_json JSONB NOT NULL
                );
                """);
        }
        var factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName()
        );
        database = DatabaseClient.create(factory);
        repository = new PostgresPushDatasetTestRunRepository(
            database,
            new ObjectMapper().findAndRegisterModules(),
            new R2dbcTransactionManager(factory)
        );
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @BeforeEach
    void seedExactDatasetBoundary() {
        database.sql("""
            TRUNCATE push_quality_golden_datasets,
                push_quality_dataset_test_runs,
                push_evaluation_runs,
                push_quality_dataset_test_run_bindings,
                push_quality_dataset_test_run_items,
                push_evaluation_rows,
                push_row_evaluations,
                push_evaluator_template_versions,
                push_evaluator_quality_attempt_members,
                push_semantic_stage_attempts,
                push_evaluator_quality_attempt_subjects
            """).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_quality_golden_datasets(
                id, project_id, evaluator_code,
                anchor_evaluator_version_id, anchor_evaluator_version_number
            ) VALUES (:dataset, :project, 'TEST_EVALUATOR', :version, 1)
            """)
            .bind("dataset", DATASET_ID)
            .bind("project", PROJECT_ID)
            .bind("version", EVALUATOR_VERSION_ID)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_quality_dataset_test_runs(
                id, project_id, dataset_id, dataset_revision_id,
                operational_run_id, run_plan, purpose
            ) VALUES (:testRun, :project, :dataset, :revision, :operational,
                :plan, 'CALIBRATION')
            """)
            .bind("testRun", TEST_RUN_ID)
            .bind("project", PROJECT_ID)
            .bind("dataset", DATASET_ID)
            .bind("revision", REVISION_ID)
            .bind("operational", OPERATIONAL_RUN_ID)
            .bind("plan", Json.of(
                "{\"launchPurpose\":\"GOLDEN_WORKING_EVALUATION\"}"
            ))
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_evaluation_runs(
                id, project_id, dataset_test_run_id, evaluator_test_run_id
            ) VALUES (:operational, :project, :testRun, NULL)
            """)
            .bind("operational", OPERATIONAL_RUN_ID)
            .bind("project", PROJECT_ID)
            .bind("testRun", TEST_RUN_ID)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_quality_dataset_test_run_bindings(
                run_id, project_id, dataset_id, dataset_revision_id,
                evaluator_code, evaluator_version_id, evaluator_version_number
            ) VALUES (:testRun, :project, :dataset, :revision,
                'TEST_EVALUATOR', :version, 1)
            """)
            .bind("testRun", TEST_RUN_ID)
            .bind("project", PROJECT_ID)
            .bind("dataset", DATASET_ID)
            .bind("revision", REVISION_ID)
            .bind("version", EVALUATOR_VERSION_ID)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_quality_dataset_test_run_items(
                run_id, project_id, dataset_id, dataset_revision_id,
                revision_item_id, ordinal
            ) VALUES (:testRun, :project, :dataset, :revision, :item, 1)
            """)
            .bind("testRun", TEST_RUN_ID)
            .bind("project", PROJECT_ID)
            .bind("dataset", DATASET_ID)
            .bind("revision", REVISION_ID)
            .bind("item", ITEM_ID)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_evaluation_rows(
                id, project_id, run_id, row_number, initial_row_evaluation_id
            ) VALUES (:row, :project, :operational, 1, :evaluation)
            """)
            .bind("row", ROW_ID)
            .bind("project", PROJECT_ID)
            .bind("operational", OPERATIONAL_RUN_ID)
            .bind("evaluation", ROW_EVALUATION_ID)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_row_evaluations(
                id, project_id, source_run_id, source_row_id,
                contributes_to_batch_verdict
            ) VALUES (:evaluation, :project, :operational, :row, TRUE)
            """)
            .bind("evaluation", ROW_EVALUATION_ID)
            .bind("project", PROJECT_ID)
            .bind("operational", OPERATIONAL_RUN_ID)
            .bind("row", ROW_ID)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_evaluator_template_versions(
                id, evaluator_code, version_number
            ) VALUES (:version, 'TEST_EVALUATOR', 1)
            """)
            .bind("version", EVALUATOR_VERSION_ID)
            .fetch().rowsUpdated().block(TIMEOUT);
    }

    @Test
    void selectsMaxAttemptWithoutRequiringPersistedEvaluatorResult() {
        insertAttempt(FIRST_ATTEMPT_ID, FIRST_BATCH_ID, 1);
        insertAttempt(SECOND_ATTEMPT_ID, SECOND_BATCH_ID, 2);

        GoldenEvaluatorTraceBinding binding = findBinding();
        assertThat(binding).isNotNull();
        assertThat(binding.stageAttemptId()).isEqualTo(SECOND_ATTEMPT_ID);
        assertThat(binding.operationalRowId()).isEqualTo(ROW_ID);
        assertThat(binding.rowEvaluationId()).isEqualTo(ROW_EVALUATION_ID);
    }

    @Test
    void requiresDatasetOperationalLinkAndRejectsEvaluatorTestRunBoundary() {
        insertAttempt(FIRST_ATTEMPT_ID, FIRST_BATCH_ID, 1);

        database.sql("""
            UPDATE push_evaluation_runs
               SET dataset_test_run_id = :foreignRun
             WHERE id = :operational
            """)
            .bind("foreignRun", UUID.randomUUID())
            .bind("operational", OPERATIONAL_RUN_ID)
            .fetch().rowsUpdated().block(TIMEOUT);
        assertThat(findBinding()).isNull();

        database.sql("""
            UPDATE push_evaluation_runs
               SET dataset_test_run_id = :testRun,
                   evaluator_test_run_id = :diagnosticRun
             WHERE id = :operational
            """)
            .bind("testRun", TEST_RUN_ID)
            .bind("diagnosticRun", UUID.randomUUID())
            .bind("operational", OPERATIONAL_RUN_ID)
            .fetch().rowsUpdated().block(TIMEOUT);
        assertThat(findBinding()).isNull();
    }

    private void insertAttempt(
        UUID attemptId,
        UUID batchId,
        int attemptNumber
    ) {
        UUID executionId = UUID.randomUUID();
        database.sql("""
            INSERT INTO push_semantic_stage_attempts(
                id, project_id, run_id, semantic_batch_id, row_evaluation_id,
                semantic_task_type, attempt_number, semantic_execution_id
            ) VALUES (:attempt, :project, :operational, :batch, :evaluation,
                'CONFIGURABLE_EVALUATOR_EXECUTE', :number, :execution)
            """)
            .bind("attempt", attemptId)
            .bind("project", PROJECT_ID)
            .bind("operational", OPERATIONAL_RUN_ID)
            .bind("batch", batchId)
            .bind("evaluation", ROW_EVALUATION_ID)
            .bind("number", attemptNumber)
            .bind("execution", executionId)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_evaluator_quality_attempt_members(
                project_id, run_id, attempt_id, evaluator_version_id
            ) VALUES (:project, :operational, :attempt, :version)
            """)
            .bind("project", PROJECT_ID)
            .bind("operational", OPERATIONAL_RUN_ID)
            .bind("attempt", attemptId)
            .bind("version", EVALUATOR_VERSION_ID)
            .fetch().rowsUpdated().block(TIMEOUT);
        String subjects = subjectJson();
        database.sql("""
            INSERT INTO push_evaluator_quality_attempt_subjects(
                project_id, run_id, attempt_id, semantic_batch_id, subjects_json
            ) VALUES (:project, :operational, :attempt, :batch, :subjects)
            """)
            .bind("project", PROJECT_ID)
            .bind("operational", OPERATIONAL_RUN_ID)
            .bind("attempt", attemptId)
            .bind("batch", batchId)
            .bind("subjects", Json.of(subjects))
            .fetch().rowsUpdated().block(TIMEOUT);
    }

    private GoldenEvaluatorTraceBinding findBinding() {
        return repository.findGoldenEvaluatorTraceBinding(
            PROJECT_ID, TEST_RUN_ID, ITEM_ID, "TEST_EVALUATOR"
        ).block(TIMEOUT);
    }

    private String subjectJson() {
        return "[{\"rowId\":\"" + ROW_ID
            + "\",\"rowEvaluationId\":\"" + ROW_EVALUATION_ID
            + "\",\"rowNumber\":1,\"evaluatorCode\":\"TEST_EVALUATOR\""
            + ",\"evaluatorVersionId\":\"" + EVALUATOR_VERSION_ID
            + "\",\"itemRef\":\"item-ref\"}]";
    }
}
