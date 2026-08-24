\set ON_ERROR_STOP on
\pset pager off

BEGIN TRANSACTION READ ONLY;
SET LOCAL statement_timeout = '120s';

WITH target_run AS (
    SELECT id, profile_id
      FROM push_evaluation_runs
     WHERE id = :'run_id'::uuid
), profile_evaluators AS (
    SELECT
        item ->> 'evaluatorCode' AS evaluator_code,
        item ->> 'familyCode' AS family_code,
        definition.label,
        definition.description,
        version.version_number,
        version.id AS evaluator_version_id,
        version.runtime_configuration_json ->> 'mechanism' AS mechanism,
        version.runtime_configuration_json #>>
            '{output,scoreScale,mode}' AS score_mode,
        version.compiled_prompt
    FROM target_run run
    JOIN push_evaluation_profiles profile ON profile.id = run.profile_id
    CROSS JOIN LATERAL jsonb_array_elements(
        profile.model_capability_profile -> 'evaluators'
    ) item
    JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code = item ->> 'evaluatorCode'
    JOIN push_evaluator_template_versions version
      ON version.id =
          (item #>> '{versionBinding,evaluatorVersionId}')::uuid
), terminal_results AS (
    SELECT
        row.run_id,
        row.id AS row_id,
        row.row_number,
        evaluation.id AS row_evaluation_id,
        evaluation.status AS row_evaluation_status,
        result.value AS final_envelope,
        result.value ->> 'evaluatorCode' AS evaluator_code
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation
      ON evaluation.id = row.latest_row_evaluation_id
    CROSS JOIN LATERAL jsonb_array_elements(
        coalesce(
            evaluation.display_metrics_json -> 'evaluatorResults',
            '[]'::jsonb
        )
    ) result
    WHERE row.run_id = :'run_id'::uuid
), all_attempts AS (
    SELECT
        batch.run_id,
        upper(split_part(
            batch.expected_references_json -> 0 ->> 'itemRef', ':', 3
        )) AS evaluator_code,
        row.id AS row_id,
        row.row_number,
        evaluation.id AS row_evaluation_id,
        batch.id AS semantic_batch_id,
        batch.status AS semantic_batch_status,
        attempt.id AS attempt_id,
        attempt.attempt_number,
        attempt.status AS attempt_status,
        attempt.failure_reason_code,
        attempt.prompt_version AS attempt_prompt_version,
        attempt.output_schema_version,
        attempt.input_tokens,
        attempt.output_tokens,
        attempt.latency_millis,
        attempt.started_at,
        attempt.completed_at,
        exchange.model_name,
        exchange.request_text,
        exchange.response_text AS raw_response,
        exchange.unavailable_reason,
        exchange.created_at AS exchange_created_at,
        exchange.input_processing_nanos,
        exchange.output_processing_nanos,
        exchange.provider_total_duration_nanos,
        exchange.provider_load_duration_nanos
    FROM push_semantic_batches batch
    JOIN push_semantic_stage_attempts attempt
      ON attempt.semantic_batch_id = batch.id
    JOIN push_row_evaluations evaluation
      ON evaluation.id = attempt.row_evaluation_id
    LEFT JOIN push_evaluation_rows row
      ON row.run_id = evaluation.source_run_id
     AND row.id = evaluation.source_row_id
    LEFT JOIN push_semantic_llm_exchanges exchange
      ON exchange.attempt_id = attempt.id
    WHERE batch.run_id = :'run_id'::uuid
      AND batch.semantic_task_type = 'CONFIGURABLE_EVALUATOR_EXECUTE'
), final_attempt_candidates AS (
    SELECT
        attempt.*,
        row_number() OVER (
            PARTITION BY attempt.row_evaluation_id, attempt.evaluator_code
            ORDER BY attempt.attempt_number DESC,
                     attempt.started_at DESC,
                     attempt.attempt_id DESC
        ) AS association_order
    FROM all_attempts attempt
), final_attempts AS (
    SELECT *
      FROM final_attempt_candidates
     WHERE association_order = 1
), llm_exchanges AS (
    -- This is intentionally every persisted exchange, with no sampling rank.
    SELECT attempt.*
      FROM all_attempts attempt
     WHERE attempt.request_text IS NOT NULL
        OR attempt.raw_response IS NOT NULL
        OR attempt.unavailable_reason IS NOT NULL
), result_stats AS (
    SELECT
        evaluator_code,
        count(*) AS total_results,
        count(*) FILTER (
            WHERE final_envelope ->> 'status' = 'COMPLETED'
        ) AS completed_results,
        count(*) FILTER (
            WHERE final_envelope ->> 'status' = 'FAILED'
        ) AS failed_results,
        count(*) FILTER (
            WHERE final_envelope ->> 'status' = 'SKIPPED'
        ) AS skipped_results,
        count(*) FILTER (
            WHERE final_envelope ->> 'rawScore' IS NOT NULL
        ) AS numeric_results,
        count(DISTINCT final_envelope ->> 'rawScore') FILTER (
            WHERE final_envelope ->> 'rawScore' IS NOT NULL
        ) AS distinct_scores,
        min((final_envelope ->> 'rawScore')::numeric) FILTER (
            WHERE final_envelope ->> 'rawScore' IS NOT NULL
        ) AS min_score,
        max((final_envelope ->> 'rawScore')::numeric) FILTER (
            WHERE final_envelope ->> 'rawScore' IS NOT NULL
        ) AS max_score
    FROM terminal_results
    GROUP BY evaluator_code
), attempt_stats AS (
    SELECT
        evaluator_code,
        count(*) AS total_attempts,
        count(*) FILTER (
            WHERE attempt_status = 'COMPLETED'
        ) AS completed_attempts,
        count(*) FILTER (
            WHERE failure_reason_code = 'SCHEMA_OUTPUT_INVALID'
        ) AS schema_retries,
        count(*) FILTER (
            WHERE attempt_status = 'REJECTED_BY_VALIDATOR'
        ) AS validator_rejections,
        count(*) FILTER (
            WHERE request_text IS NULL
        ) AS attempts_without_exchange_request,
        count(*) FILTER (
            WHERE raw_response IS NULL
        ) AS attempts_without_raw_response
    FROM all_attempts
    GROUP BY evaluator_code
), summary_exports AS (
    SELECT
        'EVALUATOR_SUMMARY'::text AS record_type,
        evaluator.evaluator_code AS sort_key,
        jsonb_build_object(
            'runId', :'run_id',
            'recordType', 'EVALUATOR_SUMMARY',
            'evaluatorCode', evaluator.evaluator_code,
            'label', evaluator.label,
            'description', evaluator.description,
            'familyCode', evaluator.family_code,
            'mechanism', evaluator.mechanism,
            'scoreMode', evaluator.score_mode,
            'evaluatorVersionId', evaluator.evaluator_version_id,
            'versionNumber', evaluator.version_number,
            'compiledPrompt', evaluator.compiled_prompt,
            'resultStats', jsonb_build_object(
                'total', coalesce(result.total_results, 0),
                'completed', coalesce(result.completed_results, 0),
                'failed', coalesce(result.failed_results, 0),
                'skipped', coalesce(result.skipped_results, 0),
                'numeric', coalesce(result.numeric_results, 0),
                'distinctScores', coalesce(result.distinct_scores, 0),
                'minScore', result.min_score,
                'maxScore', result.max_score
            ),
            'attemptStats', jsonb_build_object(
                'total', coalesce(attempt.total_attempts, 0),
                'completed', coalesce(attempt.completed_attempts, 0),
                'schemaRetries', coalesce(attempt.schema_retries, 0),
                'validatorRejections',
                    coalesce(attempt.validator_rejections, 0),
                'attemptsWithoutExchangeRequest',
                    coalesce(attempt.attempts_without_exchange_request, 0),
                'attemptsWithoutRawResponse',
                    coalesce(attempt.attempts_without_raw_response, 0)
            ),
            'noCallReason', CASE
                WHEN evaluator.mechanism = 'DETERMINISTIC'
                    THEN 'DETERMINISTIC_NO_LLM'
                WHEN coalesce(attempt.total_attempts, 0) = 0
                 AND coalesce(result.skipped_results, 0) =
                     coalesce(result.total_results, 0)
                    THEN 'NOT_APPLICABLE_NO_LLM'
                WHEN coalesce(attempt.total_attempts, 0) = 0
                    THEN 'NO_ATTEMPT_FOUND'
                ELSE NULL
            END
        ) AS payload
    FROM profile_evaluators evaluator
    LEFT JOIN result_stats result USING (evaluator_code)
    LEFT JOIN attempt_stats attempt USING (evaluator_code)
), terminal_exports AS (
    SELECT
        'TERMINAL_RESULT_ENVELOPE'::text AS record_type,
        lpad(result.row_number::text, 12, '0') || ':' ||
            result.evaluator_code AS sort_key,
        jsonb_build_object(
            'runId', result.run_id,
            'recordType', 'TERMINAL_RESULT_ENVELOPE',
            'rowNumber', result.row_number,
            'rowId', result.row_id,
            'rowEvaluationId', result.row_evaluation_id,
            'rowEvaluationStatus', result.row_evaluation_status,
            'evaluatorCode', result.evaluator_code,
            'evaluatorVersionId', coalesce(
                result.final_envelope ->> 'evaluatorVersionId',
                evaluator.evaluator_version_id::text
            ),
            'versionNumber', coalesce(
                (result.final_envelope ->> 'evaluatorVersion')::integer,
                evaluator.version_number
            ),
            'semanticBatchId', attempt.semantic_batch_id,
            'semanticBatchStatus', attempt.semantic_batch_status,
            'attemptId', attempt.attempt_id,
            'attemptNumber', attempt.attempt_number,
            'attemptStatus', attempt.attempt_status,
            'failureReasonCode', attempt.failure_reason_code,
            'request', attempt.request_text,
            'rawResponse', attempt.raw_response,
            'finalEnvelope', result.final_envelope,
            'status', result.final_envelope ->> 'status',
            'applicability', result.final_envelope ->> 'applicability',
            'executionStatus',
                result.final_envelope ->> 'executionStatus',
            'fieldAvailability', jsonb_build_object(
                'batch', CASE
                    WHEN attempt.semantic_batch_id IS NULL
                        THEN 'NOT_AVAILABLE'
                    ELSE 'AVAILABLE'
                END,
                'attempt', CASE
                    WHEN attempt.attempt_id IS NULL THEN 'NOT_AVAILABLE'
                    ELSE 'AVAILABLE'
                END,
                'request', CASE
                    WHEN attempt.request_text IS NULL THEN 'NOT_AVAILABLE'
                    ELSE 'AVAILABLE'
                END,
                'rawResponse', CASE
                    WHEN attempt.raw_response IS NOT NULL THEN 'AVAILABLE'
                    WHEN attempt.unavailable_reason IS NOT NULL
                        THEN 'UNAVAILABLE:' || attempt.unavailable_reason
                    ELSE 'NOT_AVAILABLE'
                END,
                'finalEnvelope', 'AVAILABLE'
            ),
            'attemptAssociation', CASE
                WHEN attempt.attempt_id IS NOT NULL
                    THEN 'LATEST_ATTEMPT_FOR_ROW_AND_EVALUATOR'
                WHEN evaluator.mechanism = 'DETERMINISTIC'
                    THEN 'DETERMINISTIC_NO_LLM_EXPECTED'
                WHEN result.final_envelope ->> 'status' = 'SKIPPED'
                    THEN 'SKIPPED_NO_LLM_EXPECTED'
                ELSE 'NO_ATTEMPT_FOUND'
            END
        ) AS payload
    FROM terminal_results result
    LEFT JOIN profile_evaluators evaluator
      ON evaluator.evaluator_code = result.evaluator_code
    LEFT JOIN final_attempts attempt
      ON attempt.row_evaluation_id = result.row_evaluation_id
     AND attempt.evaluator_code = result.evaluator_code
), exchange_exports AS (
    SELECT
        'LLM_ATTEMPT_EXCHANGE'::text AS record_type,
        lpad(coalesce(exchange.row_number, 0)::text, 12, '0') || ':' ||
            exchange.evaluator_code || ':' ||
            lpad(exchange.attempt_number::text, 8, '0') || ':' ||
            exchange.attempt_id::text AS sort_key,
        jsonb_build_object(
            'runId', exchange.run_id,
            'recordType', 'LLM_ATTEMPT_EXCHANGE',
            'rowNumber', exchange.row_number,
            'rowId', exchange.row_id,
            'rowEvaluationId', exchange.row_evaluation_id,
            'evaluatorCode', exchange.evaluator_code,
            'evaluatorVersionId', evaluator.evaluator_version_id,
            'versionNumber', evaluator.version_number,
            'semanticBatchId', exchange.semantic_batch_id,
            'semanticBatchStatus', exchange.semantic_batch_status,
            'attemptId', exchange.attempt_id,
            'attemptNumber', exchange.attempt_number,
            'attemptStatus', exchange.attempt_status,
            'attemptPromptVersion', exchange.attempt_prompt_version,
            'outputSchemaVersion', exchange.output_schema_version,
            'failureReasonCode', exchange.failure_reason_code,
            'modelName', exchange.model_name,
            'request', exchange.request_text,
            'rawResponse', exchange.raw_response,
            'unavailableReason', exchange.unavailable_reason,
            'finalEnvelope', result.final_envelope,
            'status', exchange.attempt_status,
            'fieldAvailability', jsonb_build_object(
                'request', CASE
                    WHEN exchange.request_text IS NULL THEN 'NOT_AVAILABLE'
                    ELSE 'AVAILABLE'
                END,
                'rawResponse', CASE
                    WHEN exchange.raw_response IS NOT NULL THEN 'AVAILABLE'
                    WHEN exchange.unavailable_reason IS NOT NULL
                        THEN 'UNAVAILABLE:' || exchange.unavailable_reason
                    ELSE 'NOT_AVAILABLE'
                END,
                'finalEnvelope', CASE
                    WHEN result.final_envelope IS NULL
                        THEN 'NOT_AVAILABLE'
                    ELSE 'AVAILABLE'
                END
            ),
            'timing', jsonb_build_object(
                'inputTokens', exchange.input_tokens,
                'outputTokens', exchange.output_tokens,
                'latencyMillis', exchange.latency_millis,
                'startedAt', exchange.started_at,
                'completedAt', exchange.completed_at,
                'exchangeCreatedAt', exchange.exchange_created_at,
                'inputProcessingNanos', exchange.input_processing_nanos,
                'outputProcessingNanos', exchange.output_processing_nanos,
                'providerTotalDurationNanos',
                    exchange.provider_total_duration_nanos,
                'providerLoadDurationNanos',
                    exchange.provider_load_duration_nanos
            )
        ) AS payload
    FROM llm_exchanges exchange
    LEFT JOIN profile_evaluators evaluator
      ON evaluator.evaluator_code = exchange.evaluator_code
    LEFT JOIN terminal_results result
      ON result.row_evaluation_id = exchange.row_evaluation_id
     AND result.evaluator_code = exchange.evaluator_code
), exports AS (
    SELECT * FROM summary_exports
    UNION ALL
    SELECT * FROM terminal_exports
    UNION ALL
    SELECT * FROM exchange_exports
)
SELECT jsonb_build_object(
           'recordType', record_type,
           'record', payload
       )::text
  FROM exports
 ORDER BY CASE record_type
              WHEN 'EVALUATOR_SUMMARY' THEN 1
              WHEN 'TERMINAL_RESULT_ENVELOPE' THEN 2
              WHEN 'LLM_ATTEMPT_EXCHANGE' THEN 3
              ELSE 4
          END,
          sort_key;

ROLLBACK;
