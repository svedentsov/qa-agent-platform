[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [ValidatePattern('^[0-9a-fA-F-]{36}$')]
    [string]$RunId,

    [Parameter(Mandatory)]
    [string]$OutputPath,

    [ValidateRange(1, 500)]
    [int]$ExpectedEvaluatorCount = 94
)

$ErrorActionPreference = 'Stop'
$utf8 = New-Object Text.UTF8Encoding($false)
$sql = @"
BEGIN TRANSACTION READ ONLY;
SET LOCAL statement_timeout = '60s';

WITH target_run AS (
    SELECT id, profile_id
    FROM push_evaluation_runs
    WHERE id = '$RunId'::uuid
), profile_evaluators AS (
    SELECT item ->> 'evaluatorCode' AS evaluator_code,
           item ->> 'familyCode' AS family_code,
           definition.label,
           version.version_number,
           version.id AS evaluator_version_id,
           version.runtime_configuration_json ->> 'mechanism' AS mechanism,
           version.runtime_configuration_json #>> '{output,scoreScale,mode}' AS score_mode,
           version.compiled_prompt
    FROM target_run run
    JOIN push_evaluation_profiles profile ON profile.id = run.profile_id
    CROSS JOIN LATERAL jsonb_array_elements(profile.model_capability_profile -> 'evaluators') item
    JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code = item ->> 'evaluatorCode'
    JOIN push_evaluator_template_versions version
      ON version.id = (item #>> '{versionBinding,evaluatorVersionId}')::uuid
), flat_results AS (
    SELECT result.value AS result
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation ON evaluation.id = row.latest_row_evaluation_id
    CROSS JOIN LATERAL jsonb_array_elements(
        COALESCE(evaluation.display_metrics_json -> 'evaluatorResults', '[]'::jsonb)
    ) result
    WHERE row.run_id = '$RunId'::uuid
), result_stats AS (
    SELECT result ->> 'evaluatorCode' AS evaluator_code,
           count(*) AS result_count,
           count(*) FILTER (WHERE result ->> 'status' = 'COMPLETED') AS completed_results,
           count(*) FILTER (WHERE result ->> 'status' = 'FAILED') AS failed_results,
           count(*) FILTER (WHERE result ->> 'status' = 'SKIPPED') AS skipped_results,
           count(*) FILTER (WHERE result ->> 'rawScore' IS NOT NULL) AS numeric_results,
           count(DISTINCT result ->> 'rawScore')
               FILTER (WHERE result ->> 'rawScore' IS NOT NULL) AS distinct_scores,
           min((result ->> 'rawScore')::numeric)
               FILTER (WHERE result ->> 'rawScore' IS NOT NULL) AS min_score,
           max((result ->> 'rawScore')::numeric)
               FILTER (WHERE result ->> 'rawScore' IS NOT NULL) AS max_score,
           count(*) FILTER (
               WHERE result ->> 'status' = 'COMPLETED'
                 AND COALESCE(result ->> 'reason', '') !~ '[А-Яа-яЁё]'
           ) AS final_reasons_without_cyrillic,
           count(*) FILTER (
               WHERE result ->> 'status' = 'COMPLETED'
                 AND nullif(btrim(result ->> 'reason'), '') IS NULL
           ) AS empty_final_reasons
    FROM flat_results
    GROUP BY result ->> 'evaluatorCode'
), attempts AS (
    SELECT upper(split_part(batch.expected_references_json -> 0 ->> 'itemRef', ':', 3)) AS evaluator_code,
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
    JOIN push_semantic_stage_attempts attempt ON attempt.semantic_batch_id = batch.id
    LEFT JOIN push_semantic_llm_exchanges exchange ON exchange.attempt_id = attempt.id
    LEFT JOIN push_row_evaluations evaluation ON evaluation.id = attempt.row_evaluation_id
    LEFT JOIN push_evaluation_rows row
      ON row.run_id = evaluation.source_run_id
     AND row.id = evaluation.source_row_id
    WHERE batch.run_id = '$RunId'::uuid
      AND batch.semantic_task_type = 'CONFIGURABLE_EVALUATOR_EXECUTE'
), attempt_stats AS (
    SELECT evaluator_code,
           count(*) AS attempt_count,
           count(*) FILTER (WHERE status = 'COMPLETED') AS completed_attempts,
           count(*) FILTER (WHERE failure_reason_code = 'SCHEMA_OUTPUT_INVALID') AS schema_retries,
           count(*) FILTER (WHERE status = 'REJECTED_BY_VALIDATOR') AS validator_rejections,
           count(*) FILTER (WHERE failure_reason_code = 'UNKNOWN_RUNTIME_FAILURE') AS runtime_retries,
           count(*) FILTER (
               WHERE COALESCE(response_text, '') <> ''
                 AND response_text !~ '[А-Яа-яЁё]'
           ) AS responses_without_cyrillic,
           count(*) FILTER (WHERE request_text IS NULL OR request_text = '') AS missing_requests,
           count(*) FILTER (WHERE response_text IS NULL OR response_text = '') AS missing_responses
    FROM attempts
    GROUP BY evaluator_code
), ranked_samples AS (
    SELECT attempts.*,
           CASE WHEN status = 'COMPLETED' THEN 'SUCCESS' ELSE 'ANOMALY' END AS sample_kind,
           row_number() OVER (
               PARTITION BY evaluator_code,
                            CASE WHEN status = 'COMPLETED' THEN 'SUCCESS' ELSE 'ANOMALY' END
               ORDER BY created_at NULLS LAST, row_number, attempt_number
           ) AS sample_rank
    FROM attempts
), sample_objects AS (
    SELECT evaluator_code,
           jsonb_object_agg(
               sample_kind,
               jsonb_build_object(
                   'rowNumber', row_number,
                   'semanticBatchId', semantic_batch_id,
                   'attemptId', attempt_id,
                   'attemptNumber', attempt_number,
                   'attemptStatus', status,
                   'failureReasonCode', failure_reason_code,
                   'unavailableReason', unavailable_reason,
                   'requestText', request_text,
                   'responseText', response_text
               )
           ) AS samples
    FROM ranked_samples
    WHERE sample_rank = 1
    GROUP BY evaluator_code
)
SELECT jsonb_build_object(
           'runId', '$RunId',
           'evaluatorCode', evaluator.evaluator_code,
           'label', evaluator.label,
           'familyCode', evaluator.family_code,
           'mechanism', evaluator.mechanism,
           'scoreMode', evaluator.score_mode,
           'evaluatorVersionId', evaluator.evaluator_version_id,
           'versionNumber', evaluator.version_number,
           'compiledPrompt', evaluator.compiled_prompt,
           'resultStats', jsonb_build_object(
               'total', COALESCE(result.result_count, 0),
               'completed', COALESCE(result.completed_results, 0),
               'failed', COALESCE(result.failed_results, 0),
               'skipped', COALESCE(result.skipped_results, 0),
               'numeric', COALESCE(result.numeric_results, 0),
               'distinctScores', COALESCE(result.distinct_scores, 0),
               'minScore', result.min_score,
               'maxScore', result.max_score,
               'finalReasonsWithoutCyrillic', COALESCE(result.final_reasons_without_cyrillic, 0),
               'emptyFinalReasons', COALESCE(result.empty_final_reasons, 0)
           ),
           'attemptStats', jsonb_build_object(
               'total', COALESCE(attempt.attempt_count, 0),
               'completed', COALESCE(attempt.completed_attempts, 0),
               'schemaRetries', COALESCE(attempt.schema_retries, 0),
               'validatorRejections', COALESCE(attempt.validator_rejections, 0),
               'runtimeRetries', COALESCE(attempt.runtime_retries, 0),
               'responsesWithoutCyrillic', COALESCE(attempt.responses_without_cyrillic, 0),
               'missingRequests', COALESCE(attempt.missing_requests, 0),
               'missingResponses', COALESCE(attempt.missing_responses, 0)
           ),
           'samples', COALESCE(sample.samples, '{}'::jsonb),
           'noCallReason', CASE
               WHEN evaluator.mechanism = 'DETERMINISTIC' THEN 'DETERMINISTIC_NO_LLM'
               WHEN COALESCE(attempt.attempt_count, 0) = 0
                    AND COALESCE(result.skipped_results, 0) = COALESCE(result.result_count, 0)
                   THEN 'NOT_APPLICABLE_REFERENCE_GATED'
               ELSE NULL
           END
       )::text
FROM profile_evaluators evaluator
LEFT JOIN result_stats result ON result.evaluator_code = evaluator.evaluator_code
LEFT JOIN attempt_stats attempt ON attempt.evaluator_code = evaluator.evaluator_code
LEFT JOIN sample_objects sample ON sample.evaluator_code = evaluator.evaluator_code
ORDER BY evaluator.evaluator_code;

ROLLBACK;
"@

$raw = $sql |
    docker exec -i rag-postgres psql -qAt -X -U user -d ragdb -v ON_ERROR_STOP=1 2>&1
if ($LASTEXITCODE -ne 0) {
    throw "Read-only evaluator trace export failed:`n$($raw | Out-String)"
}

$jsonLines = @($raw | Where-Object { -not [string]::IsNullOrWhiteSpace($_) })
if ($jsonLines.Count -ne $ExpectedEvaluatorCount) {
    throw "Expected exactly $ExpectedEvaluatorCount evaluator trace records, got $($jsonLines.Count)."
}
foreach ($line in $jsonLines) {
    $null = $line | ConvertFrom-Json -Depth 100
}

$outputDirectory = Split-Path -Parent $OutputPath
if (-not [string]::IsNullOrWhiteSpace($outputDirectory)) {
    New-Item -ItemType Directory -Force -Path $outputDirectory | Out-Null
}
[IO.File]::WriteAllText($OutputPath, ($jsonLines -join "`n") + "`n", $utf8)
Write-Output "Wrote $($jsonLines.Count) evaluator traces to $OutputPath"
