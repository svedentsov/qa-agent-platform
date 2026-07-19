package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.assistant.contract.AssistantRuntimeStatus;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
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
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class AgentRuntimeTurnCommitRepositoryPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_turn_commit")
            .withUsername("qa")
            .withPassword("qa");

    private AgentRuntimeTurnCommitRepository repository;
    private DatabaseClient databaseClient;
    private TransactionalOperator transactionalOperator;

    @BeforeAll
    static void migrate() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    CREATE TABLE chat_messages (
                        id UUID PRIMARY KEY,
                        session_id UUID NOT NULL,
                        role VARCHAR(50) NOT NULL,
                        content TEXT NOT NULL,
                        parent_id UUID,
                        branch_id UUID,
                        turn_id UUID,
                        task_id UUID,
                        runtime_status VARCHAR(40),
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                        CONSTRAINT uq_test_turn_commit_message_session_id UNIQUE (session_id, id)
                    )
                    """);
            applyMigration(connection, "/db/migration/V344__Create_atomic_agent_turn_commit_outbox.sql");
        }
    }

    @BeforeEach
    void setUp() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "TRUNCATE TABLE agent_turn_commit_outbox, agent_turn_commits, chat_messages");
        }
        PostgresqlConnectionConfiguration configuration = PostgresqlConnectionConfiguration.builder()
                .host(postgres.getHost())
                .port(postgres.getFirstMappedPort())
                .database(postgres.getDatabaseName())
                .username(postgres.getUsername())
                .password(postgres.getPassword())
                .build();
        PostgresqlConnectionFactory connectionFactory = new PostgresqlConnectionFactory(configuration);
        databaseClient = DatabaseClient.create(connectionFactory);
        transactionalOperator = TransactionalOperator.create(new R2dbcTransactionManager(connectionFactory));
        repository = new AgentRuntimeTurnCommitRepository(databaseClient, ignored -> UUID.randomUUID());
    }

    @Test
    void pendingApprovalAdvancesOnceToTerminalAndRefreshesPublishedOutbox() throws SQLException {
        Fixture fixture = fixture();
        List<UUID> evidenceManifest = List.of(UUID.randomUUID());
        AgentRuntimeTurnCommit pending = repository.commit(
                fixture.pendingAssistant(), fixture.correlation(), evidenceManifest).block();

        assertThat(pending).isNotNull();
        assertThat(pending.outcome()).isEqualTo(TurnOutcome.PENDING_APPROVAL);
        assertThat(pending.evidenceManifestHash())
                .isEqualTo(AgentRuntimeTurnCommitRepository.manifestHash(evidenceManifest));
        OutboxSnapshot initialOutbox = outboxSnapshot(fixture);
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    UPDATE agent_turn_commit_outbox
                       SET status = 'PUBLISHED', published_at = now()
                     WHERE branch_id = '%s' AND turn_id = '%s'
                    """.formatted(fixture.branchId(), fixture.turnId()));
        }

        AgentRuntimeTurnCommit terminal = repository.commit(
                fixture.terminalAssistant(), fixture.correlation(), evidenceManifest).block();

        assertThat(terminal).isNotNull();
        assertThat(terminal.assistantMessageId()).isEqualTo(fixture.terminalAssistant().getId());
        assertThat(terminal.outcome()).isEqualTo(TurnOutcome.CONTROLLED_STOP);
        CommitSnapshot terminalCommit = commitSnapshot(fixture);
        assertThat(terminalCommit.assistantMessageId()).isEqualTo(fixture.terminalAssistant().getId());
        assertThat(terminalCommit.outcome()).isEqualTo("CONTROLLED_STOP");
        OutboxSnapshot refreshed = outboxSnapshot(fixture);
        assertThat(refreshed.eventId()).isNotEqualTo(initialOutbox.eventId());
        assertThat(refreshed.status()).isEqualTo("PENDING");
        assertThat(refreshed.publishedAt()).isNull();
        assertThat(refreshed.payload())
                .contains(fixture.terminalAssistant().getId().toString())
                .contains("CONTROLLED_STOP");

        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    UPDATE agent_turn_commit_outbox
                       SET status = 'PUBLISHED', published_at = now()
                     WHERE branch_id = '%s' AND turn_id = '%s'
                    """.formatted(fixture.branchId(), fixture.turnId()));
        }
        CommitSnapshot beforeExactReplay = commitSnapshot(fixture);
        OutboxSnapshot beforeExactReplayOutbox = outboxSnapshot(fixture);

        AgentRuntimeTurnCommit replay = repository.commit(
                fixture.terminalAssistant(), fixture.correlation(), evidenceManifest).block();

        assertThat(replay).isEqualTo(terminal);
        assertThat(commitSnapshot(fixture)).isEqualTo(beforeExactReplay);
        assertThat(outboxSnapshot(fixture)).isEqualTo(beforeExactReplayOutbox);
    }

    @Test
    void conflictingReplaysAndManifestChangesFailClosed() throws SQLException {
        Fixture fixture = fixture();
        repository.commit(fixture.pendingAssistant(), fixture.correlation(), List.of()).block();
        CommitSnapshot pendingCommit = commitSnapshot(fixture);
        OutboxSnapshot pendingOutbox = outboxSnapshot(fixture);

        assertConflict(fixture.otherPendingAssistant(), fixture.correlation(), List.of());
        assertConflict(fixture.terminalAssistant(), fixture.correlation(), List.of(UUID.randomUUID()));
        assertThat(commitSnapshot(fixture)).isEqualTo(pendingCommit);
        assertThat(outboxSnapshot(fixture)).isEqualTo(pendingOutbox);

        repository.commit(fixture.terminalAssistant(), fixture.correlation(), List.of()).block();
        CommitSnapshot terminalCommit = commitSnapshot(fixture);
        OutboxSnapshot terminalOutbox = outboxSnapshot(fixture);
        ChatMessage secondTerminal = assistant(
                UUID.randomUUID(), fixture.correlation(), AssistantRuntimeStatus.FAILED);

        assertConflict(persistAssistantAndCommit(secondTerminal, fixture.correlation(), List.of()));
        assertThat(messageExists(secondTerminal.getId())).isFalse();
        assertThat(commitSnapshot(fixture)).isEqualTo(terminalCommit);
        assertThat(outboxSnapshot(fixture)).isEqualTo(terminalOutbox);
    }

    @Test
    void outboxRefreshFailureRollsBackTerminalTransition() throws SQLException {
        Fixture fixture = fixture();
        repository.commit(fixture.pendingAssistant(), fixture.correlation(), List.of()).block();
        CommitSnapshot pendingCommit = commitSnapshot(fixture);
        OutboxSnapshot pendingOutbox = outboxSnapshot(fixture);
        ChatMessage terminalProjection = assistant(
                UUID.randomUUID(), fixture.correlation(), AssistantRuntimeStatus.CONTROLLED_STOP);
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    CREATE OR REPLACE FUNCTION test_fail_turn_commit_outbox_refresh()
                    RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        RAISE EXCEPTION 'test outbox refresh failure' USING ERRCODE = '23514';
                    END $$
                    """);
            execute(connection, """
                    CREATE TRIGGER trg_test_fail_turn_commit_outbox_refresh
                    BEFORE UPDATE ON agent_turn_commit_outbox
                    FOR EACH ROW EXECUTE FUNCTION test_fail_turn_commit_outbox_refresh()
                    """);
        }
        try {
            StepVerifier.create(persistAssistantAndCommit(
                            terminalProjection, fixture.correlation(), List.of()))
                    .expectErrorMatches(error -> error.getMessage() != null
                            && error.getMessage().contains("test outbox refresh failure"))
                    .verify();
        } finally {
            try (Connection connection = jdbcConnection()) {
                execute(connection, "DROP TRIGGER IF EXISTS trg_test_fail_turn_commit_outbox_refresh ON agent_turn_commit_outbox");
                execute(connection, "DROP FUNCTION IF EXISTS test_fail_turn_commit_outbox_refresh()");
            }
        }

        assertThat(commitSnapshot(fixture)).isEqualTo(pendingCommit);
        assertThat(outboxSnapshot(fixture)).isEqualTo(pendingOutbox);
        assertThat(messageExists(terminalProjection.getId())).isFalse();
    }

    @Test
    void inconsistentPriorOutboxFailsClosedWithoutChangingCommit() throws SQLException {
        Fixture fixture = fixture();
        repository.commit(fixture.pendingAssistant(), fixture.correlation(), List.of()).block();
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    UPDATE agent_turn_commit_outbox
                       SET payload_json = jsonb_set(payload_json, '{outcome}', '"FAILED"'::jsonb)
                     WHERE branch_id = '%s' AND turn_id = '%s'
                    """.formatted(fixture.branchId(), fixture.turnId()));
        }
        CommitSnapshot pendingCommit = commitSnapshot(fixture);
        OutboxSnapshot corruptOutbox = outboxSnapshot(fixture);

        assertConflict(fixture.terminalAssistant(), fixture.correlation(), List.of());

        assertThat(commitSnapshot(fixture)).isEqualTo(pendingCommit);
        assertThat(outboxSnapshot(fixture)).isEqualTo(corruptOutbox);
    }

    private void assertConflict(
            ChatMessage assistant,
            AgentRuntimeCorrelationIds correlation,
            List<UUID> evidenceIds
    ) {
        assertConflict(repository.commit(assistant, correlation, evidenceIds));
    }

    private void assertConflict(Mono<AgentRuntimeTurnCommit> commit) {
        StepVerifier.create(commit)
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("conflicts with an already committed outcome"))
                .verify();
    }

    private Mono<AgentRuntimeTurnCommit> persistAssistantAndCommit(
            ChatMessage assistant,
            AgentRuntimeCorrelationIds correlation,
            List<UUID> evidenceIds
    ) {
        Mono<AgentRuntimeTurnCommit> operation = databaseClient.sql("""
                        INSERT INTO chat_messages(
                            id, session_id, role, content, parent_id, branch_id, turn_id, task_id, runtime_status
                        ) VALUES (
                            :id, :sessionId, 'ASSISTANT', :content, :parentId, :branchId,
                            :turnId, :taskId, :runtimeStatus
                        )
                        """)
                .bind("id", assistant.getId())
                .bind("sessionId", assistant.getSessionId())
                .bind("content", assistant.getContent())
                .bind("parentId", assistant.getParentId())
                .bind("branchId", assistant.getBranchId())
                .bind("turnId", assistant.getTurnId())
                .bind("taskId", assistant.getTaskId())
                .bind("runtimeStatus", assistant.getRuntimeStatus().name())
                .fetch()
                .rowsUpdated()
                .flatMap(rows -> rows == 1
                        ? repository.commit(assistant, correlation, evidenceIds)
                        : Mono.error(new IllegalStateException("Assistant insert did not affect exactly one row")));
        return transactionalOperator.transactional(operation);
    }

    private Fixture fixture() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(sessionId),
                        new AgentRuntimeCorrelationIds.BranchId(branchId),
                        new AgentRuntimeCorrelationIds.TurnId(turnId)
                ),
                new AgentRuntimeCorrelationIds.TaskId(taskId),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
        ChatMessage pending = assistant(UUID.randomUUID(), correlation, AssistantRuntimeStatus.PENDING_APPROVAL);
        ChatMessage otherPending = assistant(UUID.randomUUID(), correlation, AssistantRuntimeStatus.PENDING_APPROVAL);
        ChatMessage terminal = assistant(UUID.randomUUID(), correlation, AssistantRuntimeStatus.CONTROLLED_STOP);
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    INSERT INTO chat_messages(id, session_id, role, content, branch_id, turn_id)
                    VALUES ('%s', '%s', 'USER', 'accepted user turn', '%s', '%s')
                    """.formatted(turnId, sessionId, branchId, turnId));
            insertAssistant(connection, pending);
            insertAssistant(connection, otherPending);
            insertAssistant(connection, terminal);
        }
        return new Fixture(
                sessionId,
                branchId,
                turnId,
                correlation,
                pending,
                otherPending,
                terminal
        );
    }

    private static ChatMessage assistant(
            UUID id,
            AgentRuntimeCorrelationIds correlation,
            AssistantRuntimeStatus status
    ) {
        return ChatMessage.builder()
                .id(id)
                .sessionId(correlation.sessionId())
                .parentId(correlation.turnId())
                .branchId(correlation.branchId())
                .turnId(correlation.turnId())
                .taskId(correlation.taskId())
                .role(MessageRole.ASSISTANT)
                .content("runtime projection")
                .runtimeStatus(status)
                .build();
    }

    private static void insertAssistant(Connection connection, ChatMessage assistant) throws SQLException {
        execute(connection, """
                INSERT INTO chat_messages(
                    id, session_id, role, content, parent_id, branch_id, turn_id, task_id, runtime_status
                ) VALUES (
                    '%s', '%s', 'ASSISTANT', 'runtime projection', '%s', '%s', '%s', '%s', '%s'
                )
                """.formatted(
                assistant.getId(),
                assistant.getSessionId(),
                assistant.getParentId(),
                assistant.getBranchId(),
                assistant.getTurnId(),
                assistant.getTaskId(),
                assistant.getRuntimeStatus().name()
        ));
    }

    private static CommitSnapshot commitSnapshot(Fixture fixture) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT assistant_message_id, outcome, evidence_manifest_hash, committed_at
                       FROM agent_turn_commits
                      WHERE branch_id = '%s' AND turn_id = '%s'
                     """.formatted(fixture.branchId(), fixture.turnId()))) {
            assertThat(result.next()).isTrue();
            CommitSnapshot snapshot = new CommitSnapshot(
                    result.getObject("assistant_message_id", UUID.class),
                    result.getString("outcome"),
                    result.getString("evidence_manifest_hash"),
                    result.getObject("committed_at", OffsetDateTime.class)
            );
            assertThat(result.next()).isFalse();
            return snapshot;
        }
    }

    private static OutboxSnapshot outboxSnapshot(Fixture fixture) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT event_id, payload_json::text AS payload, status, created_at, published_at
                       FROM agent_turn_commit_outbox
                      WHERE branch_id = '%s' AND turn_id = '%s'
                     """.formatted(fixture.branchId(), fixture.turnId()))) {
            assertThat(result.next()).isTrue();
            OutboxSnapshot snapshot = new OutboxSnapshot(
                    result.getObject("event_id", UUID.class),
                    result.getString("payload"),
                    result.getString("status"),
                    result.getObject("created_at", OffsetDateTime.class),
                    result.getObject("published_at", OffsetDateTime.class)
            );
            assertThat(result.next()).isFalse();
            return snapshot;
        }
    }

    private static boolean messageExists(UUID messageId) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT EXISTS(SELECT 1 FROM chat_messages WHERE id = '%s')
                     """.formatted(messageId))) {
            assertThat(result.next()).isTrue();
            return result.getBoolean(1);
        }
    }

    private static Connection jdbcConnection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()
        );
    }

    private static void applyMigration(Connection connection, String resource) throws SQLException {
        for (String statement : splitStatements(resource(resource))) {
            execute(connection, statement);
        }
    }

    private static void execute(Connection connection, String statementText) throws SQLException {
        String sql = statementText == null ? "" : statementText.trim();
        if (sql.isBlank()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean dollarQuoted = false;
        boolean singleQuoted = false;
        boolean lineComment = false;
        for (int index = 0; index < sql.length(); index++) {
            char currentChar = sql.charAt(index);
            if (lineComment) {
                current.append(currentChar);
                if (currentChar == '\n' || currentChar == '\r') {
                    lineComment = false;
                }
                continue;
            }
            if (!dollarQuoted && !singleQuoted && currentChar == '-'
                    && index + 1 < sql.length() && sql.charAt(index + 1) == '-') {
                lineComment = true;
                current.append("--");
                index++;
                continue;
            }
            if (!singleQuoted && index + 1 < sql.length()
                    && currentChar == '$' && sql.charAt(index + 1) == '$') {
                dollarQuoted = !dollarQuoted;
                current.append("$$");
                index++;
                continue;
            }
            if (!dollarQuoted && currentChar == '\'') {
                current.append(currentChar);
                if (singleQuoted && index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
                    current.append('\'');
                    index++;
                    continue;
                }
                singleQuoted = !singleQuoted;
                continue;
            }
            if (currentChar == ';' && !dollarQuoted && !singleQuoted) {
                statements.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(currentChar);
        }
        if (!current.isEmpty()) {
            statements.add(current.toString());
        }
        return statements;
    }

    private static String resource(String path) {
        try (InputStream stream = AgentRuntimeTurnCommitRepositoryPostgresTest.class.getResourceAsStream(path)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read migration " + path, error);
        }
    }

    private record Fixture(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            AgentRuntimeCorrelationIds correlation,
            ChatMessage pendingAssistant,
            ChatMessage otherPendingAssistant,
            ChatMessage terminalAssistant
    ) {
    }

    private record CommitSnapshot(
            UUID assistantMessageId,
            String outcome,
            String evidenceManifestHash,
            OffsetDateTime committedAt
    ) {
    }

    private record OutboxSnapshot(
            UUID eventId,
            String payload,
            String status,
            OffsetDateTime createdAt,
            OffsetDateTime publishedAt
    ) {
    }
}
