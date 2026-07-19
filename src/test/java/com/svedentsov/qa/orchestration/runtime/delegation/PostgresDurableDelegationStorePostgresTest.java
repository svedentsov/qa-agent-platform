package com.svedentsov.qa.orchestration.runtime.delegation;

import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class PostgresDurableDelegationStorePostgresTest {

    private static final String V305 = "/db/migration/V305__Create_agent_async_delegations.sql";
    private static final String V330 = "/db/migration/V330__Persist_signed_background_context_packets.sql";
    private static final String V349 = "/db/migration/V349__Make_async_delegations_durable_work.sql";
    private static final String V352 = "/db/migration/V352__Create_async_delegation_late_result_journal.sql";
    private static final String V421 = "/db/migration/V421__Separate_durable_delegation_child_run_coordinates.sql";
    private static final Instant NOW = Instant.parse("2026-07-11T12:00:00Z");

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    private PostgresDurableDelegationStore store;
    private DelegationDatabaseClock databaseClockA;
    private DelegationDatabaseClock databaseClockB;

    @BeforeAll
    static void migrate() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            // Production obtains pgcrypto from V1. This isolated migration slice must establish
            // the same prerequisite before V349 adds digest-backed constraints.
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            applyMigration(connection, V305);
            applyMigration(connection, V330);
            UUID legacyHandleId = UUID.randomUUID();
            execute(connection, """
                    INSERT INTO agent_async_delegations(handle_id, status)
                    VALUES ('%s', 'RUNNING')
                    """.formatted(legacyHandleId));
            applyMigration(connection, V349);
            assertThat(value(connection, """
                    SELECT status FROM agent_async_delegations WHERE handle_id = '%s'
                    """.formatted(legacyHandleId))).isEqualTo("OPERATOR_ACTION");
            execute(connection, """
                    CREATE TABLE chat_messages (
                        id UUID PRIMARY KEY,
                        session_id UUID NOT NULL,
                        parent_id UUID REFERENCES chat_messages(id) ON DELETE RESTRICT,
                        branch_id UUID,
                        turn_id UUID,
                        task_id UUID,
                        role VARCHAR(50) NOT NULL,
                        content TEXT NOT NULL,
                        workflow_trace JSONB,
                        runtime_status VARCHAR(64),
                        interaction_mode VARCHAR(16),
                        created_at TIMESTAMPTZ NOT NULL,
                        version BIGINT NOT NULL DEFAULT 0
                    );
                    CREATE OR REPLACE FUNCTION turn_journal_deterministic_uuid(
                        scope_name TEXT, source_id UUID
                    ) RETURNS UUID
                    LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS $$
                        SELECT (
                            substr(hash_value, 1, 8) || '-' || substr(hash_value, 9, 4) || '-' ||
                            substr(hash_value, 13, 4) || '-' || substr(hash_value, 17, 4) || '-' ||
                            substr(hash_value, 21, 12)
                        )::UUID
                        FROM (SELECT md5(scope_name || ':' || source_id::TEXT) AS hash_value) value
                    $$;
                    """);
            applyMigration(connection, V352);
            applyMigration(connection, V421);
        }
    }

    @BeforeEach
    void setUp() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    TRUNCATE agent_async_delegation_late_result_journal,
                             agent_async_delegation_reentry_outbox,
                             agent_async_delegation_results,
                             agent_async_delegation_recovery_proofs,
                             agent_async_delegations,
                             chat_messages
                    """);
        }
        PostgresqlConnectionConfiguration configuration = PostgresqlConnectionConfiguration.builder()
                .host(postgres.getHost())
                .port(postgres.getFirstMappedPort())
                .database(postgres.getDatabaseName())
                .username(postgres.getUsername())
                .password(postgres.getPassword())
                .build();
        PostgresqlConnectionFactory connectionFactoryA = new PostgresqlConnectionFactory(configuration);
        PostgresqlConnectionFactory connectionFactoryB = new PostgresqlConnectionFactory(configuration);
        DatabaseClient clientA = DatabaseClient.create(connectionFactoryA);
        DatabaseClient clientB = DatabaseClient.create(connectionFactoryB);
        store = new PostgresDurableDelegationStore(
                clientA,
                TransactionalOperator.create(new R2dbcTransactionManager(connectionFactoryA)));
        databaseClockA = new DelegationDatabaseClock(clientA);
        databaseClockB = new DelegationDatabaseClock(clientB);
    }

    @Test
    void fiftyConcurrentEnqueuesReturnOneHandleAndConflictingFingerprintFails() throws SQLException {
        DelegationParentCoordinates parent = parent();
        DelegationCommand command = command(
                "delegation:enqueue-race",
                "a".repeat(64),
                DelegationKind.BACKGROUND_CHILD,
                DelegationTopology.child(UUID.randomUUID(), null),
                parent,
                NOW,
                4);

        List<DelegationHandle> handles = Flux.range(0, 50)
                .flatMap(ignored -> store.enqueue(command), 50)
                .collectList()
                .block();

        assertThat(handles).hasSize(50);
        Set<UUID> handleIds = handles.stream().map(DelegationHandle::handleId).collect(Collectors.toSet());
        assertThat(handleIds).hasSize(1);
        assertThat(count("agent_async_delegations")).isOne();

        DelegationHandle stored = handles.getFirst();
        DelegationCommandSnapshot snapshot = store.findCommand(stored.handleId()).block();
        assertThat(snapshot).isNotNull();
        assertThat(snapshot.context().digest()).isEqualTo(context().digest());
        assertThat(snapshot.handle().parent().parentRunId()).isEqualTo(parent.parentRunId());
        assertThat(snapshot.handle().parent().taskId()).isEqualTo(parent.taskId());
        assertThat(store.list(parent.parentExecutionId(), parent.sessionId(), 10).collectList().block())
                .extracting(DelegationHandle::handleId)
                .containsExactly(stored.handleId());
        assertThatThrownBy(() -> store.list(parent.parentExecutionId(), parent.sessionId(), 201))
                .isInstanceOf(IllegalArgumentException.class);

        DelegationCommand conflict = copyWithDifferentCanonicalCommand(command);
        StepVerifier.create(store.enqueue(conflict))
                .expectError(DelegationIdempotencyConflictException.class)
                .verify();
    }

    @Test
    void replicasWithSkewedHostClocksUseTheSameDatabaseLeaseClock() {
        Instant hostReplicaA = NOW.plus(Duration.ofHours(12));
        Instant hostReplicaB = NOW.minus(Duration.ofHours(12));
        assertThat(Duration.between(hostReplicaB, hostReplicaA)).isEqualTo(Duration.ofHours(24));

        Instant databaseNowA = databaseClockA.now().block();
        Instant databaseNowB = databaseClockB.now().block();
        assertThat(Duration.between(databaseNowA, databaseNowB).abs()).isLessThan(Duration.ofSeconds(2));

        DelegationHandle handle = store.enqueue(command(
                "delegation:database-clock-skew", Instant.EPOCH)).block();
        DelegationClaim claim = store.claimNext(
                "replica-a", databaseNowA, Duration.ofSeconds(30)).block();
        assertThat(claim.handleId()).isEqualTo(handle.handleId());
        DelegationClaim heartbeat = store.heartbeat(
                claim, databaseNowB.plusSeconds(1), Duration.ofSeconds(30)).block();
        assertThat(heartbeat).isNotNull();
        assertThat(heartbeat.lease().fence()).isEqualTo(claim.lease().fence());
    }

    @Test
    void fiftyWorkersProduceOneClaimAndExternalJsonCannotReclaimExpiredLease() throws SQLException {
        DelegationHandle handle = store.enqueue(command("delegation:claim-race", NOW)).block();
        assertThat(handle).isNotNull();

        List<DelegationClaim> claims = Flux.range(0, 50)
                .flatMap(worker -> store.claimNext(
                        "worker-" + worker, NOW, Duration.ofSeconds(30)), 50)
                .collectList()
                .block();
        assertThat(claims).hasSize(1);
        DelegationClaim first = claims.getFirst();
        assertThat(first.lease().fence().generation()).isOne();

        assertThat(store.claimNext("other", NOW.plusSeconds(31), Duration.ofSeconds(30)).blockOptional())
                .isEmpty();
        assertThat(store.reconcileExpired(NOW.plusSeconds(29), 10).block().total()).isZero();

        DelegationClaim heartbeat = store.heartbeat(
                first, NOW.plusSeconds(5), Duration.ofSeconds(30)).block();
        assertThat(heartbeat).isNotNull();
        assertThat(heartbeat.lease().expiresAt()).isEqualTo(NOW.plusSeconds(35));

        StepVerifier.create(store.reclaimExpired(
                        handle.handleId(),
                        first.lease().fence().generation(),
                        new DelegationRecoveryProof(
                                "{\"safeToRetry\":true,\"source\":\"caller-json\"}",
                                "e".repeat(64)),
                        "recovery-worker",
                        NOW.plusSeconds(36),
                        Duration.ofSeconds(30)))
                .expectError(UnsupportedOperationException.class)
                .verify();
        assertThat(count("agent_async_delegation_recovery_proofs")).isZero();

        DelegationReconciliationResult reconciled = store.reconcileExpired(
                NOW.plusSeconds(36), 10).block();
        assertThat(reconciled.operatorAction()).isOne();

        assertThat(store.heartbeat(first, NOW.plusSeconds(37), Duration.ofSeconds(30)).blockOptional()).isEmpty();
        assertThat(store.commitResult(first, result(first, DelegationOutcome.SUCCEEDED), NOW.plusSeconds(37))
                .blockOptional()).isEmpty();
        assertThat(count("agent_async_delegation_results")).isZero();
        assertThat(count("agent_async_delegation_reentry_outbox")).isZero();

        assertThat(store.find(handle.handleId()).block().status())
                .isEqualTo(DelegationStatus.OPERATOR_ACTION);
    }

    @Test
    void specificHandleClaimCannotTakeOtherWorkAndResultIsReadableByHandle() {
        DelegationHandle first = store.enqueue(command(
                "delegation:direct:first",
                "9".repeat(64),
                DelegationKind.DIRECT_CHILD,
                DelegationTopology.child(UUID.randomUUID(), null),
                parent(),
                NOW,
                4)).block();
        DelegationHandle second = store.enqueue(command(
                "delegation:direct:second",
                "0".repeat(64),
                DelegationKind.DIRECT_CHILD,
                DelegationTopology.child(UUID.randomUUID(), null),
                parent(),
                NOW,
                4)).block();

        DelegationClaim secondClaim = store.claim(
                second.handleId(), "sync-owner", NOW, Duration.ofSeconds(30)).block();
        assertThat(secondClaim.handleId()).isEqualTo(second.handleId());
        assertThat(store.claim(
                second.handleId(), "other-owner", NOW, Duration.ofSeconds(30)).blockOptional()).isEmpty();
        assertThat(store.find(first.handleId()).block().status()).isEqualTo(DelegationStatus.READY);

        DelegationResultCommit commit = store.commitResult(
                secondClaim, result(secondClaim, DelegationOutcome.SUCCEEDED), NOW.plusSeconds(1)).block();
        assertThat(commit.reentryRequired()).isFalse();
        assertThat(store.findResult(second.handleId()).block().handleId()).isEqualTo(second.handleId());
        assertThat(store.findResult(first.handleId()).blockOptional()).isEmpty();
    }

    @Test
    void expiredLeaseWithoutProofIsEscalatedAndCancelledLeaseTerminatesSafely() {
        DelegationHandle unsafe = store.enqueue(command("delegation:unsafe-expired", NOW)).block();
        store.claimNext("unsafe-owner", NOW, Duration.ofSeconds(1)).block();

        DelegationReconciliationResult unsafeResult = store.reconcileExpired(NOW.plusSeconds(2), 10).block();
        assertThat(unsafeResult.operatorAction()).isOne();
        assertThat(store.find(unsafe.handleId()).block().status()).isEqualTo(DelegationStatus.OPERATOR_ACTION);

        DelegationHandle cancelled = store.enqueue(command("delegation:cancel-expired", NOW.plusSeconds(3))).block();
        store.claimNext("cancel-owner", NOW.plusSeconds(3), Duration.ofSeconds(1)).block();
        assertThat(store.requestCancel(
                cancelled.handleId(), "replica-b", "user requested stop", NOW.plusMillis(3500)).block()).isTrue();

        DelegationReconciliationResult cancelResult = store.reconcileExpired(NOW.plusSeconds(5), 10).block();
        assertThat(cancelResult.cancelled()).isOne();
        assertThat(store.find(cancelled.handleId()).block().status()).isEqualTo(DelegationStatus.CANCELLED);
    }

    @Test
    void remoteCancellationIsVisibleOnHeartbeatAndBeatsLateCompletion() {
        DelegationHandle handle = store.enqueue(command("delegation:remote-cancel", NOW)).block();
        DelegationClaim claim = store.claimNext("owner-replica", NOW, Duration.ofSeconds(30)).block();

        assertThat(store.requestCancel(
                handle.handleId(), "api-replica", "operator stop", NOW.plusSeconds(1)).block()).isTrue();
        assertThat(store.find(handle.handleId()).block().status()).isEqualTo(DelegationStatus.RUNNING);

        DelegationClaim heartbeat = store.heartbeat(
                claim, NOW.plusSeconds(2), Duration.ofSeconds(30)).block();
        assertThat(heartbeat.cancellation()).isNotNull();
        assertThat(heartbeat.cancellation().requestedBy()).isEqualTo("api-replica");
        assertThat(store.commitResult(
                heartbeat, result(heartbeat, DelegationOutcome.SUCCEEDED), NOW.plusSeconds(3)).blockOptional()).isEmpty();
        assertThat(store.acknowledgeCancellation(heartbeat, NOW.plusSeconds(3)).block()).isTrue();
        assertThat(store.find(handle.handleId()).block().status()).isEqualTo(DelegationStatus.CANCELLED);
    }

    @Test
    void cancelAndCommitHaveExactlyOneWinner() throws SQLException {
        DelegationHandle handle = store.enqueue(command("delegation:cancel-complete-race", NOW)).block();
        DelegationClaim claim = store.claimNext("race-owner", NOW, Duration.ofSeconds(30)).block();
        DelegationResultDraft result = result(claim, DelegationOutcome.SUCCEEDED);

        List<Boolean> winners = Flux.range(0, 50)
                .flatMap(index -> index % 2 == 0
                        ? store.requestCancel(handle.handleId(), "cancel-" + index, "race", NOW.plusSeconds(1))
                        : store.commitResult(claim, result, NOW.plusSeconds(1)).hasElement(), 50)
                .collectList()
                .block();
        assertThat(winners.stream().filter(Boolean::booleanValue).count()).isOne();

        if (count("agent_async_delegation_results") == 1) {
            assertThat(count("agent_async_delegation_reentry_outbox")).isOne();
            assertThat(store.find(handle.handleId()).block().status()).isEqualTo(DelegationStatus.REENTRY_PENDING);
        } else {
            DelegationClaim cancelled = store.heartbeat(
                    claim, NOW.plusSeconds(2), Duration.ofSeconds(30)).block();
            assertThat(cancelled.cancellation()).isNotNull();
            assertThat(store.acknowledgeCancellation(cancelled, NOW.plusSeconds(3)).block()).isTrue();
            assertThat(count("agent_async_delegation_reentry_outbox")).isZero();
            assertThat(store.find(handle.handleId()).block().status()).isEqualTo(DelegationStatus.CANCELLED);
        }
    }

    @Test
    void resultAndOutboxCommitAtomicallyAndReentryRetryIsFenced() throws SQLException {
        DelegationHandle handle = store.enqueue(command("delegation:result-outbox", NOW)).block();
        DelegationClaim claim = store.claimNext("result-worker", NOW, Duration.ofSeconds(30)).block();
        DelegationResultCommit commit = store.commitResult(
                claim, result(claim, DelegationOutcome.SUCCEEDED), NOW.plusSeconds(1)).block();

        assertThat(commit).isNotNull();
        assertThat(count("agent_async_delegation_results")).isOne();
        assertThat(count("agent_async_delegation_reentry_outbox")).isOne();
        assertThat(store.find(handle.handleId()).block().status()).isEqualTo(DelegationStatus.REENTRY_PENDING);

        DelegationReentryClaim first = store.claimReentry(
                "projector-a", NOW.plusSeconds(2), Duration.ofSeconds(30)).block();
        DelegationReentryClaim heartbeat = store.heartbeatReentry(
                first, NOW.plusSeconds(3), Duration.ofSeconds(30)).block();
        assertThat(store.retryReentry(
                heartbeat,
                NOW.plusSeconds(10),
                "JOURNAL_BUSY",
                "retry later",
                NOW.plusSeconds(4)).block()).isTrue();
        assertThat(value("SELECT status FROM agent_async_delegation_reentry_outbox"))
                .isEqualTo("PENDING");
        assertThat(store.claimReentry(
                "projector-b", NOW.plusSeconds(9), Duration.ofSeconds(30)).blockOptional()).isEmpty();

        DelegationReentryClaim second = store.claimReentry(
                "projector-b", NOW.plusSeconds(10), Duration.ofSeconds(30)).block();
        assertThat(second.lease().fence().generation()).isEqualTo(2);
        insertAcceptedTurn(handle.parent());
        DelegationLateResultDelivery delivery = new DelegationLateResultDelivery(
                "Late delegated result",
                sha256("Late delegated result"));
        assertThat(store.deliverReentryExactlyOnce(
                first, delivery, NOW.plusSeconds(11)).block()).isFalse();
        assertThat(store.deliverReentryExactlyOnce(
                second, delivery, NOW.plusSeconds(11)).block()).isTrue();
        assertThat(store.deliverReentryExactlyOnce(
                second, delivery, NOW.plusSeconds(12)).block()).isFalse();
        assertThat(store.find(handle.handleId()).block().status()).isEqualTo(DelegationStatus.SUCCEEDED);
        assertThat(value("SELECT status FROM agent_async_delegation_reentry_outbox"))
                .isEqualTo("DELIVERED");
        assertThat(count("agent_async_delegation_late_result_journal")).isOne();
        assertThat(count("chat_messages")).isEqualTo(2);

        try (Connection connection = jdbcConnection()) {
            assertThatThrownBy(() -> execute(connection, """
                    UPDATE agent_async_delegation_results
                    SET result_fingerprint = '%s'
                    WHERE handle_id = '%s'
                    """.formatted("0".repeat(64), handle.handleId())))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");
            assertThatThrownBy(() -> execute(connection, """
                    UPDATE chat_messages
                    SET content = 'tampered'
                    WHERE role = 'ASSISTANT'
                    """))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");
        }
    }

    @Test
    void resultFingerprintMismatchCannotPartiallyCommit() throws SQLException {
        DelegationHandle handle = store.enqueue(command(
                "delegation:invalid-result-fingerprint", NOW)).block();
        DelegationClaim claim = store.claimNext(
                "invalid-result-owner", NOW, Duration.ofSeconds(30)).block();
        DelegationResultDraft valid = result(claim, DelegationOutcome.SUCCEEDED);
        DelegationResultDraft invalid = new DelegationResultDraft(
                valid.outcome(),
                valid.childRunId(),
                valid.resultJson(),
                valid.resultSchemaVersion(),
                "0".repeat(64));

        StepVerifier.create(store.commitResult(claim, invalid, NOW.plusSeconds(1)))
                .expectError()
                .verify();

        assertThat(count("agent_async_delegation_results")).isZero();
        assertThat(count("agent_async_delegation_reentry_outbox")).isZero();
        assertThat(store.find(handle.handleId()).block().status()).isEqualTo(DelegationStatus.RUNNING);
    }

    @Test
    void v3CommandPersistsItsPreassignedIndependentChildRunAndRejectsAliases() throws SQLException {
        DelegationParentCoordinates parent = parent();
        UUID childExecutionId = UUID.randomUUID();
        UUID childRunId = UUID.randomUUID();
        DelegationCommand command = v3Command(
                "delegation:v3-independent-child-run",
                parent,
                childExecutionId,
                childRunId,
                NOW);
        DelegationHandle handle = store.enqueue(command).block();
        assertThat(value("""
                SELECT child_run_id::text
                FROM agent_async_delegations
                WHERE handle_id = '%s'
                """.formatted(handle.handleId())))
                .as("v3 persists the assigned child run before launch")
                .isEqualTo(childRunId.toString());
        DelegationClaim claim = store.claim(
                handle.handleId(), "v3-worker", NOW, Duration.ofSeconds(30)).block();

        DelegationResultCommit commit = store.commitResult(
                claim,
                v3Result(childRunId, DelegationOutcome.SUCCEEDED),
                NOW.plusSeconds(1)).block();

        assertThat(commit).isNotNull();
        assertThat(commit.result().childRunId()).isEqualTo(childRunId);
        assertThat(childRunId)
                .isNotEqualTo(childExecutionId)
                .isNotEqualTo(parent.parentRunId());
        assertThat(value("""
                SELECT child_run_id::text
                FROM agent_async_delegations
                WHERE handle_id = '%s'
                """.formatted(handle.handleId()))).isEqualTo(childRunId.toString());

        assertV3AliasRejected(
                "delegation:v3-child-execution-alias",
                parent(),
                true);
        assertV3AliasRejected(
                "delegation:v3-parent-run-alias",
                parent(),
                false);
    }

    @Test
    void earlyResultAndTerminalHandleInsertWithoutProjectionAreRejected() throws SQLException {
        DelegationHandle source = store.enqueue(command(
                "delegation:result-link-source", NOW)).block();
        String resultJson = "{\"schemaVersion\":1,\"summary\":\"orphan\"}";
        try (Connection connection = jdbcConnection()) {
            assertThatThrownBy(() -> execute(connection, """
                    INSERT INTO agent_async_delegation_results(
                        result_id, handle_id, claim_generation, outcome, child_run_id,
                        result_json, result_canonical_json, result_schema_version,
                        result_fingerprint, created_at
                    ) VALUES (
                        gen_random_uuid(), '%s', 1, 'SUCCEEDED', '%s',
                        '%s'::jsonb, '%s', 1, '%s', now()
                    )
                    """.formatted(
                    source.handleId(),
                    source.topology().childExecutionId(),
                    resultJson,
                    resultJson,
                    sha256(resultJson))))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");

            UUID terminalHandle = UUID.randomUUID();
            String terminalKey = "delegation:illegal-terminal-insert";
            assertThatThrownBy(() -> execute(connection, """
                    INSERT INTO agent_async_delegations(
                        handle_id, delegation_key, request_fingerprint, delegation_kind,
                        parent_execution_id, child_execution_id, session_id, branch_id, turn_id,
                        parent_message_id, parent_run_id, task_id,
                        parent_handle_id, group_handle_id, parallel_index, parallel_child_count,
                        target, subtask_preview, command_json, command_canonical_json,
                        command_schema_version, command_fingerprint,
                        context_packet_json, context_packet_canonical_json,
                        context_packet_digest, context_packet_key_id,
                        context_packet_expires_at, context_packet_schema_version,
                        status, available_at, attempt_count, max_attempts,
                        claim_generation, child_run_id, completed_at, updated_at
                    )
                    SELECT '%s', '%s',
                           encode(digest('%s' || '|' || command_fingerprint || '|' ||
                               context_packet_digest, 'sha256'), 'hex'),
                           delegation_kind, parent_execution_id, child_execution_id,
                           session_id, branch_id, turn_id, parent_message_id, parent_run_id, task_id,
                           NULL, NULL, NULL, NULL, target, subtask_preview,
                           command_json, command_canonical_json,
                           command_schema_version, command_fingerprint,
                           context_packet_json, context_packet_canonical_json,
                           context_packet_digest, context_packet_key_id,
                           context_packet_expires_at, context_packet_schema_version,
                           'SUCCEEDED', available_at, 1, max_attempts,
                           1, child_execution_id, now(), now()
                    FROM agent_async_delegations
                    WHERE handle_id = '%s'
                    """.formatted(
                    terminalHandle,
                    terminalKey,
                    terminalKey,
                    source.handleId())))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");
        }

        assertThat(count("agent_async_delegation_results")).isZero();
        assertThat(count("agent_async_delegations")).isOne();
    }

    @Test
    void lateDeliveryRejectsIncorrectContentFingerprintWithoutPartialProjection() throws SQLException {
        PreparedLate prepared = prepareLate("delegation:late-invalid-content-hash");
        DelegationLateResultDelivery invalid = new DelegationLateResultDelivery(
                "Late delegated result",
                "0".repeat(64));

        StepVerifier.create(store.deliverReentryExactlyOnce(
                        prepared.claim(), invalid, NOW.plusSeconds(3)))
                .expectError()
                .verify();

        assertThat(count("agent_async_delegation_late_result_journal")).isZero();
        assertThat(count("chat_messages")).isOne();
        assertThat(value("SELECT status FROM agent_async_delegation_reentry_outbox"))
                .isEqualTo("CLAIMED");
        assertThat(store.find(prepared.handle().handleId()).block().status())
                .isEqualTo(DelegationStatus.REENTRY_PENDING);
    }

    @Test
    void reentryPendingCannotTerminalizeWithoutExactMessageAndLateJournal() throws SQLException {
        PreparedLate prepared = prepareLate("delegation:late-terminal-bypass");

        try (Connection connection = jdbcConnection()) {
            assertThatThrownBy(() -> execute(connection, """
                    UPDATE agent_async_delegations delegation
                    SET status = result.outcome,
                        completed_at = now(),
                        updated_at = now(),
                        optimistic_version = delegation.optimistic_version + 1
                    FROM agent_async_delegation_results result
                    WHERE delegation.handle_id = '%s'
                      AND result.handle_id = delegation.handle_id
                      AND delegation.status = 'REENTRY_PENDING'
                    """.formatted(prepared.handle().handleId())))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");
        }

        assertThat(store.find(prepared.handle().handleId()).block().status())
                .isEqualTo(DelegationStatus.REENTRY_PENDING);
        assertThat(value("SELECT status FROM agent_async_delegation_reentry_outbox"))
                .isEqualTo("CLAIMED");
        assertThat(count("agent_async_delegation_late_result_journal")).isZero();
        assertThat(count("chat_messages")).isOne();
    }

    @Test
    void lateJournalRejectsArbitraryDeterministicIdsAndPayloadMismatch() throws SQLException {
        PreparedLate arbitrary = prepareLate("delegation:late-arbitrary-id");
        UUID arbitraryMessage = UUID.randomUUID();
        try (Connection connection = jdbcConnection()) {
            insertAssistant(connection, arbitrary.handle().parent(), arbitraryMessage, "arbitrary id");
            assertThatThrownBy(() -> execute(connection, """
                    INSERT INTO agent_async_delegation_late_result_journal(
                        journal_event_id, handle_id, result_id, message_id,
                        session_id, branch_id, turn_id, parent_message_id,
                        parent_run_id, task_id, parent_execution_id,
                        outcome, content, result_fingerprint, payload_json,
                        occurred_at, created_at
                    )
                    SELECT gen_random_uuid(), delegation.handle_id, result.result_id, '%s',
                           delegation.session_id, delegation.branch_id, delegation.turn_id,
                           delegation.parent_message_id, delegation.parent_run_id,
                           delegation.task_id, delegation.parent_execution_id,
                           result.outcome, 'arbitrary id', result.result_fingerprint,
                           '{}'::jsonb, now(), now()
                    FROM agent_async_delegations delegation
                    JOIN agent_async_delegation_results result
                      ON result.handle_id = delegation.handle_id
                    WHERE delegation.handle_id = '%s'
                    """.formatted(arbitraryMessage, arbitrary.handle().handleId())))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");
        }

        // Reuse the same durable result with its database-derived IDs: an opaque payload still fails.
        UUID deterministicMessage = UUID.fromString(value("""
                SELECT turn_journal_deterministic_uuid(
                    'async-delegation-message-v1', handle_id
                )::text FROM agent_async_delegations LIMIT 1
                """));
        try (Connection connection = jdbcConnection()) {
            insertAssistant(connection, arbitrary.handle().parent(), deterministicMessage, "payload mismatch");
            assertThatThrownBy(() -> execute(connection, """
                    INSERT INTO agent_async_delegation_late_result_journal(
                        journal_event_id, handle_id, result_id, message_id,
                        session_id, branch_id, turn_id, parent_message_id,
                        parent_run_id, task_id, parent_execution_id,
                        outcome, content, result_fingerprint, payload_json,
                        occurred_at, created_at
                    )
                    SELECT turn_journal_deterministic_uuid(
                               'async-delegation-journal-v1', delegation.handle_id),
                           delegation.handle_id, result.result_id, '%s',
                           delegation.session_id, delegation.branch_id, delegation.turn_id,
                           delegation.parent_message_id, delegation.parent_run_id,
                           delegation.task_id, delegation.parent_execution_id,
                           result.outcome, 'payload mismatch', result.result_fingerprint,
                           '{}'::jsonb, now(), now()
                    FROM agent_async_delegations delegation
                    JOIN agent_async_delegation_results result
                      ON result.handle_id = delegation.handle_id
                    WHERE delegation.handle_id = '%s'
                    """.formatted(deterministicMessage, arbitrary.handle().handleId())))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");
        }
    }

    @Test
    void deliveredReceiptAndLateOutcomeCannotDisagreeWithDurableResult() throws SQLException {
        PreparedLate prepared = prepareLate("delegation:late-receipt-mismatch");
        try (Connection connection = jdbcConnection()) {
            assertThatThrownBy(() -> execute(connection, """
                    UPDATE agent_async_delegation_reentry_outbox
                    SET status = 'DELIVERED',
                        claimed_by = NULL, claim_token = NULL, claimed_at = NULL,
                        heartbeat_at = NULL, lease_expires_at = NULL,
                        receipt_json = '{}'::jsonb,
                        receipt_fingerprint = '%s',
                        delivered_message_id = turn_journal_deterministic_uuid(
                            'async-delegation-message-v1', handle_id),
                        delivered_journal_event_id = turn_journal_deterministic_uuid(
                            'async-delegation-journal-v1', handle_id),
                        delivered_at = now(), updated_at = now()
                    WHERE handle_id = '%s'
                    """.formatted("f".repeat(64), prepared.handle().handleId())))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");
        }
    }

    @Test
    void lateJournalRejectsOutcomeAndCoordinateMismatch() throws SQLException {
        PreparedLate prepared = prepareLate("delegation:late-coordinate-mismatch");
        UUID messageId = UUID.fromString(value("""
                SELECT turn_journal_deterministic_uuid(
                    'async-delegation-message-v1', handle_id
                )::text FROM agent_async_delegations
                WHERE handle_id = '%s'
                """.formatted(prepared.handle().handleId())));
        UUID wrongBranch = UUID.randomUUID();
        try (Connection connection = jdbcConnection()) {
            insertAssistant(
                    connection,
                    new DelegationParentCoordinates(
                            prepared.handle().parent().parentExecutionId(),
                            prepared.handle().parent().sessionId(),
                            wrongBranch,
                            prepared.handle().parent().turnId(),
                            prepared.handle().parent().turnId(),
                            prepared.handle().parent().parentRunId(),
                            prepared.handle().parent().taskId()),
                    messageId,
                    "wrong outcome and branch");
            assertThatThrownBy(() -> execute(connection, """
                    INSERT INTO agent_async_delegation_late_result_journal(
                        journal_event_id, handle_id, result_id, message_id,
                        session_id, branch_id, turn_id, parent_message_id,
                        parent_run_id, task_id, parent_execution_id,
                        outcome, content, result_fingerprint, payload_json,
                        occurred_at, created_at
                    )
                    SELECT identity.journal_id, identity.handle_id, identity.result_id,
                           identity.message_id, identity.session_id, identity.branch_id,
                           identity.turn_id, identity.parent_message_id,
                           identity.parent_run_id, identity.task_id,
                           identity.parent_execution_id, 'FAILED', identity.content,
                           identity.result_fingerprint,
                           jsonb_build_object(
                               'schemaVersion', '1.0',
                               'eventType', 'ASYNC_DELEGATION_LATE_RESULT',
                               'journalEventId', identity.journal_id,
                               'handleId', identity.handle_id,
                               'resultId', identity.result_id,
                               'messageId', identity.message_id,
                               'sessionId', identity.session_id,
                               'branchId', identity.branch_id,
                               'turnId', identity.turn_id,
                               'parentMessageId', identity.parent_message_id,
                               'parentRunId', identity.parent_run_id,
                               'taskId', identity.task_id,
                               'parentExecutionId', identity.parent_execution_id,
                               'outcome', 'FAILED',
                               'resultFingerprint', identity.result_fingerprint,
                               'occurredAt', identity.occurred_at
                           ), identity.occurred_at, identity.occurred_at
                    FROM (
                        SELECT delegation.handle_id,
                               result.result_id,
                               turn_journal_deterministic_uuid(
                                   'async-delegation-message-v1', delegation.handle_id
                               ) AS message_id,
                               turn_journal_deterministic_uuid(
                                   'async-delegation-journal-v1', delegation.handle_id
                               ) AS journal_id,
                               delegation.session_id,
                               '%s'::uuid AS branch_id,
                               delegation.turn_id,
                               delegation.parent_message_id,
                               delegation.parent_run_id,
                               delegation.task_id,
                               delegation.parent_execution_id,
                               result.result_fingerprint,
                               'wrong outcome and branch'::text AS content,
                               now() AS occurred_at
                        FROM agent_async_delegations delegation
                        JOIN agent_async_delegation_results result
                          ON result.handle_id = delegation.handle_id
                        WHERE delegation.handle_id = '%s'
                    ) identity
                    """.formatted(wrongBranch, prepared.handle().handleId())))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");
        }
    }

    @Test
    void parallelGroupIsNotClaimedAggregatesOnceAndCancellationCascades() throws SQLException {
        DelegationParentCoordinates parent = parent();
        DelegationHandle group = store.enqueue(command(
                "delegation:parallel-group",
                "1".repeat(64),
                DelegationKind.PARALLEL_GROUP,
                DelegationTopology.parallelGroup(2),
                parent,
                NOW,
                4)).block();
        assertThat(group.status()).isEqualTo(DelegationStatus.WAITING_CHILDREN);
        try (Connection connection = jdbcConnection()) {
            UUID invalidHandle = UUID.randomUUID();
            UUID invalidParentHandle = UUID.randomUUID();
            String invalidKey = "delegation:parallel-group-with-parent";
            assertThatThrownBy(() -> execute(connection, """
                    INSERT INTO agent_async_delegations(
                        handle_id, delegation_key, request_fingerprint, delegation_kind,
                        parent_execution_id, child_execution_id, session_id, branch_id, turn_id,
                        parent_message_id, parent_run_id, task_id,
                        parent_handle_id, group_handle_id, parallel_index, parallel_child_count,
                        target, subtask_preview, command_json, command_canonical_json,
                        command_schema_version, command_fingerprint,
                        context_packet_json, context_packet_canonical_json,
                        context_packet_digest, context_packet_key_id,
                        context_packet_expires_at, context_packet_schema_version,
                        status, available_at, max_attempts
                    )
                    SELECT '%s', '%s',
                           encode(digest('%s' || '|' || command_fingerprint, 'sha256'), 'hex'),
                           delegation_kind, parent_execution_id, child_execution_id,
                           session_id, branch_id, turn_id, parent_message_id, parent_run_id, task_id,
                           '%s', group_handle_id, parallel_index, parallel_child_count,
                           target, subtask_preview, command_json, command_canonical_json,
                           command_schema_version, command_fingerprint,
                           context_packet_json, context_packet_canonical_json,
                           context_packet_digest, context_packet_key_id,
                           context_packet_expires_at, context_packet_schema_version,
                           status, available_at, max_attempts
                    FROM agent_async_delegations
                    WHERE handle_id = '%s'
                    """.formatted(
                    invalidHandle,
                    invalidKey,
                    invalidKey,
                    invalidParentHandle,
                    group.handleId())))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");
        }
        assertThat(store.claimNext("ordinary-worker", NOW, Duration.ofSeconds(30)).blockOptional()).isEmpty();

        DelegationHandle child0 = store.enqueue(command(
                "delegation:parallel-child:0",
                "2".repeat(64),
                DelegationKind.PARALLEL_CHILD,
                DelegationTopology.parallel(UUID.randomUUID(), group.handleId(), group.handleId(), 0),
                parent,
                NOW,
                4)).block();
        DelegationHandle child1 = store.enqueue(command(
                "delegation:parallel-child:1",
                "3".repeat(64),
                DelegationKind.PARALLEL_CHILD,
                DelegationTopology.parallel(UUID.randomUUID(), group.handleId(), group.handleId(), 1),
                parent,
                NOW,
                4)).block();
        StepVerifier.create(store.enqueue(command(
                        "delegation:parallel-child:out-of-range",
                        "4".repeat(64),
                        DelegationKind.PARALLEL_CHILD,
                        DelegationTopology.parallel(UUID.randomUUID(), group.handleId(), group.handleId(), 2),
                        parent,
                        NOW,
                        4)))
                .expectError()
                .verify();
        StepVerifier.create(store.enqueue(command(
                        "delegation:parallel-child:duplicate-index",
                        "8".repeat(64),
                        DelegationKind.PARALLEL_CHILD,
                        DelegationTopology.parallel(UUID.randomUUID(), group.handleId(), group.handleId(), 0),
                        parent,
                        NOW,
                        4)))
                .expectError()
                .verify();
        DelegationClaim firstChildClaim = store.claim(
                child0.handleId(), "parallel-child-0", NOW.plusSeconds(1), Duration.ofSeconds(30)).block();
        DelegationResultCommit firstChildResult = store.commitResult(
                firstChildClaim, result(firstChildClaim, DelegationOutcome.SUCCEEDED), NOW.plusMillis(1500)).block();
        DelegationClaim secondChildClaim = store.claim(
                child1.handleId(), "parallel-child-1", NOW.plusSeconds(2), Duration.ofSeconds(30)).block();
        DelegationResultCommit secondChildResult = store.commitResult(
                secondChildClaim, result(secondChildClaim, DelegationOutcome.FAILED), NOW.plusMillis(2500)).block();
        assertThat(firstChildResult.reentryRequired()).isFalse();
        assertThat(secondChildResult.reentryRequired()).isFalse();
        assertThat(store.find(child0.handleId()).block().status().terminal()).isTrue();
        assertThat(store.find(child1.handleId()).block().status().terminal()).isTrue();
        assertThat(count("agent_async_delegation_results")).isEqualTo(2);
        assertThat(count("agent_async_delegation_reentry_outbox")).isZero();

        DelegationHandle refreshedGroup = store.find(group.handleId()).block();
        List<DelegationResultCommit> groupCommits = Flux.range(0, 20)
                .flatMap(ignored -> store.commitParallelGroupResult(
                        group.handleId(),
                        refreshedGroup.optimisticVersion(),
                        result(group.handleId(), DelegationOutcome.FAILED),
                        NOW.plusSeconds(2)), 20)
                .collectList()
                .block();
        assertThat(groupCommits).hasSize(1);
        assertThat(store.find(group.handleId()).block().status()).isEqualTo(DelegationStatus.FAILED);
        assertThat(count("agent_async_delegation_results")).isEqualTo(3);
        assertThat(count("agent_async_delegation_reentry_outbox")).isZero();

        DelegationParentCoordinates cancelParent = parent();
        DelegationHandle cancelGroup = store.enqueue(command(
                "delegation:parallel-group-cancel",
                "5".repeat(64),
                DelegationKind.PARALLEL_GROUP,
                DelegationTopology.parallelGroup(2),
                cancelParent,
                NOW.plusSeconds(10),
                4)).block();
        DelegationHandle waitingChild = store.enqueue(command(
                "delegation:parallel-cancel-child:0",
                "6".repeat(64),
                DelegationKind.PARALLEL_CHILD,
                DelegationTopology.parallel(
                        UUID.randomUUID(), cancelGroup.handleId(), cancelGroup.handleId(), 0),
                cancelParent,
                NOW.plusSeconds(10),
                4)).block();
        DelegationHandle cancelChild1 = store.enqueue(command(
                "delegation:parallel-cancel-child:1",
                "7".repeat(64),
                DelegationKind.PARALLEL_CHILD,
                DelegationTopology.parallel(
                        UUID.randomUUID(), cancelGroup.handleId(), cancelGroup.handleId(), 1),
                cancelParent,
                NOW.plusSeconds(10),
                4)).block();
        DelegationClaim runningChild = store.claim(
                cancelChild1.handleId(), "parallel-owner", NOW.plusSeconds(10), Duration.ofSeconds(30)).block();

        assertThat(store.requestCancel(
                cancelGroup.handleId(), "api", "cancel group", NOW.plusSeconds(11)).block()).isTrue();
        assertThat(store.find(cancelGroup.handleId()).block().status()).isEqualTo(DelegationStatus.CANCELLED);
        DelegationHandle firstChild = store.find(waitingChild.handleId()).block();
        long cancelledChildren = store.list(
                        cancelParent.parentExecutionId(), cancelParent.sessionId(), 10)
                .filter(item -> item.kind() == DelegationKind.PARALLEL_CHILD)
                .filter(item -> item.status() == DelegationStatus.CANCELLED)
                .count()
                .block();
        assertThat(cancelledChildren).isOne();
        assertThat(firstChild.status() == DelegationStatus.CANCELLED
                || firstChild.status() == DelegationStatus.RUNNING).isTrue();
        DelegationClaim cancelledHeartbeat = store.heartbeat(
                runningChild, NOW.plusSeconds(12), Duration.ofSeconds(30)).block();
        assertThat(cancelledHeartbeat.cancellation()).isNotNull();
        assertThat(store.acknowledgeCancellation(cancelledHeartbeat, NOW.plusSeconds(13)).block()).isTrue();
    }

    @Test
    void parallelAdmissionIsAtomicAndPreallocatedHandleDoesNotChangeIdentity() throws SQLException {
        DelegationParentCoordinates parent = parent();
        UUID requestedGroupA = UUID.randomUUID();
        UUID childExecution0 = UUID.randomUUID();
        UUID childExecution1 = UUID.randomUUID();
        DelegationCommand groupCommand = command(
                "delegation:atomic-group",
                "1".repeat(64),
                DelegationKind.PARALLEL_GROUP,
                DelegationTopology.parallelGroup(2),
                parent,
                NOW,
                4);
        DelegationCommand childCommand0 = command(
                "delegation:atomic-child:0",
                "2".repeat(64),
                DelegationKind.PARALLEL_CHILD,
                DelegationTopology.parallel(
                        childExecution0, requestedGroupA, requestedGroupA, 0),
                parent,
                NOW,
                4);
        DelegationCommand childCommand1 = command(
                "delegation:atomic-child:1",
                "3".repeat(64),
                DelegationKind.PARALLEL_CHILD,
                DelegationTopology.parallel(
                        childExecution1, requestedGroupA, requestedGroupA, 1),
                parent,
                NOW,
                4);
        ParallelDelegationHandles first = store.enqueueParallel(new ParallelDelegationAdmission(
                new DelegationAdmission(requestedGroupA, groupCommand),
                List.of(
                        new DelegationAdmission(UUID.randomUUID(), childCommand0),
                        new DelegationAdmission(UUID.randomUUID(), childCommand1))))
                .block();

        UUID requestedGroupB = UUID.randomUUID();
        ParallelDelegationHandles replay = store.enqueueParallel(new ParallelDelegationAdmission(
                new DelegationAdmission(requestedGroupB, groupCommand),
                List.of(
                        new DelegationAdmission(UUID.randomUUID(), command(
                                childCommand0.delegationKey(),
                                childCommand0.requestFingerprint(),
                                DelegationKind.PARALLEL_CHILD,
                                DelegationTopology.parallel(
                                        childExecution0, requestedGroupB, requestedGroupB, 0),
                                parent,
                                NOW,
                                4)),
                        new DelegationAdmission(UUID.randomUUID(), command(
                                childCommand1.delegationKey(),
                                childCommand1.requestFingerprint(),
                                DelegationKind.PARALLEL_CHILD,
                                DelegationTopology.parallel(
                                        childExecution1, requestedGroupB, requestedGroupB, 1),
                                parent,
                                NOW,
                                4)))))
                .block();

        assertThat(replay.group().handleId()).isEqualTo(first.group().handleId());
        assertThat(replay.children()).extracting(DelegationHandle::handleId)
                .containsExactlyElementsOf(first.children().stream()
                        .map(DelegationHandle::handleId).toList());
        assertThat(count("agent_async_delegations")).isEqualTo(3);

        DelegationParentCoordinates partialParent = parent();
        DelegationHandle partialGroup = store.enqueue(command(
                "delegation:partial-group",
                "4".repeat(64),
                DelegationKind.PARALLEL_GROUP,
                DelegationTopology.parallelGroup(2),
                partialParent,
                NOW,
                4)).block();
        DelegationCommand partial0 = command(
                "delegation:partial-child:0",
                "5".repeat(64),
                DelegationKind.PARALLEL_CHILD,
                DelegationTopology.parallel(
                        UUID.randomUUID(), partialGroup.handleId(), partialGroup.handleId(), 0),
                partialParent,
                NOW,
                4);
        store.enqueue(partial0).block();
        DelegationCommand partial1 = command(
                "delegation:partial-child:1",
                "6".repeat(64),
                DelegationKind.PARALLEL_CHILD,
                DelegationTopology.parallel(
                        UUID.randomUUID(), partialGroup.handleId(), partialGroup.handleId(), 1),
                partialParent,
                NOW,
                4);

        StepVerifier.create(store.enqueueParallel(new ParallelDelegationAdmission(
                        new DelegationAdmission(partialGroup.handleId(), command(
                                "delegation:partial-group",
                                "4".repeat(64),
                                DelegationKind.PARALLEL_GROUP,
                                DelegationTopology.parallelGroup(2),
                                partialParent,
                                NOW,
                                4)),
                        List.of(
                                new DelegationAdmission(UUID.randomUUID(), partial0),
                                new DelegationAdmission(UUID.randomUUID(), partial1)))))
                .expectError(DelegationIdempotencyConflictException.class)
                .verify();
        assertThat(store.listParallelChildren(partialGroup.handleId()).count().block()).isOne();
    }

    @Test
    void repeatedMigrationMovesOnlyLegacyRunningAndDoesNotTouchLiveLease() throws SQLException {
        DelegationHandle live = store.enqueue(command("delegation:live-during-migration", NOW)).block();
        DelegationClaim claim = store.claimNext("live-owner", NOW, Duration.ofMinutes(5)).block();
        UUID legacy = UUID.randomUUID();

        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    INSERT INTO agent_async_delegations(handle_id, status)
                    VALUES ('%s', 'RUNNING')
                    """.formatted(legacy));
            applyMigration(connection, V349);
            // V349 intentionally replays its historical repair block, but it also replaces
            // shared trigger functions. Restore the current Flyway head before another test
            // uses this class-level database.
            applyMigration(connection, V421);

            assertThat(value(connection, """
                    SELECT status FROM agent_async_delegations WHERE handle_id = '%s'
                    """.formatted(legacy))).isEqualTo("OPERATOR_ACTION");
            assertThat(value(connection, """
                    SELECT status FROM agent_async_delegations WHERE handle_id = '%s'
                    """.formatted(live.handleId()))).isEqualTo("RUNNING");
            assertThat(value(connection, """
                    SELECT claim_token::text FROM agent_async_delegations WHERE handle_id = '%s'
                    """.formatted(live.handleId())))
                    .isEqualTo(claim.lease().fence().claimToken().toString());
        }
    }

    private DelegationCommand command(String key, Instant availableAt) {
        return command(
                key,
                "a".repeat(64),
                DelegationKind.BACKGROUND_CHILD,
                DelegationTopology.child(UUID.randomUUID(), null),
                parent(),
                availableAt,
                4);
    }

    private DelegationCommand command(
            String key,
            String ignoredFixtureFingerprint,
            DelegationKind kind,
            DelegationTopology topology,
            DelegationParentCoordinates parent,
            Instant availableAt,
            int maxAttempts
    ) {
        boolean group = kind == DelegationKind.PARALLEL_GROUP;
        String commandJson = "{\"schemaVersion\":1,\"operation\":\"test\"}";
        String commandFingerprint = sha256(commandJson);
        DelegationContextEnvelope context = group ? null : context();
        String requestFingerprint = sha256(key + "|" + commandFingerprint
                + (group ? "" : "|" + context.digest()));
        return new DelegationCommand(
                key,
                requestFingerprint,
                kind,
                parent,
                topology,
                group ? null : "qa-specialist",
                commandJson,
                1,
                commandFingerprint,
                context,
                availableAt,
                maxAttempts);
    }

    private DelegationCommand v3Command(
            String key,
            DelegationParentCoordinates parent,
            UUID childExecutionId,
            UUID childRunId,
            Instant availableAt
    ) {
        String commandJson = "{\"childRunId\":\"" + childRunId
                + "\",\"operation\":\"test\",\"schemaVersion\":\"3.0\"}";
        String commandFingerprint = sha256(commandJson);
        DelegationContextEnvelope context = context();
        return new DelegationCommand(
                key,
                sha256(key + "|" + commandFingerprint + "|" + context.digest()),
                DelegationKind.DIRECT_CHILD,
                parent,
                DelegationTopology.child(childExecutionId, null),
                "qa-specialist",
                commandJson,
                3,
                commandFingerprint,
                context,
                availableAt,
                4);
    }

    private void assertV3AliasRejected(
            String key,
            DelegationParentCoordinates parent,
            boolean useChildExecutionAlias
    ) {
        UUID childExecutionId = UUID.randomUUID();
        UUID assignedChildRunId = UUID.randomUUID();
        DelegationHandle handle = store.enqueue(v3Command(
                key, parent, childExecutionId, assignedChildRunId, NOW.plusSeconds(2))).block();
        DelegationClaim claim = store.claim(
                handle.handleId(), "v3-alias-worker", NOW.plusSeconds(2), Duration.ofSeconds(30)).block();
        UUID invalidAlias = useChildExecutionAlias ? childExecutionId : parent.parentRunId();

        StepVerifier.create(store.commitResult(
                        claim,
                        v3Result(invalidAlias, DelegationOutcome.SUCCEEDED),
                        NOW.plusSeconds(3)))
                .expectError()
                .verify();

        assertThat(store.find(handle.handleId()).block().status()).isEqualTo(DelegationStatus.RUNNING);
    }

    private DelegationCommand copyWithDifferentCanonicalCommand(DelegationCommand source) {
        String commandJson = "{\"schemaVersion\":1,\"operation\":\"conflicting-test\"}";
        String commandFingerprint = sha256(commandJson);
        String requestFingerprint = sha256(source.delegationKey() + "|" + commandFingerprint
                + (source.context() == null ? "" : "|" + source.context().digest()));
        return new DelegationCommand(
                source.delegationKey(),
                requestFingerprint,
                source.kind(),
                source.parent(),
                source.topology(),
                source.target(),
                commandJson,
                source.commandSchemaVersion(),
                commandFingerprint,
                source.context(),
                source.availableAt(),
                source.maxAttempts());
    }

    private DelegationParentCoordinates parent() {
        UUID turnId = UUID.randomUUID();
        return new DelegationParentCoordinates(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                turnId,
                turnId,
                UUID.randomUUID(),
                UUID.randomUUID());
    }

    private DelegationContextEnvelope context() {
        String packetJson = "{\"schemaVersion\":\"1.0\",\"keyId\":\"runtime-test-key\","
                + "\"expiresAt\":\"2026-07-12T12:00:00Z\","
                + "\"integritySignature\":\"test-signature\",\"allowScopeExpansion\":false}";
        return new DelegationContextEnvelope(
                packetJson,
                sha256(packetJson),
                "runtime-test-key",
                Instant.parse("2026-07-12T12:00:00Z"),
                "1.0");
    }

    private DelegationResultDraft result(DelegationClaim claim, DelegationOutcome outcome) {
        return result(claim.topology().childExecutionId(), outcome);
    }

    private DelegationResultDraft result(UUID childRunId, DelegationOutcome outcome) {
        String resultJson = "{\"schemaVersion\":1,\"summary\":\"durable result\"}";
        return new DelegationResultDraft(
                outcome,
                childRunId,
                resultJson,
                1,
                sha256(resultJson));
    }

    private DelegationResultDraft v3Result(UUID childRunId, DelegationOutcome outcome) {
        String resultJson = "{\"childRunId\":\"" + childRunId
                + "\",\"schemaVersion\":\"1.0\",\"summary\":\"durable result\"}";
        return new DelegationResultDraft(
                outcome,
                childRunId,
                resultJson,
                1,
                sha256(resultJson));
    }

    private PreparedLate prepareLate(String key) {
        DelegationHandle handle = store.enqueue(command(key, NOW)).block();
        DelegationClaim execution = store.claimNext(
                "background-owner", NOW, Duration.ofSeconds(30)).block();
        store.commitResult(execution, result(execution, DelegationOutcome.SUCCEEDED), NOW.plusSeconds(1)).block();
        insertAcceptedTurn(handle.parent());
        DelegationReentryClaim claim = store.claimReentry(
                "reentry-owner", NOW.plusSeconds(2), Duration.ofSeconds(30)).block();
        return new PreparedLate(handle, claim);
    }

    private void insertAcceptedTurn(DelegationParentCoordinates parent) {
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    INSERT INTO chat_messages(
                        id, session_id, parent_id, branch_id, turn_id, task_id,
                        role, content, created_at, version
                    ) VALUES (
                        '%s', '%s', NULL, '%s', '%s', '%s',
                        'USER', 'accepted user turn', now(), 0
                    )
                    """.formatted(
                    parent.turnId(),
                    parent.sessionId(),
                    parent.branchId(),
                    parent.turnId(),
                    parent.taskId()));
        } catch (SQLException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void insertAssistant(
            Connection connection,
            DelegationParentCoordinates parent,
            UUID messageId,
            String content
    ) throws SQLException {
        execute(connection, """
                INSERT INTO chat_messages(
                    id, session_id, parent_id, branch_id, turn_id, task_id,
                    role, content, workflow_trace, runtime_status,
                    interaction_mode, created_at, version
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s',
                    'ASSISTANT', '%s', '{}'::jsonb, 'COMPLETED',
                    'AGENT', now(), 0
                )
                """.formatted(
                messageId,
                parent.sessionId(),
                parent.parentMessageId(),
                parent.branchId(),
                parent.turnId(),
                parent.taskId(),
                content.replace("'", "''")));
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private long count(String table) throws SQLException {
        try (Connection connection = jdbcConnection()) {
            return Long.parseLong(value(connection, "SELECT count(*) FROM " + table));
        }
    }

    private String value(String sql) throws SQLException {
        try (Connection connection = jdbcConnection()) {
            return value(connection, sql);
        }
    }

    private static Connection jdbcConnection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private static void applyMigration(Connection connection, String resource) throws SQLException {
        for (String statement : splitStatements(resource(resource))) {
            execute(connection, statement);
        }
    }

    private static void execute(Connection connection, String statementText) throws SQLException {
        String sql = statementText == null ? "" : statementText.trim();
        if (!sql.isBlank()) {
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }
    }

    private static String value(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean dollarQuoted = false;
        boolean singleQuoted = false;
        boolean lineComment = false;
        for (int index = 0; index < sql.length(); index++) {
            char character = sql.charAt(index);
            if (lineComment) {
                current.append(character);
                if (character == '\n' || character == '\r') {
                    lineComment = false;
                }
                continue;
            }
            if (!dollarQuoted && !singleQuoted && character == '-'
                    && index + 1 < sql.length() && sql.charAt(index + 1) == '-') {
                lineComment = true;
                current.append("--");
                index++;
                continue;
            }
            if (!singleQuoted && index + 1 < sql.length()
                    && character == '$' && sql.charAt(index + 1) == '$') {
                dollarQuoted = !dollarQuoted;
                current.append("$$");
                index++;
                continue;
            }
            if (!dollarQuoted && character == '\'') {
                current.append(character);
                if (singleQuoted && index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
                    current.append('\'');
                    index++;
                    continue;
                }
                singleQuoted = !singleQuoted;
                continue;
            }
            if (character == ';' && !dollarQuoted && !singleQuoted) {
                statements.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(character);
        }
        if (!current.isEmpty()) {
            statements.add(current.toString());
        }
        return statements;
    }

    private static String resource(String path) {
        try (InputStream stream = PostgresDurableDelegationStorePostgresTest.class.getResourceAsStream(path)) {
            assertThat(stream).as("migration resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read " + path, error);
        }
    }

    private record PreparedLate(
            DelegationHandle handle,
            DelegationReentryClaim claim
    ) {
    }
}
