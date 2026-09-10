package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real SQL deliberately runs against a schema with no oracle column at all. */
@Tag("push-quality-postgres")
class PostgresPushDatasetInputProjectionTest {
    private static final UUID PROJECT = id(1), DATASET = id(2), REVISION = id(3), FIRST = id(4), SECOND = id(5);
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static PostgresPushDatasetInputProjection projection;

    @BeforeAll static void start() throws Exception {
        POSTGRES.start();
        try (var connection = connection(); var sql = connection.createStatement()) {
            sql.execute("""
                CREATE TABLE push_quality_datasets(id UUID PRIMARY KEY, project_id UUID NOT NULL, purpose TEXT NOT NULL);
                CREATE TABLE push_quality_dataset_revisions(id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    dataset_id UUID NOT NULL, revision_number BIGINT NOT NULL, purpose TEXT NOT NULL);
                CREATE TABLE push_quality_dataset_revision_items(project_id UUID NOT NULL, dataset_id UUID NOT NULL,
                    revision_id UUID NOT NULL, item_id UUID NOT NULL, ordinal INTEGER NOT NULL,
                    item_revision BIGINT NOT NULL, input_snapshot JSONB NOT NULL);
                """);
        }
        var factory = ConnectionFactories.get("r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
            + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432)
            + "/" + POSTGRES.getDatabaseName());
        projection = new PostgresPushDatasetInputProjection(DatabaseClient.create(factory));
    }

    @AfterAll static void stop() { POSTGRES.stop(); }

    @BeforeEach void fixtures() throws Exception {
        try (var connection = connection(); var sql = connection.createStatement()) {
            sql.execute("TRUNCATE push_quality_dataset_revision_items, push_quality_dataset_revisions, push_quality_datasets");
            sql.execute("INSERT INTO push_quality_datasets VALUES ('" + DATASET + "','" + PROJECT + "','CALIBRATION')");
            sql.execute("INSERT INTO push_quality_dataset_revisions VALUES ('" + REVISION + "','" + PROJECT
                + "','" + DATASET + "',7,'CALIBRATION')");
            sql.execute("INSERT INTO push_quality_dataset_revision_items VALUES ('" + PROJECT + "','" + DATASET
                + "','" + REVISION + "','" + FIRST + "',17,3,'{\"title\":\"First\",\"body\":\"Text\"}'), ('"
                + PROJECT + "','" + DATASET + "','" + REVISION + "','" + SECOND
                + "',22,4,'{\"title\":\"Second\",\"body\":\"Text\"}')");
        }
    }

    @Test void readsOnlySelectedExactFrozenInputsWithoutOracleSchema() {
        var header = projection.findRevision(PROJECT, DATASET, REVISION).block(Duration.ofSeconds(10));
        assertThat(header).isNotNull();
        assertThat(header.revisionNumber()).isEqualTo(7);
        var rows = projection.findInputs(PROJECT, DATASET, REVISION, List.of(SECOND))
            .collectList().block(Duration.ofSeconds(10));
        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.itemId()).isEqualTo(SECOND);
            assertThat(row.ordinal()).isEqualTo(22);
            assertThat(row.itemRevision()).isEqualTo(4);
            assertThat(row.inputJson()).contains("Second").doesNotContain("First");
        });
    }

    @Test void enforcesProjectDatasetRevisionAndRequestedItemScopeInSql() {
        assertThat(projection.findRevision(id(99), DATASET, REVISION).block()).isNull();
        assertThat(projection.findRevision(PROJECT, id(99), REVISION).block()).isNull();
        assertThat(projection.findInputs(id(99), DATASET, REVISION, List.of(FIRST)).collectList().block()).isEmpty();
        assertThat(projection.findInputs(PROJECT, id(99), REVISION, List.of(FIRST)).collectList().block()).isEmpty();
        assertThat(projection.findInputs(PROJECT, DATASET, id(99), List.of(FIRST)).collectList().block()).isEmpty();
        assertThat(projection.findInputs(PROJECT, DATASET, REVISION, List.of(id(99))).collectList().block()).isEmpty();
        assertThat(projection.listItemMetadata(id(99), DATASET, REVISION, 0, 25).collectList().block()).isEmpty();
        assertThat(projection.listItemMetadata(PROJECT, id(99), REVISION, 0, 25).collectList().block()).isEmpty();
        assertThat(projection.listItemMetadata(PROJECT, DATASET, id(99), 0, 25).collectList().block()).isEmpty();
    }

    @Test void metadataPaginationIsStableExclusiveBoundedAndInputFree() {
        var first = projection.listItemMetadata(PROJECT, DATASET, REVISION, 0, 1).collectList().block();
        assertThat(first).singleElement().satisfies(row -> {
            assertThat(row.itemId()).isEqualTo(FIRST);
            assertThat(row.ordinal()).isEqualTo(17);
            assertThat(row.itemRevision()).isEqualTo(3);
        });
        var second = projection.listItemMetadata(PROJECT, DATASET, REVISION, 17, 25).collectList().block();
        assertThat(second).singleElement().satisfies(row -> assertThat(row.itemId()).isEqualTo(SECOND));
        assertThat(projection.listItemMetadata(PROJECT, DATASET, REVISION, 22, 25).collectList().block()).isEmpty();
        assertThatThrownBy(() -> projection.listItemMetadata(PROJECT, DATASET, REVISION, -1, 25).collectList().block())
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> projection.listItemMetadata(PROJECT, DATASET, REVISION, 0, 52).collectList().block())
            .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @EnumSource(value = DatasetPurpose.class, names = {"HELD_OUT", "SCREENING", "PRODUCTION_MONITORING"})
    void protectedPurposesAreExcludedEvenForDirectPortCalls(DatasetPurpose purpose) throws Exception {
        try (var connection = connection(); var sql = connection.createStatement()) {
            sql.execute("UPDATE push_quality_datasets SET purpose='" + purpose.name() + "'");
            sql.execute("UPDATE push_quality_dataset_revisions SET purpose='" + purpose.name() + "'");
        }
        assertThat(projection.findRevision(PROJECT, DATASET, REVISION).block().purpose()).isEqualTo(purpose);
        assertThat(projection.findInputs(PROJECT, DATASET, REVISION, List.of(FIRST)).collectList().block()).isEmpty();
        assertThat(projection.listItemMetadata(PROJECT, DATASET, REVISION, 0, 25).collectList().block()).isEmpty();
    }

    @Test void purposeDriftAndMismatchedRowOwnershipDoNotReturnInput() throws Exception {
        try (var connection = connection(); var sql = connection.createStatement()) {
            sql.execute("UPDATE push_quality_datasets SET purpose='HELD_OUT'");
        }
        assertThat(projection.listItemMetadata(PROJECT, DATASET, REVISION, 0, 25).collectList().block()).isEmpty();
        assertThat(projection.findInputs(PROJECT, DATASET, REVISION, List.of(FIRST)).collectList().block()).isEmpty();
        try (var connection = connection(); var sql = connection.createStatement()) {
            sql.execute("UPDATE push_quality_datasets SET purpose='CALIBRATION'");
            sql.execute("UPDATE push_quality_dataset_revision_items SET project_id='" + id(99) + "'");
        }
        assertThat(projection.listItemMetadata(PROJECT, DATASET, REVISION, 0, 25).collectList().block()).isEmpty();
        assertThat(projection.findInputs(PROJECT, DATASET, REVISION, List.of(FIRST)).collectList().block()).isEmpty();
    }

    @Test void oversizedJsonIsUnavailableWithoutReturningItsContents() throws Exception {
        try (var connection = connection(); var sql = connection.createStatement()) {
            sql.execute("UPDATE push_quality_dataset_revision_items SET input_snapshot=jsonb_build_object('title', repeat('x',262145))");
        }
        var items = projection.findInputs(PROJECT, DATASET, REVISION, List.of(FIRST)).collectList().block();
        assertThat(items).singleElement().satisfies(item -> assertThat(item.inputJson()).isNull());
    }

    @Test void rejectsAnUnboundedOrDuplicateSelection() {
        assertThatThrownBy(() -> projection.findInputs(PROJECT, DATASET, REVISION, List.of()).collectList().block())
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> projection.findInputs(PROJECT, DATASET, REVISION, List.of(FIRST, FIRST)).collectList().block())
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> projection.findInputs(PROJECT, DATASET, REVISION,
            java.util.stream.IntStream.range(30, 51).mapToObj(PostgresPushDatasetInputProjectionTest::id).toList()).collectList().block())
            .isInstanceOf(IllegalArgumentException.class);
    }

    private static Connection connection() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
    private static UUID id(int suffix) { return UUID.fromString("20000000-0000-4000-8000-%012d".formatted(suffix)); }
}
