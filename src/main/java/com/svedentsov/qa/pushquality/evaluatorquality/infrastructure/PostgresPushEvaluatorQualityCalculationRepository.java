package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityCalculationPort;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonPurpose;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ConfidenceInterval;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricDirection;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricEstimateV2;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricStatus;
import io.r2dbc.postgresql.codec.Json;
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
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL adapter for deterministic, atomic comparison calculation. */
@Repository
public class PostgresPushEvaluatorQualityCalculationRepository
    implements PushEvaluatorQualityCalculationPort {

    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    private final ObjectMapper mapper;

    public PostgresPushEvaluatorQualityCalculationRepository(
        DatabaseClient database,
        ReactiveTransactionManager transactionManager,
        ObjectMapper mapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    public Mono<CalculationHeader> findNextReady(
        String projectorVersion,
        String calculatorVersion
    ) {
        return database.sql("""
                SELECT comparison.id, comparison.project_id,
                       comparison.evaluator_code, comparison.purpose,
                       comparison.comparison_type,
                       comparison.baseline_version_id,
                       comparison.baseline_artifact_digest,
                       comparison.candidate_version_id,
                       comparison.candidate_artifact_digest,
                       comparison.policy_version_id,
                       policy.version_number AS policy_version_number,
                       policy.content_hash AS policy_content_hash,
                       policy.policy_json::TEXT AS policy_json,
                       comparison.aggregate_revision,
                       comparison.request_fingerprint
                  FROM push_evaluator_quality_comparisons comparison
                  JOIN push_evaluator_quality_policy_versions policy
                    ON policy.id = comparison.policy_version_id
                   AND policy.project_id = comparison.project_id
                   AND policy.evaluator_code = comparison.evaluator_code
                 WHERE comparison.status = 'OBSERVATIONS_PROJECTING'
                   AND policy.status = 'PUBLISHED'
                   AND 2 = (
                       SELECT count(*)
                         FROM push_evaluator_quality_comparison_evidence_refs evidence
                        WHERE evidence.comparison_id = comparison.id
                   )
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_evaluator_quality_comparison_run_slots slot
                    LEFT JOIN push_evaluator_quality_observations observation
                           ON observation.test_run_id = slot.test_run_id
                          AND observation.evaluator_version_id =
                              slot.evaluator_version_id
                          AND observation.project_id = slot.project_id
                          AND observation.evaluator_code = slot.evaluator_code
                          AND observation.source_type = slot.source_type
                          AND observation.dataset_revision_id =
                              slot.dataset_revision_id
                          AND observation.projector_version = :projectorVersion
                          AND observation.calculator_version = :calculatorVersion
                          AND observation.derived_revision = 1
                          AND observation.status = 'READY'
                        WHERE slot.comparison_id = comparison.id
                          AND (
                              slot.status <> 'COMPLETED'
                              OR observation.id IS NULL
                          )
                   )
                   AND (
                       comparison.comparison_type = 'PAIR'
                       AND 4 = (
                           SELECT count(*)
                             FROM push_evaluator_quality_comparison_run_slots slot
                            WHERE slot.comparison_id = comparison.id
                       )
                       OR comparison.comparison_type = 'INITIAL_BASELINE'
                       AND 2 = (
                           SELECT count(*)
                             FROM push_evaluator_quality_comparison_run_slots slot
                            WHERE slot.comparison_id = comparison.id
                              AND slot.side = 'CANDIDATE'
                       )
                   )
                 ORDER BY comparison.updated_at, comparison.id
                 LIMIT 1
                """)
            .bind("projectorVersion", requireVersion(projectorVersion))
            .bind("calculatorVersion", requireVersion(calculatorVersion))
            .map((row, ignored) -> new CalculationHeader(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "evaluator_code", String.class),
                ComparisonPurpose.valueOf(required(
                    row, "purpose", String.class
                )),
                ComparisonType.valueOf(required(
                    row, "comparison_type", String.class
                )),
                row.get("baseline_version_id", UUID.class),
                row.get("baseline_artifact_digest", String.class),
                required(row, "candidate_version_id", UUID.class),
                required(row, "candidate_artifact_digest", String.class),
                required(row, "policy_version_id", UUID.class),
                required(row, "policy_version_number", Long.class),
                required(row, "policy_content_hash", String.class),
                tree(required(row, "policy_json", String.class)),
                required(row, "aggregate_revision", Long.class),
                required(row, "request_fingerprint", String.class)
            ))
            .one();
    }

    @Override
    public Flux<EvidenceInput> loadEvidence(UUID comparisonId) {
        return database.sql("""
                SELECT source_type, dataset_id, dataset_revision_id,
                       population_fingerprint, manifest_digest,
                       sampling_design_digest, label_status,
                       labeled_count, target_count, remaining_count,
                       effective_sample_size
                  FROM push_evaluator_quality_comparison_evidence_refs
                 WHERE comparison_id = :comparisonId
                 ORDER BY source_type
                """)
            .bind("comparisonId", comparisonId)
            .map((row, ignored) -> new EvidenceInput(
                EvidenceSource.valueOf(required(
                    row, "source_type", String.class
                )),
                required(row, "dataset_id", UUID.class),
                required(row, "dataset_revision_id", UUID.class),
                required(row, "population_fingerprint", String.class),
                required(row, "manifest_digest", String.class),
                row.get("sampling_design_digest", String.class),
                required(row, "label_status", String.class),
                required(row, "labeled_count", Integer.class),
                required(row, "target_count", Integer.class),
                required(row, "remaining_count", Integer.class),
                number(row, "effective_sample_size")
            ))
            .all();
    }

    @Override
    public Flux<ObservationInput> loadObservations(
        UUID comparisonId,
        String projectorVersion,
        String calculatorVersion
    ) {
        return observationBases(
                comparisonId,
                requireVersion(projectorVersion),
                requireVersion(calculatorVersion)
            )
            .concatMap(base -> Mono.zip(
                    metrics(base.observationId()).collectList(),
                    costStatus(base.observationId())
                )
                .map(values -> observation(
                    base, values.getT1(), values.getT2()
                )));
    }

    @Override
    public Flux<PairedEvidenceItem> loadItems(
        UUID comparisonId,
        ComparisonType comparisonType,
        String projectorVersion,
        String calculatorVersion
    ) {
        String exactProjectorVersion = requireVersion(projectorVersion);
        String exactCalculatorVersion = requireVersion(calculatorVersion);
        String baselineJoin = comparisonType == ComparisonType.PAIR
            ? """
              JOIN push_evaluator_quality_comparison_run_slots baseline_slot
                ON baseline_slot.comparison_id = evidence.comparison_id
               AND baseline_slot.source_type = evidence.source_type
               AND baseline_slot.side = 'BASELINE'
         LEFT JOIN push_quality_dataset_test_run_items baseline_item
                ON baseline_item.run_id = baseline_slot.test_run_id
               AND baseline_item.revision_item_id = revision_item.item_id
              JOIN push_evaluator_quality_observations baseline_observation
                ON baseline_observation.test_run_id = baseline_slot.test_run_id
               AND baseline_observation.evaluator_version_id =
                   baseline_slot.evaluator_version_id
               AND baseline_observation.projector_version = :projectorVersion
               AND baseline_observation.calculator_version = :calculatorVersion
               AND baseline_observation.derived_revision = 1
              """
            : """
         LEFT JOIN push_evaluator_quality_comparison_run_slots baseline_slot
                ON FALSE
         LEFT JOIN push_quality_dataset_test_run_items baseline_item
                ON FALSE
              """;
        return database.sql("""
                SELECT evidence.source_type, evidence.dataset_revision_id,
                       revision_item.item_id AS revision_item_id,
                       revision_item.oracle_snapshot::TEXT AS oracle_snapshot,
                       COALESCE(baseline_item.status, %s) AS baseline_status,
                       baseline_item.prediction::TEXT AS baseline_prediction,
                       baseline_item.error_code AS baseline_error_code,
                       COALESCE(candidate_item.status, 'MISSING')
                           AS candidate_status,
                       candidate_item.prediction::TEXT AS candidate_prediction,
                       candidate_item.error_code AS candidate_error_code,
                       CASE WHEN evidence.source_type = 'GOLDEN'
                           THEN 'ALL' ELSE unit.stratum END AS stratum,
                       CASE WHEN evidence.source_type = 'GOLDEN'
                           THEN revision_item.item_id::TEXT
                           ELSE unit.sampling_unit_id END AS sampling_unit_id,
                       CASE WHEN evidence.source_type = 'GOLDEN'
                           THEN revision_item.item_id::TEXT
                           ELSE unit.cluster_id END AS cluster_id,
                       CASE WHEN evidence.source_type = 'GOLDEN'
                           THEN 1 ELSE unit.sampling_stage END AS sampling_stage,
                       CASE WHEN evidence.source_type = 'PRODUCTION'
                           THEN unit.inclusion_probability
                           ELSE 1::NUMERIC
                       END AS inclusion_probability
                  FROM push_evaluator_quality_comparison_evidence_refs evidence
                  JOIN push_evaluator_quality_comparison_run_slots candidate_slot
                    ON candidate_slot.comparison_id = evidence.comparison_id
                   AND candidate_slot.source_type = evidence.source_type
                   AND candidate_slot.side = 'CANDIDATE'
                  JOIN push_quality_dataset_revision_items revision_item
                    ON revision_item.revision_id = evidence.dataset_revision_id
                  %s
             LEFT JOIN push_quality_dataset_test_run_items candidate_item
                    ON candidate_item.run_id = candidate_slot.test_run_id
                   AND candidate_item.revision_item_id = revision_item.item_id
                  JOIN push_evaluator_quality_observations candidate_observation
                    ON candidate_observation.test_run_id =
                       candidate_slot.test_run_id
                   AND candidate_observation.evaluator_version_id =
                       candidate_slot.evaluator_version_id
                   AND candidate_observation.projector_version = :projectorVersion
                   AND candidate_observation.calculator_version = :calculatorVersion
                   AND candidate_observation.derived_revision = 1
             LEFT JOIN push_quality_annotation_units unit
                    ON unit.batch_id = candidate_observation.annotation_batch_id
                   AND unit.project_id = evidence.project_id
                   AND unit.evaluator_code = evidence.evaluator_code
                   AND unit.id = revision_item.item_id
                 WHERE evidence.comparison_id = :comparisonId
                 ORDER BY evidence.source_type, revision_item.ordinal,
                          revision_item.item_id
                """.formatted(
                    comparisonType == ComparisonType.PAIR
                        ? "'MISSING'" : "NULL::VARCHAR",
                    baselineJoin
                ))
            .bind("comparisonId", comparisonId)
            .bind("projectorVersion", exactProjectorVersion)
            .bind("calculatorVersion", exactCalculatorVersion)
            .map((row, ignored) -> new PairedEvidenceItem(
                EvidenceSource.valueOf(required(
                    row, "source_type", String.class
                )),
                required(row, "dataset_revision_id", UUID.class),
                required(row, "revision_item_id", UUID.class),
                tree(required(row, "oracle_snapshot", String.class)),
                row.get("baseline_status", String.class),
                nullableTree(row.get("baseline_prediction", String.class)),
                row.get("baseline_error_code", String.class),
                required(row, "candidate_status", String.class),
                nullableTree(row.get("candidate_prediction", String.class)),
                row.get("candidate_error_code", String.class),
                row.get("stratum", String.class),
                row.get("sampling_unit_id", String.class),
                row.get("cluster_id", String.class),
                row.get("sampling_stage", Integer.class),
                number(row, "inclusion_probability")
            ))
            .all();
    }

    @Override
    public Mono<Boolean> store(CalculatedComparison value, Instant now) {
        return Mono.defer(() -> beginCalculation(value.header(), now)
                .flatMap(revision -> Flux.fromIterable(value.slices())
                    .concatMap(slice -> insertSlice(value, slice, now))
                    .thenMany(Flux.fromIterable(value.items())
                        .concatMap(item -> insertItem(value, item, now)))
                    .then(finishCalculation(value, revision, now))
                    .thenReturn(true))
                .defaultIfEmpty(false))
            .as(transactions::transactional);
    }

    @Override
    public Mono<Boolean> fail(
        UUID comparisonId,
        long expectedAggregateRevision,
        String failureCode,
        Instant now
    ) {
        return database.sql("""
                UPDATE push_evaluator_quality_comparisons
                   SET status = 'FAILED', failure_code = :failureCode,
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE id = :comparisonId
                   AND status = 'OBSERVATIONS_PROJECTING'
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("failureCode", safeFailure(failureCode))
            .bind("now", at(now))
            .bind("comparisonId", comparisonId)
            .bind("expectedRevision", expectedAggregateRevision)
            .fetch().rowsUpdated()
            .map(count -> count == 1)
            .as(transactions::transactional);
    }

    private Flux<ObservationBase> observationBases(
        UUID comparisonId,
        String projectorVersion,
        String calculatorVersion
    ) {
        return database.sql("""
                SELECT slot.source_type, slot.side,
                       observation.id AS observation_id,
                       observation.test_run_id,
                       observation.evaluator_version_id,
                       observation.artifact_digest,
                       observation.dataset_id,
                       observation.dataset_revision_id,
                       observation.population_fingerprint,
                       observation.manifest_digest,
                       evidence.sampling_design_digest,
                       observation.evidence_digest,
                       observation.technical_status,
                       observation.eligible_rows,
                       observation.evaluated_rows,
                       observation.decided_rows,
                       observation.missing_rows,
                       observation.error_rows,
                       observation.abstained_rows,
                       observation.projector_version,
                       observation.calculator_version,
                       observation.statistical_method_version,
                       observation.rng_algorithm_version
                  FROM push_evaluator_quality_comparison_run_slots slot
                  JOIN push_evaluator_quality_comparison_evidence_refs evidence
                    ON evidence.comparison_id = slot.comparison_id
                   AND evidence.source_type = slot.source_type
                  JOIN push_evaluator_quality_observations observation
                    ON observation.test_run_id = slot.test_run_id
                   AND observation.evaluator_version_id =
                       slot.evaluator_version_id
                   AND observation.project_id = slot.project_id
                   AND observation.evaluator_code = slot.evaluator_code
                   AND observation.source_type = slot.source_type
                   AND observation.dataset_revision_id =
                       slot.dataset_revision_id
                   AND observation.projector_version = :projectorVersion
                   AND observation.calculator_version = :calculatorVersion
                   AND observation.derived_revision = 1
                   AND observation.status = 'READY'
                 WHERE slot.comparison_id = :comparisonId
                   AND slot.status = 'COMPLETED'
                 ORDER BY slot.source_type, slot.side
                """)
            .bind("comparisonId", comparisonId)
            .bind("projectorVersion", projectorVersion)
            .bind("calculatorVersion", calculatorVersion)
            .map((row, ignored) -> new ObservationBase(
                EvidenceSource.valueOf(required(
                    row, "source_type", String.class
                )),
                ComparisonSide.valueOf(required(row, "side", String.class)),
                required(row, "observation_id", UUID.class),
                required(row, "test_run_id", UUID.class),
                required(row, "evaluator_version_id", UUID.class),
                required(row, "artifact_digest", String.class),
                required(row, "dataset_id", UUID.class),
                required(row, "dataset_revision_id", UUID.class),
                required(row, "population_fingerprint", String.class),
                required(row, "manifest_digest", String.class),
                row.get("sampling_design_digest", String.class),
                required(row, "evidence_digest", String.class),
                required(row, "technical_status", String.class),
                required(row, "eligible_rows", Integer.class),
                required(row, "evaluated_rows", Integer.class),
                required(row, "decided_rows", Integer.class),
                required(row, "missing_rows", Integer.class),
                required(row, "error_rows", Integer.class),
                required(row, "abstained_rows", Integer.class),
                required(row, "projector_version", String.class),
                required(row, "calculator_version", String.class),
                required(row, "statistical_method_version", String.class),
                required(row, "rng_algorithm_version", String.class)
            ))
            .all();
    }

    private Flux<MetricEstimateV2> metrics(UUID observationId) {
        return database.sql("""
                SELECT metric_code, direction, status, metric_value,
                       numerator, denominator, sample_size,
                       effective_sample_size, confidence_level,
                       ci_lower, ci_upper, ci_method, weighted,
                       weight_method, variance_method,
                       sampling_design_digest, reason_code
                  FROM push_evaluator_quality_metric_facts
                 WHERE observation_id = :observationId
                   AND slice_key = 'ALL'
                 ORDER BY metric_code
                """)
            .bind("observationId", observationId)
            .map((row, ignored) -> new MetricEstimateV2(
                MetricCode.valueOf(required(row, "metric_code", String.class)),
                MetricDirection.valueOf(required(
                    row, "direction", String.class
                )),
                MetricStatus.valueOf(required(row, "status", String.class)),
                number(row, "metric_value"),
                number(row, "numerator"),
                number(row, "denominator"),
                required(row, "sample_size", Integer.class),
                number(row, "effective_sample_size"),
                required(row, "confidence_level", BigDecimal.class)
                    .doubleValue(),
                new ConfidenceInterval(
                    number(row, "ci_lower"),
                    number(row, "ci_upper"),
                    required(row, "ci_method", String.class)
                ),
                Boolean.TRUE.equals(row.get("weighted", Boolean.class)),
                row.get("weight_method", String.class),
                row.get("variance_method", String.class),
                row.get("sampling_design_digest", String.class),
                row.get("reason_code", String.class)
            ))
            .all();
    }

    private Mono<CostAttributionStatus> costStatus(UUID observationId) {
        return database.sql("""
                SELECT attribution_status, btrim(currency) AS currency
                  FROM push_evaluator_quality_usage_facts
                 WHERE observation_id = :observationId
                 ORDER BY id
                """)
            .bind("observationId", observationId)
            .map((row, ignored) -> new CostAttributionFact(
                CostAttributionStatus.valueOf(required(
                    row, "attribution_status", String.class
                )),
                row.get("currency", String.class)
            ))
            .all()
            .collectList()
            .map(PostgresPushEvaluatorQualityCalculationRepository
                ::aggregateCostStatus);
    }

    private ObservationInput observation(
        ObservationBase base,
        List<MetricEstimateV2> metricValues,
        CostAttributionStatus cost
    ) {
        Map<MetricCode, MetricEstimateV2> metrics = new EnumMap<>(
            MetricCode.class
        );
        metricValues.forEach(metric -> metrics.put(metric.metric(), metric));
        return new ObservationInput(
            base.source(), base.side(), base.observationId(), base.testRunId(),
            base.evaluatorVersionId(), base.artifactDigest(), base.datasetId(),
            base.datasetRevisionId(), base.populationFingerprint(),
            base.manifestDigest(), base.samplingDesignDigest(),
            base.evidenceDigest(), base.technicalStatus(), base.eligibleRows(),
            base.evaluatedRows(), base.decidedRows(), base.missingRows(),
            base.errorRows(), base.abstainedRows(), base.projectorVersion(),
            base.calculatorVersion(), base.statisticalMethodVersion(),
            base.rngAlgorithmVersion(), cost, metrics
        );
    }

    private Mono<Long> beginCalculation(
        CalculationHeader header,
        Instant now
    ) {
        return database.sql("""
                UPDATE push_evaluator_quality_comparisons
                   SET status = 'CALCULATING',
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE id = :comparisonId
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND status = 'OBSERVATIONS_PROJECTING'
                   AND aggregate_revision = :expectedRevision
                RETURNING aggregate_revision
                """)
            .bind("now", at(now))
            .bind("comparisonId", header.comparisonId())
            .bind("projectId", header.projectId())
            .bind("evaluatorCode", header.evaluatorCode())
            .bind("expectedRevision", header.aggregateRevision())
            .map((row, ignored) -> required(
                row, "aggregate_revision", Long.class
            ))
            .one();
    }

    private Mono<Void> insertSlice(
        CalculatedComparison comparison,
        SliceProjection slice,
        Instant now
    ) {
        CalculationHeader header = comparison.header();
        GenericExecuteSpec sql = database.sql("""
                INSERT INTO push_evaluator_quality_comparison_slices (
                    id, comparison_id, project_id, evaluator_code,
                    source_type, dataset_id, dataset_revision_id,
                    baseline_observation_id, candidate_observation_id,
                    baseline_test_run_id, candidate_test_run_id,
                    population_fingerprint, manifest_digest,
                    sampling_design_digest, slice_definition_digest,
                    created_at
                ) VALUES (
                    :id, :comparisonId, :projectId, :evaluatorCode,
                    :sourceType, :datasetId, :datasetRevisionId,
                    :baselineObservationId, :candidateObservationId,
                    :baselineTestRunId, :candidateTestRunId,
                    :populationFingerprint, :manifestDigest,
                    :samplingDesignDigest, :sliceDefinitionDigest,
                    :createdAt
                )
                """)
            .bind("id", slice.id())
            .bind("comparisonId", header.comparisonId())
            .bind("projectId", header.projectId())
            .bind("evaluatorCode", header.evaluatorCode())
            .bind("sourceType", slice.source().name())
            .bind("datasetId", slice.datasetId())
            .bind("datasetRevisionId", slice.datasetRevisionId())
            .bind("candidateObservationId", slice.candidateObservationId())
            .bind("candidateTestRunId", slice.candidateTestRunId())
            .bind("populationFingerprint", slice.populationFingerprint())
            .bind("manifestDigest", slice.manifestDigest())
            .bind("sliceDefinitionDigest", slice.sliceDefinitionDigest())
            .bind("createdAt", at(now));
        sql = nullableUuid(
            sql, "baselineObservationId", slice.baselineObservationId()
        );
        sql = nullableUuid(
            sql, "baselineTestRunId", slice.baselineTestRunId()
        );
        sql = nullableText(
            sql, "samplingDesignDigest", slice.samplingDesignDigest()
        );
        return sql.fetch().rowsUpdated().then();
    }

    private Mono<Void> insertItem(
        CalculatedComparison comparison,
        ItemProjection item,
        Instant now
    ) {
        CalculationHeader header = comparison.header();
        GenericExecuteSpec sql = database.sql("""
                INSERT INTO push_evaluator_quality_comparison_items (
                    id, comparison_id, slice_id, project_id,
                    evaluator_code, source_type, dataset_revision_id,
                    revision_item_id, evidence_item_digest,
                    baseline_correct, candidate_correct,
                    oracle_outcome, baseline_outcome, candidate_outcome,
                    classification_code, transition_code, evidence_refs,
                    sample_weight, created_at
                ) VALUES (
                    :id, :comparisonId, :sliceId, :projectId,
                    :evaluatorCode, :sourceType, :datasetRevisionId,
                    :revisionItemId, :evidenceItemDigest,
                    :baselineCorrect, :candidateCorrect,
                    :oracleOutcome, :baselineOutcome, :candidateOutcome,
                    :classificationCode, :transitionCode, :evidenceRefs,
                    :sampleWeight, :createdAt
                )
                """)
            .bind("id", item.id())
            .bind("comparisonId", header.comparisonId())
            .bind("sliceId", item.sliceId())
            .bind("projectId", header.projectId())
            .bind("evaluatorCode", header.evaluatorCode())
            .bind("sourceType", item.source().name())
            .bind("datasetRevisionId", item.datasetRevisionId())
            .bind("revisionItemId", item.revisionItemId())
            .bind("evidenceItemDigest", item.evidenceItemDigest())
            .bind("candidateCorrect", item.candidateCorrect())
            .bind("oracleOutcome", item.oracleOutcome())
            .bind("candidateOutcome", item.candidateOutcome())
            .bind("classificationCode", item.classificationCode())
            .bind("evidenceRefs", Json.of(write(item.evidenceRefs())))
            .bind("sampleWeight", BigDecimal.valueOf(item.sampleWeight()))
            .bind("createdAt", at(now));
        sql = item.baselineCorrect() == null
            ? sql.bindNull("baselineCorrect", Boolean.class)
            : sql.bind("baselineCorrect", item.baselineCorrect());
        sql = item.baselineOutcome() == null
            ? sql.bindNull("baselineOutcome", String.class)
            : sql.bind("baselineOutcome", item.baselineOutcome());
        sql = nullableText(sql, "transitionCode", item.transitionCode());
        return sql.fetch().rowsUpdated().then();
    }

    private Mono<Void> finishCalculation(
        CalculatedComparison value,
        long calculatingRevision,
        Instant now
    ) {
        return database.sql("""
                UPDATE push_evaluator_quality_comparisons
                   SET status = 'READY',
                       content_hash = :contentHash,
                       metric_snapshot_hash = :metricSnapshotHash,
                       recommendation = :recommendation,
                       recommendation_reasons = :recommendationReasons,
                       recommendation_snapshot = :recommendationSnapshot,
                       failure_code = NULL,
                       ready_at = :now,
                       updated_at = :now,
                       aggregate_revision = aggregate_revision + 1
                 WHERE id = :comparisonId
                   AND status = 'CALCULATING'
                   AND aggregate_revision = :calculatingRevision
                """)
            .bind("contentHash", value.contentHash())
            .bind("metricSnapshotHash", value.metricSnapshotHash())
            .bind("recommendation", value.recommendation().status().name())
            .bind("recommendationReasons", Json.of(write(
                value.recommendation().reasonCodes()
            )))
            .bind("recommendationSnapshot", Json.of(write(
                value.recommendationSnapshot()
            )))
            .bind("now", at(now))
            .bind("comparisonId", value.header().comparisonId())
            .bind("calculatingRevision", calculatingRevision)
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "EVALUATOR_QUALITY_CALCULATION_FENCE_LOST"
            )))
            .then();
    }

    private JsonNode tree(String value) {
        try {
            return mapper.readTree(value);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Invalid evaluator quality JSON", error
            );
        }
    }

    private JsonNode nullableTree(String value) {
        return value == null ? null : tree(value);
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalArgumentException(
                "Cannot encode evaluator quality calculation", error
            );
        }
    }

    private static CostAttributionStatus aggregateCostStatus(
        List<CostAttributionFact> values
    ) {
        if (values.isEmpty()) return CostAttributionStatus.UNAVAILABLE;
        boolean fullyCosted = values.stream().allMatch(value ->
            value.status == CostAttributionStatus.EXACT
                || value.status == CostAttributionStatus.ALLOCATED
        );
        if (fullyCosted) {
            long currencies = values.stream()
                .map(CostAttributionFact::currency)
                .filter(Objects::nonNull)
                .distinct()
                .count();
            if (currencies != 1
                || values.stream().anyMatch(value -> value.currency == null)) {
                return CostAttributionStatus.PARTIAL;
            }
            return values.stream().anyMatch(value ->
                value.status == CostAttributionStatus.ALLOCATED
            ) ? CostAttributionStatus.ALLOCATED
                : CostAttributionStatus.EXACT;
        }
        if (values.stream().allMatch(value ->
            value.status == CostAttributionStatus.NOT_CONFIGURED
        )) return CostAttributionStatus.NOT_CONFIGURED;
        if (values.stream().allMatch(value ->
            value.status == CostAttributionStatus.UNAVAILABLE
        )) return CostAttributionStatus.UNAVAILABLE;
        return CostAttributionStatus.PARTIAL;
    }

    private record CostAttributionFact(
        CostAttributionStatus status,
        String currency
    ) {
    }

    private static GenericExecuteSpec nullableUuid(
        GenericExecuteSpec sql,
        String name,
        UUID value
    ) {
        return value == null
            ? sql.bindNull(name, UUID.class) : sql.bind(name, value);
    }

    private static GenericExecuteSpec nullableText(
        GenericExecuteSpec sql,
        String name,
        String value
    ) {
        return value == null
            ? sql.bindNull(name, String.class) : sql.bind(name, value);
    }

    private static String requireVersion(String value) {
        String version = Objects.requireNonNull(value, "version").trim();
        if (version.isEmpty() || version.length() > 80) {
            throw new IllegalArgumentException("invalid calculation version");
        }
        return version;
    }

    private static String safeFailure(String value) {
        String code = value == null ? "COMPARISON_CALCULATION_FAILED"
            : value.trim();
        return code.matches("[A-Z][A-Z0-9_]{1,119}")
            ? code : "COMPARISON_CALCULATION_FAILED";
    }

    private static Double number(Row row, String column) {
        BigDecimal value = row.get(column, BigDecimal.class);
        return value == null ? null : value.doubleValue();
    }

    private static OffsetDateTime at(Instant value) {
        return Objects.requireNonNull(value, "instant")
            .atOffset(ZoneOffset.UTC);
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }

    private record ObservationBase(
        EvidenceSource source,
        ComparisonSide side,
        UUID observationId,
        UUID testRunId,
        UUID evaluatorVersionId,
        String artifactDigest,
        UUID datasetId,
        UUID datasetRevisionId,
        String populationFingerprint,
        String manifestDigest,
        String samplingDesignDigest,
        String evidenceDigest,
        String technicalStatus,
        int eligibleRows,
        int evaluatedRows,
        int decidedRows,
        int missingRows,
        int errorRows,
        int abstainedRows,
        String projectorVersion,
        String calculatorVersion,
        String statisticalMethodVersion,
        String rngAlgorithmVersion
    ) {
    }
}
