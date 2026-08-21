package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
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
public class PostgresPushDatasetTestRunRepository
    implements PushDatasetTestRunPort {

    private static final TypeReference<Map<String, com.svedentsov.qa.pushquality
        .dataset.domain.PushDatasetQualityContracts.Prediction>> PREDICTIONS =
        new TypeReference<>() { };
    private static final TypeReference<Map<String, com.svedentsov.qa.pushquality
        .dataset.domain.PushDatasetQualityContracts.QualityMetrics>> QUALITY =
        new TypeReference<>() { };
    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushDatasetTestRunRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<DatasetRevision> createRevision(CreateRevisionCommand command) {
        Mono<DatasetRevision> work = database.sql("""
                INSERT INTO push_quality_dataset_revisions (
                    id, project_id, dataset_id, revision_number,
                    dataset_revision, purpose, item_count, content_sha256,
                    created_by, created_at
                )
                SELECT :id, d.project_id, d.id,
                       COALESCE((SELECT max(r.revision_number) + 1
                                   FROM push_quality_dataset_revisions r
                                  WHERE r.dataset_id = d.id), 1),
                       d.revision, d.purpose, count(i.id)::integer,
                       :contentSha256, :actor, :now
                  FROM push_quality_datasets d
                  JOIN push_quality_dataset_items i
                    ON i.dataset_id = d.id AND i.project_id = d.project_id
                   AND i.lifecycle = 'ACTIVE'
                   AND i.label_status IN ('LABELED', 'REVIEWED', 'ADJUDICATED')
                 WHERE d.project_id = :projectId AND d.id = :datasetId
                   AND d.status = 'ACTIVE' AND d.revision = :datasetRevision
              GROUP BY d.id
                HAVING count(i.id) > 0
                ON CONFLICT (dataset_id, content_sha256) DO NOTHING
                RETURNING *
                """)
            .bind("id", command.id())
            .bind("contentSha256", command.contentSha256())
            .bind("actor", command.actor())
            .bind("now", timestamp(command.now()))
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("datasetRevision", command.expectedDatasetRevision())
            .map((row, ignored) -> revision(row))
            .one()
            .flatMap(created -> insertRevisionItems(created)
                .thenReturn(created))
            .switchIfEmpty(findRevisionByContent(
                command.projectId(), command.datasetId(),
                command.contentSha256()
            ));
        return work.as(transactions::transactional);
    }

    @Override
    public Mono<DatasetRevision> attestContamination(
        ContaminationAttestationCommand command
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                WITH inserted AS (
                    INSERT INTO push_evaluator_quality_revision_contamination_events (
                        id, project_id, revision_id, target_status,
                        reason_code, rationale, actor_id, request_hash,
                        idempotency_key_hash, occurred_at
                    )
                    SELECT :id, revision.project_id, revision.id,
                           :targetStatus, :reasonCode, :rationale, :actor,
                           :requestHash, :idempotencyKeyHash, :now
                      FROM push_quality_dataset_revisions revision
                     WHERE revision.project_id = :projectId
                       AND revision.dataset_id = :datasetId
                       AND revision.id = :revisionId
                    ON CONFLICT (project_id, actor_id, idempotency_key_hash)
                    DO NOTHING
                    RETURNING revision_id, request_hash
                )
                SELECT revision_id, request_hash FROM inserted
                UNION ALL
                SELECT existing.revision_id, existing.request_hash
                  FROM push_evaluator_quality_revision_contamination_events existing
                 WHERE existing.project_id = :projectId
                   AND existing.actor_id = :actor
                   AND existing.idempotency_key_hash = :idempotencyKeyHash
                   AND NOT EXISTS (SELECT 1 FROM inserted)
                LIMIT 1
                """)
            .bind("id", command.id())
            .bind("targetStatus", command.targetStatus().name())
            .bind("rationale", command.rationale())
            .bind("actor", command.actor())
            .bind("requestHash", command.requestHash())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("now", timestamp(command.now()))
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("revisionId", command.revisionId());
        statement = nullable(
            statement, "reasonCode", command.reasonCode(), String.class
        );
        Mono<DatasetRevision> work = statement
            .map((row, ignored) -> new ContaminationReceipt(
                required(row, "revision_id", UUID.class),
                required(row, "request_hash", String.class)
            ))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_REVISION_NOT_FOUND"
            )))
            .flatMap(receipt -> {
                if (!receipt.requestHash().equals(command.requestHash())
                    || !receipt.revisionId().equals(command.revisionId())) {
                    return Mono.error(new IllegalStateException(
                        "PUSH_DATASET_CONTAMINATION_IDEMPOTENCY_CONFLICT"
                    ));
                }
                return findRevision(
                    command.projectId(), command.datasetId(), command.revisionId()
                );
            });
        return work.as(transactions::transactional);
    }

    private record ContaminationReceipt(UUID revisionId, String requestHash) {
    }

    private Mono<Void> insertRevisionItems(DatasetRevision revision) {
        return database.sql("""
                INSERT INTO push_quality_dataset_revision_items (
                    revision_id, item_id, project_id, dataset_id,
                    ordinal, item_revision, item_name,
                    input_snapshot, oracle_snapshot, label_status
                )
                SELECT :revisionId, i.id, :projectId, :datasetId,
                       row_number() OVER (ORDER BY i.created_at, i.id)::integer,
                       i.revision, i.item_name,
                       jsonb_build_object(
                           'title', i.push_title, 'body', i.push_body,
                           'id', i.user_id,
                           'insightTitle', i.insight_title,
                           'insightDescription', i.insight_description,
                           'subjectGroupKey', i.subject_group_key,
                           'locale', i.locale, 'platform', i.platform,
                           'campaignType', i.campaign_type
                       ),
                       jsonb_build_object(
                           'overallVerdict', i.overall_verdict,
                           'evaluatorExpectations', i.evaluator_expectations
                       ),
                       i.label_status
                  FROM push_quality_dataset_items i
                 WHERE i.project_id = :projectId AND i.dataset_id = :datasetId
                   AND i.lifecycle = 'ACTIVE'
                   AND i.label_status IN ('LABELED', 'REVIEWED', 'ADJUDICATED')
                 ORDER BY i.created_at, i.id
                """)
            .bind("revisionId", revision.id())
            .bind("projectId", revision.projectId())
            .bind("datasetId", revision.datasetId())
            .fetch().rowsUpdated()
            .filter(count -> count == revision.itemCount())
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_REVISION_SNAPSHOT_CONFLICT"
            )))
            .then();
    }

    private Mono<DatasetRevision> findRevisionByContent(
        UUID projectId, UUID datasetId, String digest
    ) {
        return database.sql("""
                SELECT * FROM push_evaluator_quality_dataset_revision_evidence
                 WHERE project_id = :projectId AND dataset_id = :datasetId
                   AND content_sha256 = :digest
                """)
            .bind("projectId", projectId).bind("datasetId", datasetId)
            .bind("digest", digest)
            .map((row, ignored) -> revision(row)).one();
    }

    @Override
    public Flux<DatasetRevision> listRevisions(UUID projectId, UUID datasetId) {
        return database.sql("""
                SELECT * FROM push_evaluator_quality_dataset_revision_evidence
                 WHERE project_id = :projectId AND dataset_id = :datasetId
                 ORDER BY revision_number DESC
                """)
            .bind("projectId", projectId).bind("datasetId", datasetId)
            .map((row, ignored) -> revision(row)).all();
    }

    @Override
    public Mono<DatasetRevision> findRevision(
        UUID projectId, UUID datasetId, UUID revisionId
    ) {
        return database.sql("""
                SELECT * FROM push_evaluator_quality_dataset_revision_evidence
                 WHERE project_id = :projectId AND dataset_id = :datasetId
                   AND id = :revisionId
                """)
            .bind("projectId", projectId).bind("datasetId", datasetId)
            .bind("revisionId", revisionId)
            .map((row, ignored) -> revision(row)).one();
    }

    @Override
    public Flux<RevisionItemSnapshot> loadRevisionItems(UUID revisionId) {
        return database.sql("""
                SELECT item_id, ordinal, item_revision, item_name,
                       input_snapshot::text AS input_json,
                       oracle_snapshot::text AS oracle_json, label_status
                  FROM push_quality_dataset_revision_items
                 WHERE revision_id = :revisionId ORDER BY ordinal
                """)
            .bind("revisionId", revisionId)
            .map((row, ignored) -> new RevisionItemSnapshot(
                required(row, "item_id", UUID.class),
                required(row, "ordinal", Integer.class),
                required(row, "item_revision", Long.class),
                required(row, "item_name", String.class),
                read(required(row, "input_json", String.class), PushInput.class),
                read(required(row, "oracle_json", String.class), Oracle.class),
                LabelStatus.valueOf(required(row, "label_status", String.class))
            )).all();
    }

    @Override
    public Mono<TestRun> createRun(CreateRunCommand command) {
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_quality_dataset_test_runs (
                    id, project_id, dataset_id, dataset_revision_id, suite_id,
                    parent_run_id, profile_publication_id, profile_id,
                    profile_version, execution_plan_digest, run_plan, purpose,
                    status, revision, attempt, item_count, request_fingerprint,
                    idempotency_key_hash, created_by, created_at, updated_at
                )
                SELECT :id, r.project_id, r.dataset_id, r.id, :suiteId,
                       :parentRunId, :publicationId, :profileId,
                       :profileVersion, :planDigest, :runPlan, r.purpose,
                       'PREPARING', 1, :attempt, r.item_count,
                       :requestFingerprint, :idempotencyKeyHash,
                       :actor, :now, :now
                  FROM push_quality_dataset_revisions r
                 WHERE r.id = :revisionId AND r.project_id = :projectId
                   AND r.dataset_id = :datasetId
                ON CONFLICT (project_id, created_by, idempotency_key_hash)
                DO NOTHING
                RETURNING *
                """)
            .bind("id", command.id())
            .bind("publicationId", command.profilePublicationId())
            .bind("profileId", command.profileId())
            .bind("profileVersion", command.profileVersion())
            .bind("planDigest", command.executionPlanDigest())
            .bind("runPlan", json(command.runPlan()))
            .bind("attempt", command.attempt())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("actor", command.actor())
            .bind("now", timestamp(command.now()))
            .bind("revisionId", command.datasetRevisionId())
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId());
        insert = nullable(insert, "suiteId", command.suiteId(), UUID.class);
        insert = nullable(
            insert, "parentRunId", command.parentRunId(), UUID.class
        );
        Mono<TestRun> work = insert
            .map((row, ignored) -> run(row)).one()
            .flatMap(created -> cloneRunItems(created).thenReturn(created))
            .switchIfEmpty(findRunByIdempotency(command)
                .flatMap(existing -> existing.executionPlanDigest().equals(
                    command.executionPlanDigest()
                ) ? Mono.just(existing) : Mono.error(new IllegalStateException(
                    "PUSH_DATASET_TEST_RUN_IDEMPOTENCY_CONFLICT"
                )))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "PUSH_DATASET_TEST_RUN_IDEMPOTENCY_CONFLICT"
                ))));
        return work.as(transactions::transactional);
    }

    @Override
    public Mono<Void> createExactBinding(ExactEvaluatorBinding binding) {
        Mono<Void> work = database.sql("""
                INSERT INTO push_quality_dataset_test_run_bindings (
                    run_id, project_id, dataset_id, dataset_revision_id,
                    evaluator_code, evaluator_version_id,
                    evaluator_version_number, artifact_digest,
                    output_schema_digest, binding_fingerprint, created_at
                ) VALUES (
                    :runId, :projectId, :datasetId, :datasetRevisionId,
                    :evaluatorCode, :evaluatorVersionId,
                    :evaluatorVersionNumber, :artifactDigest,
                    :outputSchemaDigest, :bindingFingerprint, :createdAt
                )
                ON CONFLICT (run_id, evaluator_code) DO NOTHING
                """)
            .bind("runId", binding.runId())
            .bind("projectId", binding.projectId())
            .bind("datasetId", binding.datasetId())
            .bind("datasetRevisionId", binding.datasetRevisionId())
            .bind("evaluatorCode", binding.evaluatorCode())
            .bind("evaluatorVersionId", binding.evaluatorVersionId())
            .bind("evaluatorVersionNumber", binding.evaluatorVersionNumber())
            .bind("artifactDigest", binding.artifactDigest())
            .bind("outputSchemaDigest", binding.outputSchemaDigest())
            .bind("bindingFingerprint", binding.bindingFingerprint())
            .bind("createdAt", timestamp(binding.createdAt()))
            .fetch().rowsUpdated()
            .then(findExactBinding(binding.projectId(), binding.runId())
                .filter(existing -> sameExactBinding(binding, existing))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "PUSH_DATASET_EXACT_BINDING_IDEMPOTENCY_CONFLICT"
                )))
                .then());
        return work.as(transactions::transactional);
    }

    @Override
    public Mono<ExactEvaluatorBinding> findExactBinding(
        UUID projectId,
        UUID runId
    ) {
        return database.sql("""
                SELECT *
                  FROM push_quality_dataset_test_run_bindings
                 WHERE project_id = :projectId AND run_id = :runId
                 ORDER BY evaluator_code
                """)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .map((row, ignored) -> new ExactEvaluatorBinding(
                required(row, "run_id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "dataset_id", UUID.class),
                required(row, "dataset_revision_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "evaluator_version_id", UUID.class),
                required(row, "evaluator_version_number", Integer.class),
                required(row, "artifact_digest", String.class),
                required(row, "output_schema_digest", String.class),
                required(row, "binding_fingerprint", String.class),
                instant(row, "created_at")
            ))
            .one();
    }

    private static boolean sameExactBinding(
        ExactEvaluatorBinding expected,
        ExactEvaluatorBinding existing
    ) {
        return expected.runId().equals(existing.runId())
            && expected.projectId().equals(existing.projectId())
            && expected.datasetId().equals(existing.datasetId())
            && expected.datasetRevisionId().equals(existing.datasetRevisionId())
            && expected.evaluatorCode().equals(existing.evaluatorCode())
            && expected.evaluatorVersionId().equals(existing.evaluatorVersionId())
            && expected.evaluatorVersionNumber()
                == existing.evaluatorVersionNumber()
            && expected.artifactDigest().equals(existing.artifactDigest())
            && expected.outputSchemaDigest().equals(existing.outputSchemaDigest())
            && expected.bindingFingerprint().equals(existing.bindingFingerprint());
    }

    private Mono<Void> cloneRunItems(TestRun run) {
        return database.sql("""
                INSERT INTO push_quality_dataset_test_run_items (
                    run_id, revision_item_id, project_id, dataset_id,
                    dataset_revision_id, ordinal, item_snapshot, status
                )
                SELECT :runId, item.item_id, :projectId, :datasetId,
                       :revisionId, item.ordinal,
                       jsonb_build_object(
                           'itemId', item.item_id,
                           'name', item.item_name,
                           'input', item.input_snapshot,
                           'oracle', item.oracle_snapshot,
                           'labelStatus', item.label_status
                       ), 'QUEUED'
                  FROM push_quality_dataset_revision_items item
                 WHERE item.revision_id = :revisionId
                 ORDER BY item.ordinal
                """)
            .bind("runId", run.id())
            .bind("projectId", run.projectId())
            .bind("datasetId", run.datasetId())
            .bind("revisionId", run.datasetRevisionId())
            .fetch().rowsUpdated().filter(count -> count == run.itemCount())
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_TEST_RUN_SNAPSHOT_CONFLICT"
            ))).then();
    }

    private Mono<TestRun> findRunByIdempotency(CreateRunCommand command) {
        return database.sql(runSelect() + """
                 WHERE run.project_id = :projectId
                   AND run.created_by = :actor
                   AND run.idempotency_key_hash = :keyHash
                   AND run.request_fingerprint = :requestFingerprint
                """)
            .bind("projectId", command.projectId())
            .bind("actor", command.actor())
            .bind("keyHash", command.idempotencyKeyHash())
            .bind("requestFingerprint", command.requestFingerprint())
            .map((row, ignored) -> run(row)).one();
    }

    @Override
    public Mono<TestRun> findRun(UUID projectId, UUID runId) {
        return database.sql(runSelect() +
                " WHERE run.project_id = :projectId AND run.id = :runId")
            .bind("projectId", projectId).bind("runId", runId)
            .map((row, ignored) -> run(row)).one();
    }

    @Override
    public Flux<TestRun> listRuns(UUID projectId, UUID datasetId) {
        return database.sql(runSelect() + """
                 WHERE run.project_id = :projectId AND run.dataset_id = :datasetId
                 ORDER BY run.created_at DESC, run.id
                """)
            .bind("projectId", projectId).bind("datasetId", datasetId)
            .map((row, ignored) -> run(row)).all();
    }

    @Override
    public Mono<Map<String, Object>> loadRunPlan(UUID projectId, UUID runId) {
        return database.sql("""
                SELECT run_plan::text AS run_plan
                  FROM push_quality_dataset_test_runs
                 WHERE project_id = :projectId AND id = :runId
                """)
            .bind("projectId", projectId).bind("runId", runId)
            .map((row, ignored) -> read(
                required(row, "run_plan", String.class),
                new TypeReference<Map<String, Object>>() { }
            )).one();
    }

    @Override
    public Flux<TestRunItem> listRunItems(UUID projectId, UUID runId) {
        return database.sql("""
                SELECT item.revision_item_id, item.ordinal,
                       item.item_snapshot::text AS snapshot_json,
                       item.status, item.prediction::text AS prediction_json,
                       item.quality::text AS quality_json,
                       item.error_code, item.started_at, item.completed_at
                  FROM push_quality_dataset_test_run_items item
                  JOIN push_quality_dataset_test_runs run ON run.id = item.run_id
                 WHERE run.project_id = :projectId AND run.id = :runId
                 ORDER BY item.ordinal
                """)
            .bind("projectId", projectId).bind("runId", runId)
            .map((row, ignored) -> runItem(row)).all();
    }

    @Override
    public Mono<TestRun> attachOperationalRun(
        UUID projectId, UUID runId, long expectedRevision,
        UUID operationalRunId, Instant startedAt
    ) {
        return database.sql("""
                UPDATE push_quality_dataset_test_runs
                   SET operational_run_id = :operationalRunId,
                       status = 'RUNNING', revision = revision + 1,
                       started_at = :startedAt, updated_at = :startedAt
                 WHERE project_id = :projectId AND id = :runId
                   AND revision = :expectedRevision AND status = 'PREPARING'
                RETURNING *
                """)
            .bind("operationalRunId", operationalRunId)
            .bind("startedAt", timestamp(startedAt))
            .bind("projectId", projectId).bind("runId", runId)
            .bind("expectedRevision", expectedRevision)
            .map((row, ignored) -> run(row)).one();
    }

    @Override
    public Flux<TestRun> findActiveRuns(int limit) {
        return database.sql(runSelect() + """
                 WHERE run.status IN ('PREPARING', 'RUNNING')
                 ORDER BY run.updated_at, run.id LIMIT :limit
                """)
            .bind("limit", limit).map((row, ignored) -> run(row)).all();
    }

    @Override
    public Mono<OperationalRunSnapshot> loadOperationalRun(UUID runId) {
        return database.sql("""
                SELECT id, status, failure_code, total_rows, processed_rows,
                       completed_at
                  FROM push_evaluation_runs WHERE id = :runId
                """)
            .bind("runId", runId)
            .map((row, ignored) -> new OperationalRunSnapshot(
                required(row, "id", UUID.class),
                required(row, "status", String.class),
                row.get("failure_code", String.class),
                required(row, "total_rows", Integer.class),
                required(row, "processed_rows", Integer.class),
                nullableInstant(row.get("completed_at"))
            )).one();
    }

    @Override
    public Flux<OperationalItemResult> loadOperationalItems(UUID operationalRunId) {
        return database.sql("""
                SELECT item.ordinal, item.revision_item_id,
                       source.system_verdict, source.semantic_state,
                       evaluation.display_metrics_json -> 'evaluatorResults'
                           AS evaluator_results,
                       evaluation.failure_code, evaluation.completed_at
                  FROM push_quality_dataset_test_runs run
                  JOIN push_quality_dataset_test_run_items item ON item.run_id = run.id
             LEFT JOIN push_evaluation_rows source
                    ON source.run_id = run.operational_run_id
                   AND source.row_number = item.ordinal
             LEFT JOIN push_row_evaluations evaluation
                    ON evaluation.id = source.latest_row_evaluation_id
                 WHERE run.operational_run_id = :operationalRunId
                 ORDER BY item.ordinal
                """)
            .bind("operationalRunId", operationalRunId)
            .map((row, ignored) -> new OperationalItemResult(
                required(row, "ordinal", Integer.class),
                required(row, "revision_item_id", UUID.class),
                row.get("system_verdict", String.class),
                Optional.ofNullable(row.get("semantic_state", String.class))
                    .orElse("FAILED"),
                evaluatorOutputs(row.get("evaluator_results")),
                row.get("failure_code", String.class),
                nullableInstant(row.get("completed_at"))
            )).all();
    }

    @Override
    public Mono<TestRun> completeRun(CompleteRunCommand command) {
        Mono<TestRun> work = Flux.fromIterable(command.items())
            .concatMap(item -> updateRunItem(command.runId(), item)
                .filter(count -> count == 1)
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "PUSH_DATASET_TEST_RUN_ITEM_SNAPSHOT_CONFLICT"
                ))))
            .then(database.sql("""
                UPDATE push_quality_dataset_test_runs
                   SET status = :status, revision = revision + 1,
                       completed_item_count = :completedItems,
                       failed_item_count = :failedItems,
                       metrics = :metrics, failure_code = NULL,
                       completed_at = :completedAt, updated_at = :completedAt
                 WHERE project_id = :projectId AND id = :runId
                   AND revision = :expectedRevision AND status = 'RUNNING'
                RETURNING *
                """)
                .bind("status", command.status().name())
                .bind("completedItems", command.metrics().completedItems())
                .bind("failedItems", command.metrics().failedItems())
                .bind("metrics", json(command.metrics()))
                .bind("completedAt", timestamp(command.completedAt()))
                .bind("projectId", command.projectId())
                .bind("runId", command.runId())
                .bind("expectedRevision", command.expectedRevision())
                .map((row, ignored) -> run(row)).one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "PUSH_DATASET_TEST_RUN_COMPLETION_CONFLICT"
                ))));
        return work.as(transactions::transactional);
    }

    private Mono<Long> updateRunItem(UUID runId, CompletedItem item) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                UPDATE push_quality_dataset_test_run_items
                   SET status = :status, prediction = :prediction,
                       quality = :quality,
                       error_code = :errorCode,
                       started_at = COALESCE(started_at, :completedAt),
                       completed_at = :completedAt
                 WHERE run_id = :runId AND revision_item_id = :itemId
                   AND ordinal = :ordinal
                """)
            .bind("status", item.status().name())
            .bind("prediction", json(item.predictions()))
            .bind("quality", json(item.quality()))
            .bind("completedAt", timestamp(item.completedAt()))
            .bind("runId", runId).bind("itemId", item.itemId())
            .bind("ordinal", item.ordinal());
        statement = nullable(
            statement, "errorCode", item.errorCode(), String.class
        );
        return statement.fetch().rowsUpdated();
    }

    @Override
    public Mono<TestRun> failRun(
        UUID projectId, UUID runId, long expectedRevision,
        String failureCode, Instant completedAt
    ) {
        return database.sql("""
                UPDATE push_quality_dataset_test_runs
                   SET status = 'FAILED', revision = revision + 1,
                       failure_code = :failureCode,
                       completed_at = :completedAt, updated_at = :completedAt
                 WHERE project_id = :projectId AND id = :runId
                   AND revision = :expectedRevision
                   AND status IN ('PREPARING', 'RUNNING')
                RETURNING *
                """)
            .bind("failureCode", failureCode)
            .bind("completedAt", timestamp(completedAt))
            .bind("projectId", projectId).bind("runId", runId)
            .bind("expectedRevision", expectedRevision)
            .map((row, ignored) -> run(row)).one();
    }

    @Override
    public Mono<TestSuite> createSuite(CreateSuiteCommand command) {
        return database.sql("""
                INSERT INTO push_quality_dataset_test_suites (
                    id, project_id, name, status, revision,
                    request_fingerprint, idempotency_key_hash,
                    created_by, created_at, updated_at
                ) VALUES (
                    :id, :projectId, :name, 'PREPARING', 1,
                    :fingerprint, :keyHash, :actor, :now, :now
                )
                ON CONFLICT (project_id, created_by, idempotency_key_hash)
                DO NOTHING RETURNING *
                """)
            .bind("id", command.id()).bind("projectId", command.projectId())
            .bind("name", command.name()).bind("fingerprint", command.requestFingerprint())
            .bind("keyHash", command.idempotencyKeyHash()).bind("actor", command.actor())
            .bind("now", timestamp(command.now()))
            .map((row, ignored) -> suite(row, List.of())).one()
            .switchIfEmpty(findSuiteByIdempotency(command))
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_TEST_SUITE_IDEMPOTENCY_CONFLICT"
            )));
    }

    private Mono<TestSuite> findSuiteByIdempotency(CreateSuiteCommand command) {
        return database.sql("""
                SELECT * FROM push_quality_dataset_test_suites
                 WHERE project_id = :projectId AND created_by = :actor
                   AND idempotency_key_hash = :keyHash
                   AND request_fingerprint = :fingerprint
                """)
            .bind("projectId", command.projectId()).bind("actor", command.actor())
            .bind("keyHash", command.idempotencyKeyHash())
            .bind("fingerprint", command.requestFingerprint())
            .map((row, ignored) -> suite(row, List.of())).one();
    }

    @Override
    public Mono<TestSuite> findSuite(UUID projectId, UUID suiteId) {
        return Mono.zip(
            database.sql("""
                    SELECT * FROM push_quality_dataset_test_suites
                     WHERE project_id = :projectId AND id = :suiteId
                    """)
                .bind("projectId", projectId).bind("suiteId", suiteId)
                .map((row, ignored) -> suite(row, List.of())).one(),
            database.sql(runSelect() + """
                     WHERE run.project_id = :projectId AND run.suite_id = :suiteId
                     ORDER BY run.created_at, run.id
                    """)
                .bind("projectId", projectId).bind("suiteId", suiteId)
                .map((row, ignored) -> run(row)).all().collectList()
        ).map(parts -> new TestSuite(
            parts.getT1().id(), parts.getT1().projectId(), parts.getT1().name(),
            parts.getT1().status(), parts.getT1().revision(),
            parts.getT1().summary(), parts.getT1().failureCode(),
            parts.getT1().createdAt(), parts.getT1().updatedAt(),
            parts.getT1().completedAt(), parts.getT2()
        ));
    }

    @Override
    public Flux<TestSuite> findActiveSuites(int limit) {
        return database.sql("""
                SELECT * FROM push_quality_dataset_test_suites
                 WHERE status IN ('PREPARING', 'RUNNING')
                 ORDER BY updated_at, id LIMIT :limit
                """)
            .bind("limit", limit)
            .map((row, ignored) -> suite(row, List.of())).all();
    }

    @Override
    public Mono<TestSuite> refreshSuite(UUID projectId, UUID suiteId, Instant now) {
        return database.sql("""
                WITH counts AS (
                    SELECT count(*)::integer AS total,
                           count(*) FILTER (WHERE status = 'COMPLETED')::integer AS completed,
                           count(*) FILTER (WHERE status = 'FAILED')::integer AS failed,
                           count(*) FILTER (WHERE status = 'PARTIAL')::integer AS partial,
                           count(*) FILTER (WHERE status IN ('PREPARING','RUNNING'))::integer AS active
                      FROM push_quality_dataset_test_runs WHERE suite_id = :suiteId
                )
                UPDATE push_quality_dataset_test_suites suite
                   SET status = CASE
                         WHEN counts.total = 0 THEN 'PREPARING'
                         WHEN counts.active > 0 THEN 'RUNNING'
                         WHEN counts.failed = counts.total THEN 'FAILED'
                         WHEN counts.failed > 0 OR counts.partial > 0 THEN 'PARTIAL'
                         ELSE 'COMPLETED' END,
                       summary = jsonb_build_object(
                         'totalRuns', counts.total,
                         'completedRuns', counts.completed,
                         'failedRuns', counts.failed,
                         'partialRuns', counts.partial),
                       revision = suite.revision + 1, updated_at = :now,
                       completed_at = CASE WHEN counts.active = 0 AND counts.total > 0
                                           THEN :now ELSE NULL END
                  FROM counts
                 WHERE suite.project_id = :projectId AND suite.id = :suiteId
                RETURNING suite.*
                """)
            .bind("suiteId", suiteId).bind("projectId", projectId)
            .bind("now", timestamp(now))
            .map((row, ignored) -> suite(row, List.of())).one()
            .flatMap(updated -> findSuite(projectId, suiteId));
    }

    private DatasetRevision revision(Row row) {
        return new DatasetRevision(
            required(row, "id", UUID.class), required(row, "project_id", UUID.class),
            required(row, "dataset_id", UUID.class), required(row, "revision_number", Long.class),
            required(row, "dataset_revision", Long.class),
            DatasetPurpose.valueOf(required(row, "purpose", String.class)),
            required(row, "item_count", Integer.class),
            required(row, "content_sha256", String.class),
            ContaminationStatus.valueOf(required(
                row, "contamination_status", String.class
            )),
            row.get("contamination_reason_code", String.class),
            required(row, "created_by", String.class), instant(row, "created_at")
        );
    }

    private TestRun run(Row row) {
        String metrics = jsonText(row.get("metrics"));
        return new TestRun(
            required(row, "id", UUID.class), required(row, "project_id", UUID.class),
            required(row, "dataset_id", UUID.class), required(row, "dataset_revision_id", UUID.class),
            row.get("suite_id", UUID.class), row.get("parent_run_id", UUID.class),
            row.get("operational_run_id", UUID.class), required(row, "profile_publication_id", UUID.class),
            required(row, "profile_id", UUID.class), required(row, "profile_version", Long.class),
            required(row, "execution_plan_digest", String.class),
            DatasetPurpose.valueOf(required(row, "purpose", String.class)),
            RunStatus.valueOf(required(row, "status", String.class)),
            required(row, "revision", Long.class), required(row, "attempt", Integer.class),
            required(row, "item_count", Integer.class), required(row, "completed_item_count", Integer.class),
            required(row, "failed_item_count", Integer.class),
            metrics == null ? null : read(metrics, RunMetrics.class),
            row.get("failure_code", String.class), instant(row, "created_at"),
            nullableInstant(row.get("started_at")), instant(row, "updated_at"),
            nullableInstant(row.get("completed_at"))
        );
    }

    private TestRunItem runItem(Row row) {
        JsonNode snapshot = tree(required(row, "snapshot_json", String.class));
        String predictions = row.get("prediction_json", String.class);
        String quality = row.get("quality_json", String.class);
        return new TestRunItem(
            required(row, "revision_item_id", UUID.class),
            required(row, "ordinal", Integer.class), snapshot.path("name").asText(),
            mapper.convertValue(snapshot.path("input"), PushInput.class),
            ItemStatus.valueOf(required(row, "status", String.class)),
            predictions == null ? Map.of() : read(predictions, PREDICTIONS),
            quality == null ? Map.of() : read(quality, QUALITY),
            row.get("error_code", String.class), false,
            nullableInstant(row.get("started_at")), nullableInstant(row.get("completed_at"))
        );
    }

    private TestSuite suite(Row row, List<TestRun> runs) {
        String summary = jsonText(row.get("summary"));
        return new TestSuite(
            required(row, "id", UUID.class), required(row, "project_id", UUID.class),
            required(row, "name", String.class),
            SuiteStatus.valueOf(required(row, "status", String.class)),
            required(row, "revision", Long.class),
            summary == null ? null : read(summary, SuiteSummary.class),
            row.get("failure_code", String.class), instant(row, "created_at"),
            instant(row, "updated_at"), nullableInstant(row.get("completed_at")), runs
        );
    }

    private List<EvaluatorOutput> evaluatorOutputs(Object raw) {
        String json = jsonText(raw);
        if (json == null) return List.of();
        JsonNode values = tree(json);
        if (!values.isArray()) return List.of();
        List<EvaluatorOutput> outputs = new ArrayList<>();
        values.forEach(value -> {
            try {
                String status = value.path("status").asText("UNAVAILABLE");
                Double score = value.hasNonNull("rawScore")
                    ? value.get("rawScore").asDouble() : null;
                outputs.add(new EvaluatorOutput(
                    value.path("evaluatorCode").asText(),
                    UUID.fromString(value.path("evaluatorVersionId").asText()),
                    value.path("evaluatorVersion").asInt(), status,
                    value.hasNonNull("outcomeCode") ? value.get("outcomeCode").asText() : null,
                    score,
                    "COMPLETED".equals(status) || "ABSTAINED".equals(status)
                        ? null : value.path("safeSummaryCode").asText("EVALUATOR_FAILED"),
                    List.of()
                ));
            } catch (RuntimeException ignored) {
                // A malformed safe projection becomes an item failure upstream.
            }
        });
        return List.copyOf(outputs);
    }

    private static String runSelect() {
        return "SELECT run.* FROM push_quality_dataset_test_runs run";
    }

    private Json json(Object value) {
        try { return Json.of(mapper.writeValueAsString(value)); }
        catch (Exception error) { throw new IllegalStateException("Could not encode dataset run", error); }
    }

    private <T> T read(String value, Class<T> type) {
        try { return mapper.readValue(value, type); }
        catch (Exception error) { throw new IllegalStateException("Could not decode dataset run", error); }
    }

    private <T> T read(String value, TypeReference<T> type) {
        try { return mapper.readValue(value, type); }
        catch (Exception error) { throw new IllegalStateException("Could not decode dataset run", error); }
    }

    private JsonNode tree(String value) {
        try { return mapper.readTree(value); }
        catch (Exception error) { throw new IllegalStateException("Could not decode dataset run", error); }
    }

    private static String jsonText(Object value) {
        if (value == null) return null;
        return value instanceof Json json ? json.asString() : value.toString();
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

    private static <T> T required(Row row, String name, Class<T> type) {
        return Objects.requireNonNull(row.get(name, type), name);
    }

    private static Instant instant(Row row, String name) {
        return required(row, name, OffsetDateTime.class).toInstant();
    }

    private static Instant nullableInstant(Object value) {
        return value == null ? null : ((OffsetDateTime) value).toInstant();
    }

    private static OffsetDateTime timestamp(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }
}
