-- The five split insight-language owners stored their visible sample text only
-- in context and had no mandatory BOUNDARY example. Complete the public
-- numeric content contract through immutable successors. Compiled calibrated
-- prompt bytes stay unchanged.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE insight_example_boundary_v706 (
    evaluator_code varchar(120) PRIMARY KEY,
    boundary_example jsonb NOT NULL
) ON COMMIT DROP;

INSERT INTO insight_example_boundary_v706 (
    evaluator_code,
    boundary_example
)
VALUES
(
    'INSIGHT_RUSSIAN_AGREEMENT',
    jsonb_build_object(
        'kind', 'BOUNDARY',
        'title', 'Любимые продукты',
        'description', 'Пользователь часто выбирает любимый продукты.',
        'context', jsonb_build_object(
            'insight_title', 'Любимые продукты',
            'insight_description',
                'Пользователь часто выбирает любимый продукты.'
        ),
        'expectedOutcome', NULL,
        'expectedReasonCodes', '[]'::jsonb,
        'expectedEvidence', jsonb_build_array(jsonb_build_object(
            'field', 'insight_description',
            'exactExcerpt', 'любимый продукты'
        )),
        'expectedScore', 0.82,
        'expectedReason',
            'Форма прилагательного должна согласовываться с существительным: «любимые продукты».'
    )
),
(
    'INSIGHT_RUSSIAN_COLLOCATION',
    jsonb_build_object(
        'kind', 'BOUNDARY',
        'title', 'Выбор напитков',
        'description', 'Пользователь выполняет выбор напитков каждую неделю.',
        'context', jsonb_build_object(
            'insight_title', 'Выбор напитков',
            'insight_description',
                'Пользователь выполняет выбор напитков каждую неделю.'
        ),
        'expectedOutcome', NULL,
        'expectedReasonCodes', '[]'::jsonb,
        'expectedEvidence', jsonb_build_array(jsonb_build_object(
            'field', 'insight_description',
            'exactExcerpt', 'выполняет выбор'
        )),
        'expectedScore', 0.78,
        'expectedReason',
            'Сочетание «выполняет выбор» канцелярское; естественнее «выбирает».'
    )
),
(
    'INSIGHT_RUSSIAN_GOVERNMENT',
    jsonb_build_object(
        'kind', 'BOUNDARY',
        'title', 'Предпочтение овощей',
        'description', 'Пользователь предпочитает на свежие овощи.',
        'context', jsonb_build_object(
            'insight_title', 'Предпочтение овощей',
            'insight_description',
                'Пользователь предпочитает на свежие овощи.'
        ),
        'expectedOutcome', NULL,
        'expectedReasonCodes', '[]'::jsonb,
        'expectedEvidence', jsonb_build_array(jsonb_build_object(
            'field', 'insight_description',
            'exactExcerpt', 'предпочитает на свежие овощи'
        )),
        'expectedScore', 0.76,
        'expectedReason',
            'Глагол «предпочитает» не требует предлога «на»: нормативно «предпочитает свежие овощи».'
    )
),
(
    'INSIGHT_RUSSIAN_ORTHOGRAPHY',
    jsonb_build_object(
        'kind', 'BOUNDARY',
        'title', 'Покупки десертов',
        'description', 'Пользователь выбирает свежее пироженое.',
        'context', jsonb_build_object(
            'insight_title', 'Покупки десертов',
            'insight_description',
                'Пользователь выбирает свежее пироженое.'
        ),
        'expectedOutcome', NULL,
        'expectedReasonCodes', '[]'::jsonb,
        'expectedEvidence', jsonb_build_array(jsonb_build_object(
            'field', 'insight_description',
            'exactExcerpt', 'пироженое'
        )),
        'expectedScore', 0.80,
        'expectedReason',
            'В слове «пироженое» пропущена буква «н»: нормативно «пирожное».'
    )
),
(
    'INSIGHT_RUSSIAN_SYNTAX',
    jsonb_build_object(
        'kind', 'BOUNDARY',
        'title', 'Интерес к завтракам',
        'description', 'Пользователь выбирает завтраки, потому что удобно.',
        'context', jsonb_build_object(
            'insight_title', 'Интерес к завтракам',
            'insight_description',
                'Пользователь выбирает завтраки, потому что удобно.'
        ),
        'expectedOutcome', NULL,
        'expectedReasonCodes', '[]'::jsonb,
        'expectedEvidence', jsonb_build_array(jsonb_build_object(
            'field', 'insight_description',
            'exactExcerpt', 'потому что удобно'
        )),
        'expectedScore', 0.74,
        'expectedReason',
            'Придаточной части недостаёт явного субъекта; формулировку лучше уточнить.'
    )
);

CREATE TEMP TABLE insight_example_base_v706 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.version_number,
    version.content_version,
    version.content_json,
    version.compiled_prompt,
    version.prompt_digest,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json,
    boundary.boundary_example
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
JOIN insight_example_boundary_v706 boundary
  ON boundary.evaluator_code = definition.evaluator_code
