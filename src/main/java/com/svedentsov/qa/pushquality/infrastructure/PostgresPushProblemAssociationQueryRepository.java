package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProblemAssociationQueryPort;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.AggregateFacts;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.EvaluatorFacts;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.OccurrenceFacts;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.OccurrenceResult;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.PairFacts;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.PairOccurrence;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.RunCandidate;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.RunRollup;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.SCORE_SCALE_VERSION;

/**
 * Expands frozen evaluator results once per request and aggregates canonical
 * evaluator pairs inside PostgreSQL. Main payloads never contain row text,
 * reasons, prompts or evidence.
 */
@Repository
public class PostgresPushProblemAssociationQueryRepository
    implements PushProblemAssociationQueryPort {

    private static final String CANDIDATE_RUNS_SQL = """
        SELECT run.id,
               run.profile_id,
               COALESCE(profile.name, 'Без профиля') AS profile_name,
               COALESCE(run.profile_version, 0)::integer AS profile_version,
               run.run_type,
               COALESCE(
                   NULLIF(run.preflight_summary_json ->> 'sourceFilename', ''),
                   NULLIF(run.source_artifact_uri, ''),
                   'unknown'
               ) AS source_name,
               run.completed_at,
               run.updated_at,
               run.config_fingerprint
          FROM push_quality_product_runs_v1 run
          LEFT JOIN push_evaluation_profiles profile
            ON profile.project_id = run.project_id
           AND profile.id = run.profile_id
         WHERE run.project_id = :projectId
           AND run.status = 'COMPLETED'
           AND run.completed_at IS NOT NULL
           AND run.completed_at >= :from
           AND run.completed_at <= :to
         ORDER BY run.completed_at DESC, run.id DESC
        """;

    private static final String AGGREGATE_SQL = """
        WITH selected_ids AS (
            SELECT value::uuid AS run_id
              FROM jsonb_array_elements_text(CAST(:runIds AS jsonb))
        ),
        selected_runs AS MATERIALIZED (
            SELECT run.id,
                   run.completed_at,
                   run.input_snapshot_json #> ARRAY[
                       'profileRuntime',
                       'evaluatorPublication',
                       'bindings'
                   ] AS bindings
              FROM push_quality_product_runs_v1 run
              JOIN selected_ids selected ON selected.run_id = run.id
             WHERE run.project_id = :projectId
               AND run.status = 'COMPLETED'
        ),
        catalog AS MATERIALIZED (
            SELECT (binding.ordinality - 1)::integer AS evaluator_ordinal,
                   binding.value ->> 'evaluatorCode' AS evaluator_code,
                   COALESCE(
                       definition.label,
                       binding.value ->> 'evaluatorCode'
                   ) AS evaluator_name,
                   definition.description AS evaluator_description,
                   CASE
                       WHEN binding.value ->> 'evaluatorVersion' ~ '^[0-9]+$'
                       THEN (binding.value ->> 'evaluatorVersion')::integer
                       ELSE 0
                   END AS evaluator_version,
                   COALESCE(
                       NULLIF(binding.value ->> 'evaluatorVersionId', ''),
                       md5(binding.value::text)
                   ) AS evaluator_fingerprint,
                   COALESCE(
                       NULLIF(binding.value ->> 'familyCode', ''),
                       'OTHER'
                   ) AS family_code
              FROM selected_runs run
              CROSS JOIN LATERAL jsonb_array_elements(
                  COALESCE(run.bindings, '[]'::jsonb)
              ) WITH ORDINALITY binding(value, ordinality)
              LEFT JOIN push_evaluator_template_definitions definition
                ON definition.evaluator_code =
                   binding.value ->> 'evaluatorCode'
             WHERE run.id = :catalogRunId
               AND NULLIF(binding.value ->> 'evaluatorCode', '') IS NOT NULL
        ),
        binding_signatures AS (
            SELECT run.id AS run_id,
                   md5(COALESCE(
                       jsonb_agg(
                           jsonb_build_object(
                               'code', binding.value ->> 'evaluatorCode',
                               'versionId', binding.value
                                   ->> 'evaluatorVersionId',
                               'version', binding.value
                                   ->> 'evaluatorVersion',
                               'family', binding.value ->> 'familyCode'
                           ) ORDER BY binding.ordinality
                       )::text,
                       '[]'
                   )) AS signature
              FROM selected_runs run
              LEFT JOIN LATERAL jsonb_array_elements(
                  COALESCE(run.bindings, '[]'::jsonb)
              ) WITH ORDINALITY binding(value, ordinality) ON TRUE
             GROUP BY run.id
        ),
        scoped_rows AS MATERIALIZED (
            SELECT run.id AS run_id,
                   run.completed_at,
                   source_row.row_id,
                   source_row.row_number,
                   source_row.latest_row_evaluation_id,
                   source_row.system_verdict,
                   source_row.effective_verdict,
                   source_row.content_visibility,
                   source_row.display_metrics_json
              FROM selected_runs run
              JOIN LATERAL push_quality_product_row_snapshots_v1(
                   :projectId,
                   run.id,
                   NULL
              ) source_row ON TRUE
             WHERE jsonb_array_length(CAST(:rowVerdicts AS jsonb)) = 0
                OR COALESCE(
                       source_row.effective_verdict,
                       source_row.system_verdict
                   ) IN (
                       SELECT jsonb_array_elements_text(
                           CAST(:rowVerdicts AS jsonb)
                       )
                   )
        ),
        result_candidates AS MATERIALIZED (
            SELECT source.run_id,
                   source.completed_at,
                   source.row_id,
                   source.row_number,
                   source.latest_row_evaluation_id,
                   source.system_verdict,
                   source.effective_verdict,
                   source.content_visibility,
                   candidate.priority,
                   candidate.value AS result,
                   catalog.evaluator_ordinal,
                   catalog.evaluator_code
              FROM scoped_rows source
              CROSS JOIN LATERAL (
                  SELECT live.value, 0 AS priority
                    FROM jsonb_array_elements(COALESCE(
                         source.display_metrics_json
                             -> 'liveEvaluatorResults',
                         '[]'::jsonb
                    )) live(value)
                  UNION ALL
                  SELECT canonical.value, 1 AS priority
                    FROM jsonb_array_elements(COALESCE(
                         source.display_metrics_json -> 'evaluatorResults',
                         '[]'::jsonb
                    )) canonical(value)
              ) candidate
              JOIN catalog
                ON catalog.evaluator_code =
                   candidate.value ->> 'evaluatorCode'
        ),
        normalized AS MATERIALIZED (
            SELECT DISTINCT ON (
                       candidate.run_id,
                       candidate.row_id,
                       candidate.evaluator_code
                   )
                   candidate.run_id,
                   candidate.completed_at,
                   candidate.row_id,
                   candidate.row_number,
                   candidate.latest_row_evaluation_id,
                   candidate.system_verdict,
                   candidate.effective_verdict,
                   candidate.content_visibility,
                   candidate.evaluator_ordinal,
                   candidate.evaluator_code,
                   COALESCE(
                       candidate.result ->> 'executionStatus',
                       candidate.result ->> 'status',
                       'NOT_CALCULATED'
                   ) AS result_status,
                   CASE
                       WHEN candidate.result ? 'applicability'
                       THEN candidate.result ->> 'applicability'
                       WHEN candidate.result ? 'applicable'
                        AND (candidate.result ->> 'applicable')::boolean
                       THEN 'APPLICABLE'
                       WHEN candidate.result ? 'applicable'
                       THEN 'NOT_APPLICABLE'
                       ELSE 'APPLICABLE'
                   END AS applicability,
                   CASE
                       WHEN jsonb_typeof(candidate.result -> 'score')
                           = 'number'
                       THEN (candidate.result ->> 'score')::numeric
                       ELSE NULL
                   END AS score,
                   NULLIF(candidate.result ->> 'scoreGroupId', '')
                       AS score_group_id,
                   NULLIF(candidate.result ->> 'reason', '') AS reason,
                   CASE
                       WHEN jsonb_typeof(candidate.result -> 'evidence')
                           = 'array'
                       THEN jsonb_array_length(
                           candidate.result -> 'evidence'
                       ) > 0
                       ELSE FALSE
                   END AS result_has_evidence,
                   EXISTS (
                       SELECT 1
                         FROM push_evaluation_findings finding
                        WHERE finding.project_id = :projectId
                          AND finding.run_id = candidate.run_id
                          AND finding.row_id = candidate.row_id
                          AND finding.rule_code =
                              candidate.evaluator_code
                          AND finding.verification_status
                              NOT IN ('REJECTED', 'ABSTAINED')
                   ) AS has_finding
              FROM result_candidates candidate
             ORDER BY candidate.run_id,
                      candidate.row_id,
                      candidate.evaluator_code,
                      candidate.priority
        ),
        eligible AS MATERIALIZED (
            SELECT normalized.*,
                   (
                       normalized.score < :problemThreshold
                       OR normalized.has_finding
                   ) AS problem
              FROM normalized
             WHERE normalized.result_status = 'COMPLETED'
               AND normalized.applicability = 'APPLICABLE'
               AND normalized.score IS NOT NULL
        ),
        population AS (
            SELECT (SELECT count(*) FROM scoped_rows)::bigint
                       AS row_observations,
                   (SELECT count(*) FROM normalized)::bigint
                       AS observed_results,
                   (SELECT count(*) FROM eligible)::bigint
                       AS eligible_results,
                   (
                       (SELECT count(*) FROM scoped_rows)
                       * (SELECT count(*) FROM catalog)
                   )::bigint AS expected_results,
                   (SELECT count(*) FROM catalog)::integer
                       AS evaluator_count,
                   (
                       (SELECT count(*) FROM catalog) > 0
                       AND (SELECT count(DISTINCT signature)
                              FROM binding_signatures) = 1
                       AND (SELECT count(*) FROM binding_signatures)
                           = (SELECT count(*) FROM selected_runs)
                   ) AS compatible_bindings
        ),
        evaluator_stats AS (
            SELECT catalog.evaluator_ordinal,
                   catalog.evaluator_code,
                   catalog.evaluator_name,
                   catalog.evaluator_description,
                   catalog.evaluator_version,
                   catalog.evaluator_fingerprint,
                   catalog.family_code,
                   COALESCE(
                       max(eligible.score_group_id),
                       'UNGROUPED'
                   ) AS score_group_id,
                   count(eligible.row_id)::bigint AS eligible_rows,
                   count(eligible.row_id) FILTER (
                       WHERE eligible.problem
                   )::bigint AS problem_rows
              FROM catalog
              LEFT JOIN eligible
                ON eligible.evaluator_ordinal = catalog.evaluator_ordinal
             GROUP BY catalog.evaluator_ordinal,
                      catalog.evaluator_code,
                      catalog.evaluator_name,
                      catalog.evaluator_description,
                      catalog.evaluator_version,
                      catalog.evaluator_fingerprint,
                      catalog.family_code
        ),
        pair_stats AS (
            SELECT left_result.evaluator_ordinal AS left_ordinal,
                   right_result.evaluator_ordinal AS right_ordinal,
                   count(*)::bigint AS eligible_rows,
                   count(*) FILTER (
                       WHERE left_result.problem
                   )::bigint AS left_problem_rows,
                   count(*) FILTER (
                       WHERE right_result.problem
                   )::bigint AS right_problem_rows,
                   count(*) FILTER (
                       WHERE left_result.problem
                         AND right_result.problem
                   )::bigint AS co_affected_rows,
                   count(*) FILTER (
                       WHERE left_result.problem
                          OR right_result.problem
                   )::bigint AS union_problem_rows,
                   count(DISTINCT left_result.run_id) FILTER (
                       WHERE left_result.problem
                         AND right_result.problem
                   )::integer AS support_runs,
                   max(left_result.completed_at) FILTER (
                       WHERE left_result.problem
                         AND right_result.problem
                   ) AS latest_occurrence_at
              FROM eligible left_result
              JOIN eligible right_result
                ON right_result.run_id = left_result.run_id
               AND right_result.row_id = left_result.row_id
               AND right_result.evaluator_ordinal
                   > left_result.evaluator_ordinal
             GROUP BY left_result.evaluator_ordinal,
                      right_result.evaluator_ordinal
        )
        SELECT jsonb_build_object(
                   'population', (
                       SELECT to_jsonb(population) FROM population
                   ),
                   'evaluators', COALESCE((
                       SELECT jsonb_agg(
                           to_jsonb(evaluator_stats)
                           ORDER BY evaluator_ordinal
                       )
                         FROM evaluator_stats
                   ), '[]'::jsonb),
                   'pairs', COALESCE((
                       SELECT jsonb_agg(
                           to_jsonb(pair_stats)
                           ORDER BY left_ordinal, right_ordinal
                       )
                         FROM pair_stats
                   ), '[]'::jsonb)
               ) AS payload
        """;

    private static final String OCCURRENCES_SQL = """
        WITH selected_ids AS (
            SELECT value::uuid AS run_id
              FROM jsonb_array_elements_text(CAST(:runIds AS jsonb))
        ),
        selected_runs AS MATERIALIZED (
            SELECT run.id,
                   run.completed_at,
                   COALESCE(
                       NULLIF(
                           run.preflight_summary_json
                               ->> 'sourceFilename',
                           ''
                       ),
                       NULLIF(run.source_artifact_uri, ''),
                       'unknown'
                   ) AS source_filename
              FROM push_quality_product_runs_v1 run
              JOIN selected_ids selected ON selected.run_id = run.id
             WHERE run.project_id = :projectId
               AND run.status = 'COMPLETED'
        ),
        scoped_rows AS MATERIALIZED (
            SELECT run.id AS run_id,
                   run.completed_at,
                   run.source_filename,
                   source_row.row_id,
                   source_row.row_number,
                   source_row.latest_row_evaluation_id,
                   source_row.system_verdict,
                   source_row.effective_verdict,
                   source_row.content_visibility,
                   source_row.display_metrics_json
              FROM selected_runs run
              JOIN LATERAL push_quality_product_row_snapshots_v1(
                   :projectId,
                   run.id,
                   NULL
              ) source_row ON TRUE
             WHERE jsonb_array_length(CAST(:rowVerdicts AS jsonb)) = 0
                OR COALESCE(
                       source_row.effective_verdict,
                       source_row.system_verdict
                   ) IN (
                       SELECT jsonb_array_elements_text(
                           CAST(:rowVerdicts AS jsonb)
                       )
                   )
        ),
        requested_evaluators AS (
            SELECT :leftEvaluatorCode::text AS evaluator_code,
                   0 AS evaluator_side
            UNION ALL
            SELECT :rightEvaluatorCode::text, 1
        ),
        result_candidates AS MATERIALIZED (
            SELECT source.run_id,
                   source.completed_at,
                   source.source_filename,
                   source.row_id,
                   source.row_number,
                   source.latest_row_evaluation_id,
                   source.system_verdict,
                   source.effective_verdict,
                   source.content_visibility,
                   requested.evaluator_code,
                   requested.evaluator_side,
                   candidate.priority,
                   candidate.value AS result
              FROM scoped_rows source
              JOIN requested_evaluators requested ON TRUE
              LEFT JOIN LATERAL (
                  SELECT value, priority
                    FROM (
                        SELECT live.value, 0 AS priority
                          FROM jsonb_array_elements(COALESCE(
                               source.display_metrics_json
                                   -> 'liveEvaluatorResults',
                               '[]'::jsonb
                          )) live(value)
                        UNION ALL
                        SELECT canonical.value, 1 AS priority
                          FROM jsonb_array_elements(COALESCE(
                               source.display_metrics_json
                                   -> 'evaluatorResults',
                               '[]'::jsonb
                          )) canonical(value)
                    ) candidates
                   WHERE candidates.value ->> 'evaluatorCode'
                       = requested.evaluator_code
                   ORDER BY priority
                   LIMIT 1
              ) candidate ON TRUE
        ),
        normalized AS MATERIALIZED (
            SELECT candidate.run_id,
                   candidate.completed_at,
                   candidate.source_filename,
                   candidate.row_id,
                   candidate.row_number,
                   candidate.latest_row_evaluation_id,
                   candidate.system_verdict,
                   candidate.effective_verdict,
                   candidate.content_visibility,
                   candidate.evaluator_code,
                   candidate.evaluator_side,
                   CASE
                       WHEN candidate.result IS NULL THEN 'MISSING'
                       ELSE COALESCE(
                           candidate.result ->> 'executionStatus',
                           candidate.result ->> 'status',
                           'NOT_CALCULATED'
                       )
                   END AS result_status,
                   CASE
                       WHEN candidate.result ? 'applicability'
                       THEN candidate.result ->> 'applicability'
                       WHEN candidate.result ? 'applicable'
                        AND (candidate.result ->> 'applicable')::boolean
                       THEN 'APPLICABLE'
                       WHEN candidate.result ? 'applicable'
                       THEN 'NOT_APPLICABLE'
                       ELSE 'APPLICABLE'
                   END AS applicability,
                   CASE
                       WHEN jsonb_typeof(candidate.result -> 'score')
                           = 'number'
                       THEN (candidate.result ->> 'score')::numeric
                       ELSE NULL
                   END AS score,
                   NULLIF(candidate.result ->> 'reason', '') AS reason,
                   CASE
                       WHEN jsonb_typeof(candidate.result -> 'evidence')
                           = 'array'
                       THEN jsonb_array_length(
                           candidate.result -> 'evidence'
                       ) > 0
                       ELSE FALSE
                   END AS result_has_evidence,
                   EXISTS (
                       SELECT 1
                         FROM push_evaluation_findings finding
                        WHERE finding.project_id = :projectId
                          AND finding.run_id = candidate.run_id
                          AND finding.row_id = candidate.row_id
                          AND finding.rule_code =
                              candidate.evaluator_code
                          AND finding.verification_status
                              NOT IN ('REJECTED', 'ABSTAINED')
                   ) AS has_finding
              FROM result_candidates candidate
        ),
        classified AS MATERIALIZED (
            SELECT normalized.*,
                   (
                       normalized.result_status = 'COMPLETED'
                       AND normalized.applicability = 'APPLICABLE'
                       AND normalized.score IS NOT NULL
                   ) AS eligible,
                   (
                       normalized.result_status = 'COMPLETED'
                       AND normalized.applicability = 'APPLICABLE'
                       AND normalized.score IS NOT NULL
                       AND (
                           normalized.score < :problemThreshold
                           OR normalized.has_finding
                       )
                   ) AS problem
              FROM normalized
        ),
        paired AS MATERIALIZED (
            SELECT left_result.run_id,
                   left_result.completed_at,
                   left_result.source_filename,
                   left_result.row_id,
                   left_result.row_number,
                   left_result.latest_row_evaluation_id,
                   left_result.system_verdict,
                   left_result.effective_verdict,
                   left_result.content_visibility,
                   left_result.result_status AS left_status,
                   left_result.score AS left_score,
                   left_result.reason AS left_reason,
                   left_result.result_has_evidence AS left_result_evidence,
                   left_result.has_finding AS left_finding,
                   left_result.eligible AS left_eligible,
                   left_result.problem AS left_problem,
                   right_result.result_status AS right_status,
                   right_result.score AS right_score,
                   right_result.reason AS right_reason,
                   right_result.result_has_evidence AS right_result_evidence,
                   right_result.has_finding AS right_finding,
                   right_result.eligible AS right_eligible,
                   right_result.problem AS right_problem
              FROM classified left_result
              JOIN classified right_result
                ON right_result.run_id = left_result.run_id
               AND right_result.row_id = left_result.row_id
               AND right_result.evaluator_side = 1
             WHERE left_result.evaluator_side = 0
        ),
        occurrences AS MATERIALIZED (
            SELECT *
              FROM paired
             WHERE left_problem AND right_problem
        ),
        run_rollups AS (
            SELECT run_id,
                   max(source_filename) AS source_filename,
                   max(completed_at) AS completed_at,
                   count(*) FILTER (
                       WHERE left_problem AND right_problem
                   )::bigint AS co_affected_rows,
                   count(*) FILTER (
                       WHERE left_eligible AND right_eligible
                   )::bigint AS eligible_rows
              FROM paired
             GROUP BY run_id
        ),
        excluded_statuses AS (
            SELECT evaluator_side,
                   CASE
                       WHEN result_status = 'COMPLETED'
                        AND applicability <> 'APPLICABLE'
                       THEN 'NOT_APPLICABLE'
                       WHEN result_status = 'COMPLETED'
                        AND score IS NULL
                       THEN 'NOT_CALCULATED'
                       ELSE result_status
                   END AS status,
                   count(*)::bigint AS status_count
              FROM classified
             WHERE NOT eligible
             GROUP BY evaluator_side,
                      CASE
                          WHEN result_status = 'COMPLETED'
                           AND applicability <> 'APPLICABLE'
                          THEN 'NOT_APPLICABLE'
                          WHEN result_status = 'COMPLETED'
                           AND score IS NULL
                          THEN 'NOT_CALCULATED'
                          ELSE result_status
                      END
        ),
        occurrence_page AS (
            SELECT *
              FROM occurrences
             ORDER BY completed_at DESC, row_number ASC, row_id ASC
             LIMIT :limit
            OFFSET :offset
        )
        SELECT jsonb_build_object(
                   'totalItems', (SELECT count(*) FROM occurrences),
                   'runs', COALESCE((
                       SELECT jsonb_agg(jsonb_build_object(
                           'runId', run_id,
                           'sourceFilename', source_filename,
                           'completedAt', completed_at,
                           'coAffectedRows', co_affected_rows,
                           'eligibleRows', eligible_rows,
                           'coProblemRate', CASE
                               WHEN eligible_rows = 0 THEN NULL
                               ELSE co_affected_rows::numeric / eligible_rows
                           END
                       ) ORDER BY completed_at DESC, run_id)
                         FROM run_rollups
                   ), '[]'::jsonb),
                   'leftExcludedStatusCounts', COALESCE((
                       SELECT jsonb_object_agg(status, status_count)
                         FROM excluded_statuses
                        WHERE evaluator_side = 0
                   ), '{}'::jsonb),
                   'rightExcludedStatusCounts', COALESCE((
                       SELECT jsonb_object_agg(status, status_count)
                         FROM excluded_statuses
                        WHERE evaluator_side = 1
                   ), '{}'::jsonb),
                   'items', COALESCE((
                       SELECT jsonb_agg(jsonb_build_object(
                           'runId', run_id,
                           'sourceFilename', source_filename,
                           'completedAt', completed_at,
                           'rowId', row_id,
                           'rowNumber', row_number,
                           'contentVisibility', content_visibility,
                           'systemVerdict', system_verdict,
                           'effectiveVerdict', effective_verdict,
                           'rowEvaluationId', latest_row_evaluation_id,
                           'leftStatus', left_status,
                           'leftScore', left_score,
                           'leftReason', left_reason,
                           'leftLowScore', left_score < :problemThreshold,
                           'leftFinding', left_finding,
                           'leftEvidence', left_result_evidence,
                           'rightStatus', right_status,
                           'rightScore', right_score,
                           'rightReason', right_reason,
                           'rightLowScore', right_score < :problemThreshold,
                           'rightFinding', right_finding,
                           'rightEvidence', right_result_evidence
                       ) ORDER BY completed_at DESC, row_number, row_id)
                         FROM occurrence_page
                   ), '[]'::jsonb)
               ) AS payload
        """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushProblemAssociationQueryRepository(
        DatabaseClient database,
        ObjectMapper objectMapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    @Override
    public Mono<List<RunCandidate>> findCandidateRuns(
        UUID projectId,
        Instant from,
        Instant to
    ) {
        if (projectId == null || from == null || to == null) {
            return Mono.just(List.of());
        }
        return database.sql(CANDIDATE_RUNS_SQL)
            .bind("projectId", projectId)
            .bind("from", timestamp(from))
            .bind("to", timestamp(to))
            .map((row, metadata) -> new RunCandidate(
                row.get("id", UUID.class),
                row.get("profile_id", UUID.class),
                row.get("profile_name", String.class),
                requiredInt(row.get("profile_version")),
                row.get("run_type", String.class),
                row.get("source_name", String.class),
                instant(row.get("completed_at")),
                instant(row.get("updated_at")),
                row.get("config_fingerprint", String.class)
            ))
            .all()
            .collectList();
    }

    @Override
    public Mono<AggregateFacts> aggregate(
        UUID projectId,
        List<UUID> runIds,
        UUID catalogRunId,
        Set<String> rowVerdicts,
        BigDecimal problemThreshold
    ) {
        if (projectId == null || catalogRunId == null
            || runIds == null || runIds.isEmpty()) {
            return Mono.just(emptyAggregate());
        }
        return database.sql(AGGREGATE_SQL)
            .bind("projectId", projectId)
            .bind("runIds", json(runIds))
            .bind("catalogRunId", catalogRunId)
            .bind("rowVerdicts", json(sorted(rowVerdicts)))
            .bind("problemThreshold", problemThreshold)
            .map((row, metadata) -> aggregate(
                jsonNode(row.get("payload", Json.class))
            ))
            .one()
            .defaultIfEmpty(emptyAggregate());
    }

    @Override
    public Mono<OccurrenceFacts> findOccurrences(
        UUID projectId,
        List<UUID> runIds,
        String leftEvaluatorCode,
        String rightEvaluatorCode,
        Set<String> rowVerdicts,
        BigDecimal problemThreshold,
        int page,
        int size
    ) {
        if (projectId == null || runIds == null || runIds.isEmpty()) {
            return Mono.just(emptyOccurrences());
        }
        validateEvaluatorCode(leftEvaluatorCode, "leftEvaluatorCode");
        validateEvaluatorCode(rightEvaluatorCode, "rightEvaluatorCode");
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException(
                "occurrence page must be >= 0 and size within 1..100"
            );
        }
        return database.sql(OCCURRENCES_SQL)
            .bind("projectId", projectId)
            .bind("runIds", json(runIds))
            .bind("rowVerdicts", json(sorted(rowVerdicts)))
            .bind("leftEvaluatorCode", leftEvaluatorCode)
            .bind("rightEvaluatorCode", rightEvaluatorCode)
            .bind("problemThreshold", problemThreshold)
            .bind("limit", size)
            .bind("offset", Math.multiplyExact((long) page, size))
            .map((row, metadata) -> occurrences(
                jsonNode(row.get("payload", Json.class)),
                problemThreshold
            ))
            .one()
            .defaultIfEmpty(emptyOccurrences());
    }

    private AggregateFacts aggregate(JsonNode payload) {
        JsonNode population = payload.path("population");
        List<EvaluatorFacts> evaluators = new ArrayList<>();
        payload.path("evaluators").forEach(item -> evaluators.add(
            new EvaluatorFacts(
                item.path("evaluator_ordinal").asInt(),
                item.path("evaluator_code").asText(),
                item.path("evaluator_name").asText(),
                nullableText(item, "evaluator_description"),
                item.path("evaluator_version").asInt(),
                item.path("evaluator_fingerprint").asText(),
                item.path("family_code").asText("OTHER"),
                item.path("score_group_id").asText("UNGROUPED"),
                item.path("eligible_rows").asLong(),
                item.path("problem_rows").asLong()
            )
        ));
        List<PairFacts> pairs = new ArrayList<>();
        payload.path("pairs").forEach(item -> pairs.add(new PairFacts(
            item.path("left_ordinal").asInt(),
            item.path("right_ordinal").asInt(),
            item.path("eligible_rows").asLong(),
            item.path("left_problem_rows").asLong(),
            item.path("right_problem_rows").asLong(),
            item.path("co_affected_rows").asLong(),
            item.path("union_problem_rows").asLong(),
            item.path("support_runs").asInt(),
            nullableInstant(item, "latest_occurrence_at")
        )));
        return new AggregateFacts(
            population.path("row_observations").asLong(),
            population.path("observed_results").asLong(),
            population.path("eligible_results").asLong(),
            population.path("expected_results").asLong(),
            population.path("evaluator_count").asInt(),
            population.path("compatible_bindings").asBoolean(),
            evaluators,
            pairs
        );
    }

    private OccurrenceFacts occurrences(
        JsonNode payload,
        BigDecimal problemThreshold
    ) {
        List<RunRollup> runs = new ArrayList<>();
        payload.path("runs").forEach(item -> runs.add(new RunRollup(
            UUID.fromString(item.path("runId").asText()),
            item.path("sourceFilename").asText("unknown"),
            Instant.parse(item.path("completedAt").asText()),
            item.path("coAffectedRows").asLong(),
            item.path("eligibleRows").asLong(),
            decimal(item, "coProblemRate")
        )));
        List<PairOccurrence> items = new ArrayList<>();
        payload.path("items").forEach(item -> items.add(new PairOccurrence(
            UUID.fromString(item.path("runId").asText()),
            item.path("sourceFilename").asText("unknown"),
            Instant.parse(item.path("completedAt").asText()),
            UUID.fromString(item.path("rowId").asText()),
            item.path("rowNumber").asInt(),
            item.path("contentVisibility").asText("EXPIRED"),
            nullableText(item, "systemVerdict"),
            nullableText(item, "effectiveVerdict"),
            occurrenceResult(item, "left", problemThreshold),
            occurrenceResult(item, "right", problemThreshold)
        )));
        return new OccurrenceFacts(
            payload.path("totalItems").asLong(),
            items,
            runs,
            longMap(payload.path("leftExcludedStatusCounts")),
            longMap(payload.path("rightExcludedStatusCounts"))
        );
    }

    private static OccurrenceResult occurrenceResult(
        JsonNode item,
        String side,
        BigDecimal problemThreshold
    ) {
        List<String> basis = new ArrayList<>();
        if (item.path(side + "LowScore").asBoolean()) {
            basis.add("LOW_SCORE");
        }
        if (item.path(side + "Finding").asBoolean()) {
            basis.add("FINDING");
        }
        boolean hasEvidence = item.path(side + "Evidence").asBoolean()
            || item.path(side + "Finding").asBoolean();
        String rowEvaluationId = nullableText(item, "rowEvaluationId");
        return new OccurrenceResult(
            "PRESENT",
            item.path(side + "Status").asText("NOT_CALCULATED"),
            decimal(item, side + "Score"),
            SCORE_SCALE_VERSION,
            problemThreshold,
            basis,
            nullableText(item, side + "Reason"),
            hasEvidence,
            rowEvaluationId == null ? null : UUID.fromString(rowEvaluationId)
        );
    }

    private JsonNode jsonNode(Json value) {
        if (value == null) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(value.asString());
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                "problem association query returned invalid JSON",
                exception
            );
        }
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(
                "problem association query parameters are invalid",
                exception
            );
        }
    }

    private static List<String> sorted(Set<String> values) {
        return values == null ? List.of() : values.stream().sorted().toList();
    }

    private static Map<String, Long> longMap(JsonNode value) {
        Map<String, Long> result = new LinkedHashMap<>();
        value.fields().forEachRemaining(entry -> result.put(
            entry.getKey(),
            entry.getValue().asLong()
        ));
        return result;
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.decimalValue();
    }

    private static String nullableText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() || value.asText().isBlank()
            ? null
            : value.asText();
    }

    private static Instant nullableInstant(JsonNode node, String field) {
        String value = nullableText(node, field);
        return value == null ? null : Instant.parse(value);
    }

    private static int requiredInt(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant();
        }
        return Instant.parse(Objects.requireNonNull(value).toString());
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private static void validateEvaluatorCode(String value, String field) {
        if (value == null || !value.matches("[A-Z][A-Z0-9_]{0,119}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
    }

    private static AggregateFacts emptyAggregate() {
        return new AggregateFacts(0, 0, 0, 0, 0, true, List.of(), List.of());
    }

    private static OccurrenceFacts emptyOccurrences() {
        return new OccurrenceFacts(0, List.of(), List.of(), Map.of(), Map.of());
    }
}
