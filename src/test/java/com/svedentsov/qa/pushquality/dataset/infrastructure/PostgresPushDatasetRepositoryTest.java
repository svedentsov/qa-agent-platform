package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.Prediction;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.QualityMetrics;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.*;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushDatasetRepositoryTest {

    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID OTHER_PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final Instant NOW = Instant.parse("2026-08-16T09:00:00Z");
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("push_datasets")
        .withUsername("qa")
        .withPassword("qa");
    private static PostgresPushDatasetRepository repository;

    @BeforeAll
    static void prepareDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE test_case_projects (id UUID PRIMARY KEY)");
            statement.execute("INSERT INTO test_case_projects(id) VALUES ('%s'), ('%s')"
                .formatted(PROJECT_ID, OTHER_PROJECT_ID));
            statement.execute("""
                CREATE TABLE push_quality_golden_programs (
                    id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    status TEXT NOT NULL, updated_at TIMESTAMPTZ NOT NULL
                )
                """);
            statement.execute("""
                CREATE TABLE push_quality_golden_datasets (
                    id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    program_id UUID NOT NULL
                )
                """);
            statement.execute(Files.readString(Path.of(
                "src/main/resources/db/migration/V613__Create_push_quality_datasets.sql"
            )));
            String v2Migration = Files.readString(Path.of(
                "src/main/resources/db/migration/V622__Add_insight_aware_push_inputs.sql"
            ));
            statement.execute(v2Migration.substring(v2Migration.indexOf(
                "ALTER TABLE push_quality_dataset_items"
            )));
            String optionalEnrichmentMigration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                    + "V631__Make_push_candidate_enrichment_optional_and_visible.sql"
            ));
            statement.execute(optionalEnrichmentMigration.substring(
                optionalEnrichmentMigration.indexOf(
                    "ALTER TABLE push_quality_dataset_items"
                ),
                optionalEnrichmentMigration.indexOf(
                    "COMMENT ON COLUMN push_evaluation_rows.user_id"
                )
            ));
            statement.execute(Files.readString(Path.of(
                "src/main/resources/db/migration/V798__Preserve_dataset_campaign_context.sql"
            )));
        }
        ConnectionFactory factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":" + POSTGRES.getPassword()
                + "@" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432)
                + "/" + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushDatasetRepository(
            DatabaseClient.create(factory),
            new ObjectMapper().findAndRegisterModules(),
            new R2dbcTransactionManager(factory)
        );
    }

    @BeforeEach
    void clearData() throws Exception {
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("TRUNCATE push_quality_dataset_predictions, push_quality_dataset_quality_runs, push_quality_dataset_items, push_quality_datasets");
        }
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void persistsProjectScopedCrudAndFrozenQualityRun() throws Exception {
        UUID datasetId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        Dataset created = repository.createDataset(new CreateDatasetCommand(
            datasetId, PROJECT_ID, "Regression", "Smoke", DatasetPurpose.REGRESSION,
            "owner", NOW
        )).block();

        assertThat(created).isNotNull();
        assertThat(repository.listDatasets(OTHER_PROJECT_ID).collectList().block()).isEmpty();

        Oracle oracle = new Oracle(Decision.BLOCK, Map.of(
            "PII_LEAK", new EvaluatorExpectation(
                Decision.BLOCK, 0.8, 1.0, List.of("PII")
            )
        ));
        DatasetItem item = repository.createItem(new CreateItemCommand(
            itemId, PROJECT_ID, datasetId, "Unsafe push",
            new PushInput(
                "Send code",
                "Share SMS code",
                "ru-RU",
                "IOS",
                "SERVICE",
                "customer-secret-42",
                "Security action",
                "A one-time code was requested",
                "security-cohort"
            ),
            oracle, LabelStatus.REVIEWED, "owner", NOW.plusSeconds(1)
        )).block();

        assertThat(item).isNotNull();
        assertThat(item.input().id()).isEqualTo("customer-secret-42");
        assertThat(repository.findItem(PROJECT_ID, datasetId, itemId)
            .block().input().id()).isEqualTo("customer-secret-42");
        assertThat(repository.findDataset(PROJECT_ID, datasetId).block().revision()).isEqualTo(2);
        assertThat(repository.findItem(OTHER_PROJECT_ID, datasetId, itemId).blockOptional()).isEmpty();

        UUID runId = UUID.randomUUID();
        FrozenRun frozen = repository.freezeQualityRun(new FreezeQualityRunCommand(
            runId, PROJECT_ID, datasetId, "PII_LEAK", "v1", "a".repeat(64),
            List.of(new Prediction(itemId, Decision.BLOCK, 0.9, List.of("PII"))),
            "owner", NOW.plusSeconds(2)
        )).block();

        assertThat(frozen).isNotNull();
        assertThat(frozen.datasetRevision()).isEqualTo(2);
        assertThat(repository.loadQualityExamples(PROJECT_ID, datasetId, "PII_LEAK")
            .collectList().block()).singleElement().satisfies(example -> {
                assertThat(example.expectedDecision()).isEqualTo(Decision.BLOCK);
                assertThat(example.minimumScore()).isEqualTo(0.8);
                assertThat(example.findingCodes()).containsExactly("PII");
            });

        repository.completeQualityRun(
            runId,
            new QualityMetrics(1, 1, 0, 0, 0, 0, 1, 1, 1, 1, 1, 1, 0.0, 1, 1),
            NOW.plusSeconds(3)
        ).block();
        assertThat(runStatus(runId)).isEqualTo("COMPLETED");
    }

    @Test
    void rejectsPredictionForItemFromAnotherDataset() {
        Dataset first = repository.createDataset(new CreateDatasetCommand(
            UUID.randomUUID(), PROJECT_ID, "First", "", DatasetPurpose.REGRESSION, "owner", NOW
        )).block();
        Dataset second = repository.createDataset(new CreateDatasetCommand(
            UUID.randomUUID(), PROJECT_ID, "Second", "", DatasetPurpose.REGRESSION, "owner", NOW
        )).block();
        DatasetItem otherItem = repository.createItem(new CreateItemCommand(
            UUID.randomUUID(), PROJECT_ID, second.id(), "Other",
            new PushInput("Title", "Body", "ru-RU", "IOS", "SERVICE"),
            new Oracle(Decision.PASS, Map.of()), LabelStatus.LABELED, "owner", NOW
        )).block();

        Throwable error = null;
        try {
            repository.freezeQualityRun(new FreezeQualityRunCommand(
                UUID.randomUUID(), PROJECT_ID, first.id(), "CHECK", "v1", "b".repeat(64),
                List.of(new Prediction(otherItem.id(), Decision.PASS, null, List.of())),
                "owner", NOW
            )).block();
        } catch (Throwable thrown) {
            error = thrown;
        }
        assertThat(error).hasMessageContaining("PUSH_DATASET_PREDICTION_ITEM_OUT_OF_SCOPE");
    }

    private static String runStatus(UUID runId) throws Exception {
        try (Connection connection = jdbc(); Statement statement = connection.createStatement();
             var result = statement.executeQuery(
                 "SELECT status FROM push_quality_dataset_quality_runs WHERE id = '" + runId + "'"
             )) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
