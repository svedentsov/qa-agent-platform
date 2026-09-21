package com.svedentsov.qa.pushquality.infrastructure;

import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Executes the production coverage query on the V893 schema. The database is
 * deliberately empty: this verifies query validity without storing fixture
 * dataset values or artifacts outside PostgreSQL.
 */
@Tag("push-quality-postgres")
class PostgresPushQualityDatasetDatabaseOnlyStartupValidatorTest {

    private static final Path HISTORICAL_FACTS_MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V893__Migrate_historical_golden_source_facts.sql"
    );
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    )
        .withDatabaseName("push_dataset_coverage_v893")
        .withUsername("qa")
        .withPassword("qa");

    private static DatabaseClient database;

    @BeforeAll
    static void migrateDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .target("872")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute(Files.readString(
                HISTORICAL_FACTS_MIGRATION, StandardCharsets.UTF_8
            ));
        }
        database = DatabaseClient.create(ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName()
        ));
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void productionCoverageValidationExecutesOnTheHistoricalFactsSchema() {
        var validator = new PushQualityDatasetDatabaseOnlyStartupValidator(
            database, new PostgresPushQualityDatasetArtifactStore(database)
        );

        assertThatCode(() -> validator.run(new DefaultApplicationArguments()))
            .doesNotThrowAnyException();
    }

    private static Connection jdbc() throws Exception {
        return java.sql.DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
    }
}
