\set ON_ERROR_STOP on
\pset pager off
\if :{?run_id}
\else
\set run_id 'd85f7edd-af71-416b-8a39-1550431fa50f'
\endif

BEGIN TRANSACTION READ ONLY;

WITH target_run AS (
    SELECT id, profile_id, profile_version, status, total_rows, processed_rows
      FROM push_evaluation_runs
     WHERE id = :'run_id'::uuid
), profile_versions AS (
    SELECT item->>'evaluatorCode' AS evaluator_code,
           (item#>>'{versionBinding,evaluatorVersionId}')::uuid
             AS evaluator_version_id,
           version.version_number,
           version.runtime_configuration_json->>'mechanism' AS mechanism,
           version.compiled_prompt,
           version.prompt_digest
      FROM target_run run
      JOIN push_evaluation_profiles profile ON profile.id = run.profile_id
      CROSS JOIN LATERAL jsonb_array_elements(
          profile.model_capability_profile->'evaluators'
      ) item
      JOIN push_evaluator_template_versions version
        ON version.id =
           (item#>>'{versionBinding,evaluatorVersionId}')::uuid
), exchanges AS (
    SELECT upper(split_part(
               batch.expected_references_json->0->>'itemRef',
               ':',
               3
           )) AS evaluator_code,
           batch.id AS semantic_batch_id,
           attempt.id AS attempt_id,
           attempt.attempt_number,
           attempt.status AS attempt_status,
           attempt.failure_reason_code,
           exchange.request_text,
           exchange.response_text,
           exchange.unavailable_reason
      FROM push_semantic_batches batch
      JOIN push_semantic_stage_attempts attempt
        ON attempt.semantic_batch_id = batch.id
      LEFT JOIN push_semantic_llm_exchanges exchange
        ON exchange.attempt_id = attempt.id
     WHERE batch.run_id = :'run_id'::uuid
       AND batch.semantic_task_type = 'CONFIGURABLE_EVALUATOR_EXECUTE'
), compared AS (
    SELECT exchange.*,
           profile.evaluator_version_id,
           profile.version_number,
           profile.compiled_prompt,
           profile.prompt_digest,
           E'[system]\n' || profile.compiled_prompt || E'\n\n[user]\n'
             AS expected_prefix,
           CASE
             WHEN exchange.request_text IS NULL THEN NULL
             ELSE left(
                 exchange.request_text,
                 length(
                     E'[system]\n' || profile.compiled_prompt
                       || E'\n\n[user]\n'
                 )
             ) = E'[system]\n' || profile.compiled_prompt
                   || E'\n\n[user]\n'
           END AS system_exact,
           CASE
             WHEN exchange.request_text IS NULL THEN NULL
             WHEN left(
                 exchange.request_text,
                 length(
                     E'[system]\n' || profile.compiled_prompt
                       || E'\n\n[user]\n'
                 )
             ) = E'[system]\n' || profile.compiled_prompt
                   || E'\n\n[user]\n'
             THEN substring(
                 exchange.request_text
                 FROM length(
                     E'[system]\n' || profile.compiled_prompt
                       || E'\n\n[user]\n'
                 ) + 1
             )
             ELSE NULL
           END AS user_payload_text,
           split_part(exchange.request_text, E'\n\n[user]\n', 1)
             AS actual_system_block
      FROM exchanges exchange
      LEFT JOIN profile_versions profile
        ON profile.evaluator_code = exchange.evaluator_code
), summary AS (
    SELECT (SELECT status FROM target_run) AS run_status,
           (SELECT profile_version FROM target_run) AS profile_version,
           (SELECT total_rows FROM target_run) AS total_rows,
           (SELECT processed_rows FROM target_run) AS processed_rows,
           (SELECT count(*) FROM profile_versions) AS bound_evaluators,
           (SELECT count(*) FROM profile_versions
             WHERE mechanism = 'LLM') AS bound_llm_heads,
           count(*) AS stage_attempts,
           count(*) FILTER (WHERE request_text IS NOT NULL) AS exchanges,
           count(*) FILTER (WHERE evaluator_version_id IS NULL)
             AS exchanges_without_bound_version,
           count(*) FILTER (WHERE request_text IS NOT NULL AND system_exact)
             AS exact_system_matches,
           count(*) FILTER (
             WHERE request_text IS NOT NULL AND NOT system_exact
           ) AS system_mismatches,
           count(*) FILTER (
             WHERE request_text IS NOT NULL
               AND system_exact
               AND NOT pg_input_is_valid(user_payload_text, 'jsonb')
           ) AS invalid_user_json,
           count(*) FILTER (
             WHERE request_text IS NOT NULL
               AND actual_system_block ~ '(TOV|INSIGHT)_[A-Z0-9_]+'
           ) AS actual_systems_with_internal_codes,
           count(*) FILTER (
             WHERE request_text IS NULL OR request_text = ''
           ) AS empty_or_missing_requests,
           count(*) FILTER (
             WHERE response_text IS NULL OR response_text = ''
           ) AS empty_or_missing_responses,
           count(*) FILTER (WHERE unavailable_reason IS NOT NULL)
             AS unavailable_exchanges,
           count(*) FILTER (
             WHERE response_text IS NOT NULL
               AND response_text <> ''
               AND response_text !~
                 '"score"[[:space:]]*:[[:space:]]*[0-9]+([.][0-9]+)?[[:space:]]*}[[:space:]]*][[:space:]]*}[[:space:]]*$'
           ) AS responses_without_score_last,
           count(DISTINCT evaluator_code) FILTER (
             WHERE request_text IS NOT NULL
           ) AS llm_heads_with_exchange,
           min(octet_length(compiled_prompt)) FILTER (
             WHERE request_text IS NOT NULL
           ) AS min_bound_prompt_bytes,
           max(octet_length(compiled_prompt)) FILTER (
             WHERE request_text IS NOT NULL
           ) AS max_bound_prompt_bytes,
           coalesce(
             jsonb_agg(
               jsonb_build_object(
                 'evaluatorCode', evaluator_code,
                 'evaluatorVersionId', evaluator_version_id,
                 'versionNumber', version_number,
                 'attemptId', attempt_id,
                 'attemptNumber', attempt_number
               ) ORDER BY evaluator_code, attempt_number
             ) FILTER (
               WHERE request_text IS NOT NULL AND NOT system_exact
             ),
             '[]'::jsonb
           ) AS mismatch_details
      FROM compared
)
SELECT * FROM summary;

COMMIT;
