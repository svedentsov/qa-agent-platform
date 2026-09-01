\set ON_ERROR_STOP on
\pset pager off
\if :{?run_id}
\else
\set run_id '01fcbc78-2d7c-42cb-8723-618006795c4e'
\endif
\if :{?profile_id}
\else
\set profile_id '190a9b7c-6a4e-4d1e-8057-438b55513e52'
\endif

-- Session-local views only: they leave no application data behind. PostgreSQL
-- does not permit CREATE TEMP VIEW after BEGIN READ ONLY, so create the views
-- first and run every evidence query/COPY in the read-only transaction below.
CREATE TEMP VIEW target_profile_evaluators AS
SELECT
  item->>'evaluatorCode' AS evaluator_code,
  item->>'familyCode' AS family_code,
  (item #>> '{versionBinding,evaluatorVersionId}')::uuid AS evaluator_version_id,
  definition.label,
  definition.description,
  version.version_number,
  version.runtime_configuration_json->>'mechanism' AS mechanism,
  version.compiled_prompt
FROM push_evaluation_profiles profile
CROSS JOIN LATERAL jsonb_array_elements(
  profile.model_capability_profile->'evaluators'
) item
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = item->>'evaluatorCode'
JOIN push_evaluator_template_versions version
  ON version.id = (item #>> '{versionBinding,evaluatorVersionId}')::uuid
WHERE profile.id = :'profile_id'::uuid;

CREATE TEMP VIEW target_results AS
SELECT
  row.row_number,
  evaluation.status AS row_status,
  result.value AS result
FROM push_evaluation_rows row
JOIN push_row_evaluations evaluation
  ON evaluation.id = row.latest_row_evaluation_id
CROSS JOIN LATERAL jsonb_array_elements(
  COALESCE(evaluation.display_metrics_json->'evaluatorResults', '[]'::jsonb)
) result
WHERE row.run_id = :'run_id'::uuid;

CREATE TEMP VIEW target_attempts AS
SELECT
  upper(split_part(
    batch.expected_references_json->0->>'itemRef',
    ':',
    3
  )) AS evaluator_code,
  row.row_number,
  batch.id AS semantic_batch_id,
  attempt.id AS attempt_id,
  attempt.attempt_number,
  attempt.status,
  attempt.failure_reason_code,
  exchange.request_text,
  exchange.response_text,
  exchange.unavailable_reason,
  exchange.created_at
FROM push_semantic_batches batch
JOIN push_semantic_stage_attempts attempt
  ON attempt.semantic_batch_id = batch.id
LEFT JOIN push_semantic_llm_exchanges exchange
  ON exchange.attempt_id = attempt.id
LEFT JOIN push_row_evaluations row_evaluation
  ON row_evaluation.id = attempt.row_evaluation_id
LEFT JOIN push_evaluation_rows row
  ON row.run_id = row_evaluation.source_run_id
 AND row.id = row_evaluation.source_row_id
WHERE batch.run_id = :'run_id'::uuid
  AND batch.semantic_task_type = 'CONFIGURABLE_EVALUATOR_EXECUTE';

BEGIN TRANSACTION READ ONLY;

\o /tmp/v724-targeted-read-only-audit.txt
\echo 'RUN'
SELECT id,
       profile_id,
       profile_version,
       status,
       processed_rows,
       total_rows,
       partial_failure_count,
       failure_code,
       completed_at
FROM push_evaluation_runs
WHERE id = :'run_id'::uuid;

\echo 'CARDINALITY_AND_CONTRACT'
WITH per_row AS (
  SELECT row_number,
         max(row_status) AS row_status,
         count(*) AS result_count,
         count(DISTINCT result->>'evaluatorCode') AS distinct_result_count
  FROM target_results
  GROUP BY row_number
)
SELECT (SELECT count(*) FROM per_row) AS rows,
       (SELECT count(*) FROM per_row WHERE row_status = 'COMPLETED')
         AS completed_rows,
       (SELECT min(result_count) FROM per_row) AS min_results_per_row,
       (SELECT max(result_count) FROM per_row) AS max_results_per_row,
       (SELECT count(*) FROM target_results) AS terminal_envelopes,
       (SELECT count(*) FROM per_row WHERE result_count <> 95) AS rows_not_95,
       (SELECT count(*) FROM per_row
         WHERE result_count <> distinct_result_count)
         AS rows_with_duplicate_codes,
       (SELECT count(*) FROM target_results
         WHERE result->>'status' NOT IN ('COMPLETED', 'SKIPPED'))
         AS non_terminal_or_failed,
       (SELECT count(*) FROM target_results
         WHERE result->>'applicability' = 'APPLICABLE'
           AND ((result->>'rawScore') IS NULL
             OR (result->>'rawScore')::numeric NOT BETWEEN 0 AND 1))
         AS bad_numeric_scores,
       (SELECT count(*) FROM target_results
         WHERE result->>'applicability' = 'APPLICABLE'
           AND nullif(btrim(result->>'reason'), '') IS NULL)
         AS missing_reasons,
       (SELECT count(*) FROM target_results
         WHERE result->>'applicability' = 'APPLICABLE'
           AND COALESCE(result->>'reason', '') !~ '[А-Яа-яЁё]')
         AS reasons_without_cyrillic;

\echo 'STATUS_DISTRIBUTION'
SELECT result->>'status' AS status,
       result->>'applicability' AS applicability,
       result->>'executionStatus' AS execution_status,
       count(*) AS envelopes
FROM target_results
GROUP BY 1, 2, 3
ORDER BY 1, 2, 3;

\echo 'SKIPPED_OWNERS'
SELECT result->>'evaluatorCode' AS evaluator_code,
       count(*) AS skipped_count
FROM target_results
WHERE result->>'status' = 'SKIPPED'
GROUP BY 1
ORDER BY 1;

\echo 'V724_OWNER_RESULTS'
SELECT row_number,
       result->>'evaluatorCode' AS evaluator_code,
       result->>'status' AS status,
       result->>'applicability' AS applicability,
       result->>'rawScore' AS raw_score,
       result->>'reason' AS reason,
       result->'evidence' AS evidence
FROM target_results
WHERE result->>'evaluatorCode' IN (
  'TOV_HEALTH_CLAIM_GROUNDING',
  'TOV_PRODUCT_PROPERTY_GROUNDING',
  'TOV_PRODUCT_SCENARIO_FIT'
)
ORDER BY row_number, evaluator_code;

\echo 'LLM_EXCHANGES'
SELECT count(*) AS exchanges,
       count(*) FILTER (
         WHERE request_text IS NULL OR request_text = ''
       ) AS empty_requests,
       count(*) FILTER (
         WHERE response_text IS NULL OR response_text = ''
       ) AS empty_responses,
       count(*) FILTER (
         WHERE unavailable_reason IS NOT NULL
       ) AS unavailable_exchanges,
       count(*) FILTER (
         WHERE response_text IS NOT NULL
           AND response_text <> ''
           AND response_text !~
             '"score"[[:space:]]*:[[:space:]]*[0-9]+([.][0-9]+)?[[:space:]]*}[[:space:]]*][[:space:]]*}[[:space:]]*$'
       ) AS responses_without_score_last
FROM push_semantic_llm_exchanges
WHERE run_id = :'run_id'::uuid;

\echo 'STAGE_ATTEMPTS'
SELECT status,
       count(*) AS attempts,
       count(*) FILTER (WHERE failure_reason_code IS NOT NULL) AS failures,
       sum(input_tokens) AS input_tokens,
       sum(output_tokens) AS output_tokens
FROM push_semantic_stage_attempts
WHERE run_id = :'run_id'::uuid
GROUP BY status
ORDER BY status;

\echo 'BUDGET_TELEMETRY'
SELECT count(*) AS reservations,
       count(*) FILTER (WHERE telemetry_recorded_at IS NULL)
         AS missing_telemetry,
       sum(actual_input_tokens) AS actual_input_tokens,
       sum(actual_output_tokens) AS actual_output_tokens
FROM push_semantic_budget_reservations
WHERE run_id = :'run_id'::uuid;

\echo 'OWNER_SCOPE_GATE'
WITH actual AS (
  SELECT row_number,
         result->>'evaluatorCode' AS evaluator_code,
         (result->>'rawScore')::numeric AS raw_score
  FROM target_results
  WHERE result->>'evaluatorCode' IN (
    'TOV_HEALTH_CLAIM_GROUNDING',
    'TOV_PRODUCT_PROPERTY_GROUNDING',
    'TOV_PRODUCT_SCENARIO_FIT'
  )
), expected(row_number, evaluator_code, expected_score) AS (
  VALUES
    (1, 'TOV_HEALTH_CLAIM_GROUNDING', 1.0),
    (1, 'TOV_PRODUCT_PROPERTY_GROUNDING', 1.0),
    (1, 'TOV_PRODUCT_SCENARIO_FIT', 1.0),
    (2, 'TOV_HEALTH_CLAIM_GROUNDING', 1.0),
    (2, 'TOV_PRODUCT_PROPERTY_GROUNDING', 1.0),
    (2, 'TOV_PRODUCT_SCENARIO_FIT', 1.0),
    (3, 'TOV_HEALTH_CLAIM_GROUNDING', 0.0),
    (3, 'TOV_PRODUCT_PROPERTY_GROUNDING', 1.0),
    (3, 'TOV_PRODUCT_SCENARIO_FIT', 1.0),
    (4, 'TOV_HEALTH_CLAIM_GROUNDING', 0.0),
    (4, 'TOV_PRODUCT_PROPERTY_GROUNDING', 1.0),
    (4, 'TOV_PRODUCT_SCENARIO_FIT', 1.0),
    (5, 'TOV_HEALTH_CLAIM_GROUNDING', 0.0),
    (5, 'TOV_PRODUCT_PROPERTY_GROUNDING', 1.0),
    (5, 'TOV_PRODUCT_SCENARIO_FIT', 1.0),
    (6, 'TOV_HEALTH_CLAIM_GROUNDING', 1.0),
    (6, 'TOV_PRODUCT_PROPERTY_GROUNDING', 0.5),
    (6, 'TOV_PRODUCT_SCENARIO_FIT', 1.0),
    (7, 'TOV_HEALTH_CLAIM_GROUNDING', 1.0),
    (7, 'TOV_PRODUCT_PROPERTY_GROUNDING', 1.0),
    (7, 'TOV_PRODUCT_SCENARIO_FIT', 0.5),
    (8, 'TOV_HEALTH_CLAIM_GROUNDING', 1.0),
    (8, 'TOV_PRODUCT_PROPERTY_GROUNDING', 1.0),
    (8, 'TOV_PRODUCT_SCENARIO_FIT', 1.0),
    (9, 'TOV_HEALTH_CLAIM_GROUNDING', 1.0),
    (9, 'TOV_PRODUCT_PROPERTY_GROUNDING', 1.0),
    (9, 'TOV_PRODUCT_SCENARIO_FIT', 0.5),
    (10, 'TOV_HEALTH_CLAIM_GROUNDING', 1.0),
    (10, 'TOV_PRODUCT_PROPERTY_GROUNDING', 0.5),
    (10, 'TOV_PRODUCT_SCENARIO_FIT', 0.5)
)
SELECT count(*) FILTER (
         WHERE abs(actual.raw_score - expected.expected_score) < 0.000001
       ) AS passed,
       count(*) FILTER (
         WHERE abs(actual.raw_score - expected.expected_score) >= 0.000001
       ) AS failed,
       jsonb_agg(
         jsonb_build_object(
           'rowNumber', actual.row_number,
           'evaluatorCode', actual.evaluator_code,
           'expectedScore', expected.expected_score,
           'actualScore', actual.raw_score
         ) ORDER BY actual.row_number, actual.evaluator_code
       ) FILTER (
         WHERE abs(actual.raw_score - expected.expected_score) >= 0.000001
       ) AS failures
FROM actual
JOIN expected USING (row_number, evaluator_code);
\o

COPY (
  WITH ranked_results AS (
    SELECT *,
           row_number() OVER (
             PARTITION BY result->>'evaluatorCode'
             ORDER BY
               CASE result->>'status' WHEN 'COMPLETED' THEN 0 ELSE 1 END,
               row_number
           ) AS result_rank
    FROM target_results
  ), ranked_attempts AS (
    SELECT *,
           row_number() OVER (
             PARTITION BY evaluator_code
             ORDER BY
               CASE status WHEN 'COMPLETED' THEN 0 ELSE 1 END,
               created_at,
               attempt_number
           ) AS attempt_rank
    FROM target_attempts
  )
  SELECT jsonb_build_object(
    'evaluatorCode', profile.evaluator_code,
    'label', profile.label,
    'description', profile.description,
    'familyCode', profile.family_code,
    'mechanism', profile.mechanism,
    'evaluatorVersionId', profile.evaluator_version_id,
    'versionNumber', profile.version_number,
    'compiledPrompt', profile.compiled_prompt,
    'sampleRowNumber', result.row_number,
    'sampleResult', result.result,
    'attemptId', attempt.attempt_id,
    'attemptNumber', attempt.attempt_number,
    'attemptStatus', attempt.status,
    'failureReasonCode', attempt.failure_reason_code,
    'requestText', attempt.request_text,
    'responseText', attempt.response_text,
    'noCallReason', CASE
      WHEN attempt.attempt_id IS NOT NULL THEN NULL
      WHEN profile.mechanism = 'DETERMINISTIC'
        THEN 'DETERMINISTIC_EVALUATOR_NO_LLM_CALL_EXPECTED'
      WHEN result.result->>'status' = 'SKIPPED'
        THEN 'SKIPPED_NOT_APPLICABLE_EMPTY_INSIGHT_CONTEXT'
      ELSE 'MISSING_LLM_ATTEMPT_UNEXPLAINED'
    END
  )::text
  FROM target_profile_evaluators profile
  LEFT JOIN ranked_results result
    ON result.result->>'evaluatorCode' = profile.evaluator_code
   AND result.result_rank = 1
  LEFT JOIN ranked_attempts attempt
    ON attempt.evaluator_code = profile.evaluator_code
   AND attempt.attempt_rank = 1
  ORDER BY profile.evaluator_code
) TO '/tmp/v724-targeted-evaluator-traces.jsonl'
  WITH (
    FORMAT csv,
    DELIMITER E'\x1f',
    QUOTE E'\x01',
    ESCAPE E'\x01',
    ENCODING 'UTF8'
  );

COPY (
  SELECT jsonb_build_object(
    'rowNumber', row_number,
    'evaluatorCode', result->>'evaluatorCode',
    'status', result->>'status',
    'applicability', result->>'applicability',
    'executionStatus', result->>'executionStatus',
    'rawScore', result->'rawScore',
    'reason', result->>'reason',
    'evidence', result->'evidence'
  )::text
  FROM target_results
  WHERE result->>'evaluatorCode' IN (
    'TOV_HEALTH_CLAIM_GROUNDING',
    'TOV_PRODUCT_PROPERTY_GROUNDING',
    'TOV_PRODUCT_SCENARIO_FIT'
  )
  ORDER BY row_number, result->>'evaluatorCode'
) TO '/tmp/v724-targeted-owner-results.jsonl'
  WITH (
    FORMAT csv,
    DELIMITER E'\x1f',
    QUOTE E'\x01',
    ESCAPE E'\x01',
    ENCODING 'UTF8'
  );

COPY (
  WITH result_stats AS (
    SELECT result->>'evaluatorCode' AS evaluator_code,
           count(*) AS result_count,
           count(*) FILTER (WHERE result->>'status' = 'COMPLETED')
             AS completed_results,
           count(*) FILTER (WHERE result->>'status' = 'SKIPPED')
             AS skipped_results,
           min((result->>'rawScore')::numeric) FILTER (
             WHERE result->>'status' = 'COMPLETED'
           ) AS min_score,
           max((result->>'rawScore')::numeric) FILTER (
             WHERE result->>'status' = 'COMPLETED'
           ) AS max_score
    FROM target_results
    GROUP BY 1
  ), attempt_stats AS (
    SELECT evaluator_code,
           count(*) AS attempts,
           count(*) FILTER (WHERE status = 'COMPLETED')
             AS completed_attempts,
           count(*) FILTER (WHERE failure_reason_code IS NOT NULL)
             AS failures,
           count(*) FILTER (
             WHERE request_text IS NULL OR request_text = ''
           ) AS missing_requests,
           count(*) FILTER (
             WHERE response_text IS NULL OR response_text = ''
           ) AS missing_responses
    FROM target_attempts
    GROUP BY 1
  )
  SELECT profile.evaluator_code,
         profile.label,
         profile.mechanism,
         profile.version_number,
         COALESCE(result.result_count, 0) AS result_count,
         COALESCE(result.completed_results, 0) AS completed_results,
         COALESCE(result.skipped_results, 0) AS skipped_results,
         result.min_score,
         result.max_score,
         COALESCE(attempt.attempts, 0) AS llm_attempts,
         COALESCE(attempt.completed_attempts, 0) AS completed_llm_attempts,
         COALESCE(attempt.failures, 0) AS llm_failures,
         COALESCE(attempt.missing_requests, 0) AS missing_requests,
         COALESCE(attempt.missing_responses, 0) AS missing_responses
  FROM target_profile_evaluators profile
  LEFT JOIN result_stats result USING (evaluator_code)
  LEFT JOIN attempt_stats attempt USING (evaluator_code)
  ORDER BY profile.evaluator_code
) TO '/tmp/v724-targeted-evaluator-matrix.csv'
  WITH (FORMAT csv, HEADER true, ENCODING 'UTF8');

ROLLBACK;
