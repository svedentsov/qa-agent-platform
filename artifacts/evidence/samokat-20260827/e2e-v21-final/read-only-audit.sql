\pset pager off
\set ON_ERROR_STOP on
\set run_id '3188dfb5-13b7-443b-b972-8588f386b540'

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

\echo 'ATTEMPTS_AND_RESULTS'
SELECT status,
       count(*) AS attempts,
       count(*) FILTER (WHERE failure_reason_code IS NOT NULL) AS failures,
       sum(input_tokens) AS input_tokens,
       sum(output_tokens) AS output_tokens
FROM push_semantic_stage_attempts
WHERE run_id = :'run_id'::uuid
GROUP BY status
ORDER BY status;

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

ROLLBACK;
