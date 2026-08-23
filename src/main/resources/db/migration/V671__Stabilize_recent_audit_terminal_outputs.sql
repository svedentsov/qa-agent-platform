-- The three most recent production audits exposed two recurring terminal-output
-- defects: inflected or normalised evidence quotes and terse/non-Russian reasons.
-- Part-coherence responses also emitted repeating decimals outside the numeric
-- contract. Publish immutable successors for the three affected evaluators.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_terminal_output_prompts_v671 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json,
    version.compiled_prompt || E'\n\n' || seed.prompt_suffix AS compiled_prompt,
    COALESCE(
        version.content_json #> '{numericRubric,procedure}',
        '[]'::jsonb
    ) || seed.procedure_delta AS procedure
FROM (VALUES
    (
        'TOV_USER_BENEFIT'::varchar(100),
        $user_benefit_v671$
ОБЯЗАТЕЛЬНАЯ ФИНАЛЬНАЯ ПРОВЕРКА ФОРМАТА:
1. Reason — полное объяснение только по-русски минимум из трёх русских слов. Запрещены короткие метки вида «товар 0,5», «delivery 0,75», «discount=1» и любые английские названия каналов. Напишите, какие каналы пользы найдены, и почему выбран их максимум.
2. При score<1 каждая evidence.quote посимвольно копируется из одного исходного поля с сохранением окончаний, регистра, е/ё и пунктуации: для исходного «муку» цитируйте «муку», не «мука»; для «мороженому» — «мороженому», не «мороженое»; для «ухода» — «ухода», не «уход»; для «твёрдые» сохраняйте букву «ё». Не добавляйте к цитате отсутствующую точку.
3. Число в reason обязано совпадать с полем score. Используйте не более четырёх знаков после десятичной точки. Поле score остаётся последним.
$user_benefit_v671$::text,
        '["Reason является полным русским объяснением минимум из трёх русских слов; английские названия каналов запрещены.","Evidence копируется посимвольно с сохранением окончаний, регистра, е/ё и пунктуации; score содержит не более четырёх знаков после десятичной точки."]'::jsonb
    ),
    (
        'TOV_PART_COHERENCE'::varchar(100),
        $part_coherence_v671$
ОБЯЗАТЕЛЬНАЯ ФИНАЛЬНАЯ ПРОВЕРКА ФОРМАТА:
1. Reason — полное объяснение только по-русски минимум из трёх русских слов. Укажите M=…, N=…, R=… и словами объясните смысловую связь, отсутствие противоречия и раскрытие заголовка. Запрещены короткие или английские записи без русского объяснения.
2. Вычислите среднее до записи JSON. Поле score и итог в reason должны совпадать и иметь не более четырёх знаков после десятичной точки. Бесконечную дробь округлите до четырёх знаков: (0+1+0)/3=0,3333, поэтому score=0.3333; никогда не возвращайте 0.3333333333333333 или 0.5333333333333333.
3. При score<1 каждая evidence.quote посимвольно копируется из одного исходного поля с сохранением окончаний, регистра, е/ё и пунктуации. Не добавляйте отсутствующую точку. Поле score остаётся последним.
$part_coherence_v671$::text,
        '["Reason по-русски объясняет каждый коэффициент M, N и R, а не состоит из одних служебных меток.","Среднее округляется максимум до четырёх знаков, совпадает в reason и score; evidence является посимвольной исходной подстрокой."]'::jsonb
    ),
    (
        'TOV_FORMAT_FIT'::varchar(100),
        $format_fit_v671$
ОБЯЗАТЕЛЬНАЯ ФИНАЛЬНАЯ ПРОВЕРКА ФОРМАТА:
1. Reason — полное объяснение только по-русски минимум из трёх русских слов. После T=…, C=…, S=…, P=… словами объясните смысловое единство, условия, понятность и пригодность для push. Запрещён ответ только из меток вида «T=1; C=1; S=1; P=1; score=1» и английские пояснения.
2. Число в reason обязано точно совпадать с полем score и иметь не более четырёх знаков после десятичной точки.
3. При score<1 каждая evidence.quote посимвольно копируется из одного исходного поля с сохранением окончаний, регистра, е/ё и пунктуации. Не добавляйте отсутствующую точку. Поле score остаётся последним.
$format_fit_v671$::text,
        '["Reason по-русски объясняет T, C, S и P и не состоит только из служебных меток.","Evidence является посимвольной исходной подстрокой, а число совпадает в reason и score и содержит не более четырёх знаков после точки."]'::jsonb
    )
) AS seed(evaluator_code, prompt_suffix, procedure_delta)
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = seed.evaluator_code
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v671$
BEGIN
    IF (SELECT count(*) FROM push_terminal_output_prompts_v671) <> 3 THEN
        RAISE EXCEPTION 'Expected three recent-audit terminal-output successors'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v671$;

CREATE TEMP TABLE push_terminal_output_successors_v671 ON COMMIT DROP AS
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
FROM push_terminal_output_prompts_v671 payload;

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
    encode(digest(convert_to('v671:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v671-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'recent-audit-terminal-output-v671',
    statement_timestamp()
FROM push_terminal_output_successors_v671 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'recent-audit-terminal-output-v671',
    updated_at = statement_timestamp()
FROM push_terminal_output_successors_v671 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v671$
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
               ) < 7
            OR version.compiled_prompt NOT LIKE '%минимум из трёх русских слов%'
            OR version.compiled_prompt NOT LIKE '%не более четырёх знаков после десятичной точки%'
            OR version.compiled_prompt NOT LIKE '%сохранением окончаний, регистра, е/ё и пунктуации%'
            OR version.compiled_prompt NOT LIKE '%Поле score остаётся последним%'
            OR (
                payload.evaluator_code = 'TOV_USER_BENEFIT'
                AND (
                    version.compiled_prompt NOT LIKE '%для исходного «муку» цитируйте «муку», не «мука»%'
                    OR version.compiled_prompt NOT LIKE '%для «мороженому» — «мороженому», не «мороженое»%'
                    OR version.compiled_prompt NOT LIKE '%для «твёрдые» сохраняйте букву «ё»%'
                )
            )
            OR (
                payload.evaluator_code = 'TOV_PART_COHERENCE'
                AND (
                    version.compiled_prompt NOT LIKE '%(0+1+0)/3=0,3333%'
                    OR version.compiled_prompt NOT LIKE '%никогда не возвращайте 0.3333333333333333%'
                )
            )
            OR (
                payload.evaluator_code = 'TOV_FORMAT_FIT'
                AND version.compiled_prompt NOT LIKE '%Запрещён ответ только из меток%'
            )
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
      FROM push_terminal_output_successors_v671 payload
      LEFT JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
      LEFT JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id;

    IF successor_count <> 3 OR invalid_count <> 0 THEN
        RAISE EXCEPTION 'Recent-audit terminal-output successors failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v671$;
