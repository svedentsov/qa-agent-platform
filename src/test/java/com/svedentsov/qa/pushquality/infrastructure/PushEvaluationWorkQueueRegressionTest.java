package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PushEvaluationWorkQueueRegressionTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "66000000-0000-0000-0000-000000000001"
    );
    private static final UUID OLDEST_RUN_ID = UUID.fromString(
        "66000000-0000-0000-0000-000000000002"
    );
    private static final UUID NEWER_RUN_ID = UUID.fromString(
        "66000000-0000-0000-0000-000000000003"
    );
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_push_work_queue")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient database;
    private static PostgresPushEvaluationWorkRepository repository;

    @BeforeAll
    static void prepareDatabase() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto");
            statement.execute("""
                CREATE TABLE push_evaluation_runs (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    status VARCHAR(24) NOT NULL,
                    started_at TIMESTAMPTZ NOT NULL,
                    profile_version INTEGER NOT NULL
                )
                """);
            statement.execute("""
                CREATE TABLE push_evaluation_jobs (
                    run_id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    status VARCHAR(24) NOT NULL,
                    checkpoint_row_number INTEGER NOT NULL,
                    lease_owner VARCHAR(160),
                    lease_token UUID,
                    lease_expires_at TIMESTAMPTZ,
                    attempt_count INTEGER NOT NULL,
                    next_attempt_at TIMESTAMPTZ NOT NULL,
                    failure_code VARCHAR(80),
                    created_at TIMESTAMPTZ NOT NULL,
                    updated_at TIMESTAMPTZ NOT NULL,
                    pause_requested_at TIMESTAMPTZ
                )
                """);
        }

        database = DatabaseClient.create(ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName()
        ));
        repository = new PostgresPushEvaluationWorkRepository(
            database,
            new R2dbcTransactionManager(database.getConnectionFactory()),
            new ObjectMapper().findAndRegisterModules()
        );
    }

    @AfterEach
    void clearQueue() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("TRUNCATE push_evaluation_jobs, push_evaluation_runs");
        }
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void claimSkipsLockedOldestJobAndReturnsToItAfterTheLockIsReleased()
        throws Exception {
        Instant now = Instant.now().minusSeconds(30);
        insertQueuedJob(
            OLDEST_RUN_ID,
            now,
            now.plusSeconds(1),
            now.plusSeconds(1)
        );
        insertQueuedJob(
            NEWER_RUN_ID,
            now,
            now.plusSeconds(2),
            now.plusSeconds(2)
        );

        try (Connection lockHolder = POSTGRES.createConnection("")) {
            lockHolder.setAutoCommit(false);
            try (PreparedStatement lock = lockHolder.prepareStatement(
                "SELECT run_id FROM push_evaluation_jobs WHERE run_id = ? FOR UPDATE"
            )) {
                lock.setObject(1, OLDEST_RUN_ID);
                try (ResultSet rows = lock.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                }
            }

            ClaimedJob newer = repository.claimNext(
                "worker-newer",
                Instant.now(),
                Duration.ofSeconds(30)
            ).block(Duration.ofSeconds(10));
            assertThat(newer).isNotNull();
            assertThat(newer.runId()).isEqualTo(NEWER_RUN_ID);
            assertThat(newer.attemptCount()).isEqualTo(1);
            assertThat(statusOf(NEWER_RUN_ID)).isEqualTo("CLAIMED");

            lockHolder.commit();
        }

        ClaimedJob oldest = repository.claimNext(
            "worker-oldest",
            Instant.now(),
            Duration.ofSeconds(30)
        ).block(Duration.ofSeconds(10));
        assertThat(oldest).isNotNull();
        assertThat(oldest.runId()).isEqualTo(OLDEST_RUN_ID);
        assertThat(oldest.attemptCount()).isEqualTo(1);
        assertThat(statusOf(OLDEST_RUN_ID)).isEqualTo("CLAIMED");
        assertThat(repository.claimNext(
            "worker-empty",
            Instant.now(),
            Duration.ofSeconds(30)
        ).block(Duration.ofSeconds(10))).isNull();
    }

    private static void insertQueuedJob(
        UUID runId,
        Instant startedAt,
        Instant nextAttemptAt,
        Instant createdAt
    ) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             PreparedStatement run = connection.prepareStatement("""
                 INSERT INTO push_evaluation_runs(
                     id, project_id, status, started_at, profile_version
                 ) VALUES (?, ?, 'EVALUATING', ?, 1)
                 """);
             PreparedStatement job = connection.prepareStatement("""
                 INSERT INTO push_evaluation_jobs(
                     run_id, project_id, status, checkpoint_row_number,
                     attempt_count, next_attempt_at, created_at, updated_at
                 ) VALUES (?, ?, 'QUEUED', 0, 0, ?, ?, ?)
                 """)) {
            run.setObject(1, runId);
            run.setObject(2, PROJECT_ID);
            run.setTimestamp(3, java.sql.Timestamp.from(startedAt));
            run.executeUpdate();

            job.setObject(1, runId);
            job.setObject(2, PROJECT_ID);
            job.setTimestamp(3, java.sql.Timestamp.from(nextAttemptAt));
            job.setTimestamp(4, java.sql.Timestamp.from(createdAt));
            job.setTimestamp(5, java.sql.Timestamp.from(createdAt));
            job.executeUpdate();
        }
    }

    private static String statusOf(UUID runId) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             PreparedStatement query = connection.prepareStatement(
                 "SELECT status FROM push_evaluation_jobs WHERE run_id = ?"
             )) {
            query.setObject(1, runId);
            try (ResultSet rows = query.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getString("status");
            }
        }
    }
}
