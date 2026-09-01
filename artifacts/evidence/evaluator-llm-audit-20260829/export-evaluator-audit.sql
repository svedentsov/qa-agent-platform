\set ON_ERROR_STOP on

-- Read-only evidence export for the v22/94 profile used by the stopped
-- sequential E2E campaign. Files are written inside the postgres container
-- and copied to this evidence directory by the audit procedure.

CREATE TEMP TABLE audit_run_scope(run_id uuid PRIMARY KEY);
INSERT INTO audit_run_scope(run_id) VALUES
  ('14193f67-1cf2-4d13-b89f-60250eae86b6'),
  ('99300726-cba0-48ab-b25d-bee9a3bed8f3'),
  ('f5f0084b-0c0e-4225-b9b7-ffacc2543c4d'),
  ('c51dace2-cc5c-42f0-8c8d-a6cdbdd0793c'),
  ('b99158fa-57c1-4d0d-9141-2e578ae9fccc'),
  ('5a4a4873-78e2-4bf2-bbed-ea6e46b534a3'),
  ('88d2e71e-dc52-4e56-b219-a81283dfd340'),
  ('49825bc3-ad93-433e-b4a6-2c79f09e8aee'),
  ('085da4bf-a799-41db-97ab-c7f3f691656c');

CREATE TEMP VIEW audit_profile_evaluators AS
SELECT
  item->>'evaluatorCode' AS evaluator_code,
  item->>'familyCode' AS family_code,
  (item #>> '{versionBinding,evaluatorVersionId}')::uuid AS evaluator_version_id,
  d.label,
  d.description,
  v.version_number,
  v.runtime_configuration_json->>'mechanism' AS mechanism,
  v.runtime_configuration_json #>> '{output,scoreScale,mode}' AS score_mode,
  COALESCE(v.runtime_configuration_json #>> '{output,evidenceRequired}', 'false')::boolean AS evidence_required,
  v.compiled_prompt
FROM push_evaluation_profiles p
CROSS JOIN LATERAL jsonb_array_elements(p.model_capability_profile->'evaluators') item
JOIN push_evaluator_template_definitions d
  ON d.evaluator_code = item->>'evaluatorCode'
JOIN push_evaluator_template_versions v
  ON v.id = (item #>> '{versionBinding,evaluatorVersionId}')::uuid
WHERE p.id = '86d008d6-ce43-4db0-8349-68a433bc96be';

CREATE TEMP VIEW audit_latest_row_results AS
SELECT
  r.run_id,
  r.row_number,
  re.id AS row_evaluation_id,
  result
FROM push_evaluation_rows r
JOIN audit_run_scope scope ON scope.run_id = r.run_id
JOIN push_row_evaluations re ON re.id = r.latest_row_evaluation_id
CROSS JOIN LATERAL jsonb_array_elements(COALESCE(re.display_metrics_json->'evaluatorResults', '[]'::jsonb)) result;

CREATE TEMP VIEW audit_attempts AS
SELECT
  upper(split_part(b.expected_references_json->0->>'itemRef', ':', 3)) AS evaluator_code,
  b.run_id,
  r.row_number,
  b.id AS semantic_batch_id,
  s.id AS attempt_id,
  s.attempt_number,
  s.status,
  s.failure_reason_code,
  e.request_text,
  e.response_text,
  e.created_at
FROM push_semantic_batches b
JOIN audit_run_scope scope ON scope.run_id = b.run_id
JOIN push_semantic_stage_attempts s ON s.semantic_batch_id = b.id
LEFT JOIN push_semantic_llm_exchanges e ON e.attempt_id = s.id
LEFT JOIN push_row_evaluations re ON re.id = s.row_evaluation_id
LEFT JOIN push_evaluation_rows r
  ON r.run_id = re.source_run_id
 AND r.id = re.source_row_id
WHERE b.semantic_task_type = 'CONFIGURABLE_EVALUATOR_EXECUTE';

COPY (
  WITH result_stats AS (
    SELECT
      result->>'evaluatorCode' AS evaluator_code,
      count(*) AS result_count,
      count(*) FILTER (WHERE result->>'status' = 'COMPLETED') AS completed_results,
      count(*) FILTER (WHERE result->>'status' = 'FAILED') AS failed_results,
      count(*) FILTER (WHERE result->>'status' = 'SKIPPED') AS skipped_results,
      count(*) FILTER (WHERE result->>'status' = 'COMPLETED' AND COALESCE(result->>'reason', '') !~ '[А-Яа-яЁё]') AS non_russian_final_reasons,
      count(*) FILTER (WHERE result->>'status' = 'COMPLETED' AND btrim(COALESCE(result->>'reason', '')) = '') AS empty_final_reasons,
      count(*) FILTER (WHERE result->>'status' = 'COMPLETED' AND result ? 'rawScore') AS numeric_results,
      count(DISTINCT result->>'rawScore') FILTER (WHERE result->>'status' = 'COMPLETED' AND result ? 'rawScore') AS distinct_scores,
      min((result->>'rawScore')::numeric) FILTER (WHERE result->>'status' = 'COMPLETED' AND result ? 'rawScore') AS min_score,
      max((result->>'rawScore')::numeric) FILTER (WHERE result->>'status' = 'COMPLETED' AND result ? 'rawScore') AS max_score,
      count(*) FILTER (
        WHERE result->>'status' = 'COMPLETED'
          AND result ? 'rawScore'
          AND (result->>'rawScore')::numeric NOT IN (0, 0.25, 0.5, 0.75, 1)
      ) AS arbitrary_decimal_scores,
      count(*) FILTER (
        WHERE result->>'status' = 'COMPLETED'
          AND result ? 'rawScore'
          AND (result->>'rawScore')::numeric < 1
          AND jsonb_array_length(COALESCE(result->'evidence', '[]'::jsonb)) = 0
      ) AS subunit_scores_without_evidence
    FROM audit_latest_row_results
    GROUP BY result->>'evaluatorCode'
  ),
  attempt_stats AS (
    SELECT
      evaluator_code,
      count(*) AS attempts,
      count(*) FILTER (WHERE status = 'COMPLETED') AS completed_attempts,
      count(*) FILTER (WHERE status = 'INVALID_OUTPUT') AS terminal_invalid_outputs,
      count(*) FILTER (WHERE status = 'RETRYABLE_FAILURE' AND failure_reason_code = 'SCHEMA_OUTPUT_INVALID') AS schema_retries,
      count(*) FILTER (WHERE status = 'REJECTED_BY_VALIDATOR') AS validator_rejections,
      count(*) FILTER (WHERE status IN ('FAILED', 'RETRYABLE_FAILURE') AND failure_reason_code <> 'SCHEMA_OUTPUT_INVALID') AS runtime_failures,
      count(*) FILTER (WHERE response_text IS NOT NULL AND response_text !~ '[А-Яа-яЁё]') AS responses_without_cyrillic,
      count(*) FILTER (WHERE request_text IS NULL OR btrim(request_text) = '') AS missing_requests,
      count(*) FILTER (WHERE response_text IS NULL) AS missing_responses
    FROM audit_attempts
    GROUP BY evaluator_code
  )
  SELECT
    p.evaluator_code,
    p.label,
    p.description,
    p.family_code,
    p.mechanism,
    p.score_mode,
    p.evidence_required,
    p.evaluator_version_id,
    p.version_number,
    COALESCE(r.result_count, 0) AS result_count,
    COALESCE(r.completed_results, 0) AS completed_results,
    COALESCE(r.failed_results, 0) AS failed_results,
    COALESCE(r.skipped_results, 0) AS skipped_results,
    COALESCE(r.numeric_results, 0) AS numeric_results,
    COALESCE(r.distinct_scores, 0) AS distinct_scores,
    r.min_score,
    r.max_score,
    COALESCE(r.arbitrary_decimal_scores, 0) AS arbitrary_decimal_scores,
    COALESCE(r.non_russian_final_reasons, 0) AS non_russian_final_reasons,
    COALESCE(r.empty_final_reasons, 0) AS empty_final_reasons,
    COALESCE(r.subunit_scores_without_evidence, 0) AS subunit_scores_without_evidence,
    COALESCE(a.attempts, 0) AS llm_attempts,
    COALESCE(a.completed_attempts, 0) AS completed_llm_attempts,
    COALESCE(a.schema_retries, 0) AS schema_retries,
    COALESCE(a.validator_rejections, 0) AS validator_rejections,
    COALESCE(a.terminal_invalid_outputs, 0) AS terminal_invalid_outputs,
    COALESCE(a.runtime_failures, 0) AS runtime_failures,
    COALESCE(a.responses_without_cyrillic, 0) AS llm_responses_without_cyrillic,
    COALESCE(a.missing_requests, 0) AS missing_requests,
    COALESCE(a.missing_responses, 0) AS missing_responses
  FROM audit_profile_evaluators p
  LEFT JOIN result_stats r USING (evaluator_code)
  LEFT JOIN attempt_stats a USING (evaluator_code)
  ORDER BY p.evaluator_code
) TO '/tmp/evaluator-audit-matrix.csv' WITH (FORMAT csv, HEADER true, ENCODING 'UTF8');

COPY (
  WITH ranked_success AS (
    SELECT a.*, row_number() OVER (PARTITION BY evaluator_code ORDER BY created_at DESC, attempt_number DESC) AS rn
    FROM audit_attempts a
    WHERE status = 'COMPLETED' AND request_text IS NOT NULL AND response_text IS NOT NULL
  ), ranked_failure AS (
    SELECT a.*, row_number() OVER (PARTITION BY evaluator_code ORDER BY created_at DESC, attempt_number DESC) AS rn
    FROM audit_attempts a
    WHERE status <> 'COMPLETED' AND request_text IS NOT NULL
  ), samples AS (
    SELECT 'SUCCESS'::text AS sample_kind, * FROM ranked_success WHERE rn = 1
    UNION ALL
    SELECT 'ANOMALY'::text AS sample_kind, * FROM ranked_failure WHERE rn = 1
  )
  SELECT jsonb_build_object(
    'evaluatorCode', p.evaluator_code,
    'label', p.label,
    'familyCode', p.family_code,
    'mechanism', p.mechanism,
    'evaluatorVersionId', p.evaluator_version_id,
    'versionNumber', p.version_number,
    'sampleKind', s.sample_kind,
    'runId', s.run_id,
    'rowNumber', s.row_number,
    'semanticBatchId', s.semantic_batch_id,
    'attemptId', s.attempt_id,
    'attemptNumber', s.attempt_number,
    'attemptStatus', s.status,
    'failureReasonCode', s.failure_reason_code,
    'requestText', s.request_text,
    'responseText', s.response_text
  )::text
  FROM audit_profile_evaluators p
  LEFT JOIN samples s ON s.evaluator_code = p.evaluator_code
  ORDER BY p.evaluator_code, s.sample_kind DESC NULLS LAST
) TO '/tmp/evaluator-llm-samples.jsonl'
  WITH (FORMAT csv, DELIMITER E'\x1f', QUOTE E'\x01', ESCAPE E'\x01', ENCODING 'UTF8');

COPY (
  SELECT jsonb_build_object(
    'evaluatorCode', evaluator_code,
    'label', label,
    'description', description,
    'familyCode', family_code,
    'mechanism', mechanism,
    'scoreMode', score_mode,
    'evidenceRequired', evidence_required,
    'evaluatorVersionId', evaluator_version_id,
    'versionNumber', version_number,
    'compiledPrompt', compiled_prompt
  )::text
  FROM audit_profile_evaluators
  ORDER BY evaluator_code
) TO '/tmp/evaluator-production-prompts.jsonl'
  WITH (FORMAT csv, DELIMITER E'\x1f', QUOTE E'\x01', ESCAPE E'\x01', ENCODING 'UTF8');
