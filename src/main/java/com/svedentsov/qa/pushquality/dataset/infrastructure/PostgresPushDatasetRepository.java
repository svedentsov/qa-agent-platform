package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.Prediction;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.QualityMetrics;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Repository
public class PostgresPushDatasetRepository implements PushDatasetPort {

    private static final TypeReference<Map<String, EvaluatorExpectation>> EXPECTATIONS = new TypeReference<>() { };
    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushDatasetRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.transactions = TransactionalOperator.create(Objects.requireNonNull(transactionManager, "transactionManager"));
    }

    @Override
    public Flux<Dataset> listDatasets(UUID projectId) {
        return database.sql("""
                SELECT d.*,
                       count(i.id) FILTER (WHERE i.lifecycle = 'ACTIVE') AS item_count,
                       count(i.id) FILTER (
                           WHERE i.lifecycle = 'ACTIVE'
                             AND i.label_status IN ('LABELED', 'REVIEWED', 'ADJUDICATED')
                       ) AS labeled_item_count
                  FROM push_quality_datasets d
             LEFT JOIN push_quality_dataset_items i
                    ON i.dataset_id = d.id AND i.project_id = d.project_id
                 WHERE d.project_id = :projectId
                   AND NOT EXISTS (
                       SELECT 1 FROM push_quality_golden_datasets golden
                        WHERE golden.id = d.id AND golden.project_id = d.project_id
                          AND golden.program_id IS DISTINCT FROM (
                              SELECT program.id FROM push_quality_golden_programs program
                               WHERE program.project_id = d.project_id
                                 AND program.status <> 'CANCELLED'
                                 AND EXISTS (
                                     SELECT 1 FROM push_quality_golden_datasets current_golden
                                      WHERE current_golden.program_id = program.id
                                        AND current_golden.project_id = program.project_id
                                 )
                               ORDER BY program.updated_at DESC, program.id DESC LIMIT 1
                          )
                   )
              GROUP BY d.id
              ORDER BY d.updated_at DESC, d.id
                """)
            .bind("projectId", projectId)
            .map((row, metadata) -> dataset(row))
            .all();
    }

    @Override
    public Mono<Dataset> findDataset(UUID projectId, UUID datasetId) {
        return database.sql("""
                SELECT d.*,
                       count(i.id) FILTER (WHERE i.lifecycle = 'ACTIVE') AS item_count,
                       count(i.id) FILTER (
                           WHERE i.lifecycle = 'ACTIVE'
                             AND i.label_status IN ('LABELED', 'REVIEWED', 'ADJUDICATED')
                       ) AS labeled_item_count
                  FROM push_quality_datasets d
             LEFT JOIN push_quality_dataset_items i
                    ON i.dataset_id = d.id AND i.project_id = d.project_id
                 WHERE d.project_id = :projectId AND d.id = :datasetId
              GROUP BY d.id
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .map((row, metadata) -> dataset(row))
            .one();
    }

    @Override
    public Mono<Dataset> createDataset(CreateDatasetCommand command) {
        return database.sql("""
                INSERT INTO push_quality_datasets (
                    id, project_id, name, description, purpose, status, revision,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    :id, :projectId, :name, :description, :purpose, 'ACTIVE', 1,
                    :actor, :now, :actor, :now
                )
                RETURNING *, 0::bigint AS item_count, 0::bigint AS labeled_item_count
                """)
            .bind("id", command.id())
            .bind("projectId", command.projectId())
            .bind("name", command.name())
            .bind("description", command.description())
            .bind("purpose", command.purpose().name())
            .bind("actor", command.actor())
            .bind("now", timestamp(command.now()))
            .map((row, metadata) -> dataset(row))
            .one()
            .onErrorMap(DuplicateKeyException.class, error -> new IllegalStateException("PUSH_DATASET_NAME_CONFLICT", error));
    }

    @Override
    public Mono<Dataset> updateDataset(UpdateDatasetCommand command) {
        Mono<Dataset> update = database.sql("""
                UPDATE push_quality_datasets d
                   SET name = :name, description = :description, status = :status,
                       revision = revision + 1, updated_by = :actor, updated_at = :now
                 WHERE d.project_id = :projectId AND d.id = :datasetId
                   AND d.revision = :expectedRevision
                RETURNING d.*,
                    (SELECT count(*) FROM push_quality_dataset_items i
                      WHERE i.dataset_id = d.id AND i.project_id = d.project_id
                        AND i.lifecycle = 'ACTIVE') AS item_count,
                    (SELECT count(*) FROM push_quality_dataset_items i
                      WHERE i.dataset_id = d.id AND i.project_id = d.project_id
                        AND i.lifecycle = 'ACTIVE'
                        AND i.label_status IN ('LABELED', 'REVIEWED', 'ADJUDICATED')) AS labeled_item_count
                """)
            .bind("name", command.name())
            .bind("description", command.description())
            .bind("status", command.status().name())
            .bind("actor", command.actor())
            .bind("now", timestamp(command.now()))
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("expectedRevision", command.expectedRevision())
            .map((row, metadata) -> dataset(row))
            .one()
            .onErrorMap(DuplicateKeyException.class, error -> new IllegalStateException("PUSH_DATASET_NAME_CONFLICT", error));
        return transactions.transactional(lockDataset(command.projectId(), command.datasetId()).then(update));
    }

    @Override
    public Flux<DatasetItem> listItems(UUID projectId, UUID datasetId) {
        return database.sql(itemSelect(
                "i.project_id = :projectId AND i.dataset_id = :datasetId AND i.lifecycle = 'ACTIVE'"
            ))
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .map((row, metadata) -> item(row))
            .all();
    }

    @Override
    public Mono<DatasetItem> findItem(UUID projectId, UUID datasetId, UUID itemId) {
        return database.sql(itemSelect("i.project_id = :projectId AND i.dataset_id = :datasetId AND i.id = :itemId"))
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("itemId", itemId)
            .map((row, metadata) -> item(row))
            .one();
    }

    @Override
    public Mono<DatasetItem> createItem(CreateItemCommand command) {
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_quality_dataset_items (
                    id, project_id, dataset_id, item_name, push_title, push_body,
                    user_id, insight_title, insight_description, subject_group_key,
                    locale, platform, campaign_type, campaign_context, overall_verdict,
                    evaluator_expectations, label_status, lifecycle, revision,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    :id, :projectId, :datasetId, :itemName, :pushTitle, :pushBody,
                    :userId, :insightTitle, :insightDescription, :subjectGroupKey,
                    :locale, :platform, :campaignType, :campaignContext, :overallVerdict,
                    :expectations, :labelStatus, 'ACTIVE', 1,
                    :actor, :now, :actor, :now
                )
                RETURNING *, evaluator_expectations::text AS expectations_text
                """)
            .bind("id", command.id())
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("itemName", command.name())
            .bind("pushTitle", command.input().title())
            .bind("pushBody", command.input().body())
            .bind("locale", command.input().locale())
            .bind("platform", command.input().platform())
            .bind("campaignType", command.input().campaignType())
            .bind("overallVerdict", command.oracle().overallVerdict().name())
            .bind("expectations", json(command.oracle().evaluatorExpectations()))
            .bind("labelStatus", command.labelStatus().name())
            .bind("actor", command.actor())
            .bind("now", timestamp(command.now()));
        insert = bindNullable(insert,"campaignContext",command.input().campaignContext(),String.class);
        insert = bindNullable(
            insert,
            "userId",
            command.input().id(),
            String.class
        );
        insert = bindNullable(
            insert,
            "insightTitle",
            command.input().insightTitle(),
            String.class
        );
        insert = bindNullable(
            insert,
            "insightDescription",
            command.input().insightDescription(),
            String.class
        );
        insert = bindNullable(
            insert,
            "subjectGroupKey",
            command.input().subjectGroupKey(),
            String.class
        );
        Mono<DatasetItem> operation = lockDataset(command.projectId(), command.datasetId()).then(insert
            .map((row, metadata) -> item(row))
            .one()
            .flatMap(item -> bumpDataset(command.projectId(), command.datasetId(), command.actor(), command.now()).thenReturn(item)));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<DatasetItem> updateItem(UpdateItemCommand command) {
        DatabaseClient.GenericExecuteSpec update = database.sql("""
                UPDATE push_quality_dataset_items
                   SET item_name = :itemName, push_title = :pushTitle, push_body = :pushBody,
                       user_id = :userId,
                       insight_title = :insightTitle,
                       insight_description = :insightDescription,
                       subject_group_key = :subjectGroupKey,
                       locale = :locale, platform = :platform, campaign_type = :campaignType, campaign_context = :campaignContext,
                       overall_verdict = :overallVerdict,
                       evaluator_expectations = :expectations,
                       label_status = :labelStatus, lifecycle = :lifecycle,
                       revision = revision + 1, updated_by = :actor, updated_at = :now
                 WHERE project_id = :projectId AND dataset_id = :datasetId AND id = :itemId
                   AND revision = :expectedRevision
                RETURNING *, evaluator_expectations::text AS expectations_text
                """)
            .bind("itemName", command.name())
            .bind("pushTitle", command.input().title())
            .bind("pushBody", command.input().body())
            .bind("locale", command.input().locale())
            .bind("platform", command.input().platform())
            .bind("campaignType", command.input().campaignType())
            .bind("overallVerdict", command.oracle().overallVerdict().name())
            .bind("expectations", json(command.oracle().evaluatorExpectations()))
            .bind("labelStatus", command.labelStatus().name())
            .bind("lifecycle", command.lifecycle().name())
            .bind("actor", command.actor())
            .bind("now", timestamp(command.now()))
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("itemId", command.itemId())
            .bind("expectedRevision", command.expectedRevision());
        update = bindNullable(update,"campaignContext",command.input().campaignContext(),String.class);
        update = bindNullable(
            update,
            "userId",
            command.input().id(),
            String.class
        );
        update = bindNullable(
            update,
            "insightTitle",
            command.input().insightTitle(),
            String.class
        );
        update = bindNullable(
            update,
            "insightDescription",
            command.input().insightDescription(),
            String.class
        );
        update = bindNullable(
            update,
            "subjectGroupKey",
            command.input().subjectGroupKey(),
            String.class
        );
        Mono<DatasetItem> operation = lockDataset(command.projectId(), command.datasetId()).then(update
            .map((row, metadata) -> item(row))
            .one()
            .flatMap(item -> bumpDataset(command.projectId(), command.datasetId(), command.actor(), command.now()).thenReturn(item)));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<FrozenRun> freezeQualityRun(FreezeQualityRunCommand command) {
        Mono<FrozenRun> operation = database.sql("""
                INSERT INTO push_quality_dataset_quality_runs (
                    id, project_id, dataset_id, dataset_revision, evaluator_code,
                    evaluator_version, purpose, status, predictions_sha256,
                    created_by, created_at
                )
                SELECT :runId, d.project_id, d.id, d.revision, :evaluatorCode,
                       :evaluatorVersion, d.purpose, 'PREDICTIONS_FROZEN',
                       :predictionsSha256, :actor, :now
                  FROM push_quality_datasets d
                 WHERE d.project_id = :projectId AND d.id = :datasetId
                   AND d.status = 'ACTIVE'
                RETURNING id, dataset_id, dataset_revision, purpose, created_at
                """)
            .bind("runId", command.runId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("evaluatorVersion", command.evaluatorVersion())
            .bind("predictionsSha256", command.predictionsSha256())
            .bind("actor", command.actor())
            .bind("now", timestamp(command.now()))
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .map((row, metadata) -> new FrozenRun(
                required(row, "id", UUID.class), required(row, "dataset_id", UUID.class),
                required(row, "dataset_revision", Long.class),
                DatasetPurpose.valueOf(required(row, "purpose", String.class)),
                instant(row, "created_at")
            ))
            .one()
            .flatMap(frozen -> Flux.fromIterable(command.predictions())
                .concatMap(prediction -> insertPrediction(command.runId(), prediction))
                .then(Mono.just(frozen)));
        return transactions.transactional(operation);
    }

    @Override
    public Flux<QualityExample> loadQualityExamples(UUID projectId, UUID datasetId, String evaluatorCode) {
        return database.sql("""
                SELECT id, overall_verdict,
                       evaluator_expectations -> :evaluatorCode ->> 'decision' AS expected_decision,
                       (evaluator_expectations -> :evaluatorCode ->> 'minimumScore')::double precision AS minimum_score,
                       (evaluator_expectations -> :evaluatorCode ->> 'maximumScore')::double precision AS maximum_score,
                       COALESCE(evaluator_expectations -> :evaluatorCode -> 'findingCodes', '[]'::jsonb)::text AS finding_codes
                  FROM push_quality_dataset_items
                 WHERE project_id = :projectId AND dataset_id = :datasetId
                   AND lifecycle = 'ACTIVE'
                   AND label_status IN ('LABELED', 'REVIEWED', 'ADJUDICATED')
                 ORDER BY id
                """)
            .bind("evaluatorCode", evaluatorCode)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .map((row, metadata) -> new QualityExample(
                required(row, "id", UUID.class),
                Decision.valueOf(Optional.ofNullable(row.get("expected_decision", String.class))
                    .orElse(required(row, "overall_verdict", String.class))),
                row.get("minimum_score", Double.class),
                row.get("maximum_score", Double.class),
                readList(required(row, "finding_codes", String.class))
            ))
            .all();
    }

    @Override
    public Mono<Void> completeQualityRun(UUID runId, QualityMetrics metrics, Instant completedAt) {
        return database.sql("""
                UPDATE push_quality_dataset_quality_runs
                   SET status = 'COMPLETED', metrics = :metrics, completed_at = :completedAt
                 WHERE id = :runId AND status = 'PREDICTIONS_FROZEN'
                """)
            .bind("metrics", json(metrics))
            .bind("completedAt", timestamp(completedAt))
            .bind("runId", runId)
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException("PUSH_DATASET_QUALITY_RUN_STATE_CONFLICT")))
            .then();
    }

    @Override
    public Mono<Void> failQualityRun(UUID runId, String failureCode, Instant failedAt) {
        return database.sql("""
                UPDATE push_quality_dataset_quality_runs
                   SET status = 'FAILED', failure_code = :failureCode, completed_at = :failedAt
                 WHERE id = :runId AND status = 'PREDICTIONS_FROZEN'
                """)
            .bind("failureCode", failureCode)
            .bind("failedAt", timestamp(failedAt))
            .bind("runId", runId)
            .fetch().rowsUpdated()
            .then();
    }

    private Mono<Long> insertPrediction(UUID runId, Prediction prediction) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                INSERT INTO push_quality_dataset_predictions (
                    run_id, item_id, predicted_decision, score, finding_codes
                )
                SELECT r.id, i.id, :decision, :score, :findingCodes
                  FROM push_quality_dataset_quality_runs r
                  JOIN push_quality_dataset_items i
                    ON i.dataset_id = r.dataset_id
                   AND i.project_id = r.project_id
                   AND i.lifecycle = 'ACTIVE'
                 WHERE r.id = :runId AND i.id = :itemId
                """)
            .bind("runId", runId)
            .bind("itemId", prediction.itemId())
            .bind("decision", prediction.decision().name())
            .bind("findingCodes", json(prediction.findingCodes()));
        spec = prediction.score() == null
            ? spec.bindNull("score", Double.class)
            : spec.bind("score", prediction.score());
        return spec.fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalArgumentException(
                "PUSH_DATASET_PREDICTION_ITEM_OUT_OF_SCOPE"
            )));
    }

    private Mono<Long> bumpDataset(UUID projectId, UUID datasetId, String actor, Instant now) {
        return database.sql("""
                UPDATE push_quality_datasets
                   SET revision = revision + 1, updated_by = :actor, updated_at = :now
                 WHERE project_id = :projectId AND id = :datasetId AND status = 'ACTIVE'
                """)
            .bind("actor", actor)
            .bind("now", timestamp(now))
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException("PUSH_DATASET_ARCHIVED")));
    }

    /**
     * Serializes every working-head mutation with immutable revision creation for
     * the same project-scoped dataset. The lock is transaction-scoped and never
     * stores dataset values outside PostgreSQL.
     */
    private Mono<Void> lockDataset(UUID projectId, UUID datasetId) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(:scope, 0))
                """)
            .bind("scope", projectId + ":" + datasetId)
            .then();
    }

    private static String itemSelect(String where) {
        return """
            SELECT i.*, i.evaluator_expectations::text AS expectations_text
              FROM push_quality_dataset_items i
             WHERE %s
             ORDER BY i.updated_at DESC, i.id
            """.formatted(where);
    }

    private Dataset dataset(Row row) {
        return new Dataset(
            required(row, "id", UUID.class), required(row, "project_id", UUID.class),
            required(row, "name", String.class), required(row, "description", String.class),
            DatasetPurpose.valueOf(required(row, "purpose", String.class)),
            DatasetStatus.valueOf(required(row, "status", String.class)),
            required(row, "revision", Long.class), required(row, "item_count", Long.class),
            required(row, "labeled_item_count", Long.class),
            instant(row, "created_at"), instant(row, "updated_at")
        );
    }

    private DatasetItem item(Row row) {
        Decision verdict = Decision.valueOf(required(row, "overall_verdict", String.class));
        Oracle oracle = new Oracle(verdict, readExpectations(required(row, "expectations_text", String.class)));
        return new DatasetItem(
            required(row, "id", UUID.class), required(row, "project_id", UUID.class),
            required(row, "dataset_id", UUID.class), required(row, "item_name", String.class),
            new PushInput(
                required(row, "push_title", String.class), required(row, "push_body", String.class),
                required(row, "locale", String.class), required(row, "platform", String.class),
                required(row, "campaign_type", String.class),
                row.get("user_id", String.class),
                row.get("insight_title", String.class),
                row.get("insight_description", String.class),
                row.get("subject_group_key", String.class),null,null,row.get("campaign_context",String.class)
            ),
            oracle, true,
            LabelStatus.valueOf(required(row, "label_status", String.class)),
            ItemLifecycle.valueOf(required(row, "lifecycle", String.class)),
            required(row, "revision", Long.class), instant(row, "created_at"), instant(row, "updated_at")
        );
    }

    private Map<String, EvaluatorExpectation> readExpectations(String value) {
        try {
            return mapper.readValue(value, EXPECTATIONS);
        } catch (Exception error) {
            throw new IllegalStateException("Could not decode dataset expectations", error);
        }
    }

    private List<String> readList(String value) {
        try {
            return mapper.readValue(value, new TypeReference<List<String>>() { });
        } catch (Exception error) {
            throw new IllegalStateException("Could not decode finding codes", error);
        }
    }

    private Json json(Object value) {
        try {
            return Json.of(mapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException("Could not encode dataset payload", error);
        }
    }

    private static <T> T required(Row row, String name, Class<T> type) {
        return Objects.requireNonNull(row.get(name, type), name);
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
        DatabaseClient.GenericExecuteSpec spec,
        String name,
        T value,
        Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }

    private static Instant instant(Row row, String name) {
        return required(row, name, OffsetDateTime.class).toInstant();
    }

    private static OffsetDateTime timestamp(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }
}
