package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PushDatasetItemsQuerySqlCompiler.CompiledQuery;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PushDatasetItemsQuerySqlCompiler.OracleVisibility;
import io.r2dbc.spi.Row;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

@Repository
public class PostgresPushDatasetTemporalReadRepository
        implements PushDatasetTemporalReadPort {

    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final PushDatasetItemsQuerySqlCompiler queries;

    @Autowired
    public PostgresPushDatasetTemporalReadRepository(
            DatabaseClient database,
            ObjectMapper mapper
    ) {
        this(database, mapper, new PushDatasetItemsQuerySqlCompiler());
    }

    PostgresPushDatasetTemporalReadRepository(
            DatabaseClient database,
            ObjectMapper mapper,
            PushDatasetItemsQuerySqlCompiler queries
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.queries = Objects.requireNonNull(queries, "queries");
    }

    @Override
    public Flux<DatasetCatalogEntry> listCatalog(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return database.sql("""
                SELECT d.project_id, d.id AS dataset_id, d.dataset_key,
                       d.current_revision AS resolved_revision,
                       d.updated_at, d.target_evaluator_code,
                       d.anchor_evaluator_version_id,
                       v.id AS descriptor_version_id, v.name, v.description,
                       v.purpose, v.status, d.status AS lifecycle,
                       v.subject_type, v.adapter_version,
                       v.input_schema_id, v.input_schema_version,
                       v.input_schema_fingerprint,
                       v.expected_output_schema_id,
                       v.expected_output_schema_version,
                       v.expected_output_schema_fingerprint,
                       v.oracle_schema_id, v.oracle_schema_version,
                       v.oracle_schema_fingerprint,
                       v.metric_set_id, v.metric_set_version,
                       v.metric_set_fingerprint,
                       v.review_policy::text AS review_policy_json,
                       v.coverage_policy::text AS coverage_policy_json,
                       v.metadata::text AS metadata_json,
                       count(iv.id) FILTER (
                           WHERE iv.lifecycle = 'ACTIVE'
                       ) AS item_count
                  FROM push_quality_datasets d
                  JOIN push_quality_dataset_versions v
                    ON v.project_id = d.project_id
                   AND v.dataset_id = d.id
                   AND v.valid_from_revision <= d.current_revision
                   AND (
                       v.valid_to_revision IS NULL
                       OR v.valid_to_revision > d.current_revision
                   )
             LEFT JOIN push_quality_dataset_item_versions iv
                    ON iv.project_id = d.project_id
                   AND iv.dataset_id = d.id
                   AND iv.valid_from_revision <= d.current_revision
                   AND (
                       iv.valid_to_revision IS NULL
                       OR iv.valid_to_revision > d.current_revision
                   )
                 WHERE d.project_id = :projectId
                   AND d.current_revision IS NOT NULL
              GROUP BY d.id, v.id
              ORDER BY d.updated_at DESC, d.id
                """)
            .bind("projectId", projectId)
            .map((row, metadata) -> new DatasetCatalogEntry(
                datasetRevision(row),
                instant(row, "updated_at"),
                required(row, "item_count", Long.class),
                row.get("target_evaluator_code", String.class),
                row.get("anchor_evaluator_version_id", UUID.class)
            ))
            .all();
    }

    @Override
    public Mono<DatasetIdentity> findIdentity(UUID projectId, UUID datasetId) {
        requireCoordinates(projectId, datasetId);
        return database.sql("""
                SELECT target_evaluator_code,
                       anchor_evaluator_version_id
                  FROM push_quality_datasets
                 WHERE project_id = :projectId
                   AND id = :datasetId
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .map((row, metadata) -> new DatasetIdentity(
                row.get("target_evaluator_code", String.class),
                row.get("anchor_evaluator_version_id", UUID.class)
            ))
            .one();
    }

    @Override
    public Mono<DatasetRevision> findLatest(UUID projectId, UUID datasetId) {
        requireCoordinates(projectId, datasetId);
        return database.sql("""
                SELECT d.project_id, d.id AS dataset_id, d.dataset_key,
                       d.current_revision AS resolved_revision,
                       v.id AS descriptor_version_id, v.name, v.description,
                       v.purpose, v.status, d.status AS lifecycle,
                       v.subject_type, v.adapter_version,
                       v.input_schema_id, v.input_schema_version,
                       v.input_schema_fingerprint,
                       v.expected_output_schema_id,
                       v.expected_output_schema_version,
                       v.expected_output_schema_fingerprint,
                       v.oracle_schema_id, v.oracle_schema_version,
                       v.oracle_schema_fingerprint,
                       v.metric_set_id, v.metric_set_version,
                       v.metric_set_fingerprint,
                       v.review_policy::text AS review_policy_json,
                       v.coverage_policy::text AS coverage_policy_json,
                       v.metadata::text AS metadata_json
                  FROM push_quality_datasets d
                  JOIN push_quality_dataset_versions v
                    ON v.project_id = d.project_id
                   AND v.dataset_id = d.id
                   AND v.valid_from_revision <= d.current_revision
                   AND (
                       v.valid_to_revision IS NULL
                       OR v.valid_to_revision > d.current_revision
                   )
                 WHERE d.project_id = :projectId
                   AND d.id = :datasetId
                   AND d.current_revision IS NOT NULL
                 ORDER BY v.valid_from_revision DESC, v.id
                 LIMIT 1
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .map((row, metadata) -> datasetRevision(row))
            .one();
    }

    @Override
    public Mono<DatasetRevision> findAsOf(
            UUID projectId,
            UUID datasetId,
            long revision
    ) {
        requireCoordinates(projectId, datasetId);
        requireRevision(revision);
        return database.sql("""
                SELECT d.project_id, d.id AS dataset_id, d.dataset_key,
                       :revision AS resolved_revision,
                       v.id AS descriptor_version_id, v.name, v.description,
                       v.purpose, v.status, d.status AS lifecycle,
                       v.subject_type, v.adapter_version,
                       v.input_schema_id, v.input_schema_version,
                       v.input_schema_fingerprint,
                       v.expected_output_schema_id,
                       v.expected_output_schema_version,
                       v.expected_output_schema_fingerprint,
                       v.oracle_schema_id, v.oracle_schema_version,
                       v.oracle_schema_fingerprint,
                       v.metric_set_id, v.metric_set_version,
                       v.metric_set_fingerprint,
                       v.review_policy::text AS review_policy_json,
                       v.coverage_policy::text AS coverage_policy_json,
                       v.metadata::text AS metadata_json
                  FROM push_quality_datasets d
                  JOIN push_quality_dataset_versions v
                    ON v.project_id = d.project_id
                   AND v.dataset_id = d.id
                   AND v.valid_from_revision <= :revision
                   AND (
                       v.valid_to_revision IS NULL
                       OR v.valid_to_revision > :revision
                   )
                 WHERE d.project_id = :projectId
                   AND d.id = :datasetId
                   AND d.current_revision >= :revision
                 ORDER BY v.valid_from_revision DESC, v.id
                 LIMIT 1
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("revision", revision)
            .map((row, metadata) -> datasetRevision(row))
            .one();
    }

    @Override
    public Flux<DatasetRevisionSummary> listRevisions(
            UUID projectId,
            UUID datasetId
    ) {
        requireCoordinates(projectId, datasetId);
        return database.sql("""
                SELECT v.id AS descriptor_version_id, v.revision,
                       v.valid_from_revision, v.valid_to_revision,
                       v.status, v.change_type, v.created_at
                  FROM push_quality_dataset_versions v
                 WHERE v.project_id = :projectId
                   AND v.dataset_id = :datasetId
              ORDER BY v.valid_from_revision DESC, v.id
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .map((row, metadata) -> new DatasetRevisionSummary(
                required(row, "descriptor_version_id", UUID.class),
                required(row, "revision", Long.class),
                required(row, "valid_from_revision", Long.class),
                row.get("valid_to_revision", Long.class),
                required(row, "status", String.class),
                required(row, "change_type", String.class),
                instant(row, "created_at")
            ))
            .all();
    }

    @Override
    public Mono<ItemRevision> findItemAsOf(
            UUID projectId,
            UUID datasetId,
            UUID itemId,
            long revision
    ) {
        requireCoordinates(projectId, datasetId);
        Objects.requireNonNull(itemId, "itemId");
        requireRevision(revision);
        return database.sql(itemProjection() + """
                 WHERE i.project_id = :projectId
                   AND i.dataset_id = :datasetId
                   AND i.id = :itemId
                   AND v.valid_from_revision <= :revision
                   AND (
                       v.valid_to_revision IS NULL
                       OR v.valid_to_revision > :revision
                   )
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_datasets d
                        WHERE d.id = i.dataset_id
                          AND d.project_id = i.project_id
                          AND d.current_revision >= :revision
                   )
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("itemId", itemId)
            .bind("revision", revision)
            .bind("resolvedRevision", revision)
            .map((row, metadata) -> itemRevision(row))
            .one();
    }

    @Override
    public Flux<ItemRevision> listItems(
            PushDatasetItemsQuery query,
            long resolvedRevision,
            boolean oracleVisible
    ) {
        CompiledQuery compiled = compile(query, resolvedRevision, oracleVisible);
        String sql = compiled.select(itemProjectionColumns());
        return bind(database.sql(sql), compiled, sql)
            .map((row, metadata) -> itemRevision(row))
            .all();
    }

    @Override
    public Mono<Long> countItems(
            PushDatasetItemsQuery query,
            long resolvedRevision,
            boolean oracleVisible
    ) {
        CompiledQuery compiled = compile(
            query.withoutPagination(),
            resolvedRevision,
            oracleVisible
        );
        String sql = "SELECT count(*) AS item_count\n"
            + compiled.fromClause() + "\n"
            + "WHERE " + compiled.whereClause();
        return bind(database.sql(sql), compiled, sql)
            .map((row, metadata) -> required(row, "item_count", Long.class))
            .one();
    }

    @Override
    public Flux<FacetCount> listFacet(
            PushDatasetItemsQuery query,
            long resolvedRevision,
            Facet facet,
            boolean oracleVisible
    ) {
        Objects.requireNonNull(facet, "facet");
        if (!oracleVisible && (facet == Facet.EXPECTED_VERDICT
            || facet == Facet.EVALUATOR_CODE)) {
            return Flux.error(new IllegalArgumentException(
                "PUSH_DATASET_QUERY_ORACLE_FILTER_FORBIDDEN"
            ));
        }
        CompiledQuery compiled = compile(
            query.withoutPagination(),
            resolvedRevision,
            oracleVisible
        );
        String sql = facetSql(compiled, facet);
        return bind(database.sql(sql), compiled, sql)
            .map((row, metadata) -> new FacetCount(
                required(row, "facet_key", String.class),
                required(row, "facet_count", Long.class)
            ))
            .all();
    }

    @Override
    public Mono<NeighborIds> findNeighbors(
            PushDatasetItemsQuery query,
            long resolvedRevision,
            UUID itemId,
            boolean oracleVisible
    ) {
        Objects.requireNonNull(itemId, "itemId");
        CompiledQuery compiled = compile(
            query.withoutPagination(),
            resolvedRevision,
            oracleVisible
        );
        String sql = """
            WITH selected AS (
                SELECT i.id,
                       lag(i.id) OVER (%s) AS previous_item_id,
                       lead(i.id) OVER (%s) AS next_item_id
                %s
                WHERE %s
            )
            SELECT previous_item_id, next_item_id
              FROM selected
             WHERE id = :anchorItemId
            """.formatted(
            compiled.orderByClause(),
            compiled.orderByClause(),
            compiled.fromClause(),
            compiled.whereClause()
        );
        return bind(database.sql(sql), compiled, sql)
            .bind("anchorItemId", itemId)
            .map((row, metadata) -> new NeighborIds(
                row.get("previous_item_id", UUID.class),
                row.get("next_item_id", UUID.class)
            ))
            .one();
    }

    private CompiledQuery compile(
        PushDatasetItemsQuery query,
        long resolvedRevision,
        boolean oracleVisible
    ) {
        return queries.compile(
            query,
            resolvedRevision,
            oracleVisible
                ? OracleVisibility.VISIBLE
                : OracleVisibility.REDACTED
        );
    }

    private static DatabaseClient.GenericExecuteSpec bind(
        DatabaseClient.GenericExecuteSpec statement,
        CompiledQuery compiled,
        String sql
    ) {
        DatabaseClient.GenericExecuteSpec bound = statement;
        for (var entry : compiled.bindings().entrySet()) {
            if (sql.contains(":" + entry.getKey())) {
                bound = bound.bind(entry.getKey(), entry.getValue());
            }
        }
        return bound;
    }

    private static String itemProjection() {
        return "SELECT " + itemProjectionColumns() + "\n"
            + PushDatasetItemsQuerySqlCompiler.BASE_FROM_CLAUSE;
    }

    private static String itemProjectionColumns() {
        return """
            i.id AS item_id, i.item_key,
            v.id AS item_version_id,
            :resolvedRevision AS resolved_revision,
            v.input_payload::text AS input_payload_json,
            v.oracle_payload::text AS oracle_payload_json,
            v.metadata::text AS metadata_json,
            v.label_status, v.review_state, v.adjudication_state,
            v.lifecycle, v.source_type, v.created_at,
            v.input_sha256, v.oracle_sha256
            """;
    }

    private static String facetSql(CompiledQuery compiled, Facet facet) {
        String from = compiled.fromClause();
        String where = compiled.whereClause();
        return switch (facet) {
            case LIFECYCLE -> groupedFacet(
                "v.lifecycle",
                from,
                where
            );
            case LABEL_STATUS -> groupedFacet(
                "v.label_status",
                from,
                where
            );
            case SOURCE_TYPE -> groupedFacet(
                "v.source_type",
                from,
                where
            );
            case EXPECTED_VERDICT -> groupedFacet(
                "COALESCE(v.oracle_payload ->> 'overallVerdict', '')",
                from,
                where
            );
            case SLICE -> """
                SELECT slice.value AS facet_key, count(*) AS facet_count
                %s
                CROSS JOIN LATERAL jsonb_array_elements_text(
                    COALESCE(v.metadata -> 'slices', '[]'::jsonb)
                ) AS slice(value)
                WHERE %s
                GROUP BY slice.value
                ORDER BY slice.value
                """.formatted(from, where);
            case EVALUATOR_CODE -> """
                SELECT expectation.value ->> 'evaluatorCode' AS facet_key,
                       count(*) AS facet_count
                %s
                CROSS JOIN LATERAL jsonb_array_elements(
                    COALESCE(
                        v.oracle_payload -> 'evaluatorExpectations',
                        '[]'::jsonb
                    )
                ) AS expectation(value)
                WHERE %s
                GROUP BY expectation.value ->> 'evaluatorCode'
                ORDER BY expectation.value ->> 'evaluatorCode'
                """.formatted(from, where);
        };
    }

    private static String groupedFacet(
        String expression,
        String from,
        String where
    ) {
        return """
            SELECT %s AS facet_key, count(*) AS facet_count
            %s
            WHERE %s
            GROUP BY %s
            ORDER BY %s
            """.formatted(expression, from, where, expression, expression);
    }

    private DatasetRevision datasetRevision(Row row) {
        return new DatasetRevision(
            required(row, "project_id", UUID.class),
            required(row, "dataset_id", UUID.class),
            required(row, "descriptor_version_id", UUID.class),
            required(row, "resolved_revision", Long.class),
            required(row, "dataset_key", String.class),
            required(row, "name", String.class),
            required(row, "description", String.class),
            required(row, "purpose", String.class),
            required(row, "status", String.class),
            required(row, "lifecycle", String.class),
            required(row, "subject_type", String.class),
            required(row, "adapter_version", Integer.class),
            schemaReference(row, "input_schema"),
            schemaReference(row, "expected_output_schema"),
            schemaReference(row, "oracle_schema"),
            schemaReference(row, "metric_set"),
            json(required(row, "review_policy_json", String.class)),
            json(required(row, "coverage_policy_json", String.class)),
            json(required(row, "metadata_json", String.class))
        );
    }

    private ItemRevision itemRevision(Row row) {
        return new ItemRevision(
            required(row, "item_id", UUID.class),
            required(row, "item_version_id", UUID.class),
            required(row, "resolved_revision", Long.class),
            row.get("item_key", String.class),
            json(required(row, "input_payload_json", String.class)),
            json(required(row, "oracle_payload_json", String.class)),
            json(required(row, "metadata_json", String.class)),
            required(row, "label_status", String.class),
            required(row, "review_state", String.class),
            required(row, "adjudication_state", String.class),
            required(row, "lifecycle", String.class),
            required(row, "source_type", String.class),
            instant(row, "created_at"),
            required(row, "input_sha256", String.class),
            required(row, "oracle_sha256", String.class)
        );
    }

    private SchemaReference schemaReference(Row row, String prefix) {
        return new SchemaReference(
            required(row, prefix + "_id", String.class),
            required(row, prefix + "_version", Integer.class),
            required(row, prefix + "_fingerprint", String.class)
        );
    }

    private JsonNode json(String source) {
        try {
            return mapper.readTree(source);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException(
                "PUSH_DATASET_TEMPORAL_JSON_INVALID",
                error
            );
        }
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException(
                "PUSH_DATASET_TEMPORAL_ROW_INVALID:" + column
            );
        }
        return value;
    }

    private static Instant instant(Row row, String column) {
        return required(row, column, OffsetDateTime.class).toInstant();
    }

    private static void requireCoordinates(UUID projectId, UUID datasetId) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(datasetId, "datasetId");
    }

    private static void requireRevision(long revision) {
        if (revision < 1) {
            throw new IllegalArgumentException("revision must be positive");
        }
    }
}
