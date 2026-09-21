package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeAdmissionPort.Target;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The fixture carries only synthetic IDs, statuses and fixed hashes. No Golden
 * values, oracle payloads, prompts or model transport leave its isolated DB.
 */
@Tag("push-quality-postgres")
class PostgresPushGoldenNativeAdmissionRepositoryTest {

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("golden_native_admission")
                    .withUsername("qa")
                    .withPassword("qa");
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static PostgresPushGoldenNativeAdmissionRepository repository;

    @BeforeAll
    static void start() throws SQLException {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute(schema());
        }
        var factory = ConnectionFactories.get("r2dbc:postgresql://qa:qa@"
                + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432)
                + "/golden_native_admission");
        repository = new PostgresPushGoldenNativeAdmissionRepository(
                DatabaseClient.create(factory)
        );
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void readyWaveRemainsRunnableWhileUnreadyFailedDatasetKeepsItsCheckpoint()
            throws SQLException {
        UUID projectId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        UUID readyDatasetId = UUID.randomUUID();
        UUID blockedDatasetId = UUID.randomUUID();
        UUID readyWaveId = UUID.randomUUID();
        UUID parentRunId = UUID.randomUUID();

        try (Connection connection = jdbc()) {
            insertDataset(connection, readyDatasetId, projectId, programId,
                    "READY_CASE", "READY_TO_PUBLISH", 1);
            insertDataset(connection, blockedDatasetId, projectId, programId,
                    "FAILED_CASE", "LABELING", 0);
            update(connection, """
                    INSERT INTO push_quality_golden_dataset_waves(
                        id,golden_dataset_id,project_id,wave_number,status
                    ) VALUES (?,?,?,?, 'READY')
                    """, readyWaveId, readyDatasetId, projectId, 1);
            update(connection, """
                    INSERT INTO push_quality_golden_pipeline_runs(
                        id,project_id,program_id,status,completed_at,started_at
                    ) VALUES (?,?,?,'FAILED',clock_timestamp(),clock_timestamp())
                    """, parentRunId, projectId, programId);
            insertFailedCheckpoint(connection, parentRunId, projectId, readyDatasetId,
                    "READY_CASE");
            insertFailedCheckpoint(connection, parentRunId, projectId, blockedDatasetId,
                    "FAILED_CASE");
        }

        List<Target> targets = repository.targets(projectId, programId)
                .collectList()
                .block(TIMEOUT);

        assertThat(targets).hasSize(2);
        Target ready = targets.stream()
                .filter(target -> target.datasetId().equals(readyDatasetId))
                .findFirst()
                .orElseThrow();
        Target blocked = targets.stream()
                .filter(target -> target.datasetId().equals(blockedDatasetId))
                .findFirst()
                .orElseThrow();

        assertThat(ready.checkpoint()).isNotNull();
        assertThat(ready.checkpoint().readyWaveId()).isEqualTo(readyWaveId);
        assertThat(ready.checkpoint().previousRunId()).isNull();
        assertThat(ready.checkpoint().failureCode()).isNull();

        assertThat(blocked.checkpoint()).isNotNull();
        assertThat(blocked.checkpoint().readyWaveId()).isNull();
        assertThat(blocked.checkpoint().previousRunId()).isEqualTo(parentRunId);
        assertThat(blocked.checkpoint().failureCode())
                .isEqualTo("GOLDEN_INDEPENDENT_CONTROL_FAILED");
    }

    private static void insertDataset(Connection connection, UUID datasetId,
            UUID projectId, UUID programId, String evaluatorCode, String status,
            int waveNumber) throws SQLException {
        update(connection, """
                INSERT INTO push_quality_golden_datasets(
                    id,project_id,program_id,evaluator_code,aggregate_revision,
                    source_manifest_hash,authority_manifest_hash,source_item_count,
                    status,authority_model,current_wave_number
                ) VALUES (?,?,?,?,1,?,?,1,?,'AI_OPERATED',?)
                """, datasetId, projectId, programId, evaluatorCode,
                "a".repeat(64), "b".repeat(64), status, waveNumber);
    }

    private static void insertFailedCheckpoint(Connection connection, UUID runId,
            UUID projectId, UUID datasetId, String evaluatorCode) throws SQLException {
        update(connection, """
                INSERT INTO push_quality_golden_pipeline_run_datasets(
                    run_id,project_id,golden_dataset_id,evaluator_code,status,
                    failure_code,revision
                ) VALUES (?,?,?,?,'FAILED','GOLDEN_INDEPENDENT_CONTROL_FAILED',1)
                """, runId, projectId, datasetId, evaluatorCode);
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
    }

    private static void update(Connection connection, String sql, Object... values)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + 1, values[index]);
            }
            statement.executeUpdate();
        }
    }

    private static String schema() {
        return """
                CREATE TABLE push_quality_golden_datasets(
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    program_id UUID NOT NULL,
                    evaluator_code TEXT NOT NULL,
                    aggregate_revision BIGINT NOT NULL,
                    source_manifest_hash TEXT,
                    authority_manifest_hash TEXT,
                    source_item_count INTEGER NOT NULL,
                    status TEXT NOT NULL,
                    authority_model TEXT NOT NULL,
                    current_wave_number INTEGER NOT NULL
                );
                CREATE TABLE push_quality_golden_dataset_waves(
                    id UUID PRIMARY KEY,
                    golden_dataset_id UUID NOT NULL,
                    project_id UUID NOT NULL,
                    wave_number INTEGER NOT NULL,
                    status TEXT NOT NULL
                );
                CREATE TABLE push_quality_golden_pipeline_runs(
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    program_id UUID NOT NULL,
                    status TEXT NOT NULL,
                    completed_at TIMESTAMPTZ,
                    started_at TIMESTAMPTZ NOT NULL
                );
                CREATE TABLE push_quality_golden_pipeline_run_datasets(
                    run_id UUID NOT NULL,
                    project_id UUID NOT NULL,
                    golden_dataset_id UUID NOT NULL,
                    evaluator_code TEXT NOT NULL,
                    status TEXT NOT NULL,
                    failure_code TEXT,
                    revision BIGINT NOT NULL
                );
                """;
    }
}
