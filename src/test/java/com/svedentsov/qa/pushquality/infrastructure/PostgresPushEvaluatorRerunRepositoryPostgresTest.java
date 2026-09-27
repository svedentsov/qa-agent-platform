package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionMaterial;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchVersions;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort.QueueSnapshot;
import com.svedentsov.qa.pushquality.application.PushEvaluatorRerunPort.Create;
import com.svedentsov.qa.pushquality.application.PushEvaluatorRerunPort.PinnedEvaluator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorExecutionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.ClaimedTarget;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Operation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Result;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorRerunRepositoryPostgresTest {

    private static final String IMAGE =
        "pgvector/pgvector:pg16@sha256:1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f52983d8789179f0fb";

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(org.testcontainers.utility.DockerImageName
            .parse(IMAGE).asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("qa_agent_platform_rerun_contract")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void migratePlatformSchema() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        flyway.validate();
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void migrationAndEmptyLedgerRepositoryQueriesAreValidOnPostgres()
        throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                SELECT count(*)
                  FROM information_schema.tables
                 WHERE table_schema = 'public'
                   AND table_name IN (
                       'push_evaluator_rerun_operations',
                       'push_evaluator_rerun_targets'
                   )
                """)).isEqualTo(2);
            assertThat(scalar(statement, """
                SELECT count(*)
                  FROM pg_constraint
                 WHERE conname = 'fk_push_evaluator_rerun_target_anchor'
                   AND condeferrable
                   AND condeferred
                """)).isEqualTo(1);
            assertThat(scalar(statement, """
                SELECT count(*)
                  FROM information_schema.columns
                 WHERE table_schema = 'public'
                   AND table_name = 'push_evaluator_rerun_operations'
                   AND column_name = 'row_id'
                """)).isZero();
            assertThat(scalar(statement, """
                SELECT count(*)
                  FROM pg_constraint
                 WHERE conname = 'chk_push_evaluator_rerun_target'
                   AND pg_get_constraintdef(oid) LIKE '%AUDIT%'
                   AND pg_get_constraintdef(oid) NOT LIKE '%ROW%'
                """)).isEqualTo(1);
            assertThat(scalar(statement, """
                SELECT count(*)
                  FROM pg_proc procedure
                 WHERE procedure.oid IN (
                     'public.guard_push_evaluator_rerun_target_anchor_v924()'::regprocedure,
                     'public.guard_push_evaluator_rerun_operation_v924()'::regprocedure,
                     'public.guard_push_evaluator_rerun_target_v924()'::regprocedure
                 )
                   AND procedure.proconfig @> ARRAY[
                       'search_path=pg_catalog, pg_temp'
                   ]
                """)).isEqualTo(3);
            assertThat(scalar(statement, """
                SELECT count(*)
                  FROM pg_proc procedure
                  CROSS JOIN LATERAL aclexplode(
                      COALESCE(
                          procedure.proacl,
                          acldefault('f', procedure.proowner)
                      )
                  ) privilege
                 WHERE procedure.oid IN (
                     'public.guard_push_evaluator_rerun_target_anchor_v924()'::regprocedure,
                     'public.guard_push_evaluator_rerun_operation_v924()'::regprocedure,
                     'public.guard_push_evaluator_rerun_target_v924()'::regprocedure
                 )
                   AND privilege.grantee = 0
                   AND privilege.privilege_type = 'EXECUTE'
                """)).isZero();
        }

        PostgresPushEvaluatorRerunRepository repository = repository();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID operationId = UUID.randomUUID();
        assertThat(repository.find(projectId, runId, operationId)
            .block(Duration.ofSeconds(10))).isNull();
        assertThat(repository.findReplay(
            projectId, runId, "a".repeat(64), "b".repeat(64), 0
        ).block(Duration.ofSeconds(10))).isNull();
        assertThat(repository.claimNext(
            "rerun-contract-worker", Instant.now(), Duration.ofMinutes(1)
        ).block(Duration.ofSeconds(10))).isNull();
        assertThat(repository.expireDueTargets(Instant.now(), 10)
            .block(Duration.ofSeconds(10))).isZero();
        QueueSnapshot queue = repository.queueSnapshot()
            .block(Duration.ofSeconds(10));
        assertThat(queue).isNotNull();
        assertThat(queue.depth()).isZero();
    }

    @Test
    void auditRerunCreatesAnIdempotentNonContributingTargetAndCompletes()
        throws Exception {
            SourceAudit source = insertCompletedAudit();
            PostgresPushEvaluatorRerunRepository repository = repository();
            Instant createdAt = Instant.now();
            UUID operationId = UUID.randomUUID();
            UUID approvalId = UUID.randomUUID();
            UUID evaluatorVersionId = UUID.randomUUID();
            String evaluatorCode = "TEST_SELECTED_EVALUATOR";
            String definitionDigest = "a".repeat(64);
            String configFingerprint = "b".repeat(64);
            EvaluatorBinding binding = new EvaluatorBinding(
                evaluatorCode,
                "TEST_FAMILY",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                evaluatorVersionId,
                1,
                definitionDigest
            );
            PushEvaluatorExecutionMaterial material =
                new PushEvaluatorExecutionMaterial(
                    PushEvaluatorExecutionMaterial.VERSION,
                    source.projectId(),
                    List.of(binding),
                    EvaluatorPromptLineage.noSemanticMaterial(List.of(binding))
                );
            PushSemanticBatchVersions versions = new PushSemanticBatchVersions(
                "rerun-profile-v1", "rerun-prompt-v1", "c".repeat(64),
                "rerun-rubric-v1", "d".repeat(64), "rerun-output-v1",
                "e".repeat(64), "rerun-capability-v1", "f".repeat(64),
                "rerun-sanitizer-v1", "rerun-reference-v1", null
            );
            Create command = new Create(
                operationId,
                approvalId,
                source.projectId(),
                source.runId(),
                evaluatorCode,
                "1".repeat(64),
                "2".repeat(64),
                0,
                "rerun-contract-test",
                createdAt,
                createdAt.plus(Duration.ofHours(1)),
                new PinnedEvaluator(
                    source.projectId(), evaluatorCode, evaluatorVersionId, 1,
                    definitionDigest, configFingerprint, material, versions
                )
            );

            Operation created = repository.create(command)
                .block(Duration.ofSeconds(15));
            assertThat(created).isNotNull();
            assertThat(created.operationId()).isEqualTo(operationId);
            assertThat(created.targetCount()).isEqualTo(1);
            assertThat(created.completedCount()).isZero();
            assertThat(created.failedCount()).isZero();

            assertThat(repository.create(command)
                .block(Duration.ofSeconds(15)).operationId()).isEqualTo(operationId);

            UUID targetId = uuid("""
                SELECT id FROM push_evaluator_rerun_targets
                 WHERE operation_id = '%s'
                """.formatted(operationId));
            assertThat(count("""
                SELECT count(*) FROM push_evaluator_rerun_targets
                 WHERE operation_id = '%s'
                """.formatted(operationId))).isEqualTo(1);
            assertAnchor(source, targetId, "EVALUATING");

            ClaimedTarget claimed = repository.claimNext(
                    "rerun-contract-worker", Instant.now(), Duration.ofMinutes(1)
                )
                .block(Duration.ofSeconds(15));
            assertThat(claimed).isNotNull();
            assertThat(claimed.targetId()).isEqualTo(targetId);
            Instant completedAt = Instant.now();
            EvaluatorResultEnvelope envelope = new EvaluatorResultEnvelope(
                evaluatorCode,
                evaluatorVersionId,
                1,
                definitionDigest,
                "TEST_FAMILY",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                EvaluatorResultStatus.COMPLETED,
                true,
                EvaluatorResultEnvelope.RESULT_SCHEMA_VERSION,
                null,
                "TEST_RESULT",
                null,
                null,
                null,
                "ADVISORY",
                null,
                null,
                List.of(),
                null,
                EvaluatorApplicability.APPLICABLE,
                EvaluatorExecutionStatus.COMPLETED,
                null,
                null,
                null,
                null
            );
            assertThat(repository.complete(
                claimed, new Result(envelope, completedAt)
            ).block(Duration.ofSeconds(15))).isTrue();

            Operation completed = repository.find(
                    source.projectId(), source.runId(), operationId
                )
                .block(Duration.ofSeconds(15));
            assertThat(completed.status()).isEqualTo(
                com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Status.COMPLETED
            );
            assertThat(completed.completedCount()).isEqualTo(1);
            assertThat(completed.failedCount()).isZero();
            assertAnchor(source, targetId, "COMPLETED");
    }

    private SourceAudit insertCompletedAudit() throws SQLException {
        UUID projectId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        UUID originRowId = UUID.randomUUID();
        UUID contentRevisionId = UUID.randomUUID();
        UUID sourceEvaluationId = UUID.randomUUID();
        String contentHash = hash(contentRevisionId);
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('%s', 'Rerun contract project', 'rerun-contract-test')
                """.formatted(projectId));
            statement.executeUpdate("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '%s', '%s', 'Rerun contract profile', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}',
                    '{}', repeat('b', 64), 'rerun-contract-test'
                )
                """.formatted(profileId, projectId));
            statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri,
                    source_sha256, source_state, retention_deadline,
                    retention_policy_version, source_expires_at,
                    metadata_expires_at, preflight_status,
                    preflight_summary_json, column_mapping_json,
                    input_snapshot_json, profile_id, profile_version,
                    status, progress, total_rows, processed_rows,
                    decision_version, created_at, uploaded_at,
                    started_at, updated_at, completed_at, failure_code,
                    run_type, input_snapshot_hash, config_fingerprint
                ) VALUES (
                    '%s', '%s', 'rerun-contract-test',
                    'pushquality://source/%s', repeat('c', 64),
                    'AVAILABLE', now() + interval '2 days',
                    'push-retention-v1', now() + interval '2 days',
                    now() + interval '365 days', 'READY', '{}', '{}', '{}',
                    '%s', 1, 'COMPLETED', 1, 1, 1, 1,
                    now() - interval '5 hours', now() - interval '4 hours',
                    now() - interval '3 hours', now() - interval '1 hour',
                    now() - interval '1 hour', NULL, 'INITIAL', repeat('d', 64),
                    repeat('b', 64)
                )
                """.formatted(runId, projectId, runId, profileId));
            statement.executeUpdate("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    'pushquality://projects/%s/runs/%s/normalized/%s',
                    'AVAILABLE', 'rerun-contract-test',
                    now() - interval '3 hours', now() + interval '2 days'
                )
                """.formatted(contentRevisionId, projectId, originRowId,
                contentHash, projectId, runId, contentRevisionId));
            statement.executeUpdate("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, source_state,
                    content_visibility, requires_human_review,
                    display_metrics_json, row_version, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 1, '%s', '%s', '%s',
                    'AVAILABLE', 'AVAILABLE', false,
                    jsonb_build_object(
                        'scoreFormulaResult', jsonb_build_object(
                            'snapshotVersion', 'push-row-score-formula-result-v1',
                            'engineVersion', 'push-weighted-group-score-v1',
                            'formulaDigest', repeat('a', 64),
                            'state', 'UNAVAILABLE'
                        )
                    ), 0,
                    now() - interval '3 hours', now() - interval '2 hours'
                )
                """.formatted(rowId, projectId, runId, originRowId,
                hash(rowId), contentHash));
            statement.executeUpdate("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, system_verdict,
                    quality_score, max_severity, semantic_state,
                    profile_version, rule_version, semantic_cache_policy,
                    cache_status, attempt_count, version,
                    idempotency_key_hash, request_fingerprint, command_reason,
                    display_metrics_json, requires_human_review, created_by,
                    created_at, started_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                    1, 'BATCH_INITIAL', 'COMPLETED', true, 'PASS', 100,
                    'INFO', 'COMPLETED', 1, 'rules-v1', 'ALLOW_REUSE',
                    'MISS', 1, 0, repeat('e', 64), repeat('f', 64),
                    'SYSTEM_BATCH_EVALUATION', '{}', false,
                    'rerun-contract-test', now() - interval '3 hours',
                    now() - interval '2 hours', now() - interval '1 hour'
                )
                """.formatted(sourceEvaluationId, projectId, runId, runId,
                rowId, originRowId, contentRevisionId));
            statement.executeUpdate("""
                UPDATE push_evaluation_rows
                   SET initial_row_evaluation_id = '%s',
                       latest_row_evaluation_id = '%s'
                 WHERE id = '%s'
                """.formatted(sourceEvaluationId, sourceEvaluationId, rowId));
        }
        return new SourceAudit(projectId, runId, rowId, sourceEvaluationId);
    }

    private void assertAnchor(SourceAudit source, UUID targetId, String status)
        throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             var result = statement.executeQuery("""
                 SELECT anchor.execution_kind, anchor.status,
                        anchor.contributes_to_batch_verdict,
                        anchor.system_verdict, anchor.quality_score,
                        anchor.score_formula_result_json,
                        anchor.score_formula_engine_version,
                        anchor.score_formula_digest,
                        row.latest_row_evaluation_id,
                        target.source_row_evaluation_id
                   FROM push_row_evaluations anchor
                   JOIN push_evaluator_rerun_targets target
                     ON target.id = anchor.id
                    AND target.source_row_id = '%s'
                   JOIN push_evaluation_rows row ON row.id = target.source_row_id
                  WHERE anchor.id = '%s'
                 """.formatted(source.rowId(), targetId))) {
            assertThat(result.next()).isTrue();
            assertThat(result.getString("execution_kind")).isEqualTo(
                "EVALUATOR_RERUN"
            );
            assertThat(result.getString("status")).isEqualTo(status);
            assertThat(result.getBoolean("contributes_to_batch_verdict"))
                .isFalse();
            assertThat(result.getString("system_verdict")).isNull();
            assertThat(result.getBigDecimal("quality_score")).isNull();
            assertThat(result.getObject("score_formula_result_json")).isNotNull();
            assertThat(result.getString("score_formula_engine_version"))
                .isEqualTo("push-weighted-group-score-v1");
            assertThat(result.getString("score_formula_digest"))
                .isEqualTo("a".repeat(64));
            assertThat(result.getObject("latest_row_evaluation_id", UUID.class))
                .isEqualTo(source.sourceEvaluationId());
            assertThat(result.getObject("source_row_evaluation_id", UUID.class))
                .isEqualTo(source.sourceEvaluationId());
        }
    }

    private static long scalar(Statement statement, String sql)
        throws SQLException {
        try (var result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }

    private static long count(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            return scalar(statement, sql);
        }
    }

    private static UUID uuid(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             var result = statement.executeQuery(sql)) {
            if (!result.next()) throw new SQLException("expected one synthetic id");
            return result.getObject(1, UUID.class);
        }
    }

    private static String hash(UUID value) {
        return value.toString().replace("-", "").repeat(2);
    }

    private static PostgresPushEvaluatorRerunRepository repository() {
        PostgresqlConnectionFactory connections =
            new PostgresqlConnectionFactory(
                PostgresqlConnectionConfiguration.builder()
                    .host(POSTGRES.getHost())
                    .port(POSTGRES.getMappedPort(5432))
                    .database(POSTGRES.getDatabaseName())
                    .username(POSTGRES.getUsername())
                    .password(POSTGRES.getPassword())
                    .build()
            );
        return new PostgresPushEvaluatorRerunRepository(
            DatabaseClient.create(connections),
            new ObjectMapper().findAndRegisterModules(),
            new R2dbcTransactionManager(connections)
        );
    }

    private record SourceAudit(
        UUID projectId,
        UUID runId,
        UUID rowId,
        UUID sourceEvaluationId
    ) {
    }

}
