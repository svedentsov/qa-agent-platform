package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushMetricQueryPort;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ReviewState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SemanticState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.AggregateFacts;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.DashboardPayload;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.PushEvaluationFilter;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotDraft;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotIdentity;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSelection;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSource;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.StoredSnapshot;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotTokenRecord;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * PostgreSQL-only aggregation and bounded snapshot cache. No query loads the
 * filtered row population into application memory.
 */
@Repository
public class PostgresPushMetricQueryRepository
        implements PushMetricQueryPort {

    private static final String SOURCE_SQL = """
            SELECT run.project_id,
                   run.id AS run_id,
                   run.status,
                   run.run_type,
                   run.decision_version,
                   run.completed_at,
                   GREATEST(
                       run.completed_at,
                       COALESCE(
                           (
                               SELECT max(decision.created_at)
                                 FROM push_row_review_decisions decision
                                WHERE decision.project_id = run.project_id
                                  AND EXISTS (
                                      SELECT 1
                                        FROM push_row_evaluations evaluation
                                       WHERE evaluation.id =
                                           decision.row_evaluation_id
                                         AND evaluation.project_id =
                                             run.project_id
                                         AND evaluation.source_run_id = run.id
                                         AND evaluation
                                             .contributes_to_batch_verdict
                                  )
                           ),
                           run.completed_at
                       )
                   ) AS review_cutoff,
                   GREATEST(
                       run.completed_at,
                       COALESCE(
                           (
                               SELECT max(evaluation.completed_at)
                                 FROM push_row_evaluations evaluation
                                WHERE evaluation.project_id = run.project_id
                                  AND evaluation.source_run_id = run.id
                                  AND evaluation
                                      .contributes_to_batch_verdict
                           ),
                           run.completed_at
                       ),
                       COALESCE(
                           (
                               SELECT max(finding.created_at)
                                 FROM push_evaluation_findings finding
                                WHERE finding.project_id = run.project_id
                                  AND finding.run_id = run.id
                                  AND EXISTS (
                                      SELECT 1
                                        FROM push_row_evaluations evaluation
                                       WHERE evaluation.id =
                                           finding.row_evaluation_id
                                         AND evaluation.project_id =
                                             finding.project_id
                                         AND evaluation.source_run_id =
                                             finding.run_id
                                         AND evaluation
                                             .contributes_to_batch_verdict
                                  )
                           ),
                           run.completed_at
                       ),
                       COALESCE(
                           (
                               SELECT max(metric.created_at)
                                 FROM push_row_metric_results metric
                                WHERE metric.project_id = run.project_id
                                  AND metric.run_id = run.id
                           ),
                           run.completed_at
                       ),
                       COALESCE(
                           (
                               SELECT max(cluster.created_at)
                                 FROM push_evaluation_clusters cluster
                                WHERE cluster.project_id = run.project_id
                                  AND cluster.run_id = run.id
                           ),
                           run.completed_at
                       )
                   ) AS data_watermark,
                   run.config_fingerprint,
                   run.verdict AS system_batch_verdict,
                   run.total_rows
              FROM push_quality_product_runs_v1 run
             WHERE run.project_id = :projectId
               AND run.id = :runId
            """;

    private static final String FILTERED_CTE = """
            WITH parameters AS (
                SELECT CAST(:filterJson AS jsonb) AS filter
            ),
            source AS (
                SELECT run.id,
                       run.project_id,
                       run.status,
                       run.effective_source_state,
                       run.source_expires_at,
                       run.completed_at,
                       run.input_snapshot_json,
                       profile.platform_profile,
                       COALESCE(
                           profile.platform_profile
                               #>> '{providerLimitProfile,providerFamily}',
                           profile.platform_profile ->> 'providerFamily',
                           'UNSPECIFIED'
                       ) AS provider,
                       COALESCE(
                           run.input_snapshot_json ->> 'platform',
                           'UNKNOWN'
                       ) AS platform,
                       COALESCE(
                           (
                               profile.platform_profile
                                   #>> '{providerLimitProfile,titleGraphemeHardMax}'
                           )::integer,
                           (
                               profile.platform_profile
                                   ->> 'titleGraphemeHardMax'
                           )::integer
                       ) AS title_hard_max,
                       COALESCE(
                           (
                               profile.platform_profile
                                   #>> '{providerLimitProfile,descriptionGraphemeHardMax}'
                           )::integer,
                           (
                               profile.platform_profile
                                   ->> 'descriptionGraphemeHardMax'
                           )::integer
                       ) AS description_hard_max
                  FROM push_quality_product_runs_v1 run
                  JOIN push_evaluation_profiles profile
                    ON profile.id = run.profile_id
                   AND profile.project_id = run.project_id
                   AND profile.version = run.profile_version
                 WHERE run.project_id = :projectId
                   AND run.id = :runId
            ),
            base AS (
                SELECT snapshot.row_id,
                       snapshot.row_number,
                       snapshot.system_verdict,
                       snapshot.effective_verdict,
                       snapshot.quality_score,
                       snapshot.max_severity,
                       snapshot.requires_human_review,
                       snapshot.semantic_state,
                       snapshot.review_state,
                       snapshot.source_state,
                       snapshot.content_visibility,
                       snapshot.row_version,
                       snapshot.review_version,
                       snapshot.initial_row_evaluation_id,
                       snapshot.latest_row_evaluation_id,
                       snapshot.display_metrics_json,
                       snapshot.cluster_id,
                       snapshot.content_hash,
                       snapshot.row_updated_at AS updated_at,
                       snapshot.row_evaluation_id,
                       snapshot.revision_number,
                       snapshot.evaluation_status,
                       source.platform,
                       source.provider,
                       source.title_hard_max,
                       source.description_hard_max,
                       CASE
                           WHEN source.title_hard_max IS NULL
                            AND source.description_hard_max IS NULL
                           THEN NULL
                           ELSE LEAST(
                               COALESCE(
                                   source.title_hard_max
                                       - (
                                           snapshot.display_metrics_json
                                               ->> 'titleGraphemes'
                                       )::integer,
                                   2147483647
                               ),
                               COALESCE(
                                   source.description_hard_max
                                       - (
                                           snapshot.display_metrics_json
                                               ->> 'descriptionGraphemes'
                                       )::integer,
                                   2147483647
                               )
                           )
                       END AS provider_margin
                  FROM push_quality_product_row_snapshots_v1(
                           :projectId,
                           :runId,
                           :reviewCutoff
                       ) snapshot
                  JOIN source
                    ON source.id = snapshot.run_id
                   AND source.project_id = snapshot.project_id
            ),
            filtered AS (
                SELECT base.*
                  FROM base
                  CROSS JOIN parameters
                 WHERE (
                           COALESCE(
                               jsonb_array_length(
                                   parameters.filter -> 'systemVerdicts'
                               ),
                               0
                           ) = 0
                           OR base.system_verdict IN (
                               SELECT jsonb_array_elements_text(
                                   parameters.filter -> 'systemVerdicts'
                               )
                           )
                       )
                   AND (
                           COALESCE(
                               jsonb_array_length(
                                   parameters.filter -> 'effectiveVerdicts'
                               ),
                               0
                           ) = 0
                           OR base.effective_verdict IN (
                               SELECT jsonb_array_elements_text(
                                   parameters.filter -> 'effectiveVerdicts'
                               )
                           )
                       )
                   AND (
                           COALESCE(
                               jsonb_array_length(
                                   parameters.filter -> 'severities'
                               ),
                               0
                           ) = 0
                           OR base.max_severity IN (
                               SELECT jsonb_array_elements_text(
                                   parameters.filter -> 'severities'
                               )
                           )
                       )
                   AND (
                           NOT parameters.filter ? 'minimumScore'
                           OR base.quality_score >= (
                               parameters.filter ->> 'minimumScore'
                           )::numeric
                       )
                   AND (
                           NOT parameters.filter ? 'maximumScore'
                           OR base.quality_score <= (
                               parameters.filter ->> 'maximumScore'
                           )::numeric
                       )
                   AND (
                           COALESCE(
                               jsonb_array_length(
                                   parameters.filter -> 'ruleCodes'
                               ),
                               0
                           ) = 0
                           OR EXISTS (
                               SELECT 1
                                 FROM push_evaluation_findings finding
                                WHERE finding.project_id = :projectId
                                  AND finding.run_id = :runId
                                  AND finding.row_id = base.row_id
                                  AND finding.row_evaluation_id =
                                      base.row_evaluation_id
                                  AND finding.created_at <= :dataWatermark
                                  AND finding.rule_code IN (
                                      SELECT jsonb_array_elements_text(
                                          parameters.filter -> 'ruleCodes'
                                      )
                                  )
                           )
                       )
                   AND (
                           COALESCE(
                               jsonb_array_length(
                                   parameters.filter -> 'clusterIds'
                               ),
                               0
                           ) = 0
                           OR base.cluster_id::text IN (
                               SELECT jsonb_array_elements_text(
                                   parameters.filter -> 'clusterIds'
                               )
                           )
                       )
                   AND (
                           COALESCE(
                               jsonb_array_length(
                                   parameters.filter -> 'semanticStates'
                               ),
                               0
                           ) = 0
                           OR base.semantic_state IN (
                               SELECT jsonb_array_elements_text(
                                   parameters.filter -> 'semanticStates'
                               )
                           )
                       )
                   AND (
                           COALESCE(
                               jsonb_array_length(
                                   parameters.filter -> 'reviewStates'
                               ),
                               0
                           ) = 0
                           OR base.review_state IN (
                               SELECT jsonb_array_elements_text(
                                   parameters.filter -> 'reviewStates'
                               )
                           )
                       )
                   AND (
                           COALESCE(
                               jsonb_array_length(
                                   parameters.filter -> 'platforms'
                               ),
                               0
                           ) = 0
                           OR upper(base.platform) IN (
                               SELECT jsonb_array_elements_text(
                                   parameters.filter -> 'platforms'
                               )
                           )
                       )
                   AND (
                           COALESCE(
                               jsonb_array_length(
                                   parameters.filter -> 'providers'
                               ),
                               0
                           ) = 0
                           OR upper(base.provider) IN (
                               SELECT jsonb_array_elements_text(
                                   parameters.filter -> 'providers'
                               )
                           )
                       )
                   AND (
                           NOT parameters.filter ? 'duplicates'
                           OR (
                               COALESCE(
                                   (
                                       base.display_metrics_json
                                           ->> 'exactContentGroupSize'
                                   )::integer,
                                   1
                               ) > 1
                           ) = (
                               parameters.filter ->> 'duplicates'
                           )::boolean
                       )
                   AND (
                           NOT parameters.filter ? 'outliers'
                           OR (
                               base.quality_score < 65
                               OR base.effective_verdict = 'BLOCK'
                           ) = (
                               parameters.filter ->> 'outliers'
                           )::boolean
                       )
                   AND (
                           COALESCE(
                               jsonb_array_length(
                                   parameters.filter -> 'languages'
                               ),
                               0
                           ) = 0
                           OR EXISTS (
                               SELECT 1
                                 FROM push_row_metric_results metric
                                WHERE metric.project_id = :projectId
                                  AND metric.run_id = :runId
                                  AND metric.row_id = base.row_id
                                  AND metric.row_evaluation_id =
                                      base.row_evaluation_id
                                  AND metric.created_at <= :dataWatermark
                                  AND metric.metric_key =
                                      'detected_language_distribution'
                                  AND metric.status = 'AVAILABLE'
                                  AND lower(metric.text_value) IN (
                                      SELECT jsonb_array_elements_text(
                                          parameters.filter -> 'languages'
                                      )
                                  )
                           )
                       )
                   AND (
                           COALESCE(
                               jsonb_array_length(
                                   parameters.filter -> 'claimTypes'
                               ),
                               0
                           ) = 0
                           OR EXISTS (
                               SELECT 1
                                 FROM push_row_metric_results metric
                                WHERE metric.project_id = :projectId
                                  AND metric.run_id = :runId
                                  AND metric.row_id = base.row_id
                                  AND metric.row_evaluation_id =
                                      base.row_evaluation_id
                                  AND metric.created_at <= :dataWatermark
                                  AND metric.metric_key =
                                      'claim_type_distribution'
                                  AND metric.status = 'AVAILABLE'
                                  AND metric.text_value IN (
                                      SELECT jsonb_array_elements_text(
                                          parameters.filter -> 'claimTypes'
                                      )
                                  )
                           )
                       )
            )
            """;

    private static final String AGGREGATE_SQL = FILTERED_CTE + """
            SELECT (SELECT count(*) FROM base) AS total_population,
                   (SELECT count(*) FROM filtered) AS filtered_population,
                   :systemBatchVerdict AS system_batch_verdict,
                   (
                       SELECT effective_verdict
                         FROM base
                        ORDER BY CASE effective_verdict
                            WHEN 'BLOCK' THEN 4
                            WHEN 'REVIEW' THEN 3
                            WHEN 'WARN' THEN 2
                            WHEN 'PASS' THEN 1
                            ELSE 0
                        END DESC
                        LIMIT 1
                   ) AS effective_batch_verdict,
                   jsonb_build_object(
                       'averageScore', (
                           SELECT avg(quality_score) FROM filtered
                       ),
                       'readyRows', (
                           SELECT count(*) FROM filtered
                            WHERE effective_verdict IN ('PASS', 'WARN')
                       ),
                       'reviewRows', (
                           SELECT count(*) FROM filtered
                            WHERE effective_verdict = 'REVIEW'
                       ),
                       'blockedRows', (
                           SELECT count(*) FROM filtered
                            WHERE effective_verdict = 'BLOCK'
                       ),
                       'rowVerdicts', COALESCE((
                           SELECT jsonb_object_agg(
                               effective_verdict,
                               item_count
                               ORDER BY effective_verdict
                           )
                             FROM (
                                 SELECT effective_verdict,
                                        count(*) AS item_count
                                   FROM filtered
                                  GROUP BY effective_verdict
                             ) verdict_counts
                       ), '{}'::jsonb),
                       'findingSeverities', COALESCE((
                           SELECT jsonb_object_agg(
                               severity,
                               item_count
                               ORDER BY severity
                           )
                             FROM (
                                 SELECT finding.severity,
                                        count(*) AS item_count
                                   FROM push_evaluation_findings finding
                                   JOIN filtered
                                     ON filtered.row_id = finding.row_id
                                    AND filtered.row_evaluation_id =
                                        finding.row_evaluation_id
                                  WHERE finding.project_id = :projectId
                                    AND finding.run_id = :runId
                                    AND finding.created_at <= :dataWatermark
                                  GROUP BY finding.severity
                             ) severity_counts
                       ), '{}'::jsonb),
                       'issueCodes', COALESCE((
                           SELECT jsonb_object_agg(
                               rule_code,
                               item_count
                               ORDER BY rule_code
                           )
                             FROM (
                                 SELECT finding.rule_code,
                                        count(*) AS item_count
                                   FROM push_evaluation_findings finding
                                   JOIN filtered
                                     ON filtered.row_id = finding.row_id
                                    AND filtered.row_evaluation_id =
                                        finding.row_evaluation_id
                                  WHERE finding.project_id = :projectId
                                    AND finding.run_id = :runId
                                    AND finding.created_at <= :dataWatermark
                                  GROUP BY finding.rule_code
                             ) issue_counts
                       ), '{}'::jsonb),
                       'hardGateRules', COALESCE((
                           SELECT jsonb_object_agg(
                               rule_code,
                               item_count
                               ORDER BY rule_code
                           )
                             FROM (
                                 SELECT finding.rule_code,
                                        count(*) AS item_count
                                   FROM push_evaluation_findings finding
                                   JOIN filtered
                                     ON filtered.row_id = finding.row_id
                                    AND filtered.row_evaluation_id =
                                        finding.row_evaluation_id
                                  WHERE finding.project_id = :projectId
                                    AND finding.run_id = :runId
                                    AND finding.created_at <= :dataWatermark
                                    AND finding.source = 'DETERMINISTIC'
                                    AND finding.severity = 'CRITICAL'
                                  GROUP BY finding.rule_code
                             ) hard_gate_counts
                       ), '{}'::jsonb),
                       'quantiles', (
                           SELECT jsonb_build_object(
                               'p10', percentile_cont(0.10)
                                   WITHIN GROUP (ORDER BY quality_score),
                               'p50', percentile_cont(0.50)
                                   WITHIN GROUP (ORDER BY quality_score),
                               'p90', percentile_cont(0.90)
                                   WITHIN GROUP (ORDER BY quality_score),
                               'sampleCount', count(quality_score)
                           )
                             FROM filtered
                       ),
                       'scoreHistogram', (
                           SELECT jsonb_build_array(
                               count(*) FILTER (
                                   WHERE quality_score >= 0
                                     AND quality_score < 50
                               ),
                               count(*) FILTER (
                                   WHERE quality_score >= 50
                                     AND quality_score < 65
                               ),
                               count(*) FILTER (
                                   WHERE quality_score >= 65
                                     AND quality_score < 80
                               ),
                               count(*) FILTER (
                                   WHERE quality_score >= 80
                                     AND quality_score < 90
                               ),
                               count(*) FILTER (
                                   WHERE quality_score >= 90
                                     AND quality_score <= 100
                               )
                           )
                             FROM filtered
                       ),
                       'titleHistogram', (
                           SELECT jsonb_build_array(
                               count(*) FILTER (
                                   WHERE title_value >= 0
                                     AND title_value < 20
                               ),
                               count(*) FILTER (
                                   WHERE title_value >= 20
                                     AND title_value < 40
                               ),
                               count(*) FILTER (
                                   WHERE title_value >= 40
                                     AND title_value < 60
                               ),
                               count(*) FILTER (
                                   WHERE title_value >= 60
                                     AND title_value < 80
                               ),
                               count(*) FILTER (
                                   WHERE title_value >= 80
                                     AND title_value < 120
                               ),
                               count(*) FILTER (
                                   WHERE title_value >= 120
                               )
                           )
                             FROM (
                                 SELECT (
                                     display_metrics_json
                                         ->> 'titleGraphemes'
                                 )::integer AS title_value
                                   FROM filtered
                                  WHERE display_metrics_json
                                      ? 'titleGraphemes'
                             ) title_values
                       ),
                       'titleEvaluated', (
                           SELECT count(*) FROM filtered
                            WHERE display_metrics_json ? 'titleGraphemes'
                       ),
                       'descriptionHistogram', (
                           SELECT jsonb_build_array(
                               count(*) FILTER (
                                   WHERE description_value >= 0
                                     AND description_value < 50
                               ),
                               count(*) FILTER (
                                   WHERE description_value >= 50
                                     AND description_value < 100
                               ),
                               count(*) FILTER (
                                   WHERE description_value >= 100
                                     AND description_value < 150
                               ),
                               count(*) FILTER (
                                   WHERE description_value >= 150
                                     AND description_value < 200
                               ),
                               count(*) FILTER (
                                   WHERE description_value >= 200
                                     AND description_value < 240
                               ),
                               count(*) FILTER (
                                   WHERE description_value >= 240
                               )
                           )
                             FROM (
                                 SELECT (
                                     display_metrics_json
                                         ->> 'descriptionGraphemes'
                                 )::integer AS description_value
                                   FROM filtered
                                  WHERE display_metrics_json
                                      ? 'descriptionGraphemes'
                             ) description_values
                       ),
                       'descriptionEvaluated', (
                           SELECT count(*) FROM filtered
                            WHERE display_metrics_json
                                ? 'descriptionGraphemes'
                       ),
                       'providerMarginHistogram', (
                           SELECT jsonb_build_array(
                               count(*) FILTER (WHERE provider_margin < 0),
                               count(*) FILTER (
                                   WHERE provider_margin >= 0
                                     AND provider_margin < 10
                               ),
                               count(*) FILTER (
                                   WHERE provider_margin >= 10
                                     AND provider_margin < 25
                               ),
                               count(*) FILTER (
                                   WHERE provider_margin >= 25
                                     AND provider_margin < 50
                               ),
                               count(*) FILTER (
                                   WHERE provider_margin >= 50
                               )
                           )
                             FROM filtered
                            WHERE provider_margin IS NOT NULL
                       ),
                       'providerMarginEvaluated', (
                           SELECT count(*) FROM filtered
                            WHERE provider_margin IS NOT NULL
                       ),
                       'exactDuplicateRows', (
                           SELECT count(*) FROM filtered
                            WHERE COALESCE(
                                (
                                    display_metrics_json
                                        ->> 'exactContentGroupSize'
                                )::integer,
                                1
                            ) > 1
                       ),
                       'clusteringStatus', COALESCE((
                           SELECT receipt.status
                             FROM push_semantic_clustering_runs receipt
                            WHERE receipt.project_id = :projectId
                              AND receipt.run_id = :runId
                       ), 'NOT_CONFIGURED'),
                       'clusteringFailureCode', (
                           SELECT receipt.failure_code
                             FROM push_semantic_clustering_runs receipt
                            WHERE receipt.project_id = :projectId
                              AND receipt.run_id = :runId
                       ),
                       'nearDuplicateRows', (
                           SELECT count(*)
                             FROM filtered population
                             JOIN push_semantic_cluster_memberships
                                  membership
                               ON membership.project_id = :projectId
                              AND membership.run_id = :runId
                              AND membership.row_id =
                                  population.row_id
                            WHERE membership.semantic_near_duplicate
                       ),
                       'effectiveVariantCount', (
                           SELECT exp(-sum(
                                      cluster_share
                                          * ln(cluster_share)
                                  ))
                             FROM (
                                 SELECT count(*)::numeric
                                        / NULLIF(
                                            (SELECT count(*)
                                               FROM filtered),
                                            0
                                        )::numeric AS cluster_share
                                   FROM filtered
                                  WHERE cluster_id IS NOT NULL
                                  GROUP BY cluster_id
                             ) cluster_shares
                       ),
                       'clusteredRows', (
                           SELECT count(*) FROM filtered
                            WHERE cluster_id IS NOT NULL
                       ),
                       'clusterCount', (
                           SELECT count(DISTINCT cluster_id)
                             FROM filtered
                            WHERE cluster_id IS NOT NULL
                       ),
                       'topClusterRows', (
                           SELECT COALESCE(max(cluster_count), 0)
                             FROM (
                                 SELECT count(*) AS cluster_count
                                   FROM filtered
                                  WHERE cluster_id IS NOT NULL
                                  GROUP BY cluster_id
                             ) cluster_counts
                       ),
                       'clusterSizeHistogram', (
                           SELECT jsonb_build_array(
                               count(*) FILTER (
                                   WHERE cluster_count = 1
                               ),
                               count(*) FILTER (
                                   WHERE cluster_count BETWEEN 2 AND 5
                               ),
                               count(*) FILTER (
                                   WHERE cluster_count BETWEEN 6 AND 10
                               ),
                               count(*) FILTER (
                                   WHERE cluster_count BETWEEN 11 AND 25
                               ),
                               count(*) FILTER (
                                   WHERE cluster_count > 25
                               )
                           )
                             FROM (
                                 SELECT count(*) AS cluster_count
                                   FROM filtered
                                  WHERE cluster_id IS NOT NULL
                                  GROUP BY cluster_id
                             ) cluster_counts
                       ),
                       'qualityDimensions', COALESCE((
                           SELECT jsonb_object_agg(
                               dimension_code,
                               average_value
                               ORDER BY dimension_code
                           )
                             FROM (
                                 SELECT dimension.key AS dimension_code,
                                        avg(dimension.value::numeric)
                                            AS average_value
                                   FROM filtered,
                                        LATERAL jsonb_each_text(
                                            filtered.display_metrics_json
                                                -> 'dimensions'
                                        ) dimension
                                  GROUP BY dimension.key
                             ) dimension_values
                       ), '{}'::jsonb),
                       'outlierRows', (
                           SELECT count(*) FROM filtered
                            WHERE quality_score < 65
                               OR effective_verdict = 'BLOCK'
                       )
                   ) AS facts
            """;

    private static final String ROWS_SQL = FILTERED_CTE + """
            , row_count AS (
                SELECT count(*) AS total_items FROM filtered
            ),
            row_page AS (
                SELECT filtered.*,
                       latest.id AS selected_latest_evaluation_id,
                       latest.revision_number AS latest_revision_number,
                       latest.status AS latest_revision_status
                  FROM filtered
                  LEFT JOIN LATERAL (
                      SELECT candidate.id,
                             candidate.revision_number,
                             candidate.status
                        FROM push_row_evaluations candidate
                       WHERE candidate.project_id = :projectId
                         AND candidate.source_run_id = :runId
                         AND candidate.source_row_id = filtered.row_id
                         AND candidate.created_at <= :dataWatermark
                       ORDER BY candidate.revision_number DESC,
                                candidate.created_at DESC,
                                candidate.id DESC
                       LIMIT 1
                  ) latest ON TRUE
                 ORDER BY filtered.row_number, filtered.row_id
                 LIMIT :limit OFFSET :offset
            )
            SELECT :runId AS run_id,
                   row_count.total_items,
                   row_page.*
              FROM row_count
              LEFT JOIN row_page ON TRUE
             ORDER BY row_page.row_number NULLS LAST,
                      row_page.row_id NULLS LAST
            """;
    private static final String ROW_IDS_SQL = FILTERED_CTE + """
            SELECT filtered.row_id
              FROM filtered
             WHERE filtered.row_number > :afterRowNumber
             ORDER BY filtered.row_number, filtered.row_id
             LIMIT :limit
            """;

    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    private final ObjectMapper objectMapper;

    public PostgresPushMetricQueryRepository(
            DatabaseClient database,
            ReactiveTransactionManager transactionManager,
            ObjectMapper objectMapper
    ) {
        this.database = database;
        this.transactions = TransactionalOperator.create(transactionManager);
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Instant> databaseTime() {
        return database.sql("""
                        SELECT statement_timestamp() AS database_time
                        """)
                .map((row, metadata) ->
                        requiredInstant(row, "database_time"))
                .one();
    }

    @Override
    public Mono<SnapshotSource> loadSource(
            UUID projectId,
            UUID runId
    ) {
        return database.sql(SOURCE_SQL)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> new SnapshotSource(
                        row.get("project_id", UUID.class),
                        row.get("run_id", UUID.class),
                        requiredEnum(row, "status", RunStatus.class),
                        requiredEnum(row, "run_type", RunType.class),
                        requiredLong(row, "decision_version"),
                        requiredInstant(row, "completed_at"),
                        requiredInstant(row, "review_cutoff"),
                        requiredInstant(row, "data_watermark"),
                        row.get("config_fingerprint", String.class),
                        row.get("system_batch_verdict", String.class),
                        requiredLong(row, "total_rows")
                ))
                .one();
    }

    @Override
    public Mono<AggregateFacts> aggregate(
            SnapshotSource source,
            PushEvaluationFilter filter
    ) {
        return filtered(database.sql(AGGREGATE_SQL), source, filter)
                .bind(
                        "systemBatchVerdict",
                        source.systemBatchVerdict()
                )
                .map((row, metadata) -> new AggregateFacts(
                        requiredLong(row, "total_population"),
                        requiredLong(row, "filtered_population"),
                        row.get("system_batch_verdict", String.class),
                        row.get("effective_batch_verdict", String.class),
                        jsonNode(row.get("facts"))
                ))
                .one();
    }

    @Override
    public Mono<StoredSnapshot> findByIdentity(
            SnapshotIdentity identity
    ) {
        return database.sql("""
                        UPDATE push_dashboard_snapshots
                           SET last_accessed_at = LEAST(
                               statement_timestamp(),
                               expires_at
                           )
                         WHERE id = (
                             SELECT id
                               FROM push_dashboard_snapshots
                              WHERE project_id = :projectId
                                AND run_id = :runId
                                AND decision_version = :decisionVersion
                                AND review_cutoff = :reviewCutoff
                                AND data_watermark = :dataWatermark
                                AND config_fingerprint = :configFingerprint
                                AND filter_fingerprint = :filterFingerprint
                                AND metric_catalog_version = :catalogVersion
                                AND metric_definition_version =
                                    :definitionVersion
                                AND expires_at > statement_timestamp()
                              ORDER BY created_at DESC, id DESC
                              LIMIT 1
                         )
                        RETURNING *,
                                  statement_timestamp() AS database_time
                        """)
                .bind("projectId", identity.projectId())
                .bind("runId", identity.runId())
                .bind("decisionVersion", identity.decisionVersion())
                .bind(
                        "reviewCutoff",
                        timestamp(identity.reviewCutoff())
                )
                .bind("dataWatermark", timestamp(identity.dataWatermark()))
                .bind(
                        "configFingerprint",
                        identity.configFingerprint()
                )
                .bind(
                        "filterFingerprint",
                        identity.filterFingerprint()
                )
                .bind(
                        "catalogVersion",
                        identity.metricCatalogVersion()
                )
                .bind(
                        "definitionVersion",
                        identity.metricDefinitionVersion()
                )
                .map((row, metadata) -> mapSnapshot(row))
                .one();
    }

    public Mono<StoredSnapshot> findByTokenHash(String tokenHash) {
        Mono<StoredSnapshot> active = database.sql("""
                        UPDATE push_dashboard_snapshots
                           SET last_accessed_at = LEAST(
                               statement_timestamp(),
                               expires_at
                           )
                         WHERE opaque_token_hash = :tokenHash
                           AND expires_at > statement_timestamp()
                        RETURNING *,
                                  statement_timestamp() AS database_time
                        """)
                .bind("tokenHash", tokenHash)
                .map((row, metadata) -> mapSnapshot(row))
                .one();
        return active.switchIfEmpty(database.sql("""
                        SELECT snapshot.*,
                               statement_timestamp() AS database_time
                          FROM push_dashboard_snapshots snapshot
                         WHERE snapshot.opaque_token_hash = :tokenHash
                        """)
                .bind("tokenHash", tokenHash)
                .map((row, metadata) -> mapSnapshot(row))
                .one());
    }

    @Override
    public Mono<SnapshotTokenRecord> findToken(String tokenHash) {
        return database.sql("""
                        SELECT token.*,
                               statement_timestamp() AS database_time
                          FROM push_dashboard_snapshot_tokens token
                         WHERE token.opaque_token_hash = :tokenHash
                        """)
                .bind("tokenHash", tokenHash)
                .map((row, metadata) -> mapToken(row))
                .one();
    }

    @Override
    public Mono<StoredSnapshot> createOrLoad(SnapshotDraft draft) {
        String lockIdentity = draft.identity().canonicalIdentity();
        Mono<StoredSnapshot> operation = database.sql("""
                        SELECT pg_advisory_xact_lock(
                            hashtextextended(:lockIdentity, 0)
                        ) AS locked
                        """)
                .bind("lockIdentity", lockIdentity)
                .map((row, metadata) -> Boolean.TRUE)
                .one()
                .then(cleanupExpiredTokens(draft.identity()))
                .then(cleanupCache(draft.identity()))
                .then(findByIdentity(draft.identity()))
                .switchIfEmpty(Mono.defer(() -> insertSnapshot(draft)))
                .flatMap(snapshot -> persistToken(snapshot)
                        .thenReturn(snapshot));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<RowsPage> findRows(
            SnapshotSelection selection,
            int page,
            int size
    ) {
        if (page < 0 || size < 1 || size > 200) {
            return Mono.error(new IllegalArgumentException(
                    "invalid Push Quality row page"
            ));
        }
        return filtered(
                        database.sql(ROWS_SQL),
                        new SnapshotSource(
                                selection.projectId(),
                                selection.runId(),
                                RunStatus.COMPLETED,
                                RunType.INITIAL,
                                selection.decisionVersion(),
                                selection.reviewCutoff(),
                                selection.reviewCutoff(),
                                selection.dataWatermark(),
                                selection.configFingerprint(),
                                null,
                                0
                        ),
                        selection.filter()
                )
                .bind("limit", size)
                .bind("offset", Math.multiplyExact(page, size))
                .map((row, metadata) -> new RowRecord(
                        requiredLong(row, "total_items"),
                        row.get("row_id", UUID.class) == null
                                ? null
                                : mapRow(row)
                ))
                .all()
                .collectList()
                .flatMap(rows -> {
                    if (rows.isEmpty()) {
                        return Mono.empty();
                    }
                    long total = rows.getFirst().totalItems();
                    List<RowItem> items = rows.stream()
                            .map(RowRecord::item)
                            .filter(java.util.Objects::nonNull)
                            .toList();
                    long pages = total / size
                            + (total % size == 0 ? 0 : 1);
                    return Mono.just(new RowsPage(
                            selection.runId(),
                            page,
                            size,
                            total,
                            pages,
                            items
                    ));
                });
    }

    @Override
    public Mono<List<UUID>> findRowIds(
            SnapshotSelection selection,
            int afterRowNumber,
            int limit
    ) {
        if (afterRowNumber < 0 || limit < 1 || limit > 500) {
            return Mono.error(new IllegalArgumentException(
                    "invalid Push Quality row ID page"
            ));
        }
        SnapshotSource source = new SnapshotSource(
                selection.projectId(),
                selection.runId(),
                RunStatus.COMPLETED,
                RunType.INITIAL,
                selection.decisionVersion(),
                selection.reviewCutoff(),
                selection.reviewCutoff(),
                selection.dataWatermark(),
                selection.configFingerprint(),
                null,
                0
        );
        return filtered(
                        database.sql(ROW_IDS_SQL),
                        source,
                        selection.filter()
                )
                .bind("afterRowNumber", afterRowNumber)
                .bind("limit", limit)
                .map((row, metadata) -> row.get("row_id", UUID.class))
                .all()
                .collectList();
    }

    @Override
    public Mono<List<SnapshotSource>> loadTrendSources(
            UUID projectId,
            String profileReference,
            Instant from,
            Instant to
    ) {
        return loadTrendSources(projectId, profileReference, from, to, null);
    }

    @Override
    public Mono<List<SnapshotSource>> loadTrendSources(
            UUID projectId,
            String profileReference,
            Instant from,
            Instant to,
            String auditApiVersion
    ) {
        if (auditApiVersion != null && !"V1".equals(auditApiVersion)) {
            return Mono.error(new IllegalArgumentException(
                    "Push audit API version must be V1"
            ));
        }
        DatabaseClient.GenericExecuteSpec query = database.sql("""
                        SELECT run.id
                          FROM push_quality_product_runs_v1_api run
                          JOIN push_evaluation_profiles profile
                            ON profile.id = run.profile_id
                           AND profile.project_id = run.project_id
                           AND profile.version = run.profile_version
                         WHERE run.project_id = :projectId
                           AND run.status = 'COMPLETED'
                           AND run.completed_at >= :from
                            AND run.completed_at <= :to
                            AND (
                                :apiVersion IS NULL
                                OR run.audit_api_version = :apiVersion
                            )
                           AND run.run_type IN (
                               'INITIAL', 'FULL_RESCORE', 'ROW_CORRECTION'
                           )
                           AND (
                               :profileReference IS NULL
                               OR run.profile_id::text = :profileReference
                               OR lower(profile.name) =
                                   lower(:profileReference)
                           )
                         ORDER BY run.completed_at, run.id
                        """)
                .bind("projectId", projectId)
                .bind("from", timestamp(from))
                .bind("to", timestamp(to));
        query = profileReference == null
                ? query.bindNull("profileReference", String.class)
                : query.bind("profileReference", profileReference);
        query = auditApiVersion == null
                ? query.bindNull("apiVersion", String.class)
                : query.bind("apiVersion", auditApiVersion);
        return query
                .map((row, metadata) -> row.get("id", UUID.class))
                .all()
                .concatMap(runId -> loadSource(projectId, runId))
                .collectList();
    }

    private Mono<Void> cleanupCache(SnapshotIdentity identity) {
        Mono<Long> expired = database.sql("""
                        DELETE FROM push_dashboard_snapshots
                         WHERE project_id = :projectId
                           AND run_id = :runId
                           AND expires_at <= statement_timestamp()
                        """)
                .bind("projectId", identity.projectId())
                .bind("runId", identity.runId())
                .fetch()
                .rowsUpdated();
        Mono<Long> bounded = database.sql("""
                        DELETE FROM push_dashboard_snapshots
                         WHERE id IN (
                             SELECT id
                               FROM push_dashboard_snapshots
                              WHERE project_id = :projectId
                                AND run_id = :runId
                              ORDER BY last_accessed_at DESC, id DESC
                              OFFSET 99
                         )
                        """)
                .bind("projectId", identity.projectId())
                .bind("runId", identity.runId())
                .fetch()
                .rowsUpdated();
        return expired.then(bounded).then();
    }

    private Mono<Void> cleanupExpiredTokens(SnapshotIdentity identity) {
        return database.sql("""
                        DELETE FROM push_dashboard_snapshot_tokens
                         WHERE project_id = :projectId
                           AND run_id = :runId
                           AND expires_at <= statement_timestamp()
                        """)
                .bind("projectId", identity.projectId())
                .bind("runId", identity.runId())
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> persistToken(StoredSnapshot snapshot) {
        SnapshotIdentity identity = snapshot.identity();
        Mono<Long> inserted = database.sql("""
                        INSERT INTO push_dashboard_snapshot_tokens (
                            opaque_token_hash, project_id, run_id,
                            decision_version, review_cutoff, data_watermark,
                            config_fingerprint, filter_fingerprint,
                            metric_catalog_version,
                            metric_definition_version,
                            filter_json, filtered_population,
                            created_at, expires_at
                        ) VALUES (
                            :tokenHash, :projectId, :runId,
                            :decisionVersion, :reviewCutoff, :dataWatermark,
                            :configFingerprint, :filterFingerprint,
                            :catalogVersion, :definitionVersion,
                            CAST(:filterJson AS jsonb), :filteredPopulation,
                            :createdAt, :expiresAt
                        )
                        ON CONFLICT (opaque_token_hash) DO NOTHING
                        """)
                .bind("tokenHash", snapshot.tokenHash())
                .bind("projectId", identity.projectId())
                .bind("runId", identity.runId())
                .bind("decisionVersion", identity.decisionVersion())
                .bind(
                        "reviewCutoff",
                        timestamp(identity.reviewCutoff())
                )
                .bind(
                        "dataWatermark",
                        timestamp(identity.dataWatermark())
                )
                .bind(
                        "configFingerprint",
                        identity.configFingerprint()
                )
                .bind(
                        "filterFingerprint",
                        identity.filterFingerprint()
                )
                .bind(
                        "catalogVersion",
                        identity.metricCatalogVersion()
                )
                .bind(
                        "definitionVersion",
                        identity.metricDefinitionVersion()
                )
                .bind(
                        "filterJson",
                        json(snapshot.payload().appliedFilters())
                )
                .bind(
                        "filteredPopulation",
                        snapshot.payload().filteredPopulation()
                )
                .bind("createdAt", timestamp(snapshot.createdAt()))
                .bind("expiresAt", timestamp(snapshot.expiresAt()))
                .fetch()
                .rowsUpdated();
        return inserted.then(findToken(snapshot.tokenHash()))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Push dashboard snapshot token was not persisted"
                )))
                .flatMap(token -> token.identity().equals(identity)
                                && token.filteredPopulation()
                                == snapshot.payload().filteredPopulation()
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Push dashboard snapshot token collision"
                        )));
    }

    private Mono<StoredSnapshot> insertSnapshot(SnapshotDraft draft) {
        SnapshotIdentity identity = draft.identity();
        return database.sql("""
                        INSERT INTO push_dashboard_snapshots (
                            id, opaque_token_hash, project_id, run_id,
                            decision_version, review_cutoff, data_watermark,
                            config_fingerprint, filter_fingerprint,
                            metric_catalog_version,
                            metric_definition_version,
                            etag, aggregate_payload,
                            created_at, expires_at, last_accessed_at
                        ) VALUES (
                            :id, :tokenHash, :projectId, :runId,
                            :decisionVersion, :reviewCutoff, :dataWatermark,
                            :configFingerprint, :filterFingerprint,
                            :catalogVersion, :definitionVersion,
                            :etag, CAST(:payload AS jsonb),
                            :createdAt, :expiresAt, :createdAt
                        )
                        RETURNING *,
                                  statement_timestamp() AS database_time
                        """)
                .bind("id", draft.id())
                .bind("tokenHash", draft.tokenHash())
                .bind("projectId", identity.projectId())
                .bind("runId", identity.runId())
                .bind("decisionVersion", identity.decisionVersion())
                .bind("reviewCutoff", timestamp(identity.reviewCutoff()))
                .bind("dataWatermark", timestamp(identity.dataWatermark()))
                .bind(
                        "configFingerprint",
                        identity.configFingerprint()
                )
                .bind(
                        "filterFingerprint",
                        identity.filterFingerprint()
                )
                .bind(
                        "catalogVersion",
                        identity.metricCatalogVersion()
                )
                .bind(
                        "definitionVersion",
                        identity.metricDefinitionVersion()
                )
                .bind("etag", draft.etag())
                .bind("payload", json(draft.payload()))
                .bind("createdAt", timestamp(draft.createdAt()))
                .bind("expiresAt", timestamp(draft.expiresAt()))
                .map((row, metadata) -> mapSnapshot(row))
                .one();
    }

    private DatabaseClient.GenericExecuteSpec filtered(
            DatabaseClient.GenericExecuteSpec spec,
            SnapshotSource source,
            PushEvaluationFilter filter
    ) {
        return spec.bind("filterJson", json(filter.asMap()))
                .bind("projectId", source.projectId())
                .bind("runId", source.runId())
                .bind(
                        "dataWatermark",
                        timestamp(source.dataWatermark())
                )
                .bind(
                        "reviewCutoff",
                        timestamp(source.reviewCutoff())
                );
    }

    private StoredSnapshot mapSnapshot(Row row) {
        SnapshotIdentity identity = new SnapshotIdentity(
                row.get("project_id", UUID.class),
                row.get("run_id", UUID.class),
                requiredLong(row, "decision_version"),
                requiredInstant(row, "review_cutoff"),
                requiredInstant(row, "data_watermark"),
                row.get("config_fingerprint", String.class),
                row.get("filter_fingerprint", String.class),
                row.get("metric_catalog_version", String.class),
                row.get("metric_definition_version", String.class)
        );
        try {
            DashboardPayload payload = objectMapper.treeToValue(
                    jsonNode(row.get("aggregate_payload")),
                    DashboardPayload.class
            );
            return new StoredSnapshot(
                    row.get("id", UUID.class),
                    row.get("opaque_token_hash", String.class),
                    identity,
                    row.get("etag", String.class),
                    payload,
                    requiredInstant(row, "created_at"),
                    requiredInstant(row, "expires_at"),
                    requiredInstant(row, "database_time")
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Stored Push dashboard snapshot is invalid",
                    exception
            );
        }
    }

    private SnapshotTokenRecord mapToken(Row row) {
        SnapshotIdentity identity = new SnapshotIdentity(
                row.get("project_id", UUID.class),
                row.get("run_id", UUID.class),
                requiredLong(row, "decision_version"),
                requiredInstant(row, "review_cutoff"),
                requiredInstant(row, "data_watermark"),
                row.get("config_fingerprint", String.class),
                row.get("filter_fingerprint", String.class),
                row.get("metric_catalog_version", String.class),
                row.get("metric_definition_version", String.class)
        );
        try {
            PushEvaluationFilter filter = objectMapper.treeToValue(
                    jsonNode(row.get("filter_json")),
                    PushEvaluationFilter.class
            );
            return new SnapshotTokenRecord(
                    row.get("opaque_token_hash", String.class),
                    identity,
                    filter,
                    requiredLong(row, "filtered_population"),
                    requiredInstant(row, "created_at"),
                    requiredInstant(row, "expires_at"),
                    requiredInstant(row, "database_time")
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Stored Push dashboard snapshot token is invalid",
                    exception
            );
        }
    }

    private RowItem mapRow(Row row) {
        SourceState sourceState = requiredEnum(
                row,
                "source_state",
                SourceState.class
        );
        ContentVisibility visibility = requiredEnum(
                row,
                "content_visibility",
                ContentVisibility.class
        );
        UUID clusterId = row.get("cluster_id", UUID.class);
        JsonNode displayMetrics = jsonNode(
                row.get("display_metrics_json")
        );
        int clusterSize = displayMetrics.path(
                "semanticClusterSize"
        ).asInt(clusterId == null ? 0 : 1);
        boolean semanticNearDuplicate = displayMetrics.path(
                "semanticNearDuplicate"
        ).asBoolean(false);
        return new RowItem(
                row.get("row_id", UUID.class),
                requiredInt(row, "row_number"),
                nullableEnum(
                        row.get("system_verdict", String.class),
                        Verdict.class
                ),
                nullableEnum(
                        row.get("effective_verdict", String.class),
                        Verdict.class
                ),
                decimal(row.get("quality_score")),
                nullableEnum(
                        row.get("max_severity", String.class),
                        Severity.class
                ),
                requiredBoolean(row, "requires_human_review"),
                clusterId,
                clusterSize,
                semanticNearDuplicate,
                requiredEnum(
                        row,
                        "semantic_state",
                        SemanticState.class
                ),
                requiredEnum(row, "review_state", ReviewState.class),
                sourceState,
                visibility,
                requiredLong(row, "row_version"),
                requiredLong(row, "review_version"),
                row.get("initial_row_evaluation_id", UUID.class),
                row.get("selected_latest_evaluation_id", UUID.class),
                nullableInt(row.get("latest_revision_number")),
                nullableEnum(
                        row.get("latest_revision_status", String.class),
                        RowEvaluationStatus.class
                ),
                requiredInstant(row, "updated_at")
        );
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not encode Push metric JSON",
                    exception
            );
        }
    }

    private JsonNode jsonNode(Object value) {
        try {
            if (value instanceof Json json) {
                return objectMapper.readTree(json.asString());
            }
            if (value instanceof String text) {
                return objectMapper.readTree(text);
            }
            return objectMapper.valueToTree(value);
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Stored Push metric JSON is invalid",
                    exception
            );
        }
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(java.time.ZoneOffset.UTC);
    }

    private static Instant requiredInstant(Row row, String name) {
        OffsetDateTime value = row.get(name, OffsetDateTime.class);
        if (value == null) {
            throw new IllegalStateException(name + " is required");
        }
        return value.toInstant();
    }

    private static long requiredLong(Row row, String name) {
        Number value = row.get(name, Number.class);
        if (value == null) {
            throw new IllegalStateException(name + " is required");
        }
        return value.longValue();
    }

    private static int requiredInt(Row row, String name) {
        Number value = row.get(name, Number.class);
        if (value == null) {
            throw new IllegalStateException(name + " is required");
        }
        return value.intValue();
    }

    private static Integer nullableInt(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }

    private static boolean requiredBoolean(Row row, String name) {
        Boolean value = row.get(name, Boolean.class);
        if (value == null) {
            throw new IllegalStateException(name + " is required");
        }
        return value;
    }

    private static BigDecimal decimal(Object value) {
        return value == null ? null : new BigDecimal(value.toString());
    }

    private static <E extends Enum<E>> E requiredEnum(
            Row row,
            String name,
            Class<E> type
    ) {
        E value = nullableEnum(row.get(name, String.class), type);
        if (value == null) {
            throw new IllegalStateException(name + " is required");
        }
        return value;
    }

    private static <E extends Enum<E>> E nullableEnum(
            String value,
            Class<E> type
    ) {
        return value == null ? null : Enum.valueOf(type, value);
    }

    private record RowRecord(long totalItems, RowItem item) {
    }
}
