package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.*;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.testcontainers.containers.PostgreSQLContainer;
import java.sql.DriverManager;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

/** Executes the production projection against deliberately divergent initial/latest results. */
@Tag("push-quality-postgres")
class PostgresPushDatasetInitialEvaluationTest {
    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");
    private static PostgresPushDatasetTestRunRepository repository;
    private static com.svedentsov.qa.pushquality.infrastructure.PostgresPushEvaluatorControlSubjectsRepository subjects;
    private static final UUID DATASET = UUID.randomUUID(), REVISION = UUID.randomUUID(), VERSION = UUID.randomUUID(),
        ATTEMPT = UUID.randomUUID(), BATCH = UUID.randomUUID();
    private static final UUID PROJECT = UUID.randomUUID(), RUN = UUID.randomUUID(), TEST = UUID.randomUUID(),
        ROW = UUID.randomUUID(), ITEM = UUID.randomUUID(), INITIAL = UUID.randomUUID(), LATEST = UUID.randomUUID();

    private static void sql(String statement) throws Exception {
        try (var connection = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
             var command = connection.createStatement()) { command.execute(statement); }
    }

    @BeforeAll static void start() throws Exception {
        PG.start();
        sql("""
            CREATE TABLE push_quality_dataset_test_runs(id UUID, project_id UUID, operational_run_id UUID);
            CREATE TABLE push_quality_dataset_test_run_items(run_id UUID, ordinal INTEGER, revision_item_id UUID);
            CREATE TABLE push_evaluation_rows(id UUID, project_id UUID, run_id UUID, row_number INTEGER,
                initial_row_evaluation_id UUID, latest_row_evaluation_id UUID, system_verdict TEXT, semantic_state TEXT);
            CREATE TABLE push_row_evaluations(id UUID, project_id UUID, source_run_id UUID, source_row_id UUID,
                contributes_to_batch_verdict BOOLEAN, system_verdict TEXT, semantic_state TEXT,
                display_metrics_json JSONB, failure_code TEXT, completed_at TIMESTAMPTZ);
            ALTER TABLE push_quality_dataset_test_runs ADD dataset_id UUID, ADD dataset_revision_id UUID;
            ALTER TABLE push_quality_dataset_test_run_items ADD project_id UUID;
            CREATE TABLE push_quality_dataset_test_run_bindings(run_id UUID, project_id UUID, dataset_id UUID,
                dataset_revision_id UUID, evaluator_code TEXT, evaluator_version_id UUID);
            CREATE TABLE push_evaluator_quality_attempt_members(project_id UUID, run_id UUID, attempt_id UUID, evaluator_version_id UUID);
            CREATE TABLE push_semantic_stage_attempts(id UUID, project_id UUID, run_id UUID, semantic_batch_id UUID, status TEXT);
            CREATE TABLE push_evaluator_quality_attempt_subjects(project_id UUID, run_id UUID, attempt_id UUID,
                semantic_batch_id UUID, subjects_json JSONB);
            """);
        var factory = ConnectionFactories.get("r2dbc:postgresql://" + PG.getUsername() + ":" + PG.getPassword()
            + "@" + PG.getHost() + ":" + PG.getMappedPort(5432) + "/" + PG.getDatabaseName());
        repository = new PostgresPushDatasetTestRunRepository(DatabaseClient.create(factory), new ObjectMapper(),
            new R2dbcTransactionManager(factory));
        subjects = new com.svedentsov.qa.pushquality.infrastructure.PostgresPushEvaluatorControlSubjectsRepository(DatabaseClient.create(factory));
    }

    @AfterAll static void stop() { PG.stop(); }

    @BeforeEach void fixtures() throws Exception {
        sql("TRUNCATE push_quality_dataset_test_runs, push_quality_dataset_test_run_items, push_evaluation_rows, push_row_evaluations, push_quality_dataset_test_run_bindings, push_evaluator_quality_attempt_members, push_semantic_stage_attempts, push_evaluator_quality_attempt_subjects");
        sql("INSERT INTO push_quality_dataset_test_runs VALUES ('" + TEST + "','" + PROJECT + "','" + RUN + "','" + DATASET + "','" + REVISION + "')");
        sql("INSERT INTO push_quality_dataset_test_run_items VALUES ('" + TEST + "',1,'" + ITEM + "','" + PROJECT + "')");
        sql("INSERT INTO push_quality_dataset_test_run_bindings VALUES ('" + TEST + "','" + PROJECT + "','" + DATASET + "','" + REVISION + "','TEST_EVALUATOR','" + VERSION + "')");
        sql("INSERT INTO push_evaluation_rows VALUES ('" + ROW + "','" + PROJECT + "','" + RUN + "',1,'"
            + INITIAL + "','" + LATEST + "','BLOCK','FAILED')");
        sql("INSERT INTO push_row_evaluations VALUES ('" + INITIAL + "','" + PROJECT + "','" + RUN + "','" + ROW
            + "',true,'PASS','COMPLETED','{}',NULL,'2026-09-07T10:00:00Z'), ('" + LATEST + "','" + PROJECT
            + "','" + RUN + "','" + ROW + "',false,'BLOCK','FAILED','{}','LATER_FAILURE','2026-09-07T11:00:00Z')");
    }

