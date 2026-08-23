-- Profile publication enforces a 4,000-code-point instruction limit.  The
-- V682 Russian-language prompt is semantically valid but 4,052 code points
-- long, so prompt-lineage compilation rejects an otherwise valid profile.
-- Clone the immutable current/production version and shorten only redundant
-- wording; the rubric, exclusions, scale, examples and output contract remain
-- unchanged.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE russian_language_prompt_base_v686 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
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
WHERE definition.evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v686$
DECLARE
    source_prompt text;
BEGIN
    IF (SELECT count(*) FROM russian_language_prompt_base_v686) <> 1 THEN
        RAISE EXCEPTION 'Expected one active Russian language evaluator base'
            USING ERRCODE = '23514';
    END IF;

    SELECT compiled_prompt
      INTO source_prompt
      FROM russian_language_prompt_base_v686;

    IF char_length(source_prompt) <> 4052 THEN
        RAISE EXCEPTION
            'Unexpected Russian language prompt length: expected 4052, got %',
            char_length(source_prompt)
            USING ERRCODE = '23514';
    END IF;

    IF source_prompt NOT LIKE
           '%Вы — независимый редактор русского языка. Выполните только '
           || 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS для текущих title и description.%'
       OR source_prompt NOT LIKE
           '%для получения естественной нейтральной фразы.%'
       OR source_prompt NOT LIKE
           '%Для каждой части отдельно составьте минимальную нормативную '
           || 'редакцию, сохраняя исходный смысл и все факты.%'
       OR source_prompt NOT LIKE '%Сравните её с оригиналом пословно.%'
    THEN
        RAISE EXCEPTION 'Expected compactable Russian prompt phrases are absent'
            USING ERRCODE = '23514';
    END IF;

    IF (SELECT content_json #>> '{rendererConfiguration,promptTemplate}'
          FROM russian_language_prompt_base_v686) <> source_prompt
    THEN
        RAISE EXCEPTION 'Russian prompt renderer lineage is already inconsistent'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v686$;

CREATE TEMP TABLE russian_language_prompt_successor_v686 ON COMMIT DROP AS
SELECT
    base.*,
    gen_random_uuid() AS successor_version_id,
    compacted.compiled_prompt AS successor_compiled_prompt,
    jsonb_set(
        base.content_json,
        '{rendererConfiguration,promptTemplate}',
        to_jsonb(compacted.compiled_prompt),
        true
    ) AS successor_content_json
FROM russian_language_prompt_base_v686 base
CROSS JOIN LATERAL (
    SELECT replace(
        replace(
            replace(
                replace(
                    base.compiled_prompt,
                    'Вы — независимый редактор русского языка. Выполните '
                        || 'только TOV_RUSSIAN_LANGUAGE_CORRECTNESS для '
                        || 'текущих title и description.',
                    'Вы — редактор русского языка. Выполните только '
                        || 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS для title и '
                        || 'description.'
                ),
                'для получения естественной нейтральной фразы.',
                'для естественной нейтральной фразы.'
            ),
            'Для каждой части отдельно составьте минимальную нормативную '
                || 'редакцию, сохраняя исходный смысл и все факты.',
            'Для каждой части составьте минимальную нормативную редакцию, '
                || 'сохранив смысл и факты.'
        ),
        'Сравните её с оригиналом пословно.',
        'Сравните её с оригиналом.'
    ) AS compiled_prompt
) compacted;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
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
    encode(
        digest(convert_to('v686:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('v686-request:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    'russian-language-prompt-compaction-v686',
    statement_timestamp()
FROM russian_language_prompt_successor_v686 source;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'russian-language-prompt-compaction-v686',
    updated_at = statement_timestamp()
FROM russian_language_prompt_successor_v686 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v686$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM russian_language_prompt_successor_v686 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
       AND definition.current_version_id = source.successor_version_id
       AND definition.production_version_id = source.successor_version_id
     WHERE char_length(version.compiled_prompt) <> 3991
        OR char_length(version.compiled_prompt) > 4000
        OR char_length(source.compiled_prompt)
               - char_length(version.compiled_prompt) <> 61
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.content_json - 'rendererConfiguration'
               <> source.content_json - 'rendererConfiguration'
        OR jsonb_array_length(version.content_json -> 'examples') <> 7
        OR NOT jsonb_path_exists(
            version.content_json,
            '$.examples[*] ? (@.kind == "GOOD")'
        )
        OR NOT jsonb_path_exists(
            version.content_json,
            '$.examples[*] ? (@.kind == "BAD")'
        )
        OR NOT jsonb_path_exists(
            version.content_json,
            '$.examples[*] ? (@.kind == "BOUNDARY")'
        )
        OR version.compiled_prompt NOT LIKE
               '%ОБЯЗАТЕЛЬНЫЙ РЕДАКТОРСКИЙ ТЕСТ%'
        OR version.compiled_prompt NOT LIKE
               '%Выбирайте произвольное десятичное значение%'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%'
        OR version.compiled_prompt LIKE '%текущих title и description%'
        OR version.compiled_prompt LIKE '%пословно%';

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Russian language prompt compaction verification failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v686$;
