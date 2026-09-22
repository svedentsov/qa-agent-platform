package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CreateDatasetCommand;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CreateItemCommand;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CurrentDataset;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CurrentItem;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.DependencySummary;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.DescriptorRevisionCommand;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.ItemReviewFacts;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.ItemRevisionCommand;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.AdjudicationState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.SchemaReference;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.text.Normalizer;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * PostgreSQL writer for the temporal dataset aggregate.
 *
 * <p>This adapter never reads through the retired CRUD repository. It writes
 * the aggregate identity rows required by foreign keys and makes
 * {@code *_versions} the only temporal source of item and descriptor values.</p>
 */
@Repository
public class PostgresPushDatasetTemporalMutationRepository
        implements PushDatasetTemporalMutationPort {

    private static final String DRAFT = "DRAFT";
    private static final String MANUAL = "MANUAL";

    private final DatabaseClient database;
    private final ObjectMapper mapper;

    public PostgresPushDatasetTemporalMutationRepository(
        DatabaseClient database,
        ObjectMapper mapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    public Mono<CurrentDataset> create(CreateDatasetCommand command) {
        Objects.requireNonNull(command, "command");
        CurrentDataset created = new CurrentDataset(
            command.projectId(),
            command.datasetId(),
            command.descriptorVersionId(),
            1,
            command.datasetKey(),
            command.name(),
            command.description(),
            command.purpose(),
            DatasetStatus.ACTIVE,
            DRAFT,
            command.subject().subjectType(),
            command.subject().adapterVersion(),
            command.subject().inputSchema(),
            command.subject().expectedOutputSchema(),
            command.subject().oracleSchema(),
            command.subject().metricSet(),
            mapper.createObjectNode(),
            mapper.createObjectNode(),
            mapper.createObjectNode(),
            command.targetEvaluatorCode(),
            command.anchorEvaluatorVersionId()
        );
        return insertDatasetIdentity(command)
            .then(insertDescriptor(
                created,
                command.descriptorVersionId(),
                1,
                command.name(),
                command.description(),
                DRAFT,
                "CREATE",
                command.actor(),
                command.occurredAt()
            ))
            .thenReturn(created)
            .onErrorMap(DuplicateKeyException.class, error -> new IllegalStateException(
                "PUSH_DATASET_KEY_CONFLICT",
                error
            ));
    }

    @Override
    public Mono<CurrentDataset> lockCurrent(UUID projectId, UUID datasetId) {
        requireCoordinates(projectId, datasetId);
        return database.sql("""
                SELECT d.project_id, d.id AS dataset_id, d.current_revision,
                       d.dataset_key, d.status AS lifecycle,
                       d.target_evaluator_code, d.anchor_evaluator_version_id,
                       v.id AS descriptor_version_id, v.name, v.description,
                       v.purpose, v.status AS descriptor_status,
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
                 FOR UPDATE OF d
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .map((row, metadata) -> currentDataset(row))
            .one();
    }

    @Override
    public Mono<CurrentItem> lockCurrentItem(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        long currentRevision
    ) {
        requireCoordinates(projectId, datasetId);
        Objects.requireNonNull(itemId, "itemId");
        if (currentRevision < 1) {
            throw new IllegalArgumentException("currentRevision must be positive");
        }
        return database.sql("""
                SELECT i.id AS item_id, i.item_key,
                       v.id AS item_version_id, v.revision AS item_revision,
                       v.input_payload::text AS input_json,
                       v.oracle_payload::text AS expected_result_json,
                       v.metadata::text AS metadata_json,
                       v.input_sha256, v.oracle_sha256,
                       v.label_status, v.review_state, v.adjudication_state,
                       v.lifecycle, v.source_type,
                       v.labeled_by, v.labeled_at,
                       v.reviewed_by, v.reviewed_at, v.review_reason_code,
                       v.adjudicated_by, v.adjudicated_at,
                       v.adjudication_reason_code
                  FROM push_quality_dataset_items i
                  JOIN push_quality_dataset_item_versions v
                    ON v.project_id = i.project_id
                   AND v.dataset_id = i.dataset_id
                   AND v.item_id = i.id
                   AND v.valid_from_revision <= :revision
                   AND (
                       v.valid_to_revision IS NULL
                       OR v.valid_to_revision > :revision
                   )
                 WHERE i.project_id = :projectId
                   AND i.dataset_id = :datasetId
                   AND i.id = :itemId
                 ORDER BY v.valid_from_revision DESC, v.id
                 LIMIT 1
                 FOR UPDATE OF i
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("itemId", itemId)
            .bind("revision", currentRevision)
            .map((row, metadata) -> currentItem(row))
            .one();
    }

    @Override
    public Flux<CurrentItem> listCurrentItems(
        UUID projectId,
        UUID datasetId,
        long currentRevision
    ) {
        requireCoordinates(projectId, datasetId);
        if (currentRevision < 1) {
            throw new IllegalArgumentException("currentRevision must be positive");
        }
        return database.sql("""
                SELECT i.id AS item_id, i.item_key,
                       v.id AS item_version_id, v.revision AS item_revision,
                       v.input_payload::text AS input_json,
                       v.oracle_payload::text AS expected_result_json,
                       v.metadata::text AS metadata_json,
                       v.input_sha256, v.oracle_sha256,
                       v.label_status, v.review_state, v.adjudication_state,
                       v.lifecycle, v.source_type,
                       v.labeled_by, v.labeled_at,
                       v.reviewed_by, v.reviewed_at, v.review_reason_code,
                       v.adjudicated_by, v.adjudicated_at,
                       v.adjudication_reason_code
                  FROM push_quality_dataset_items i
                  JOIN push_quality_dataset_item_versions v
                    ON v.project_id = i.project_id
                   AND v.dataset_id = i.dataset_id
                   AND v.item_id = i.id
                   AND v.valid_from_revision <= :revision
                   AND (
                       v.valid_to_revision IS NULL
                       OR v.valid_to_revision > :revision
                   )
                 WHERE i.project_id = :projectId
                   AND i.dataset_id = :datasetId
                 ORDER BY i.id
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("revision", currentRevision)
            .map((row, metadata) -> currentItem(row))
            .all();
    }

    @Override
    public Flux<UUID> listUnresolvedDuplicateItemIds(
        UUID projectId,
        UUID datasetId,
        long currentRevision
    ) {
        requireCoordinates(projectId, datasetId);
        if (currentRevision < 1) {
            throw new IllegalArgumentException("currentRevision must be positive");
        }
        return database.sql("""
                WITH exact_items AS (
                    SELECT i.id AS item_id,
                           i.item_key,
                           count(*) OVER (
                               PARTITION BY lower(i.item_key)
                           ) AS key_count
                      FROM push_quality_dataset_items i
                      JOIN push_quality_dataset_item_versions v
                        ON v.project_id = i.project_id
                       AND v.dataset_id = i.dataset_id
                       AND v.item_id = i.id
                       AND v.valid_from_revision <= :revision
                       AND (
                           v.valid_to_revision IS NULL
                           OR v.valid_to_revision > :revision
                       )
                     WHERE i.project_id = :projectId
                       AND i.dataset_id = :datasetId
                       AND v.lifecycle = 'ACTIVE'
                )
                SELECT item_id
                  FROM exact_items
                 WHERE item_key IS NULL
                    OR btrim(item_key) = ''
                    OR key_count > 1
                 ORDER BY item_id
                 LIMIT 101
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("revision", currentRevision)
            .map((row, metadata) -> required(
                row,
                "item_id",
                UUID.class
            ))
            .all();
    }

    @Override
    public Mono<Void> appendDescriptor(DescriptorRevisionCommand command) {
        Objects.requireNonNull(command, "command");
        CurrentDataset before = command.before();
        return closeDescriptor(before.descriptorVersionId(), command.revision())
            .then(updateDatasetIdentity(
                before.projectId(),
                before.datasetId(),
                command.revision(),
                command.name(),
                command.description(),
                command.lifecycle(),
                command.actor(),
                command.occurredAt()
            ))
            .then(insertDescriptor(
                before,
                command.descriptorVersionId(),
                command.revision(),
                command.name(),
                command.description(),
                DRAFT,
                command.changeType(),
                command.actor(),
                command.occurredAt()
            ));
    }

    @Override
    public Mono<Void> appendItem(CreateItemCommand command) {
        Objects.requireNonNull(command, "command");
        ItemReviewFacts reviewFacts = ItemReviewFacts.initial(
            command.labelStatus(),
            command.actor(),
            command.occurredAt()
        );
        return touchDatasetRevision(
            command.dataset().projectId(),
            command.dataset().datasetId(),
            command.revision(),
            command.actor(),
            command.occurredAt()
        ).then(insertItemIdentity(command))
            .then(insertItemVersion(
                command.dataset(),
                command.itemId(),
                command.itemVersionId(),
                command.itemKey(),
                command.revision(),
                command.input(),
                command.expectedResult(),
                command.inputSha256(),
                command.oracleSha256(),
                reviewFacts,
                ItemLifecycle.ACTIVE,
                command.sourceType(),
                mapper.createObjectNode(),
                "CREATE",
                command.actor(),
                command.occurredAt()
            ));
    }

    @Override
    public Mono<Void> appendItemRevision(ItemRevisionCommand command) {
        Objects.requireNonNull(command, "command");
        CurrentDataset dataset = command.dataset();
        CurrentItem before = command.before();
        return closeItemVersion(before.itemVersionId(), command.revision())
            .then(touchDatasetRevision(
                dataset.projectId(),
                dataset.datasetId(),
                command.revision(),
                command.actor(),
                command.occurredAt()
            ))
            .then(updateItemIdentity(
                dataset.projectId(),
                dataset.datasetId(),
                before.itemId(),
                before.itemKey(),
                command.input(),
                command.expectedResult(),
                command.reviewFacts().labelStatus(),
                command.lifecycle(),
                command.revision(),
                command.actor(),
                command.occurredAt()
            ))
            .then(insertItemVersion(
                dataset,
                before.itemId(),
                command.itemVersionId(),
                before.itemKey(),
                command.revision(),
                command.input(),
                command.expectedResult(),
                command.inputSha256(),
                command.oracleSha256(),
                command.reviewFacts(),
                command.lifecycle(),
                before.sourceType(),
                before.metadata(),
                command.changeType(),
                command.actor(),
                command.occurredAt()
            ));
    }

    @Override
    public Mono<DependencySummary> dependencies(UUID projectId, UUID datasetId) {
        requireCoordinates(projectId, datasetId);
        return database.sql("""
                SELECT EXISTS (
                           SELECT 1
                             FROM push_quality_dataset_ready_manifests manifest
                            WHERE manifest.project_id = :projectId
                              AND manifest.dataset_id = :datasetId
                       ) AS ready_manifest,
                       (
                           EXISTS (
                               SELECT 1
                                 FROM push_quality_dataset_quality_runs run
                                WHERE run.project_id = :projectId
                                  AND run.dataset_id = :datasetId
                           )
                           OR EXISTS (
                               SELECT 1
                                 FROM push_quality_dataset_test_runs run
                                WHERE run.project_id = :projectId
                                  AND run.dataset_id = :datasetId
                           )
                       ) AS execution_history,
                       (
                           EXISTS (
                               SELECT 1
                                 FROM push_quality_dataset_import_jobs job
                                WHERE job.project_id = :projectId
                                  AND job.dataset_id = :datasetId
                           )
                           OR EXISTS (
                               SELECT 1
                                 FROM push_quality_dataset_export_jobs job
                                WHERE job.project_id = :projectId
                                  AND job.dataset_id = :datasetId
                           )
                       ) AS transfer_history
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .map((row, metadata) -> new DependencySummary(
                Boolean.TRUE.equals(row.get("ready_manifest", Boolean.class)),
                Boolean.TRUE.equals(row.get("execution_history", Boolean.class)),
                Boolean.TRUE.equals(row.get("transfer_history", Boolean.class))
            ))
            .one();
    }

    private Mono<Void> insertDatasetIdentity(CreateDatasetCommand command) {
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_quality_datasets(
                    id, project_id, name, description, purpose, status, revision,
                    dataset_key, current_revision, target_evaluator_code,
                    anchor_evaluator_version_id, lock_version,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    :datasetId, :projectId, :name, :description, :purpose,
                    'ACTIVE', 1, :datasetKey, 1, :targetEvaluatorCode,
                    :anchorEvaluatorVersionId, 0,
                    :actor, :occurredAt, :actor, :occurredAt
                )
                """)
            .bind("datasetId", command.datasetId())
            .bind("projectId", command.projectId())
            .bind("name", command.name())
            .bind("description", command.description())
            .bind("purpose", command.purpose().name())
            .bind("datasetKey", command.datasetKey())
            .bind("actor", command.actor())
            .bind("occurredAt", timestamp(command.occurredAt()));
        insert = nullable(
            insert,
            "targetEvaluatorCode",
            command.targetEvaluatorCode(),
            String.class
        );
        insert = nullable(
            insert,
            "anchorEvaluatorVersionId",
            command.anchorEvaluatorVersionId(),
            UUID.class
        );
        return insert.fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_CREATE_FAILED"
            )))
            .then();
    }

    private Mono<Void> closeDescriptor(UUID descriptorVersionId, long revision) {
        return database.sql("""
                UPDATE push_quality_dataset_versions
                   SET valid_to_revision = :revision
                 WHERE id = :descriptorVersionId
                   AND valid_to_revision IS NULL
                """)
            .bind("revision", revision)
            .bind("descriptorVersionId", descriptorVersionId)
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_DESCRIPTOR_INTERVAL_CONFLICT"
            )))
            .then();
    }

    private Mono<Void> closeItemVersion(UUID itemVersionId, long revision) {
        return database.sql("""
                UPDATE push_quality_dataset_item_versions
                   SET valid_to_revision = :revision
                 WHERE id = :itemVersionId
                   AND valid_to_revision IS NULL
                """)
            .bind("revision", revision)
            .bind("itemVersionId", itemVersionId)
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_ITEM_INTERVAL_CONFLICT"
            )))
            .then();
    }

    private Mono<Void> updateDatasetIdentity(
        UUID projectId,
        UUID datasetId,
        long revision,
        String name,
        String description,
        DatasetStatus lifecycle,
        String actor,
        Instant occurredAt
    ) {
        return database.sql("""
                UPDATE push_quality_datasets
                   SET name = :name,
                       description = :description,
                       status = :lifecycle,
                       revision = :revision,
                       updated_by = :actor,
                       updated_at = :occurredAt
                 WHERE project_id = :projectId
                   AND id = :datasetId
                   AND current_revision = :revision
                """)
            .bind("name", name)
            .bind("description", description)
            .bind("lifecycle", lifecycle.name())
            .bind("revision", revision)
            .bind("actor", actor)
            .bind("occurredAt", timestamp(occurredAt))
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_REVISION_SYNC_CONFLICT"
            )))
            .then();
    }

    private Mono<Void> touchDatasetRevision(
        UUID projectId,
        UUID datasetId,
        long revision,
        String actor,
        Instant occurredAt
    ) {
        return database.sql("""
                UPDATE push_quality_datasets
                   SET revision = :revision,
                       updated_by = :actor,
                       updated_at = :occurredAt
                 WHERE project_id = :projectId
                   AND id = :datasetId
                   AND current_revision = :revision
                """)
            .bind("revision", revision)
            .bind("actor", actor)
            .bind("occurredAt", timestamp(occurredAt))
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_REVISION_SYNC_CONFLICT"
            )))
            .then();
    }

    private Mono<Void> insertDescriptor(
        CurrentDataset dataset,
        UUID descriptorVersionId,
        long revision,
        String name,
        String description,
        String status,
        String changeType,
        String actor,
        Instant occurredAt
    ) {
        return insertDescriptor(
            dataset.projectId(),
            dataset.datasetId(),
            descriptorVersionId,
            revision,
            dataset.datasetKey(),
            name,
            description,
            dataset.purpose(),
            dataset.subjectType(),
            dataset.adapterVersion(),
            dataset.inputSchema(),
            dataset.expectedOutputSchema(),
            dataset.oracleSchema(),
            dataset.metricSet(),
            dataset.reviewPolicy(),
            dataset.coveragePolicy(),
            dataset.metadata(),
            status,
            changeType,
            actor,
            occurredAt
        );
    }

    private Mono<Void> insertDescriptor(
        UUID projectId,
        UUID datasetId,
        UUID descriptorVersionId,
        long revision,
        String datasetKey,
        String name,
        String description,
        DatasetPurpose purpose,
        String subjectType,
        int adapterVersion,
        SchemaReference inputSchema,
        SchemaReference expectedOutputSchema,
        SchemaReference oracleSchema,
        SchemaReference metricSet,
        ObjectNode reviewPolicy,
        ObjectNode coveragePolicy,
        ObjectNode metadata,
        String status,
        String changeType,
        String actor,
        Instant occurredAt
    ) {
        return database.sql("""
                INSERT INTO push_quality_dataset_versions(
                    id, project_id, dataset_id, revision,
                    valid_from_revision, valid_to_revision,
                    name, description, purpose, status, subject_type,
                    adapter_version,
                    input_schema_id, input_schema_version,
                    input_schema_fingerprint,
                    expected_output_schema_id, expected_output_schema_version,
                    expected_output_schema_fingerprint,
                    oracle_schema_id, oracle_schema_version,
                    oracle_schema_fingerprint,
                    metric_set_id, metric_set_version, metric_set_fingerprint,
                    review_policy, coverage_policy, metadata,
                    change_type, change_summary, created_by, created_at
                ) VALUES (
                    :descriptorVersionId, :projectId, :datasetId, :revision,
                    :revision, NULL,
                    :name, :description, :purpose, :status, :subjectType,
                    :adapterVersion,
                    :inputSchemaId, :inputSchemaVersion, :inputSchemaFingerprint,
                    :expectedOutputSchemaId, :expectedOutputSchemaVersion,
                    :expectedOutputSchemaFingerprint,
                    :oracleSchemaId, :oracleSchemaVersion,
                    :oracleSchemaFingerprint,
                    :metricSetId, :metricSetVersion, :metricSetFingerprint,
                    :reviewPolicy, :coveragePolicy, :metadata,
                    :changeType, :changeSummary, :actor, :occurredAt
                )
                """)
            .bind("descriptorVersionId", descriptorVersionId)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("revision", revision)
            .bind("name", name)
            .bind("description", description)
            .bind("purpose", purpose.name())
            .bind("status", status)
            .bind("subjectType", subjectType)
            .bind("adapterVersion", adapterVersion)
            .bind("inputSchemaId", inputSchema.schemaId())
            .bind("inputSchemaVersion", inputSchema.version())
            .bind("inputSchemaFingerprint", inputSchema.fingerprint())
            .bind("expectedOutputSchemaId", expectedOutputSchema.schemaId())
            .bind(
                "expectedOutputSchemaVersion",
                expectedOutputSchema.version()
            )
            .bind(
                "expectedOutputSchemaFingerprint",
                expectedOutputSchema.fingerprint()
            )
            .bind("oracleSchemaId", oracleSchema.schemaId())
            .bind("oracleSchemaVersion", oracleSchema.version())
            .bind("oracleSchemaFingerprint", oracleSchema.fingerprint())
            .bind("metricSetId", metricSet.schemaId())
            .bind("metricSetVersion", metricSet.version())
            .bind("metricSetFingerprint", metricSet.fingerprint())
            .bind("reviewPolicy", json(reviewPolicy))
            .bind("coveragePolicy", json(coveragePolicy))
            .bind("metadata", json(metadata))
            .bind("changeType", changeType)
            .bind("changeSummary", safeChangeSummary(changeType))
            .bind("actor", actor)
            .bind("occurredAt", timestamp(occurredAt))
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_DESCRIPTOR_INSERT_FAILED"
            )))
            .then();
    }

    private Mono<Void> insertItemIdentity(CreateItemCommand command) {
        return database.sql("""
                INSERT INTO push_quality_dataset_items(
                    id, project_id, dataset_id, item_name, push_title, push_body,
                    locale, platform, campaign_type, overall_verdict,
                    evaluator_expectations, label_status, lifecycle, revision,
                    item_key, provenance,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    :itemId, :projectId, :datasetId, :itemKey, :title, :body,
                    'ru-RU', 'PUSH', 'PROMO', :overallVerdict,
                    '{}'::jsonb, :labelStatus, 'ACTIVE', :revision,
                    :itemKey, '{}'::jsonb,
                    :actor, :occurredAt, :actor, :occurredAt
                )
                """)
            .bind("itemId", command.itemId())
            .bind("projectId", command.dataset().projectId())
            .bind("datasetId", command.dataset().datasetId())
            .bind("itemKey", command.itemKey())
            .bind("title", requiredText(command.input(), "title"))
            .bind("body", requiredText(command.input(), "body"))
            .bind("overallVerdict", requiredText(
                command.expectedResult(),
                "overallVerdict"
            ))
            .bind("labelStatus", command.labelStatus().name())
            .bind("revision", command.revision())
            .bind("actor", command.actor())
            .bind("occurredAt", timestamp(command.occurredAt()))
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_ITEM_CREATE_FAILED"
            )))
            .then();
    }

    private Mono<Void> updateItemIdentity(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        String itemKey,
        ObjectNode input,
        ObjectNode expectedResult,
        LabelStatus labelStatus,
        ItemLifecycle lifecycle,
        long revision,
        String actor,
        Instant occurredAt
    ) {
        return database.sql("""
                UPDATE push_quality_dataset_items
                   SET item_name = :itemKey,
                       push_title = :title,
                       push_body = :body,
                       overall_verdict = :overallVerdict,
                       evaluator_expectations = '{}'::jsonb,
                       label_status = :labelStatus,
                       lifecycle = :lifecycle,
                       revision = :revision,
                       updated_by = :actor,
                       updated_at = :occurredAt
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                   AND id = :itemId
                """)
            .bind("itemKey", itemKey)
            .bind("title", requiredText(input, "title"))
            .bind("body", requiredText(input, "body"))
            .bind("overallVerdict", requiredText(expectedResult, "overallVerdict"))
            .bind("labelStatus", labelStatus.name())
            .bind("lifecycle", lifecycle.name())
            .bind("revision", revision)
            .bind("actor", actor)
            .bind("occurredAt", timestamp(occurredAt))
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("itemId", itemId)
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_ITEM_IDENTITY_CONFLICT"
            )))
            .then();
    }

    private Mono<Void> insertItemVersion(
        CurrentDataset dataset,
        UUID itemId,
        UUID itemVersionId,
        String itemKey,
        long revision,
        ObjectNode input,
        ObjectNode expectedResult,
        String inputSha256,
        String oracleSha256,
        ItemReviewFacts reviewFacts,
        ItemLifecycle lifecycle,
        String sourceType,
        ObjectNode metadata,
        String changeType,
        String actor,
        Instant occurredAt
    ) {
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_quality_dataset_item_versions(
                    id, project_id, dataset_id, item_id, revision,
                    valid_from_revision, valid_to_revision,
                    input_payload, oracle_payload, metadata,
                    label_status, review_state, adjudication_state, lifecycle,
                    source_type, source_run_id, source_row_id,
                    input_sha256, oracle_sha256, normalized_search_text,
                    change_type, change_summary, created_by, created_at,
                    labeled_by, labeled_at, reviewed_by, reviewed_at,
                    review_reason_code, adjudicated_by, adjudicated_at,
                    adjudication_reason_code
                ) VALUES (
                    :itemVersionId, :projectId, :datasetId, :itemId, :revision,
                    :revision, NULL,
                    :inputPayload, :oraclePayload, :metadata,
                    :labelStatus, :reviewState, :adjudicationState, :lifecycle,
                    :sourceType, NULL, NULL,
                    :inputSha256, :oracleSha256, :normalizedSearchText,
                    :changeType, :changeSummary, :actor, :occurredAt,
                    :labeledBy, :labeledAt, :reviewedBy, :reviewedAt,
                    :reviewReasonCode, :adjudicatedBy, :adjudicatedAt,
                    :adjudicationReasonCode
                )
                """)
            .bind("itemVersionId", itemVersionId)
            .bind("projectId", dataset.projectId())
            .bind("datasetId", dataset.datasetId())
            .bind("itemId", itemId)
            .bind("revision", revision)
            .bind("inputPayload", json(input))
            .bind("oraclePayload", json(expectedResult))
            .bind("metadata", json(metadata))
            .bind("labelStatus", reviewFacts.labelStatus().name())
            .bind("reviewState", reviewFacts.reviewState().name())
            .bind("adjudicationState", reviewFacts.adjudicationState().name())
            .bind("lifecycle", lifecycle.name())
            .bind("sourceType", sourceType)
            .bind("inputSha256", inputSha256)
            .bind("oracleSha256", oracleSha256)
            .bind("normalizedSearchText", normalizedSearchText(input))
            .bind("changeType", changeType)
            .bind("changeSummary", safeChangeSummary(changeType))
            .bind("actor", actor)
            .bind("occurredAt", timestamp(occurredAt));
        insert = nullable(insert, "labeledBy", reviewFacts.labeledBy(), String.class);
        insert = nullable(
            insert,
            "labeledAt",
            timestamp(reviewFacts.labeledAt()),
            OffsetDateTime.class
        );
        insert = nullable(insert, "reviewedBy", reviewFacts.reviewedBy(), String.class);
        insert = nullable(
            insert,
            "reviewedAt",
            timestamp(reviewFacts.reviewedAt()),
            OffsetDateTime.class
        );
        insert = nullable(
            insert,
            "reviewReasonCode",
            reviewFacts.reviewReasonCode(),
            String.class
        );
        insert = nullable(
            insert,
            "adjudicatedBy",
            reviewFacts.adjudicatedBy(),
            String.class
        );
        insert = nullable(
            insert,
            "adjudicatedAt",
            timestamp(reviewFacts.adjudicatedAt()),
            OffsetDateTime.class
        );
        insert = nullable(
            insert,
            "adjudicationReasonCode",
            reviewFacts.adjudicationReasonCode(),
            String.class
        );
        return insert.fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_ITEM_VERSION_INSERT_FAILED"
            )))
            .then();
    }

    private CurrentDataset currentDataset(Row row) {
        return new CurrentDataset(
            required(row, "project_id", UUID.class),
            required(row, "dataset_id", UUID.class),
            required(row, "descriptor_version_id", UUID.class),
            required(row, "current_revision", Long.class),
            required(row, "dataset_key", String.class),
            required(row, "name", String.class),
            required(row, "description", String.class),
            DatasetPurpose.valueOf(required(row, "purpose", String.class)),
            DatasetStatus.valueOf(required(row, "lifecycle", String.class)),
            required(row, "descriptor_status", String.class),
            required(row, "subject_type", String.class),
            required(row, "adapter_version", Integer.class),
            schemaReference(row, "input_schema"),
            schemaReference(row, "expected_output_schema"),
            schemaReference(row, "oracle_schema"),
            schemaReference(row, "metric_set"),
            jsonObject(required(row, "review_policy_json", String.class)),
            jsonObject(required(row, "coverage_policy_json", String.class)),
            jsonObject(required(row, "metadata_json", String.class)),
            row.get("target_evaluator_code", String.class),
            row.get("anchor_evaluator_version_id", UUID.class)
        );
    }

    private CurrentItem currentItem(Row row) {
        return new CurrentItem(
            required(row, "item_id", UUID.class),
            required(row, "item_version_id", UUID.class),
            required(row, "item_revision", Long.class),
            required(row, "item_key", String.class),
            jsonObject(required(row, "input_json", String.class)),
            jsonObject(required(row, "expected_result_json", String.class)),
            jsonObject(required(row, "metadata_json", String.class)),
            required(row, "input_sha256", String.class),
            required(row, "oracle_sha256", String.class),
            new ItemReviewFacts(
                LabelStatus.valueOf(required(row, "label_status", String.class)),
                ReviewState.valueOf(required(row, "review_state", String.class)),
                AdjudicationState.valueOf(required(row, "adjudication_state", String.class)),
                row.get("labeled_by", String.class),
                instantOrNull(row, "labeled_at"),
                row.get("reviewed_by", String.class),
                instantOrNull(row, "reviewed_at"),
                row.get("review_reason_code", String.class),
                row.get("adjudicated_by", String.class),
                instantOrNull(row, "adjudicated_at"),
                row.get("adjudication_reason_code", String.class)
            ),
            ItemLifecycle.valueOf(required(row, "lifecycle", String.class)),
            required(row, "source_type", String.class)
        );
    }

    private static SchemaReference schemaReference(Row row, String prefix) {
        return new SchemaReference(
            required(row, prefix + "_id", String.class),
            required(row, prefix + "_version", Integer.class),
            required(row, prefix + "_fingerprint", String.class)
        );
    }

    private ObjectNode jsonObject(String source) {
        try {
            JsonNode parsed = mapper.readTree(source);
            if (parsed == null || !parsed.isObject()) {
                throw new IllegalStateException("PUSH_DATASET_TEMPORAL_JSON_OBJECT_REQUIRED");
            }
            return (ObjectNode) parsed;
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("PUSH_DATASET_TEMPORAL_JSON_INVALID", error);
        }
    }

    private Json json(ObjectNode value) {
        try {
            return Json.of(mapper.writeValueAsString(value));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("PUSH_DATASET_TEMPORAL_JSON_INVALID", error);
        }
    }

    private static String requiredText(ObjectNode value, String field) {
        JsonNode node = value.get(field);
        if (node == null || !node.isTextual() || node.textValue().isBlank()) {
            throw new IllegalStateException("PUSH_DATASET_CANONICAL_VALUE_MISSING");
        }
        return node.textValue();
    }

    private static String normalizedSearchText(ObjectNode input) {
        StringBuilder value = new StringBuilder();
        appendSearch(value, input.path("title").asText(""));
        appendSearch(value, input.path("body").asText(""));
        appendSearch(value, input.path("insightTitle").asText(""));
        appendSearch(value, input.path("insightDescription").asText(""));
        return value.toString();
    }

    private static void appendSearch(StringBuilder target, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (!target.isEmpty()) {
            target.append('\n');
        }
        target.append(
            Normalizer.normalize(value, Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT)
        );
    }

    private static String safeChangeSummary(String changeType) {
        return switch (changeType) {
            case "CREATE" -> "Created";
            case "PATCH" -> "Patched";
            case "ARCHIVE" -> "Archived";
            case "RESTORE" -> "Restored";
            case "DELETE" -> "Tombstoned";
            default -> "Changed";
        };
    }

    private static <T> DatabaseClient.GenericExecuteSpec nullable(
        DatabaseClient.GenericExecuteSpec statement,
        String name,
        T value,
        Class<T> type
    ) {
        return value == null
            ? statement.bindNull(name, type)
            : statement.bind(name, value);
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value == null ? null : OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static Instant instantOrNull(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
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

    private static void requireCoordinates(UUID projectId, UUID datasetId) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(datasetId, "datasetId");
    }
}