    private void attempt(UUID evaluationId) throws Exception {
        sql("INSERT INTO push_semantic_stage_attempts VALUES ('" + ATTEMPT + "','" + PROJECT + "','" + RUN + "','" + BATCH + "','COMPLETED')");
        sql("INSERT INTO push_evaluator_quality_attempt_members VALUES ('" + PROJECT + "','" + RUN + "','" + ATTEMPT + "','" + VERSION + "')");
        String subject = "[{\"evaluatorCode\":\"TEST_EVALUATOR\",\"evaluatorVersionId\":\"" + VERSION
            + "\",\"itemRef\":\"exact-private-item\",\"rowId\":\"" + ROW + "\",\"rowEvaluationId\":\"" + evaluationId + "\"}]";
        sql("INSERT INTO push_evaluator_quality_attempt_subjects VALUES ('" + PROJECT + "','" + RUN + "','" + ATTEMPT + "','" + BATCH + "','" + subject + "')");
    }

    @Test void enumeratesExactSubjectsWithoutAnyExchangeTable() throws Exception {
        attempt(INITIAL);
        assertThat(subjects.subjects(PROJECT, TEST, VERSION).collectList().block()).singleElement().satisfies(item -> {
            assertThat(item.itemId()).isEqualTo(ITEM);
            assertThat(item.rowEvaluationId()).isEqualTo(INITIAL);
            assertThat(item.attemptId()).isEqualTo(ATTEMPT);
            assertThat(item.batchId()).isEqualTo(BATCH);
            assertThat(item.itemRef()).isEqualTo("exact-private-item");
            assertThat(item.evaluatorCode()).isEqualTo("TEST_EVALUATOR");
        });
    }

    @Test void missingHistoricalItemRefIsNotInvented() throws Exception {
        attempt(INITIAL);
        sql("UPDATE push_evaluator_quality_attempt_subjects SET subjects_json=jsonb_build_array((subjects_json->0) - 'itemRef')");
        assertThat(subjects.subjects(PROJECT, TEST, VERSION).collectList().block()).singleElement().satisfies(item -> {
            assertThat(item.attemptId()).isEqualTo(ATTEMPT);
            assertThat(item.itemRef()).isNull();
        });
    }

    @Test void conflictingItemRefsAreNotCollapsedByDistinct() throws Exception {
        attempt(INITIAL);
        sql("UPDATE push_evaluator_quality_attempt_subjects SET subjects_json=subjects_json || "
            + "jsonb_build_array(jsonb_set(subjects_json->0,'{itemRef}','\"other-private-item\"'))");
        assertThat(subjects.subjects(PROJECT, TEST, VERSION).collectList().block())
            .extracting(com.svedentsov.qa.pushquality.application.PushEvaluatorControlSubjectsPort.SubjectAttempt::itemRef)
            .containsExactlyInAnyOrder("exact-private-item", "other-private-item");
    }

    @Test void missingAttemptDoesNotRemoveControlItem() {
        assertThat(subjects.subjects(PROJECT, TEST, VERSION).collectList().block()).singleElement().satisfies(item -> {
            assertThat(item.itemId()).isEqualTo(ITEM);
            assertThat(item.rowEvaluationId()).isEqualTo(INITIAL);
            assertThat(item.attemptId()).isNull();
            assertThat(item.itemRef()).isNull();
        });
    }

    private String completedOutput(UUID version) {
        return "{\"evaluatorCode\":\"TEST_EVALUATOR\",\"evaluatorVersionId\":\"" + version
            + "\",\"status\":\"COMPLETED\"}";
    }

    private void outputs(UUID evaluation, String outputs) throws Exception {
        sql("UPDATE push_row_evaluations SET display_metrics_json='{\"evaluatorResults\":" + outputs
            + "}'::jsonb WHERE id='" + evaluation + "'");
    }

    private boolean completedResult() {
        return subjects.subjects(PROJECT, TEST, VERSION).single().block().exactResultCompleted();
    }

    @Test void exactInitialResultIsObservedEvenWithoutPhysicalAttempt() throws Exception {
        outputs(INITIAL, "[" + completedOutput(VERSION) + "]");
        assertThat(completedResult()).isTrue();
        outputs(LATEST, "[" + completedOutput(VERSION) + "]");
        outputs(INITIAL, "[]");
        assertThat(completedResult()).isFalse();
    }

