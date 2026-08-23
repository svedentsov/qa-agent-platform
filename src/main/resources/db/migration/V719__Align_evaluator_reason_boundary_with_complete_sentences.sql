-- The v26 browser E2E exposed an over-constrained boundary introduced by
-- V718: several otherwise complete canonical reasons contain four or five
-- Russian words, so the six-word validator exhausted all retries.  Keep the
-- useful protection against two-word labels while accepting concise complete
-- explanations.  Immutable successors align every active LLM prompt with the
-- platform's three-word minimum and expand known short anchors.  Updating all
-- LLM prompts also makes the first provider attempt self-contained instead of
-- relying on the retry-only repair instruction.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE reason_boundary_base_v719 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.version_number,
    version.content_version,
    version.content_json,
    version.compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE definition.lifecycle_state = 'ACTIVE'
  AND version.runtime_configuration_json ->> 'mechanism' = 'LLM';

DO $guard_v719$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count FROM reason_boundary_base_v719;

    SELECT string_agg(evaluator_code, ', ' ORDER BY evaluator_code)
      INTO invalid_rows
      FROM reason_boundary_base_v719
     WHERE runtime_configuration_json #>> '{output,schemaVersion}'
              <> 'configurable-evaluator-score-v2'
        OR content_json #>> '{sourceTrace,contributionOwner}'
              <> evaluator_code
        OR content_json #>> '{rendererConfiguration,promptTemplate}' IS NULL;

    -- Repository migration fixtures intentionally contain either the seven
    -- LLM definitions created after their baseline snapshot or the complete
    -- 62-definition historical fixture.  Production currently contains 55
    -- active LLM definitions.  Every supported shape receives immutable
    -- successors; any other non-empty cardinality signals catalog drift.
    IF actual_count NOT IN (0, 7, 55, 62) OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected six-word reason boundary before V719: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$guard_v719$;

CREATE TEMP TABLE reason_boundary_transformed_v719 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    replace(
        replace(
            replace(
                replace(
                    source.compiled_prompt,
                    'не менее шести русских слов',
                    'не менее трёх русских слов'
                ),
                'reason≥6 русских слов',
                'reason≥3 русских слов'
            ),
            '«Нет числительных»',
            '«Числительные в сообщении не обнаружены»'
        ),
        '«Отсутствие обмана»',
        '«Признаки обмана в сообщении отсутствуют»'
    ) || E'\n\nТребование к reason: используй минимум три русских слова и назови наблюдаемый признак. Не возвращай короткий двухсловный ярлык без объяснения наблюдаемого признака.'
        AS successor_compiled_prompt,
    replace(
        replace(
            replace(
                replace(
                    source.content_json::text,
                    'не менее шести русских слов',
                    'не менее трёх русских слов'
                ),
                'reason≥6 русских слов',
                'reason≥3 русских слов'
            ),
            '«Нет числительных»',
            '«Числительные в сообщении не обнаружены»'
        ),
        '«Отсутствие обмана»',
        '«Признаки обмана в сообщении отсутствуют»'
    )::jsonb AS transformed_content_json
FROM reason_boundary_base_v719 source;

CREATE TEMP TABLE reason_boundary_successor_v719 ON COMMIT DROP AS
SELECT
    source.*,
    jsonb_set(
        jsonb_set(
            source.transformed_content_json,
            '{rendererConfiguration,promptTemplate}',
            to_jsonb(
                (source.transformed_content_json #>>
                    '{rendererConfiguration,promptTemplate}')
                || E'\n\nТребование к reason: используй минимум три русских слова и назови наблюдаемый признак. Не возвращай короткий двухсловный ярлык без объяснения наблюдаемого признака.'
            ),
            true
        ),
        '{sourceTrace,sourceClauseIds}',
        coalesce(
            source.transformed_content_json
                #> '{sourceTrace,sourceClauseIds}',
            '[]'::jsonb
        ) || jsonb_build_array(
            'SAMOKAT-20260829-E2E-V26-REASON-BOUNDARY-V1'
        ),
        true
    ) AS successor_content_json
