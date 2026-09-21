package com.svedentsov.qa.evaluation;

import com.svedentsov.qa.evaluation.domain.GoldenRecordRepository;
import com.svedentsov.qa.evaluation.model.GoldenRecord;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class GoldenRecordRepositoryDatabaseTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_evaluation")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient database;
    private static GoldenRecordRepository repository;

    @BeforeAll
    static void setUp() throws Exception {
        applySchemaMigration();
        PostgresqlConnectionConfiguration configuration = PostgresqlConnectionConfiguration.builder()
                .host(POSTGRES.getHost())
                .port(POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT))
                .database(POSTGRES.getDatabaseName())
                .username(POSTGRES.getUsername())
                .password(POSTGRES.getPassword())
                .build();
        ConnectionFactory connectionFactory = new PostgresqlConnectionFactory(configuration);
        database = DatabaseClient.create(connectionFactory);
        repository = new GoldenRecordRepository(database);
    }

    @BeforeEach
    void clearDatabase() {
        database.sql("DELETE FROM rag_evaluation_golden_records")
                .fetch()
                .rowsUpdated()
                .block();
    }

    @Test
    void savesAndReadsRecordsFromDatabaseOnly() {
        UUID projectA = UUID.randomUUID();
        UUID projectB = UUID.randomUUID();
        GoldenRecord withDocuments = new GoldenRecord(
                projectA,
                "query-" + UUID.randomUUID(),
                "generated query " + UUID.randomUUID(),
                Set.of("document-" + UUID.randomUUID(), "document-" + UUID.randomUUID())
        );
        GoldenRecord withoutDocuments = new GoldenRecord(
                projectA,
                "query-" + UUID.randomUUID(),
                "generated query " + UUID.randomUUID(),
                Set.of()
        );
        GoldenRecord foreignProject = new GoldenRecord(
                projectB,
                "query-" + UUID.randomUUID(),
                "generated query " + UUID.randomUUID(),
                Set.of("document-" + UUID.randomUUID())
        );

        database.sql("INSERT INTO test_case_projects(id) VALUES (:projectId)")
                .bind("projectId", projectA)
                .fetch()
                .rowsUpdated()
                .then(database.sql("INSERT INTO test_case_projects(id) VALUES (:projectId)")
                        .bind("projectId", projectB)
                        .fetch()
                        .rowsUpdated())
                .block();

        repository.save(withDocuments)
                .then(repository.save(withoutDocuments))
                .then(repository.save(foreignProject))
                .block();

        List<GoldenRecord> records = repository.findAll(projectA).collectList().block();

        assertThat(records).containsExactlyInAnyOrder(withDocuments, withoutDocuments);
        assertThat(repository.findAll(projectB).collectList().block())
                .containsExactly(foreignProject);
    }

    @Test
    void databaseConstraintsRejectBlankRecords() {
        GoldenRecord invalid = new GoldenRecord(UUID.randomUUID(), " ", "valid query", Set.of());

        assertThatThrownBy(() -> repository.save(invalid).block())
                .hasMessageContaining("query_id");
    }

    private static void applySchemaMigration() throws Exception {
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE test_case_projects (id UUID PRIMARY KEY)");
            statement.execute(readSchemaMigration());
        }
    }

    private static String readSchemaMigration() throws IOException {
        try (InputStream input = GoldenRecordRepositoryDatabaseTest.class.getResourceAsStream(
                "/db/migration/V881__Create_rag_evaluation_golden_records.sql")) {
            if (input == null) {
                throw new IOException("RAG evaluation schema migration is missing");
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
