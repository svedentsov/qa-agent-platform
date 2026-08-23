-- Remove full source-record anchors left in unrelated production prompts.
-- Structural examples remain, but no reviewed Samokat row is a forced answer.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE samokat_anchor_replacements_v684 (
    evaluator_code varchar(100) PRIMARY KEY,
    source_line text NOT NULL,
    replacement_line text NOT NULL
) ON COMMIT DROP;

INSERT INTO samokat_anchor_replacements_v684 VALUES
(
    'TOV_FORMAT_FIT',
    '• «Батарейка садится» + «Энергетические напитки в приложении».',
    '• «Нужна подзарядка» + «Энергетики уже в приложении».'
),
(
    'TOV_INFORMATION_ORDER',
    '• «Домашняя полка» + «Пополняем её привычными продуктами»;',
    '• «Всё для ванной» + «Выберите мыло, шампунь и гель»;'
),
(
    'TOV_PERSONALIZATION_GROUNDING',
    '• «Домашняя полка» + «Пополняем её привычными продуктами»: '
        || '«её» относится к полке;',
    '• «Мыло уже выбрано» + «Добавьте его в корзину»: '
        || '«его» относится к мылу в той же части;'
),
(
    'TOV_SITUATIONAL_FACT_GROUNDING',
    '• title="Восточное настроение 🍜", description="Готовые азиатские '
        || 'блюда: лапша, вок, роллы, суши" → дословная русская формула '
        || 'пустого случая и score=1;',
    '• title="Обед по-домашнему", description="Готовые супы, салаты и '
        || 'закуски" → дословная русская формула пустого случая и score=1;'
);

CREATE TEMP TABLE samokat_anchor_bases_v684 ON COMMIT DROP AS
SELECT
    seed.evaluator_code,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json,
    replace(
        version.compiled_prompt,
        seed.source_line,
        seed.replacement_line
    ) AS compiled_prompt
FROM samokat_anchor_replacements_v684 seed
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE position(seed.source_line IN version.compiled_prompt) > 0;

DO $guard_v684$
BEGIN
    IF (SELECT count(*) FROM samokat_anchor_bases_v684) <> 4 THEN
        RAISE EXCEPTION 'Expected four Samokat record anchors'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v684$;

CREATE TEMP TABLE samokat_anchor_successors_v684 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        source.content_json,
        '{rendererConfiguration,promptTemplate}',
        to_jsonb(source.compiled_prompt),
        true
    ) AS successor_content_json
FROM samokat_anchor_bases_v684 source;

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
    compiled_prompt,
    encode(digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(compiled_prompt, 'UTF8')))
        || convert_to(compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(digest(convert_to('v684:' || successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v684-request:' || successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'samokat-anchor-removal-v684',
    statement_timestamp()
FROM samokat_anchor_successors_v684 source;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'samokat-anchor-removal-v684',
    updated_at = statement_timestamp()
FROM samokat_anchor_successors_v684 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v684$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM samokat_anchor_successors_v684 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
       AND definition.current_version_id = source.successor_version_id
       AND definition.production_version_id = source.successor_version_id
     WHERE version.compiled_prompt = source.content_json #>>
               '{rendererConfiguration,promptTemplate}'
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR position(source.compiled_prompt IN version.compiled_prompt) = 0
        OR version.compiled_prompt LIKE '%Домашняя полка%'
        OR version.compiled_prompt LIKE '%Восточное настроение%'
        OR version.compiled_prompt LIKE '%Батарейка садится%';

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Samokat record-anchor removal failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v684$;
