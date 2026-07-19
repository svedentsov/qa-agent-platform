package com.svedentsov.qa.orchestration.runtime.contextpacket;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class ContextPacketConsumptionPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void v355ClaimsConcurrentExactRetryOnceAndRejectsRebindingOrMutation() throws Exception {
        try (Connection connection = connection()) {
            apply(connection, "V355__Protect_context_packet_consumption.sql");
        }

        UUID packetId = UUID.randomUUID();
        UUID consumerId = UUID.randomUUID();
        UUID handleId = UUID.randomUUID();
        Instant expiresAt = Instant.now().plusSeconds(3_600);
        String operation = "EXECUTE:" + "b".repeat(64);
        int contenders = 50;
        ExecutorService executor = Executors.newFixedThreadPool(contenders);
        CountDownLatch ready = new CountDownLatch(contenders);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int index = 0; index < contenders; index++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try (Connection connection = connection()) {
                        return claim(connection, packetId, consumerId, handleId, operation, expiresAt);
                    }
                }));
            }
            ready.await();
            start.countDown();
            List<Boolean> claimed = new ArrayList<>();
            for (Future<Boolean> result : results) {
                claimed.add(result.get());
            }
            assertThat(claimed).containsOnlyOnce(true);
            assertThat(claimed.stream().filter(value -> !value).count()).isEqualTo(contenders - 1L);
        } finally {
            executor.shutdownNow();
        }

        try (Connection connection = connection()) {
            assertThat(count(connection, packetId)).isEqualTo(1);
            Instant databaseNow = databaseNow(connection);
            Instant consumedAt = consumedAt(connection, packetId);
            assertThat(consumedAt).isBetween(databaseNow.minusSeconds(10), databaseNow.plusSeconds(1));

            assertThatThrownBy(() -> claim(
                    connection, packetId, UUID.randomUUID(), handleId, operation, expiresAt))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23505");
            assertThatThrownBy(() -> claim(
                    connection, packetId, consumerId, handleId,
                    "EXECUTE:" + "c".repeat(64), expiresAt))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23505");
            assertThatThrownBy(() -> execute(connection, """
                    UPDATE agent_context_packet_consumptions
                    SET operation = 'tampered'
                    WHERE packet_id = '%s'
                    """.formatted(packetId)))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");
            assertThatThrownBy(() -> execute(connection, """
                    DELETE FROM agent_context_packet_consumptions
                    WHERE packet_id = '%s'
                    """.formatted(packetId)))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");

            assertThatThrownBy(() -> claim(
                    connection, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                    operation, databaseNow.minusSeconds(1)))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("22023");
            assertThatThrownBy(() -> claim(
                    connection, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                    operation, databaseNow.plusSeconds(172_800)))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("22023");
        }
    }

    private boolean claim(
            Connection connection,
            UUID packetId,
            UUID consumerId,
            UUID handleId,
            String operation,
            Instant expiresAt
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT claimed_new
                FROM claim_agent_context_packet_consumption(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, packetId);
            statement.setString(2, "a".repeat(64));
            statement.setString(3, "runtime-key-1");
            statement.setString(4, "4.0");
            statement.setString(5, "DELEGATION");
            statement.setString(6, "DURABLE_DELEGATION");
            statement.setObject(7, consumerId);
            statement.setObject(8, handleId);
            statement.setString(9, operation);
            statement.setObject(10, java.time.OffsetDateTime.ofInstant(
                    expiresAt.minusSeconds(3_600), java.time.ZoneOffset.UTC));
            statement.setObject(11, java.time.OffsetDateTime.ofInstant(expiresAt, java.time.ZoneOffset.UTC));
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getBoolean(1);
            }
        }
    }

    private int count(Connection connection, UUID packetId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT COUNT(*) FROM agent_context_packet_consumptions WHERE packet_id = ?
                """)) {
            statement.setObject(1, packetId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getInt(1);
            }
        }
    }

    private Instant consumedAt(Connection connection, UUID packetId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT consumed_at FROM agent_context_packet_consumptions WHERE packet_id = ?
                """)) {
            statement.setObject(1, packetId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getObject(1, java.time.OffsetDateTime.class).toInstant();
            }
        }
    }

    private Instant databaseNow(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT clock_timestamp()")) {
            assertThat(result.next()).isTrue();
            return result.getObject(1, java.time.OffsetDateTime.class).toInstant();
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void apply(Connection connection, String migration) throws SQLException {
        for (String statement : splitStatements(resource(migration))) {
            execute(connection, statement);
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        if (sql == null || sql.isBlank()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private String resource(String name) {
        String path = "/db/migration/" + name;
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read migration " + path, error);
        }
    }

    private List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean dollarQuoted = false;
        boolean singleQuoted = false;
        for (int index = 0; index < sql.length(); index++) {
            if (!singleQuoted && index + 1 < sql.length()
                    && sql.charAt(index) == '$' && sql.charAt(index + 1) == '$') {
                dollarQuoted = !dollarQuoted;
                current.append("$$");
                index++;
                continue;
            }
            char character = sql.charAt(index);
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
}
