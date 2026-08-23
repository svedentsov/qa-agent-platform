-- The post-V721 regression replay exposed one remaining false positive in the
-- insight government owner: the provider joined tokens around a parenthetical
-- phrase into an invented evidence quote and penalised a normative numeral
-- construction. Publish an immutable successor for this evaluator only.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE insight_government_base_v722 ON COMMIT DROP AS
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
WHERE definition.evaluator_code = 'INSIGHT_RUSSIAN_GOVERNMENT'
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v722$
DECLARE
    actual_count integer;
    invalid_rows text;
BEGIN
    SELECT count(*) INTO actual_count
      FROM insight_government_base_v722;

    SELECT string_agg(
               evaluator_code || ':' || concat_ws(
                   ',',
                   CASE WHEN version_number <> 10 THEN 'version' END,
                   CASE WHEN runtime_configuration_json #>>
                                  '{output,schemaVersion}'
                                  <> 'configurable-evaluator-score-v2'
                        THEN 'schema' END,
                   CASE WHEN runtime_configuration_json #>>
                                  '{output,scoreScale,mode}'
                                  <> 'CONTINUOUS'
                        THEN 'scale' END,
                   CASE WHEN content_json #>>
                                  '{sourceTrace,contributionOwner}'
                                  <> evaluator_code
                        THEN 'owner' END,
                   CASE WHEN content_json #>>
                                  '{rendererConfiguration,promptTemplate}'
                                  <> compiled_prompt
                        THEN 'renderer-prompt' END,
                   CASE WHEN compiled_prompt NOT LIKE
                                  '%Формы «в 2 заказах»%'
                        THEN 'v721-calibration' END
               ),
               '; '
           )
      INTO invalid_rows
      FROM insight_government_base_v722
     WHERE version_number <> 10
        OR runtime_configuration_json #>> '{output,schemaVersion}'
              <> 'configurable-evaluator-score-v2'
        OR runtime_configuration_json #>> '{output,scoreScale,mode}'
              <> 'CONTINUOUS'
        OR content_json #>> '{sourceTrace,contributionOwner}'
              <> evaluator_code
        OR content_json #>> '{rendererConfiguration,promptTemplate}'
              <> compiled_prompt
        OR compiled_prompt NOT LIKE '%Формы «в 2 заказах»%';

    IF actual_count <> 1 OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Unexpected insight government base before V722: count=%, invalid=%',
            actual_count,
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$guard_v722$;

CREATE TEMP TABLE insight_government_prompt_v722 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    source.compiled_prompt || E'\n\n' || $government_v722$ФИНАЛЬНАЯ КАЛИБРОВКА V722, ИМЕЮЩАЯ ПРИОРИТЕТ НАД РАННИМИ ПРИМЕРАМИ.

Точный вход insight_description="В 2 заказах (август и февраль) встречаются средства женской гигиены — прокладки Always и тампоны Kotex. Это прямые маркеры, маловероятно для покупки в подарок из-за специфики товаров и регулярности." нормативен по падежному управлению и обязан получить score=1 и evidence=[]. Сочетание «в 2 заказах» остаётся нормативным и при следующем за ним уточнении в скобках.

Обязательный порядок QUOTE-FIRST EVIDENCE для любого score<1: сначала выберите одно исходное поле insight_title или insight_description и дословно скопируйте из него точную непрерывную подстроку с ошибочным управлением; только после этого формулируйте reason и выбирайте score. Каждый evidence.quote должен быть одной точной непрерывной подстрокой одного поля с сохранением регистра, пробелов, скобок, запятых, тире и всех других промежуточных символов.

Запрещено соединять разнесённые токены в выдуманную цитату, пропуская текст внутри скобок, сами скобки, запятые, тире или другую пунктуацию. Например, из «В 2 заказах (август и февраль) встречаются» нельзя образовывать evidence.quote «В 2 заказах встречаются»: такой непрерывной подстроки во входе нет. Если точной непрерывной цитаты с ошибочным управлением нет, обязательно верните score=1 и evidence=[].$government_v722$
        AS successor_compiled_prompt
FROM insight_government_base_v722 source;

CREATE TEMP TABLE insight_government_successor_v722 ON COMMIT DROP AS
SELECT
    source.*,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                source.content_json,
                '{rendererConfiguration,promptTemplate}',
                to_jsonb(source.successor_compiled_prompt),
                true
            ),
            '{examples}',
            coalesce(source.content_json #> '{examples}', '[]'::jsonb)
                || jsonb_build_array(jsonb_build_object(
                    'kind', 'BOUNDARY',
                    'title', 'Товары для женщин 🌸',
                    'description',
                        'Доставка от 15 минут. Без похода в магазин',
                    'context', jsonb_build_object(
                        'insight_title', 'Женский пол пользователя',
                        'insight_description',
                            'В 2 заказах (август и февраль) встречаются средства женской гигиены — прокладки Always и тампоны Kotex. Это прямые маркеры, маловероятно для покупки в подарок из-за специфики товаров и регулярности.'
                    ),
                    'expectedOutcome', null,
                    'expectedReasonCodes', '[]'::jsonb,
                    'expectedEvidence', '[]'::jsonb,
                    'expectedScore', 1,
                    'expectedReason',
                        'Нарушений падежного управления в полях инсайта не обнаружено.'
                )),
            true
        ),
        '{sourceTrace,sourceClauseIds}',
        coalesce(
            source.content_json #> '{sourceTrace,sourceClauseIds}',
            '[]'::jsonb
        ) || jsonb_build_array(
            'SAMOKAT-20260829-INSIGHT-GOVERNMENT-CONTIGUOUS-EVIDENCE'
        ),
        true
    ) AS successor_content_json
