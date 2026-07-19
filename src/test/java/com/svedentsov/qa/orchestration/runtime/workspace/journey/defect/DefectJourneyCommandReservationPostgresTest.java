package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class DefectJourneyCommandReservationPostgresTest {

    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final String ZERO = "0".repeat(64);
    private static final String SCOPE_HASH = "a".repeat(64);
    private static final String ORIGINAL_HASH = "b".repeat(64);
    private static final String ANALYSIS_HASH = "c".repeat(64);
    private static final Instant REQUESTED_AT = Instant.parse("2026-07-13T10:00:00Z");

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform_j3_reservation")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void reservationIsAtomicRecoverableOwnerBoundAndProtectedFromDirectWrites() throws Exception {
        UUID workspaceId = UUID.randomUUID();
        migrateAndSeed(workspaceId);

        UUID journeyId = UUID.randomUUID();
        String key = "j3:analyze:atomic";
        String commandHash = sha256("exact-command");

        assertDirectReservationRejectedEvenWhenOwnerSpoofsTheLocalContext(
            workspaceId, journeyId, key, commandHash
        );

        List<ReserveResult> race = concurrently(8, () -> reserve(
            UUID.randomUUID(), UUID.randomUUID(), journeyId, workspaceId,
            1, ZERO, key, commandHash, REQUESTED_AT
        ));
        assertThat(race).filteredOn(item -> item.status().equals("ACQUIRED")).hasSize(1);
        assertThat(race).filteredOn(item -> item.status().equals("IN_PROGRESS")).hasSize(7);
        ReserveResult acquired = race.stream()
            .filter(item -> item.status().equals("ACQUIRED"))
            .findFirst()
            .orElseThrow();
        assertThat(count("agent_workspace_defect_journey_commands")).isOne();

        assertSqlState(() -> reserve(
            UUID.randomUUID(), UUID.randomUUID(), journeyId, workspaceId,
            1, ZERO, "j3:another-command-for-sequence", sha256("divergent"), REQUESTED_AT
        ), "23505");
        assertSqlState(() -> reserve(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), workspaceId,
            2, sha256("missing-head"), "j3:stale-head", sha256("stale"), REQUESTED_AT
        ), "23514");
        assertSqlState(() -> reserve(
            UUID.randomUUID(), UUID.randomUUID(), journeyId, workspaceId,
            1, ZERO, key, commandHash, REQUESTED_AT.plusSeconds(1)
        ), "23505");

        String snapshotHash = sha256("snapshot:atomic");
        appendState(
            journeyId, workspaceId, 1, ZERO, key, commandHash, snapshotHash, REQUESTED_AT
        );
        assertDirectCompletionRejectedEvenWhenOwnerSpoofsTheLocalContext(
            acquired.reservationId(), snapshotHash
        );
        assertThat(count("agent_workspace_defect_journey_command_completions")).isZero();

        // Имитируется авария: снимок уже зафиксирован, completion ещё отсутствует.
        ReserveResult recovered = reserve(
            UUID.randomUUID(), UUID.randomUUID(), journeyId, workspaceId,
            1, ZERO, key, commandHash, REQUESTED_AT
        );
        assertThat(recovered.status()).isEqualTo("COMPLETED");
        assertThat(recovered.reservationId()).isEqualTo(acquired.reservationId());
        assertThat(recovered.snapshotHash()).contains(snapshotHash);
        assertThat(count("agent_workspace_defect_journey_command_completions")).isOne();

        assertSqlState(() -> complete(
            acquired.reservationId(), UUID.randomUUID(), snapshotHash
        ), "42501");
        CompletionResult replayedCompletion = complete(
            acquired.reservationId(), acquired.ownerToken(), snapshotHash
        );
        assertThat(replayedCompletion.createdNew()).isFalse();
        assertThat(replayedCompletion.snapshotHash()).isEqualTo(snapshotHash);

        assertMismatchedSnapshotCannotCompleteAnotherReservation(workspaceId);

        try (Connection connection = connection()) {
            assertSqlState(() -> execute(connection, """
                UPDATE agent_workspace_defect_journey_commands
                SET command_hash = repeat('f', 64)
                WHERE reservation_id = '%s'
                """.formatted(acquired.reservationId())), "23514");
            assertSqlState(() -> execute(connection, """
                DELETE FROM agent_workspace_defect_journey_command_completions
                WHERE reservation_id = '%s'
                """.formatted(acquired.reservationId())), "23514");
            assertSqlState(() -> execute(connection,
                "TRUNCATE agent_workspace_defect_journey_command_completions"), "23514");
            assertSqlState(() -> execute(connection, """
                TRUNCATE agent_workspace_defect_journey_command_completions,
                         agent_workspace_defect_journey_commands
                """), "23514");
        }
    }

    private void assertMismatchedSnapshotCannotCompleteAnotherReservation(UUID workspaceId)
        throws Exception {
        UUID journeyId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        UUID ownerToken = UUID.randomUUID();
        String key = "j3:mismatched-result";
        String reservedCommandHash = sha256("reserved-command");
        ReserveResult acquired = reserve(
            reservationId, ownerToken, journeyId, workspaceId,
            1, ZERO, key, reservedCommandHash, REQUESTED_AT
        );
        assertThat(acquired.status()).isEqualTo("ACQUIRED");
        String snapshotHash = sha256("mismatched-snapshot");
        appendState(
            journeyId, workspaceId, 1, ZERO, key,
            sha256("another-command"), snapshotHash, REQUESTED_AT
        );
        assertSqlState(() -> complete(reservationId, ownerToken, snapshotHash), "23514");
        assertSqlState(() -> reserve(
            UUID.randomUUID(), UUID.randomUUID(), journeyId, workspaceId,
            1, ZERO, key, reservedCommandHash, REQUESTED_AT
        ), "23514");
    }

    private void assertDirectReservationRejectedEvenWhenOwnerSpoofsTheLocalContext(
        UUID workspaceId,
        UUID journeyId,
        String key,
        String commandHash
    ) throws SQLException {
        UUID reservationId = UUID.randomUUID();
        try (Connection connection = connection(); Statement context = connection.createStatement();
             PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_workspace_defect_journey_commands(
                    reservation_id,owner_token,journey_id,tenant_id,project_id,workspace_id,
                    scope_hash,expected_sequence,expected_previous_snapshot_hash,
                    idempotency_key,command_hash,requested_at
                ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
                """)) {
            context.execute("SELECT set_config('app.j3_command_reservation_insert_id','"
                + reservationId + "',false)");
            int index = 1;
            statement.setObject(index++, reservationId);
            statement.setObject(index++, UUID.randomUUID());
            statement.setObject(index++, journeyId);
            statement.setString(index++, "tenant-a");
            statement.setString(index++, "project-a");
            statement.setObject(index++, workspaceId);
            statement.setString(index++, SCOPE_HASH);
            statement.setLong(index++, 1);
            statement.setString(index++, ZERO);
            statement.setString(index++, key);
            statement.setString(index++, commandHash);
            statement.setTimestamp(index, Timestamp.from(REQUESTED_AT));
            assertSqlState(statement::executeUpdate, "42501");
        }
    }

    private void assertDirectCompletionRejectedEvenWhenOwnerSpoofsTheLocalContext(
        UUID reservationId,
        String snapshotHash
    ) throws SQLException {
        try (Connection connection = connection(); Statement context = connection.createStatement();
             PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_workspace_defect_journey_command_completions(
                    reservation_id,snapshot_hash
                ) VALUES (?,?)
                """)) {
            context.execute("SELECT set_config('app.j3_command_completion_insert_id','"
                + reservationId + "',false)");
            statement.setObject(1, reservationId);
            statement.setString(2, snapshotHash);
            // Строка уже существует, но BEFORE INSERT обязан остановить подделку раньше UNIQUE.
            assertSqlState(statement::executeUpdate, "42501");
        }
    }

    private ReserveResult reserve(
        UUID reservationId,
        UUID ownerToken,
        UUID journeyId,
        UUID workspaceId,
        long expectedSequence,
        String previousHash,
        String idempotencyKey,
        String commandHash,
        Instant requestedAt
    ) throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT reservation_status,stored_reservation_id,stored_snapshot_hash
                FROM reserve_workspace_defect_journey_command(?,?,?,?,?,?,?,?,?,?,?,?)
                """)) {
            int index = 1;
            statement.setObject(index++, reservationId);
            statement.setObject(index++, ownerToken);
            statement.setObject(index++, journeyId);
            statement.setString(index++, "tenant-a");
            statement.setString(index++, "project-a");
            statement.setObject(index++, workspaceId);
            statement.setString(index++, SCOPE_HASH);
            statement.setLong(index++, expectedSequence);
            statement.setString(index++, previousHash);
            statement.setString(index++, idempotencyKey);
            statement.setString(index++, commandHash);
            statement.setTimestamp(index, Timestamp.from(requestedAt));
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new ReserveResult(
                    result.getString(1), result.getObject(2, UUID.class), ownerToken,
                    Optional.ofNullable(result.getString(3)).map(String::trim).filter(v -> !v.isEmpty())
                );
            }
        }
    }

    private CompletionResult complete(UUID reservationId, UUID ownerToken, String snapshotHash)
        throws SQLException {
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT completed_new,stored_snapshot_hash
                FROM complete_workspace_defect_journey_command(?,?,?)
                """)) {
            statement.setObject(1, reservationId);
            statement.setObject(2, ownerToken);
            statement.setString(3, snapshotHash);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new CompletionResult(result.getBoolean(1), result.getString(2).trim());
            }
        }
    }

    private void appendState(
        UUID journeyId,
        UUID workspaceId,
        long sequence,
        String previousHash,
        String idempotencyKey,
        String commandHash,
        String snapshotHash,
        Instant createdAt
    ) throws Exception {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("journeyId", journeyId.toString());
        document.put("sequence", sequence);
        document.put("stage", "ANALYZED");
        document.put("previousSnapshotHash", previousHash);
        document.put("snapshotHash", snapshotHash);
        document.put("lastIdempotencyKey", idempotencyKey);
        document.put("lastCommandHash", commandHash);
        document.put("scope", Map.of(
            "tenantId", "tenant-a", "projectId", "project-a",
            "workspaceId", workspaceId.toString()
        ));
        document.put("originalRun", Map.of("receiptHash", ORIGINAL_HASH));
        document.put("analysis", Map.of("analysisHash", ANALYSIS_HASH));
        String json = MAPPER.writeValueAsString(document);
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_hash,stored_sequence,created_new
                FROM append_workspace_defect_journey_state(
                    ?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?
                )
                """)) {
            int index = 1;
            statement.setObject(index++, journeyId);
            statement.setLong(index++, sequence);
            statement.setString(index++, "tenant-a");
            statement.setString(index++, "project-a");
            statement.setObject(index++, workspaceId);
            statement.setString(index++, SCOPE_HASH);
            statement.setString(index++, "ANALYZED");
            statement.setString(index++, previousHash);
            statement.setString(index++, ORIGINAL_HASH);
            statement.setString(index++, ANALYSIS_HASH);
            for (int optional = 0; optional < 5; optional++) {
                statement.setNull(index++, Types.CHAR);
            }
            statement.setString(index++, idempotencyKey);
            statement.setString(index++, commandHash);
            statement.setString(index++, snapshotHash);
            statement.setString(index++, sha256(json));
            statement.setString(index++, json);
            statement.setTimestamp(index, Timestamp.from(createdAt));
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1).trim()).isEqualTo(snapshotHash);
                assertThat(result.getLong(2)).isEqualTo(sequence);
                assertThat(result.getBoolean(3)).isTrue();
            }
        }
    }

    private void migrateAndSeed(UUID workspaceId) throws Exception {
        try (Connection connection = connection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V366__Create_run_defect_retest_journey.sql");
            apply(connection, "V388__Reserve_j3_commands_before_external_actions.sql");
            try (PreparedStatement workspace = connection.prepareStatement("""
                    INSERT INTO agent_task_workspaces(
                        id,status,repo_root,worktree_path,base_ref,branch_name,
                        runtime_mode_id,runtime_mode_fingerprint,
                        runtime_profile_status,runtime_profile_json
                    ) VALUES (?, 'READY', '/repo', '/repo/j3', 'HEAD', 'agent/j3',
                              'AGENT_DEFAULT', 'profile-v1', 'FROZEN', '{}')
                    """)) {
                workspace.setObject(1, workspaceId);
                assertThat(workspace.executeUpdate()).isOne();
            }
        }
    }

    private void apply(Connection connection, String migration) throws IOException, SQLException {
        try (var stream = getClass().getResourceAsStream("/db/migration/" + migration)) {
            if (stream == null) {
                throw new IOException("Не найдена миграция " + migration);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private <T> List<T> concurrently(int count, SqlSupplier<T> supplier) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(count);
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return supplier.get();
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<T> result = new ArrayList<>();
            for (Future<T> future : futures) {
                result.add(future.get(20, TimeUnit.SECONDS));
            }
            return List.copyOf(result);
        } finally {
            executor.shutdownNow();
        }
    }

    private long count(String table) throws SQLException {
        try (Connection connection = connection(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM " + table)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()
        );
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void assertSqlState(SqlAction action, String expected) {
        assertThatThrownBy(action::run)
            .isInstanceOf(SQLException.class)
            .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo(expected));
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private record ReserveResult(
        String status,
        UUID reservationId,
        UUID ownerToken,
        Optional<String> snapshotHash
    ) {
    }

    private record CompletionResult(boolean createdNew, String snapshotHash) {
    }

    @FunctionalInterface
    private interface SqlSupplier<T> {
        T get() throws Exception;
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws Exception;
    }
}
