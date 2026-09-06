package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadPort;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonPurpose;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.OracleAuthorityModel;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL bulk projection for Matrix, detail, comparison and evidence. */
@Repository
public class PostgresPushEvaluatorQualityReadRepository
    implements PushEvaluatorQualityReadPort {

    private static final String COMPARISON_SELECT = """
        SELECT comparison.id AS comparison_id,
               comparison.project_id,
               comparison.evaluator_code,
               definition.label AS evaluator_name,
               comparison.comparison_type,
               comparison.purpose,
               comparison.status,
               comparison.baseline_version_id,
               comparison.baseline_version_number,
               comparison.baseline_artifact_digest,
               comparison.candidate_version_id,
               comparison.candidate_version_number,
               comparison.candidate_artifact_digest,
               policy.id AS policy_version_id,
               policy.version_number AS policy_version,
               comparison.recommendation,
               comparison.recommendation_reasons::TEXT
                   AS recommendation_reasons,
               comparison.recommendation_snapshot::TEXT
                   AS recommendation_snapshot,
               comparison.content_hash,
               comparison.metric_snapshot_hash,
               comparison.aggregate_revision,
               comparison.failure_code,
               comparison.created_by,
               comparison.created_at,
               comparison.updated_at,
               comparison.ready_at,
               decision.id AS decision_id,
               decision.verdict AS decision_verdict,
               decision.rationale AS decision_rationale,
               decision.actor_id AS decision_actor,
               decision.decided_at
          FROM push_evaluator_quality_comparisons comparison
          JOIN push_evaluator_template_definitions definition
            ON definition.evaluator_code = comparison.evaluator_code
          JOIN push_evaluator_quality_policy_versions policy
            ON policy.id = comparison.policy_version_id
           AND policy.project_id = comparison.project_id
           AND policy.evaluator_code = comparison.evaluator_code
     LEFT JOIN LATERAL (
               SELECT value.id, value.verdict, value.rationale,
                      value.actor_id, value.decided_at
                 FROM push_evaluator_quality_decisions value
                WHERE value.comparison_id = comparison.id
                  AND value.project_id = comparison.project_id
                  AND value.evaluator_code = comparison.evaluator_code
                ORDER BY value.aggregate_revision DESC, value.id DESC
                LIMIT 1
          ) decision ON TRUE
        """;

    private final DatabaseClient database;
    private final ObjectMapper mapper;

    public PostgresPushEvaluatorQualityReadRepository(
        DatabaseClient database,
        ObjectMapper mapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    public Flux<CatalogEntry> listCatalog() {
        return database.sql("""
                SELECT definition.evaluator_code, definition.label,
                       definition.family_code,
                       version.id AS version_id,
                       version.version_number,
                       version.content_digest
                  FROM push_evaluator_template_definitions definition
                  JOIN push_evaluator_template_versions version
                    ON version.id = COALESCE(
                        definition.production_version_id,
                        definition.current_version_id
                    )
                   AND version.evaluator_code = definition.evaluator_code
                 WHERE definition.lifecycle_state <> 'ARCHIVED'
                 ORDER BY lower(definition.label), definition.evaluator_code
                """)
            .map((row, ignored) -> catalog(row))
            .all();
    }

    @Override
    public Mono<CatalogEntry> findCatalog(String evaluatorCode) {
        return database.sql("""
                SELECT definition.evaluator_code, definition.label,
                       definition.family_code,
                       version.id AS version_id,
                       version.version_number,
                       version.content_digest
                  FROM push_evaluator_template_definitions definition
                  JOIN push_evaluator_template_versions version
                    ON version.id = COALESCE(
                        definition.production_version_id,
                        definition.current_version_id
                    )
                   AND version.evaluator_code = definition.evaluator_code
                 WHERE definition.evaluator_code = :evaluatorCode
                   AND definition.lifecycle_state <> 'ARCHIVED'
                """)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, ignored) -> catalog(row))
            .one();
    }

    @Override
    public Flux<VersionView> listVersions(String evaluatorCode, int limit) {
        return database.sql("""
                SELECT id AS version_id, version_number, content_digest
                  FROM push_evaluator_template_versions
                 WHERE evaluator_code = :evaluatorCode
                 ORDER BY version_number DESC, id DESC
                 LIMIT :limit
                """)
            .bind("evaluatorCode", evaluatorCode)
            .bind("limit", limit)
            .map((row, ignored) -> version(
                row, "version_id", "version_number", "content_digest"
            ))
            .all();
    }

    @Override
    public Mono<BaselineHead> findBaselineHead(
        UUID projectId,
        String evaluatorCode
    ) {
        return database.sql("""
                SELECT approved_version_id, approved_version_number,
                       approved_artifact_digest, golden_version_id,
                       golden_version_number, golden_artifact_digest,
                       aggregate_revision, monotonic_sequence, updated_at,
                       EXISTS (
                           SELECT 1
                             FROM push_evaluator_quality_eligible_approvals eligible
                            WHERE eligible.decision_id = head.approved_decision_id
                              AND eligible.project_id = head.project_id
                              AND eligible.evaluator_code = head.evaluator_code
                              AND eligible.candidate_version_id
                                  = head.approved_version_id
                              AND eligible.candidate_version_number
                                  = head.approved_version_number
                              AND eligible.candidate_artifact_digest
                                  = head.approved_artifact_digest
                       ) AS approved_evidence_clean
                  FROM push_evaluator_quality_baseline_heads head
                 WHERE head.project_id = :projectId
                   AND head.evaluator_code = :evaluatorCode
                """)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, ignored) -> new BaselineHead(
                Boolean.TRUE.equals(row.get(
                    "approved_evidence_clean", Boolean.class
                )) ? nullableVersion(
                        row, "approved_version_id", "approved_version_number",
                        "approved_artifact_digest"
                    ) : null,
                nullableVersion(
                    row, "golden_version_id", "golden_version_number",
                    "golden_artifact_digest"
                ),
                required(row, "aggregate_revision", Long.class),
                required(row, "monotonic_sequence", Long.class),
                instant(row, "updated_at")
            ))
            .one();
    }

    @Override
    public Flux<PolicyView> listPolicies(
        UUID projectId,
        String evaluatorCode
    ) {
        return database.sql("""
                SELECT id, version_number, status
                  FROM push_evaluator_quality_policy_versions
                 WHERE project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND status IN ('PUBLISHED', 'DRAFT')
                 ORDER BY version_number DESC, id DESC
                """)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, ignored) -> new PolicyView(
                required(row, "id", UUID.class),
                required(row, "version_number", Long.class),
                "Policy v" + required(row, "version_number", Long.class),
                "PUBLISHED".equals(required(row, "status", String.class))
            ))
            .all();
    }

    @Override
    public Flux<LatestMarker> listLatestMarkers(
        UUID projectId,
        java.time.Instant asOf
    ) {
        return database.sql("""
                SELECT DISTINCT ON (comparison.evaluator_code)
                       comparison.evaluator_code, comparison.id,
                       comparison.recommendation, decision.verdict,
                       comparison.status, comparison.aggregate_revision,
                       comparison.updated_at,
                       (
                           SELECT min(
                               CASE
                                   WHEN jsonb_typeof(source.value -> 'pValue')
                                       = 'number'
                                   THEN (source.value ->> 'pValue')
                                       ::DOUBLE PRECISION
                                   ELSE NULL
                               END
                           )
                             FROM jsonb_each(COALESCE(
                                 comparison.recommendation_snapshot
                                     -> 'mcnemar',
                                 '{}'::JSONB
                             )) source
                       ) AS fleet_raw_p_value
                  FROM push_evaluator_quality_comparisons comparison
             LEFT JOIN LATERAL (
                       SELECT value.verdict
                         FROM push_evaluator_quality_decisions value
                        WHERE value.comparison_id = comparison.id
                          AND value.project_id = comparison.project_id
                          AND value.decided_at <= :asOf
                        ORDER BY value.aggregate_revision DESC, value.id DESC
                        LIMIT 1
                  ) decision ON TRUE
                 WHERE comparison.project_id = :projectId
                   AND comparison.created_at <= :asOf
                 ORDER BY comparison.evaluator_code,
                          comparison.created_at DESC, comparison.id DESC
                """)
            .bind("projectId", projectId)
            .bind("asOf", asOf.atOffset(java.time.ZoneOffset.UTC))
            .map((row, ignored) -> new LatestMarker(
                required(row, "evaluator_code", String.class),
                required(row, "id", UUID.class),
                row.get("recommendation", String.class),
                row.get("verdict", String.class),
                ComparisonStatus.valueOf(required(row, "status", String.class)),
                required(row, "aggregate_revision", Long.class),
                instant(row, "updated_at"),
                row.get("fleet_raw_p_value", Double.class)
            ))
            .all();
    }

    @Override
    public Flux<ComparisonView> listComparisons(
        UUID projectId,
        String evaluatorCode,
        int offset,
        int limit
    ) {
        return database.sql(COMPARISON_SELECT + """
                 WHERE comparison.project_id = :projectId
                   AND comparison.evaluator_code = :evaluatorCode
                 ORDER BY comparison.created_at DESC, comparison.id DESC
                 OFFSET :offset LIMIT :limit
                """)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("offset", offset)
            .bind("limit", limit)
            .map((row, ignored) -> comparison(row))
            .all();
    }

    @Override
    public Mono<Long> countComparisons(UUID projectId, String evaluatorCode) {
        return database.sql("""
                SELECT count(*) AS item_count
                  FROM push_evaluator_quality_comparisons
                 WHERE project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                """)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, ignored) -> required(row, "item_count", Long.class))
            .one();
    }

    @Override
    public Mono<ComparisonView> findComparison(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId
    ) {
        return database.sql(COMPARISON_SELECT + """
                 WHERE comparison.id = :comparisonId
                   AND comparison.project_id = :projectId
                   AND comparison.evaluator_code = :evaluatorCode
                """)
            .bind("comparisonId", comparisonId)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, ignored) -> comparison(row))
            .one();
    }

    @Override
    public Mono<ComparisonOutcomeView> comparisonOutcome(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId
    ) {
        return database.sql("""
                WITH item_counts AS (
                    SELECT count(*) AS total_count,
                           count(*) FILTER (WHERE
                               (baseline_outcome IS NULL
                                   AND candidate_outcome NOT IN ('MISSING', 'ERROR'))
                               OR (baseline_outcome IS NOT NULL
                                   AND baseline_outcome NOT IN ('MISSING', 'ERROR')
                                   AND candidate_outcome NOT IN ('MISSING', 'ERROR'))
                           ) AS matched_count,
                           count(*) FILTER (WHERE
                               candidate_outcome IN ('MISSING', 'ERROR')
                               OR baseline_outcome IN ('MISSING', 'ERROR')
                           ) AS excluded_count,
                           count(*) FILTER (
                               WHERE transition_code = 'REGRESSED'
                           ) AS regressed_count,
                           count(*) FILTER (
                               WHERE transition_code = 'IMPROVED'
                           ) AS improved_count,
                           count(*) FILTER (WHERE transition_code IN (
                               'STAYED_CORRECT', 'STAYED_INCORRECT'
                           )) AS unchanged_count,
                           count(*) FILTER (WHERE
                               candidate_outcome = 'MISSING'
                               OR baseline_outcome = 'MISSING'
                           ) AS missing_count,
                           count(*) FILTER (WHERE
                               candidate_outcome = 'ERROR'
                               OR baseline_outcome = 'ERROR'
                           ) AS error_count
                      FROM push_evaluator_quality_comparison_items
                     WHERE comparison_id = :comparisonId
                       AND project_id = :projectId
                       AND evaluator_code = :evaluatorCode
                ), selected_observations AS (
                    SELECT baseline_observation_id AS observation_id
                      FROM push_evaluator_quality_comparison_slices
                     WHERE comparison_id = :comparisonId
                       AND project_id = :projectId
                       AND evaluator_code = :evaluatorCode
                       AND baseline_observation_id IS NOT NULL
                    UNION
                    SELECT candidate_observation_id AS observation_id
                      FROM push_evaluator_quality_comparison_slices
                     WHERE comparison_id = :comparisonId
                       AND project_id = :projectId
                       AND evaluator_code = :evaluatorCode
                ), usage_counts AS (
                    SELECT count(usage.id) AS usage_count,
                           count(usage.id) FILTER (WHERE
                               usage.attributed_cost IS NULL
                               OR usage.currency IS NULL
                           ) AS incomplete_count,
                           count(DISTINCT usage.currency) AS currency_count,
                           sum(usage.attributed_cost) AS attributed_cost,
                           min(usage.currency) AS currency
                      FROM selected_observations selected
                 LEFT JOIN push_evaluator_quality_usage_facts usage
                        ON usage.observation_id = selected.observation_id
                       AND usage.project_id = :projectId
                       AND usage.evaluator_code = :evaluatorCode
                )
                SELECT item_counts.*,
                       CASE WHEN usage_count > 0
                                  AND incomplete_count = 0
                                  AND currency_count = 1
                            THEN attributed_cost ELSE NULL END
                           AS attributed_cost,
                       CASE WHEN usage_count > 0
                                  AND incomplete_count = 0
                                  AND currency_count = 1
                            THEN currency ELSE NULL END AS currency
                  FROM item_counts CROSS JOIN usage_counts
                """)
            .bind("comparisonId", comparisonId)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, ignored) -> new ComparisonOutcomeView(
                Math.toIntExact(required(row, "total_count", Long.class)),
                Math.toIntExact(required(row, "matched_count", Long.class)),
                Math.toIntExact(required(row, "excluded_count", Long.class)),
                Math.toIntExact(required(row, "regressed_count", Long.class)),
                Math.toIntExact(required(row, "improved_count", Long.class)),
                Math.toIntExact(required(row, "unchanged_count", Long.class)),
                Math.toIntExact(required(row, "missing_count", Long.class)),
                Math.toIntExact(required(row, "error_count", Long.class)),
                decimal(row, "attributed_cost") == null
                    ? null : decimal(row, "attributed_cost").doubleValue(),
                row.get("currency", String.class)
            ))
            .one();
    }

    @Override
    public Flux<EvidenceView> listEvidence(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId
    ) {
        return database.sql("""
                SELECT comparison_id, source_type, dataset_id, dataset_revision_id,
                       oracle_authority_model,
                       population_fingerprint, manifest_digest,
                       sampling_design_digest, label_status, labeled_count,
                       target_count, remaining_count, effective_sample_size
                  FROM push_evaluator_quality_comparison_evidence_refs
                 WHERE comparison_id = :comparisonId
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                 ORDER BY source_type
                """)
            .bind("comparisonId", comparisonId)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, ignored) -> new EvidenceView(
                required(row, "comparison_id", UUID.class),
                EvidenceSource.valueOf(required(row, "source_type", String.class)),
                OracleAuthorityModel.valueOf(required(
                    row, "oracle_authority_model", String.class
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
                decimal(row, "effective_sample_size") == null
                    ? null : decimal(row, "effective_sample_size").doubleValue()
            ))
            .all();
    }

    @Override
    public Flux<EvidenceView> listEvidenceForEvaluator(
        UUID projectId,
        String evaluatorCode
    ) {
        return database.sql("""
                SELECT evidence.comparison_id, evidence.source_type,
                       evidence.oracle_authority_model,
                       evidence.dataset_id, evidence.dataset_revision_id,
                       evidence.population_fingerprint,
                       evidence.manifest_digest,
                       evidence.sampling_design_digest,
                       evidence.label_status, evidence.labeled_count,
                       evidence.target_count, evidence.remaining_count,
                       evidence.effective_sample_size
                  FROM push_evaluator_quality_comparison_evidence_refs evidence
                  JOIN push_evaluator_quality_comparisons comparison
                    ON comparison.id = evidence.comparison_id
                   AND comparison.project_id = evidence.project_id
                   AND comparison.evaluator_code = evidence.evaluator_code
                 WHERE evidence.project_id = :projectId
                   AND evidence.evaluator_code = :evaluatorCode
                 ORDER BY comparison.created_at DESC,
                          evidence.comparison_id, evidence.source_type
                 LIMIT 200
                """)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, ignored) -> new EvidenceView(
                required(row, "comparison_id", UUID.class),
                EvidenceSource.valueOf(required(row, "source_type", String.class)),
                OracleAuthorityModel.valueOf(required(
                    row, "oracle_authority_model", String.class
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
                decimal(row, "effective_sample_size") == null
                    ? null : decimal(row, "effective_sample_size").doubleValue()
            ))
            .all();
    }

    @Override
    public Flux<ItemView> listItems(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId,
        String filterCode,
        int offset,
        int limit
    ) {
        String filter = itemFilter(filterCode);
        String predicate = filter == null ? "" : filter.startsWith("T:")
            ? " AND item.transition_code = :filterCode"
            : filter.startsWith("O:")
                ? " AND (item.baseline_outcome = :filterCode"
                    + " OR item.candidate_outcome = :filterCode)"
                : " AND item.classification_code = :filterCode";
        var query = database.sql("""
                SELECT item.id, item.source_type,
                       candidate_run.operational_run_id AS source_run_id,
                       candidate_source.id AS source_row_id,
                       candidate_source.initial_row_evaluation_id AS row_evaluation_id,
                       item.revision_item_id,
                       revision_item.ordinal, item.oracle_outcome,
                       item.baseline_outcome, item.candidate_outcome,
                       item.classification_code, item.transition_code,
                       item.candidate_correct, item.baseline_correct,
                       revision_item.input_snapshot::TEXT AS input_snapshot,
                       revision_item.oracle_snapshot::TEXT AS oracle_snapshot,
                       baseline.prediction::TEXT AS baseline_prediction,
                       candidate.prediction::TEXT AS candidate_prediction,
                       baseline.status AS baseline_status,
                       candidate.status AS candidate_status,
                       baseline.error_code AS baseline_error_code,
                       candidate.error_code AS candidate_error_code,
                       item.sample_weight
                  FROM push_evaluator_quality_comparison_items item
                  JOIN push_evaluator_quality_comparison_slices slice
                    ON slice.id = item.slice_id
                   AND slice.comparison_id = item.comparison_id
                   AND slice.project_id = item.project_id
                   AND slice.evaluator_code = item.evaluator_code
                  JOIN push_quality_dataset_revision_items revision_item
                    ON revision_item.revision_id = item.dataset_revision_id
                   AND revision_item.item_id = item.revision_item_id
                  JOIN push_quality_dataset_test_runs candidate_run
                    ON candidate_run.id = slice.candidate_test_run_id
                   AND candidate_run.project_id = item.project_id
                   AND candidate_run.dataset_id = slice.dataset_id
                   AND candidate_run.dataset_revision_id = item.dataset_revision_id
             LEFT JOIN push_evaluation_rows candidate_source
                    ON candidate_source.project_id = item.project_id
                   AND candidate_source.run_id = candidate_run.operational_run_id
                   AND candidate_source.row_number = revision_item.ordinal
             LEFT JOIN push_quality_dataset_test_run_items baseline
                    ON baseline.run_id = slice.baseline_test_run_id
                   AND baseline.revision_item_id = item.revision_item_id
             LEFT JOIN push_quality_dataset_test_run_items candidate
                    ON candidate.run_id = slice.candidate_test_run_id
                   AND candidate.revision_item_id = item.revision_item_id
                 WHERE item.comparison_id = :comparisonId
                   AND item.project_id = :projectId
                   AND item.evaluator_code = :evaluatorCode
                """ + predicate + """
                 ORDER BY item.source_type, revision_item.ordinal, item.id
                 OFFSET :offset LIMIT :limit
                """)
            .bind("comparisonId", comparisonId)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("offset", offset)
            .bind("limit", limit);
        if (filter != null) {
            query = query.bind("filterCode", filter.substring(2));
        }
        return query.map((row, ignored) -> item(row)).all();
    }

    @Override
    public Mono<Long> countItems(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId,
        String filterCode
    ) {
        String filter = itemFilter(filterCode);
        String predicate = filter == null ? "" : filter.startsWith("T:")
            ? " AND transition_code = :filterCode"
            : filter.startsWith("O:")
                ? " AND (baseline_outcome = :filterCode"
                    + " OR candidate_outcome = :filterCode)"
                : " AND classification_code = :filterCode";
        var query = database.sql("""
                SELECT count(*) AS item_count
                  FROM push_evaluator_quality_comparison_items
                 WHERE comparison_id = :comparisonId
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                """ + predicate)
            .bind("comparisonId", comparisonId)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode);
        if (filter != null) {
            query = query.bind("filterCode", filter.substring(2));
        }
        return query.map((row, ignored) -> required(
            row, "item_count", Long.class
        )).one();
    }

    private CatalogEntry catalog(Row row) {
        return new CatalogEntry(
            required(row, "evaluator_code", String.class),
            required(row, "label", String.class),
            required(row, "family_code", String.class),
            version(row, "version_id", "version_number", "content_digest")
        );
    }

    private ComparisonView comparison(Row row) {
        UUID decisionId = row.get("decision_id", UUID.class);
        DecisionView decision = decisionId == null ? null : new DecisionView(
            decisionId,
            required(row, "decision_verdict", String.class),
            Objects.toString(row.get("decision_rationale", String.class), ""),
            required(row, "decision_actor", String.class),
            instant(row, "decided_at")
        );
        return new ComparisonView(
            required(row, "comparison_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            required(row, "evaluator_name", String.class),
            ComparisonType.valueOf(required(row, "comparison_type", String.class)),
            ComparisonPurpose.valueOf(required(row, "purpose", String.class)),
            ComparisonStatus.valueOf(required(row, "status", String.class)),
            nullableVersion(
                row, "baseline_version_id", "baseline_version_number",
                "baseline_artifact_digest"
            ),
            version(
                row, "candidate_version_id", "candidate_version_number",
                "candidate_artifact_digest"
            ),
            required(row, "policy_version_id", UUID.class),
            required(row, "policy_version", Long.class),
            row.get("recommendation", String.class),
            stringList(row.get("recommendation_reasons", String.class)),
            tree(row.get("recommendation_snapshot", String.class)),
            row.get("content_hash", String.class),
            row.get("metric_snapshot_hash", String.class),
            required(row, "aggregate_revision", Long.class),
            row.get("failure_code", String.class),
            required(row, "created_by", String.class),
            instant(row, "created_at"), instant(row, "updated_at"),
            nullableInstant(row, "ready_at"), decision
        );
    }

    private ItemView item(Row row) {
        return new ItemView(
            required(row, "id", UUID.class),
            EvidenceSource.valueOf(required(row, "source_type", String.class)),
            row.get("source_run_id", UUID.class),
            row.get("source_row_id", UUID.class),
            row.get("row_evaluation_id", UUID.class),
            required(row, "revision_item_id", UUID.class),
            required(row, "ordinal", Integer.class),
            required(row, "oracle_outcome", String.class),
            row.get("baseline_outcome", String.class),
            required(row, "candidate_outcome", String.class),
            required(row, "classification_code", String.class),
            row.get("transition_code", String.class),
            required(row, "candidate_correct", Boolean.class),
            row.get("baseline_correct", Boolean.class),
            tree(required(row, "input_snapshot", String.class)),
            tree(required(row, "oracle_snapshot", String.class)),
            tree(row.get("baseline_prediction", String.class)),
            tree(row.get("candidate_prediction", String.class)),
            row.get("baseline_status", String.class),
            row.get("candidate_status", String.class),
            row.get("baseline_error_code", String.class),
            row.get("candidate_error_code", String.class),
            required(row, "sample_weight", BigDecimal.class).doubleValue()
        );
    }

    private VersionView version(
        Row row,
        String id,
        String number,
        String digest
    ) {
        int value = required(row, number, Integer.class);
        return new VersionView(
            required(row, id, UUID.class), value,
            required(row, digest, String.class), "v" + value
        );
    }

    private VersionView nullableVersion(
        Row row,
        String id,
        String number,
        String digest
    ) {
        return row.get(id, UUID.class) == null
            ? null : version(row, id, number, digest);
    }

    private String itemFilter(String value) {
        if (value == null || value.isBlank()) return null;
        String code = value.trim().toUpperCase(java.util.Locale.ROOT);
        return switch (code) {
            case "REGRESSION", "REGRESSED" -> "T:REGRESSED";
            case "IMPROVEMENT", "IMPROVED" -> "T:IMPROVED";
            case "UNCHANGED_CORRECT", "STAYED_CORRECT" ->
                "T:STAYED_CORRECT";
            case "UNCHANGED_INCORRECT", "STAYED_INCORRECT" ->
                "T:STAYED_INCORRECT";
            case "MISSING", "ERROR" -> "O:" + code;
            case "TRUE_POSITIVE", "FALSE_POSITIVE", "TRUE_NEGATIVE",
                 "FALSE_NEGATIVE", "ABSTAINED" ->
                "C:" + code;
            default -> throw new IllegalArgumentException(
                "Unsupported evaluator quality item filter"
            );
        };
    }

    private JsonNode tree(String value) {
        if (value == null) return null;
        try {
            return mapper.readTree(value);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored evaluator quality JSON is invalid", error
            );
        }
    }

    private List<String> stringList(String value) {
        if (value == null) return List.of();
        try {
            return mapper.readValue(value, new TypeReference<List<String>>() { });
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored evaluator quality reason list is invalid", error
            );
        }
    }

    private static BigDecimal decimal(Row row, String column) {
        return row.get(column, BigDecimal.class);
    }

    private static java.time.Instant instant(Row row, String column) {
        return required(row, column, OffsetDateTime.class).toInstant();
    }

    private static java.time.Instant nullableInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }
}