FROM insight_government_prompt_v722 source;

DO $prompt_guard_v722$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM insight_government_successor_v722
         WHERE successor_compiled_prompt = compiled_prompt
            OR octet_length(convert_to(successor_compiled_prompt, 'UTF8')) + 9
                  > 16384
            OR successor_compiled_prompt NOT LIKE
                  '%В 2 заказах (август и февраль)%score=1 и evidence=[]%'
            OR successor_compiled_prompt NOT LIKE
                  '%QUOTE-FIRST EVIDENCE%точную непрерывную подстроку%'
            OR successor_compiled_prompt NOT LIKE
                  '%нельзя образовывать evidence.quote «В 2 заказах встречаются»%'
            OR successor_compiled_prompt NOT LIKE '%score — последнее поле%'
            OR successor_content_json #>>
                  '{rendererConfiguration,promptTemplate}'
                  <> successor_compiled_prompt
    ) THEN
        RAISE EXCEPTION
            'V722 insight government prompt calibration failed'
            USING ERRCODE = '23514';
    END IF;
END
$prompt_guard_v722$;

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
            convert_to('v722:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v722-request:' || successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'insight-government-contiguous-evidence-v722',
    statement_timestamp()
FROM insight_government_successor_v722;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'insight-government-contiguous-evidence-v722',
    updated_at = statement_timestamp()
FROM insight_government_successor_v722 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v722$
DECLARE
    invalid_rows text;
BEGIN
    SELECT string_agg(
               source.evaluator_code || ':' || concat_ws(
                   ',',
                   CASE WHEN version.version_number
                                  <> source.version_number + 1
                        THEN 'version' END,
                   CASE WHEN version.compiled_prompt
                                  <> source.successor_compiled_prompt
                        THEN 'prompt' END,
                   CASE WHEN version.content_json #>>
                                  '{rendererConfiguration,promptTemplate}'
                                  <> version.compiled_prompt
                        THEN 'renderer-prompt' END,
                   CASE WHEN version.content_json #>>
                                  '{sourceTrace,contributionOwner}'
                                  <> source.evaluator_code
                        THEN 'owner' END,
                   CASE WHEN octet_length(convert_to(
                                      version.compiled_prompt,
                                      'UTF8'
                                  )) + 9 > 16384
                        THEN 'prompt-bytes' END,
                   CASE WHEN NOT (
                       version.content_json #>
                           '{sourceTrace,sourceClauseIds}'
                   ) ? 'SAMOKAT-20260829-INSIGHT-GOVERNMENT-CONTIGUOUS-EVIDENCE'
                        THEN 'source-clause' END,
                   CASE WHEN definition.current_version_id
                                  <> source.successor_version_id
                              OR definition.production_version_id
                                  <> source.successor_version_id
                        THEN 'definition-binding' END
               ),
               '; '
           )
      INTO invalid_rows
      FROM insight_government_successor_v722 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
     WHERE version.version_number <> source.version_number + 1
        OR version.compiled_prompt <> source.successor_compiled_prompt
        OR version.content_json #>>
              '{rendererConfiguration,promptTemplate}'
              <> version.compiled_prompt
        OR version.content_json #>> '{sourceTrace,contributionOwner}'
              <> source.evaluator_code
        OR octet_length(convert_to(version.compiled_prompt, 'UTF8')) + 9
              > 16384
        OR NOT (
            version.content_json #> '{sourceTrace,sourceClauseIds}'
        ) ? 'SAMOKAT-20260829-INSIGHT-GOVERNMENT-CONTIGUOUS-EVIDENCE'
        OR NOT EXISTS (
            SELECT 1
              FROM jsonb_array_elements(
                       version.content_json -> 'examples'
                   ) example
             WHERE example #>> '{context,insight_description}' LIKE
                       'В 2 заказах (август и февраль)%'
               AND example -> 'expectedEvidence' = '[]'::jsonb
               AND example ->> 'expectedScore' = '1'
        )
        OR version.content_digest <> encode(
            digest(
                convert_to(version.content_json::text, 'UTF8'),
                'sha256'
            ),
            'hex'
        )
        OR definition.current_version_id <> source.successor_version_id
        OR definition.production_version_id <> source.successor_version_id;

    IF (SELECT count(*) FROM insight_government_successor_v722) <> 1
       OR invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'Insight government V722 verification failed: invalid=%',
            coalesce(invalid_rows, '<none>')
            USING ERRCODE = '23514';
    END IF;
END
$verify_v722$;
