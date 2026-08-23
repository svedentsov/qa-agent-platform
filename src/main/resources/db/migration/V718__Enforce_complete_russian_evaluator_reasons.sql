-- The v25 browser E2E proved that the provider could return a formally
-- Russian but non-explanatory two-word reason ("Повтор доминирует").  The
-- shared provider instruction already requires at least six Russian words,
-- while 23 active LLM prompts still contradicted it with a legacy >=2 rule.
-- Publish immutable successors that remove the contradiction.  The matching
-- Java output contract rejects short responses before they can be persisted.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE complete_reason_base_v718 ON COMMIT DROP AS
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
  AND version.runtime_configuration_json ->> 'mechanism' = 'LLM'
  AND (
      version.compiled_prompt LIKE '%reason≥2 русских слов%'
      OR version.compiled_prompt LIKE '%не менее двух русских слов%'
  );

DO $guard_v718$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count FROM complete_reason_base_v718;

    SELECT string_agg(evaluator_code, ', ' ORDER BY evaluator_code)
      INTO invalid_rows
      FROM complete_reason_base_v718
     WHERE runtime_configuration_json #>> '{output,schemaVersion}'
              <> 'configurable-evaluator-score-v2'
        OR content_json #>> '{sourceTrace,contributionOwner}'
              <> evaluator_code
        OR content_json #>> '{rendererConfiguration,promptTemplate}'
              NOT LIKE '%reason≥2 русских слов%';

    IF actual_count NOT IN (0, 23) OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected legacy reason contract before V718: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$guard_v718$;

CREATE TEMP TABLE complete_reason_successor_v718 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    replace(
        replace(
            source.compiled_prompt,
            'не менее двух русских слов',
            'не менее шести русских слов'
        ),
        'reason≥2 русских слов',
        'reason≥6 русских слов'
    ) AS successor_compiled_prompt,
    jsonb_set(
        replace(
            replace(
                source.content_json::text,
                'не менее двух русских слов',
                'не менее шести русских слов'
            ),
            'reason≥2 русских слов',
            'reason≥6 русских слов'
        )::jsonb,
        '{sourceTrace,sourceClauseIds}',
        coalesce(
            source.content_json #> '{sourceTrace,sourceClauseIds}',
            '[]'::jsonb
        ) || jsonb_build_array(
            'SAMOKAT-20260829-E2E-V25-REASON-CONTRACT-V1'
        ),
        true
    ) AS successor_content_json
FROM complete_reason_base_v718 source;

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
            convert_to('v718:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v718-request:' || successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'production-e2e-complete-reason-contract-v718',
    statement_timestamp()
FROM complete_reason_successor_v718;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'production-e2e-complete-reason-contract-v718',
    updated_at = statement_timestamp()
FROM complete_reason_successor_v718 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v718$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count
      FROM complete_reason_successor_v718;

    SELECT string_agg(
               source.evaluator_code || ':' || concat_ws(
                   ',',
                   CASE WHEN version.version_number
                                  <> source.version_number + 1
                        THEN 'version' END,
                   CASE WHEN version.compiled_prompt LIKE
                                  '%reason≥2 русских слов%'
                        THEN 'compiled-format' END,
                   CASE WHEN version.compiled_prompt LIKE
                                  '%не менее двух русских слов%'
                        THEN 'compiled-policy' END,
                   CASE WHEN version.compiled_prompt NOT LIKE
                                  '%шести русских слов%'
                        THEN 'compiled-six-word-contract' END,
                   CASE WHEN version.content_json #>>
                                  '{rendererConfiguration,promptTemplate}'
                                  NOT LIKE
                                  '%reason≥6 русских слов%'
                        THEN 'renderer-six-word-contract' END,
                   CASE WHEN version.content_json::text LIKE
                                  '%не менее двух русских слов%'
                        THEN 'content-policy' END,
                   CASE WHEN NOT (
                       version.content_json #>
                           '{sourceTrace,sourceClauseIds}'
                   ) ? 'SAMOKAT-20260829-E2E-V25-REASON-CONTRACT-V1'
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
      FROM complete_reason_successor_v718 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
     WHERE version.version_number <> source.version_number + 1
        OR version.compiled_prompt LIKE '%reason≥2 русских слов%'
        OR version.compiled_prompt LIKE '%не менее двух русских слов%'
        OR version.compiled_prompt NOT LIKE '%шести русских слов%'
        OR version.content_json #>>
              '{rendererConfiguration,promptTemplate}'
              NOT LIKE '%reason≥6 русских слов%'
        OR version.content_json::text LIKE
              '%не менее двух русских слов%'
        OR NOT (
            version.content_json #> '{sourceTrace,sourceClauseIds}'
        ) ? 'SAMOKAT-20260829-E2E-V25-REASON-CONTRACT-V1'
        OR version.content_digest <> encode(
            digest(
                convert_to(version.content_json::text, 'UTF8'),
                'sha256'
            ),
            'hex'
        )
        OR definition.current_version_id <> source.successor_version_id
        OR definition.production_version_id <> source.successor_version_id;

    IF actual_count NOT IN (0, 23) OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Complete evaluator reason contract failed V718 checks: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$verify_v718$;
