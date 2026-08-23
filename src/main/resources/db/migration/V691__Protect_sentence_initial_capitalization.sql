-- V690 eliminated source-fragment and case-form hallucinations. Its targeted
-- calibration exposed one remaining false negative: the model lowercased a
-- normative word only because it appeared at the start of description. Pin
-- the general field-initial capitalization rule without embedding the row.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE russian_language_initial_case_base_v691 ON COMMIT DROP AS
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

DO $guard_v691$
BEGIN
    IF (SELECT count(*) FROM russian_language_initial_case_base_v691) <> 1 THEN
        RAISE EXCEPTION 'Expected one active Russian language evaluator base'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1
          FROM russian_language_initial_case_base_v691 base
          JOIN push_evaluator_template_versions version
            ON version.id = base.base_version_id
         WHERE version.version_number <> 16
            OR version.compiled_prompt NOT LIKE
                   '%«Томат» и множественное «томаты»%'
    ) THEN
        RAISE EXCEPTION 'Unexpected Russian language base before V691'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v691$;

CREATE TEMP TABLE russian_language_initial_case_successor_v691
    ON COMMIT DROP AS
SELECT
    base.*,
    gen_random_uuid() AS successor_version_id,
    replace(
        compiled_prompt,
        '• «Томат» и множественное «томаты» — нормативные русские слова; одинаковое написание не является исправлением.',
        '• «Томат/томаты» — нормативные русские формы. В начале title или description прописная первая буква нормативна: не заменяйте её строчной. Одинаковое написание не является исправлением.'
    ) AS successor_compiled_prompt
FROM russian_language_initial_case_base_v691 base;

ALTER TABLE russian_language_initial_case_successor_v691
    ADD COLUMN successor_content_json jsonb;

UPDATE russian_language_initial_case_successor_v691
SET successor_content_json = content_json || jsonb_build_object(
    'rendererConfiguration',
        (content_json -> 'rendererConfiguration') || jsonb_build_object(
            'promptTemplate', successor_compiled_prompt
        ),
    'numericRubric',
        (content_json -> 'numericRubric') || jsonb_build_object(
            'procedure',
                (content_json #> '{numericRubric,procedure}')
                || jsonb_build_array(
                    'Не понижать регистр первой буквы title или description.'
                )
        ),
    'sourceTrace',
        (content_json -> 'sourceTrace') || jsonb_build_object(
            'sourceClauseIds',
                (content_json #> '{sourceTrace,sourceClauseIds}')
                || jsonb_build_array(
                    'SAMOKAT-20260825-FIELD-INITIAL-CAPITALIZATION'
                ),
            'scopeStatement',
                'Пять языковых классов с точной исходной цитатой и '
                || 'сохранением нормативной прописной буквы начала поля.'
        )
);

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
    encode(digest(convert_to('v691:' || successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v691-request:' || successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    'russian-language-initial-capitalization-v691',
    statement_timestamp()
FROM russian_language_initial_case_successor_v691 source;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'russian-language-initial-capitalization-v691',
    updated_at = statement_timestamp()
FROM russian_language_initial_case_successor_v691 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v691$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM russian_language_initial_case_successor_v691 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
       AND definition.current_version_id = source.successor_version_id
       AND definition.production_version_id = source.successor_version_id
     WHERE char_length(version.compiled_prompt) > 4000
        OR char_length(version.compiled_prompt) < 3000
        OR version.compiled_prompt = source.compiled_prompt
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.compiled_prompt NOT LIKE '%прописная первая буква нормативна%'
        OR version.compiled_prompt LIKE
               '%«Томат» и множественное «томаты»%'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%';

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Russian language initial case failed V691 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v691$;