    @Test void malformedAmbiguousFailedAndForeignOutputsCannotCountAsCompletedControl() throws Exception {
        for (String outputs : java.util.List.of("null", "{}", "[]", "[" + completedOutput(UUID.randomUUID()) + "]",
            "[" + completedOutput(VERSION).replace("TEST_EVALUATOR", "OTHER_EVALUATOR") + "]",
            "[" + completedOutput(VERSION).replace("COMPLETED", "FAILED") + "]",
            "[" + completedOutput(VERSION).replace("COMPLETED", "ABSTAINED") + "]",
            "[" + completedOutput(VERSION) + "," + completedOutput(VERSION) + "]")) {
            outputs(INITIAL, outputs);
            assertThat(completedResult()).as(outputs).isFalse();
        }
    }

    @Test void unfinishedOrFailedInitialEvaluationCannotSupplyCompletedControlResult() throws Exception {
        outputs(INITIAL, "[" + completedOutput(VERSION) + "]");
        sql("UPDATE push_row_evaluations SET failure_code='FAILED' WHERE id='" + INITIAL + "'");
        assertThat(completedResult()).isFalse();
        sql("UPDATE push_row_evaluations SET failure_code=NULL, completed_at=NULL WHERE id='" + INITIAL + "'");
        assertThat(completedResult()).isFalse();
    }

    @Test void laterEvaluationAttemptDoesNotCountAsControlCoverage() throws Exception {
        attempt(LATEST);
        assertThat(subjects.subjects(PROJECT, TEST, VERSION).collectList().block()).singleElement()
            .satisfies(item -> assertThat(item.attemptId()).isNull());
    }

    @Test void controlLookupRequiresExactProjectRunAndVersion() {
        assertThat(subjects.subjects(UUID.randomUUID(), TEST, VERSION).collectList().block()).isEmpty();
        assertThat(subjects.subjects(PROJECT, UUID.randomUUID(), VERSION).collectList().block()).isEmpty();
        assertThat(subjects.subjects(PROJECT, TEST, UUID.randomUUID()).collectList().block()).isEmpty();
    }

    @Test void subjectIdentityAndManifestBatchMustMatch() throws Exception {
        for (String assignment : java.util.List.of(
            "semantic_batch_id='" + UUID.randomUUID() + "'",
            "subjects_json=jsonb_set(subjects_json,'{0,evaluatorVersionId}','\"" + UUID.randomUUID() + "\"')",
            "subjects_json=jsonb_set(subjects_json,'{0,evaluatorCode}','\"OTHER_EVALUATOR\"')",
            "subjects_json=jsonb_set(subjects_json,'{0,rowId}','\"" + UUID.randomUUID() + "\"')")) {
            fixtures();
            attempt(INITIAL);
            sql("UPDATE push_evaluator_quality_attempt_subjects SET " + assignment);
            assertThat(subjects.subjects(PROJECT, TEST, VERSION).collectList().block()).singleElement()
                .satisfies(item -> assertThat(item.attemptId()).isNull());
        }
    }

    @Test void laterReevaluationCannotReplaceInitialControlResult() {
        assertThat(repository.loadOperationalItems(RUN).collectList().block()).singleElement().satisfies(item -> {
            assertThat(item.itemId()).isEqualTo(ITEM);
            assertThat(item.systemVerdict()).isEqualTo("PASS");
            assertThat(item.semanticState()).isEqualTo("COMPLETED");
            assertThat(item.failureCode()).isNull();
            assertThat(item.completedAt()).isEqualTo(java.time.Instant.parse("2026-09-07T10:00:00Z"));
        });
    }

    @Test void missingInitialDoesNotFallBackToLatest() throws Exception {
        sql("UPDATE push_evaluation_rows SET initial_row_evaluation_id=NULL");
        assertUnavailable();
    }

    @Test void initialMustBelongToExactSourceScopeAndBatch() throws Exception {
        for (String assignment : java.util.List.of("project_id='" + UUID.randomUUID() + "'",
            "source_run_id='" + UUID.randomUUID() + "'", "source_row_id='" + UUID.randomUUID() + "'",
            "contributes_to_batch_verdict=false")) {
            fixtures();
            sql("UPDATE push_row_evaluations SET " + assignment + " WHERE id='" + INITIAL + "'");
            assertUnavailable();
        }
    }

    @Test void foreignSourceRowCannotSupplyControlResult() throws Exception {
        sql("UPDATE push_evaluation_rows SET project_id='" + UUID.randomUUID() + "'");
        assertUnavailable();
    }

    private void assertUnavailable() {
        assertThat(repository.loadOperationalItems(RUN).collectList().block()).singleElement().satisfies(item -> {
            assertThat(item.systemVerdict()).isNull();
            assertThat(item.semanticState()).isEqualTo("FAILED");
            assertThat(item.completedAt()).isNull();
            assertThat(item.evaluators()).isEmpty();
        });
    }
}
