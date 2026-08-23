-- V691 added a capitalization reminder to the already dense prompt. Direct
-- A/B calibration showed a regression in an unrelated morphology decision.
-- Restore the V690 prompt, which had the best raw six-case stability, while
-- retaining the independently versioned deterministic self-contradiction
-- projector in application code.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE russian_language_best_prompt_base_v692 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    current_version.id AS base_version_id,
    current_version.content_version,
    predecessor.content_json AS restored_content_json,
    predecessor.compiled_prompt AS restored_compiled_prompt,
    current_version.model_configuration_json,
    current_version.runtime_configuration_json,
    current_version.lint_issues_json
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions current_version
  ON current_version.id = definition.current_version_id
 AND current_version.id = definition.production_version_id
JOIN push_evaluator_template_versions predecessor
  ON predecessor.id = current_version.base_version_id
WHERE definition.evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v692$
BEGIN
    IF (SELECT count(*) FROM russian_language_best_prompt_base_v692) <> 1 THEN
        RAISE EXCEPTION 'Expected one active Russian language evaluator base'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1
          FROM russian_language_best_prompt_base_v692 base
          JOIN push_evaluator_template_versions current_version
            ON current_version.id = base.base_version_id
         WHERE current_version.version_number <> 17
            OR base.restored_compiled_prompt NOT LIKE
                   '%ОБЯЗАТЕЛЬНЫЙ ШЛЮЗ ИСТОЧНИКА%'
            OR base.restored_compiled_prompt LIKE
                   '%прописная первая буква нормативна%'
    ) THEN
        RAISE EXCEPTION 'Unexpected Russian language base before V692'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v692$;

CREATE TEMP TABLE russian_language_best_prompt_successor_v692
    ON COMMIT DROP AS
SELECT
    base.*,
    gen_random_uuid() AS successor_version_id,
    restored_content_json || jsonb_build_object(
        'rendererConfiguration',
            (restored_content_json -> 'rendererConfiguration')
            || jsonb_build_object(
                'promptTemplate', restored_compiled_prompt
            ),
        'sourceTrace',
            (restored_content_json -> 'sourceTrace') || jsonb_build_object(
                'sourceClauseIds',
                    (restored_content_json #> '{sourceTrace,sourceClauseIds}')
                    || jsonb_build_array(
                        'SAMOKAT-20260825-V691-AB-ROLLBACK'
                    ),
                'scopeStatement',
                    'Точный шлюз источника с лучшим подтверждённым сырым '
                    || 'A/B-результатом; машинные противоречия снимает '
                    || 'версионированный deterministic projector.'
            )
    ) AS successor_content_json,
    restored_compiled_prompt AS successor_compiled_prompt
FROM russian_language_best_prompt_base_v692 base;

INSERT INTO push_evaluator_template_versions (
    id,
    evaluator_code,
    version_number,
    base_version_id,
    content_version,
    content_json,
    compiled_prompt,
    content_digest,
    prompt_digest,
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    idempotency_key_hash,
    request_fingerprint,
    created_by,
    created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    (SELECT max(candidate.version_number) + 1
       FROM push_evaluator_template_versions candidate
      WHERE candidate.evaluator_code = source.evaluator_code),
    base_version_id,
    content_version,
    successor_content_json,
    successor_compiled_prompt,
    encode(
        digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(successor_compiled_prompt, 'UTF8')))
        || convert_to(successor_compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(digest(convert_to('v692:' || successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v692-request:' || successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    'russian-language-best-calibrated-prompt-v692',
    statement_timestamp()
FROM russian_language_best_prompt_successor_v692 source;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'russian-language-best-calibrated-prompt-v692',
    updated_at = statement_timestamp()
FROM russian_language_best_prompt_successor_v692 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v692$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM russian_language_best_prompt_successor_v692 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
       AND definition.current_version_id = source.successor_version_id
       AND definition.production_version_id = source.successor_version_id
     WHERE char_length(version.compiled_prompt) <> 3851
        OR version.compiled_prompt <> source.restored_compiled_prompt
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.compiled_prompt NOT LIKE '%ОБЯЗАТЕЛЬНЫЙ ШЛЮЗ ИСТОЧНИКА%'
        OR version.compiled_prompt LIKE '%прописная первая буква нормативна%'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%';

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Best Russian language prompt restore failed V692 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v692$;
