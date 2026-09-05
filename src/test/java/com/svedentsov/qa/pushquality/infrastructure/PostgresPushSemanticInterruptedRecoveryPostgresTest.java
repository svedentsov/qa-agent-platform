package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchVersions;
import com.svedentsov.qa.pushquality.application.PushSemanticCircuitBreaker;
import com.svedentsov.qa.pushquality.application.PushSemanticCircuitBreaker.CircuitKey;
import com.svedentsov.qa.pushquality.application.PushSemanticRetryPolicy;
import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt;
import com.svedentsov.qa.pushquality.application.PushSemanticStageAttemptPort;
import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt.AttemptStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt.FailureReason;
import com.svedentsov.qa.pushquality.application.PushSemanticStageRuntimeCoordinator;
import com.svedentsov.qa.pushquality.application.PushSemanticStageRuntimeCoordinator.StartDisposition;
import com.svedentsov.qa.pushquality.application.SemanticBudgetLedgerPort.ReservationCommand;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * PostgreSQL proof for the process-interruption recovery seam. The compact
 * schema exercises production attempt CAS and budget reservations. Unknown
 * upstream effects never authorize another attempt or another reservation.
 */
@Tag("push-quality-postgres")
class PostgresPushSemanticInterruptedRecoveryPostgresTest {

