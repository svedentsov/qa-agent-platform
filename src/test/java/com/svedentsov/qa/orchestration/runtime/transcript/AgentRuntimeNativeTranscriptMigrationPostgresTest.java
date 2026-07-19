package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Flux;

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
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class AgentRuntimeNativeTranscriptMigrationPostgresTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static DatabaseClient database;
    private AgentRuntimeTranscriptRepository repository;

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("native_transcript")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void createSchema() throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            execute(connection, "CREATE TABLE chat_sessions(session_id UUID PRIMARY KEY)");
            execute(connection, """
                    CREATE TABLE chat_messages(
                        id UUID PRIMARY KEY,
                        session_id UUID NOT NULL REFERENCES chat_sessions(session_id),
                        role VARCHAR(50) NOT NULL,
                        UNIQUE(session_id, id)
                    )
                    """);
            execute(connection, """
                    CREATE TABLE async_tasks(
                        id UUID PRIMARY KEY,
                        status VARCHAR(50) NOT NULL,
                        error_message TEXT,
                        updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_chat_branches(
                        branch_id UUID PRIMARY KEY,
                        session_id UUID NOT NULL REFERENCES chat_sessions(session_id),
                        active BOOLEAN NOT NULL,
                        UNIQUE(session_id, branch_id)
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_runtime_evidence(
                        evidence_id UUID PRIMARY KEY,
                        run_id UUID NOT NULL,
                        session_id UUID NOT NULL,
                        branch_id UUID NOT NULL,
                        turn_id UUID NOT NULL,
                        tool_call_id UUID NOT NULL
                    )
                    """);
            applyMigration(connection, "/db/migration/V332__Create_agent_runtime_native_transcript.sql");
        }
        database = DatabaseClient.create(new PostgresqlConnectionFactory(
                PostgresqlConnectionConfiguration.builder()
                        .host(postgres.getHost())
                        .port(postgres.getFirstMappedPort())
                        .database(postgres.getDatabaseName())
                        .username(postgres.getUsername())
                        .password(postgres.getPassword())
                        .build()
        ));
    }

    @BeforeEach
    void clear() throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, """
                    TRUNCATE agent_runtime_native_events, agent_runtime_native_runs,
                             agent_runtime_evidence, agent_chat_branches,
                             chat_messages, async_tasks, chat_sessions CASCADE
                    """);
        }
        repository = new AgentRuntimeTranscriptRepository(
                database,
                namespace -> UUID.randomUUID());
    }

    @Test
    void activeRunAndDirectEventsCannotBeDeletedButTerminalRetentionCascades() throws SQLException {
        Coordinates ids = coordinates();
        try (Connection connection = connection()) {
            insertCoordinates(connection, ids);
            insertRun(connection, ids, "{\"request\":{}}");
            execute(connection, "UPDATE agent_runtime_native_runs SET next_sequence = 1 WHERE run_id = '" + ids.run() + "'");
            insertEvent(connection, ids, 1, "RUN_STARTED", "{\"status\":\"RUNNING\"}", "{}");

            assertThatThrownBy(() -> execute(connection,
                    "DELETE FROM agent_runtime_native_events WHERE run_id = '" + ids.run() + "'"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");
            assertThatThrownBy(() -> execute(connection,
                    "DELETE FROM agent_runtime_native_runs WHERE run_id = '" + ids.run() + "'"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("active agent runtime native run");

            execute(connection, """
                    UPDATE agent_runtime_native_runs
                       SET status = 'COMPLETED', terminal_at = now(), next_sequence = 2
                     WHERE run_id = '%s'
                    """.formatted(ids.run()));
            insertEvent(connection, ids, 2, "RUN_TERMINAL", "{\"status\":\"COMPLETED\"}", "{}");

            execute(connection, "DELETE FROM agent_runtime_native_runs WHERE run_id = '" + ids.run() + "'");
            assertThat(count(connection, "agent_runtime_native_runs")).isZero();
            assertThat(count(connection, "agent_runtime_native_events")).isZero();
        }
    }

    @Test
    void databaseRejectsForbiddenKeysInSeedPayloadAndProviderUsage() throws SQLException {
        Coordinates ids = coordinates();
        try (Connection connection = connection()) {
            insertCoordinates(connection, ids);
            assertThatThrownBy(() -> insertRun(
                    connection,
                    ids,
                    "{\"request\":{\"nested\":[{\"storageUri\":\"s3://private\"}]}}"
            )).isInstanceOf(SQLException.class);

            insertRun(connection, ids, "{\"request\":{\"query\":\"safe\"}}");
            execute(connection, "UPDATE agent_runtime_native_runs SET next_sequence = 1 WHERE run_id = '" + ids.run() + "'");

            assertThatThrownBy(() -> insertEvent(
                    connection, ids, 1, "RUN_STARTED", "{\"details\":{\"ownerId\":\"internal\"}}", "{}"
            )).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> insertEvent(
                    connection, ids, 1, "RUN_STARTED", "{\"status\":\"RUNNING\"}", "{\"authorization\":\"secret\"}"
            )).isInstanceOf(SQLException.class);

            insertEvent(connection, ids, 1, "RUN_STARTED", "{\"status\":\"RUNNING\"}",
                    "{\"promptTokens\":3,\"completionTokens\":2}");
            assertThat(count(connection, "agent_runtime_native_events")).isEqualTo(1);
        }
    }

    @Test
    void runUpdateRemainsValidWhenClientClockIsAheadOfDatabaseClock() throws SQLException {
        Coordinates ids = coordinates();
        Instant clientTimestamp = Instant.now().plusSeconds(5);
        try (Connection connection = connection()) {
            insertCoordinates(connection, ids);
            insertRun(connection, ids, "{\"request\":{\"query\":\"safe\"}}", clientTimestamp);

            execute(connection, "UPDATE agent_runtime_native_runs SET next_sequence = 1 WHERE run_id = '"
                    + ids.run() + "'");

            try (var statement = connection.prepareStatement("""
                    SELECT created_at, updated_at, next_sequence
                      FROM agent_runtime_native_runs
                     WHERE run_id = ?
                    """)) {
                statement.setObject(1, ids.run());
                try (ResultSet result = statement.executeQuery()) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getObject("updated_at", OffsetDateTime.class))
                            .isAfterOrEqualTo(result.getObject("created_at", OffsetDateTime.class));
                    assertThat(result.getLong("next_sequence")).isEqualTo(1L);
                }
            }
        }
    }

    @Test
    void repositorySerializesConcurrentDecisionAndRollsBackForgedEvidenceObservation() throws SQLException {
        Coordinates ids = coordinates();
        try (Connection connection = connection()) {
            insertCoordinates(connection, ids);
        }
        AgentRuntimeCorrelationIds toolCorrelation = correlation(ids).withNewToolCallId();
        repository.insertRun(
                toolCorrelation.withoutToolCallId(), "AGENT", "b".repeat(64), "{\"request\":{}}"
        ).block(TIMEOUT);
        repository.appendRunStarted(
                toolCorrelation.withoutToolCallId(), "{\"status\":\"RUNNING\"}"
        ).block(TIMEOUT);

        String decisionPayload = """
                {"iteration":0,"decision":{"type":"SOURCE_READ","arguments":{}}}
                """.trim();
        List<Optional<AgentRuntimeNativeEventRecord>> concurrent = Flux.merge(
                        repository.appendDecision(
                                toolCorrelation, "SOURCE_READ", AgentRuntimeActionSafety.PURE_READ,
                                "same-idempotency-key", decisionPayload, "{}"
                        ).map(Optional::of)
                                .defaultIfEmpty(Optional.<AgentRuntimeNativeEventRecord>empty())
                                .onErrorReturn(Optional.empty()),
                        repository.appendDecision(
                                toolCorrelation, "SOURCE_READ", AgentRuntimeActionSafety.PURE_READ,
                                "same-idempotency-key", decisionPayload, "{}"
                        ).map(Optional::of)
                                .defaultIfEmpty(Optional.<AgentRuntimeNativeEventRecord>empty())
                                .onErrorReturn(Optional.empty())
                )
                .collectList()
                .block(TIMEOUT);

        assertThat(concurrent).filteredOn(Optional::isPresent).hasSize(1);
        assertThat(repository.findEvents(ids.run()).collectList().block(TIMEOUT))
                .extracting(AgentRuntimeNativeEventRecord::sequence)
                .containsExactly(1L, 2L);

        UUID forgedEvidence = UUID.randomUUID();
        assertThatThrownBy(() -> repository.appendObservation(
                        toolCorrelation, 0, 0, "SUCCESS", null,
                        "{\"iteration\":0,\"observation\":{\"status\":\"SUCCESS\"}}",
                        "{}", List.of(forgedEvidence), false
                ).block(TIMEOUT))
                .isInstanceOf(RuntimeException.class);

        AgentRuntimeNativeRunRecord afterRollback = repository.findRun(ids.run()).block(TIMEOUT);
        assertThat(afterRollback).isNotNull();
        assertThat(afterRollback.iteration()).isZero();
        assertThat(afterRollback.nextSequence()).isEqualTo(2);

        try (Connection connection = connection()) {
            execute(connection, """
                    INSERT INTO agent_runtime_evidence(
                        evidence_id, run_id, session_id, branch_id, turn_id, tool_call_id
                    ) VALUES ('%s', '%s', '%s', '%s', '%s', '%s')
                    """.formatted(
                    forgedEvidence, ids.run(), ids.session(), ids.branch(), ids.turn(),
                    toolCorrelation.toolCallId()
            ));
        }
        AgentRuntimeNativeEventRecord observation = repository.appendObservation(
                toolCorrelation, 0, 0, "SUCCESS", null,
                "{\"iteration\":0,\"observation\":{\"status\":\"SUCCESS\"}}",
                "{}", List.of(forgedEvidence), false
        ).block(TIMEOUT);
        assertThat(observation).isNotNull();
        assertThat(observation.sequence()).isEqualTo(3);
        AgentRuntimeNativeRunRecord committed = repository.findRun(ids.run()).block(TIMEOUT);
        assertThat(committed.iteration()).isEqualTo(1);
        assertThat(committed.nextSequence()).isEqualTo(3);
    }

    @Test
    void taskCancellationAtomicallyAppendsOneTerminalEventAndIsIdempotent() throws SQLException {
        Coordinates ids = coordinates();
        try (Connection connection = connection()) {
            insertCoordinates(connection, ids);
        }
        AgentRuntimeCorrelationIds correlation = correlation(ids);
        repository.insertRun(
                correlation,
                "AGENT",
                "b".repeat(64),
                "{\"request\":{}}"
        ).block(TIMEOUT);
        repository.appendRunStarted(correlation, "{\"status\":\"RUNNING\"}").block(TIMEOUT);

        List<AgentRuntimeNativeEventRecord> first = repository.completeRunsForTask(
                        ids.task(),
                        AgentRuntimeNativeRunStatus.CANCELLED,
                        "Пользователь остановил выполнение.",
                        "CANCELLED",
                        "{\"status\":\"CANCELLED\"}"
                )
                .collectList()
                .block(TIMEOUT);
        List<AgentRuntimeNativeEventRecord> duplicate = repository.completeRunsForTask(
                        ids.task(),
                        AgentRuntimeNativeRunStatus.CANCELLED,
                        "Пользователь остановил выполнение.",
                        "CANCELLED",
                        "{\"status\":\"CANCELLED\"}"
                )
                .collectList()
                .block(TIMEOUT);

        assertThat(first)
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.eventType()).isEqualTo(AgentRuntimeNativeEventType.RUN_TERMINAL);
                    assertThat(event.outcomeStatus()).isEqualTo("CANCELLED");
                    assertThat(event.failureCode()).isEqualTo("CANCELLED");
                    assertThat(event.sequence()).isEqualTo(2L);
                });
        assertThat(duplicate).isEmpty();

        AgentRuntimeNativeRunRecord cancelled = repository.findRun(ids.run()).block(TIMEOUT);
        assertThat(cancelled).isNotNull();
        assertThat(cancelled.status()).isEqualTo(AgentRuntimeNativeRunStatus.CANCELLED);
        assertThat(cancelled.failureCode()).isEqualTo("CANCELLED");
        assertThat(cancelled.terminalAt()).isNotNull();
        assertThat(cancelled.nextSequence()).isEqualTo(2L);
        assertThat(repository.findEvents(ids.run()).collectList().block(TIMEOUT))
                .extracting(AgentRuntimeNativeEventRecord::eventType)
                .containsExactly(
                        AgentRuntimeNativeEventType.RUN_STARTED,
                        AgentRuntimeNativeEventType.RUN_TERMINAL
                );
    }

    @Test
    void recoverySelectionAndClaimRequireStalenessAndAnActiveNonCancellingTask() throws SQLException {
        Coordinates cancelled = coordinates();
        Coordinates cancellationRequested = coordinates();
        Coordinates fresh = coordinates();
        Coordinates stale = coordinates();
        Coordinates claimRace = coordinates();
        Instant old = Instant.now().minusSeconds(600);
        Instant staleBefore = Instant.now().minusSeconds(60);
        try (Connection connection = connection()) {
            insertCoordinates(connection, cancelled);
            insertRun(connection, cancelled, "{\"request\":{}}", old);
            updateTaskStatus(connection, cancelled, "CANCELLED");

            insertCoordinates(connection, cancellationRequested);
            insertRun(connection, cancellationRequested, "{\"request\":{}}", old);
            updateTaskStatus(connection, cancellationRequested, "CANCELLATION_REQUESTED");

            insertCoordinates(connection, fresh);
            insertRun(connection, fresh, "{\"request\":{}}");

            insertCoordinates(connection, stale);
            insertRun(connection, stale, "{\"request\":{}}", old);

            insertCoordinates(connection, claimRace);
            insertRun(connection, claimRace, "{\"request\":{}}", old);
        }

        List<AgentRuntimeNativeRunRecord> recoverable = repository.findRecoverable(
                        10, staleBefore
                )
                .collectList()
                .block(TIMEOUT);
        assertThat(recoverable)
                .extracting(AgentRuntimeNativeRunRecord::runId)
                .containsExactlyInAnyOrder(stale.run(), claimRace.run());

        Optional<AgentRuntimeNativeRunRecord> cancelledClaim = repository.claimRecovery(
                        cancelled.run(),
                        "postgres-test",
                        UUID.randomUUID(),
                        staleBefore,
                        Instant.now().plusSeconds(120)
                )
                .blockOptional(TIMEOUT);
        assertThat(cancelledClaim).isEmpty();

        Optional<AgentRuntimeNativeRunRecord> cancellationRequestedClaim = repository.claimRecovery(
                        cancellationRequested.run(), "postgres-test", UUID.randomUUID(),
                        staleBefore, Instant.now().plusSeconds(120)
                )
                .blockOptional(TIMEOUT);
        assertThat(cancellationRequestedClaim).isEmpty();

        Optional<AgentRuntimeNativeRunRecord> freshClaim = repository.claimRecovery(
                        fresh.run(), "postgres-test", UUID.randomUUID(),
                        staleBefore, Instant.now().plusSeconds(120)
                )
                .blockOptional(TIMEOUT);
        assertThat(freshClaim).isEmpty();

        UUID staleToken = UUID.randomUUID();
        AgentRuntimeNativeRunRecord claimed = repository.claimRecovery(
                        stale.run(), "postgres-test", staleToken,
                        staleBefore, Instant.now().plusSeconds(120)
                )
                .block(TIMEOUT);
        assertThat(claimed).isNotNull();
        assertThat(claimed.status()).isEqualTo(AgentRuntimeNativeRunStatus.RESUME_PENDING);
        AgentRuntimeNativeRunRecord resumed = repository.resumeClaimedRun(stale.run(), staleToken)
                .block(TIMEOUT);
        assertThat(resumed).isNotNull();
        assertThat(resumed.status()).isEqualTo(AgentRuntimeNativeRunStatus.RUNNING);
        assertThat(resumed.leaseToken()).isEqualTo(staleToken);
        assertThat(repository.releaseRecoveryLease(stale.run(), staleToken).block(TIMEOUT))
                .isEqualTo(1L);
        assertThat(repository.findRun(stale.run()).block(TIMEOUT).leaseToken()).isNull();

        try (Connection connection = connection()) {
            // The task can become terminal after discovery but before the recovery CAS.
            updateTaskStatus(connection, claimRace, "COMPLETED");
        }
        Optional<AgentRuntimeNativeRunRecord> racedClaim = repository.claimRecovery(
                        claimRace.run(),
                        "postgres-test",
                        UUID.randomUUID(),
                        staleBefore,
                        Instant.now().plusSeconds(120)
                )
                .blockOptional(TIMEOUT);
        assertThat(racedClaim).isEmpty();

        assertThat(repository.findRun(cancelled.run()).block(TIMEOUT))
                .satisfies(run -> {
                    assertThat(run.status()).isEqualTo(AgentRuntimeNativeRunStatus.RUNNING);
                    assertThat(run.leaseToken()).isNull();
                });
        assertThat(repository.findRun(claimRace.run()).block(TIMEOUT))
                .satisfies(run -> {
                    assertThat(run.status()).isEqualTo(AgentRuntimeNativeRunStatus.RUNNING);
                    assertThat(run.leaseToken()).isNull();
                });
    }

    @Test
    void staleRecoveryTokenCannotTerminalizeAfterAnotherWorkerClaimsLease() throws SQLException {
        Coordinates ids = coordinates();
        Instant old = Instant.now().minusSeconds(600);
        try (Connection connection = connection()) {
            insertCoordinates(connection, ids);
            insertRun(connection, ids, "{\"request\":{}}", old);
            execute(connection, "UPDATE agent_runtime_native_runs SET next_sequence = 1 WHERE run_id = '"
                    + ids.run() + "'");
            insertEvent(connection, ids, 1, "RUN_STARTED", "{\"status\":\"RUNNING\"}", "{}");
        }
        AgentRuntimeCorrelationIds correlation = correlation(ids);
        UUID staleToken = UUID.randomUUID();
        UUID winnerToken = UUID.randomUUID();
        Instant discoveryCutoff = Instant.now().plusSeconds(5);
        assertThat(repository.claimRecovery(
                ids.run(), "worker-1", staleToken, discoveryCutoff, Instant.now().plusSeconds(120)
        ).block(TIMEOUT)).isNotNull();
        assertThat(repository.resumeClaimedRun(ids.run(), staleToken).block(TIMEOUT).leaseToken())
                .isEqualTo(staleToken);

        try (Connection connection = connection()) {
            execute(connection, """
                    UPDATE agent_runtime_native_runs
                       SET lease_expires_at = now() - interval '1 second'
                     WHERE run_id = '%s'
                    """.formatted(ids.run()));
        }

        assertThat(repository.claimRecovery(
                ids.run(), "worker-2", winnerToken, discoveryCutoff, Instant.now().plusSeconds(120)
        ).block(TIMEOUT)).isNotNull();
        assertThat(repository.resumeClaimedRun(ids.run(), winnerToken).block(TIMEOUT).leaseToken())
                .isEqualTo(winnerToken);

        assertThat(repository.completeRunFenced(
                correlation, AgentRuntimeNativeRunStatus.COMPLETED, "stale", null,
                "{\"status\":\"COMPLETED\"}", staleToken
        ).blockOptional(TIMEOUT)).isEmpty();
        assertThat(repository.findRun(ids.run()).block(TIMEOUT))
                .satisfies(run -> {
                    assertThat(run.status()).isEqualTo(AgentRuntimeNativeRunStatus.RUNNING);
                    assertThat(run.leaseToken()).isEqualTo(winnerToken);
                });

        assertThat(repository.completeRunFenced(
                correlation, AgentRuntimeNativeRunStatus.COMPLETED, "winner", null,
                "{\"status\":\"COMPLETED\"}", winnerToken
        ).block(TIMEOUT)).isNotNull();
        assertThat(repository.findEvents(ids.run()).collectList().block(TIMEOUT))
                .extracting(AgentRuntimeNativeEventRecord::eventType)
                .containsExactly(
                        AgentRuntimeNativeEventType.RUN_STARTED,
                        AgentRuntimeNativeEventType.RUN_TERMINAL
                );
    }

    @Test
    void retentionNeverDeletesUnresolvedManualRecoveryRuns() throws SQLException {
        Coordinates manual = coordinates();
        Coordinates completed = coordinates();
        Instant old = Instant.now().minus(Duration.ofDays(60));
        try (Connection connection = connection()) {
            insertCoordinates(connection, manual);
            insertCoordinates(connection, completed);
            insertTerminalRun(connection, manual, AgentRuntimeNativeRunStatus.RECOVERY_ACTION_REQUIRED, old);
            insertTerminalRun(connection, completed, AgentRuntimeNativeRunStatus.COMPLETED, old);
        }

        assertThat(repository.deleteTerminalBefore(Instant.now(), 100).block(TIMEOUT)).isEqualTo(1L);
        assertThat(repository.findRun(manual.run()).block(TIMEOUT))
                .extracting(AgentRuntimeNativeRunRecord::status)
                .isEqualTo(AgentRuntimeNativeRunStatus.RECOVERY_ACTION_REQUIRED);
        assertThat(repository.findRun(completed.run()).blockOptional(TIMEOUT)).isEmpty();
    }

    @Test
    void v335RepairsCancelledTaskRunWithOneIdempotentTerminalEvent() throws SQLException {
        Coordinates cancelled = coordinates();
        Coordinates failed = coordinates();
        try (Connection connection = connection()) {
            insertCoordinates(connection, cancelled);
            insertCoordinates(connection, failed);
        }

        AgentRuntimeCorrelationIds cancelledCorrelation = correlation(cancelled);
        AgentRuntimeCorrelationIds failedCorrelation = correlation(failed);
        repository.insertRun(
                cancelledCorrelation, "AGENT", "b".repeat(64), "{\"request\":{}}"
        ).block(TIMEOUT);
        repository.appendRunStarted(
                cancelledCorrelation, "{\"status\":\"RUNNING\"}"
        ).block(TIMEOUT);
        repository.insertRun(
                failedCorrelation, "AGENT", "b".repeat(64), "{\"request\":{}}"
        ).block(TIMEOUT);
        repository.appendRunStarted(
                failedCorrelation, "{\"status\":\"RUNNING\"}"
        ).block(TIMEOUT);

        try (Connection connection = connection()) {
            updateTaskStatus(connection, cancelled, "CANCELLED");
            updateTaskStatus(connection, failed, "FAILED");
            execute(connection, """
                    UPDATE agent_runtime_native_runs
                       SET lease_owner = 'legacy-worker',
                           lease_token = '%s',
                           lease_expires_at = now() + interval '2 minutes'
                     WHERE run_id = '%s'
                    """.formatted(UUID.randomUUID(), cancelled.run()));

            applyMigration(
                    connection,
                    "/db/migration/V335__Cancel_native_runs_for_cancelled_async_tasks.sql"
            );
            // Reapplying the data repair must be a no-op.
            applyMigration(
                    connection,
                    "/db/migration/V335__Cancel_native_runs_for_cancelled_async_tasks.sql"
            );
        }

        AgentRuntimeNativeRunRecord repaired = repository.findRun(cancelled.run()).block(TIMEOUT);
        assertThat(repaired).isNotNull();
        assertThat(repaired.status()).isEqualTo(AgentRuntimeNativeRunStatus.CANCELLED);
        assertThat(repaired.failureCode()).isEqualTo("CANCELLED");
        assertThat(repaired.terminalAt()).isNotNull();
        assertThat(repaired.nextSequence()).isEqualTo(2L);
        assertThat(repaired.leaseOwner()).isNull();
        assertThat(repaired.leaseToken()).isNull();
        assertThat(repaired.leaseExpiresAt()).isNull();

        List<AgentRuntimeNativeEventRecord> repairedEvents = repository.findEvents(cancelled.run())
                .collectList()
                .block(TIMEOUT);
        assertThat(repairedEvents)
                .extracting(AgentRuntimeNativeEventRecord::eventType)
                .containsExactly(
                        AgentRuntimeNativeEventType.RUN_STARTED,
                        AgentRuntimeNativeEventType.RUN_TERMINAL
                );
        assertThat(repairedEvents)
                .filteredOn(event -> event.eventType() == AgentRuntimeNativeEventType.RUN_TERMINAL)
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.sequence()).isEqualTo(2L);
                    assertThat(event.actionSafety()).isEqualTo(AgentRuntimeActionSafety.TERMINAL);
                    assertThat(event.outcomeStatus()).isEqualTo("CANCELLED");
                    assertThat(event.failureCode()).isEqualTo("CANCELLED");
                    assertThat(event.payloadJson()).contains(
                            "\"status\"",
                            "\"CANCELLED\"",
                            "\"reason\"",
                            "\"owning_async_task_cancelled\"",
                            "\"repair\"",
                            "\"V335\""
                    );
                });

        AgentRuntimeNativeRunRecord untouched = repository.findRun(failed.run()).block(TIMEOUT);
        assertThat(untouched).isNotNull();
        assertThat(untouched.status()).isEqualTo(AgentRuntimeNativeRunStatus.RUNNING);
        assertThat(untouched.terminalAt()).isNull();
        assertThat(untouched.nextSequence()).isEqualTo(1L);
        assertThat(repository.findEvents(failed.run()).collectList().block(TIMEOUT))
                .extracting(AgentRuntimeNativeEventRecord::eventType)
                .containsExactly(AgentRuntimeNativeEventType.RUN_STARTED);
    }

    @Test
    void v339RepairsOnlyObservedExplicitTerminalContractFailureWithOneFailedTerminalEvent()
            throws SQLException {
        Coordinates eligible = coordinates();
        Coordinates ordinaryCancellation = coordinates();
        try (Connection connection = connection()) {
            insertCoordinates(connection, eligible);
            insertCoordinates(connection, ordinaryCancellation);
        }

        AgentRuntimeCorrelationIds eligibleTool = correlation(eligible).withNewToolCallId();
        AgentRuntimeCorrelationIds ordinaryTool = correlation(ordinaryCancellation).withNewToolCallId();
        appendTerminalContractFailure(eligibleTool, true);
        appendTerminalContractFailure(ordinaryTool, false);

        try (Connection connection = connection()) {
            updateTaskStatus(connection, eligible, "CANCELLED");
            updateTaskStatus(connection, ordinaryCancellation, "CANCELLED");
            applyMigration(
                    connection,
                    "/db/migration/V339__Repair_terminal_capability_failure_transcripts.sql"
            );
            // The repair is guarded by active run/task state and is therefore idempotent.
            applyMigration(
                    connection,
                    "/db/migration/V339__Repair_terminal_capability_failure_transcripts.sql"
            );
        }

        AgentRuntimeNativeRunRecord repaired = repository.findRun(eligible.run()).block(TIMEOUT);
        assertThat(repaired).isNotNull();
        assertThat(repaired.status()).isEqualTo(AgentRuntimeNativeRunStatus.FAILED);
        assertThat(repaired.failureCode()).isEqualTo("FAILED");
        assertThat(repaired.finalAnswer()).contains("tableSchema", "goal");
        assertThat(repaired.terminalAt()).isNotNull();
        assertThat(repaired.nextSequence()).isEqualTo(4L);
        assertThat(taskStatus(eligible.task())).isEqualTo("FAILED");

        List<AgentRuntimeNativeEventRecord> repairedEvents = repository.findEvents(eligible.run())
                .collectList()
                .block(TIMEOUT);
        assertThat(repairedEvents)
                .extracting(AgentRuntimeNativeEventRecord::eventType)
                .containsExactly(
                        AgentRuntimeNativeEventType.RUN_STARTED,
                        AgentRuntimeNativeEventType.DECISION_PENDING,
                        AgentRuntimeNativeEventType.OBSERVATION_COMMITTED,
                        AgentRuntimeNativeEventType.RUN_TERMINAL
                );
        assertThat(repairedEvents)
                .filteredOn(event -> event.eventType() == AgentRuntimeNativeEventType.RUN_TERMINAL)
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.sequence()).isEqualTo(4L);
                    assertThat(event.outcomeStatus()).isEqualTo("FAILED");
                    assertThat(event.failureCode()).isEqualTo("FAILED");
                    assertThat(event.payloadJson()).contains(
                            "terminal_capability_contract_failure",
                            "V339"
                    );
                });

        AgentRuntimeNativeRunRecord untouched = repository.findRun(ordinaryCancellation.run())
                .block(TIMEOUT);
        assertThat(untouched).isNotNull();
        assertThat(untouched.status()).isEqualTo(AgentRuntimeNativeRunStatus.RUNNING);
        assertThat(untouched.terminalAt()).isNull();
        assertThat(untouched.nextSequence()).isEqualTo(3L);
        assertThat(taskStatus(ordinaryCancellation.task())).isEqualTo("CANCELLED");
        assertThat(repository.findEvents(ordinaryCancellation.run()).collectList().block(TIMEOUT))
                .extracting(AgentRuntimeNativeEventRecord::eventType)
                .doesNotContain(AgentRuntimeNativeEventType.RUN_TERMINAL);
    }

    private void appendTerminalContractFailure(
            AgentRuntimeCorrelationIds toolCorrelation,
            boolean terminal
    ) {
        AgentRuntimeCorrelationIds runCorrelation = toolCorrelation.withoutToolCallId();
        repository.insertRun(
                runCorrelation,
                "AGENT",
                "b".repeat(64),
                "{\"request\":{}}"
        ).block(TIMEOUT);
        repository.appendRunStarted(runCorrelation, "{\"status\":\"RUNNING\"}").block(TIMEOUT);

        String decisionPayload = """
                {
                  "iteration": 0,
                  "decision": {
                    "type": "CALL_AGENT",
                    "target": "data-subset-masker",
                    "arguments": {
                      "terminalAnswer": %s,
                      "explicitAgentCall": true,
                      "terminalFailureReason": "EXPLICIT_AGENT_CALL_FAILURE"
                    }
                  }
                }
                """.formatted(terminal);
        String observationPayload = """
                {
                  "iteration": 0,
                  "observation": {
                    "status": "FAILURE",
                    "summary": "Missing required fields: tableSchema, goal.",
                    "details": {
                      "terminalAnswer": %s,
                      "terminalAnswerReason": "EXPLICIT_AGENT_CALL_FAILURE",
                      "contractValidation": "missing_required_fields",
                      "controlledObservation": true
                    }
                  }
                }
                """.formatted(terminal);
        repository.appendDecision(
                toolCorrelation,
                "CALL_AGENT",
                AgentRuntimeActionSafety.SIDE_EFFECT,
                "terminal-contract-" + toolCorrelation.toolCallId(),
                decisionPayload,
                "{}"
        ).block(TIMEOUT);
        repository.appendObservation(
                toolCorrelation,
                0,
                1,
                "FAILURE",
                "CAPABILITY_FAILURE",
                observationPayload,
                "{}",
                List.of(),
                false
        ).block(TIMEOUT);
    }

    private static Coordinates coordinates() {
        return new Coordinates(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID()
        );
    }

    private static AgentRuntimeCorrelationIds correlation(Coordinates ids) {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(ids.session()),
                        new AgentRuntimeCorrelationIds.BranchId(ids.branch()),
                        new AgentRuntimeCorrelationIds.TurnId(ids.turn())
                ),
                new AgentRuntimeCorrelationIds.TaskId(ids.task()),
                new AgentRuntimeCorrelationIds.RunId(ids.run()),
                null,
                null
        );
    }

    private static void insertCoordinates(Connection connection, Coordinates ids) throws SQLException {
        execute(connection, "INSERT INTO chat_sessions(session_id) VALUES ('" + ids.session() + "')");
        execute(connection, """
                INSERT INTO chat_messages(id, session_id, role)
                VALUES ('%s', '%s', 'USER')
                """.formatted(ids.turn(), ids.session()));
        execute(connection, "INSERT INTO async_tasks(id, status) VALUES ('" + ids.task() + "', 'RUNNING')");
        execute(connection, """
                INSERT INTO agent_chat_branches(branch_id, session_id, active)
                VALUES ('%s', '%s', TRUE)
                """.formatted(ids.branch(), ids.session()));
    }

    private static void insertRun(Connection connection, Coordinates ids, String seed) throws SQLException {
        insertRun(connection, ids, seed, Instant.now());
    }

    private static void insertRun(
            Connection connection,
            Coordinates ids,
            String seed,
            Instant timestamp
    ) throws SQLException {
        try (var statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_native_runs(
                    run_id, session_id, branch_id, turn_id, task_id,
                    capability_profile, toolset_fingerprint, seed_payload,
                    created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, 'AGENT', ?, CAST(? AS jsonb), ?, ?)
                """)) {
            statement.setObject(1, ids.run());
            statement.setObject(2, ids.session());
            statement.setObject(3, ids.branch());
            statement.setObject(4, ids.turn());
            statement.setObject(5, ids.task());
            statement.setString(6, "a".repeat(64));
            statement.setString(7, seed);
            OffsetDateTime time = timestamp.atOffset(ZoneOffset.UTC);
            statement.setObject(8, time);
            statement.setObject(9, time);
            statement.executeUpdate();
        }
    }

    private static void insertTerminalRun(
            Connection connection,
            Coordinates ids,
            AgentRuntimeNativeRunStatus status,
            Instant timestamp
    ) throws SQLException {
        try (var statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_native_runs(
                    run_id, session_id, branch_id, turn_id, task_id, status,
                    capability_profile, toolset_fingerprint, seed_payload,
                    terminal_at, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, 'AGENT', ?, CAST(? AS jsonb), ?, ?, ?)
                """)) {
            statement.setObject(1, ids.run());
            statement.setObject(2, ids.session());
            statement.setObject(3, ids.branch());
            statement.setObject(4, ids.turn());
            statement.setObject(5, ids.task());
            statement.setString(6, status.name());
            statement.setString(7, "a".repeat(64));
            statement.setString(8, "{\"request\":{}}");
            OffsetDateTime time = timestamp.atOffset(ZoneOffset.UTC);
            statement.setObject(9, time);
            statement.setObject(10, time);
            statement.setObject(11, time);
            statement.executeUpdate();
        }
    }

    private static void updateTaskStatus(
            Connection connection,
            Coordinates ids,
            String status
    ) throws SQLException {
        execute(connection, """
                UPDATE async_tasks
                   SET status = '%s'
                 WHERE id = '%s'
                """.formatted(status, ids.task()));
    }

    private static void insertEvent(
            Connection connection,
            Coordinates ids,
            int sequence,
            String eventType,
            String payload,
            String providerUsage
    ) throws SQLException {
        try (var statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_native_events(
                    event_id, run_id, session_id, branch_id, turn_id, task_id,
                    sequence, event_type, payload, provider_usage
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb))
                """)) {
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, ids.run());
            statement.setObject(3, ids.session());
            statement.setObject(4, ids.branch());
            statement.setObject(5, ids.turn());
            statement.setObject(6, ids.task());
            statement.setInt(7, sequence);
            statement.setString(8, eventType);
            statement.setString(9, payload);
            statement.setString(10, providerUsage);
            statement.executeUpdate();
        }
    }

    private static long count(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM " + table)) {
            result.next();
            return result.getLong(1);
        }
    }

    private static String taskStatus(UUID taskId) throws SQLException {
        try (Connection connection = connection();
             var statement = connection.prepareStatement(
                     "SELECT status FROM async_tasks WHERE id = ?"
             )) {
            statement.setObject(1, taskId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1);
            }
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private static void applyMigration(Connection connection, String path) throws SQLException {
        try (InputStream stream = AgentRuntimeNativeTranscriptMigrationPostgresTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration " + path);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private record Coordinates(UUID session, UUID branch, UUID turn, UUID task, UUID run) {
    }
}
