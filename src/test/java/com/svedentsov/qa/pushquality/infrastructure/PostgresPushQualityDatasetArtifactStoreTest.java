package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushQualityDatasetArtifactStoreTest {

    private static final UUID PROJECT = UUID.fromString(
        "81300000-0000-4000-8000-000000000001"
    );
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_dataset_artifacts")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient database;

    @TempDir
    Path temporaryRoot;

    private PostgresPushQualityDatasetArtifactStore store;

    @BeforeAll
    static void prepareDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
            );
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE EXTENSION pgcrypto");
            statement.execute("""
                CREATE TABLE test_case_projects (
                    id UUID PRIMARY KEY
                )
                """);
            statement.execute("""
                INSERT INTO test_case_projects(id) VALUES ('%s')
                """.formatted(PROJECT));
            statement.execute(Files.readString(
                Path.of(
                    "src/main/resources/db/migration/"
                        + "V813__Store_push_quality_dataset_artifacts_"
                        + "in_database.sql"
                ),
                StandardCharsets.UTF_8
            ));
            statement.execute(Files.readString(
                Path.of(
                    "src/main/resources/db/migration/"
                        + "V814__Separate_dataset_payload_and_content_"
                        + "hashes.sql"
                ),
                StandardCharsets.UTF_8
            ));
        }
        database = DatabaseClient.create(ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        ));
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @BeforeEach
    void setUp() {
        store = new PostgresPushQualityDatasetArtifactStore(database
        );
    }

    @Test
    void storesAndReadsGoldenValuesOnlyInPostgres() throws Exception {
        UUID dataset = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        var content = new NormalizedContent(
            "Ёжик получает скидку",
            "Ещё один тёплый Golden-пуш.",
            "Любит продукты",
            "Заказывал продукты трижды"
        );

        var receipt = store.storeGoldenDatasetSource(
            PROJECT, dataset, source, content
        ).block();

        assertThat(receipt).isNotNull();
        assertThat(receipt.locator()).isEqualTo(
            "pushquality://projects/" + PROJECT + "/golden-datasets/"
                + dataset + "/source/" + source
        );
        assertThat(store.readGoldenDatasetSource(
            PROJECT, dataset, source, receipt.locator()
        ).block()).isEqualTo(content);
        assertThat(artifactCount("GOLDEN_DATASET_SOURCE", dataset))
            .isEqualTo(1);
        try (var paths = Files.walk(temporaryRoot)) {
            assertThat(paths.filter(Files::isRegularFile)).isEmpty();
        }

        assertThatThrownBy(() -> store.storeGoldenDatasetSource(
            PROJECT, dataset, source,
            new NormalizedContent("Другой", "Текст")
        ).block())
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Golden dataset artifact is immutable");
    }

    @Test
    void storesImportsAndCandidatesInPostgresAndDeletesOnlyExactCandidate() {
        UUID dataset = UUID.randomUUID();
        UUID imported = UUID.randomUUID();
        UUID candidate = UUID.randomUUID();
        byte[] csv = "id,push_title,push_text\n1,Заголовок,Текст\n"
            .getBytes(StandardCharsets.UTF_8);
        byte[] envelope = "candidate".getBytes(StandardCharsets.UTF_8);

        var importReceipt = store.storeGoldenDatasetImport(
            PROJECT, dataset, imported, csv
        ).block();
        var candidateReceipt = store.storeGoldenExecutionCandidate(
            PROJECT, dataset, candidate, envelope
        ).block();

        assertThat(importReceipt).isNotNull();
        assertThat(candidateReceipt).isNotNull();
        assertThat(store.readGoldenDatasetImport(
            PROJECT, dataset, imported, importReceipt.locator()
        ).block()).isEqualTo(csv);
        assertThat(store.readGoldenExecutionCandidate(
            PROJECT, dataset, candidate, candidateReceipt.locator()
        ).block()).isEqualTo(envelope);

        store.deleteUnreferencedGoldenExecutionCandidate(
            PROJECT, dataset, candidate, candidateReceipt.locator()
        ).block();

        assertThat(artifactCount("GOLDEN_DATASET_IMPORT", dataset))
            .isEqualTo(1);
        assertThat(artifactCount("GOLDEN_EXECUTION_CANDIDATE", dataset))
            .isZero();
        StepVerifier.create(store.readGoldenExecutionCandidate(
                PROJECT, dataset, candidate, candidateReceipt.locator()
            ))
            .expectErrorSatisfies(error -> assertThat(error)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(
                    "Golden dataset artifact is missing from PostgreSQL"
                ))
            .verify();
    }

    @Test
    void locatorCannotCrossProjectBoundary() {
        UUID dataset = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        var receipt = store.storeGoldenDatasetSource(
            PROJECT, dataset, source,
            new NormalizedContent("Заголовок", "Текст")
        ).block();

        StepVerifier.create(store.readGoldenDatasetSource(
                UUID.randomUUID(), dataset, source, receipt.locator()
            ))
            .expectErrorSatisfies(error -> assertThat(error)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                    "Golden dataset source locator does not match its owner"
                ))
            .verify();
    }

    private static long artifactCount(String kind, UUID scopeId) {
        Long result = database.sql("""
                SELECT count(*) AS value
                  FROM push_quality_dataset_artifacts
                 WHERE project_id = :projectId
                   AND artifact_kind = :kind
                   AND scope_id = :scopeId
                """)
            .bind("projectId", PROJECT)
            .bind("kind", kind)
            .bind("scopeId", scopeId)
            .map((row, ignored) -> row.get("value", Long.class))
            .one()
            .block();
        return result == null ? 0 : result;
    }
}
