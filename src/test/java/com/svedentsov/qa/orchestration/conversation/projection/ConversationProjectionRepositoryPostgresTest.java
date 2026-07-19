package com.svedentsov.qa.orchestration.conversation.projection;

import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class ConversationProjectionRepositoryPostgresTest {

    private static final String MIGRATION = "/db/migration/V345__Create_conversation_projection_outbox.sql";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    private ConversationProjectionRepository repository;

    @BeforeAll
    static void migrate() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            execute(connection, """
                    CREATE TABLE chat_messages (
                        id UUID PRIMARY KEY,
                        session_id UUID NOT NULL,
                        parent_id UUID,
                        branch_id UUID,
                        turn_id UUID,
                        task_id UUID,
                        role VARCHAR(50) NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_turn_commits (
                        turn_id UUID NOT NULL,
                        session_id UUID NOT NULL,
                        branch_id UUID NOT NULL,
                        task_id UUID NOT NULL,
                        assistant_message_id UUID NOT NULL UNIQUE,
                        outcome VARCHAR(40) NOT NULL,
                        evidence_manifest_hash VARCHAR(64) NOT NULL,
                        committed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                        PRIMARY KEY (branch_id, turn_id)
                    )
                    """);
            applyMigration(connection, MIGRATION);
            applyMigration(connection, MIGRATION);
        }
    }

    @BeforeEach
    void setUp() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "TRUNCATE conversation_projection_inbox, conversation_projection_outbox, agent_turn_commits, chat_messages");
        }
        PostgresqlConnectionConfiguration configuration = PostgresqlConnectionConfiguration.builder()
                .host(postgres.getHost())
                .port(postgres.getFirstMappedPort())
                .database(postgres.getDatabaseName())
                .username(postgres.getUsername())
                .password(postgres.getPassword())
                .build();
        repository = new ConversationProjectionRepository(
                DatabaseClient.create(new PostgresqlConnectionFactory(configuration)));
    }

    @Test
    void chatTriggersCoverOrdinaryTurnsAndCanonicalCommitEnrichesWithoutDuplicate() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID assistantId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    INSERT INTO chat_messages(id, session_id, branch_id, turn_id, task_id, role)
                    VALUES ('%s', '%s', '%s', '%s', '%s', 'USER')
                    """.formatted(turnId, sessionId, branchId, turnId, taskId));
            execute(connection, """
                    INSERT INTO chat_messages(id, session_id, parent_id, branch_id, turn_id, task_id, role)
                    VALUES ('%s', '%s', '%s', '%s', '%s', '%s', 'ASSISTANT')
                    """.formatted(assistantId, sessionId, turnId, branchId, turnId, taskId));

            assertThat(count(connection, "conversation_projection_outbox")).isEqualTo(2);
            assertThat(value(connection, """
                    SELECT payload_json ->> 'outcome'
                    FROM conversation_projection_outbox
                    WHERE event_type = 'ASSISTANT_TURN_COMMITTED_V1'
                    """)).isNull();

            execute(connection, """
                    INSERT INTO agent_turn_commits(
                        turn_id, session_id, branch_id, task_id, assistant_message_id,
                        outcome, evidence_manifest_hash
                    ) VALUES ('%s', '%s', '%s', '%s', '%s', 'SUCCEEDED', '%s')
                    """.formatted(turnId, sessionId, branchId, taskId, assistantId, "a".repeat(64)));

            assertThat(count(connection, "conversation_projection_outbox")).isEqualTo(2);
            assertThat(value(connection, """
                    SELECT payload_json ->> 'outcome'
                    FROM conversation_projection_outbox
                    WHERE event_type = 'ASSISTANT_TURN_COMMITTED_V1'
                    """)).isEqualTo("SUCCEEDED");
        }
    }

    @Test
    void enqueueClaimInboxAckRetryAndBoundedDeadLetterAreCasProtected() {
        Instant now = Instant.parse("2026-07-11T10:15:30Z");
        UUID sessionId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        ConversationProjectionDraft draft = ConversationProjectionDraft.userAccepted(
                sessionId, branchId, turnId, null, now);

        ConversationProjectionEvent first = repository.enqueue(draft).block();
        ConversationProjectionEvent duplicate = repository.enqueue(draft).block();
        assertThat(first).isNotNull();
        assertThat(duplicate).isNotNull();
        assertThat(duplicate.eventId()).isEqualTo(first.eventId());

        ConversationProjectionEvent claim = repository.claimNext(
                "worker-a", now, Duration.ofSeconds(30)).block();
        assertThat(claim).isNotNull();
        assertThat(claim.status()).isEqualTo(ConversationProjectionStatus.CLAIMED);
        assertThat(repository.claimNext("worker-b", now, Duration.ofSeconds(30)).blockOptional()).isEmpty();

        ConversationProjectionInboxClaim inbox = repository.claimConsumer(
                claim.eventId(), "message-index-v1", now, Duration.ofSeconds(30)).block();
        assertThat(inbox).isNotNull();
        assertThat(repository.completeConsumer(inbox, now.plusSeconds(1)).block()).isTrue();
        assertThat(repository.consumerCompleted(claim.eventId(), "message-index-v1").block()).isTrue();
        assertThat(repository.claimConsumer(
                claim.eventId(), "message-index-v1", now.plusSeconds(31), Duration.ofSeconds(30)
        ).blockOptional()).isEmpty();
        assertThat(repository.acknowledge(
                claim.eventId(), UUID.randomUUID(), claim.optimisticVersion(), now.plusSeconds(1)).block()).isFalse();
        assertThat(repository.acknowledge(
                claim.eventId(), claim.claimToken(), claim.optimisticVersion(), now.plusSeconds(1)).block()).isTrue();

        UUID retryTurn = UUID.randomUUID();
        ConversationProjectionDraft retryDraft = new ConversationProjectionDraft(
                "USER_TURN_ACCEPTED_V1:" + retryTurn,
                ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                sessionId, branchId, retryTurn, retryTurn, null, null,
                "{\"schemaVersion\":1,\"eventType\":\"USER_TURN_ACCEPTED_V1\"}",
                now.plusSeconds(2), 2);
        repository.enqueue(retryDraft).block();
        ConversationProjectionEvent firstAttempt = repository.claimNext(
                "worker-a", now.plusSeconds(2), Duration.ofSeconds(30)).block();
        ConversationProjectionEvent retry = repository.retryOrDeadLetter(
                firstAttempt.eventId(), firstAttempt.claimToken(), firstAttempt.optimisticVersion(),
                now.plusSeconds(3), "TEMPORARY", "first failure", now.plusSeconds(3)).block();
        assertThat(retry.status()).isEqualTo(ConversationProjectionStatus.RETRY_WAIT);
        ConversationProjectionEvent secondAttempt = repository.claimNext(
                "worker-b", now.plusSeconds(3), Duration.ofSeconds(30)).block();
        ConversationProjectionEvent dead = repository.retryOrDeadLetter(
                secondAttempt.eventId(), secondAttempt.claimToken(), secondAttempt.optimisticVersion(),
                now.plusSeconds(4), "PERMANENT", "second failure", now.plusSeconds(4)).block();
        assertThat(dead.status()).isEqualTo(ConversationProjectionStatus.DEAD_LETTER);
        assertThat(dead.attemptCount()).isEqualTo(2);
        assertThat(dead.deadLetteredAt()).isNotNull();
    }

    @Test
    void expiredOutboxAndInboxOwnersCannotWriteTerminalState() {
        Instant now = Instant.parse("2026-07-11T12:00:00Z");
        UUID turnId = UUID.randomUUID();
        ConversationProjectionEvent event = repository.enqueue(ConversationProjectionDraft.userAccepted(
                UUID.randomUUID(), UUID.randomUUID(), turnId, null, now
        )).block();
        assertThat(event).isNotNull();

        ConversationProjectionEvent claim = repository.claimNext(
                "worker-expiring", now, Duration.ofSeconds(1)
        ).block();
        assertThat(claim).isNotNull();
        ConversationProjectionInboxClaim inbox = repository.claimConsumer(
                claim.eventId(), "message-index-v1", now, Duration.ofSeconds(1)
        ).block();
        assertThat(inbox).isNotNull();

        Instant expiry = now.plusSeconds(1);
        assertThat(repository.renewClaims(
                claim, inbox, expiry, Duration.ofSeconds(1)
        ).block()).isFalse();
        assertThat(repository.completeConsumer(inbox, expiry).block()).isFalse();
        assertThat(repository.releaseConsumer(inbox, expiry).block()).isFalse();
        assertThat(repository.acknowledge(
                claim.eventId(), claim.claimToken(), claim.optimisticVersion(), expiry
        ).block()).isFalse();
        assertThat(repository.retryOrDeadLetter(
                claim.eventId(), claim.claimToken(), claim.optimisticVersion(), expiry,
                "EXPIRED_OWNER", "must not settle", expiry
        ).blockOptional()).isEmpty();
    }

    @Test
    void heartbeatAtomicallyRenewsFencedOutboxAndInboxClaims() {
        Instant now = Instant.parse("2026-07-11T12:30:00Z");
        UUID turnId = UUID.randomUUID();
        repository.enqueue(ConversationProjectionDraft.userAccepted(
                UUID.randomUUID(), UUID.randomUUID(), turnId, null, now
        )).block();
        ConversationProjectionEvent claim = repository.claimNext(
                "worker-heartbeat", now, Duration.ofSeconds(30)
        ).block();
        assertThat(claim).isNotNull();
        ConversationProjectionInboxClaim inbox = repository.claimConsumer(
                claim.eventId(), "message-index-v1", now, Duration.ofSeconds(30)
        ).block();
        assertThat(inbox).isNotNull();

        assertThat(repository.renewClaims(
                claim, inbox, now.plusSeconds(20), Duration.ofSeconds(30)
        ).block()).isTrue();
        assertThat(repository.completeConsumer(inbox, now.plusSeconds(31)).block()).isTrue();
        assertThat(repository.acknowledge(
                claim.eventId(), claim.claimToken(), claim.optimisticVersion(), now.plusSeconds(31)
        ).block()).isTrue();
    }

    @Test
    void fiftyWorkersProduceOneClaimAndOneTerminalWrite() {
        Instant now = Instant.parse("2026-07-11T13:00:00Z");
        UUID turnId = UUID.randomUUID();
        repository.enqueue(ConversationProjectionDraft.userAccepted(
                UUID.randomUUID(), UUID.randomUUID(), turnId, null, now
        )).block();

        List<ConversationProjectionEvent> claims = Flux.range(0, 50)
                .flatMap(worker -> repository.claimNext(
                        "worker-" + worker, now, Duration.ofSeconds(30)), 50)
                .collectList()
                .block();
        assertThat(claims).hasSize(1);
        ConversationProjectionEvent claim = claims.getFirst();

        List<Boolean> completions = Flux.range(0, 50)
                .flatMap(ignored -> repository.acknowledge(
                        claim.eventId(),
                        claim.claimToken(),
                        claim.optimisticVersion(),
                        now.plusSeconds(1)), 50)
                .collectList()
                .block();
        assertThat(completions).containsOnlyOnce(true);
        assertThat(completions.stream().filter(Boolean::booleanValue).count()).isOne();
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

    private static int count(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM " + table)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private static String value(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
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
        try (InputStream stream = ConversationProjectionRepositoryPostgresTest.class.getResourceAsStream(path)) {
            assertThat(stream).as("migration resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + path, error);
        }
    }
}
