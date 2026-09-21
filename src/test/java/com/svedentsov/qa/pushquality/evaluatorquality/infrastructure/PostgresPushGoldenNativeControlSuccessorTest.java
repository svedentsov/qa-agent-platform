package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlPort.IndependentSuccessor;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlPort.IndependentSuccessorCommand;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Real PostgreSQL coverage for the explicit V872 path. The harness carries
 * only identifiers, hashes, statuses and counters; no Golden content, oracle
 * payload, request, response, fixture file, or model transport is involved.
 */
@Tag("push-quality-postgres")
class PostgresPushGoldenNativeControlSuccessorTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("golden_successor_v872").withUsername("qa").withPassword("qa");
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final String EVALUATOR = "RULE";
    private static final String FAILURE = "GOLDEN_CONTROL_QUALITY_FAILED";
    private static final List<String> ROLES = List.of("CURATOR", "REVIEWER_A", "REVIEWER_B", "ADJUDICATOR", "QA_LEAD");

    private static PostgresPushGoldenNativeControlRepository repository;

    @BeforeAll
    static void start() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc()) {
            try (Statement statement = connection.createStatement()) {
                statement.execute(schema());
            }
            connection.setAutoCommit(false);
            try {
                apply(connection, "db/migration/V846__Recover_native_control_after_proven_provider_refusal.sql");
                apply(connection, "db/migration/V849__Recover_proven_pre_execution_controls.sql");
                apply(connection, "db/migration/V872__Add_golden_independent_control_successors.sql");
                apply(connection, "db/migration/V875__Fix_independent_control_successor_guard.sql");
                connection.commit();
            } catch (Throwable failure) {
                connection.rollback();
                throw failure;
            }
        }
        var factory = ConnectionFactories.get("r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
            + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432)
            + "/" + POSTGRES.getDatabaseName());
        repository = new PostgresPushGoldenNativeControlRepository(
            DatabaseClient.create(factory), new R2dbcTransactionManager(factory));
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void createsAnIndependentSuccessorAndRejectsNonCanonicalRequestsWithoutExecution() throws Exception {
        try (Connection connection = jdbc()) {
            assertThat(singleString(connection, """
                SELECT pg_get_functiondef('public.guard_native_control_recovery_v846()'::regprocedure)
                """)).contains("push_quality_golden_independent_control_successors");

            Fixture accepted = seed(connection, "accepted", "FAILED");
            String fingerprint = publishedFingerprint(connection, accepted.newPublicationId(), accepted.newEvaluatorVersionId());
            IndependentSuccessorCommand command = command(accepted, accepted.newEvaluatorVersionId(),
                accepted.newPublicationId(), fingerprint, "accepted");
            ParentSnapshot parentBefore = parentSnapshot(connection, accepted);
            ExecutionCounts executionBefore = executionCounts(connection);

            IndependentSuccessor created = repository.createIndependentSuccessor(command).block(TIMEOUT);

            assertThat(created).isNotNull();
            assertThat(created.id()).isEqualTo(command.successorId());
            assertThat(created.parentRunId()).isEqualTo(accepted.parentRunId());
            assertThat(created.parentControlId()).isEqualTo(accepted.parentControlId());
            assertThat(created.successorRunId()).isEqualTo(command.successorRunId());
            assertThat(created.successorRunId()).isNotEqualTo(accepted.parentRunId());
            assertThat(created.controlId()).isEqualTo(command.controlId());
            assertThat(created.controlId()).isNotEqualTo(accepted.parentControlId());
            assertThat(created.controlDatasetId()).isEqualTo(command.controlDatasetId());
            assertThat(created.controlDatasetId()).isNotEqualTo(accepted.parentDatasetId());
            assertThat(created.evaluatorVersionId()).isEqualTo(accepted.newEvaluatorVersionId());
            assertThat(created.profilePublicationId()).isEqualTo(accepted.newPublicationId());
            assertThat(created.publishedFingerprint()).isEqualTo(fingerprint);
            assertThat(created.state()).isEqualTo("GENERATING");
            assertThat(created.idempotentReplay()).isFalse();
            assertThat(parentSnapshot(connection, accepted)).isEqualTo(parentBefore);
            assertSuccessorState(connection, accepted, command, fingerprint);
            assertThat(executionCounts(connection)).isEqualTo(executionBefore);

            IndependentSuccessor replay = repository.createIndependentSuccessor(command).block(TIMEOUT);
            assertThat(replay).isNotNull();
            assertThat(replay.id()).isEqualTo(created.id());
            assertThat(replay.idempotentReplay()).isTrue();
            assertThat(count(connection, """
                SELECT count(*) FROM push_quality_golden_independent_control_successors
                WHERE project_id=? AND parent_control_id=?
                """, accepted.projectId(), accepted.parentControlId())).isEqualTo(1L);

            Throwable duplicateFingerprint = catchThrowable(() -> repository.createIndependentSuccessor(
                command(accepted, accepted.newEvaluatorVersionId(), accepted.newPublicationId(), fingerprint, "same-fingerprint"))
                .block(TIMEOUT));
            assertThat(duplicateFingerprint).isInstanceOf(PushQualityFailure.class);
            assertThat(((PushQualityFailure) duplicateFingerprint).code())
                .isEqualTo("GOLDEN_NATIVE_CONTROL_SUCCESSOR_ALREADY_EXISTS");
            assertThat(count(connection, """
                SELECT count(*) FROM push_quality_golden_independent_control_successors
                WHERE project_id=? AND parent_control_id=?
                """, accepted.projectId(), accepted.parentControlId())).isEqualTo(1L);

            Fixture mismatchedVersion = seed(connection, "mismatched-version", "FAILED");
            String validFingerprint = publishedFingerprint(connection, mismatchedVersion.newPublicationId(),
                mismatchedVersion.newEvaluatorVersionId());
            Throwable versionFailure = catchThrowable(() -> repository.createIndependentSuccessor(
                command(mismatchedVersion, mismatchedVersion.otherEvaluatorVersionId(),
                    mismatchedVersion.newPublicationId(), validFingerprint, "mismatched-version")).block(TIMEOUT));
            assertThat(versionFailure).hasStackTraceContaining("GOLDEN_INDEPENDENT_SUCCESSOR_PUBLICATION_INVALID");
            assertNoSuccessor(connection, mismatchedVersion);

            Fixture unsuitableTerminal = seed(connection, "unsuitable-terminal", "COMPLETED");
            String terminalFingerprint = publishedFingerprint(connection, unsuitableTerminal.newPublicationId(),
                unsuitableTerminal.newEvaluatorVersionId());
            Throwable terminalFailure = catchThrowable(() -> repository.createIndependentSuccessor(
                command(unsuitableTerminal, unsuitableTerminal.newEvaluatorVersionId(),
                    unsuitableTerminal.newPublicationId(), terminalFingerprint, "unsuitable-terminal")).block(TIMEOUT));
            assertThat(terminalFailure).isInstanceOf(PushQualityFailure.class);
            assertThat(((PushQualityFailure) terminalFailure).code())
                .isEqualTo("GOLDEN_NATIVE_CONTROL_SUCCESSOR_PARENT_INVALID");
            assertNoSuccessor(connection, unsuitableTerminal);
            assertThat(executionCounts(connection)).isEqualTo(executionBefore);
        }
    }

    private static Fixture seed(Connection connection, String scenario, String parentRunStatus) throws Exception {
        Fixture fixture = Fixture.create();
        String originalFingerprint = hash("publication:original:" + scenario);
        update(connection, "INSERT INTO test_case_projects(id) VALUES (?)", fixture.projectId());
        update(connection, "INSERT INTO iam_users(id) VALUES (?)", fixture.actorId());
        insertPublication(connection, fixture.originalPublicationId(), fixture.projectId(), originalFingerprint);
        insertPublication(connection, fixture.newPublicationId(), fixture.projectId(), hash("publication:new:" + scenario));
        insertVersion(connection, fixture.anchorEvaluatorVersionId(), hash("version:anchor:" + scenario));
        insertVersion(connection, fixture.newEvaluatorVersionId(), hash("version:new:" + scenario));
        insertVersion(connection, fixture.otherEvaluatorVersionId(), hash("version:other:" + scenario));
        update(connection, """
            INSERT INTO push_quality_golden_programs(id,project_id,profile_publication_id)
            VALUES (?,?,?)
            """, fixture.programId(), fixture.projectId(), fixture.originalPublicationId());
        update(connection, """
            INSERT INTO push_quality_golden_datasets(
                id,project_id,program_id,evaluator_code,anchor_evaluator_version_id,status,aggregate_revision,current_wave_number)
            VALUES (?,?,?,?,?,'CORPUS_FROZEN',7,0)
            """, fixture.goldenDatasetId(), fixture.projectId(), fixture.programId(), EVALUATOR,
            fixture.anchorEvaluatorVersionId());
        update(connection, """
            INSERT INTO push_quality_datasets(
                id,project_id,name,description,purpose,status,revision,created_by,created_at,updated_by,updated_at)
            VALUES (?,?,?,'metadata-only','HELD_OUT','ACTIVE',1,?,clock_timestamp(),?,clock_timestamp())
            """, fixture.parentDatasetId(), fixture.projectId(), "parent-" + scenario,
            fixture.actorId().toString(), fixture.actorId().toString());
        update(connection, "INSERT INTO push_quality_dataset_items(id,dataset_id) VALUES (?,?)",
            fixture.parentItemId(), fixture.parentDatasetId());
        update(connection, """
            INSERT INTO push_quality_golden_pipeline_runs(
                id,project_id,program_id,configuration_fingerprint,request_fingerprint,idempotency_key_hash,
                stage,stage_rank,status,stage_completed,stage_required,source_item_count,packet_count,
                current_evaluator_code,worker_id,fencing_token,fence_generation,lease_until,heartbeat_at,
                revision,started_at,updated_at,completed_at)
            VALUES (?,?,?,?,?,'0000000000000000000000000000000000000000000000000000000000000000',
                'CONTROL',9,?,1,1,120,0,?,'parent-worker',?,1,clock_timestamp(),clock_timestamp(),
                1,clock_timestamp(),clock_timestamp(),clock_timestamp())
            """, fixture.parentRunId(), fixture.projectId(), fixture.programId(), originalFingerprint,
            hash("parent-request:" + scenario), parentRunStatus, EVALUATOR, UUID.randomUUID());
        update(connection, """
            INSERT INTO push_quality_golden_pipeline_run_datasets(
                run_id,project_id,golden_dataset_id,evaluator_code,stage,stage_rank,status,completed_count,
                required_count,failure_code,revision,updated_at)
            VALUES (?,? ,? ,? ,'CONTROL',9,'FAILED',0,1,?,1,clock_timestamp())
            """, fixture.parentRunId(), fixture.projectId(), fixture.goldenDatasetId(), EVALUATOR, FAILURE);
        update(connection, """
            INSERT INTO push_quality_golden_native_admissions(
                run_id,project_id,program_id,initiated_by_user_id,configuration_hash,
                context_tokens,maximum_output_tokens,timeout_seconds,packet_size,maximum_attempts)
            VALUES (?,?,?,?,?,8192,1024,30,10,3)
            """, fixture.parentRunId(), fixture.projectId(), fixture.programId(), fixture.actorId(), originalFingerprint);
        update(connection, """
            INSERT INTO push_quality_golden_native_targets(
                run_id,golden_dataset_id,evaluator_code,admitted_revision,source_manifest_hash,authority_manifest_hash,
                source_count,ready_wave_id,previous_run_id,previous_dataset_revision,preserved_failure_code)
            VALUES (?,?,?,7,?,?,120,NULL,NULL,NULL,NULL)
            """, fixture.parentRunId(), fixture.goldenDatasetId(), EVALUATOR,
            hash("source:" + scenario), hash("authority:" + scenario));
        for (String role : ROLES) {
            update(connection, """
                INSERT INTO push_quality_golden_inference_settings(
                    run_id,golden_dataset_id,project_id,program_id,role,principal_grant_id,provider,model,
                    context_tokens,maximum_output_tokens,temperature,timeout_seconds,settings_hash)
                VALUES (?,?,?,?,?,?, 'LOCAL_AI','isolated-runtime',8192,1024,0.0,30,?)
                """, fixture.parentRunId(), fixture.goldenDatasetId(), fixture.projectId(), fixture.programId(), role,
                UUID.randomUUID(), hash("settings:" + scenario + ":" + role));
            update(connection, """
                INSERT INTO push_quality_golden_native_setting_origins(
                    run_id,golden_dataset_id,role,settings_source,project_revision,evaluator_revision)
                VALUES (?,?,?,'PROJECT_DEFAULT',1,1)
                """, fixture.parentRunId(), fixture.goldenDatasetId(), role);
        }
        update(connection, """
            INSERT INTO push_quality_golden_native_controls(
                id,run_id,golden_dataset_id,candidate_id,dataset_id,state,required_count,failure_code)
            VALUES (?,?,?,?,?,'GENERATING',120,NULL)
            """, fixture.parentControlId(), fixture.parentRunId(), fixture.goldenDatasetId(), fixture.candidateId(),
            fixture.parentDatasetId());
        update(connection, """
            INSERT INTO push_quality_golden_native_control_members(control_id,ordinal,expected_label)
            VALUES (?,1,'PASS')
            """, fixture.parentControlId());
        update(connection, """
            UPDATE push_quality_golden_native_control_members
            SET item_id=?,attempts=1 WHERE control_id=? AND ordinal=1
            """, fixture.parentItemId(), fixture.parentControlId());
        update(connection, """
            UPDATE push_quality_golden_native_controls
            SET state='FAILED',failure_code=? WHERE id=?
            """, FAILURE, fixture.parentControlId());
        return fixture;
    }

    private static void assertSuccessorState(Connection connection, Fixture fixture,
        IndependentSuccessorCommand command, String fingerprint) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
            SELECT parent_pipeline_run_id,parent_control_id,parent_control_dataset_id,successor_pipeline_run_id,
                   control_id,control_dataset_id,evaluator_version_id,profile_publication_id,published_fingerprint
            FROM push_quality_golden_independent_control_successors WHERE id=?
            """)) {
            statement.setObject(1, command.successorId());
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getObject("parent_pipeline_run_id", UUID.class)).isEqualTo(fixture.parentRunId());
                assertThat(rows.getObject("parent_control_id", UUID.class)).isEqualTo(fixture.parentControlId());
                assertThat(rows.getObject("parent_control_dataset_id", UUID.class)).isEqualTo(fixture.parentDatasetId());
                assertThat(rows.getObject("successor_pipeline_run_id", UUID.class)).isEqualTo(command.successorRunId());
                assertThat(rows.getObject("control_id", UUID.class)).isEqualTo(command.controlId());
                assertThat(rows.getObject("control_dataset_id", UUID.class)).isEqualTo(command.controlDatasetId());
                assertThat(rows.getObject("evaluator_version_id", UUID.class)).isEqualTo(fixture.newEvaluatorVersionId());
                assertThat(rows.getObject("profile_publication_id", UUID.class)).isEqualTo(fixture.newPublicationId());
                assertThat(rows.getString("published_fingerprint").trim()).isEqualTo(fingerprint);
                assertThat(rows.next()).isFalse();
            }
        }
        try (PreparedStatement statement = connection.prepareStatement("""
            SELECT state,previous_control_id,recovery_operation_id,recovery_response_hash,recovery_reason,
                   execution_recovery_id,attempt_number,candidate_id,dataset_id
            FROM push_quality_golden_native_controls WHERE id=?
            """)) {
            statement.setObject(1, command.controlId());
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString("state")).isEqualTo("GENERATING");
                assertThat(rows.getObject("previous_control_id")).isNull();
                assertThat(rows.getObject("recovery_operation_id")).isNull();
                assertThat(rows.getObject("recovery_response_hash")).isNull();
                assertThat(rows.getObject("recovery_reason")).isNull();
                assertThat(rows.getObject("execution_recovery_id")).isNull();
                assertThat(rows.getInt("attempt_number")).isEqualTo(1);
                assertThat(rows.getObject("candidate_id", UUID.class)).isEqualTo(fixture.candidateId());
                assertThat(rows.getObject("dataset_id", UUID.class)).isEqualTo(command.controlDatasetId());
            }
        }
        assertThat(count(connection, """
            SELECT count(*) FROM push_quality_golden_native_control_members
            WHERE control_id=?
            """, command.controlId())).isEqualTo(120L);
        assertThat(count(connection, """
            SELECT count(*) FROM push_quality_golden_native_control_members
            WHERE control_id=? AND item_id IS NOT NULL
            """, command.controlId())).isZero();
        assertThat(count(connection, "SELECT count(*) FROM push_quality_dataset_items WHERE dataset_id=?",
            command.controlDatasetId())).isZero();
        assertThat(count(connection, """
            SELECT count(*) FROM push_quality_golden_inference_settings
            WHERE run_id=? AND golden_dataset_id=?
            """, command.successorRunId(), fixture.goldenDatasetId())).isEqualTo(5L);
        assertThat(count(connection, """
            SELECT count(*) FROM push_quality_golden_native_setting_origins
            WHERE run_id=? AND golden_dataset_id=?
            """, command.successorRunId(), fixture.goldenDatasetId())).isEqualTo(5L);
        assertThat(singleString(connection, """
            SELECT status || ':' || stage || ':' || stage_rank || ':' || stage_completed || ':' || stage_required
            FROM push_quality_golden_pipeline_runs WHERE id=?
            """, command.successorRunId())).isEqualTo("RUNNING:CONTROL:9:0:1");
        assertThat(singleString(connection, """
            SELECT purpose || ':' || status || ':' || revision
            FROM push_quality_datasets WHERE id=?
            """, command.controlDatasetId())).isEqualTo("HELD_OUT:ACTIVE:1");
    }

    private static void assertNoSuccessor(Connection connection, Fixture fixture) throws Exception {
        assertThat(count(connection, """
            SELECT count(*) FROM push_quality_golden_independent_control_successors
            WHERE parent_control_id=?
            """, fixture.parentControlId())).isZero();
        assertThat(count(connection, """
            SELECT count(*) FROM push_quality_golden_pipeline_runs WHERE project_id=?
            """, fixture.projectId())).isEqualTo(1L);
        assertThat(count(connection, """
            SELECT count(*) FROM push_quality_golden_native_controls WHERE run_id=?
            """, fixture.parentRunId())).isEqualTo(1L);
        assertThat(parentSnapshot(connection, fixture).state()).isEqualTo("FAILED");
    }

    private static ParentSnapshot parentSnapshot(Connection connection, Fixture fixture) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
            SELECT c.run_id,c.dataset_id,c.candidate_id,c.state,c.failure_code,c.attempt_number,
                (SELECT count(*) FROM push_quality_golden_native_control_members m WHERE m.control_id=c.id),
                (SELECT count(*) FROM push_quality_golden_native_control_members m
                    WHERE m.control_id=c.id AND m.item_id IS NOT NULL)
            FROM push_quality_golden_native_controls c WHERE c.id=?
            """)) {
            statement.setObject(1, fixture.parentControlId());
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return new ParentSnapshot(rows.getObject(1, UUID.class), rows.getObject(2, UUID.class),
                    rows.getObject(3, UUID.class), rows.getString(4), rows.getString(5), rows.getInt(6),
                    rows.getLong(7), rows.getLong(8));
            }
        }
    }

    private static ExecutionCounts executionCounts(Connection connection) throws Exception {
        return new ExecutionCounts(
            count(connection, "SELECT count(*) FROM push_quality_golden_inference_operations"),
            count(connection, "SELECT count(*) FROM push_quality_golden_inference_requests"),
            count(connection, "SELECT count(*) FROM push_quality_golden_inference_responses"),
            count(connection, "SELECT count(*) FROM push_quality_dataset_test_runs"),
            count(connection, "SELECT count(*) FROM push_evaluation_runs"),
            count(connection, "SELECT count(*) FROM push_evaluation_jobs"),
            count(connection, "SELECT count(*) FROM push_quality_golden_native_control_recovery_blocks")
        );
    }

    private static IndependentSuccessorCommand command(Fixture fixture, UUID evaluatorVersionId,
        UUID publicationId, String fingerprint, String suffix) {
        return new IndependentSuccessorCommand(fixture.projectId(), fixture.parentRunId(), fixture.parentControlId(),
            fixture.actorId(), evaluatorVersionId, publicationId, fingerprint, UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), UUID.randomUUID(), hash("request:" + suffix), hash("idempotency:" + suffix));
    }

    private static void insertPublication(Connection connection, UUID id, UUID project, String digest) throws Exception {
        update(connection, """
            INSERT INTO push_evaluator_profile_publications(id,project_id,execution_plan_digest,published_at)
            VALUES (?,?,?,clock_timestamp())
            """, id, project, digest);
    }

    private static void insertVersion(Connection connection, UUID id, String digest) throws Exception {
        update(connection, """
            INSERT INTO push_evaluator_template_versions(id,evaluator_code,content_digest)
            VALUES (?,?,?)
            """, id, EVALUATOR, digest);
    }

    private static String publishedFingerprint(Connection connection, UUID publication, UUID evaluatorVersion)
        throws Exception {
        return singleString(connection, """
            SELECT golden_independent_control_published_fingerprint_v872(?,?)
            """, publication, evaluatorVersion).trim();
    }

    private static long count(Connection connection, String sql, Object... values) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, values);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getLong(1);
            }
        }
    }

    private static String singleString(Connection connection, String sql, Object... values) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, values);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getString(1);
            }
        }
    }

    private static void update(Connection connection, String sql, Object... values) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, values);
            assertThat(statement.executeUpdate()).isEqualTo(1);
        }
    }

    private static void bind(PreparedStatement statement, Object... values) throws SQLException {
        for (int index = 0; index < values.length; index++) statement.setObject(index + 1, values[index]);
    }

    private static void apply(Connection connection, String resource) throws Exception {
        try (InputStream input = new ClassPathResource(resource).getInputStream();
             Statement statement = connection.createStatement()) {
            statement.execute(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static Connection jdbc() throws SQLException {
        return java.sql.DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(64);
            for (byte valueByte : digest) result.append(String.format("%02x", valueByte));
            return result.toString();
        } catch (Exception failure) {
            throw new IllegalStateException("SHA-256 must be available", failure);
        }
    }

    private static String schema() {
        return """
            CREATE EXTENSION IF NOT EXISTS pgcrypto;

            CREATE TABLE test_case_projects(id UUID PRIMARY KEY);
            CREATE TABLE iam_users(id UUID PRIMARY KEY);
            CREATE TABLE push_evaluator_profile_publications(
                id UUID PRIMARY KEY, project_id UUID NOT NULL REFERENCES test_case_projects(id),
                execution_plan_digest CHAR(64) NOT NULL, published_at TIMESTAMPTZ
            );
            CREATE TABLE push_evaluator_template_versions(
                id UUID PRIMARY KEY, evaluator_code VARCHAR(120) NOT NULL, content_digest CHAR(64) NOT NULL,
                UNIQUE(id,evaluator_code)
            );
            CREATE TABLE push_quality_golden_programs(
                id UUID PRIMARY KEY, project_id UUID NOT NULL REFERENCES test_case_projects(id),
                profile_publication_id UUID NOT NULL
            );
            CREATE TABLE push_quality_golden_datasets(
                id UUID PRIMARY KEY, project_id UUID NOT NULL REFERENCES test_case_projects(id),
                program_id UUID NOT NULL REFERENCES push_quality_golden_programs(id), evaluator_code VARCHAR(120) NOT NULL,
                anchor_evaluator_version_id UUID NOT NULL, status TEXT NOT NULL, aggregate_revision BIGINT NOT NULL,
                current_wave_number INTEGER NOT NULL
            );
            CREATE TABLE push_quality_golden_pipeline_runs(
                id UUID PRIMARY KEY, project_id UUID NOT NULL REFERENCES test_case_projects(id),
                program_id UUID NOT NULL REFERENCES push_quality_golden_programs(id), configuration_fingerprint CHAR(64) NOT NULL,
                request_fingerprint CHAR(64) NOT NULL, idempotency_key_hash CHAR(64) NOT NULL, stage TEXT NOT NULL,
                stage_rank SMALLINT NOT NULL, status TEXT NOT NULL, stage_completed INTEGER NOT NULL,
                stage_required INTEGER NOT NULL, source_item_count INTEGER NOT NULL, packet_count INTEGER NOT NULL,
                current_evaluator_code VARCHAR(120), failure_code TEXT, worker_id TEXT NOT NULL, fencing_token UUID NOT NULL,
                fence_generation BIGINT NOT NULL, lease_until TIMESTAMPTZ NOT NULL, heartbeat_at TIMESTAMPTZ NOT NULL,
                revision BIGINT NOT NULL, started_at TIMESTAMPTZ NOT NULL, updated_at TIMESTAMPTZ NOT NULL,
                completed_at TIMESTAMPTZ
            );
            CREATE SEQUENCE push_quality_golden_pipeline_fence_generation;
            CREATE TABLE push_quality_golden_pipeline_run_datasets(
                run_id UUID NOT NULL REFERENCES push_quality_golden_pipeline_runs(id), project_id UUID NOT NULL,
                golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id), evaluator_code VARCHAR(120) NOT NULL,
                stage TEXT NOT NULL, stage_rank SMALLINT NOT NULL, status TEXT NOT NULL, completed_count INTEGER NOT NULL,
                required_count INTEGER NOT NULL, failure_code TEXT, revision BIGINT NOT NULL, updated_at TIMESTAMPTZ NOT NULL,
                PRIMARY KEY(run_id,golden_dataset_id)
            );
            CREATE TABLE push_quality_golden_pipeline_run_events(
                run_id UUID NOT NULL REFERENCES push_quality_golden_pipeline_runs(id), project_id UUID NOT NULL,
                event_sequence BIGINT NOT NULL, stage TEXT NOT NULL, status TEXT NOT NULL, stage_completed INTEGER NOT NULL,
                stage_required INTEGER NOT NULL, source_item_count INTEGER NOT NULL, packet_count INTEGER NOT NULL,
                current_evaluator_code VARCHAR(120), failure_code TEXT, worker_id TEXT NOT NULL,
                fence_generation BIGINT NOT NULL, occurred_at TIMESTAMPTZ NOT NULL, PRIMARY KEY(run_id,event_sequence)
            );
            CREATE TABLE push_quality_datasets(
                id UUID PRIMARY KEY, project_id UUID NOT NULL REFERENCES test_case_projects(id), name TEXT NOT NULL,
                description TEXT NOT NULL, purpose TEXT NOT NULL, status TEXT NOT NULL, revision BIGINT NOT NULL,
                created_by TEXT NOT NULL, created_at TIMESTAMPTZ NOT NULL, updated_by TEXT NOT NULL, updated_at TIMESTAMPTZ NOT NULL
            );
            CREATE TABLE push_quality_dataset_items(
                id UUID PRIMARY KEY, dataset_id UUID NOT NULL REFERENCES push_quality_datasets(id)
            );
            CREATE TABLE push_quality_dataset_revisions(
                id UUID PRIMARY KEY, project_id UUID, dataset_id UUID
            );
            CREATE TABLE push_quality_dataset_test_runs(
                id UUID PRIMARY KEY, project_id UUID, dataset_id UUID, dataset_revision_id UUID, operational_run_id UUID,
                status TEXT, item_count INTEGER, completed_item_count INTEGER, completed_at TIMESTAMPTZ,
                run_plan JSONB NOT NULL DEFAULT '{}'::jsonb, parent_run_id UUID, attempt INTEGER, created_by TEXT,
                profile_publication_id UUID, profile_id UUID, profile_version BIGINT, execution_plan_digest CHAR(64), suite_id UUID
            );
            CREATE TABLE push_evaluation_runs(
                id UUID PRIMARY KEY, project_id UUID, dataset_test_run_id UUID, status TEXT, failure_code TEXT,
                processed_rows INTEGER, input_snapshot_json JSONB
            );
            CREATE TABLE push_evaluation_jobs(
                run_id UUID, project_id UUID, status TEXT, checkpoint_row_number INTEGER, lease_expires_at TIMESTAMPTZ
            );
            CREATE TABLE push_evaluator_quality_dataset_revision_evidence(
                id UUID PRIMARY KEY, dataset_id UUID, content_sha256 CHAR(64), item_count INTEGER, contamination_status TEXT
            );
            CREATE TABLE push_evaluation_batch_staging(
                run_id UUID, project_id UUID, batch_id UUID, payload_hash CHAR(64), row_count INTEGER,
                previous_checkpoint INTEGER, next_checkpoint INTEGER, expires_at TIMESTAMPTZ, payload_json JSONB
            );
            CREATE TABLE push_evaluation_rows(
                id UUID PRIMARY KEY, run_id UUID, project_id UUID, origin_row_id UUID, content_hash TEXT,
                user_id_hmac TEXT, initial_row_evaluation_id UUID, latest_row_evaluation_id UUID, row_number INTEGER
            );
            CREATE TABLE push_row_evaluations(source_run_id UUID);
            CREATE TABLE push_semantic_batches(run_id UUID);
            CREATE TABLE push_semantic_stage_attempts(run_id UUID);
            CREATE TABLE push_semantic_budget_reservations(run_id UUID);
            CREATE TABLE push_evaluation_batch_promotions(run_id UUID);
            CREATE TABLE push_quality_golden_native_admissions(
                run_id UUID PRIMARY KEY REFERENCES push_quality_golden_pipeline_runs(id),
                project_id UUID NOT NULL REFERENCES test_case_projects(id),
                program_id UUID NOT NULL REFERENCES push_quality_golden_programs(id), initiated_by_user_id UUID NOT NULL REFERENCES iam_users(id),
                configuration_hash CHAR(64) NOT NULL, context_tokens INTEGER NOT NULL, maximum_output_tokens INTEGER NOT NULL,
                timeout_seconds INTEGER NOT NULL, packet_size INTEGER NOT NULL, maximum_attempts INTEGER NOT NULL
            );
            CREATE TABLE push_quality_golden_native_targets(
                run_id UUID NOT NULL REFERENCES push_quality_golden_native_admissions(run_id),
                golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id), evaluator_code VARCHAR(120) NOT NULL,
                admitted_revision BIGINT NOT NULL, source_manifest_hash CHAR(64) NOT NULL, authority_manifest_hash CHAR(64) NOT NULL,
                source_count INTEGER NOT NULL, ready_wave_id UUID, previous_run_id UUID, previous_dataset_revision UUID,
                preserved_failure_code TEXT, PRIMARY KEY(run_id,golden_dataset_id)
            );
            CREATE TABLE push_quality_golden_dataset_waves(
                id UUID PRIMARY KEY, golden_dataset_id UUID, project_id UUID, wave_number INTEGER, status TEXT
            );
            CREATE TABLE push_quality_golden_inference_operations(
                id UUID PRIMARY KEY, original_run_id UUID, golden_dataset_id UUID, project_id UUID, program_id UUID,
                stage TEXT, role TEXT, provider TEXT, state TEXT, dispatch_token UUID, attempt INTEGER
            );
            CREATE TABLE push_quality_golden_inference_requests(
                operation_id UUID, body BYTEA, body_sha256 CHAR(64)
            );
            CREATE TABLE push_quality_golden_inference_responses(
                operation_id UUID, outcome TEXT, http_status INTEGER, dispatch_token UUID, body BYTEA, body_sha256 CHAR(64)
            );
            CREATE TABLE push_quality_golden_inference_settings(
                run_id UUID NOT NULL REFERENCES push_quality_golden_pipeline_runs(id),
                golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id), project_id UUID NOT NULL,
                program_id UUID NOT NULL, role VARCHAR(24) NOT NULL, principal_grant_id UUID NOT NULL, provider TEXT NOT NULL,
                model TEXT NOT NULL, context_tokens INTEGER NOT NULL, maximum_output_tokens INTEGER NOT NULL,
                temperature NUMERIC NOT NULL, timeout_seconds INTEGER NOT NULL, settings_hash CHAR(64) NOT NULL,
                PRIMARY KEY(run_id,golden_dataset_id,role)
            );
            CREATE TABLE push_quality_golden_native_setting_origins(
                run_id UUID NOT NULL, golden_dataset_id UUID NOT NULL, role VARCHAR(24) NOT NULL,
                settings_source TEXT NOT NULL, project_revision BIGINT NOT NULL, evaluator_revision BIGINT NOT NULL,
                PRIMARY KEY(run_id,golden_dataset_id,role),
                FOREIGN KEY(run_id,golden_dataset_id) REFERENCES push_quality_golden_native_targets(run_id,golden_dataset_id)
            );
            CREATE TABLE push_quality_golden_native_controls(
                id UUID PRIMARY KEY, run_id UUID NOT NULL, golden_dataset_id UUID NOT NULL,
                candidate_id UUID NOT NULL UNIQUE, dataset_id UUID NOT NULL UNIQUE, revision_id UUID UNIQUE,
                test_run_id UUID, state TEXT NOT NULL, required_count INTEGER NOT NULL DEFAULT 120, failure_code TEXT
            );
            CREATE TABLE push_quality_golden_native_control_members(
                control_id UUID NOT NULL REFERENCES push_quality_golden_native_controls(id), ordinal INTEGER NOT NULL,
                expected_label TEXT NOT NULL, attempts INTEGER NOT NULL DEFAULT 0, item_id UUID UNIQUE, input_hash CHAR(64),
                rationale TEXT, failure_code TEXT, PRIMARY KEY(control_id,ordinal)
            );
            CREATE TABLE push_quality_golden_native_control_packets(
                id UUID PRIMARY KEY, control_id UUID NOT NULL REFERENCES push_quality_golden_native_controls(id),
                packet_number INTEGER, operation_id UUID NOT NULL REFERENCES push_quality_golden_inference_operations(id),
                attempt INTEGER NOT NULL DEFAULT 1, ordinals JSONB NOT NULL DEFAULT '[]'::jsonb,
                applied BOOLEAN NOT NULL DEFAULT FALSE
            );
            """;
    }

    private record Fixture(UUID projectId, UUID actorId, UUID programId, UUID goldenDatasetId, UUID parentRunId,
        UUID parentControlId, UUID parentDatasetId, UUID parentItemId, UUID candidateId, UUID originalPublicationId,
        UUID newPublicationId, UUID anchorEvaluatorVersionId, UUID newEvaluatorVersionId, UUID otherEvaluatorVersionId) {
        static Fixture create() {
            return new Fixture(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        }
    }

    private record ParentSnapshot(UUID runId, UUID datasetId, UUID candidateId, String state, String failureCode,
        int attemptNumber, long memberCount, long itemCount) { }

    private record ExecutionCounts(long operations, long requests, long responses, long testRuns,
        long evaluationRuns, long jobs, long recoveryBlocks) { }
}
