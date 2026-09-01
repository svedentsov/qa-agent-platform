\pset pager off
\set ON_ERROR_STOP on
\set run_id '3705743c-9435-4297-a822-4a135d035dc8'

BEGIN TRANSACTION READ ONLY;

\echo 'RUN'
SELECT id,
       profile_id,
       profile_version,
       status,
       progress,
       processed_rows,
       total_rows,
       partial_failure_count,
       total_score,
       score_formula_result_json ->> 'score' AS exact_formula_score,
       score_formula_result_json ->> 'displayScore' AS display_score,
       verdict,
       failure_code,
       completed_at
FROM push_evaluation_runs
WHERE id = :'run_id'::uuid;

\echo 'PROFILE_SNAPSHOT'
SELECT profile.id,
       profile.version,
       profile.status,
       jsonb_array_length(profile.rules_json -> 'selectedRuleCodes')
         AS evaluator_bindings,
       jsonb_array_length(
         profile.thresholds_json -> 'scoreFormula' -> 'definition'
           -> 'evaluatorWeights'
       ) AS formula_weights,
       profile.thresholds_json -> 'scoreFormula' -> 'definition' -> 'groups'
         AS groups
FROM push_evaluation_profiles profile
WHERE profile.id = (
    SELECT run.profile_id
    FROM push_evaluation_runs run
    WHERE run.id = :'run_id'::uuid
);

\echo 'RESULT_CARDINALITY_AND_CONTRACT'
WITH flat AS (
    SELECT row.row_number,
           evaluation.status AS row_status,
           result.value AS result
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation
      ON evaluation.id = row.latest_row_evaluation_id
    CROSS JOIN LATERAL jsonb_array_elements(
        COALESCE(
            evaluation.display_metrics_json -> 'evaluatorResults',
            '[]'::jsonb
        )
    ) result
    WHERE row.run_id = :'run_id'::uuid
), per_row AS (
    SELECT row_number,
           max(row_status) AS row_status,
           count(*) AS result_count,
           count(DISTINCT result ->> 'evaluatorCode') AS distinct_result_count
    FROM flat
    GROUP BY row_number
)
SELECT (SELECT count(*) FROM per_row) AS rows,
       (SELECT count(*) FROM per_row WHERE row_status = 'COMPLETED')
         AS completed_rows,
       (SELECT min(result_count) FROM per_row) AS min_results_per_row,
       (SELECT max(result_count) FROM per_row) AS max_results_per_row,
       (SELECT count(*) FROM flat) AS accepted_results,
       (SELECT count(DISTINCT result ->> 'evaluatorCode') FROM flat)
         AS evaluator_codes,
       (SELECT count(*) FROM per_row WHERE result_count <> 94)
         AS rows_not_94,
       (SELECT count(*) FROM per_row
         WHERE result_count <> distinct_result_count)
         AS rows_with_duplicates,
       (SELECT count(*) FROM flat
         WHERE result ->> 'status' NOT IN ('COMPLETED', 'SKIPPED'))
         AS non_terminal_results,
       (SELECT count(*) FROM flat
         WHERE result ->> 'executionStatus' NOT IN ('COMPLETED', 'NOT_CALLED'))
         AS bad_execution_status,
       (SELECT count(*) FROM flat
         WHERE result ->> 'applicability' = 'APPLICABLE'
           AND (result ->> 'rawScore' IS NULL
             OR (result ->> 'rawScore')::numeric NOT BETWEEN 0 AND 1))
         AS bad_numeric_scores,
       (SELECT count(*) FROM flat
         WHERE result ->> 'applicability' = 'APPLICABLE'
           AND nullif(btrim(result ->> 'reason'), '') IS NULL)
         AS missing_reasons,
       (SELECT count(*) FROM flat
         WHERE result ->> 'applicability' = 'APPLICABLE'
           AND COALESCE(result ->> 'reason', '') !~ '[А-Яа-яЁё]')
         AS reasons_without_cyrillic;

\echo 'RESULT_STATUS_COUNTS'
WITH flat AS (
    SELECT result.value AS result
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation
      ON evaluation.id = row.latest_row_evaluation_id
    CROSS JOIN LATERAL jsonb_array_elements(
        evaluation.display_metrics_json -> 'evaluatorResults'
    ) result
    WHERE row.run_id = :'run_id'::uuid
)
SELECT result ->> 'applicability' AS applicability,
       result ->> 'executionStatus' AS execution_status,
       result ->> 'status' AS status,
       count(*) AS result_count