FROM reason_boundary_transformed_v719 source;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    version_number + 1,
    base_version_id,
    content_version,
    successor_content_json,
    successor_compiled_prompt,
    encode(
        digest(
            convert_to(successor_content_json::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(
                convert_to(successor_compiled_prompt, 'UTF8')
            ))
            || convert_to(successor_compiled_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(
        digest(
            convert_to('v719:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v719-request:' || successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'production-e2e-reason-boundary-v719',
    statement_timestamp()
FROM reason_boundary_successor_v719;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'production-e2e-reason-boundary-v719',
    updated_at = statement_timestamp()
FROM reason_boundary_successor_v719 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v719$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count
      FROM reason_boundary_successor_v719;

    SELECT string_agg(
               source.evaluator_code || ':' || concat_ws(
                   ',',
                   CASE WHEN version.version_number
                                  <> source.version_number + 1
                        THEN 'version' END,
                   CASE WHEN version.compiled_prompt LIKE
                                  '%reason≥6 русских слов%'
                              OR version.compiled_prompt LIKE
                                  '%не менее шести русских слов%'
                        THEN 'compiled-six-word-contract' END,
                   CASE WHEN version.compiled_prompt NOT LIKE
                                  '%используй минимум три русских слова%'
                        THEN 'compiled-three-word-contract' END,
                   CASE WHEN version.compiled_prompt LIKE
                                  '%«Нет числительных»%'
                              OR version.compiled_prompt LIKE
                                  '%«Отсутствие обмана»%'
                        THEN 'short-anchor' END,
                   CASE WHEN version.content_json #>>
                                  '{rendererConfiguration,promptTemplate}'
                                  NOT LIKE
                                  '%используй минимум три русских слова%'
                        THEN 'renderer-three-word-contract' END,
                   CASE WHEN version.content_json::text LIKE
                                  '%«Нет числительных»%'
                              OR version.content_json::text LIKE
                                  '%«Отсутствие обмана»%'
                        THEN 'content-short-anchor' END,
                   CASE WHEN NOT (
                       version.content_json #>
                           '{sourceTrace,sourceClauseIds}'
                   ) ? 'SAMOKAT-20260829-E2E-V26-REASON-BOUNDARY-V1'
                        THEN 'source-clause' END,
                   CASE WHEN version.content_digest <> encode(
                       digest(
                           convert_to(version.content_json::text, 'UTF8'),
                           'sha256'
                       ),
                       'hex'
                   ) THEN 'content-digest' END,
                   CASE WHEN definition.current_version_id
                                  <> source.successor_version_id
                              OR definition.production_version_id
                                  <> source.successor_version_id
                        THEN 'definition-binding' END
               ),
               '; '
           )
      INTO invalid_rows
      FROM reason_boundary_successor_v719 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
     WHERE version.version_number <> source.version_number + 1
        OR version.compiled_prompt LIKE '%reason≥6 русских слов%'
        OR version.compiled_prompt LIKE '%не менее шести русских слов%'
        OR version.compiled_prompt NOT LIKE
              '%используй минимум три русских слова%'
        OR version.compiled_prompt LIKE '%«Нет числительных»%'
        OR version.compiled_prompt LIKE '%«Отсутствие обмана»%'
        OR version.content_json #>>
              '{rendererConfiguration,promptTemplate}'
              NOT LIKE '%используй минимум три русских слова%'
        OR version.content_json::text LIKE '%«Нет числительных»%'
        OR version.content_json::text LIKE '%«Отсутствие обмана»%'
        OR NOT (
            version.content_json #> '{sourceTrace,sourceClauseIds}'
        ) ? 'SAMOKAT-20260829-E2E-V26-REASON-BOUNDARY-V1'
        OR version.content_digest <> encode(
            digest(
                convert_to(version.content_json::text, 'UTF8'),
                'sha256'
            ),
            'hex'
        )
        OR definition.current_version_id <> source.successor_version_id
        OR definition.production_version_id <> source.successor_version_id;

    IF actual_count NOT IN (0, 7, 55, 62) OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Evaluator reason boundary failed V719 checks: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$verify_v719$;
