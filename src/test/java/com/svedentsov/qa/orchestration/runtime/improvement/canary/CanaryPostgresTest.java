package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class CanaryPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void databaseKeepsExactJourneyAndEmergencyStopBlocksFurtherUse() throws Exception {
        CanaryPlan plan = CanaryTestFixtures.plan(CanaryTestFixtures.cohort(1));
        ExposureReceipt firstExposure = CanaryTestFixtures.POLICY.exposure(
            plan, CanaryTestFixtures.inCohortExposure(
                plan, UUID.fromString("93000000-0000-0000-0000-000000000001")));
        MonitorCommand monitorCommand = new MonitorCommand(
            UUID.fromString("93000000-0000-0000-0000-000000000002"), plan.planId(),
            CanaryTestFixtures.AS_OF.plusSeconds(600));
        MonitoringRecord monitoring = CanaryTestFixtures.POLICY.monitoring(
            plan, monitorCommand, new ObservationReadResult(
                ObservationReadStatus.PRESENT, CanaryTestFixtures.regressingObservation(plan),
                monitorCommand.asOf(), "PRESENT"));
        EmergencyStopRecord stop = CanaryTestFixtures.emergencyRecord(
            CanaryTestFixtures.emergencyClaim(new EmergencyTarget(
                EmergencyScope.GLOBAL, null, null, null)));
        UUID rollbackId = CanaryPolicy.automaticRollbackId(monitoring.monitoringId(), plan.planId());
        RollbackCommand rollback = CanaryTestFixtures.POLICY.rollbackCommand(
            plan, rollbackId, monitoring.reason(), monitoring.recordHash(), monitorCommand.asOf());
        RollbackReceipt receipt = CanaryTestFixtures.rollbackReceipt(rollback);

        try (Connection connection = connection()) {
            apply(connection, "V293__Create_skills_tables.sql");
            apply(connection, "V373__Create_reviewed_canary_governance.sql");
            apply(connection, "V377__Make_reviewed_canary_operational.sql");
            apply(connection, "V378__Persist_canary_execution_and_recovery.sql");
            apply(connection, "V410__Fix_canary_rollback_recovery_claim.sql");

            assertEquals(0, claimPendingRollbackCount(connection));

            assertTrue(append(connection, "append_agent_improvement_canary_plan", plan));
            assertFalse(append(connection, "append_agent_improvement_canary_plan", plan));
            assertEquals(3, count(connection, "agent_improvement_canary_journal"));
            assertTrue(journalChainIsExact(connection, plan.planId()));

            CanaryHashing.EncodedDocument planDocument = CanaryTestFixtures.HASHING.encode(plan);
            String conflictingJson = planDocument.json().replace(
                "\"planHash\":\"" + plan.planHash() + "\"",
                "\"planHash\":\"" + CanaryTestFixtures.sha("different-plan") + "\"");
            assertSqlState(() -> appendRaw(
                connection, "append_agent_improvement_canary_plan", conflictingJson,
                CanaryTestFixtures.sha(conflictingJson)), "23505");

            assertTrue(append(connection, "append_agent_improvement_canary_exposure", firstExposure));
            assertFalse(append(connection, "append_agent_improvement_canary_exposure", firstExposure));
            ExposureReceipt repeatedExposure = CanaryTestFixtures.POLICY.exposure(
                plan, CanaryTestFixtures.exposure(
                    plan, UUID.fromString("93000000-0000-0000-0000-000000000011"),
                    firstExposure.subjectStableHash()));
            assertTrue(append(connection,
                "append_agent_improvement_canary_exposure", repeatedExposure));
            ExposureReceipt overLimit = CanaryTestFixtures.POLICY.exposure(
                plan, CanaryTestFixtures.inCohortExposure(
                    plan, UUID.fromString("93000000-0000-0000-0000-000000000012")));
            assertSqlState(() -> append(
                connection, "append_agent_improvement_canary_exposure", overLimit), "23514");
            assertTrue(append(connection, "append_agent_improvement_canary_monitoring", monitoring));

            assertTrue(append(connection, "append_agent_improvement_canary_emergency_stop", stop));
            ExposureReceipt blockedExposure = CanaryTestFixtures.POLICY.exposure(
                plan, CanaryTestFixtures.exposure(
                    plan, UUID.fromString("93000000-0000-0000-0000-000000000003"),
                    firstExposure.subjectStableHash()));
            assertSqlState(() -> append(
                connection, "append_agent_improvement_canary_exposure", blockedExposure), "23514");

            RollbackReservation reservation = reserve(connection, rollback);
            assertTrue(reservation.createdNew());
            assertTrue(append(connection,
                "append_agent_improvement_canary_rollback_receipt", receipt));
            assertEquals(1, count(connection, "agent_improvement_canary_rollback_receipts"));
            assertEquals(1, count(connection, "agent_improvement_canary_emergency_stops"));
            assertTrue(journalChainIsExact(connection, plan.planId()));

            assertSqlState(() -> execute(connection,
                "UPDATE agent_improvement_canary_plans SET max_subjects = 5000"), "23514");
            assertSqlState(() -> execute(connection,
                "DELETE FROM agent_improvement_canary_journal"), "23514");
        }
    }

    private boolean append(Connection connection, String function, Object value) throws SQLException {
        CanaryHashing.EncodedDocument document = CanaryTestFixtures.HASHING.encode(value);
        return appendRaw(connection, function, document.json(), document.documentHash());
    }

    private boolean appendRaw(
        Connection connection,
        String function,
        String json,
        String documentHash
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "SELECT stored_hash, created_new FROM " + function + "(?, ?)")) {
            statement.setString(1, json);
            statement.setString(2, documentHash);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertTrue(result.getString(1).trim().matches("[0-9a-f]{64}"));
                return result.getBoolean(2);
            }
        }
    }

    private RollbackReservation reserve(Connection connection, RollbackCommand command) throws SQLException {
        CanaryHashing.EncodedDocument document = CanaryTestFixtures.HASHING.encode(command);
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_sequence, stored_hash, created_new
                FROM reserve_agent_improvement_canary_rollback(?, ?)
                """)) {
            statement.setString(1, document.json());
            statement.setString(2, document.documentHash());
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return new RollbackReservation(
                    command, result.getLong(1), result.getString(2).trim(), result.getBoolean(3));
            }
        }
    }

    private boolean journalChainIsExact(Connection connection, UUID planId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT COALESCE(BOOL_AND(
                    CASE WHEN sequence_no = 1 THEN previous_event_hash = repeat('0', 64)
                         ELSE previous_event_hash = prior_hash END
                ), FALSE)
                FROM (
                    SELECT sequence_no, previous_event_hash,
                           LAG(event_hash) OVER (ORDER BY sequence_no) AS prior_hash
                    FROM agent_improvement_canary_journal
                    WHERE plan_id = ?
                ) chain
                """)) {
            statement.setObject(1, planId);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return result.getBoolean(1);
            }
        }
    }

    private int count(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            assertTrue(result.next());
            return result.getInt(1);
        }
    }

    private int claimPendingRollbackCount(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT COUNT(*)
                FROM claim_pending_agent_improvement_canary_rollbacks(?, ?, ?)
                """)) {
            statement.setString(1, "postgres-contract-worker");
            statement.setInt(2, 25);
            statement.setInt(3, 120);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return result.getInt(1);
            }
        }
    }

    private void apply(Connection connection, String migration) throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
            "db/migration/" + migration)) {
            if (stream == null) throw new IllegalStateException("Missing migration " + migration);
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

    @FunctionalInterface
    private interface SqlCall {
        void run() throws Exception;
    }
}