    private static final UUID PROJECT = uuid(1);
    private static final UUID RUN = uuid(2);
    private static final UUID ROW_EVALUATION = uuid(3);
    private static final UUID BATCH = uuid(4);
    private static final UUID EXECUTION = uuid(5);
    private static final Instant NOW = Instant.parse(
        "2026-09-02T14:15:55Z"
    );
    private static final String INPUT_FINGERPRINT = hash(11);
    private static final String MODEL_FINGERPRINT = hash(12);
    private static final PushSemanticBatchVersions VERSIONS =
        new PushSemanticBatchVersions(
            "profile-v1",
            "prompt-v1",
            hash(13),
            "rubric-v1",
            hash(14),
            "schema-v1",
            hash(15),
            "capabilities-v1",
            MODEL_FINGERPRINT,
            "sanitizer-v1",
            "references-v1",
            null
        );
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16")
                .asCompatibleSubstituteFor("postgres")
        )
            .withDatabaseName("qa_semantic_interrupted_recovery")
            .withUsername("qa")
            .withPassword("qa");

    private static PostgresPushSemanticStageAttemptAdapter attempts;
    private static PostgresSemanticBudgetLedgerAdapter budgets;

    @BeforeAll
    static void prepare() throws SQLException {
        POSTGRES.start();
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute(SCHEMA);
        }
        String r2dbcUrl = "r2dbc:postgresql://"
            + POSTGRES.getUsername() + ":" + POSTGRES.getPassword()
            + "@" + POSTGRES.getHost() + ":"
            + POSTGRES.getMappedPort(5432) + "/"
            + POSTGRES.getDatabaseName();
        DatabaseClient database = DatabaseClient.create(
            ConnectionFactories.get(r2dbcUrl)
        );
        attempts = new PostgresPushSemanticStageAttemptAdapter(database);
        budgets = new PostgresSemanticBudgetLedgerAdapter(database);
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @BeforeEach
    void reset() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                TRUNCATE push_semantic_budget_reservations,
                    push_semantic_budget_scopes,
                    push_semantic_stage_attempts,
                    push_semantic_batches,
                    push_row_evaluations
                """);
            statement.executeUpdate(("""
                INSERT INTO push_row_evaluations(
                    id, project_id, source_run_id
                ) VALUES ('%s', '%s', '%s')
                """).formatted(ROW_EVALUATION, PROJECT, RUN));
            statement.executeUpdate(("""
                INSERT INTO push_semantic_batches(
                    id, project_id, run_id
                ) VALUES ('%s', '%s', '%s')
                """).formatted(BATCH, PROJECT, RUN));
        }
    }

    @Test
    void interruptedRecoveryRacesToOneTerminalIdentityWithoutNewAttemptOrUsage()
        throws SQLException {
        PushSemanticStageAttempt first = attempt(1);
        attempts.putQueuedIfAbsent(first).block();
        assertThat(budgets.reserve(reservation(first)).block())
            .isNotNull()
            .extracting(decision -> decision.accepted())
            .isEqualTo(true);
        PushSemanticStageAttempt running = attempts.markRunning(
            first.start(NOW.plusSeconds(1))
        ).block();

        PushSemanticStageRuntimeCoordinator recovery = coordinator();
        var recovered = Mono.zip(
            recovery.recoverInterrupted(running, 12, 7, NOW.plusSeconds(2)).subscribeOn(Schedulers.parallel()),
            coordinator().recoverInterrupted(running, 12, 7, NOW.plusSeconds(3)).subscribeOn(Schedulers.parallel())
        ).block();
        assertThat(recovered).isNotNull();
        PushSemanticStageAttempt interrupted = recovered.getT1();
        assertThat(recovered.getT2()).isEqualTo(interrupted);

        assertThat(interrupted).isNotNull();
        assertThat(interrupted.status())
            .isEqualTo(AttemptStatus.FAILED);
        assertThat(interrupted.failureReason())
            .isEqualTo(FailureReason.UNKNOWN_RUNTIME_FAILURE);
        assertThat(interrupted.outputFingerprint()).isNull();
        assertThat(interrupted.inputTokens()).isEqualTo(12);
        assertThat(interrupted.outputTokens()).isEqualTo(7);
        assertThat(interrupted.completedAt())
            .isIn(NOW.plusSeconds(2), NOW.plusSeconds(3));
        assertThat(recovery.recoverInterrupted(interrupted, 0, 0, NOW.plusSeconds(4)).block()).isEqualTo(interrupted);
        assertThat(recovery.recoverInterrupted(running, 0, 0, NOW.plusSeconds(5)).block()).isEqualTo(interrupted);

        PushSemanticStageRuntimeCoordinator restartedProcess = coordinator();
        var raced = Mono.zip(
                restartedProcess.queueAndStart(
                    first,
                    reservation(first),
                    circuitKey(),
                    NOW.plusSeconds(3)
                ).subscribeOn(Schedulers.parallel()),
                restartedProcess.queueAndStart(
                    first,
                    reservation(first),
                    circuitKey(),
                    NOW.plusSeconds(3)
                ).subscribeOn(Schedulers.parallel())
            )
            .block();

        assertThat(raced).isNotNull();
        assertThat(List.of(
            raced.getT1().disposition(),
            raced.getT2().disposition()
        )).containsExactly(
            StartDisposition.REPLAY,
            StartDisposition.REPLAY
        );
        assertThat(count(("""
            SELECT count(*)
              FROM push_semantic_stage_attempts
             WHERE attempt_number = 2
            """))).isZero();
        assertThat(count("""
            SELECT count(*) FROM push_semantic_stage_attempts
            """)).isOne();
        assertThat(count("""
            SELECT count(*) FROM push_semantic_budget_reservations
            """)).isOne();
        assertThat(count("SELECT sum(input_tokens) FROM push_semantic_stage_attempts")).isEqualTo(12);
        assertThat(count("SELECT sum(output_tokens) FROM push_semantic_stage_attempts")).isEqualTo(7);
    }

    @Test
    void completedRecoveryCasRaceReplaysExactOutputAndUsageWithoutAnotherReservation() throws SQLException {
        var running = prepareRunning();
        var finishCalls = new AtomicInteger();
        var recovery = coordinator(synchronizedRecoveryReads(finishCalls));
        var results = Mono.zip(
            recovery.recoverCompleted(running, hash(31), 12, 7, NOW.plusSeconds(2)).subscribeOn(Schedulers.parallel()),
            recovery.recoverCompleted(running, hash(31), 12, 7, NOW.plusSeconds(3)).subscribeOn(Schedulers.parallel())
        ).block(java.time.Duration.ofSeconds(15));
        assertThat(results).isNotNull();
        assertThat(finishCalls.get()).isEqualTo(2);
        var completed = results.getT1();
        assertThat(results.getT2()).isEqualTo(completed);
        assertThat(completed.status()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(completed.outputFingerprint()).isEqualTo(hash(31));
        assertThat(completed.completedAt()).isIn(NOW.plusSeconds(2), NOW.plusSeconds(3));
        assertThat(coordinator().recoverCompleted(running, hash(31), 12, 7, NOW.plusSeconds(4)).block())
            .isEqualTo(completed);
        assertThat(coordinator().recoverCompleted(completed, hash(31), 12, 7, NOW.plusSeconds(5)).block())
            .isEqualTo(completed);
        assertThat(count("SELECT count(*) FROM push_semantic_stage_attempts")).isOne();
        assertThat(count("SELECT count(*) FROM push_semantic_budget_reservations")).isOne();
        assertThat(count("SELECT sum(input_tokens) FROM push_semantic_stage_attempts")).isEqualTo(12);
        assertThat(count("SELECT sum(output_tokens) FROM push_semantic_stage_attempts")).isEqualTo(7);
    }

    @Test
    void completedRecoveryCasRaceRejectsDifferentOutputAndPreservesWinner() {
        var running = prepareRunning();
        var finishCalls = new AtomicInteger();
        var recovery = coordinator(synchronizedRecoveryReads(finishCalls));
        var results = Mono.zip(
            recovery.recoverCompleted(running, hash(31), 12, 7, NOW.plusSeconds(2)).materialize(),
            recovery.recoverCompleted(running, hash(32), 12, 7, NOW.plusSeconds(3)).materialize()
        ).block(java.time.Duration.ofSeconds(15));
        assertThat(results).isNotNull();
        assertThat(finishCalls.get()).isEqualTo(2);
        assertThat(List.of(results.getT1(), results.getT2()).stream().filter(signal -> signal.isOnNext()).count()).isOne();
        assertThat(List.of(results.getT1(), results.getT2()).stream().filter(signal -> signal.isOnError()).count()).isOne();
        var winner = results.getT1().isOnNext() ? results.getT1().get() : results.getT2().get();
        assertThat(attempts.find(running.attemptId()).block()).isEqualTo(winner);
        assertThatThrownBy(() -> coordinator().recoverCompleted(running, winner.outputFingerprint(), 13, 7,
            NOW.plusSeconds(4)).block()).hasMessageContaining("outcome mismatch");
        assertThat(attempts.find(running.attemptId()).block()).isEqualTo(winner);
    }

    @Test
    void completedRecoveryCannotOverwriteConcurrentInterruptedFailure() {
        var running = prepareRunning();
        var port = mock(PushSemanticStageAttemptPort.class);
        when(port.find(any())).thenAnswer(call -> attempts.find(call.getArgument(0)));
        when(port.finish(any())).thenAnswer(call ->
            // Another owner terminalizes after our RUNNING read, before our CAS.
            coordinator().recoverInterrupted(running, 12, 7, NOW.plusSeconds(2))
                .then(attempts.finish(call.getArgument(0))));
        assertThatThrownBy(() -> coordinator(port).recoverCompleted(running, hash(31), 12, 7,
            NOW.plusSeconds(3)).block()).isInstanceOf(IllegalStateException.class);
        var failed = attempts.find(running.attemptId()).block();
        assertThat(failed.status()).isEqualTo(AttemptStatus.FAILED);
        assertThat(failed.failureReason()).isEqualTo(FailureReason.UNKNOWN_RUNTIME_FAILURE);
        assertThat(failed.inputTokens()).isEqualTo(12);
        assertThat(failed.outputTokens()).isEqualTo(7);
        assertThatThrownBy(() -> coordinator().recoverCompleted(running, hash(31), 12, 7,
            NOW.plusSeconds(4)).block()).hasMessageContaining("outcome mismatch");
        assertThat(attempts.find(running.attemptId()).block()).isEqualTo(failed);
    }

    private static PushSemanticStageAttempt prepareRunning() {
        var first = attempt(1);
        attempts.putQueuedIfAbsent(first).block();
        assertThat(budgets.reserve(reservation(first)).block().accepted()).isTrue();
        return attempts.markRunning(first.start(NOW.plusSeconds(1))).block();
    }

    private static PushSemanticStageAttemptPort synchronizedRecoveryReads(AtomicInteger finishCalls) {
        var port = mock(PushSemanticStageAttemptPort.class);
        var reads = new AtomicInteger();
        Sinks.Empty<Void> bothRead = Sinks.empty();
        when(port.find(any())).thenAnswer(call -> attempts.find(call.getArgument(0)).flatMap(stored -> {
            if (reads.incrementAndGet() == 2) bothRead.tryEmitEmpty();
            return bothRead.asMono().thenReturn(stored);
        }));
        when(port.finish(any())).thenAnswer(call -> {
            finishCalls.incrementAndGet();
            return attempts.finish(call.getArgument(0));
        });
        return port;
    }

    private static PushSemanticStageRuntimeCoordinator coordinator() {
        return coordinator(attempts);
    }

    private static PushSemanticStageRuntimeCoordinator coordinator(PushSemanticStageAttemptPort port) {
        return new PushSemanticStageRuntimeCoordinator(
            port,
            budgets,
            new PushSemanticRetryPolicy(),
            new PushSemanticCircuitBreaker(),
            com.svedentsov.qa.pushquality.application.PushQualityPortTestDoubles.metrics()
        );
    }

    private static PushSemanticStageAttempt attempt(int number) {
        return PushSemanticStageAttempt.queued(
            BATCH,
            EXECUTION,
            ROW_EVALUATION,
            SemanticTaskType.CLAIM_EXTRACT,
            null,
            number,
            MODEL_FINGERPRINT,
            VERSIONS,
            INPUT_FINGERPRINT,
            NOW
        );
    }

    private static ReservationCommand reservation(
        PushSemanticStageAttempt attempt
    ) {
        return new ReservationCommand(
            PROJECT,
            RUN,
            attempt.rowEvaluationId(),
            attempt.semanticBatchId(),
            attempt.semanticExecutionId(),
            attempt.attemptId(),
            attempt.taskType(),
            100,
            20
        );
    }

    private static CircuitKey circuitKey() {
        return new CircuitKey(hash(21), MODEL_FINGERPRINT);
    }

    private static long count(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }

    private static UUID uuid(long value) {
        return new UUID(0L, value);
    }

    private static String hash(long value) {
        return "%064x".formatted(value);
    }

    private static final String SCHEMA = """
        CREATE TABLE push_row_evaluations (
            id UUID PRIMARY KEY,
            project_id UUID NOT NULL,
            source_run_id UUID NOT NULL
        );

        CREATE TABLE push_semantic_batches (
            id UUID PRIMARY KEY,
            project_id UUID NOT NULL,
            run_id UUID NOT NULL
        );

        CREATE TABLE push_semantic_stage_attempts (
            id UUID PRIMARY KEY,
            project_id UUID NOT NULL,
            run_id UUID NOT NULL,
            semantic_batch_id UUID NOT NULL,
            semantic_execution_id UUID NOT NULL,
            row_evaluation_id UUID NOT NULL,
            semantic_task_type VARCHAR(80) NOT NULL,
            candidate_ref VARCHAR(160),
            evaluator_version_id UUID,
            attempt_number INTEGER NOT NULL,
            status VARCHAR(32) NOT NULL,
            model_fingerprint VARCHAR(64) NOT NULL,
            prompt_version VARCHAR(160) NOT NULL,
            rubric_version VARCHAR(160) NOT NULL,
            output_schema_version VARCHAR(160) NOT NULL,
            input_fingerprint VARCHAR(64) NOT NULL,
            output_fingerprint VARCHAR(64),
            failure_reason_code VARCHAR(80),
            input_tokens INTEGER NOT NULL DEFAULT 0,
            output_tokens INTEGER NOT NULL DEFAULT 0,
            latency_millis BIGINT NOT NULL DEFAULT 0,
            started_at TIMESTAMPTZ NOT NULL,
            completed_at TIMESTAMPTZ,
            CONSTRAINT uq_semantic_attempt_number UNIQUE (
                row_evaluation_id, semantic_task_type,
                candidate_ref, attempt_number
            )
        );

        CREATE OR REPLACE FUNCTION bind_test_semantic_attempt_scope()
        RETURNS TRIGGER
        LANGUAGE plpgsql
        AS $scope$
        DECLARE
            batch_project UUID;
            batch_run UUID;
            row_project UUID;
            row_run UUID;
        BEGIN
            SELECT project_id, run_id
              INTO batch_project, batch_run
              FROM push_semantic_batches
             WHERE id = NEW.semantic_batch_id;
            SELECT project_id, source_run_id
              INTO row_project, row_run
              FROM push_row_evaluations
             WHERE id = NEW.row_evaluation_id;
            IF batch_project IS NULL
               OR row_project IS NULL
               OR batch_project <> row_project
               OR batch_run <> row_run THEN
                RAISE EXCEPTION 'semantic attempt scope is invalid'
                    USING ERRCODE = '23514';
            END IF;
            NEW.project_id := batch_project;
            NEW.run_id := batch_run;
            RETURN NEW;
        END
        $scope$;

        CREATE TRIGGER trg_bind_test_semantic_attempt_scope
            BEFORE INSERT ON push_semantic_stage_attempts
            FOR EACH ROW
            EXECUTE FUNCTION bind_test_semantic_attempt_scope();

        CREATE TABLE push_semantic_budget_scopes (
            project_id UUID NOT NULL,
            run_id UUID NOT NULL,
            budget_started_at TIMESTAMPTZ NOT NULL,
            created_at TIMESTAMPTZ NOT NULL,
            PRIMARY KEY (project_id, run_id)
        );

        CREATE TABLE push_semantic_budget_reservations (
            attempt_id UUID PRIMARY KEY,
            project_id UUID NOT NULL,
            run_id UUID NOT NULL,
            row_evaluation_id UUID NOT NULL,
            semantic_batch_id UUID NOT NULL,
            semantic_execution_id UUID NOT NULL,
            semantic_task_type VARCHAR(80) NOT NULL,
            reserved_input_tokens INTEGER NOT NULL,
            reserved_output_tokens INTEGER NOT NULL,
            reserved_at TIMESTAMPTZ NOT NULL
        );

        CREATE OR REPLACE FUNCTION
            reserve_push_semantic_budget_attempt_schema_aware(
                p_project_id UUID,
                p_run_id UUID,
                p_row_evaluation_id UUID,
                p_semantic_batch_id UUID,
                p_semantic_execution_id UUID,
                p_attempt_id UUID,
                p_semantic_task_type VARCHAR,
                p_reserved_input_tokens INTEGER,
                p_reserved_output_tokens INTEGER
            )
        RETURNS TABLE (
            decision VARCHAR,
            replay BOOLEAN,
            budget_started_at TIMESTAMPTZ,
            run_reserved_calls INTEGER,
            run_configurable_evaluator_calls INTEGER,
            run_reserved_tokens BIGINT,
            run_actual_input_tokens BIGINT,
            run_actual_output_tokens BIGINT,
            run_telemetry_attempts INTEGER,
            row_reserved_calls INTEGER,
            row_reserved_tokens BIGINT,
            row_verifier_calls INTEGER,
            row_configurable_evaluator_calls INTEGER,
            row_actual_input_tokens BIGINT,
            row_actual_output_tokens BIGINT,
            row_telemetry_attempts INTEGER
        )
        LANGUAGE plpgsql
        AS $budget$
        DECLARE
            existing_matches BOOLEAN;
            scope_now TIMESTAMPTZ := statement_timestamp();
            requested_tokens BIGINT :=
                p_reserved_input_tokens::BIGINT
                + p_reserved_output_tokens::BIGINT;
        BEGIN
            PERFORM pg_advisory_xact_lock(hashtextextended(
                'push-semantic-budget:' || p_project_id::TEXT
                    || ':' || p_run_id::TEXT,
                510
            ));

            SELECT ROW(
                reservation.project_id,
                reservation.run_id,
                reservation.row_evaluation_id,
                reservation.semantic_batch_id,
                reservation.semantic_execution_id,
                reservation.semantic_task_type,
                reservation.reserved_input_tokens,
                reservation.reserved_output_tokens
            ) = ROW(
                p_project_id,
                p_run_id,
                p_row_evaluation_id,
                p_semantic_batch_id,
                p_semantic_execution_id,
                p_semantic_task_type,
                p_reserved_input_tokens,
                p_reserved_output_tokens
            )
              INTO existing_matches
              FROM push_semantic_budget_reservations reservation
             WHERE reservation.attempt_id = p_attempt_id;

            IF existing_matches IS FALSE THEN
                RAISE EXCEPTION 'semantic budget idempotency mismatch'
                    USING ERRCODE = '23514';
            END IF;

            IF existing_matches IS NULL THEN
                IF NOT EXISTS (
                    SELECT 1
                      FROM push_semantic_stage_attempts attempt
                     WHERE attempt.id = p_attempt_id
                       AND attempt.project_id = p_project_id
                       AND attempt.run_id = p_run_id
                       AND attempt.row_evaluation_id = p_row_evaluation_id
                       AND attempt.semantic_batch_id = p_semantic_batch_id
                       AND attempt.semantic_execution_id =
                           p_semantic_execution_id
                       AND attempt.semantic_task_type =
                           p_semantic_task_type
                       AND attempt.status = 'QUEUED'
                ) THEN
                    RAISE EXCEPTION 'semantic budget binding is invalid'
                        USING ERRCODE = '23514';
                END IF;
                INSERT INTO push_semantic_budget_scopes(
                    project_id, run_id, budget_started_at, created_at
                ) VALUES (
                    p_project_id, p_run_id, scope_now, scope_now
                ) ON CONFLICT (project_id, run_id) DO NOTHING;
            END IF;

            SELECT scope.budget_started_at,
                   COUNT(reservation.attempt_id)::INTEGER,
                   COUNT(reservation.attempt_id) FILTER (
                       WHERE reservation.semantic_task_type =
                           'CONFIGURABLE_EVALUATOR_EXECUTE'
                   )::INTEGER,
                   COALESCE(SUM(
                       reservation.reserved_input_tokens::BIGINT
                       + reservation.reserved_output_tokens::BIGINT
                   ), 0)::BIGINT,
                   0::BIGINT,
                   0::BIGINT,
                   0::INTEGER,
                   COUNT(reservation.attempt_id) FILTER (
                       WHERE reservation.row_evaluation_id =
                           p_row_evaluation_id
                   )::INTEGER,
                   COALESCE(SUM(
                       reservation.reserved_input_tokens::BIGINT
                       + reservation.reserved_output_tokens::BIGINT
                   ) FILTER (
                       WHERE reservation.row_evaluation_id =
                           p_row_evaluation_id
                   ), 0)::BIGINT,
                   COUNT(reservation.attempt_id) FILTER (
                       WHERE reservation.row_evaluation_id =
                           p_row_evaluation_id
                         AND reservation.semantic_task_type =
                           'FINDING_VERIFY'
                   )::INTEGER,
                   COUNT(reservation.attempt_id) FILTER (
                       WHERE reservation.row_evaluation_id =
                           p_row_evaluation_id
                         AND reservation.semantic_task_type =
                           'CONFIGURABLE_EVALUATOR_EXECUTE'
                   )::INTEGER,
                   0::BIGINT,
                   0::BIGINT,
                   0::INTEGER
              INTO budget_started_at,
                   run_reserved_calls,
                   run_configurable_evaluator_calls,
                   run_reserved_tokens,
                   run_actual_input_tokens,
                   run_actual_output_tokens,
                   run_telemetry_attempts,
                   row_reserved_calls,
                   row_reserved_tokens,
                   row_verifier_calls,
                   row_configurable_evaluator_calls,
                   row_actual_input_tokens,
                   row_actual_output_tokens,
                   row_telemetry_attempts
              FROM push_semantic_budget_scopes scope
              LEFT JOIN push_semantic_budget_reservations reservation
                ON reservation.project_id = scope.project_id
               AND reservation.run_id = scope.run_id
             WHERE scope.project_id = p_project_id
               AND scope.run_id = p_run_id
             GROUP BY scope.budget_started_at;

            IF existing_matches IS TRUE THEN
                decision := 'ACCEPTED';
                replay := TRUE;
                RETURN NEXT;
                RETURN;
            END IF;

            decision := CASE
                WHEN run_reserved_calls >= 2
                    THEN 'RUN_CALL_BUDGET_EXHAUSTED'
                ELSE 'ACCEPTED'
            END;
            replay := FALSE;
            IF decision <> 'ACCEPTED' THEN
                RETURN NEXT;
                RETURN;
            END IF;

            INSERT INTO push_semantic_budget_reservations(
                attempt_id, project_id, run_id, row_evaluation_id,
                semantic_batch_id, semantic_execution_id,
                semantic_task_type, reserved_input_tokens,
                reserved_output_tokens, reserved_at
            ) VALUES (
                p_attempt_id, p_project_id, p_run_id,
                p_row_evaluation_id, p_semantic_batch_id,
                p_semantic_execution_id, p_semantic_task_type,
                p_reserved_input_tokens, p_reserved_output_tokens,
                scope_now
            );
            run_reserved_calls := run_reserved_calls + 1;
            run_reserved_tokens := run_reserved_tokens + requested_tokens;
            row_reserved_calls := row_reserved_calls + 1;
            row_reserved_tokens := row_reserved_tokens + requested_tokens;
            IF p_semantic_task_type = 'FINDING_VERIFY' THEN
                row_verifier_calls := row_verifier_calls + 1;
            END IF;
            IF p_semantic_task_type =
               'CONFIGURABLE_EVALUATOR_EXECUTE' THEN
                run_configurable_evaluator_calls :=
                    run_configurable_evaluator_calls + 1;
                row_configurable_evaluator_calls :=
                    row_configurable_evaluator_calls + 1;
            END IF;
            RETURN NEXT;
        END
        $budget$;
        """;
}