FROM flat
GROUP BY 1, 2, 3
ORDER BY 1, 2, 3;

\echo 'NOT_APPLICABLE_CODES'
WITH flat AS (
    SELECT result.value AS result
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation
      ON evaluation.id = row.latest_row_evaluation_id
    CROSS JOIN LATERAL jsonb_array_elements(
        evaluation.display_metrics_json -> 'evaluatorResults'
    ) result
    WHERE row.run_id = :'run_id'::uuid
)
SELECT result ->> 'evaluatorCode' AS evaluator_code,
       count(*) AS skipped_rows
FROM flat
WHERE result ->> 'applicability' = 'NOT_APPLICABLE'
GROUP BY 1
ORDER BY 1;

\echo 'ROW_VERDICTS'
SELECT effective_verdict,
       count(*) AS rows
FROM push_evaluation_rows
WHERE run_id = :'run_id'::uuid
GROUP BY effective_verdict
ORDER BY effective_verdict;

SELECT row_number,
       round(quality_score::numeric, 5) AS quality_score,
       effective_verdict
FROM push_evaluation_rows
WHERE run_id = :'run_id'::uuid
ORDER BY row_number;

\echo 'NUMERIC_SCORE_DISTRIBUTION'
WITH flat AS (
    SELECT (result.value ->> 'rawScore')::numeric AS raw_score
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation
      ON evaluation.id = row.latest_row_evaluation_id
    CROSS JOIN LATERAL jsonb_array_elements(
        evaluation.display_metrics_json -> 'evaluatorResults'
    ) result
    WHERE row.run_id = :'run_id'::uuid
      AND result.value ->> 'applicability' = 'APPLICABLE'
)
SELECT count(DISTINCT raw_score) AS distinct_scores,
       min(raw_score) AS min_score,
       max(raw_score) AS max_score,
       count(*) FILTER (WHERE mod(raw_score * 100, 25) <> 0)
         AS non_quarter_results
FROM flat;

\echo 'KEY_OWNER_RESULTS'
WITH flat AS (
    SELECT row.row_number,
           result.value ->> 'evaluatorCode' AS evaluator_code,
           (result.value ->> 'rawScore')::numeric AS raw_score,
           result.value ->> 'evaluatorVersion' AS evaluator_version,
           result.value ->> 'reason' AS reason,
           result.value -> 'evidence' AS evidence
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation
      ON evaluation.id = row.latest_row_evaluation_id
    CROSS JOIN LATERAL jsonb_array_elements(
        evaluation.display_metrics_json -> 'evaluatorResults'
    ) result
    WHERE row.run_id = :'run_id'::uuid
)
SELECT row_number,
       evaluator_code,
       raw_score,
       evaluator_version,
       reason,
       evidence
FROM flat
WHERE (row_number IN (4, 6, 12, 18)
       AND evaluator_code = 'TOV_PART_COHERENCE')
   OR (row_number IN (14, 19)
       AND evaluator_code = 'TOV_PRAGMATIC_APPROPRIATENESS')
   OR (row_number = 15
       AND evaluator_code = 'TOV_RUSSIAN_COLLOCATION')
   OR (row_number = 7
       AND evaluator_code = 'TOV_RUSSIAN_ORTHOGRAPHY')
   OR (row_number = 20
       AND evaluator_code = 'TOV_RUSSIAN_AGREEMENT')
ORDER BY row_number, evaluator_code;