WHERE definition.lifecycle_state = 'ACTIVE';

DO $guard_v706$
DECLARE
    invalid_active_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_active_count
      FROM push_evaluator_template_definitions definition
      JOIN push_evaluator_template_versions version
        ON version.id = definition.production_version_id
     WHERE definition.lifecycle_state = 'ACTIVE'
       AND definition.evaluator_code = ANY (ARRAY[
           'INSIGHT_RUSSIAN_AGREEMENT',
           'INSIGHT_RUSSIAN_COLLOCATION',
           'INSIGHT_RUSSIAN_GOVERNMENT',
           'INSIGHT_RUSSIAN_ORTHOGRAPHY',
           'INSIGHT_RUSSIAN_SYNTAX'
       ]::varchar[])
       AND (
           jsonb_array_length(version.content_json -> 'examples') <> 2
           OR EXISTS (
               SELECT 1
                 FROM jsonb_array_elements(
                     version.content_json -> 'examples'
                 ) example
                WHERE coalesce(length(example ->> 'title'), 0) = 0
                   OR coalesce(length(example ->> 'description'), 0) = 0
           )
       );

    IF invalid_active_count <> 5
       OR (SELECT count(*) FROM insight_example_base_v706) <> 5 THEN
        RAISE EXCEPTION 'Unexpected active insight example gap before V706'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v706$;

CREATE TEMP TABLE insight_example_successor_v706 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            source.content_json,
            '{examples}',
            (
                SELECT jsonb_agg(
                    jsonb_set(
                        jsonb_set(
                            example.item,
                            '{title}',
                            example.item #> '{context,insight_title}',
                            false
                        ),
                        '{description}',
                        example.item #> '{context,insight_description}',
                        false
                    )
                    ORDER BY example.ordinality
                ) || jsonb_build_array(source.boundary_example)
                  FROM jsonb_array_elements(source.content_json -> 'examples')
                      WITH ORDINALITY example(item, ordinality)
            ),
            false
        ),
        '{sourceTrace,sourceClauseIds}',
        coalesce(source.content_json #> '{sourceTrace,sourceClauseIds}', '[]'::jsonb)
            || jsonb_build_array('SAMOKAT-20260827-INSIGHT-BOUNDARY-V706'),
        true
    ) AS successor_content_json
FROM insight_example_base_v706 source;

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
    compiled_prompt,
    encode(
        digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    prompt_digest,
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(
        digest(convert_to('v706:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('v706-request:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    'insight-examples-v706',
    statement_timestamp()
FROM insight_example_successor_v706;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'insight-examples-v706',
    updated_at = statement_timestamp()
FROM insight_example_successor_v706 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v706$
DECLARE
    remaining_invalid_count integer;
BEGIN
    SELECT count(*)
      INTO remaining_invalid_count
      FROM insight_example_successor_v706 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
     WHERE jsonb_array_length(version.content_json -> 'examples') <> 3
        OR EXISTS (
            SELECT 1
              FROM jsonb_array_elements(
                  version.content_json -> 'examples'
              ) example
             WHERE coalesce(length(example ->> 'title'), 0) = 0
                OR coalesce(length(example ->> 'description'), 0) = 0
                OR coalesce(length(example ->> 'expectedReason'), 0) = 0
        )
        OR NOT EXISTS (
            SELECT 1
              FROM jsonb_array_elements(
                  version.content_json -> 'examples'
              ) example
             WHERE example ->> 'kind' = 'BOUNDARY'
               AND (example ->> 'expectedScore')::numeric > 0
               AND (example ->> 'expectedScore')::numeric < 1
        );

    IF remaining_invalid_count <> 0
       OR (SELECT count(*) FROM insight_example_successor_v706) <> 5
       OR EXISTS (
            SELECT 1
              FROM insight_example_successor_v706 source
              JOIN push_evaluator_template_versions version
                ON version.id = source.successor_version_id
               AND version.base_version_id = source.base_version_id
              JOIN push_evaluator_template_definitions definition
                ON definition.evaluator_code = source.evaluator_code
               AND definition.current_version_id = source.successor_version_id
               AND definition.production_version_id = source.successor_version_id
               AND definition.lifecycle_state = 'ACTIVE'
             WHERE version.version_number <> source.version_number + 1
                OR version.compiled_prompt <> source.compiled_prompt
                OR version.prompt_digest <> source.prompt_digest
                OR version.content_digest <> encode(
                    digest(
                        convert_to(version.content_json::text, 'UTF8'),
                        'sha256'
                    ),
                    'hex'
                )
                OR NOT (version.content_json #> '{sourceTrace,sourceClauseIds}')
                    ? 'SAMOKAT-20260827-INSIGHT-BOUNDARY-V706'
       ) THEN
        RAISE EXCEPTION 'Active insight example repair failed V706 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v706$;
