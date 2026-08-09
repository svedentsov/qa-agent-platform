package com.svedentsov.qa.pushquality.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PushSemanticScopeIntegrityPostgresTest {

    private static final String PROJECT_ID =
            "11000000-0000-0000-0000-000000000001";
    private static final String OTHER_PROJECT_ID =
            "11000000-0000-0000-0000-000000000002";
    private static final String RUN_ID =
            "22000000-0000-0000-0000-000000000001";
    private static final String OTHER_RUN_ID =
            "22000000-0000-0000-0000-000000000002";
    private static final String FOREIGN_RUN_ID =
            "22000000-0000-0000-0000-000000000003";
    private static final String CONTENT_ID =
            "33000000-0000-0000-0000-000000000001";
    private static final String ROW_ID =
            "44000000-0000-0000-0000-000000000001";
    private static final String EVALUATION_ID =
            "55000000-0000-0000-0000-000000000001";
    private static final String SOURCE_BATCH_ID =
            "66000000-0000-0000-0000-000000000001";
    private static final String VERIFY_BATCH_ID =
            "66000000-0000-0000-0000-000000000002";
    private static final String THIRD_BATCH_ID =
            "66000000-0000-0000-0000-000000000003";
    private static final String SOURCE_ATTEMPT_ID =
            "77000000-0000-0000-0000-000000000001";
    private static final String VERIFY_ATTEMPT_ID =
            "77000000-0000-0000-0000-000000000002";
    private static final String SOURCE_EXECUTION_ID =
            "88000000-0000-0000-0000-000000000001";
    private static final String VERIFY_EXECUTION_ID =
            "88000000-0000-0000-0000-000000000002";
    private static final String SOURCE_RESULT_ID =
            "99000000-0000-0000-0000-000000000001";
    private static final String VERIFY_RESULT_ID =
            "99000000-0000-0000-0000-000000000002";
    private static final String SOURCE_ARTIFACT_ID =
            "aa000000-0000-0000-0000-000000000001";
    private static final String VERIFY_ARTIFACT_ID =
            "aa000000-0000-0000-0000-000000000002";
    private static final String SOURCE_RESULT_ARTIFACT_ID =
            "bb000000-0000-0000-0000-000000000001";
    private static final String VERIFY_RESULT_ARTIFACT_ID =
            "bb000000-0000-0000-0000-000000000002";

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("qa_push_semantic_scope")
                    .withUsername("qa")
                    .withPassword("qa");

    private static Duration representativeMigrationDuration;
    private static Duration maximumWriterBlockDuration;

    @BeforeAll
    static void migrateLegacySemanticData() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            createBaseline(statement);
        }

        Flyway throughV505 = flyway("505");
        throughV505.baseline();
        PushQualityMigrationTestSupport.migrateAllPending(throughV505);

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            insertLegacyScopeFixture(statement, true);
        }

        Flyway throughV509 = flyway("509");
        WriterProbe writerProbe = startWriterProbe();
        long startedAt = System.nanoTime();
        try {
            PushQualityMigrationTestSupport.migrateAllPending(throughV509);
        } finally {
            representativeMigrationDuration = Duration.ofNanos(
                    System.nanoTime() - startedAt
            );
            writerProbe.close();
        }
        if (writerProbe.failure().get() != null) {
            throw new AssertionError(
                    "concurrent migration writer failed",
                    writerProbe.failure().get()
            );
        }
        maximumWriterBlockDuration = Duration.ofNanos(
                writerProbe.maximumLatencyNanos().get()
        );
        System.out.printf(
                "REF06_MIGRATION_DURATION_MS=%d%n",
                representativeMigrationDuration.toMillis()
        );
        System.out.printf(
                "REF06_MAX_WRITER_BLOCK_MS=%d%n",
                maximumWriterBlockDuration.toMillis()
        );
        throughV509.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(throughV509);
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void cleanLegacyUpgradeBackfillsValidatesAndUsesCompositeIndexes()
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(text(statement, """
                    SELECT project_id::text || ':' || run_id::text
                      FROM push_semantic_stage_attempts
                     WHERE id = '%s'
                    """.formatted(SOURCE_ATTEMPT_ID)))
                    .isEqualTo(PROJECT_ID + ":" + RUN_ID);

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_constraint
                     WHERE conname LIKE '%%_ref06'
                       AND NOT convalidated
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_constraint
                     WHERE conname LIKE '%%_ref06'
                    """)).isEqualTo(16L);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_constraint
                     WHERE conrelid IN (
                         'push_semantic_batches'::regclass,
                         'push_semantic_stage_attempts'::regclass,
                         'push_semantic_stage_results'::regclass,
                         'push_semantic_finding_lineage'::regclass
                     )
                       AND contype = 'f'
                       AND conname NOT LIKE '%%_ref06'
                       AND confrelid <> 'test_case_projects'::regclass
                    """)).isZero();

            statement.execute("SET enable_seqscan = off");
            assertThat(explain(statement, """
                    SELECT id
                      FROM push_semantic_stage_attempts
                     WHERE project_id = '%s'
                       AND run_id = '%s'
                       AND semantic_batch_id = '%s'
                       AND semantic_execution_id = '%s'
                       AND semantic_task_type = 'CLAIM_EXTRACT'
                    """.formatted(
                    PROJECT_ID,
                    RUN_ID,
                    SOURCE_BATCH_ID,
                    SOURCE_EXECUTION_ID
            ))).contains("uq_push_semantic_attempts_contract_ref06");
            assertThat(explain(statement, """
                    SELECT id
                      FROM push_semantic_stage_results
                     WHERE project_id = '%s'
                       AND run_id = '%s'
                       AND semantic_batch_id = '%s'
                    """.formatted(
                    PROJECT_ID,
                    RUN_ID,
                    SOURCE_BATCH_ID
            ))).contains("uq_push_semantic_results_scope_identity_ref06");
        }

        assertThat(representativeMigrationDuration)
                .as("V506-V509 total time upper-bounds the lock window "
                        + "for 10,001 legacy rows")
                .isLessThan(Duration.ofSeconds(10));
        assertThat(maximumWriterBlockDuration)
                .as("a valid row writer must stay within the 2 second "
                        + "REF-06 migration lock-window SLO")
                .isLessThan(Duration.ofSeconds(2));
    }

    @Test
    void databaseRejectsCrossTenantRunBatchAttemptResultAndLocator()
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            insertAdditionalRuns(statement);

            assertRejected(statement, batchSql(
                    "66000000-0000-0000-0000-000000000010",
                    OTHER_PROJECT_ID,
                    RUN_ID,
                    "aa000000-0000-0000-0000-000000000010",
                    "CLAIM_EXTRACT",
                    "1",
                    "2"
            ), "project/run scope is invalid");

            assertRejected(statement, batchSqlWithLocator(
                    "66000000-0000-0000-0000-000000000011",
                    PROJECT_ID,
                    RUN_ID,
                    "aa000000-0000-0000-0000-000000000011",
                    "CLAIM_EXTRACT",
                    "3",
                    "4",
                    "pushquality://projects/" + OTHER_PROJECT_ID
                            + "/runs/" + RUN_ID
                            + "/semantic/batches/"
                            + "aa000000-0000-0000-0000-000000000011"
            ), "chk_push_batch_exact_locator_ref06");

            assertRejected(statement, attemptSql(
                    "77000000-0000-0000-0000-000000000010",
                    "66000000-0000-0000-0000-000000000099",
                    EVALUATION_ID,
                    SOURCE_EXECUTION_ID,
                    "CLAIM_EXTRACT",
                    "NULL",
                    3
            ), "parent is missing");

            String crossRunBatch =
                    "66000000-0000-0000-0000-000000000012";
            statement.executeUpdate(batchSql(
                    crossRunBatch,
                    PROJECT_ID,
                    OTHER_RUN_ID,
                    "aa000000-0000-0000-0000-000000000012",
                    "CLAIM_EXTRACT",
                    "5",
                    "6"
            ));
            assertRejected(statement, attemptSql(
                    "77000000-0000-0000-0000-000000000011",
                    crossRunBatch,
                    EVALUATION_ID,
                    SOURCE_EXECUTION_ID,
                    "CLAIM_EXTRACT",
                    "NULL",
                    4
            ), "parents have different scope");

            String resultAttempt =
                    "77000000-0000-0000-0000-000000000012";
            String resultExecution =
                    "88000000-0000-0000-0000-000000000012";
            statement.executeUpdate(attemptSql(
                    resultAttempt,
                    SOURCE_BATCH_ID,
                    EVALUATION_ID,
                    resultExecution,
                    "CLAIM_EXTRACT",
                    "NULL",
                    5
            ));

            assertRejected(statement, resultSql(
                    "99000000-0000-0000-0000-000000000012",
                    PROJECT_ID,
                    OTHER_RUN_ID,
                    SOURCE_BATCH_ID,
                    resultExecution,
                    resultAttempt,
                    "CLAIM_EXTRACT",
                    "a",
                    "bb000000-0000-0000-0000-000000000012",
                    "pushquality://projects/" + PROJECT_ID
                            + "/runs/" + OTHER_RUN_ID
                            + "/semantic/results/"
                            + "bb000000-0000-0000-0000-000000000012"
            ), "fk_push_result_batch_contract_ref06");

            assertRejected(statement, resultSql(
                    "99000000-0000-0000-0000-000000000013",
                    PROJECT_ID,
                    RUN_ID,
                    SOURCE_BATCH_ID,
                    resultExecution,
                    resultAttempt,
                    "CLAIM_EXTRACT",
                    "a",
                    "bb000000-0000-0000-0000-000000000013",
                    "pushquality://projects/" + OTHER_PROJECT_ID
                            + "/runs/" + RUN_ID
                            + "/semantic/results/"
                            + "bb000000-0000-0000-0000-000000000013"
            ), "chk_push_result_exact_locator_ref06");
        }
    }

    @Test
    void lineageRequiresEachBatchToOwnItsStageResult()
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(batchSql(
                    THIRD_BATCH_ID,
                    PROJECT_ID,
                    RUN_ID,
                    "aa000000-0000-0000-0000-000000000003",
                    "CLAIM_EXTRACT",
                    "7",
                    "8"
            ));
            String findingId =
                    "cc000000-0000-0000-0000-000000000001";
            statement.executeUpdate(findingSql(findingId));

            assertRejected(statement, """
                    INSERT INTO push_semantic_finding_lineage (
                        finding_id, project_id, run_id, row_id,
                        row_evaluation_id, source_semantic_batch_id,
                        verification_semantic_batch_id,
                        source_stage_result_id,
                        verification_stage_result_id,
                        candidate_ref, config_fingerprint,
                        evidence_validator_version, reducer_version,
                        finding_fingerprint, created_at
                    ) VALUES (
                        '%s', '%s', '%s', '%s', '%s',
                        '%s', '%s', '%s', '%s', 'candidate-1',
                        repeat('a', 64), 'validator-v1', 'reducer-v1',
                        repeat('f', 64), clock_timestamp()
                    )
                    """.formatted(
                    findingId,
                    PROJECT_ID,
                    RUN_ID,
                    ROW_ID,
                    EVALUATION_ID,
                    THIRD_BATCH_ID,
                    VERIFY_BATCH_ID,
                    SOURCE_RESULT_ID,
                    VERIFY_RESULT_ID
            ), "fk_push_lineage_source_result_ref06");
        }
    }

    @Test
    void legacyAuditFailsClosedBeforeConstraintsAreContracted()
            throws SQLException {
        String database = "qa_push_semantic_scope_invalid";
        try (Connection admin = POSTGRES.createConnection("");
             Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
        }
        String jdbcUrl = POSTGRES.getJdbcUrl().replace(
                "/" + POSTGRES.getDatabaseName(),
                "/" + database
        );
        try (Connection connection = DriverManager.getConnection(
                jdbcUrl,
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        ); Statement statement = connection.createStatement()) {
            createBaseline(statement);
        }

        Flyway throughV505 = Flyway.configure()
                .dataSource(
                        jdbcUrl,
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                )
                .locations("classpath:db/migration")
                .baselineVersion("466")
                .target("505")
                .load();
        throughV505.baseline();
        PushQualityMigrationTestSupport.migrateAllPending(throughV505);

        try (Connection connection = DriverManager.getConnection(
                jdbcUrl,
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        ); Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_runs (
                        id, project_id, owner_id, preflight_status,
                        status, run_type, total_rows, created_at,
                        uploaded_at, updated_at
                    ) VALUES (
                        '%s', '%s', 'owner', 'READY', 'UPLOADED',
                        'INITIAL', 0, statement_timestamp(),
                        statement_timestamp(), statement_timestamp()
                    )
                    """.formatted(RUN_ID, PROJECT_ID));
            statement.executeUpdate(batchSql(
                    SOURCE_BATCH_ID,
                    OTHER_PROJECT_ID,
                    RUN_ID,
                    SOURCE_ARTIFACT_ID,
                    "CLAIM_EXTRACT",
                    "a",
                    "b"
            ));
        }

        Flyway throughV506 = Flyway.configure()
                .dataSource(
                        jdbcUrl,
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                )
                .locations("classpath:db/migration")
                .baselineVersion("466")
                .target("506")
                .load();

        assertThatThrownBy(throughV506::migrate)
                .hasStackTraceContaining("PCQG_REF06_AUDIT_BATCH_SCOPE");
    }

    private static Flyway flyway(String target) {
        var configuration = Flyway.configure()
                .dataSource(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                )
                .locations("classpath:db/migration")
                .baselineVersion("466");
        if (target != null) {
            configuration.target(target);
        }
        return configuration.load();
    }

    private static WriterProbe startWriterProbe() throws Exception {
        AtomicBoolean running = new AtomicBoolean(true);
        AtomicLong maximumLatencyNanos = new AtomicLong();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger sequence = new AtomicInteger(20_000);
        CountDownLatch started = new CountDownLatch(1);
        Thread thread = Thread.ofPlatform()
                .name("ref06-valid-row-writer")
                .start(() -> {
                    try (Connection connection =
                                 POSTGRES.createConnection("");
                         PreparedStatement statement =
                                 connection.prepareStatement("""
                                         INSERT INTO push_evaluation_rows (
                                             id, project_id, run_id,
                                             row_number, origin_row_id,
                                             user_id_hmac, content_hash,
                                             created_at, updated_at
                                         ) VALUES (
                                             ?, ?, ?, ?, ?, repeat('9', 64),
                                             repeat('1', 64),
                                             statement_timestamp(),
                                             statement_timestamp()
                                         )
                                         """)) {
                        while (running.get()) {
                            UUID rowId = UUID.randomUUID();
                            statement.setObject(1, rowId);
                            statement.setObject(
                                    2,
                                    UUID.fromString(PROJECT_ID)
                            );
                            statement.setObject(
                                    3,
                                    UUID.fromString(RUN_ID)
                            );
                            statement.setInt(4, sequence.incrementAndGet());
                            statement.setObject(5, rowId);
                            long before = System.nanoTime();
                            statement.executeUpdate();
                            maximumLatencyNanos.accumulateAndGet(
                                    System.nanoTime() - before,
                                    Math::max
                            );
                            started.countDown();
                            Thread.sleep(2);
                        }
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    } catch (Throwable throwable) {
                        failure.compareAndSet(null, throwable);
                        started.countDown();
                    }
                });
        if (!started.await(10, TimeUnit.SECONDS)) {
            running.set(false);
            thread.join(10_000);
            throw new IllegalStateException(
                    "REF-06 concurrent writer did not start"
            );
        }
        if (failure.get() != null) {
            running.set(false);
            thread.join(10_000);
            throw new AssertionError(
                    "REF-06 concurrent writer failed to start",
                    failure.get()
            );
        }
        return new WriterProbe(
                running,
                maximumLatencyNanos,
                failure,
                thread
        );
    }

    private static void createBaseline(Statement statement)
            throws SQLException {
        statement.execute("""
                CREATE TABLE test_case_projects (
                    id UUID PRIMARY KEY,
                    name VARCHAR(255) NOT NULL,
                    created_by VARCHAR(255) NOT NULL
                )
                """);
        statement.executeUpdate("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES
                    ('%s', 'Scope project', 'test'),
                    ('%s', 'Other scope project', 'test')
                """.formatted(PROJECT_ID, OTHER_PROJECT_ID));
        PushQualityMigrationPostgresTest.createAuditBaseline(statement);
        PushQualityMigrationTestSupport
                .createChatSourceBindingBaseline(statement);
    }

    private static void insertLegacyScopeFixture(
            Statement statement,
            boolean representativeRows
    ) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, preflight_status,
                    status, run_type, total_rows, created_at, uploaded_at
                ) VALUES (
                    '%s', '%s', 'owner', 'READY', 'UPLOADED',
                    'INITIAL', 10001,
                    clock_timestamp() - interval '1 minute',
                    clock_timestamp() - interval '1 minute'
                )
                """.formatted(RUN_ID, PROJECT_ID));
        statement.executeUpdate("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    encrypted_artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', repeat('1', 64),
                    'pushquality://private/scope-content', 'AVAILABLE',
                    'test', clock_timestamp() - interval '1 minute',
                    clock_timestamp() + interval '1 day'
                )
                """.formatted(CONTENT_ID, PROJECT_ID, ROW_ID));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 1, '%s',
                    repeat('2', 64), repeat('1', 64),
                    clock_timestamp() - interval '1 minute',
                    clock_timestamp() - interval '1 minute'
                )
                """.formatted(ROW_ID, PROJECT_ID, RUN_ID, ROW_ID));
        if (representativeRows) {
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_rows (
                        id, project_id, run_id, row_number, origin_row_id,
                        user_id_hmac, content_hash, created_at, updated_at
                    )
                    SELECT md5('scope-row-' || value)::uuid,
                           '%s', '%s', value,
                           md5('scope-origin-' || value)::uuid,
                           md5('user-' || value) || md5('user-' || value),
                           repeat('1', 64),
                           clock_timestamp() - interval '1 minute',
                           clock_timestamp() - interval '1 minute'
                      FROM generate_series(2, 10001) value
                    """.formatted(PROJECT_ID, RUN_ID));
        }
        statement.executeUpdate("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, semantic_state,
                    profile_version, rule_version,
                    recommendation_policy_version,
                    improvement_plan_json, idempotency_key_hash,
                    created_by, created_at, started_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                    1, 'BATCH_INITIAL', 'EVALUATING', true, 'RUNNING',
                    1, 'rules-v1', 'push-remediation-v1',
                    '{
                      "status":"NOT_APPLICABLE",
                      "reasonCode":"NO_ACTION_REQUIRED",
                      "summary":null,
                      "orderedFindingIds":[],
                      "generatedRewriteAvailable":false,
                      "definitionVersion":"push-remediation-v1"
                    }', repeat('3', 64), 'test',
                    clock_timestamp() - interval '30 seconds',
                    clock_timestamp() - interval '20 seconds'
                )
                """.formatted(
                EVALUATION_ID,
                PROJECT_ID,
                RUN_ID,
                RUN_ID,
                ROW_ID,
                ROW_ID,
                CONTENT_ID
        ));
        statement.executeUpdate(batchSql(
                SOURCE_BATCH_ID,
                PROJECT_ID,
                RUN_ID,
                SOURCE_ARTIFACT_ID,
                "CLAIM_EXTRACT",
                "a",
                "b"
        ));
        statement.executeUpdate(batchSql(
                VERIFY_BATCH_ID,
                PROJECT_ID,
                RUN_ID,
                VERIFY_ARTIFACT_ID,
                "FINDING_VERIFY",
                "c",
                "d"
        ));
        statement.executeUpdate(attemptSql(
                SOURCE_ATTEMPT_ID,
                SOURCE_BATCH_ID,
                EVALUATION_ID,
                SOURCE_EXECUTION_ID,
                "CLAIM_EXTRACT",
                "NULL",
                1
        ));
        statement.executeUpdate(attemptSql(
                VERIFY_ATTEMPT_ID,
                VERIFY_BATCH_ID,
                EVALUATION_ID,
                VERIFY_EXECUTION_ID,
                "FINDING_VERIFY",
                "'candidate-1'",
                1
        ));
        statement.executeUpdate(resultSql(
                SOURCE_RESULT_ID,
                PROJECT_ID,
                RUN_ID,
                SOURCE_BATCH_ID,
                SOURCE_EXECUTION_ID,
                SOURCE_ATTEMPT_ID,
                "CLAIM_EXTRACT",
                "a",
                SOURCE_RESULT_ARTIFACT_ID,
                "pushquality://projects/" + PROJECT_ID
                        + "/runs/" + RUN_ID
                        + "/semantic/results/" + SOURCE_RESULT_ARTIFACT_ID
        ));
        statement.executeUpdate(resultSql(
                VERIFY_RESULT_ID,
                PROJECT_ID,
                RUN_ID,
                VERIFY_BATCH_ID,
                VERIFY_EXECUTION_ID,
                VERIFY_ATTEMPT_ID,
                "FINDING_VERIFY",
                "c",
                VERIFY_RESULT_ARTIFACT_ID,
                "pushquality://projects/" + PROJECT_ID
                        + "/runs/" + RUN_ID
                        + "/semantic/results/" + VERIFY_RESULT_ARTIFACT_ID
        ));
    }

    private static void insertAdditionalRuns(Statement statement)
            throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, preflight_status,
                    status, run_type, total_rows, created_at,
                    uploaded_at, updated_at
                ) VALUES
                    ('%s', '%s', 'owner', 'READY', 'UPLOADED',
                     'INITIAL', 0, statement_timestamp(),
                     statement_timestamp(), statement_timestamp()),
                    ('%s', '%s', 'owner', 'READY', 'UPLOADED',
                     'INITIAL', 0, statement_timestamp(),
                     statement_timestamp(), statement_timestamp())
                ON CONFLICT (id) DO NOTHING
                """.formatted(
                OTHER_RUN_ID,
                PROJECT_ID,
                FOREIGN_RUN_ID,
                OTHER_PROJECT_ID
        ));
    }

    private static String batchSql(
            String batchId,
            String projectId,
            String runId,
            String artifactId,
            String taskType,
            String configCharacter,
            String inputCharacter
    ) {
        return batchSqlWithLocator(
                batchId,
                projectId,
                runId,
                artifactId,
                taskType,
                configCharacter,
                inputCharacter,
                "pushquality://projects/" + projectId
                        + "/runs/" + runId
                        + "/semantic/batches/" + artifactId
        );
    }

    private static String batchSqlWithLocator(
            String batchId,
            String projectId,
            String runId,
            String artifactId,
            String taskType,
            String configCharacter,
            String inputCharacter,
            String locator
    ) {
        return """
                INSERT INTO push_semantic_batches (
                    id, project_id, run_id, evaluation_subject_type,
                    evaluation_subject_id, artifact_id,
                    semantic_task_type, config_fingerprint,
                    task_input_fingerprint, batch_fingerprint,
                    versions_json, expected_references_json,
                    artifact_locator, artifact_plaintext_sha256,
                    artifact_plaintext_bytes, status,
                    retention_deadline, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 'BATCH_RUN', '%s', '%s',
                    '%s', repeat('%s', 64), repeat('%s', 64),
                    md5('%s') || md5('%s'), '{}',
                    '[{"itemKey":"scope"}]', '%s', repeat('e', 64),
                    64, 'READY', clock_timestamp() + interval '1 day',
                    clock_timestamp() - interval '1 minute',
                    clock_timestamp() - interval '1 minute'
                )
                """.formatted(
                batchId,
                projectId,
                runId,
                runId,
                artifactId,
                taskType,
                configCharacter,
                inputCharacter,
                batchId,
                batchId,
                locator
        );
    }

    private static String attemptSql(
            String attemptId,
            String batchId,
            String evaluationId,
            String executionId,
            String taskType,
            String candidateSql,
            int attemptNumber
    ) {
        return """
                INSERT INTO push_semantic_stage_attempts (
                    id, row_evaluation_id, semantic_batch_id,
                    semantic_task_type, candidate_ref, attempt_number,
                    status, model_fingerprint, prompt_version,
                    rubric_version, output_schema_version,
                    calibration_profile_version, semantic_execution_id,
                    input_fingerprint, started_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', %s, %d, 'RUNNING',
                    repeat('4', 64), 'prompt-v1', 'rubric-v1',
                    'schema-v1', 'calibration-v1', '%s',
                    repeat('5', 64), clock_timestamp()
                )
                """.formatted(
                attemptId,
                evaluationId,
                batchId,
                taskType,
                candidateSql,
                attemptNumber,
                executionId
        );
    }

    private static String resultSql(
            String resultId,
            String projectId,
            String runId,
            String batchId,
            String executionId,
            String attemptId,
            String taskType,
            String configCharacter,
            String artifactId,
            String locator
    ) {
        return """
                INSERT INTO push_semantic_stage_results (
                    id, project_id, run_id, semantic_batch_id,
                    semantic_execution_id, stage_attempt_id,
                    semantic_task_type, config_fingerprint,
                    output_schema_version, output_fingerprint,
                    result_count, artifact_id, artifact_locator,
                    artifact_plaintext_sha256,
                    artifact_plaintext_bytes, created_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                    repeat('%s', 64), 'schema-v1', repeat('6', 64),
                    1, '%s', '%s', repeat('7', 64), 64,
                    clock_timestamp()
                )
                """.formatted(
                resultId,
                projectId,
                runId,
                batchId,
                executionId,
                attemptId,
                taskType,
                configCharacter,
                artifactId,
                locator
        );
    }

    private static String findingSql(String findingId) {
        return """
                INSERT INTO push_evaluation_findings (
                    id, project_id, run_id, row_id, row_evaluation_id,
                    rule_code, severity, verification_status,
                    calibration_status, calibrated_reliability,
                    calibration_profile_version, evidence, details_json,
                    source, rule_version, remediation_status,
                    remediation_reason_code, remediation_target_fields,
                    remediation_constraints_json, requires_external_fact,
                    remediation_source, remediation_validation_status,
                    remediation_definition_version, created_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', 'SEMANTIC_SCOPE',
                    'HIGH', 'VERIFIED', 'CALIBRATED', 0.990000,
                    'calibration-v1', '{}', '{}', 'SEMANTIC',
                    'rules-v1', 'NOT_APPLICABLE', 'NO_ACTION_REQUIRED',
                    '[]', '[]', false, 'SEMANTIC_TEMPLATE',
                    'VALIDATED', 'push-remediation-v1', clock_timestamp()
                )
                """.formatted(
                findingId,
                PROJECT_ID,
                RUN_ID,
                ROW_ID,
                EVALUATION_ID
        );
    }

    private static void assertRejected(
            Statement statement,
            String sql,
            String expectedMessage
    ) {
        assertThatThrownBy(() -> statement.executeUpdate(sql))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining(expectedMessage);
    }

    private static long scalar(Statement statement, String sql)
            throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String text(Statement statement, String sql)
            throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static String explain(Statement statement, String sql)
            throws SQLException {
        StringBuilder plan = new StringBuilder();
        try (ResultSet result = statement.executeQuery("EXPLAIN " + sql)) {
            while (result.next()) {
                plan.append(result.getString(1)).append('\n');
            }
        }
        return plan.toString();
    }

    private record WriterProbe(
            AtomicBoolean running,
            AtomicLong maximumLatencyNanos,
            AtomicReference<Throwable> failure,
            Thread thread
    ) implements AutoCloseable {

        @Override
        public void close() throws InterruptedException {
            running.set(false);
            thread.join(10_000);
            if (thread.isAlive()) {
                thread.interrupt();
                thread.join(10_000);
            }
        }
    }
}
