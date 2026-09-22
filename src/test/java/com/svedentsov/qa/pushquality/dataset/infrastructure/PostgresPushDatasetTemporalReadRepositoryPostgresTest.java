package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.DatasetRevision;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.Facet;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.ItemRevision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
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

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushDatasetTemporalReadRepositoryPostgresTest {
    private static final UUID PROJECT_A = UUID.randomUUID();
    private static final UUID PROJECT_B = UUID.randomUUID();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    )
        .withDatabaseName("dataset_temporal_reads_v900")
        .withUsername("qa")
        .withPassword("qa");
    private static PostgresPushDatasetTemporalReadRepository repository;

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
                VALUES
                    ('%s', 'Temporal reads A', 'test'),
                    ('%s', 'Temporal reads B', 'test')
                """.formatted(PROJECT_A, PROJECT_B));
        }
        var factory = ConnectionFactories.get(
            "r2dbc:postgresql://qa:qa@" + POSTGRES.getHost()
                + ":" + POSTGRES.getMappedPort(5432)
                + "/" + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushDatasetTemporalReadRepository(
            DatabaseClient.create(factory),
            new ObjectMapper().findAndRegisterModules()
        );
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void latestAndHistoricalDescriptorReadsUseOnlyExactTemporalCoordinates()
            throws Exception {
        UUID datasetId = UUID.randomUUID();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(datasetInsert(datasetId, "descriptor"));
            statement.executeUpdate(descriptorVersionInsert(
                UUID.randomUUID(), datasetId, 1, 1, 3L, "descriptor-one"
            ));
            statement.executeUpdate(descriptorVersionInsert(
                UUID.randomUUID(), datasetId, 3, 3, null, "descriptor-three"
            ));
        }

        DatasetRevision latest = repository.findLatest(PROJECT_A, datasetId)
            .block(Duration.ofSeconds(10));
        DatasetRevision historical = repository.findAsOf(PROJECT_A, datasetId, 2)
            .block(Duration.ofSeconds(10));
        DatasetRevision current = repository.findAsOf(PROJECT_A, datasetId, 3)
            .block(Duration.ofSeconds(10));

        assertThat(latest).isNotNull();
        assertThat(latest.resolvedRevision()).isEqualTo(3);
        assertThat(latest.name()).isEqualTo("descriptor-three");
        assertThat(historical).isNotNull();
        assertThat(historical.resolvedRevision()).isEqualTo(2);
        assertThat(historical.name()).isEqualTo("descriptor-one");
        assertThat(current).isNotNull();
        assertThat(current.name()).isEqualTo("descriptor-three");
        assertThat(repository.findAsOf(PROJECT_A, datasetId, 4)
            .block(Duration.ofSeconds(10))).isNull();
        assertThat(repository.findLatest(PROJECT_B, datasetId)
            .block(Duration.ofSeconds(10))).isNull();
    }

    @Test
    void itemHistoryUsesExactRevisionThroughTheBoundedQueryContract()
            throws Exception {
        UUID datasetId = UUID.randomUUID();
        UUID firstItemId = UUID.fromString(
            "00000000-0000-0000-0000-000000000001"
        );
        UUID secondItemId = UUID.fromString(
            "00000000-0000-0000-0000-000000000002"
        );
        UUID firstAtOne = UUID.randomUUID();
        UUID firstAtThree = UUID.randomUUID();
        UUID secondAtOne = UUID.randomUUID();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(datasetInsert(datasetId, "items"));
            statement.executeUpdate(itemInsert(datasetId, secondItemId, null));
            statement.executeUpdate(itemVersionInsert(
                secondAtOne, datasetId, secondItemId, 1, 1, null, 1
            ));
            statement.executeUpdate(itemInsert(datasetId, firstItemId, "first-item"));
            statement.executeUpdate(itemVersionInsert(
                firstAtOne, datasetId, firstItemId, 1, 1, 3L, 1
            ));
            statement.executeUpdate(itemVersionInsert(
                firstAtThree, datasetId, firstItemId, 3, 3, null, 3
            ));
        }

        List<ItemRevision> atTwo = repository.listItems(
            PushDatasetItemsQuery.defaults(PROJECT_A, datasetId),
            2,
            true
        ).collectList().block(Duration.ofSeconds(10));
        List<ItemRevision> atThree = repository.listItems(
            PushDatasetItemsQuery.defaults(PROJECT_A, datasetId),
            3,
            true
        ).collectList().block(Duration.ofSeconds(10));

        assertThat(atTwo).isNotNull();
        assertThat(atTwo).extracting(ItemRevision::itemId)
            .containsExactlyInAnyOrder(firstItemId, secondItemId);
        assertThat(atTwo).filteredOn(item -> item.itemId().equals(firstItemId))
            .singleElement()
            .extracting(ItemRevision::itemVersionId)
            .isEqualTo(firstAtOne);
        assertThat(atTwo).filteredOn(item -> item.itemId().equals(secondItemId))
            .singleElement()
            .extracting(ItemRevision::itemKey)
            .isNull();
        assertThat(atThree).isNotNull();
        assertThat(atThree).extracting(ItemRevision::itemId)
            .containsExactlyInAnyOrder(firstItemId, secondItemId);
        assertThat(atThree).filteredOn(item -> item.itemId().equals(firstItemId))
            .singleElement()
            .extracting(ItemRevision::itemVersionId)
            .isEqualTo(firstAtThree);
        assertThat(atThree).filteredOn(item -> item.itemId().equals(firstItemId))
            .singleElement()
            .extracting(item -> item.inputPayload().path("revision").asInt())
            .isEqualTo(3);
        assertThat(repository.findAsOf(PROJECT_A, datasetId, 4)
            .block(Duration.ofSeconds(10))).isNull();
        assertThat(repository.listItems(
            PushDatasetItemsQuery.defaults(PROJECT_A, datasetId),
            4,
            true
        ).collectList().block(Duration.ofSeconds(10))).isEmpty();
    }

    @Test
    void boundedQueryDrivesListCountFacetsNeighborsCatalogAndRevisionHistory()
            throws Exception {
        UUID datasetId = UUID.randomUUID();
        UUID firstItemId = UUID.fromString(
            "00000000-0000-0000-0000-000000000011"
        );
        UUID middleItemId = UUID.fromString(
            "00000000-0000-0000-0000-000000000012"
        );
        UUID lastItemId = UUID.fromString(
            "00000000-0000-0000-0000-000000000013"
        );
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(datasetInsert(datasetId, "bounded-query"));
            statement.executeUpdate(descriptorVersionInsert(
                UUID.randomUUID(), datasetId, 1, 1, 3L, "bounded-one"
            ));
            statement.executeUpdate(descriptorVersionInsert(
                UUID.randomUUID(), datasetId, 3, 3, null, "bounded-three"
            ));
            statement.executeUpdate(itemInsert(datasetId, firstItemId, "a-key"));
            statement.executeUpdate(itemInsert(datasetId, middleItemId, "b-key"));
            statement.executeUpdate(itemInsert(datasetId, lastItemId, "c-key"));
            statement.executeUpdate(queryItemVersionInsert(
                UUID.randomUUID(), datasetId, firstItemId, 3
            ));
            statement.executeUpdate(queryItemVersionInsert(
                UUID.randomUUID(), datasetId, middleItemId, 3
            ));
            statement.executeUpdate(queryItemVersionInsert(
                UUID.randomUUID(), datasetId, lastItemId, 3
            ));
        }

        PushDatasetItemsQuery query = new PushDatasetItemsQuery(
            PROJECT_A,
            datasetId,
            3L,
            null,
            Set.of(PushDatasetItemsQuery.LifecycleStatus.ACTIVE),
            Set.of(com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus.LABELED),
            Set.of(com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision.PASS),
            Set.of("ALPHA"),
            Set.of("slice-a"),
            Set.of(PushDatasetItemsQuery.SourceType.MANUAL),
            null,
            null,
            PushDatasetItemsQuery.SortField.ITEM_KEY,
            PushDatasetItemsQuery.SortDirection.ASC,
            new PushDatasetItemsQuery.OffsetPage(0, 2),
            PushDatasetItemsQuery.Selection.matching()
        );

        List<ItemRevision> fetched = repository.listItems(query, 3, true)
            .collectList()
            .block(Duration.ofSeconds(10));
        Long count = repository.countItems(query, 3, true)
            .block(Duration.ofSeconds(10));

        assertThat(fetched).extracting(ItemRevision::itemId)
            .containsExactly(firstItemId, middleItemId, lastItemId);
        assertThat(count).isEqualTo(3L);
        assertThat(repository.listFacet(query, 3, Facet.LIFECYCLE, true)
            .collectList().block(Duration.ofSeconds(10)))
            .extracting(value -> value.key() + ":" + value.count())
            .containsExactly("ACTIVE:3");
        assertThat(repository.listFacet(query, 3, Facet.SLICE, true)
            .collectList().block(Duration.ofSeconds(10)))
            .extracting(value -> value.key() + ":" + value.count())
            .containsExactly("slice-a:3");
        assertThat(repository.listFacet(query, 3, Facet.EXPECTED_VERDICT, true)
            .collectList().block(Duration.ofSeconds(10)))
            .extracting(value -> value.key() + ":" + value.count())
            .containsExactly("PASS:3");
        assertThat(repository.listFacet(query, 3, Facet.EVALUATOR_CODE, true)
            .collectList().block(Duration.ofSeconds(10)))
            .extracting(value -> value.key() + ":" + value.count())
            .containsExactly("ALPHA:3");
        assertThat(repository.findNeighbors(query, 3, middleItemId, true)
            .block(Duration.ofSeconds(10)))
            .isEqualTo(new com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.NeighborIds(
                firstItemId,
                lastItemId
            ));
        assertThat(repository.listCatalog(PROJECT_A)
            .filter(entry -> entry.descriptor().datasetId().equals(datasetId))
            .next().block(Duration.ofSeconds(10)))
            .isNotNull();
        assertThat(repository.listRevisions(PROJECT_A, datasetId)
            .collectList().block(Duration.ofSeconds(10)))
            .hasSize(2);
    }

    private static String datasetInsert(UUID datasetId, String suffix) {
        return """
            INSERT INTO push_quality_datasets(
                id, project_id, name, description, purpose, status, revision,
                dataset_key, current_revision, latest_ready_revision, lock_version,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', 'Temporal %s', '', 'REGRESSION', 'ACTIVE', 91,
                'temporal-%s', 3, 1, 0,
                'test', now(), 'test', now()
            )
            """.formatted(datasetId, PROJECT_A, suffix, datasetId);
    }

    private static String descriptorVersionInsert(
            UUID versionId,
            UUID datasetId,
            long revision,
            long validFrom,
            Long validTo,
            String name
    ) {
        String validToSql = validTo == null ? "NULL" : Long.toString(validTo);
        return """
            INSERT INTO push_quality_dataset_versions(
                id, project_id, dataset_id, revision,
                valid_from_revision, valid_to_revision,
                name, description, purpose, status, subject_type, adapter_version,
                input_schema_id, input_schema_version, input_schema_fingerprint,
                expected_output_schema_id, expected_output_schema_version,
                expected_output_schema_fingerprint,
                oracle_schema_id, oracle_schema_version, oracle_schema_fingerprint,
                metric_set_id, metric_set_version, metric_set_fingerprint,
                review_policy, coverage_policy, metadata,
                change_type, change_summary, created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', %d,
                %d, %s,
                '%s', '', 'REGRESSION', 'DRAFT',
                'PUSH_MESSAGE_EVALUATOR', 1,
                'input', 1, repeat('a', 64),
                'expected', 1, repeat('b', 64),
                'oracle', 1, repeat('c', 64),
                'metrics', 1, repeat('d', 64),
                '{}'::jsonb, '{}'::jsonb, '{}'::jsonb,
                'CREATE', '', 'test', now()
            )
            """.formatted(
            versionId, PROJECT_A, datasetId, revision, validFrom, validToSql, name
        );
    }

    private static String itemInsert(
            UUID datasetId, UUID itemId, String itemKey
    ) {
        String itemKeySql = itemKey == null ? "NULL" : "'" + itemKey + "'";
        return """
            INSERT INTO push_quality_dataset_items(
                id, project_id, dataset_id, item_name, push_title, push_body,
                locale, platform, campaign_type, overall_verdict,
                evaluator_expectations, label_status, lifecycle, revision,
                created_by, created_at, updated_by, updated_at, item_key
            ) VALUES (
                '%s', '%s', '%s', 'temporal item', 'title', 'body',
                'ru', 'android', 'schema', 'PASS',
                '{}'::jsonb, 'LABELED', 'ACTIVE', 1,
                'test', now(), 'test', now(), %s
            )
            """.formatted(itemId, PROJECT_A, datasetId, itemKeySql);
    }

    private static String itemVersionInsert(
            UUID versionId,
            UUID datasetId,
            UUID itemId,
            long revision,
            long validFrom,
            Long validTo,
            int payloadRevision
    ) {
        String validToSql = validTo == null ? "NULL" : Long.toString(validTo);
        return """
            INSERT INTO push_quality_dataset_item_versions(
                id, project_id, dataset_id, item_id, revision,
                valid_from_revision, valid_to_revision,
                input_payload, oracle_payload, metadata,
                label_status, review_state, adjudication_state, lifecycle,
                source_type, input_sha256, oracle_sha256, normalized_search_text,
                change_type, change_summary, created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', %d,
                %d, %s,
                jsonb_build_object('revision', %d),
                jsonb_build_object('decision', 'PASS'),
                '{}'::jsonb,
                'LABELED', 'PENDING', 'PENDING', 'ACTIVE',
                'MANUAL', repeat('e', 64), repeat('f', 64), 'synthetic',
                'CREATE', '', 'test', now()
            )
            """.formatted(
            versionId, PROJECT_A, datasetId, itemId, revision, validFrom,
            validToSql, payloadRevision
        );
    }

    private static String queryItemVersionInsert(
        UUID versionId,
        UUID datasetId,
        UUID itemId,
        long revision
    ) {
        return """
            INSERT INTO push_quality_dataset_item_versions(
                id, project_id, dataset_id, item_id, revision,
                valid_from_revision, valid_to_revision,
                input_payload, oracle_payload, metadata,
                label_status, review_state, adjudication_state, lifecycle,
                source_type, input_sha256, oracle_sha256, normalized_search_text,
                change_type, change_summary, created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', %d,
                %d, NULL,
                jsonb_build_object('field', 'value'),
                jsonb_build_object(
                    'overallVerdict', 'PASS',
                    'evaluatorExpectations',
                    jsonb_build_array(
                        jsonb_build_object('evaluatorCode', 'ALPHA')
                    )
                ),
                jsonb_build_object('slices', jsonb_build_array('slice-a')),
                'LABELED', 'PENDING', 'PENDING', 'ACTIVE',
                'MANUAL', repeat('e', 64), repeat('f', 64), 'query fixture',
                'CREATE', '', 'test', now()
            )
            """.formatted(
            versionId,
            PROJECT_A,
            datasetId,
            itemId,
            revision,
            revision
        );
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }
}
