-- A live gpt-oss:20b probe against V671 preserved the exact quotes but used
-- occurrence=2 for the second evidence array item even though that quote
-- appeared only once. Publish immutable successors that distinguish quote
-- occurrence from evidence-array position.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_evidence_occurrence_prompts_v672 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json,
    version.compiled_prompt || E'\n\n' || $occurrence_v672$
ОБЯЗАТЕЛЬНОЕ ПРАВИЛО ДЛЯ EVIDENCE.OCCURRENCE:
Поле occurrence — номер появления именно этой же точной quote от начала выбранного поля, а не порядковый номер элемента массива evidence. Если цитата встречается в поле один раз, всегда ставьте occurrence=1, даже когда эта цитата является вторым, третьим или четвёртым элементом evidence. occurrence=2 допустим только если та же точная quote действительно встречается в том же поле второй раз и вы ссылаетесь именно на второе появление. Перед ответом найдите указанное по счёту появление каждой quote в исходном поле.
Пример: для description «Собрали муку для домашней выпечки» обе разные цитаты «муку» и «для домашней выпечки» имеют occurrence=1.
$occurrence_v672$::text AS compiled_prompt,
    COALESCE(
        version.content_json #> '{numericRubric,procedure}',
        '[]'::jsonb
    ) || jsonb_build_array(
        'Occurrence считает появления той же точной quote в одном поле; '
        || 'это не позиция элемента evidence, и для каждой однократной '
        || 'цитаты значение равно 1.'
    ) AS procedure
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE definition.evaluator_code IN (
    'TOV_USER_BENEFIT',
    'TOV_PART_COHERENCE',
    'TOV_FORMAT_FIT'
)
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v672$
BEGIN
    IF (SELECT count(*) FROM push_evidence_occurrence_prompts_v672) <> 3 THEN
        RAISE EXCEPTION 'Expected three evidence-occurrence successors'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v672$;

CREATE TEMP TABLE push_evidence_occurrence_successors_v672 ON COMMIT DROP AS
SELECT
    payload.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            payload.content_json,
            '{rendererConfiguration,promptTemplate}',
            to_jsonb(payload.compiled_prompt),
            true
        ),
        '{numericRubric,procedure}',
        payload.procedure,
        true
    ) AS successor_content_json
FROM push_evidence_occurrence_prompts_v672 payload;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    payload.successor_version_id,
    payload.evaluator_code,
    (SELECT max(candidate.version_number) + 1
       FROM push_evaluator_template_versions candidate
      WHERE candidate.evaluator_code = payload.evaluator_code),
    payload.base_version_id,
    payload.content_version,
    payload.successor_content_json,
    payload.compiled_prompt,
    encode(digest(convert_to(payload.successor_content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(payload.compiled_prompt, 'UTF8')))
        || convert_to(payload.compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to('v672:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v672-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'evidence-occurrence-semantics-v672',
    statement_timestamp()
FROM push_evidence_occurrence_successors_v672 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'evidence-occurrence-semantics-v672',
    updated_at = statement_timestamp()
FROM push_evidence_occurrence_successors_v672 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v672$
DECLARE
    successor_count integer;
    invalid_count integer;
BEGIN
    SELECT
        count(version.id),
        count(*) FILTER (WHERE
            version.id IS NULL
            OR definition.evaluator_code IS NULL
            OR version.base_version_id <> payload.base_version_id
            OR char_length(version.compiled_prompt) > 4000
            OR octet_length(version.compiled_prompt) > 16384
            OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
                   <> version.compiled_prompt
            OR jsonb_array_length(
                   version.content_json #> '{numericRubric,procedure}'
               ) < 8
            OR version.compiled_prompt NOT LIKE '%не порядковый номер элемента массива evidence%'
            OR version.compiled_prompt NOT LIKE '%вторым, третьим или четвёртым элементом evidence%'
            OR version.compiled_prompt NOT LIKE '%occurrence=2 допустим только если та же точная quote%'
            OR version.compiled_prompt NOT LIKE '%обе разные цитаты «муку» и «для домашней выпечки» имеют occurrence=1%'
            OR version.compiled_prompt NOT LIKE '%Поле score остаётся последним%'
            OR EXISTS (
                   SELECT 1
                     FROM jsonb_array_elements(
                         COALESCE(
                             version.runtime_configuration_json->'inputs',
                             '[]'::jsonb
                         )
                     ) input
                    WHERE input->>'source' IN (
                        'LOCALE', 'CAMPAIGN_TYPE', 'PLATFORM',
                        'PROVIDER_PROFILE', 'CAMPAIGN_CONTEXT'
                    )
               )
        )
      INTO successor_count, invalid_count
      FROM push_evidence_occurrence_successors_v672 payload
      LEFT JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
      LEFT JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id;

    IF successor_count <> 3 OR invalid_count <> 0 THEN
        RAISE EXCEPTION 'Evidence-occurrence successors failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v672$;
