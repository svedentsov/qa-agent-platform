package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class PostgresPushDatasetInputProjection implements PushDatasetInputProjectionPort {
    private final DatabaseClient database;

    public PostgresPushDatasetInputProjection(DatabaseClient database) {
        this.database = Objects.requireNonNull(database);
    }

    @Override
    public Mono<Revision> findRevision(UUID projectId, UUID datasetId, UUID revisionId) {
        return database.sql("""
                SELECT r.project_id, r.dataset_id, r.id, r.revision_number,
                       r.purpose, d.purpose AS dataset_purpose
                  FROM push_quality_dataset_revisions r
                  JOIN push_quality_datasets d ON d.id = r.dataset_id AND d.project_id = r.project_id
                 WHERE r.project_id = :projectId AND r.dataset_id = :datasetId AND r.id = :revisionId
                """)
            .bind("projectId", projectId).bind("datasetId", datasetId).bind("revisionId", revisionId)
            .map((row, ignored) -> new Revision(row.get("project_id", UUID.class),
                row.get("dataset_id", UUID.class), row.get("id", UUID.class),
                Objects.requireNonNull(row.get("revision_number", Long.class)),
                DatasetPurpose.valueOf(row.get("purpose", String.class)),
                DatasetPurpose.valueOf(row.get("dataset_purpose", String.class)))).one();
    }

    @Override
    public Flux<ItemMetadata> listItemMetadata(UUID projectId, UUID datasetId, UUID revisionId, int afterOrdinal, int maxRows) {
        if (afterOrdinal < 0 || afterOrdinal == Integer.MAX_VALUE || maxRows < 1 || maxRows > 51) {
            return Flux.error(new IllegalArgumentException("Bounded metadata page is required"));
        }
        return database.sql("""
                SELECT i.project_id, i.dataset_id, i.revision_id, i.item_id, i.ordinal, i.item_revision
                  FROM push_quality_dataset_revision_items i
                  JOIN push_quality_dataset_revisions r
                    ON r.id = i.revision_id AND r.project_id = i.project_id AND r.dataset_id = i.dataset_id
                  JOIN push_quality_datasets d ON d.id = r.dataset_id AND d.project_id = r.project_id
                 WHERE i.project_id = :projectId AND i.dataset_id = :datasetId AND i.revision_id = :revisionId
                   AND i.ordinal > :afterOrdinal
                   AND r.purpose IN ('REGRESSION', 'CALIBRATION') AND d.purpose = r.purpose
                 ORDER BY i.ordinal
                 LIMIT :maxRows
                """)
            .bind("projectId", projectId).bind("datasetId", datasetId).bind("revisionId", revisionId)
            .bind("afterOrdinal", afterOrdinal).bind("maxRows", maxRows)
            .map((row, ignored) -> new ItemMetadata(row.get("project_id", UUID.class), row.get("dataset_id", UUID.class),
                row.get("revision_id", UUID.class), row.get("item_id", UUID.class),
                Objects.requireNonNull(row.get("ordinal", Integer.class)), Objects.requireNonNull(row.get("item_revision", Long.class)))).all();
    }

    @Override
    public Flux<InputSnapshot> findInputs(UUID projectId, UUID datasetId, UUID revisionId, List<UUID> itemIds) {
        if (itemIds == null || itemIds.isEmpty() || itemIds.size() > MAX_INPUT_ITEMS
            || itemIds.stream().anyMatch(Objects::isNull) || itemIds.stream().distinct().count() != itemIds.size()) {
            return Flux.error(new IllegalArgumentException("Exact bounded item selection is required"));
        }
        return database.sql("""
                SELECT i.project_id, i.dataset_id, i.revision_id, i.item_id, i.ordinal, i.item_revision,
                       CASE WHEN octet_length(i.input_snapshot::text) <= 262144
                            THEN i.input_snapshot::text ELSE NULL END AS input_json
                  FROM push_quality_dataset_revision_items i
                  JOIN push_quality_dataset_revisions r
                    ON r.id = i.revision_id AND r.project_id = i.project_id AND r.dataset_id = i.dataset_id
                  JOIN push_quality_datasets d ON d.id = r.dataset_id AND d.project_id = r.project_id
                 WHERE i.project_id = :projectId AND i.dataset_id = :datasetId AND i.revision_id = :revisionId
                   AND i.item_id = ANY(:itemIds)
                   AND r.purpose IN ('REGRESSION', 'CALIBRATION') AND d.purpose = r.purpose
                 ORDER BY i.ordinal, i.item_id
                """)
            .bind("projectId", projectId).bind("datasetId", datasetId).bind("revisionId", revisionId)
            .bind("itemIds", itemIds.toArray(UUID[]::new))
            .map((row, ignored) -> new InputSnapshot(row.get("project_id", UUID.class),
                row.get("dataset_id", UUID.class), row.get("revision_id", UUID.class),
                row.get("item_id", UUID.class), Objects.requireNonNull(row.get("ordinal", Integer.class)),
                Objects.requireNonNull(row.get("item_revision", Long.class)), row.get("input_json", String.class))).all();
    }
}
