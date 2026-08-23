-- The first sequential workbook E2E exposed a valid provider response that
-- violated the evaluator boundary (`от 15 мин` and an invented evidence
-- occurrence). The application now retries malformed internal result envelopes;
-- this migration publishes the immutable prompt successor that removes the two
-- observed false-positive paths and makes evidence occurrence grounding explicit.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE government_base_v713 ON COMMIT DROP AS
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
WHERE definition.evaluator_code = 'TOV_RUSSIAN_GOVERNMENT'
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v713$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count FROM government_base_v713;

    SELECT string_agg(
               evaluator_code || ':version=' || version_number
                   || ',owner=' || coalesce(
                       content_json #>> '{sourceTrace,contributionOwner}',
                       '<null>'
                   )
                   || ',mode=' || coalesce(
                       runtime_configuration_json #>>
                           '{output,scoreScale,mode}',
                       '<null>'
                   ),
               '; '
           )
      INTO invalid_rows
      FROM government_base_v713
     WHERE version_number <> 7
        OR content_json #>> '{sourceTrace,contributionOwner}'
              <> 'TOV_RUSSIAN_GOVERNMENT'
        OR runtime_configuration_json #>>
              '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR position(
            'Формула «от N минут» принадлежит проверке фактов/редполитики и здесь даёт score=1.'
            IN compiled_prompt
        ) = 0
        OR char_length(compiled_prompt) > 4000
        OR compiled_prompt NOT LIKE '%score — последнее поле%';

    IF actual_count <> 1 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected government evaluator base before V713: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$guard_v713$;

CREATE TEMP TABLE government_successor_v713 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    replace(
        source.compiled_prompt,
        'Формула «от N минут» принадлежит проверке фактов/редполитики и здесь даёт score=1.',
        $government_boundary_v713$Формулы «от 15 мин», «от 10 мин» и «от 15 минут» нормативны для этой проверки: сокращение «мин» не является падежной ошибкой, а предлог «от» уже управляет родительным падежом. Запрещено заменять «мин» на «минут» или снижать score за такую формулу; обязательно score=1 и evidence=[].
Название бренда «СберПрайм» в конструкции «Для СберПрайм» считайте нормативной неизменяемой формой. Запрещено предлагать «СберПрайма» и снижать score за это сочетание.
Для каждой evidence-цитаты occurrence — фактический порядковый номер точного вхождения внутри указанного поля, начиная с 1. Если цитата встречается в поле один раз, occurrence обязан быть 1; запрещено придумывать второе вхождение.$government_boundary_v713$
    ) AS successor_prompt,
    jsonb_set(
        jsonb_set(
            source.content_json,
            '{examples}',
            coalesce(source.content_json #> '{examples}', '[]'::jsonb)
                || jsonb_build_array(jsonb_build_object(
                    'kind', 'BOUNDARY',
                    'title', 'Перекус от 15 мин 🍏',
                    'description', 'Доставим продукты и готовую еду. Бесплатно. Для СберПрайм — кешбэк бонусами',
                    'context', '{}'::jsonb,
                    'expectedOutcome', null,
                    'expectedReasonCodes', '[]'::jsonb,
                    'expectedScore', 1,
                    'expectedReason', 'Формула времени и неизменяемое название бренда не нарушают падежное управление.',
                    'expectedEvidence', '[]'::jsonb
                )),
            true
        ),
        '{sourceTrace,sourceClauseIds}',
        coalesce(
            source.content_json #> '{sourceTrace,sourceClauseIds}',
            '[]'::jsonb
        ) || jsonb_build_array(
            'E2E-20260828-GOVERNMENT-GROUNDING-RETRY-V1'
        ),
        true
    ) AS content_with_example
FROM government_base_v713 source;

CREATE TEMP TABLE government_publication_v713 ON COMMIT DROP AS
SELECT
    source.*,
    jsonb_set(
        source.content_with_example,
        '{rendererConfiguration,promptTemplate}',
        to_jsonb(source.successor_prompt),
        true
    ) AS successor_content_json
FROM government_successor_v713 source;

DO $prompt_guard_v713$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM government_publication_v713
         WHERE successor_prompt = compiled_prompt
            OR char_length(successor_prompt) > 4000
            OR successor_prompt NOT LIKE '%«от 15 мин»%обязательно score=1%'
            OR successor_prompt NOT LIKE '%«Для СберПрайм»%'
            OR successor_prompt NOT LIKE '%occurrence обязан быть 1%'
            OR successor_prompt NOT LIKE '%score — последнее поле%'
    ) THEN
        RAISE EXCEPTION 'V713 government prompt hardening failed'
            USING ERRCODE = '23514';
    END IF;
END
$prompt_guard_v713$;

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
    successor_prompt,
    encode(
        digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(convert_to(successor_prompt, 'UTF8')))
            || convert_to(successor_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(
        digest(
            convert_to('v713:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v713-request:' || successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'government-grounding-retry-v713',
    statement_timestamp()
FROM government_publication_v713;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'government-grounding-retry-v713',
    updated_at = statement_timestamp()
FROM government_publication_v713 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v713$
BEGIN
    IF (SELECT count(*) FROM government_publication_v713) <> 1
       OR EXISTS (
            SELECT 1
              FROM government_publication_v713 source
              JOIN push_evaluator_template_versions version
                ON version.id = source.successor_version_id
               AND version.base_version_id = source.base_version_id
              JOIN push_evaluator_template_definitions definition
                ON definition.evaluator_code = source.evaluator_code
               AND definition.current_version_id = source.successor_version_id
               AND definition.production_version_id = source.successor_version_id
               AND definition.lifecycle_state = 'ACTIVE'
             WHERE version.version_number <> 8
                OR version.compiled_prompt <> source.successor_prompt
                OR version.content_json #>>
                   '{rendererConfiguration,promptTemplate}'
                      <> version.compiled_prompt
                OR NOT (version.content_json #> '{sourceTrace,sourceClauseIds}')
                   ? 'E2E-20260828-GOVERNMENT-GROUNDING-RETRY-V1'
                OR version.content_digest <> encode(
                    digest(
                        convert_to(version.content_json::text, 'UTF8'),
                        'sha256'
                    ),
                    'hex'
                )
       ) THEN
        RAISE EXCEPTION 'Government prompt publication failed V713 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v713$;