\echo 'PROVIDER_AND_PROMPT_CONTRACT'
SELECT count(*) AS exchanges,
       count(*) FILTER (WHERE exchange.unavailable_reason IS NOT NULL)
         AS unavailable_exchanges,
       count(*) FILTER (WHERE exchange.request_text IS NULL
                          OR exchange.request_text = '') AS empty_requests,
       count(*) FILTER (WHERE exchange.response_text IS NULL
                          OR exchange.response_text = '') AS empty_responses,
       count(*) FILTER (
           WHERE left(
               exchange.request_text,
               length(E'[system]\n' || version.compiled_prompt)
           ) <> E'[system]\n' || version.compiled_prompt
       ) AS prompt_snapshot_mismatches,
       count(*) FILTER (WHERE exchange.request_text LIKE '%"evidenceIndex"%')
         AS legacy_evidence_index_requests,
       count(*) FILTER (
           WHERE exchange.request_text LIKE '%"campaignType"%'
              OR exchange.request_text LIKE '%"locale"%'
              OR exchange.request_text LIKE '%"platform"%'
              OR exchange.request_text LIKE '%"provider"%'
       ) AS removed_context_fields_in_requests,
       count(*) FILTER (
           WHERE exchange.response_text IS NOT NULL
             AND exchange.response_text <> ''
             AND exchange.response_text !~
               '"score"[[:space:]]*:[[:space:]]*[0-9]+([.][0-9]+)?[[:space:]]*}[[:space:]]*][[:space:]]*}[[:space:]]*$'
       ) AS responses_without_score_last
FROM push_semantic_llm_exchanges exchange
JOIN push_evaluator_template_versions version
  ON version.id = split_part(exchange.prompt_version, ':', 2)::uuid
WHERE exchange.run_id = :'run_id'::uuid;

\echo 'RETRY_RECOVERY'
WITH batches AS (
    SELECT semantic_batch_id,
           count(*) AS attempts,
           count(*) FILTER (WHERE status = 'COMPLETED') AS completed,
           count(*) FILTER (WHERE status = 'RETRYABLE_FAILURE') AS retryable
    FROM push_semantic_stage_attempts
    WHERE run_id = :'run_id'::uuid
    GROUP BY semantic_batch_id
)
SELECT count(*) AS batches,
       min(attempts) AS min_attempts,
       max(attempts) AS max_attempts,
       count(*) FILTER (WHERE completed <> 1)
         AS batches_without_single_completion,
       count(*) FILTER (WHERE retryable > 0 AND completed = 1)
         AS recovered_retry_batches
FROM batches;

SELECT status,
       failure_reason_code,
       count(*) AS attempts,
       sum(input_tokens) AS input_tokens,
       sum(output_tokens) AS output_tokens
FROM push_semantic_stage_attempts
WHERE run_id = :'run_id'::uuid
GROUP BY status, failure_reason_code
ORDER BY status, failure_reason_code;

SELECT output_schema_version,
       count(*) AS stage_results,
       sum(result_count) AS accepted_result_count
FROM push_semantic_stage_results
WHERE run_id = :'run_id'::uuid
GROUP BY output_schema_version
ORDER BY output_schema_version;

\echo 'BUDGET_TELEMETRY'
SELECT count(*) AS reservations,
       count(*) FILTER (WHERE telemetry_recorded_at IS NULL)
         AS missing_telemetry,
       sum(reserved_tokens) AS reserved_tokens,
       sum(actual_input_tokens) AS actual_input_tokens,
       sum(actual_output_tokens) AS actual_output_tokens
FROM push_semantic_budget_reservations
WHERE run_id = :'run_id'::uuid;

\echo 'RECOVERED_ZERO_TOKEN_PROVIDER_FAILURE'
WITH missing AS (
    SELECT *
    FROM push_semantic_budget_reservations
    WHERE run_id = :'run_id'::uuid
      AND telemetry_recorded_at IS NULL
)
SELECT row.row_number,
       attempt.semantic_batch_id,
       attempt.attempt_number,
       attempt.status,
       attempt.failure_reason_code,
       attempt.input_tokens,
       attempt.output_tokens,
       attempt.latency_millis,
       subsequent.attempt_number AS retry_attempt,
       subsequent.status AS retry_status,
       subsequent.input_tokens AS retry_input_tokens,
       subsequent.output_tokens AS retry_output_tokens
FROM missing
JOIN push_semantic_stage_attempts attempt
  ON attempt.id = missing.attempt_id
JOIN push_evaluation_rows row
  ON row.latest_row_evaluation_id = attempt.row_evaluation_id
JOIN push_semantic_stage_attempts subsequent
  ON subsequent.semantic_batch_id = attempt.semantic_batch_id
 AND subsequent.attempt_number = attempt.attempt_number + 1
ORDER BY row.row_number;

ROLLBACK;
