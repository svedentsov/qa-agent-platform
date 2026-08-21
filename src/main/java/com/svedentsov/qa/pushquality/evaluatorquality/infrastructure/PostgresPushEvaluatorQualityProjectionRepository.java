package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityProjectionPort;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricEstimateV2;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.DatabaseClient.GenericExecuteSpec;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL terminal-run outbox and immutable observation projector store. */
@Repository
public class PostgresPushEvaluatorQualityProjectionRepository
    implements PushEvaluatorQualityProjectionPort {

    private static final String COMPARISON_WORKER_ACTOR =
        "push-evaluator-quality-comparison-worker-v1";
    private static final int MAX_DELIVERY_ATTEMPTS = 20;

    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorQualityProjectionRepository(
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
    public Mono<ClaimedEvent> claimNext(
        String workerId,
        Instant now,
        Instant leaseExpiresAt
    ) {
        return database.sql("""
                WITH candidate AS MATERIALIZED (
                    SELECT event.id
                      FROM push_evaluator_quality_outbox event
                     WHERE event.aggregate_type = 'DATASET_TEST_RUN'
                       AND event.event_type = 'DATASET_TEST_RUN_TERMINAL'
                       AND event.attempts < :maxAttempts
                       AND (
                           event.status IN ('PENDING', 'FAILED')
                           AND event.available_at <= :now
                           OR event.status = 'CLAIMED'
                           AND event.lease_expires_at <= :now
                       )
                     ORDER BY event.available_at, event.created_at, event.id
                     FOR UPDATE OF event SKIP LOCKED
                     LIMIT 1
                ), updated AS (
                    UPDATE push_evaluator_quality_outbox event
                       SET status = 'CLAIMED',
                           lease_owner = :workerId,
                           lease_expires_at = :leaseExpiresAt,
                           fencing_token = event.fencing_token + 1,
                           attempts = event.attempts + 1,
                           last_error_code = NULL,
                           delivered_at = NULL,
                           updated_at = :now
                      FROM candidate
                     WHERE event.id = candidate.id
                    RETURNING event.*
                )
                SELECT * FROM updated
                """)
            .bind("maxAttempts", MAX_DELIVERY_ATTEMPTS)
            .bind("workerId", worker(workerId))
            .bind("now", at(now))
            .bind("leaseExpiresAt", at(leaseExpiresAt))
            .map((row, ignored) -> event(row))
            .one();
    }

    @Override
    public Mono<ProjectionContext> loadContext(ClaimedEvent event) {
        return database.sql("""
                SELECT run.status AS run_status,
                       run.created_by AS run_created_by,
                       run.project_id AS run_project_id,
                       run.dataset_id AS run_dataset_id,
                       run.dataset_revision_id AS run_revision_id,
                       run.profile_publication_id AS actual_publication_id,
                       run.execution_plan_digest,
                       run.completed_at,
                       slot.id AS slot_id,
                       slot.comparison_id,
                       slot.project_id,
                       slot.evaluator_code,
                       slot.source_type,
                       slot.side,
                       slot.dataset_id,
                       slot.dataset_revision_id,
                       slot.profile_publication_id AS requested_publication_id,
                       slot.evaluator_version_id,
                       slot.evaluator_version_number,
                       slot.artifact_digest,
                       evidence.population_fingerprint,
                       evidence.manifest_digest,
                       evidence.sampling_design_digest,
                       evidence.label_status,
                       evidence.labeled_count,
                       evidence.target_count,
                       evidence.remaining_count,
                       evidence.effective_sample_size,
                       batch.id AS annotation_batch_id,
                       policy.policy_json::TEXT AS policy_json,
                        EXISTS (
                            SELECT 1
                              FROM push_quality_dataset_test_run_bindings binding
                              JOIN push_evaluator_template_versions evaluator_version
                                ON evaluator_version.id = binding.evaluator_version_id
                               AND evaluator_version.evaluator_code = binding.evaluator_code
                               AND evaluator_version.version_number
                                   = binding.evaluator_version_number
                              JOIN push_evaluator_profile_publications base_publication
                                ON base_publication.id = slot.profile_publication_id
                               AND base_publication.project_id = slot.project_id
                              JOIN push_evaluator_profile_publications run_publication
                                ON run_publication.id = run.profile_publication_id
                               AND run_publication.project_id = run.project_id
                               AND run_publication.profile_id = base_publication.profile_id
                        CROSS JOIN LATERAL jsonb_array_elements(
                                   run_publication.evaluator_bindings_json
                               ) actual_binding
                             WHERE binding.run_id = run.id
                               AND binding.project_id = slot.project_id
                               AND binding.dataset_id = slot.dataset_id
                               AND binding.dataset_revision_id = slot.dataset_revision_id
                               AND binding.evaluator_code = slot.evaluator_code
                               AND binding.evaluator_version_id = slot.evaluator_version_id
                               AND binding.evaluator_version_number = slot.evaluator_version_number
                               AND evaluator_version.content_digest = slot.artifact_digest
                               AND (
                                   SELECT count(*)
                                     FROM jsonb_array_elements(
                                          base_publication.evaluator_bindings_json
                                     ) base_binding
                                    WHERE base_binding ->> 'evaluatorCode'
                                        = slot.evaluator_code
                               ) = 1
                               AND run.run_plan #>> '{request,profilePublicationId}'
                                   = base_publication.id::TEXT
                               AND run.run_plan ->> 'publicationId'
                                   = run_publication.id::TEXT
                               AND jsonb_array_length(
                                       run_publication.evaluator_bindings_json
                                   ) = 1
                               AND actual_binding ->> 'evaluatorCode'
                                   = slot.evaluator_code
                               AND (actual_binding ->> 'evaluatorVersionId')::UUID
                                   = slot.evaluator_version_id
                               AND (actual_binding ->> 'evaluatorVersion')::INTEGER
                                   = slot.evaluator_version_number
                               AND actual_binding ->> 'definitionDigest'
                                   = binding.artifact_digest
                        ) AS exact_binding
                  FROM push_evaluator_quality_outbox event
                  JOIN push_quality_dataset_test_runs run
                    ON run.id = event.aggregate_id
              LEFT JOIN push_evaluator_quality_comparison_run_slots slot
                     ON slot.test_run_id = run.id
                    AND slot.project_id = run.project_id
                    AND slot.status = 'COMPLETED'
             LEFT JOIN push_evaluator_quality_comparisons comparison
                    ON comparison.id = slot.comparison_id
                   AND comparison.project_id = slot.project_id
                   AND comparison.evaluator_code = slot.evaluator_code
             LEFT JOIN push_evaluator_quality_comparison_evidence_refs evidence
                    ON evidence.comparison_id = slot.comparison_id
                   AND evidence.project_id = slot.project_id
                   AND evidence.evaluator_code = slot.evaluator_code
                   AND evidence.source_type = slot.source_type
             LEFT JOIN push_evaluator_quality_policy_versions policy
                    ON policy.id = comparison.policy_version_id
                   AND policy.project_id = comparison.project_id
                   AND policy.evaluator_code = comparison.evaluator_code
             LEFT JOIN LATERAL (
                    SELECT candidate.id
                      FROM push_quality_annotation_batches candidate
                     WHERE candidate.project_id = slot.project_id
                       AND candidate.evaluator_code = slot.evaluator_code
                       AND candidate.published_revision_id = slot.dataset_revision_id
                       AND candidate.status = 'PUBLISHED'
                     ORDER BY candidate.updated_at DESC, candidate.id DESC
                     LIMIT 1
                ) batch ON slot.source_type = 'PRODUCTION'
                 WHERE event.id = :eventId
                   AND event.aggregate_id = :runId
                   AND event.aggregate_revision = :runRevision
                   AND event.status = 'CLAIMED'
                   AND event.fencing_token = :fencingToken
                   AND event.lease_owner = :leaseOwner
                """)
            .bind("eventId", event.id())
            .bind("runId", event.runId())
            .bind("runRevision", event.runRevision())
            .bind("fencingToken", event.fencingToken())
            .bind("leaseOwner", event.leaseOwner())
            .map((row, ignored) -> context(event, row))
            .one();
    }

    @Override
    public Flux<RawItem> loadItems(ProjectionContext context) {
        if (!context.comparisonRun() || context.slotId() == null) {
            return Flux.empty();
        }
        return database.sql("""
                SELECT revision_item.item_id AS revision_item_id,
                       revision_item.ordinal,
                       COALESCE(item.status, 'MISSING') AS status,
                       COALESCE(
                           item.item_snapshot,
                           revision_item.input_snapshot
                       )::TEXT AS item_snapshot,
                       revision_item.oracle_snapshot::TEXT AS oracle_snapshot,
                       item.prediction::TEXT AS prediction,
                       item.error_code,
                       COALESCE(unit.stratum, 'ALL') AS stratum,
                       COALESCE(unit.cluster_id, revision_item.item_id::TEXT)
                           AS cluster_id,
                       CASE
                           WHEN :sourceType = 'PRODUCTION'
                               THEN unit.inclusion_probability
                           ELSE 1::NUMERIC
                       END AS inclusion_probability
                  FROM push_quality_dataset_revision_items revision_item
             LEFT JOIN push_quality_dataset_test_run_items item
                    ON item.run_id = :runId
                   AND item.revision_item_id = revision_item.item_id
             LEFT JOIN push_quality_annotation_units unit
                    ON unit.batch_id = :annotationBatchId
                   AND unit.project_id = :projectId
                   AND unit.evaluator_code = :evaluatorCode
                   AND unit.id = revision_item.item_id
                 WHERE revision_item.revision_id = :datasetRevisionId
                 ORDER BY revision_item.ordinal, revision_item.item_id
                """)
            .bind("sourceType", context.source().name())
            .bind("datasetRevisionId", context.datasetRevisionId())
            .bind("projectId", context.projectId())
            .bind("evaluatorCode", context.evaluatorCode())
            .bind("runId", context.event().runId())
            .bind("annotationBatchId",
                context.annotationBatchId() == null
                    ? new UUID(0, 0) : context.annotationBatchId())
            .map((row, ignored) -> new RawItem(
                required(row, "revision_item_id", UUID.class),
                required(row, "ordinal", Integer.class),
                required(row, "status", String.class),
                tree(required(row, "item_snapshot", String.class)),
                tree(required(row, "oracle_snapshot", String.class)),
                nullableTree(row.get("prediction", String.class)),
                row.get("error_code", String.class),
                required(row, "stratum", String.class),
                required(row, "cluster_id", String.class),
                decimal(row, "inclusion_probability") == null
                    ? null
                    : decimal(row, "inclusion_probability").doubleValue()
            ))
            .all();
    }

    @Override
    public Flux<UsageAttempt> loadUsage(ProjectionContext context) {
        if (!context.comparisonRun() || context.slotId() == null) {
            return Flux.empty();
        }
        return database.sql("""
                SELECT attempt.id AS attempt_id,
                       member.evaluator_version_id,
                       COALESCE(
                           attribution.attribution_status,
                           'UNAVAILABLE'
                       ) AS attribution_status,
                       member.allocation_method,
                       member.allocation_fraction,
                       CASE WHEN exchange.token_usage_confirmed
                           THEN exchange.input_tokens
                           ELSE attempt.input_tokens
                       END AS input_tokens,
                       CASE WHEN exchange.token_usage_confirmed
                           THEN exchange.output_tokens
                           ELSE attempt.output_tokens
                       END AS output_tokens,
                       attempt.latency_millis,
                       attribution.provider,
                       attribution.model,
                       btrim(attribution.currency) AS currency,
                       attribution.attempt_id IS NOT NULL
                            AND exchange.attempt_id IS NOT NULL
                            AND exchange.provider_name = attribution.provider
                            AND exchange.model_name = attribution.model
                            AND exchange.token_usage_confirmed
                            AS model_verified,
                       attribution.rate_card_version_id,
                       attribution.attempt_id IS NOT NULL
                            AND (
                                attribution.rate_card_version_id IS NULL
                                OR card.id IS NOT NULL
                            ) AS rate_card_verified,
                       card.input_token_rate,
                       card.output_token_rate,
                       attempt.started_at
                  FROM push_quality_dataset_test_runs dataset_run
                  JOIN push_semantic_stage_attempts attempt
                    ON attempt.project_id = dataset_run.project_id
                   AND attempt.run_id = dataset_run.operational_run_id
                  JOIN push_evaluator_quality_attempt_members member
                    ON member.project_id = attempt.project_id
                   AND member.run_id = attempt.run_id
                   AND member.attempt_id = attempt.id
                   AND member.evaluator_version_id = :evaluatorVersionId
             LEFT JOIN push_evaluator_quality_attempt_attributions attribution
                    ON attribution.project_id = member.project_id
                   AND attribution.run_id = member.run_id
                   AND attribution.attempt_id = member.attempt_id
                   AND attribution.evaluator_version_id
                       = member.evaluator_version_id
                  JOIN push_evaluator_template_versions evaluator_version
                    ON evaluator_version.id = member.evaluator_version_id
                   AND evaluator_version.evaluator_code = :evaluatorCode
             LEFT JOIN push_semantic_llm_exchanges exchange
                    ON exchange.attempt_id = attempt.id
                   AND exchange.project_id = attempt.project_id
                   AND exchange.run_id = attempt.run_id
             LEFT JOIN push_evaluator_quality_rate_card_versions card
                    ON card.id = attribution.rate_card_version_id
                   AND card.provider = attribution.provider
                   AND card.model = attribution.model
                   AND card.currency = attribution.currency
                   AND card.effective_from <= attempt.started_at
                   AND (
                       card.effective_until IS NULL
                       OR card.effective_until > attempt.started_at
                   )
                 WHERE dataset_run.id = :runId
                   AND dataset_run.project_id = :projectId
                   AND attempt.semantic_task_type
                       = 'CONFIGURABLE_EVALUATOR_EXECUTE'
                 ORDER BY attempt.started_at, attempt.id
                """)
            .bind("runId", context.event().runId())
            .bind("projectId", context.projectId())
            .bind("evaluatorCode", context.evaluatorCode())
            .bind("evaluatorVersionId", context.evaluatorVersionId())
            .map((row, ignored) -> new UsageAttempt(
                required(row, "attempt_id", UUID.class),
                required(row, "evaluator_version_id", UUID.class),
                CostAttributionStatus.valueOf(required(
                    row, "attribution_status", String.class
                )),
                row.get("allocation_method", String.class),
                decimal(row, "allocation_fraction"),
                required(row, "input_tokens", Integer.class),
                required(row, "output_tokens", Integer.class),
                required(row, "latency_millis", Long.class),
                 row.get("provider", String.class),
                 row.get("model", String.class),
                 row.get("currency", String.class),
                required(row, "model_verified", Boolean.class),
                row.get("rate_card_version_id", UUID.class),
                required(row, "rate_card_verified", Boolean.class),
                decimal(row, "input_token_rate"),
                decimal(row, "output_token_rate"),
                instant(row, "started_at")
            ))
            .all();
    }

    @Override
    public Flux<ReviewerVote> loadReviewerVotes(ProjectionContext context) {
        if (context.source() != EvidenceSource.PRODUCTION
            || context.annotationBatchId() == null) {
            return Flux.empty();
        }
        return database.sql("""
                SELECT latest.unit_id, latest.reviewer_role, latest.label
                  FROM (
                      SELECT DISTINCT ON (vote.assignment_id)
                             vote.assignment_id, vote.unit_id,
                             vote.reviewer_role, vote.label,
                             vote.vote_revision
                        FROM push_quality_annotation_votes vote
                       WHERE vote.batch_id = :batchId
                         AND vote.project_id = :projectId
                         AND vote.evaluator_code = :evaluatorCode
                         AND vote.reviewer_role IN ('REVIEWER_A', 'REVIEWER_B')
                       ORDER BY vote.assignment_id, vote.vote_revision DESC,
                                vote.id DESC
                  ) latest
                 ORDER BY latest.unit_id, latest.reviewer_role
                """)
            .bind("batchId", context.annotationBatchId())
            .bind("projectId", context.projectId())
            .bind("evaluatorCode", context.evaluatorCode())
            .map((row, ignored) -> new ReviewerVote(
                required(row, "unit_id", UUID.class),
                required(row, "reviewer_role", String.class),
                required(row, "label", String.class)
            ))
            .all();
    }

    @Override
    public Mono<UUID> storeAndDeliver(
        ObservationProjection projection,
        String workerId,
        Instant now
    ) {
        return insertObservation(projection)
            .then(findMatchingObservation(projection))
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "EVALUATOR_QUALITY_OBSERVATION_REPLAY_CONFLICT"
            )))
            .flatMap(observationId -> Flux.fromIterable(projection.metrics())
                .concatMap(metric -> insertMetric(
                    projection, observationId, metric
                ))
                .thenMany(Flux.fromIterable(projection.usageFacts())
                    .concatMap(usage -> insertUsage(
                        projection, observationId, usage
                    )))
                .then(verifyFactCounts(projection, observationId))
                .then(deliver(
                    projection.context().event(), workerId, now
                ))
                .thenReturn(observationId))
            .as(transactions::transactional);
    }

    @Override
    public Mono<Void> deliverIgnored(
        ClaimedEvent event,
        String workerId,
        Instant now
    ) {
        return deliver(event, workerId, now).as(transactions::transactional);
    }

    @Override
    public Mono<Void> fail(
        ClaimedEvent event,
        String workerId,
        String failureCode,
        Instant now,
        Instant retryAt
    ) {
        return database.sql("""
                UPDATE push_evaluator_quality_outbox
                   SET status = 'FAILED',
                       lease_owner = NULL,
                       lease_expires_at = NULL,
                       last_error_code = :failureCode,
                       delivered_at = NULL,
                       available_at = :retryAt,
                       updated_at = :now
                 WHERE id = :eventId
                   AND status = 'CLAIMED'
                   AND fencing_token = :fencingToken
                   AND lease_owner = :workerId
                """)
            .bind("failureCode", safeFailure(failureCode))
            .bind("retryAt", at(retryAt))
            .bind("now", at(now))
            .bind("eventId", event.id())
            .bind("fencingToken", event.fencingToken())
            .bind("workerId", worker(workerId))
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "EVALUATOR_QUALITY_OUTBOX_FENCE_LOST"
            )))
            .then();
    }

    private Mono<Void> insertObservation(ObservationProjection value) {
        ProjectionContext context = value.context();
        GenericExecuteSpec sql = database.sql("""
                INSERT INTO push_evaluator_quality_observations (
                    id, project_id, evaluator_code, evaluator_version_id,
                    evaluator_version_number, artifact_digest, source_type,
                    dataset_id, dataset_revision_id, test_run_id,
                    annotation_batch_id, derived_revision, status,
                    manifest_digest, population_fingerprint,
                    slice_fingerprint, config_fingerprint, evidence_digest,
                    technical_status, eligible_rows, evaluated_rows,
                    decided_rows, missing_rows, error_rows, abstained_rows,
                    projector_version, calculator_version,
                    statistical_method_version, rng_algorithm_version,
                    created_at
                ) VALUES (
                    :id, :projectId, :evaluatorCode, :evaluatorVersionId,
                    :evaluatorVersionNumber, :artifactDigest, :sourceType,
                    :datasetId, :datasetRevisionId, :runId,
                    :annotationBatchId, 1, 'READY',
                    :manifestDigest, :populationFingerprint,
                    :sliceFingerprint, :configFingerprint, :evidenceDigest,
                    :technicalStatus, :eligibleRows, :evaluatedRows,
                    :decidedRows, :missingRows, :errorRows, :abstainedRows,
                    :projectorVersion, :calculatorVersion,
                    :statisticalMethodVersion, :rngAlgorithmVersion,
                    :createdAt
                ) ON CONFLICT DO NOTHING
                """)
            .bind("id", value.id())
            .bind("projectId", context.projectId())
            .bind("evaluatorCode", context.evaluatorCode())
            .bind("evaluatorVersionId", context.evaluatorVersionId())
            .bind("evaluatorVersionNumber", context.evaluatorVersionNumber())
            .bind("artifactDigest", context.artifactDigest())
            .bind("sourceType", context.source().name())
            .bind("datasetId", context.datasetId())
            .bind("datasetRevisionId", context.datasetRevisionId())
            .bind("runId", context.event().runId())
            .bind("manifestDigest", context.manifestDigest())
            .bind("populationFingerprint", context.populationFingerprint())
            .bind("sliceFingerprint", value.sliceFingerprint())
            .bind("configFingerprint", value.configFingerprint())
            .bind("evidenceDigest", value.evidenceDigest())
            .bind("technicalStatus", value.technicalStatus())
            .bind("eligibleRows", value.eligibleRows())
            .bind("evaluatedRows", value.evaluatedRows())
            .bind("decidedRows", value.decidedRows())
            .bind("missingRows", value.missingRows())
            .bind("errorRows", value.errorRows())
            .bind("abstainedRows", value.abstainedRows())
            .bind("projectorVersion", value.projectorVersion())
            .bind("calculatorVersion", value.calculatorVersion())
            .bind("statisticalMethodVersion", value.statisticalMethodVersion())
            .bind("rngAlgorithmVersion", value.rngAlgorithmVersion())
            .bind("createdAt", at(value.createdAt()));
        sql = context.annotationBatchId() == null
            ? sql.bindNull("annotationBatchId", UUID.class)
            : sql.bind("annotationBatchId", context.annotationBatchId());
        return sql.fetch().rowsUpdated().then();
    }

    private Mono<UUID> findMatchingObservation(ObservationProjection value) {
        ProjectionContext context = value.context();
        return database.sql("""
                SELECT id
                  FROM push_evaluator_quality_observations
                 WHERE test_run_id = :runId
                   AND evaluator_version_id = :evaluatorVersionId
                   AND projector_version = :projectorVersion
                   AND calculator_version = :calculatorVersion
                   AND derived_revision = 1
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND source_type = :sourceType
                   AND dataset_revision_id = :datasetRevisionId
                   AND artifact_digest = :artifactDigest
                   AND evidence_digest = :evidenceDigest
                   AND config_fingerprint = :configFingerprint
                   AND population_fingerprint = :populationFingerprint
                   AND eligible_rows = :eligibleRows
                   AND evaluated_rows = :evaluatedRows
                   AND decided_rows = :decidedRows
                   AND missing_rows = :missingRows
                   AND error_rows = :errorRows
                   AND abstained_rows = :abstainedRows
                """)
            .bind("runId", context.event().runId())
            .bind("evaluatorVersionId", context.evaluatorVersionId())
            .bind("projectorVersion", value.projectorVersion())
            .bind("calculatorVersion", value.calculatorVersion())
            .bind("projectId", context.projectId())
            .bind("evaluatorCode", context.evaluatorCode())
            .bind("sourceType", context.source().name())
            .bind("datasetRevisionId", context.datasetRevisionId())
            .bind("artifactDigest", context.artifactDigest())
            .bind("evidenceDigest", value.evidenceDigest())
            .bind("configFingerprint", value.configFingerprint())
            .bind("populationFingerprint", context.populationFingerprint())
            .bind("eligibleRows", value.eligibleRows())
            .bind("evaluatedRows", value.evaluatedRows())
            .bind("decidedRows", value.decidedRows())
            .bind("missingRows", value.missingRows())
            .bind("errorRows", value.errorRows())
            .bind("abstainedRows", value.abstainedRows())
            .map((row, ignored) -> required(row, "id", UUID.class))
            .one();
    }

    private Mono<Void> insertMetric(
        ObservationProjection projection,
        UUID observationId,
        MetricEstimateV2 metric
    ) {
        UUID id = UUID.nameUUIDFromBytes((
            "push-evaluator-quality-metric-v1:" + observationId + ":ALL:"
                + metric.metric().name()
        ).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        GenericExecuteSpec sql = database.sql("""
                INSERT INTO push_evaluator_quality_metric_facts (
                    id, observation_id, project_id, evaluator_code,
                    slice_key, metric_code, direction, status,
                    metric_value, numerator, denominator, sample_size,
                    effective_sample_size, confidence_level,
                    ci_lower, ci_upper, ci_method, weighted,
                    weight_method, variance_method, sampling_design_digest,
                    reason_code, unit, created_at
                ) VALUES (
                    :id, :observationId, :projectId, :evaluatorCode,
                    'ALL', :metricCode, :direction, :status,
                    :metricValue, :numerator, :denominator, :sampleSize,
                    :effectiveSampleSize, :confidenceLevel,
                    :ciLower, :ciUpper, :ciMethod, :weighted,
                    :weightMethod, :varianceMethod, :samplingDesignDigest,
                    :reasonCode, :unit, :createdAt
                ) ON CONFLICT DO NOTHING
                """)
            .bind("id", id)
            .bind("observationId", observationId)
            .bind("projectId", projection.context().projectId())
            .bind("evaluatorCode", projection.context().evaluatorCode())
            .bind("metricCode", metric.metric().name())
            .bind("direction", metric.direction().name())
            .bind("status", metric.status().name())
            .bind("sampleSize", metric.sampleSize())
            .bind("confidenceLevel", BigDecimal.valueOf(metric.confidenceLevel()))
            .bind("ciMethod", metric.confidenceInterval().method())
            .bind("weighted", metric.weighted())
            .bind("unit", metricUnit(metric))
            .bind("createdAt", at(projection.createdAt()));
        sql = nullableDecimal(sql, "metricValue", metric.value());
        sql = nullableDecimal(sql, "numerator", metric.numerator());
        sql = nullableDecimal(sql, "denominator", metric.denominator());
        sql = nullableDecimal(
            sql, "effectiveSampleSize", metric.effectiveSampleSize()
        );
        sql = nullableDecimal(
            sql, "ciLower", metric.confidenceInterval().lower()
        );
        sql = nullableDecimal(
            sql, "ciUpper", metric.confidenceInterval().upper()
        );
        sql = nullableText(sql, "weightMethod", metric.weightMethod());
        sql = nullableText(sql, "varianceMethod", metric.varianceMethod());
        sql = nullableText(
            sql, "samplingDesignDigest", metric.samplingDesignDigest()
        );
        sql = nullableText(sql, "reasonCode", metric.reasonCode());
        return sql.fetch().rowsUpdated().then();
    }

    private Mono<Void> insertUsage(
        ObservationProjection projection,
        UUID observationId,
        UsageFact usage
    ) {
        GenericExecuteSpec sql = database.sql("""
                INSERT INTO push_evaluator_quality_usage_facts (
                    id, attempt_id, observation_id, project_id,
                    evaluator_code, evaluator_version_id,
                    rate_card_version_id, attribution_status,
                    allocation_method, allocation_fraction,
                    input_tokens, output_tokens, cached_tokens,
                    reasoning_tokens, latency_ms, attributed_cost,
                    provider, model, currency, created_at
                ) VALUES (
                    :id, :attemptId, :observationId, :projectId,
                    :evaluatorCode, :evaluatorVersionId,
                    :rateCardVersionId, :attributionStatus,
                    :allocationMethod, :allocationFraction,
                    :inputTokens, :outputTokens, :cachedTokens,
                    :reasoningTokens, :latencyMs, :attributedCost,
                    :provider, :model, :currency, :createdAt
                ) ON CONFLICT DO NOTHING
                """)
            .bind("id", usage.id())
            .bind("attemptId", usage.attemptId())
            .bind("observationId", observationId)
            .bind("projectId", projection.context().projectId())
            .bind("evaluatorCode", projection.context().evaluatorCode())
            .bind("evaluatorVersionId",
                projection.context().evaluatorVersionId())
            .bind("attributionStatus", usage.attributionStatus().name())
            .bind("createdAt", at(projection.createdAt()));
        sql = nullableUuid(sql, "rateCardVersionId", usage.rateCardVersionId());
        sql = nullableText(sql, "allocationMethod", usage.allocationMethod());
        sql = nullableBigDecimal(
            sql, "allocationFraction", usage.allocationFraction()
        );
        sql = nullableLong(sql, "inputTokens", usage.inputTokens());
        sql = nullableLong(sql, "outputTokens", usage.outputTokens());
        sql = nullableLong(sql, "cachedTokens", usage.cachedTokens());
        sql = nullableLong(sql, "reasoningTokens", usage.reasoningTokens());
        sql = nullableLong(sql, "latencyMs", usage.latencyMs());
        sql = nullableBigDecimal(
            sql, "attributedCost", usage.attributedCost()
        );
        sql = nullableText(sql, "provider", usage.provider());
        sql = nullableText(sql, "model", usage.model());
        sql = nullableText(sql, "currency", usage.currency());
        return sql.fetch().rowsUpdated().then();
    }

    private Mono<Void> verifyFactCounts(
        ObservationProjection projection,
        UUID observationId
    ) {
        return Mono.zip(
                database.sql("""
                        SELECT count(*)::INTEGER AS fact_count
                          FROM push_evaluator_quality_metric_facts
                         WHERE observation_id = :observationId
                        """)
                    .bind("observationId", observationId)
                    .map((row, ignored) -> required(
                        row, "fact_count", Integer.class
                    )).one(),
                database.sql("""
                        SELECT count(*)::INTEGER AS fact_count
                          FROM push_evaluator_quality_usage_facts
                         WHERE observation_id = :observationId
                        """)
                    .bind("observationId", observationId)
                    .map((row, ignored) -> required(
                        row, "fact_count", Integer.class
                    )).one()
            )
            .filter(counts -> counts.getT1() == projection.metrics().size()
                && counts.getT2() == projection.usageFacts().size())
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "EVALUATOR_QUALITY_FACT_REPLAY_CONFLICT"
            )))
            .then();
    }

    private Mono<Void> deliver(
        ClaimedEvent event,
        String workerId,
        Instant now
    ) {
        return database.sql("""
                UPDATE push_evaluator_quality_outbox
                   SET status = 'DELIVERED',
                       lease_owner = NULL,
                       lease_expires_at = NULL,
                       last_error_code = NULL,
                       delivered_at = :now,
                       updated_at = :now
                 WHERE id = :eventId
                   AND status = 'CLAIMED'
                   AND fencing_token = :fencingToken
                   AND lease_owner = :workerId
                """)
            .bind("now", at(now))
            .bind("eventId", event.id())
            .bind("fencingToken", event.fencingToken())
            .bind("workerId", worker(workerId))
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "EVALUATOR_QUALITY_OUTBOX_FENCE_LOST"
            )))
            .then();
    }

    private ProjectionContext context(ClaimedEvent event, Row row) {
        UUID slotId = row.get("slot_id", UUID.class);
        boolean comparisonRun = slotId != null
            || COMPARISON_WORKER_ACTOR.equals(row.get(
                "run_created_by", String.class
            ));
        String source = row.get("source_type", String.class);
        String side = row.get("side", String.class);
        String policy = row.get("policy_json", String.class);
        BigDecimal effective = decimal(row, "effective_sample_size");
        return new ProjectionContext(
            event,
            required(row, "run_status", String.class),
            required(row, "run_created_by", String.class),
            comparisonRun,
            Boolean.TRUE.equals(row.get("exact_binding", Boolean.class)),
            row.get("comparison_id", UUID.class),
            slotId,
            slotId == null
                ? required(row, "run_project_id", UUID.class)
                : required(row, "project_id", UUID.class),
            row.get("evaluator_code", String.class),
            source == null ? null : EvidenceSource.valueOf(source),
            side == null ? null : ComparisonSide.valueOf(side),
            slotId == null
                ? required(row, "run_dataset_id", UUID.class)
                : required(row, "dataset_id", UUID.class),
            slotId == null
                ? required(row, "run_revision_id", UUID.class)
                : required(row, "dataset_revision_id", UUID.class),
            row.get("requested_publication_id", UUID.class),
            required(row, "actual_publication_id", UUID.class),
            required(row, "execution_plan_digest", String.class),
            row.get("evaluator_version_id", UUID.class),
            optionalInt(row, "evaluator_version_number"),
            row.get("artifact_digest", String.class),
            row.get("population_fingerprint", String.class),
            row.get("manifest_digest", String.class),
            row.get("sampling_design_digest", String.class),
            row.get("label_status", String.class),
            optionalInt(row, "labeled_count"),
            optionalInt(row, "target_count"),
            optionalInt(row, "remaining_count"),
            effective == null ? null : effective.doubleValue(),
            row.get("annotation_batch_id", UUID.class),
            policy == null ? null : tree(policy),
            nullableInstant(row, "completed_at")
        );
    }

    private static ClaimedEvent event(Row row) {
        return new ClaimedEvent(
            required(row, "id", UUID.class),
            required(row, "aggregate_id", UUID.class),
            required(row, "aggregate_revision", Long.class),
            required(row, "event_fingerprint", String.class),
            required(row, "fencing_token", Long.class),
            required(row, "attempts", Integer.class),
            required(row, "lease_owner", String.class),
            instant(row, "lease_expires_at")
        );
    }

    private JsonNode tree(String value) {
        try {
            return mapper.readTree(value);
        } catch (Exception error) {
            throw new IllegalStateException("Invalid evaluator quality JSON", error);
        }
    }

    private JsonNode nullableTree(String value) {
        return value == null ? null : tree(value);
    }

    private static String metricUnit(MetricEstimateV2 metric) {
        return switch (metric.metric()) {
            case TRUE_POSITIVES, FALSE_POSITIVES, TRUE_NEGATIVES,
                 FALSE_NEGATIVES, ABSTAINED -> "ROWS";
            case LATENCY_P50_MS, LATENCY_P95_MS, LATENCY_P99_MS,
                 LATENCY_TOTAL_MS -> "MILLISECONDS";
            case INPUT_TOKENS, OUTPUT_TOKENS, CACHED_TOKENS,
                 REASONING_TOKENS, TOTAL_TOKENS -> "TOKENS";
            case COST -> "CURRENCY";
            default -> "RATIO";
        };
    }

    private static String worker(String value) {
        String worker = Objects.requireNonNull(value, "workerId").trim();
        if (worker.isEmpty() || worker.length() > 255) {
            throw new IllegalArgumentException("invalid workerId");
        }
        return worker;
    }

    private static String safeFailure(String value) {
        String code = value == null ? "OBSERVATION_PROJECTION_FAILED"
            : value.trim();
        return code.matches("[A-Z][A-Z0-9_]{1,119}")
            ? code : "OBSERVATION_PROJECTION_FAILED";
    }

    private static GenericExecuteSpec nullableDecimal(
        GenericExecuteSpec sql,
        String name,
        Double value
    ) {
        return value == null
            ? sql.bindNull(name, BigDecimal.class)
            : sql.bind(name, BigDecimal.valueOf(value));
    }

    private static GenericExecuteSpec nullableBigDecimal(
        GenericExecuteSpec sql,
        String name,
        BigDecimal value
    ) {
        return value == null
            ? sql.bindNull(name, BigDecimal.class)
            : sql.bind(name, value);
    }

    private static GenericExecuteSpec nullableText(
        GenericExecuteSpec sql,
        String name,
        String value
    ) {
        return value == null
            ? sql.bindNull(name, String.class)
            : sql.bind(name, value);
    }

    private static GenericExecuteSpec nullableUuid(
        GenericExecuteSpec sql,
        String name,
        UUID value
    ) {
        return value == null
            ? sql.bindNull(name, UUID.class)
            : sql.bind(name, value);
    }

    private static GenericExecuteSpec nullableLong(
        GenericExecuteSpec sql,
        String name,
        Long value
    ) {
        return value == null
            ? sql.bindNull(name, Long.class)
            : sql.bind(name, value);
    }

    private static BigDecimal decimal(Row row, String column) {
        return row.get(column, BigDecimal.class);
    }

    private static int optionalInt(Row row, String column) {
        Integer value = row.get(column, Integer.class);
        return value == null ? 0 : value;
    }

    private static OffsetDateTime at(Instant value) {
        return Objects.requireNonNull(value, "instant").atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(Row row, String column) {
        return required(row, column, OffsetDateTime.class).toInstant();
    }

    private static Instant nullableInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }
}
