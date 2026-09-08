package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionHistoryPort;
import com.svedentsov.qa.pushquality.application.PushPackagedEvaluatorRegistry;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.AttemptResultValues;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.ExecutionAttemptResult;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.CostAttributionStatus;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * PostgreSQL projection of exact evaluator pins onto completed/active runs.
 */
@Repository
public class PostgresPushEvaluatorExecutionHistoryRepository
    implements PushEvaluatorExecutionHistoryPort {

    private static final String SELECT = """
        SELECT run.project_id,
               evaluator.evaluator_code,
               evaluator.evaluator_version_id,
               evaluator.evaluator_version,
               run.id AS run_id,
               run.profile_id,
               binding.profile_family_id,
               profile.name AS profile_name,
               run.profile_version,
               evaluator.family_code,
               evaluator.mechanisms,
               evaluator.execution_mechanism,
               evaluator.task_type,
               CASE
                   WHEN evaluator.result_schema_version
                            = 'configurable-evaluator-score-v2'
                       OR evaluator_results.observed_result_schema_version
                            = 'push-evaluator-result-envelope-v2'
                   THEN 'push-evaluator-result-envelope-v2'
                   ELSE evaluator_results.observed_result_schema_version
               END AS result_schema_version,
               run.status AS run_status,
               run.source_state,
               run.verdict AS run_verdict,
               run.total_rows,
               run.processed_rows,
               GREATEST(
                   COALESCE(findings.finding_count, 0),
                   COALESCE(evaluator_results.violation_count, 0)
               )::integer
                   AS finding_count,
               COALESCE(attempts.attempt_count, 0)::integer
                   AS semantic_attempt_count,
               COALESCE(attempts.incomplete_attempt_count, 0)::integer
                   AS incomplete_semantic_attempt_count,
               COALESCE(attempts.input_tokens, 0)::integer
                   AS input_tokens,
               COALESCE(attempts.output_tokens, 0)::integer
                   AS output_tokens,
               COALESCE(attempts.latency_millis, 0)::bigint
                   AS semantic_latency_millis,
               COALESCE(
                   attributed_usage.usage_attributions,
                   '[]'::jsonb
               ) AS usage_attributions,
               COALESCE(
                   usage_completeness.expected_attempt_count,
                   0
               )::integer AS usage_expected_attempt_count,
               COALESCE(
                   usage_completeness.attributed_attempt_count,
                   0
               )::integer AS usage_attributed_attempt_count,
               COALESCE(
                   evaluator_results.numeric_not_applicable_count,
                   0
               )::integer AS numeric_not_applicable_count,
               COALESCE(
                   evaluator_results.numeric_scored_count,
                   0
               )::integer AS numeric_scored_count,
               evaluator_results.numeric_average_score,
               latest_attempt.id AS latest_semantic_attempt_id,
               evaluator.execution_mechanism = 'LLM'
                   OR COALESCE(attempts.llm_exchange_count, 0) > 0
                   AS llm_execution,
               COALESCE(semantic_members.member_count, 0) > 1
                   AND COALESCE(attempts.attempt_count, 0) > 0
                   AS shared_semantic_trace,
               run.started_at,
               run.completed_at
          FROM push_evaluation_runs run
              JOIN push_evaluation_profiles profile
                ON profile.project_id = run.project_id
               AND profile.id = run.profile_id
               AND (
                   profile.version = run.profile_version
                   OR EXISTS (
                       SELECT 1
                         FROM push_evaluator_profile_publications exact_publication
                        WHERE exact_publication.project_id = run.project_id
                          AND exact_publication.profile_id = run.profile_id
                          AND exact_publication.profile_version = run.profile_version
                   )
               )
          LEFT JOIN push_evaluation_profile_version_bindings binding
            ON binding.project_id = run.project_id
           AND binding.profile_id = run.profile_id
          JOIN LATERAL (
                SELECT value ->> 'evaluatorCode' AS evaluator_code,
                       (value ->> 'evaluatorVersionId')::uuid
                           AS evaluator_version_id,
                       (value ->> 'evaluatorVersion')::integer
                           AS evaluator_version,
                       value ->> 'familyCode' AS family_code,
                       CASE
                           WHEN value -> 'executionConfiguration'
                                    ->> 'mechanism'
                                IN ('LLM', 'DETERMINISTIC')
                           THEN jsonb_build_array(
                                value -> 'executionConfiguration'
                                    ->> 'mechanism'
                           )
                           ELSE NULL::jsonb
                       END AS mechanisms,
                       value -> 'executionConfiguration'
                           ->> 'mechanism' AS execution_mechanism,
                       value ->> 'taskType' AS task_type,
                       value -> 'executionConfiguration' -> 'output'
                           ->> 'schemaVersion' AS result_schema_version
                  FROM push_evaluator_profile_publications publication
                 CROSS JOIN LATERAL jsonb_array_elements(
                       publication.evaluator_bindings_json
                 ) value
                 WHERE publication.project_id = run.project_id
                   AND publication.profile_id = run.profile_id
                   AND publication.profile_version = run.profile_version
                UNION ALL
                SELECT value ->> 'evaluatorCode' AS evaluator_code,
                       (value -> 'versionBinding' ->>
                           'evaluatorVersionId')::uuid
                           AS evaluator_version_id,
                       (value -> 'versionBinding' ->>
                           'evaluatorVersion')::integer
                           AS evaluator_version,
                       value ->> 'familyCode' AS family_code,
                       value -> 'mechanisms' AS mechanisms,
                       CASE
                           WHEN value -> 'mechanisms'
                                ?| ARRAY['SEMANTIC', 'HYBRID']
                           THEN 'LLM'
                           ELSE 'DETERMINISTIC'
                       END AS execution_mechanism,
                       COALESCE(
                           value ->> 'taskType',
                           'CONFIGURABLE_EVALUATOR_EXECUTE'
                        ) AS task_type,
                       value -> 'executionConfiguration' -> 'output'
                           ->> 'schemaVersion' AS result_schema_version
                  FROM push_profile_publication_snapshots snapshot
                 CROSS JOIN LATERAL jsonb_array_elements(
                       snapshot.publication_snapshot_json
                           -> 'resolvedEvaluators'
                 ) value
                 WHERE snapshot.project_id = run.project_id
                   AND snapshot.profile_id = run.profile_id
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_evaluator_profile_publications current
                        WHERE current.project_id = run.project_id
                          AND current.profile_id = run.profile_id
                          AND current.profile_version = run.profile_version
                   )
                UNION ALL
                SELECT :evaluatorCode AS evaluator_code,
                       CAST(:systemEvaluatorVersionId AS uuid)
                           AS evaluator_version_id,
                       1 AS evaluator_version,
                       :systemFamilyCode AS family_code,
                       CAST(:systemMechanisms AS jsonb) AS mechanisms,
                       'DETERMINISTIC' AS execution_mechanism,
                       'SYSTEM_EVALUATE' AS task_type,
                       NULL::text AS result_schema_version
                 WHERE :systemEvaluator
          ) evaluator ON TRUE
          LEFT JOIN LATERAL (
                SELECT count(*) AS finding_count
                  FROM push_evaluation_findings finding
                 WHERE finding.project_id = run.project_id
                   AND finding.run_id = run.id
                   AND finding.rule_code = evaluator.evaluator_code
          ) findings ON TRUE
          LEFT JOIN LATERAL (
                SELECT count(*) FILTER (
                           WHERE rule_result ->> 'status' = 'COMPLETED'
                             AND rule_result ->> 'outcomeCode' IN (
                                 'MINOR_DEVIATION',
                                 'MAJOR_DEVIATION',
                                 'VIOLATION'
                             )
                       ) AS violation_count,
                       count(*) FILTER (
                           WHERE rule_result ->> 'resultSchemaVersion'
                               = 'push-evaluator-result-envelope-v2'
                             AND rule_result ->> 'applicability'
                               = 'NOT_APPLICABLE'
                       ) AS numeric_not_applicable_count,
                       count(*) FILTER (
                           WHERE rule_result ->> 'resultSchemaVersion'
                               = 'push-evaluator-result-envelope-v2'
                             AND rule_result ->> 'applicability'
                               = 'APPLICABLE'
                             AND rule_result ->> 'executionStatus'
                               = 'COMPLETED'
                             AND jsonb_typeof(rule_result -> 'rawScore')
                               = 'number'
                       ) AS numeric_scored_count,
                       avg((rule_result ->> 'rawScore')::numeric) FILTER (
                           WHERE rule_result ->> 'resultSchemaVersion'
                               = 'push-evaluator-result-envelope-v2'
                             AND rule_result ->> 'applicability'
                               = 'APPLICABLE'
                             AND rule_result ->> 'executionStatus'
                               = 'COMPLETED'
                             AND jsonb_typeof(rule_result -> 'rawScore')
                               = 'number'
                       ) AS numeric_average_score,
                       max(rule_result ->> 'resultSchemaVersion') FILTER (
                           WHERE rule_result ->> 'resultSchemaVersion'
                               = 'push-evaluator-result-envelope-v2'
                       ) AS observed_result_schema_version
                  FROM push_evaluation_rows evaluated_row
                 CROSS JOIN LATERAL jsonb_array_elements(COALESCE(
                       evaluated_row.display_metrics_json
                           -> 'evaluatorResults',
                       '[]'::jsonb
                 )) rule_result
                 WHERE evaluated_row.project_id = run.project_id
                   AND evaluated_row.run_id = run.id
                   AND rule_result ->> 'evaluatorCode'
                       = evaluator.evaluator_code
          ) evaluator_results ON TRUE
          LEFT JOIN LATERAL (
                SELECT count(*) AS attempt_count,
                       count(*) FILTER (
                           WHERE attempt.status <> 'COMPLETED'
                       ) AS incomplete_attempt_count,
                       count(exchange.attempt_id)
                           AS llm_exchange_count,
                       round(sum(
                           CASE WHEN exchange.token_usage_confirmed
                               THEN exchange.input_tokens
                               ELSE attempt.input_tokens
                           END
                           * member.allocation_fraction
                       )) AS input_tokens,
                       round(sum(
                           CASE WHEN exchange.token_usage_confirmed
                               THEN exchange.output_tokens
                               ELSE attempt.output_tokens
                           END
                           * member.allocation_fraction
                       )) AS output_tokens,
                       sum(attempt.latency_millis) AS latency_millis
                  FROM push_semantic_stage_attempts attempt
                  JOIN push_row_evaluations row_evaluation
                    ON row_evaluation.project_id = run.project_id
                   AND row_evaluation.source_run_id = run.id
                   AND row_evaluation.id = attempt.row_evaluation_id
                   AND row_evaluation.execution_kind
                       IS DISTINCT FROM 'EVALUATOR_RERUN'
                  JOIN push_evaluator_quality_attempt_members member
                    ON member.project_id = attempt.project_id
                   AND member.run_id = attempt.run_id
                   AND member.attempt_id = attempt.id
                   AND member.evaluator_version_id
                       = evaluator.evaluator_version_id
                  LEFT JOIN push_semantic_llm_exchanges exchange
                    ON exchange.attempt_id = attempt.id
                   AND exchange.project_id = run.project_id
                   AND exchange.run_id = run.id
                 WHERE (
                       evaluator.execution_mechanism = 'LLM'
                       OR exchange.attempt_id IS NOT NULL
                   )
                   AND attempt.semantic_task_type
                       = evaluator.task_type
          ) attempts ON TRUE
          LEFT JOIN LATERAL (
                SELECT attempt.id
                  FROM push_semantic_stage_attempts attempt
                  JOIN push_row_evaluations row_evaluation
                    ON row_evaluation.project_id = run.project_id
                   AND row_evaluation.source_run_id = run.id
                   AND row_evaluation.id = attempt.row_evaluation_id
                   AND row_evaluation.execution_kind
                       IS DISTINCT FROM 'EVALUATOR_RERUN'
                  JOIN push_evaluator_quality_attempt_members member
                    ON member.project_id = attempt.project_id
                   AND member.run_id = attempt.run_id
                   AND member.attempt_id = attempt.id
                   AND member.evaluator_version_id
                       = evaluator.evaluator_version_id
                  LEFT JOIN push_semantic_llm_exchanges exchange
                    ON exchange.attempt_id = attempt.id
                   AND exchange.project_id = run.project_id
                   AND exchange.run_id = run.id
                 WHERE (
                       evaluator.execution_mechanism = 'LLM'
                       OR exchange.attempt_id IS NOT NULL
                   )
                   AND attempt.semantic_task_type
                       = evaluator.task_type
                 ORDER BY attempt.started_at DESC, attempt.id DESC
                 LIMIT 1
          ) latest_attempt ON TRUE
          LEFT JOIN LATERAL (
                SELECT jsonb_agg(jsonb_build_object(
                           'status', grouped.attribution_status,
                           'allocationMethod', grouped.allocation_method,
                           'allocationFraction',
                               grouped.allocation_fraction,
                           'provider', grouped.provider,
                           'model', grouped.model,
                           'currency', grouped.currency,
                           'rateCardVersionId',
                               grouped.rate_card_version_id,
                           'attemptCount', grouped.attempt_count,
                           'inputTokens', grouped.input_tokens,
                           'outputTokens', grouped.output_tokens,
                           'latencyMillis', grouped.latency_millis,
                           'attributedCost', grouped.attributed_cost
                       ) ORDER BY
                           grouped.attribution_status,
                           grouped.provider,
                           grouped.model,
                           grouped.currency,
                           grouped.rate_card_version_id
                       ) AS usage_attributions
                  FROM (
                       SELECT authoritative.attribution_status,
                              authoritative.allocation_method,
                              authoritative.allocation_fraction,
                              authoritative.provider,
                              authoritative.model,
                              authoritative.currency,
                              authoritative.rate_card_version_id,
                              count(*)::integer AS attempt_count,
                              sum(authoritative.input_tokens)
                                  AS input_tokens,
                              sum(authoritative.output_tokens)
                                  AS output_tokens,
                              sum(authoritative.latency_millis)::bigint
                                  AS latency_millis,
                              CASE WHEN bool_and(
                                  authoritative.attributed_cost IS NOT NULL
                              ) THEN sum(authoritative.attributed_cost)
                              ELSE NULL::numeric END AS attributed_cost
                         FROM (
                               SELECT CASE
                                          WHEN exchange.attempt_id IS NULL
                                            OR exchange.provider_name
                                                <> attribution.provider
                                            OR exchange.model_name
                                                <> attribution.model
                                            OR NOT (
                                                exchange.token_usage_confirmed
                                            )
                                         THEN 'UNAVAILABLE'
                                         WHEN attribution.attribution_status
                                                  IN ('EXACT', 'ALLOCATED')
                                          AND card.id IS NULL
                                         THEN 'UNAVAILABLE'
                                         ELSE attribution.attribution_status
                                     END AS attribution_status,
                                     member.allocation_method,
                                     member.allocation_fraction,
                                     attribution.provider,
                                     attribution.model,
                                     btrim(attribution.currency) AS currency,
                                     attribution.rate_card_version_id,
                                     CASE WHEN exchange.token_usage_confirmed
                                         THEN exchange.input_tokens
                                         ELSE attempt.input_tokens
                                     END
                                         * COALESCE(
                                             member.allocation_fraction,
                                             1::numeric
                                         ) AS input_tokens,
                                     CASE WHEN exchange.token_usage_confirmed
                                         THEN exchange.output_tokens
                                         ELSE attempt.output_tokens
                                     END
                                         * COALESCE(
                                             member.allocation_fraction,
                                             1::numeric
                                         ) AS output_tokens,
                                     attempt.latency_millis,
                                     CASE
                                         WHEN attribution.attribution_status
                                                  IN ('EXACT', 'ALLOCATED')
                                          AND exchange.attempt_id IS NOT NULL
                                          AND exchange.provider_name
                                              = attribution.provider
                                          AND exchange.model_name
                                              = attribution.model
                                          AND exchange.token_usage_confirmed
                                          AND card.id IS NOT NULL
                                         THEN (
                                             exchange.input_tokens
                                                 * card.input_token_rate
                                             + exchange.output_tokens
                                                 * card.output_token_rate
                                         ) * COALESCE(
                                             member.allocation_fraction,
                                             1::numeric
                                         ) / 1000000::numeric
                                         ELSE NULL::numeric
                                     END AS attributed_cost
                                FROM push_semantic_stage_attempts attempt
                                JOIN push_row_evaluations row_evaluation
                                  ON row_evaluation.project_id = attempt.project_id
                                 AND row_evaluation.source_run_id = attempt.run_id
                                 AND row_evaluation.id = attempt.row_evaluation_id
                                 AND row_evaluation.execution_kind
                                     IS DISTINCT FROM 'EVALUATOR_RERUN'
                                JOIN push_evaluator_quality_attempt_members
                                     member
                                  ON member.project_id = attempt.project_id
                                 AND member.run_id = attempt.run_id
                                 AND member.attempt_id = attempt.id
                                 AND member.evaluator_version_id
                                     = evaluator.evaluator_version_id
                                JOIN push_evaluator_quality_attempt_attributions
                                     attribution
                                  ON attribution.project_id
                                      = attempt.project_id
                                 AND attribution.run_id = attempt.run_id
                                 AND attribution.attempt_id = attempt.id
                                 AND attribution.evaluator_version_id
                                     = evaluator.evaluator_version_id
                           LEFT JOIN push_semantic_llm_exchanges exchange
                                  ON exchange.attempt_id = attempt.id
                                 AND exchange.project_id = attempt.project_id
                                 AND exchange.run_id = attempt.run_id
                           LEFT JOIN push_evaluator_quality_rate_card_versions
                                     card
                                  ON card.id
                                      = attribution.rate_card_version_id
                                 AND card.provider = attribution.provider
                                 AND card.model = attribution.model
                                 AND card.currency = attribution.currency
                                 AND card.effective_from
                                     <= attempt.started_at
                                 AND (
                                     card.effective_until IS NULL
                                     OR card.effective_until
                                         > attempt.started_at
                                 )
                               WHERE attempt.project_id = run.project_id
                                 AND attempt.run_id = run.id
                                 AND attempt.semantic_task_type
                                     = evaluator.task_type
                         ) authoritative
                     GROUP BY authoritative.attribution_status,
                              authoritative.allocation_method,
                              authoritative.allocation_fraction,
                              authoritative.provider,
                              authoritative.model,
                              authoritative.currency,
                              authoritative.rate_card_version_id
                  ) grouped
          ) attributed_usage
            ON evaluator.execution_mechanism = 'LLM'
          LEFT JOIN LATERAL (
                SELECT count(*) AS expected_attempt_count,
                       count(attribution.attempt_id)
                           AS attributed_attempt_count
                  FROM push_evaluator_quality_attempt_members member
                  JOIN push_semantic_stage_attempts attempt
                    ON attempt.project_id = member.project_id
                   AND attempt.run_id = member.run_id
                   AND attempt.id = member.attempt_id
                  JOIN push_row_evaluations row_evaluation
                    ON row_evaluation.project_id = attempt.project_id
                   AND row_evaluation.source_run_id = attempt.run_id
                   AND row_evaluation.id = attempt.row_evaluation_id
                   AND row_evaluation.execution_kind
                       IS DISTINCT FROM 'EVALUATOR_RERUN'
             LEFT JOIN push_evaluator_quality_attempt_attributions
                       attribution
                    ON attribution.project_id = member.project_id
                   AND attribution.run_id = member.run_id
                   AND attribution.attempt_id = member.attempt_id
                   AND attribution.evaluator_version_id
                       = member.evaluator_version_id
                 WHERE member.project_id = run.project_id
                   AND member.run_id = run.id
                   AND member.evaluator_version_id
                       = evaluator.evaluator_version_id
          ) usage_completeness
            ON evaluator.execution_mechanism = 'LLM'
          LEFT JOIN LATERAL (
                SELECT COALESCE(max((
                           SELECT count(*)
                             FROM push_evaluator_quality_attempt_members
                                  member
                            WHERE member.project_id = target.project_id
                              AND member.run_id = target.run_id
                              AND member.attempt_id = target.attempt_id
                       )), 0) AS member_count
                  FROM push_evaluator_quality_attempt_members target
                  JOIN push_semantic_stage_attempts attempt
                    ON attempt.project_id = target.project_id
                   AND attempt.run_id = target.run_id
                   AND attempt.id = target.attempt_id
                  JOIN push_row_evaluations row_evaluation
                    ON row_evaluation.project_id = attempt.project_id
                   AND row_evaluation.source_run_id = attempt.run_id
                   AND row_evaluation.id = attempt.row_evaluation_id
                   AND row_evaluation.execution_kind
                       IS DISTINCT FROM 'EVALUATOR_RERUN'
                 WHERE target.project_id = run.project_id
                   AND target.run_id = run.id
                   AND target.evaluator_version_id
                       = evaluator.evaluator_version_id
          ) semantic_members ON TRUE
         WHERE run.started_at IS NOT NULL
           AND run.deleted_at IS NULL
           AND evaluator.evaluator_version_id IS NOT NULL
        """;

    private static final String SELECT_ROWS = """
        SELECT source_row.id AS row_id,
               source_row.row_number,
               source_row.source_state,
               jsonb_strip_nulls(jsonb_build_object(
                   'titleCodePoints', source_row.display_metrics_json
                       -> 'titleCodePoints',
                   'titleGraphemes', source_row.display_metrics_json
                       -> 'titleGraphemes',
                   'titleUtf8Bytes', source_row.display_metrics_json
                       -> 'titleUtf8Bytes',
                   'descriptionCodePoints', source_row.display_metrics_json
                       -> 'descriptionCodePoints',
                   'descriptionGraphemes', source_row.display_metrics_json
                       -> 'descriptionGraphemes',
                   'descriptionUtf8Bytes', source_row.display_metrics_json
                       -> 'descriptionUtf8Bytes',
                   'payloadUtf8Bytes', source_row.display_metrics_json
                       -> 'payloadUtf8Bytes',
                   'recipientGroupSize', source_row.display_metrics_json
                       -> 'recipientGroupSize',
                   'exactContentGroupSize', source_row.display_metrics_json
                       -> 'exactContentGroupSize',
                   'dimensions', source_row.display_metrics_json
                       -> 'dimensions'
               )) AS input_values,
               COALESCE(
                   evaluator_result.value,
                   jsonb_build_object(
                       'evaluatorCode', :evaluatorCode,
                       'status', 'UNAVAILABLE',
                       'safeSummaryCode',
                           'EVALUATOR_RESULT_NOT_MATERIALIZED'
                   )
               ) AS evaluator_result,
               COALESCE(findings.items, '[]'::jsonb) AS findings
          FROM push_evaluation_rows source_row
          LEFT JOIN LATERAL (
                SELECT value
                  FROM jsonb_array_elements(COALESCE(
                       source_row.display_metrics_json
                           -> 'evaluatorResults',
                       '[]'::jsonb
                  )) value
                 WHERE value ->> 'evaluatorCode' = :evaluatorCode
                 LIMIT 1
          ) evaluator_result ON TRUE
          LEFT JOIN LATERAL (
                SELECT jsonb_agg(jsonb_build_object(
                           'findingId', finding.id,
                           'severity', finding.severity,
                           'verificationStatus',
                               finding.verification_status,
                           'evidence', finding.evidence,
                           'details', finding.details_json
                       ) ORDER BY finding.created_at, finding.id) AS items
                  FROM push_evaluation_findings finding
                 WHERE finding.project_id = source_row.project_id
                   AND finding.run_id = source_row.run_id
                   AND finding.row_id = source_row.id
                   AND finding.rule_code = :evaluatorCode
          ) findings ON TRUE
         WHERE source_row.project_id = :projectId
           AND source_row.run_id = :runId
         ORDER BY source_row.row_number
        """;

    private static final String SELECT_LLM_EXCHANGES = """
        SELECT attempt.id AS attempt_id,
               attempt.status,
               attempt.semantic_task_type,
               exchange.model_name,
               attempt.prompt_version,
               exchange.request_text,
               exchange.response_text,
               exchange.unavailable_reason,
               attempt.input_tokens,
               attempt.output_tokens,
               attempt.latency_millis,
               attempt.started_at,
               attempt.completed_at
          FROM push_evaluation_runs run
          JOIN LATERAL (
                SELECT value ->> 'evaluatorCode' AS evaluator_code,
                       (value ->> 'evaluatorVersionId')::uuid
                           AS evaluator_version_id,
                       value ->> 'taskType' AS task_type,
                       NULL::jsonb AS mechanisms
                  FROM push_evaluator_profile_publications publication
                 CROSS JOIN LATERAL jsonb_array_elements(
                       publication.evaluator_bindings_json
                 ) value
                 WHERE publication.project_id = run.project_id
                   AND publication.profile_id = run.profile_id
                   AND publication.profile_version = run.profile_version
                UNION ALL
                SELECT value ->> 'evaluatorCode' AS evaluator_code,
                       (value -> 'versionBinding'
                           ->> 'evaluatorVersionId')::uuid
                           AS evaluator_version_id,
                       COALESCE(
                           value ->> 'taskType',
                           'CONFIGURABLE_EVALUATOR_EXECUTE'
                       ) AS task_type,
                       value -> 'mechanisms' AS mechanisms
                  FROM push_profile_publication_snapshots snapshot
                 CROSS JOIN LATERAL jsonb_array_elements(
                       snapshot.publication_snapshot_json
                           -> 'resolvedEvaluators'
                 ) value
                 WHERE snapshot.project_id = run.project_id
                   AND snapshot.profile_id = run.profile_id
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_evaluator_profile_publications current
                        WHERE current.project_id = run.project_id
                          AND current.profile_id = run.profile_id
                          AND current.profile_version = run.profile_version
                   )
          ) evaluator ON TRUE
          JOIN push_row_evaluations row_evaluation
            ON row_evaluation.project_id = run.project_id
           AND row_evaluation.source_run_id = run.id
           AND row_evaluation.execution_kind
               IS DISTINCT FROM 'EVALUATOR_RERUN'
          JOIN push_semantic_stage_attempts attempt
            ON attempt.row_evaluation_id = row_evaluation.id
          LEFT JOIN push_evaluator_quality_attempt_attributions attribution
            ON attribution.project_id = attempt.project_id
           AND attribution.run_id = attempt.run_id
           AND attribution.attempt_id = attempt.id
           AND attribution.evaluator_version_id
               = evaluator.evaluator_version_id
          JOIN push_semantic_llm_exchanges exchange
            ON exchange.attempt_id = attempt.id
           AND exchange.project_id = run.project_id
           AND exchange.run_id = run.id
         WHERE run.project_id = :projectId
           AND run.id = :runId
           AND run.deleted_at IS NULL
           AND evaluator.evaluator_code = :evaluatorCode
           AND attempt.semantic_task_type = evaluator.task_type
           AND (
               attempt.semantic_task_type <> 'CONFIGURABLE_EVALUATOR_EXECUTE'
               OR attribution.attempt_id IS NOT NULL
           )
         ORDER BY attempt.started_at, attempt.id
        """;

    private static final String SELECT_ATTEMPT_LINEAGE = """
        SELECT attempt.id AS attempt_id,
               attempt.status,
               attempt.semantic_task_type,
               attempt.started_at,
               attempt.completed_at,
               jsonb_agg(jsonb_build_object(
                   'evaluatorVersionId', member.evaluator_version_id
               ) ORDER BY member.evaluator_version_id) AS members,
               COALESCE(subject_projection.items, '[]'::jsonb) AS subjects,
               result.stage_result_id
          FROM push_evaluator_quality_attempt_members target
          JOIN push_evaluation_runs run
            ON run.project_id = target.project_id
           AND run.id = target.run_id
          JOIN push_semantic_stage_attempts attempt
            ON attempt.project_id = target.project_id
           AND attempt.run_id = target.run_id
           AND attempt.id = target.attempt_id
          JOIN push_row_evaluations row_evaluation
            ON row_evaluation.project_id = attempt.project_id
           AND row_evaluation.source_run_id = attempt.run_id
           AND row_evaluation.id = attempt.row_evaluation_id
           AND row_evaluation.execution_kind
               IS DISTINCT FROM 'EVALUATOR_RERUN'
          JOIN push_evaluator_quality_attempt_members member
            ON member.project_id = target.project_id
           AND member.run_id = target.run_id
           AND member.attempt_id = target.attempt_id
          LEFT JOIN push_evaluator_quality_attempt_subjects manifest
            ON manifest.project_id = target.project_id
           AND manifest.run_id = target.run_id
           AND manifest.attempt_id = target.attempt_id
           AND manifest.semantic_batch_id = attempt.semantic_batch_id
          LEFT JOIN push_evaluator_quality_attempt_results result
            ON result.project_id = manifest.project_id
           AND result.run_id = manifest.run_id
           AND result.attempt_id = manifest.attempt_id
           AND result.members_json = manifest.subjects_json
          LEFT JOIN LATERAL (
                SELECT jsonb_agg(jsonb_build_object(
                    'rowEvaluationId', subject ->> 'rowEvaluationId',
                    'rowId', subject ->> 'rowId',
                    'rowNumber', subject -> 'rowNumber',
                    'evaluatorCode', subject ->> 'evaluatorCode',
                    'evaluatorVersionId', subject ->> 'evaluatorVersionId',
                    'itemRef', subject ->> 'itemRef',
                    'sourceState', COALESCE(source.source_state, 'DELETED')
                ) ORDER BY subject ->> 'itemRef' COLLATE "C") AS items
                  FROM jsonb_array_elements(manifest.subjects_json) subject
                  LEFT JOIN push_evaluation_rows source
                    ON source.project_id = target.project_id
                   AND source.run_id = target.run_id
                   AND source.id = (subject ->> 'rowId')::uuid
          ) subject_projection ON TRUE
         WHERE target.project_id = :projectId
           AND target.run_id = :runId
           AND target.evaluator_version_id = :evaluatorVersionId
           AND run.deleted_at IS NULL
         GROUP BY attempt.id, attempt.status, attempt.semantic_task_type,
                  attempt.started_at, attempt.completed_at,
                  subject_projection.items, result.stage_result_id
         ORDER BY attempt.started_at, attempt.id
        """;

    private static final String SELECT_ATTEMPT_RESULT = """
        SELECT attempt.status, binding.stage_result_id,
               jsonb_build_object('rowEvaluationId',subject->>'rowEvaluationId','rowId',subject->>'rowId',
                   'rowNumber',subject->'rowNumber','evaluatorCode',subject->>'evaluatorCode',
                   'evaluatorVersionId',subject->>'evaluatorVersionId','itemRef',subject->>'itemRef',
                   'sourceState',COALESCE(source.source_state,'DELETED')) AS subject,
               saved.value->'value' AS result_values
        FROM public.push_evaluator_quality_attempt_members target
        JOIN public.push_evaluator_template_versions version ON version.id=target.evaluator_version_id
            AND version.evaluator_code=:evaluatorCode
        JOIN public.push_evaluation_runs run ON run.project_id=target.project_id AND run.id=target.run_id
            AND run.deleted_at IS NULL
        JOIN public.push_semantic_stage_attempts attempt ON attempt.project_id=target.project_id
            AND attempt.run_id=target.run_id AND attempt.id=target.attempt_id
        JOIN public.push_row_evaluations row_evaluation
            ON row_evaluation.project_id=attempt.project_id
            AND row_evaluation.source_run_id=attempt.run_id
            AND row_evaluation.id=attempt.row_evaluation_id
            AND row_evaluation.execution_kind IS DISTINCT FROM 'EVALUATOR_RERUN'
        JOIN public.push_evaluator_quality_attempt_subjects manifest ON manifest.project_id=target.project_id
            AND manifest.run_id=target.run_id AND manifest.attempt_id=target.attempt_id
            AND manifest.semantic_batch_id=attempt.semantic_batch_id
        CROSS JOIN LATERAL jsonb_array_elements(manifest.subjects_json) subject
        LEFT JOIN public.push_evaluation_rows source ON source.project_id=target.project_id AND source.run_id=target.run_id
            AND source.id=(subject->>'rowId')::uuid
        LEFT JOIN public.push_evaluator_quality_attempt_results binding ON binding.project_id=target.project_id
            AND binding.run_id=target.run_id AND binding.attempt_id=target.attempt_id AND binding.members_json=manifest.subjects_json
        LEFT JOIN public.push_evaluator_quality_attempt_result_values snapshot ON snapshot.project_id=binding.project_id
            AND snapshot.run_id=binding.run_id AND snapshot.attempt_id=binding.attempt_id AND snapshot.stage_result_id=binding.stage_result_id
        LEFT JOIN LATERAL jsonb_array_elements(snapshot.values_json) saved(value)
            ON saved.value->>'itemRef'=subject->>'itemRef' AND saved.value->>'evaluatorCode'=subject->>'evaluatorCode'
        WHERE target.project_id=:projectId AND target.run_id=:runId AND target.attempt_id=:attemptId
            AND target.evaluator_version_id=:evaluatorVersionId AND subject->>'itemRef'=:itemRef
        """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushEvaluatorExecutionHistoryRepository(
        DatabaseClient database,
        ObjectMapper objectMapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    @Override
    public Flux<ExecutionSummary> list(ExecutionQuery query) {
        var system = PushPackagedEvaluatorRegistry.findSystem(
            query.evaluatorCode()
        );
        UUID systemVersionId = system.map(value -> UUID.nameUUIDFromBytes((
            "push-system-evaluator-v1|" + value.evaluatorCode() + '|'
                + value.definitionDigest()
        ).getBytes(StandardCharsets.UTF_8))).orElse(new UUID(0L, 0L));
        String systemMechanisms = system
            .map(value -> "[\"" + value.mechanism().name() + "\"]")
            .orElse("[\"DETERMINISTIC\"]");
        String systemFamilyCode = system
            .map(PushPackagedEvaluatorRegistry.SystemDefinition
                ::familyCode)
            .orElse("GENERAL");
        StringBuilder sql = new StringBuilder(SELECT)
            .append(" AND run.project_id = :projectId")
            .append(" AND evaluator.evaluator_code = :evaluatorCode");
        if (query.evaluatorVersion() != null) {
            sql.append(" AND evaluator.evaluator_version = :evaluatorVersion");
        }
        if (query.status() != null) {
            sql.append(" AND run.status = :status");
        }
        appendRunScope(sql, "run", query.runScope());
        if (query.evaluatorVersionId() != null) {
            sql.append(" AND evaluator.evaluator_version_id = :evaluatorVersionId");
        }
        if (query.profileId() != null) {
            sql.append(" AND run.profile_id = :profileId");
        }
        if (query.runId() != null) {
            sql.append(" AND run.id = :runId");
        }
        if (query.from() != null) {
            sql.append(" AND run.started_at >= :fromTime");
        }
        if (query.to() != null) {
            sql.append(" AND run.started_at < :toTime");
        }
        if (query.cursorStartedAt() != null) {
            sql.append(" AND (run.started_at, run.id) < "
                + "(:cursorStartedAt, :cursorRunId)");
        }
        sql.append(" ORDER BY run.started_at DESC, run.id DESC")
            .append(" LIMIT :queryLimit");
        DatabaseClient.GenericExecuteSpec statement = database.sql(
                sql.toString()
            )
            .bind("projectId", query.projectId())
            .bind("evaluatorCode", query.evaluatorCode())
            .bind("systemEvaluator", system.isPresent())
            .bind("systemEvaluatorVersionId", systemVersionId)
            .bind("systemMechanisms", systemMechanisms)
            .bind("systemFamilyCode", systemFamilyCode)
            .bind("queryLimit", query.limit());
        if (query.evaluatorVersion() != null) {
            statement = statement.bind("evaluatorVersion", query.evaluatorVersion());
        }
        if (query.evaluatorVersionId() != null) {
            statement = statement.bind("evaluatorVersionId", query.evaluatorVersionId());
        }
        if (query.status() != null) {
            statement = statement.bind("status", query.status());
        }
        if (query.profileId() != null) {
            statement = statement.bind("profileId", query.profileId());
        }
        if (query.runId() != null) {
            statement = statement.bind("runId", query.runId());
        }
        if (query.from() != null) {
            statement = statement.bind("fromTime", timestamp(query.from()));
        }
        if (query.to() != null) {
            statement = statement.bind("toTime", timestamp(query.to()));
        }
        if (query.cursorStartedAt() != null) {
            statement = statement
                .bind("cursorStartedAt", timestamp(
                    query.cursorStartedAt()
                ))
                .bind("cursorRunId", query.cursorRunId());
        }
        return statement.map((row, ignored) -> summary(row)).all();
    }

    @Override
    public Flux<ExecutionSummary> listFleet(FleetExecutionQuery query) {
        StringBuilder sql = new StringBuilder(SELECT)
            .append(" AND run.project_id = :projectId")
            .append(" AND run.started_at >= :fromTime")
            .append(" AND run.started_at <= :asOf")
            .append(" AND run.id IN (")
            .append(" SELECT fleet_run.id")
            .append(" FROM push_evaluation_runs fleet_run")
            .append(" WHERE fleet_run.project_id = :projectId")
            .append(" AND fleet_run.started_at IS NOT NULL")
            .append(" AND fleet_run.started_at >= :fromTime")
            .append(" AND fleet_run.started_at <= :asOf")
            .append(" AND fleet_run.deleted_at IS NULL");
        appendRunScope(sql, "fleet_run", query.runScope());
        sql.append(" ORDER BY fleet_run.started_at DESC, fleet_run.id DESC")
            .append(" LIMIT :columnLimit")
            .append(" )");
        appendRunScope(sql, "run", query.runScope());
        sql.append(" ORDER BY run.started_at DESC, run.id DESC,")
            .append(" evaluator.evaluator_code")
            .append(" LIMIT :resultLimit");

        DatabaseClient.GenericExecuteSpec statement = database.sql(
                sql.toString()
            )
            .bind("projectId", query.projectId())
            .bind("fromTime", timestamp(query.from()))
            .bind("asOf", timestamp(query.asOf()))
            .bind("columnLimit", query.columnLimit())
            .bind("resultLimit", query.resultLimit())
            // The fleet matrix is for versioned configurable evaluators. The
            // system-only UNION arm needs bound parameters but is disabled.
            .bind("evaluatorCode", "__FLEET_NO_SYSTEM_EVALUATOR__")
            .bind("systemEvaluator", false)
            .bind("systemEvaluatorVersionId", new UUID(0L, 0L))
            .bind("systemMechanisms", "[\"DETERMINISTIC\"]")
            .bind("systemFamilyCode", "GENERAL");
        return statement.map((row, ignored) -> summary(row)).all();
    }

    @Override
    public Mono<ExecutionSummary> find(
        UUID projectId,
        String evaluatorCode,
        UUID runId
    ) {
        return list(new ExecutionQuery(
            projectId,
            evaluatorCode,
            null,
            null,
            null,
            null,
            runId,
            null,
            null,
            null,
            null,
            1
        )).next();
    }

    private static void appendRunScope(
        StringBuilder sql,
        String alias,
        String runScope
    ) {
        if (runScope == null || runScope.isBlank()
            || "ALL".equalsIgnoreCase(runScope)) {
            return;
        }
        if ("BATCH".equalsIgnoreCase(runScope)) {
            sql.append(" AND ").append(alias)
                .append(".run_type <> 'ROW_CORRECTION'");
            return;
        }
        if ("CORRECTIONS".equalsIgnoreCase(runScope)) {
            sql.append(" AND ").append(alias)
                .append(".run_type = 'ROW_CORRECTION'");
            return;
        }
        throw new IllegalArgumentException("Unsupported evaluator run scope");
    }

    @Override
    public Flux<ExecutionRow> findRows(
        UUID projectId,
        String evaluatorCode,
        UUID runId
    ) {
        return database.sql(SELECT_ROWS)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("runId", runId)
            .map((row, ignored) -> executionRow(row))
            .all();
    }

    @Override
    public Flux<LlmExchange> findLlmExchanges(
        UUID projectId,
        String evaluatorCode,
        UUID runId
    ) {
        return database.sql(SELECT_LLM_EXCHANGES)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("runId", runId)
            .map((row, ignored) -> new LlmExchange(
                uuid(row, "attempt_id"),
                text(row, "status"),
                text(row, "semantic_task_type"),
                text(row, "model_name"),
                text(row, "prompt_version"),
                text(row, "request_text"),
                row.get("response_text", String.class),
                row.get("unavailable_reason", String.class),
                integer(row, "input_tokens"),
                integer(row, "output_tokens"),
                number(row, "latency_millis"),
                instant(row, "started_at"),
                optionalInstant(row, "completed_at")
            ))
            .all();
    }

    @Override
    public Flux<ExecutionAttemptLineage> findAttemptLineage(
        UUID projectId,
        UUID runId,
        UUID evaluatorVersionId
    ) {
        return database.sql(SELECT_ATTEMPT_LINEAGE)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .bind("evaluatorVersionId", evaluatorVersionId)
            .map((row, ignored) -> {
                var subjects = objectMapper.convertValue(json(row, "subjects"),
                    new TypeReference<List<com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorExecutionContracts.ExecutionAttemptSubject>>() { });
                UUID resultId = row.get("stage_result_id", UUID.class);
                String status = text(row, "status");
                String lineageStatus = subjects.isEmpty() ? "UNAVAILABLE"
                    : resultId == null ? "SUBJECTS_RECORDED" : "RESULTS_RECORDED";
                String reason = subjects.isEmpty() ? "ROW_RESULT_MEMBERS_NOT_PERSISTED"
                    : resultId != null ? null : List.of("QUEUED", "RUNNING").contains(status)
                        ? "RESULT_PENDING" : "RESULT_NOT_PRODUCED";
                return new ExecutionAttemptLineage(
                    uuid(row, "attempt_id"), status,
                    text(row, "semantic_task_type"), instant(row, "started_at"),
                    optionalInstant(row, "completed_at"),
                    objectMapper.convertValue(json(row, "members"),
                        new TypeReference<List<ExecutionAttemptMember>>() { }),
                    lineageStatus, reason, subjects, resultId
                );
            })
            .all();
    }

    private ExecutionRow executionRow(Row row) {
        return new ExecutionRow(
            uuid(row, "row_id"),
            integer(row, "row_number"),
            text(row, "source_state"),
            json(row, "input_values"),
            json(row, "evaluator_result"),
            findings(row)
        );
    }

    private List<ExecutionFinding> findings(Row row) {
        try {
            return objectMapper.convertValue(
                json(row, "findings"),
                new TypeReference<List<ExecutionFinding>>() {
                }
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not decode evaluator execution findings",
                error
            );
        }
    }

    private UsageAttributionSummary usageAttribution(Row row) {
        int expectedAttempts = integer(
            row,
            "usage_expected_attempt_count"
        );
        int attributedAttempts = integer(
            row,
            "usage_attributed_attempt_count"
        );
        Json encoded = row.get("usage_attributions", Json.class);
        List<UsageAttributionLineage> lineage;
        try {
            lineage = encoded == null ? List.of() : objectMapper.readValue(
                encoded.asString(),
                new TypeReference<List<UsageAttributionLineage>>() {
                }
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not decode evaluator usage attribution", error
            );
        }
        int lineageAttempts = lineage.stream()
            .mapToInt(UsageAttributionLineage::attemptCount)
            .sum();
        if (attributedAttempts > expectedAttempts
            || lineageAttempts != attributedAttempts
            || expectedAttempts == 0 && attributedAttempts != 0) {
            throw new IllegalStateException(
                "Evaluator usage attribution completeness is inconsistent"
            );
        }
        if (attributedAttempts < expectedAttempts) {
            return new UsageAttributionSummary(
                attributedAttempts == 0
                    ? CostAttributionStatus.UNAVAILABLE
                    : CostAttributionStatus.PARTIAL,
                null,
                lineage
            );
        }
        if (lineage.isEmpty()) {
            return new UsageAttributionSummary(
                CostAttributionStatus.UNAVAILABLE, null, List.of()
            );
        }
        boolean fullyCosted = lineage.stream().allMatch(value ->
            value.status() == CostAttributionStatus.EXACT
                || value.status() == CostAttributionStatus.ALLOCATED
        );
        if (fullyCosted) {
            long currencies = lineage.stream()
                .map(UsageAttributionLineage::currency)
                .distinct()
                .count();
            boolean completeCost = lineage.stream().allMatch(
                value -> value.attributedCost() != null
            );
            if (currencies == 1 && completeCost) {
                CostAttributionStatus status = lineage.stream().anyMatch(
                    value -> value.status()
                        == CostAttributionStatus.ALLOCATED
                ) ? CostAttributionStatus.ALLOCATED
                    : CostAttributionStatus.EXACT;
                BigDecimal cost = lineage.stream()
                    .map(UsageAttributionLineage::attributedCost)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
                return new UsageAttributionSummary(status, cost, lineage);
            }
        }
        if (lineage.stream().allMatch(value -> value.status()
            == CostAttributionStatus.NOT_CONFIGURED)) {
            return new UsageAttributionSummary(
                CostAttributionStatus.NOT_CONFIGURED, null, lineage
            );
        }
        if (lineage.stream().allMatch(value -> value.status()
            == CostAttributionStatus.UNAVAILABLE)) {
            return new UsageAttributionSummary(
                CostAttributionStatus.UNAVAILABLE, null, lineage
            );
        }
        return new UsageAttributionSummary(
            CostAttributionStatus.PARTIAL, null, lineage
        );
    }

    @Override
    public Mono<ExecutionAttemptResult> findAttemptResult(UUID projectId, String evaluatorCode, UUID runId,
        UUID evaluatorVersionId, UUID attemptId, String itemRef) {
        return database.sql(SELECT_ATTEMPT_RESULT).bind("projectId",projectId).bind("evaluatorCode",evaluatorCode)
            .bind("runId",runId).bind("evaluatorVersionId",evaluatorVersionId).bind("attemptId",attemptId).bind("itemRef",itemRef)
            .map((row, ignored) -> {
                var subject = objectMapper.convertValue(json(row,"subject"),ExecutionAttemptSubject.class);
                var values = row.get("result_values",Json.class) == null ? null
                    : objectMapper.convertValue(json(row,"result_values"),AttemptResultValues.class);
                UUID resultId = row.get("stage_result_id",UUID.class);
                String status = text(row,"status");
                String state = values != null ? "AVAILABLE" : resultId != null ? "UNAVAILABLE"
                    : List.of("QUEUED","RUNNING").contains(status) ? "PENDING" : "NOT_PRODUCED";
                String reason = switch (state) {
                    case "AVAILABLE" -> null;
                    case "UNAVAILABLE" -> "RESULT_VALUES_NOT_PERSISTED";
                    case "PENDING" -> "RESULT_PENDING";
                    default -> "RESULT_NOT_PRODUCED";
                };
                return new ExecutionAttemptResult(com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.CONTRACT_VERSION,
                    projectId,evaluatorCode,evaluatorVersionId,runId,attemptId,status,subject,resultId,state,reason,values);
            }).one();
    }

    private com.fasterxml.jackson.databind.JsonNode json(
        Row row,
        String column
    ) {
        Json value = Objects.requireNonNull(row.get(column, Json.class), column);
        try {
            return objectMapper.readTree(value.asString());
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not decode evaluator execution " + column,
                error
            );
        }
    }

    private ExecutionSummary summary(Row row) {
        Instant startedAt = instant(row, "started_at");
        Instant completedAt = optionalInstant(row, "completed_at");
        long runLatency = completedAt == null
            ? 0 : Math.max(0, completedAt.toEpochMilli()
                              - startedAt.toEpochMilli());
        long semanticLatency = number(row, "semantic_latency_millis");
        UUID projectId = uuid(row, "project_id");
        UUID runId = uuid(row, "run_id");
        String status = text(row, "run_status");
        int findings = integer(row, "finding_count");
        int semanticAttempts = integer(row, "semantic_attempt_count");
        int incompleteSemanticAttempts = integer(
            row,
            "incomplete_semantic_attempt_count"
        );
        int totalRows = integer(row, "total_rows");
        String resultSchemaVersion = row.get(
            "result_schema_version",
            String.class
        );
        boolean numeric = "push-evaluator-result-envelope-v2".equals(
            resultSchemaVersion
        );
        int numericNotApplicable = integer(
            row,
            "numeric_not_applicable_count"
        );
        int numericScored = integer(row, "numeric_scored_count");
        int numericExpected = Math.max(0, totalRows - numericNotApplicable);
        BigDecimal averageScore = numeric
            ? row.get("numeric_average_score", BigDecimal.class)
            : null;
        if (averageScore != null) {
            averageScore = averageScore
                .setScale(6, RoundingMode.HALF_UP)
                .stripTrailingZeros();
        }
        BigDecimal scoreCoverage = numeric && numericExpected > 0
            ? BigDecimal.valueOf(numericScored)
                .divide(
                    BigDecimal.valueOf(numericExpected),
                    6,
                    RoundingMode.HALF_UP
                ).stripTrailingZeros()
            : null;
        UsageAttributionSummary usageAttribution = usageAttribution(row);
        return new ExecutionSummary(
            projectId,
            text(row, "evaluator_code"),
            uuid(row, "evaluator_version_id"),
            integer(row, "evaluator_version"),
            runId,
            uuid(row, "profile_id"),
            row.get("profile_family_id", UUID.class),
            text(row, "profile_name"),
            integer(row, "profile_version"),
            text(row, "family_code"),
            mechanisms(row),
            status,
            text(row, "source_state"),
            outcome(
                status,
                findings,
                numeric,
                averageScore,
                scoreCoverage,
                Boolean.TRUE.equals(row.get(
                    "llm_execution",
                    Boolean.class
                )),
                semanticAttempts,
                incompleteSemanticAttempts
            ),
            row.get("run_verdict", String.class),
            totalRows,
            integer(row, "processed_rows"),
            findings,
            semanticAttempts,
            integer(row, "input_tokens"),
            integer(row, "output_tokens"),
            semanticLatency > 0 ? semanticLatency : runLatency,
            row.get("latest_semantic_attempt_id", UUID.class),
            Boolean.TRUE.equals(row.get(
                "shared_semantic_trace",
                Boolean.class
            )),
            startedAt,
            completedAt,
            "/ai-agent-testing/push-quality/" + runId
                + "?projectId=" + projectId,
            resultSchemaVersion,
            averageScore,
            scoreCoverage,
            usageAttribution
        );
    }

    private List<String> mechanisms(Row row) {
        Json encoded = row.get("mechanisms", Json.class);
        if (encoded != null) {
            try {
                List<String> values = objectMapper.readValue(
                    encoded.asString(),
                    new TypeReference<List<String>>() {
                    }
                );
                if (!values.isEmpty()) {
                    return values;
                }
            } catch (Exception error) {
                throw new IllegalStateException(
                    "Could not decode evaluator execution mechanisms",
                    error
                );
            }
        }
        if (Boolean.TRUE.equals(row.get("llm_execution", Boolean.class))) {
            return List.of("LLM");
        }
        String executionMechanism = row.get(
            "execution_mechanism",
            String.class
        );
        if (executionMechanism != null && !executionMechanism.isBlank()) {
            return List.of(executionMechanism);
        }
        throw new IllegalStateException(
            "Exact evaluator execution mechanism is missing"
        );
    }

    private static OutcomeState outcome(
        String status,
        int findings,
        boolean numeric,
        BigDecimal averageScore,
        BigDecimal scoreCoverage,
        boolean llmExecution,
        int semanticAttempts,
        int incompleteSemanticAttempts
    ) {
        return switch (status) {
            case "COMPLETED" -> numeric
                ? averageScore != null
                    && scoreCoverage != null
                    && BigDecimal.ONE.compareTo(scoreCoverage) == 0
                    ? OutcomeState.SCORED
                    : OutcomeState.INCOMPLETE
                : llmExecution
                && (semanticAttempts == 0
                || incompleteSemanticAttempts > 0)
                ? OutcomeState.INCOMPLETE
                : findings == 0
                  ? OutcomeState.NO_VIOLATIONS
                  : OutcomeState.VIOLATIONS_FOUND;
            case "FAILED" -> OutcomeState.FAILED;
            case "CANCELLED" -> OutcomeState.CANCELLED;
            default -> OutcomeState.INCOMPLETE;
        };
    }

    private static UUID uuid(Row row, String column) {
        return Objects.requireNonNull(row.get(column, UUID.class), column);
    }

    private static String text(Row row, String column) {
        return Objects.requireNonNull(row.get(column, String.class), column);
    }

    private static int integer(Row row, String column) {
        return Objects.requireNonNull(row.get(column, Integer.class), column);
    }

    private static long number(Row row, String column) {
        return Objects.requireNonNull(row.get(column, Long.class), column);
    }

    private static Instant instant(Row row, String column) {
        return Objects.requireNonNull(
            row.get(column, OffsetDateTime.class),
            column
        ).toInstant();
    }

    private static Instant optionalInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return OffsetDateTime.ofInstant(instant, java.time.ZoneOffset.UTC);
    }
}
