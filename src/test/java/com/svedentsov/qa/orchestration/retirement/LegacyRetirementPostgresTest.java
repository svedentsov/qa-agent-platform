package com.svedentsov.qa.orchestration.retirement;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class LegacyRetirementPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void databaseRejectsHistoricalSimulationAndKeepsActualTrafficForever() throws Exception {
        try (Connection connection = connection()) {
            apply(connection, "V376__Create_legacy_retirement_evidence.sql");
            String connectedRegistry = sha("connected-registry");
            String connectedJson = registryJson(connectedRegistry, "CONNECTED");
            assertTrue(appendRegistry(connection, connectedJson));
            assertFalse(appendRegistry(connection, connectedJson));

            Instant now = Instant.now();
            assertSqlState(() -> appendForgedReadyAssessment(
                connection, connectedRegistry, now), "23514");
            assertSqlState(() -> appendCoverage(
                connection,
                connectedRegistry,
                now.minusSeconds(31L * 86_400L),
                now.minusSeconds(31L * 86_400L).plusSeconds(300),
                "COMPLETE",
                "historical-coverage"), "23514");
            assertTrue(appendCoverage(
                connection,
                connectedRegistry,
                now.minusSeconds(300),
                now.minusSeconds(10),
                "COMPLETE",
                "recent-coverage"));
            assertFalse(appendCoverage(
                connection,
                connectedRegistry,
                now.minusSeconds(300),
                now.minusSeconds(10),
                "COMPLETE",
                "recent-coverage"));

            assertSqlState(() -> appendTraffic(
                connection,
                connectedRegistry,
                now.minusSeconds(86_400),
                "historical-traffic"), "23514");
            assertTrue(appendTraffic(
                connection,
                connectedRegistry,
                now.minusSeconds(5),
                "actual-traffic"));
            assertEquals(1, count(connection, "agent_legacy_traffic_events"));
            assertSqlState(() -> appendTraffic(
                connection,
                connectedRegistry,
                "wrong-probe",
                now.minusSeconds(5),
                "wrong-probe-traffic"), "23514");

            String disconnectedRegistry = sha("disconnected-registry");
            assertTrue(appendRegistry(connection, registryJson(disconnectedRegistry, "NOT_CONNECTED")));
            assertSqlState(() -> appendTraffic(
                connection,
                disconnectedRegistry,
                now.minusSeconds(5),
                "disconnected-traffic"), "23514");
            assertSqlState(() -> appendCoverage(
                connection,
                disconnectedRegistry,
                now.minusSeconds(120),
                now.minusSeconds(10),
                "COMPLETE",
                "disconnected-probe"), "23514");

            assertSqlState(() -> execute(connection,
                "UPDATE agent_legacy_traffic_events SET entrypoint_id = 'changed'"), "23514");
            assertSqlState(() -> execute(connection,
                "DELETE FROM agent_legacy_traffic_coverage"), "23514");
            assertSqlState(() -> execute(connection,
                "TRUNCATE agent_legacy_traffic_events"), "23514");
        }
    }

    private String registryJson(String registryHash, String probeStatus) {
        return """
            {
              "version": "test-v1",
              "manifestHash": "%s",
              "completeness": "COMPLETE",
              "blockers": [],
              "requiredScanRoots": ["src/main/java"],
              "entries": [{
                "id": "legacy.test",
                "probeStatus": "%s",
                "requiredProbeIds": ["probe-test"]
              }],
              "createdAt": "2026-07-11T00:00:00Z"
            }
            """.formatted(registryHash, probeStatus).strip();
    }

    private boolean appendRegistry(Connection connection, String json) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_hash, created_new
                FROM append_agent_legacy_retirement_registry(?, ?)
                """)) {
            statement.setString(1, json);
            statement.setString(2, sha(json));
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertTrue(result.getString(1).trim().matches("[0-9a-f]{64}"));
                return result.getBoolean(2);
            }
        }
    }

    private boolean appendCoverage(
        Connection connection,
        String registryHash,
        Instant startedAt,
        Instant endedAt,
        String status,
        String idempotencyKey
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_interval_id, created_new
                FROM append_agent_legacy_traffic_coverage(?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, UUID.randomUUID());
            statement.setString(2, registryHash);
            statement.setString(3, "legacy.test");
            statement.setString(4, "probe-test");
            statement.setString(5, "1");
            statement.setObject(6, offset(startedAt));
            statement.setObject(7, offset(endedAt));
            statement.setString(8, status);
            statement.setLong(9, 0);
            statement.setString(10, idempotencyKey);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return result.getBoolean(2);
            }
        }
    }

    private boolean appendTraffic(
        Connection connection,
        String registryHash,
        Instant occurredAt,
        String idempotencyKey
    ) throws SQLException {
        return appendTraffic(
            connection, registryHash, "probe-test", occurredAt, idempotencyKey);
    }

    private boolean appendTraffic(
        Connection connection,
        String registryHash,
        String probeId,
        Instant occurredAt,
        String idempotencyKey
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_event_id, created_new
                FROM append_agent_legacy_traffic_event(?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, UUID.randomUUID());
            statement.setString(2, registryHash);
            statement.setString(3, "legacy.test");
            statement.setString(4, probeId);
            statement.setString(5, sha("consumer"));
            statement.setString(6, sha("correlation"));
            statement.setObject(7, offset(occurredAt));
            statement.setString(8, idempotencyKey);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return result.getBoolean(2);
            }
        }
    }

    private void appendForgedReadyAssessment(
        Connection connection,
        String registryHash,
        Instant now
    ) throws SQLException {
        UUID assessmentId = UUID.randomUUID();
        String assessmentHash = sha("forged-ready-" + assessmentId);
        String json = """
            {
              "assessmentId": "%s",
              "registryHash": "%s",
              "sourceRevision": "revision",
              "consumerSnapshotHash": "",
              "closureEvidenceHash": "",
              "evidenceCutoff": "%s",
              "evaluatedAt": "%s",
              "verdict": "READY_FOR_HUMAN_REVIEW",
              "blockers": [],
              "entrypoints": {},
              "assessmentHash": "%s"
            }
            """.formatted(
                assessmentId,
                registryHash,
                now.minusSeconds(12 * 60).toString(),
                now.toString(),
                assessmentHash).strip();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_hash, created_new
                FROM append_agent_legacy_retirement_assessment(?, ?)
                """)) {
            statement.setString(1, json);
            statement.setString(2, sha(json));
            statement.executeQuery();
        }
    }

    private int count(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            assertTrue(result.next());
            return result.getInt(1);
        }
    }

    private void apply(Connection connection, String migration) throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
            "db/migration/" + migration)) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration " + migration);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void assertSqlState(SqlCall call, String expected) {
        SQLException error = assertThrows(SQLException.class, call::run);
        assertEquals(expected, error.getSQLState());
    }

    private OffsetDateTime offset(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private String sha(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    @FunctionalInterface
    private interface SqlCall {
        void run() throws Exception;
    }
}
