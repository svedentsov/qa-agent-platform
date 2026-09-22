package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetRevisionAllocator;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetRevisionAllocator.Allocated;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetRevisionAllocator.AllocationResult;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetRevisionAllocator.Stale;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushDatasetRevisionAllocatorPostgresTest {
    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    )
        .withDatabaseName("dataset_revision_allocator_v900")
        .withUsername("qa")
        .withPassword("qa");
    private static PostgresPushDatasetRevisionAllocator allocator;

    @BeforeAll
    static void migrateThroughV900() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .target("900")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('%s', 'Revision allocator', 'test')
                """.formatted(PROJECT_ID));
        }
        var factory = ConnectionFactories.get(
            "r2dbc:postgresql://qa:qa@" + POSTGRES.getHost()
                + ":" + POSTGRES.getMappedPort(5432)
                + "/" + POSTGRES.getDatabaseName()
        );
        allocator = new PostgresPushDatasetRevisionAllocator(
            DatabaseClient.create(factory)
        );
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void concurrentWritersAllocateOneSuccessorAndEveryOtherWriterIsStale()
            throws Exception {
        UUID datasetId = UUID.randomUUID();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(datasetInsert(datasetId));
        }

        List<AllocationResult> results = Flux.range(0, 16)
            .flatMap(ignored -> Mono.defer(() -> allocator.allocate(
                new PushDatasetRevisionAllocator.AllocateCommand(
                    PROJECT_ID, datasetId, 1, "writer", Instant.now()
                )
            )).subscribeOn(Schedulers.parallel()), 16)
            .collectList()
            .block(Duration.ofSeconds(30));

        assertThat(results).hasSize(16);
        assertThat(results).filteredOn(Allocated.class::isInstance).hasSize(1);
        assertThat(results).filteredOn(Stale.class::isInstance).hasSize(15);
        Allocated allocated = (Allocated) results.stream()
            .filter(Allocated.class::isInstance)
            .findFirst()
            .orElseThrow();
        assertThat(allocated.revision()).isEqualTo(2);
        assertThat(allocated.lockVersion()).isEqualTo(1);

        try (Connection connection = jdbc()) {
            assertThat(singleLong(connection, """
                SELECT current_revision
                  FROM push_quality_datasets
                 WHERE id = '%s'
                """.formatted(datasetId))).isEqualTo(2L);
            assertThat(singleLong(connection, """
                SELECT lock_version
                  FROM push_quality_datasets
                 WHERE id = '%s'
                """.formatted(datasetId))).isEqualTo(1L);
            assertThat(singleLong(connection, """
                SELECT revision
                  FROM push_quality_datasets
                 WHERE id = '%s'
                """.formatted(datasetId))).isEqualTo(1L);
        }
    }

    @Test
    void doesNotSubstituteLatestRevisionForAnExplicitStaleRequest()
            throws Exception {
        UUID datasetId = UUID.randomUUID();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(datasetInsert(datasetId));
        }

        AllocationResult first = allocator.allocate(
            new PushDatasetRevisionAllocator.AllocateCommand(
                PROJECT_ID, datasetId, 1, "writer", Instant.now()
            )
        ).block(Duration.ofSeconds(10));
        AllocationResult stale = allocator.allocate(
            new PushDatasetRevisionAllocator.AllocateCommand(
                PROJECT_ID, datasetId, 1, "writer", Instant.now()
            )
        ).block(Duration.ofSeconds(10));

        assertThat(first).isInstanceOf(Allocated.class);
        assertThat(stale).isEqualTo(new Stale(1));
    }

    private static String datasetInsert(UUID datasetId) {
        return """
            INSERT INTO push_quality_datasets(
                id, project_id, name, description, purpose, status, revision,
                dataset_key, current_revision, lock_version,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', 'Revision %s', '', 'REGRESSION', 'ACTIVE', 1,
                'revision-%s', 1, 0,
                'test', now(), 'test', now()
            )
            """.formatted(datasetId, PROJECT_ID, datasetId, datasetId);
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }

    private static long singleLong(Connection connection, String sql)
            throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }
}
